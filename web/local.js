'use strict';
window.Native=(()=>{
 const $=s=>document.getElementById(s), enc=new TextEncoder(),dec=new TextDecoder('utf-8',{fatal:true})
 const magic=enc.encode('CAUCE01'),random=n=>crypto.getRandomValues(new Uint8Array(n))
 const max=16*1024*1024
 const join=(...list)=>{let buf=new Uint8Array(list.reduce((n,a)=>n+a.length,0)),off=0;for(const a of list){buf.set(a,off);off+=a.length}return buf}
 async function derive(pass,salt){
  const k=await crypto.subtle.importKey('raw',enc.encode(pass),'PBKDF2',false,['deriveKey'])
  return crypto.subtle.deriveKey({name:'PBKDF2',salt,hash:'SHA-256',iterations:600000},k,{name:'AES-GCM',length:256},false,['encrypt','decrypt'])
 }
 const importAES=raw=>crypto.subtle.importKey('raw',raw,'AES-GCM',false,['encrypt','decrypt'])
 async function seal(k,raw){
  const iv=random(12)
  return join(iv,new Uint8Array(await crypto.subtle.encrypt({name:'AES-GCM',iv},k,raw)))
 }
 async function open(k,data){
  return new Uint8Array(await crypto.subtle.decrypt({name:'AES-GCM',iv:data.slice(0,12)},k,data.slice(12)))
 }
 async function backupBytes(pass,text){
  const salt=random(16)
  return join(magic,salt,await seal(await derive(pass,salt),enc.encode(text)))
 }
 async function readBackup(pass,b){
  if(b.length<51||b.length>max+51||!magic.every((x,i)=>x===b[i]))throw Error()
  return dec.decode(await open(await derive(pass,b.slice(7,23)),b.slice(23)))
 }
 let db,master,plain='{}',meta,chain=Promise.resolve(),failed=false,filesPending=[],busy=false,locking=false
 let booted=false,away=0,chooser=false,tmpURL
 function connect(){
  return new Promise((ok,no)=>{
   const q=indexedDB.open('cauce-iphone',1)
   q.onupgradeneeded=()=>q.result.createObjectStore('vault')
   q.onerror=q.onblocked=()=>no(Error('No se puede abrir el almacenamiento.'))
   q.onsuccess=()=>{db=q.result;db.onversionchange=()=>location.reload();ok()}
  })
 }
 function transaction(mode,action){
  return new Promise((yes,no)=>{
   const tx=db.transaction('vault',mode),store=tx.objectStore('vault')
   const req=action(store)
   tx.oncomplete=()=>yes(req?.result)
   tx.onabort=tx.onerror=()=>no(Error('Error de almacenamiento'))
  })
 }
 const get=k=>transaction('readonly',s=>s.get(k))
 const put=(k,v)=>transaction('readwrite',s=>s.put(v,k))
 // Compare revisions in a single transaction to prevent overwrites from a second tab.
 let rev=0
 async function storeData(bytes,reset=false,records=[]){
  await transaction('readwrite',s=>{
   const q=s.get('rev')
   q.onsuccess=()=>{
    if((q.result||0)!==rev){q.transaction.abort();return}
    if(reset)s.clear()
    for(const [k,v] of records)s.put(v,k)
    s.put(bytes,'data');s.put(rev+1,'rev')
   }
  })
  rev++
 }
 function fatal(){
  failed=true;document.documentElement.classList.remove('covered')
  $('gate').hidden=false;$('gate').innerHTML='<div class="lockpanel"><h2>No se ha podido guardar</h2><p>Cierra otras ventanas de Cauce y comprueba el espacio libre. Abre de nuevo la app y verifica el último cambio.</p><button class="btn" onclick="location.reload()">Volver a abrir</button></div>'
 }
 function save(text){
  if(!master||failed||locking)return false
  const raw=enc.encode(text)
  if(raw.length>max)return false
  plain=text
  const k=master
  $('writing').hidden=false
  const work=chain=chain.then(async()=>{
   if(!failed)await storeData(await seal(k,raw))
  }).catch(fatal)
  work.then(()=>{if(work===chain)$('writing').hidden=true})
  return true
 }
 async function prepare(pass,raw,device){
  const salt=random(16),inner=await seal(await derive(pass,salt),raw)
  return {salt,wrapped:await seal(device,inner),device,errors:0,after:0}
 }
 async function unwrap(pass){
  return open(await derive(pass,meta.salt),await open(meta.device,meta.wrapped))
 }
 function message(s){$('authError').textContent=s}
 function form(first){
  $('gate').hidden=false
  $('authTitle').textContent=first?'Crea tu acceso':'Desbloquea Cauce'
  $('authHelp').textContent=first?'Usa un PIN de 4 cifras o una contraseña de 12 caracteres o más. Guarda una copia cifrada para poder recuperar tus datos.':'Introduce tu PIN o contraseña para continuar.'
  $('again').hidden=!first
  $('enter').textContent=first?'Empezar':'Entrar'
  $('pin').autocomplete=first?'new-password':'current-password'
  $('passMode').onchange=()=>{for(const t of ['pin','pin2'])$(t).inputMode=$('passMode').checked?'text':'numeric'}
  $('entry').hidden=false
  $('entry').onsubmit=async ev=>{
   ev.preventDefault()
   if(busy)return
   const pass=$('pin').value
   if(first&&!valid(pass))return message('Elige 4 cifras o una contraseña de al menos 12 caracteres.')
   if(first&&pass!==$('pin2').value)return message('Las dos entradas no coinciden.')
   if(!first&&meta.after>Date.now())return message('Espera '+Math.ceil((meta.after-Date.now())/1000)+' segundos.')
   busy=true;$('enter').disabled=true;message('Un momento…')
   try{
    let raw
    if(first){
     raw=random(32)
     const device=await crypto.subtle.generateKey({name:'AES-GCM',length:256},false,['encrypt','decrypt'])
     const fresh=await prepare(pass,raw,device)
     await storeData(await seal(await importAES(raw),enc.encode('{}')),false,[['access',fresh]])
     meta=fresh
    }else{
     try{raw=await unwrap(pass)}catch{
      meta.errors++;meta.after=Date.now()+(meta.errors<5?0:Math.min(300000,30000*Math.pow(2,meta.errors-5)))
      await put('cooldown',{errors:meta.errors,after:meta.after})
      $('pin').value='';message('Acceso incorrecto.'+(meta.errors>=5?' Espera antes de volver a intentarlo.':''));return
     }
    }
    const key=await importAES(raw);raw.fill(0)
    plain=dec.decode(await open(key,await get('data')))
    await put('cooldown',{errors:0,after:0})
    if(document.hidden)return location.reload()
    master=key;$('pin').value='';$('pin2').value=''
    booted=true;boot();$('gate').hidden=true
    navigator.storage?.persist?.().catch(()=>{})
   }catch{message('No se pudo abrir la caja local. Vuelve a abrir la app. Conserva tu copia cifrada.')}
   finally{busy=false;$('enter').disabled=false}
  }
 }
 const valid=p=>/^\d{4}$/.test(p)||p.length>=12
 function passField(id,label,repeat=false){
  return '<label>'+label+'<input type="password" id="'+id+'" maxlength="256" autocomplete="'+(repeat?'new-password':'current-password')+'"></label>'
 }
 function changePin(){
  sheet('Cambiar acceso','<form id="newAccess" class="stack">'+passField('old','PIN o contraseña actual')+passField('next','Nuevo PIN o contraseña',true)+passField('again2','Repite el nuevo acceso',true)+'<p id="failMsg" role="alert"></p><button class="btn">Guardar acceso</button></form>')
  $('newAccess').onsubmit=async ev=>{
   ev.preventDefault()
   const msg=$('failMsg'),next=$('next').value
   if(!valid(next)||next!==$('again2').value){msg.textContent='Usa 4 cifras o al menos 12 caracteres y repite el nuevo acceso.';return}
   const submit=ev.target.querySelector('button');submit.disabled=true
   try{
    const raw=await unwrap($('old').value),fresh=await prepare(next,raw,meta.device);raw.fill(0)
    await chain
    if(locking||failed||!msg.isConnected)return
    await storeData(await seal(master,enc.encode(plain)),false,[['access',fresh]])
    meta=fresh;closeSheet();flash('Acceso actualizado')
   }catch{msg.textContent='No se pudo cambiar. Comprueba el acceso actual.'}finally{submit.disabled=false}
  }
 }
 function cleanup(){
  return transaction('readwrite',s=>{
   const q=s.openCursor()
   q.onsuccess=()=>{const c=q.result;if(c){if(String(c.key).startsWith('file:')&&c.value.expires<=Date.now())c.delete();c.continue()}}
  })
 }
 function choose(accept,multiple,callback){
  const input=document.createElement('input')
  input.type='file';input.multiple=multiple;input.hidden=true
  if(accept)input.accept=accept
  input.oncancel=()=>{chooser=false;input.remove()}
  input.onchange=()=>{chooser=false;const chosen=Array.from(input.files);input.remove();if(chosen.length&&!locking)callback(chosen)}
  document.body.append(input);chooser=true;input.click()
 }
 function pick(){
  choose('',true,async list=>{
   busyImport();filesPending=[]
   try{
    if(list.length>6||list.reduce((s,f)=>s+f.size,0)>12*1024*1024)throw Error('Selecciona hasta 6 archivos con un máximo conjunto de 12 MB.')
    const decoded=[]
    for(const f of list){
     const result=await CauceIO.parse(f)
     decoded.push(result);filesPending.push([result.id,f])
    }
    receiveFiles(decoded)
   }catch(e){filesPending=[];importFailure(/^(El |La |Usa |No |Guarda |Divide |Elige |Selecciona )/.test(e.message)?e.message:'No se pudo leer el archivo. Prueba con CSV o XLSX.')}
  })
 }
 function finishImport(ids){
  const selected=new Set(JSON.parse(ids)),batch=filesPending,k=master;filesPending=[]
  const work=chain=chain.then(async()=>{
   if(failed)return
   await cleanup()
   for(const [id,f] of batch)if(selected.has(id)){
    const bytes=await seal(k,new Uint8Array(await f.arrayBuffer()))
    await put('file:'+id,{expires:Date.now()+604800000,bytes})
   }
  }).catch(()=>flash('No se pudo conservar la copia temporal del extracto.'))
  work.then(()=>{if(work===chain)$('writing').hidden=true})
 }
 function download(bytes,name,mime){
  if(tmpURL)URL.revokeObjectURL(tmpURL)
  const file=new File([bytes],name,{type:mime})
  tmpURL=URL.createObjectURL(file)
  sheet('Guardar archivo','<div class="stack"><p>'+name+'</p><a id="download" class="btn" download="'+name+'" href="'+tmpURL+'">Descargar archivo</a><button id="shareLocal" class="btn alt" hidden>Compartir o guardar en Archivos</button><small>Guárdalo en «En mi iPhone» si quieres conservarlo solo en el dispositivo.</small></div>')
  if(navigator.canShare?.({files:[file]})){
   $('shareLocal').hidden=false
   $('shareLocal').onclick=()=>navigator.share({files:[file]}).catch(()=>{})
  }
 }
 function backup(restore){
  if(restore)choose('',false,([file])=>askPassword(file))
  else askPassword(null)
 }
 function askPassword(file){
  sheet(file?'Restaurar una copia':'Crear copia cifrada','<form id="backupForm" class="stack"><p>'+(file?'Elige únicamente copias propias de Cauce. Verás un resumen antes de sustituir tus datos.':'Usa 12 caracteres o más. Guarda esta contraseña por separado. Sin ella no podrás recuperar la copia.')+'</p>'+passField('passwordFile','Contraseña de la copia',!file)+(file?'':passField('repeatFile','Repite la contraseña',true))+'<p class="warn" id="backupMsg" role="alert"></p><button class="btn">'+(file?'Comprobar copia':'Crear archivo')+'</button></form>')
  $('backupForm').onsubmit=async ev=>{
   ev.preventDefault()
   const p=$('passwordFile').value,msg=$('backupMsg'),btn=ev.target.querySelector('button')
   if(!file&&(p.length<12||p!==$('repeatFile').value)){msg.textContent='Usa al menos 12 caracteres y repite la misma contraseña.';return}
   btn.disabled=true;msg.textContent='Procesando…'
   try{
    await chain
    if(failed||locking)return
    if(file){
     if(file.size>max+51)throw Error()
     const text=await readBackup(p,new Uint8Array(await file.arrayBuffer()))
     const obj=validate(JSON.parse(text))
     if(!msg.isConnected||locking)return
     if(!confirm('¿Sustituir todos los datos locales por la copia de '+obj.accounts.length+' cuentas y '+obj.events.length+' movimientos?')){closeSheet();return}
     locking=true
     await storeData(await seal(master,enc.encode(text)),true,[['access',meta]])
     location.reload()
    }else{
     const bytes=await backupBytes(p,snapshot())
     if(msg.isConnected&&!locking)download(bytes,'Cauce-'+localDayIOS()+'.cauce','application/octet-stream')
    }
   }catch{locking=false;msg.textContent='Comprueba la contraseña y el archivo de Cauce. No se ha restaurado la copia.'}
   finally{btn.disabled=false}
  }
 }
 function localDayIOS(){return new Date().toISOString().slice(0,10)}
 function lock(){
  if(!booted||locking||failed)return
  locking=true;document.documentElement.classList.add('covered')
  chain.then(()=>{if(!failed)location.reload()})
 }
 document.addEventListener('visibilitychange',()=>{
  if(!booted)return
  if(document.hidden){away=Date.now();document.documentElement.classList.add('covered')}
  else if(!locking){
   if(away&&(Date.now()-away>(chooser?120000:30000)))lock()
   else{document.documentElement.classList.remove('covered');cleanup().catch(()=>{})}
   away=0;setTimeout(()=>{chooser=false},800)
  }
 })
 addEventListener('pageshow',e=>{if(e.persisted)location.reload()})
 async function start(){
  if(!isSecureContext||!crypto.subtle||!window.indexedDB){$('authHelp').textContent='Abre la dirección HTTPS en Safari. No funciona como un archivo abierto desde Archivos.';return}
  if('serviceWorker' in navigator){
   const sw=navigator.serviceWorker
   sw.ready.then(()=>{$('offline').textContent='Disponible sin conexión'}).catch(()=>{})
   sw.register('./sw.js',{updateViaCache:'none'}).catch(()=>{
    if(!sw.controller)$('offline').textContent='Sin caché local. Comprueba la conexión.'
   })
  }else $('offline').textContent='El navegador no admite el modo sin conexión.'
  if(/iPhone|iPad|iPod/.test(navigator.userAgent)&&!navigator.standalone&&!matchMedia('(display-mode: standalone)').matches){
   $('authTitle').textContent='Instala Cauce'
   $('authHelp').textContent='En Safari, pulsa Compartir → Añadir a pantalla de inicio. Activa «Abrir como app web» si aparece. Abre después el icono de Cauce para configurar tu acceso.'
   return
  }
  try{
   await connect();await cleanup()
   meta=await get('access');rev=(await get('rev'))||0
   if(meta)Object.assign(meta,await get('cooldown')||{})
   if(!meta&&rev)throw Error()
   form(!meta)
  }catch{$('authHelp').textContent='No se pudo abrir el almacenamiento. Vuelve a abrir Cauce sin navegación privada.'}
 }
 return {start,clearFiles:()=>{filesPending=[]},read:()=>plain,save,pick,finishImport,backup,lock,changePin,fingerprints:CauceIO.fingerprints,
  exportExcel:text=>download(CauceIO.excel(JSON.parse(text)),'Cauce-'+localDayIOS()+'.xlsx','application/vnd.openxmlformats-officedocument.spreadsheetml.sheet'),
  active:()=>booted&&!locking}
})()
