// CAUCE 0.5.1. One serialized, SQLite-backed Durable Object per household.
// Keys used to decrypt the payload never travel in an API call.
const hex=(s,n=64)=>typeof s==='string' && s.length===n && /^[a-f0-9]+$/.test(s)
const blob=(s,max)=>typeof s==='string' && s.length>=40 && s.length<=max && !/[^A-Za-z0-9+/=]/.test(s)
const hash=async s=>Array.from(new Uint8Array(await crypto.subtle.digest('SHA-256',new TextEncoder().encode(s))),n=>n.toString(16).padStart(2,'0')).join('')
const cors={'Content-Type':'application/json','Access-Control-Allow-Origin':'*','Access-Control-Allow-Headers':'Content-Type','Access-Control-Allow-Methods':'POST, OPTIONS','Cache-Control':'no-store','X-Content-Type-Options':'nosniff','Referrer-Policy':'no-referrer'}
const reply=(status,data={})=>new Response(JSON.stringify(data),{status,headers:cors})
export default {async fetch(r,env){
 const path=new URL(r.url).pathname
 if(path==='/'&&r.method==='GET')return new Response('CAUCE · 0.5.1\n\nCopia la dirección completa, incluido el fragmento después de #. En CAUCE abre Más → Cuenta compartida → Unirme con enlace.\n\nCopy the complete link, including the fragment after #. In CAUCE open More → Shared account → Join with link.',{headers:{'Content-Type':'text/plain;charset=utf-8','Content-Security-Policy':"default-src 'none'",'Cache-Control':'no-store','Referrer-Policy':'no-referrer'}})
 if(path!=='/v1')return reply(404)
 if(r.method==='OPTIONS')return new Response(null,{status:204,headers:cors})
 if(r.method!=='POST'||!r.headers.get('Content-Type')?.startsWith('application/json'))return reply(405)
 if(Number(r.headers.get('Content-Length'))>1850000)return reply(413)
 let b
 try{const t=await r.text();if(t.length>1850000)return reply(413);b=JSON.parse(t)}catch{return reply(400)}
 if(!hex(b?.sid,32)||!hex(b?.token)||!hex(b?.uid,32))return reply(400)
 if(!['create','read','join','save','leave','accept','cancel','invite','revoke','allow','deny','transfer','role','remove'].includes(b.op))return reply(400)
 if(b.op==='create'){
   // An owner can disable public creation while keeping 0.5.0 clients and existing rooms.
   const legacy=typeof b.setup==='string'
   if(legacy){
     if(!env.CREATE_KEY||env.CREATE_KEY.length<24||b.setup.length>512||(await hash(b.setup))!==(await hash(env.CREATE_KEY)))return reply(403)
   }else{
     if(env.OPEN_SIGNUP!=='yes')return reply(403)
     if(!blob(b.alias,400)||!blob(b.config,4096)||!blob(b.book,16384))return reply(400)
     const gate=env.HOMES.get(env.HOMES.idFromName('cauce:onboarding:v1'))
     const ip=r.headers.get('CF-Connecting-IP')||'local'
     const bucket=await hash([env.CREATE_KEY||'',Math.floor(Date.now()/86400000),ip].join('|'))
     const result=await gate.fetch('https://quota.internal/register',{method:'POST',body:JSON.stringify({bucket})})
     if(result.status!==200)return reply(429)
   }
 }
 const request={op:b.op,uid:b.uid,proof:await hash(b.token),link:hex(b.link)?await hash(b.link):null,alias:b.alias,rev:b.rev,config:b.config,book:b.book,target:b.target,role:b.role,kind:b.kind}
 return env.HOMES.get(env.HOMES.idFromName(b.sid)).fetch('https://home.internal/',{method:'POST',body:JSON.stringify(request)})
}}
export class Home{
 constructor(ctx){this.ctx=ctx;this.sql=ctx.storage.sql}
 async fetch(r){
 const x=await r.json()
 // Only the Worker can reach this internal route. It has a separate object ID.
 if(new URL(r.url).hostname==='quota.internal'){
   if(!hex(x.bucket))return reply(400)
   const status=this.ctx.storage.transactionSync(()=>{
     const sql=this.sql,day=Math.floor(Date.now()/86400000)
     sql.exec('CREATE TABLE IF NOT EXISTS quotas (day INTEGER, bucket TEXT PRIMARY KEY, n INTEGER)')
     sql.exec('DELETE FROM quotas WHERE day<>?',day)
     const rows=sql.exec('SELECT COALESCE(SUM(n),0) AS total,COALESCE(MAX(CASE WHEN bucket=? THEN n ELSE 0 END),0) AS localn FROM quotas',x.bucket).toArray()[0]
     if(rows.total>=100||rows.localn>=5)return 429
     sql.exec('INSERT OR REPLACE INTO quotas VALUES (?,?,?)',day,x.bucket,rows.localn+1)
     return 200
   })
   return reply(status)
 }
 // Synchronous read, access check and commit. No await in the critical section.
 return this.ctx.storage.transactionSync(()=>this.apply(x))
 }
 apply(x){
 const sql=this.sql,op=x.op,id=x.uid,now=Date.now(),target=x.target
 if(op!=='create'&&!sql.exec("SELECT 1 FROM sqlite_master WHERE name='vault' AND type='table'").toArray().length)return reply(404)
 sql.exec('CREATE TABLE IF NOT EXISTS vault (k TEXT PRIMARY KEY, v TEXT NOT NULL)')
 const get=k=>sql.exec('SELECT v FROM vault WHERE k=?',k).toArray()[0]?.v
 const put=(k,v)=>sql.exec('INSERT OR REPLACE INTO vault VALUES(?,?)',k,v)
 let s=JSON.parse(get('acl')||'null')
 if(!s&&op!=='create')return reply(404)
 const log=(kind)=>{s.rev++;s.history.unshift({kind,by:id,at:now,rev:s.rev});s.history.length=Math.min(60,s.history.length);put('acl',JSON.stringify(s))}
 const member=role=>({id,alias:x.alias,proof:x.proof,role})
 if(op==='create'){
   if(s)return reply(409)
   if(!blob(x.config,50000)||!blob(x.book,1650000)||!blob(x.alias,400))return reply(400)
   s={rev:0,users:[member('a')],requests:[],history:[],transfer:''}
   put('config',x.config);put('book',x.book);log(op)
 }
 const me=s.users.find(u=>u.id===id&&u.proof===x.proof)
 const pending=s.requests.find(u=>u.id===id&&u.proof===x.proof)
 if(op==='join'&&!me&&!pending){
   if(!s.link||s.link!==x.link||now>s.exp||!blob(x.alias,400)||[...s.users,...s.requests].some(u=>u.id===id))return reply(403)
   if(s.users.length+s.requests.length>=24)return reply(422)
   s.link=null;s.requests.push(member('p'));log(op)
   return reply(202,{pending:true})
 }
 if(pending)return reply(202,{pending:true})
 if(!me)return reply(403)
 const admin=me.role==='a',person=s.users.find(u=>u.id===target),req=s.requests.find(u=>u.id===target)
 if(op==='read'&&s.rev===x.rev)return reply(200,{same:true})
 if(!['create','read','join'].includes(op)){
   if(s.rev!==x.rev)return reply(409)
   if(op==='leave'&&!admin){
     s.users=s.users.filter(u=>u.id!==id)
     if(s.transfer===id)s.transfer=''
     log('leave');return reply(200,{left:true})
   }
   if(op==='save'){
     if(me.role==='r'||(x.config!==undefined&&!admin))return reply(403)
     if(!['entry','import','category','account','delete'].includes(x.kind))return reply(400)
     if(x.config!==undefined?!blob(x.config,50000):!blob(x.book,1650000))return reply(413)
     if(x.config!==undefined)put('config',x.config)
     else put('book',x.book)
   }else if(op==='accept'&&s.transfer===id){
     s.users.find(u=>u.role==='a').role='e';me.role='a';s.transfer='';s.link=null
   }else if(op==='cancel'&&(admin||s.transfer===id)){s.transfer=''}
   else if(!admin)return reply(403)
   else if(op==='invite'&&x.link){s.link=x.link;s.exp=now+86400000}
   else if(op==='revoke'){s.link=null}
   else if(req&&(op==='allow'||op==='deny')){
     if(op==='allow'){
       if(!['r','e'].includes(x.role))return reply(400)
       req.role=x.role;s.users.push(req)
     }
     s.requests=s.requests.filter(u=>u.id!==target)
   }else if(person&&person.id!==id){
     if(op==='transfer')s.transfer=target
     else if(op==='role'&&['e','r'].includes(x.role))person.role=x.role
     else if(op==='remove'){
       s.users=s.users.filter(u=>u.id!==target);s.link=null
       if(s.transfer===target)s.transfer=''
     }else return reply(400)
   }else return reply(400)
   log(op==='save'?x.kind:op)
 }
 const clean=u=>({id:u.id,alias:u.alias,role:u.role})
 return reply(200,{rev:s.rev,config:get('config'),book:get('book'),users:s.users.map(clean),requests:me.role==='a'?s.requests.map(clean):[],transfer:s.transfer,hasLink:!!s.link&&now<s.exp,history:s.history})
 }
}
