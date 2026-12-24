'use strict';
window.CauceIO=(()=>{
 const {Unzip,UnzipInflate,zipSync,strToU8,sha256}=Tools
 const str=b=>new TextDecoder('utf-8',{fatal:true}).decode(b)
 function check(ok,msg='El archivo tiene un formato inesperado. Prueba con un CSV del banco.'){if(!ok)throw new Error(msg)}
 function csv(bytes){
  check(bytes.length<5800000,'Divide el archivo de texto en varias partes.')
  let text
  if(bytes[0]===255&&bytes[1]===254)text=new TextDecoder('utf-16le').decode(bytes)
  else if(bytes[0]===254&&bytes[1]===255)text=new TextDecoder('utf-16be').decode(bytes)
  else try{text=str(bytes)}catch{text=new TextDecoder('windows-1252').decode(bytes)}
  check(!/[\0\ufffd]/.test(text))
  text=text.replace(/^\ufeff/,'').replace(/\r\n?/g,'\n')
  const pre=text.match(/^sep=([,;|\t]) *\n/i)
  let sep=pre?.[1],max=0
  if(pre)text=text.slice(pre[0].length)
  else for(const s of [';','\t','|',',']){
   let score=0
   for(const line of text.slice(0,65536).split('\n',50)){
    let n=0,q=false
    for(const c of line)if(c==='"')q=!q;else if(!q&&c===s)n++
    if(n>=2)score+=/fecha|date|concepto|importe|amount/i.test(line)?101:1
   }
   if(score>max){sep=s;max=score}
  }
  check(sep,'No se distinguen las columnas del CSV.')
  const out=[];let row=[],cell='',q=false
  for(let i=0;i<=text.length;i++){
   const c=text[i]??'\n'
   if(c==='"'){
    if(q&&text[i+1]==='"'){cell+='"';i++}else q=!q
   }else if(!q&&(c===sep||c==='\n')){
    row.push(cell.trim());cell='';check(row.length<=128)
    if(c==='\n'){if(row.some(Boolean))out.push(row);row=[];check(out.length<=20000)}
   }else{cell+=c; check(cell.length<=8192)}
  }
  check(!q&&out.length>0)
  return out
 }
 function xlsx(bytes){
  let count=0,total=0
  const files=new Map()
  const z=new Unzip(f=>{
   check(++count<501)
   if(!/^xl\/(workbook|sharedStrings|worksheets\/sheet\d+)\.xml$/.test(f.name))return
   check(!files.has(f.name));let buf=[],n=0
   f.ondata=(err,part,end)=>{
    if(err)throw err
    total+=part.length;n+=part.length
    check(total<=26000000,'El libro es demasiado grande.')
    buf.push(part)
    if(end){const raw=new Uint8Array(n);let i=0;for(const b of buf){raw.set(b,i);i+=b.length}files.set(f.name,str(raw))}
   }
   f.start()
  })
  z.register(UnzipInflate)
  for(let i=0;i<bytes.length;i+=4096)z.push(bytes.subarray(i,i+4096),i+4096>=bytes.length)
  function xml(key){
   const f=files.get(key);check(f&&!/<!DOCTYPE|<!ENTITY/i.test(f))
   const root=new DOMParser().parseFromString(f,'application/xml')
   check(!root.getElementsByTagName('parsererror').length)
   return root
  }
  const all=(e,k)=>Array.from(e.getElementsByTagNameNS('*',k))
  const book=xml('xl/workbook.xml'),sheet=[...files.keys()].filter(k=>k.includes('worksheets/'))
  check(sheet.length===1&&all(book,'sheet').length===1,'Guarda un libro con una única hoja.')
  check(!/^(true|1)$/i.test(all(book,'workbookPr')[0]?.getAttribute('date1904')),'El libro usa fechas de 1904. Exporta a CSV.')
  const strings=files.has('xl/sharedStrings.xml')?all(xml('xl/sharedStrings.xml'),'si').map(x=>all(x,'t').map(t=>t.textContent).join('')):[]
  const doc=xml(sheet[0]),out=[]
  check(!all(doc,'f').length,'Guarda las celdas como valores antes de importar.')
  for(const r of all(doc,'row')){
   const row=[]
   for(const c of all(r,'c')){
    const name=c.getAttribute('r')?.match(/^([A-Z]+)\d+$/)?.[1]
    let col=name?[...name].reduce((i,v)=>i*26+v.charCodeAt(0)-64,0)-1:row.length
    check(col>=row.length&&col<128)
    while(row.length<col)row.push('')
    const type=c.getAttribute('t'),v=all(c,'v')[0]?.textContent??''
    const val=type==='s'?strings[Number(v)]:type==='inlineStr'?all(c,'t').map(n=>n.textContent).join(''):v
    check(typeof val==='string'&&val.length<=8192&&type!=='e');row.push(val.trim())
   }
   if(row.some(Boolean))out.push(row)
   check(out.length<=20000)
  }
  return out
 }
 const norm=s=>s.toUpperCase().normalize('NFD').replace(/\p{M}/gu,'').replace(/\s+/g,' ').trim()
 async function pdf(bytes){
  const help='No se identifican con seguridad las columnas del PDF. Elige el CSV o XLSX del banco.'
  const date=/^(?:\d{1,2}[.\/-]\d{1,2}[.\/-]\d{4}|\d{4}-\d\d-\d\d)$/
  const task=readPDF({data:bytes.slice(),isEvalSupported:false,useWorkerFetch:false,useWasm:false,disableFontFace:true,verbosity:0,stopAtErrors:true})
  const out=[]
  try{
   const doc=await task.promise
   check(doc.numPages<=80,'Elige un archivo de hasta 80 páginas.')
   let account,cols,layout=0,chars=0
   for(let p=1;p<=doc.numPages;p++){
    const page=await doc.getPage(p),before=out.length
    const lines=[]
    for(const i of (await page.getTextContent()).items){
     if(!i.str?.trim())continue
     const x=i.transform[4],y=i.transform[5]
     chars+=i.str.length;check(chars<2500000)
     let line=lines.find(l=>Math.abs(l.y-y)<1.25)
     if(!line){line={y,row:[]};lines.push(line);check(lines.length<2000)}
     line.row.push({x,s:i.str.replace(/−/g,'-').trim()})
    }
    for(const l of lines.sort((a,b)=>b.y-a.y)){
     const row=l.row.sort((a,b)=>a.x-b.x),text=row.map(r=>r.s).join(' ').replace(/\s+/g,' '),u=norm(text)
     if(/^(FECHA VALOR )?FECHA CONCEPTO MOVIMIENTO IMPORTE DIVISA( DISPONIBLE DIVISA OBSERVACIONES)?$/.test(u)){
      account=u.startsWith('FECHA VALOR')
      check(row.length===(account?9:5)&&(!layout||layout===(account?3:4)),help)
      layout=account?3:4;cols=row.map(v=>v.x)
      if(!out.length)out.push(['Fecha','Concepto','Movimiento','Importe','Divisa','Observaciones'])
      continue
     }
     if(layout>2){
      if(u==='MOVIMIENTOS'||u.startsWith('FECHA DE GENERACION DEL INFORME'))continue
      const cells=cols.map(()=>'')
      for(const v of row){
       let j=cols.length-1
       while(j>0&&v.x<cols[j]-1.4)j--
       cells[j]=(cells[j]+' '+v.s).trim()
      }
      if(account)check(date.test(cells.shift()),help)
      const [d,concept,motion,amount,curr,bal,cur2,note]=cells
      check(date.test(d)&&concept&&curr==='EUR'&&/^[+-]?\d+([.,]\d{1,2})?$/.test(amount)&&(!account||(cur2==='EUR'&&/^[+-]?\d+([.,]\d{1,2})?$/.test(bal))),help)
      out.push([d,concept,motion,amount,'EUR',note||''])
     }else{
      check(!/\b(?:DIVISA|MONEDA|IMPORTE|AMOUNT)\s*[:(]?\s*(?:USD|GBP|CHF|JPY|CAD|AUD)\b/.test(u),help)
      if(/\b(IMPORTE|AMOUNT)\b/.test(u)&&/\b(CONCEPTO|MOVIMIENTO|DESCRIPCION|DESCRIPTION|DETALLE|COMERCIO)\b/.test(u)){
       check(!/DEBE|HABER|CARGO|ABONO|DEBIT|CREDIT|EXTRANJERA/.test(u),help)
       layout=/SALDO|BALANCE/.test(u)?2:1
       if(layout===2)check(u.search(/SALDO|BALANCE/)>u.search(/IMPORTE|AMOUNT/),help)
       if(!out.length)out.push(['Fecha','Concepto','Importe','Divisa'])
       continue
      }
      if(!/^\d{1,4}[-.\/]\d{1,2}[-.\/]/.test(u)){
       check(!layout||!/ [+-]?\d+[,.]\d\d( €| EUR)?$/.test(u)||/^(TOTAL|SALDO|BALANCE|RESUMEN|SUBTOTAL)/.test(u),help)
       continue
      }
      const parts=text.split(' '),d=parts.shift()
      check(layout&&date.test(d),help)
      if(date.test(parts[0]))parts.shift()
      let rest=parts.join(' '),amount
      for(let j=0;j<layout;j++){
       const m=rest.match(/ ([+-]? ?(?:\d{1,3}(?:\.\d{3})+,\d\d|\d{1,3}(?:,\d{3})+\.\d\d|\d+[,.]\d\d))(?: ?(?:€|EUR))?$/i)
       check(m,help);amount=m[1].trim();rest=rest.slice(0,m.index).trim()
      }
      check(rest&&!/(?:\d[.,]\d\d|[+-]|USD|GBP|CHF|[$£])$/.test(rest),help)
      out.push([d,rest,amount,'EUR'])
     }
     check(out.length<=20000)
    }
    check(out.length>Math.max(1,before),help)
    page.cleanup()
   }
   return out
  }finally{await task.destroy()}
 }
 function excel(rows){
  const parts={},esc=x=>String(x).replace(/[\x00-\x08\x0B\x0C\x0E-\x1F]/g,'').replace(/&/g,'&amp;').replace(/</g,'&lt;').replace(/>/g,'&gt;')
  const add=(name,s)=>parts[name]=strToU8('<?xml version="1.0" encoding="UTF-8"?>'+s)
  const ns='http://schemas.openxmlformats.org',ss=ns+'/spreadsheetml/2006/main',rel=ns+'/officeDocument/2006/relationships'
  add('[Content_Types].xml','<Types xmlns="'+ns+'/package/2006/content-types"><Default Extension="rels" ContentType="application/vnd.openxmlformats-package.relationships+xml"/><Default Extension="xml" ContentType="application/xml"/><Override PartName="/xl/workbook.xml" ContentType="application/vnd.openxmlformats-officedocument.spreadsheetml.sheet.main+xml"/><Override PartName="/xl/worksheets/sheet1.xml" ContentType="application/vnd.openxmlformats-officedocument.spreadsheetml.worksheet+xml"/></Types>')
  function link(path,type,to){add(path,'<Relationships xmlns="'+ns+'/package/2006/relationships"><Relationship Id="rId1" Type="'+rel+'/'+type+'" Target="'+to+'"/></Relationships>')}
  link('_rels/.rels','officeDocument','xl/workbook.xml');link('xl/_rels/workbook.xml.rels','worksheet','worksheets/sheet1.xml')
  add('xl/workbook.xml','<workbook xmlns="'+ss+'" xmlns:r="'+rel+'"><sheets><sheet name="Movimientos" sheetId="1" r:id="rId1"/></sheets></workbook>')
  add('xl/worksheets/sheet1.xml','<worksheet xmlns="'+ss+'"><sheetViews><sheetView workbookViewId="0"><pane ySplit="1" topLeftCell="A2" state="frozen"/></sheetView></sheetViews><cols>'+[15,46,16,11,22,22,28,30,18,16].map((w,j)=>'<col min="'+(j+1)+'" max="'+(j+1)+'" width="'+w+'" customWidth="1"/>').join('')+'</cols><sheetData>'+rows.map((r,i)=>'<row r="'+(i+1)+'">'+r.map((v,j)=>'<c r="'+String.fromCharCode(65+j)+(i+1)+'" '+(i&&j===2&&Number.isFinite(Number(v))?'t="n"><v>'+Number(v)+'</v>':'t="inlineStr"><is><t>'+esc(v??'')+'</t></is>')+'</c>').join('')+'</row>').join('')+'</sheetData><autoFilter ref="A1:J'+rows.length+'"/></worksheet>')
  return zipSync(parts)
 }
 async function parse(f){
  const format=f.name.split('.').pop().toUpperCase()
  check(['CSV','TSV','TXT','PDF','XLSX'].includes(format),'Elige CSV, TSV, TXT, PDF o XLSX.')
  const bytes=new Uint8Array(await f.arrayBuffer())
  const rows=format==='PDF'?await pdf(bytes):format==='XLSX'?xlsx(bytes):csv(bytes)
  check(rows.length>1)
  return {format,rows,name:f.name,id:crypto.randomUUID()}
 }
 const fingerprints=s=>s.split('\n').map(line=>btoa(String.fromCharCode(...sha256(strToU8(line)))).replace(/\+/g,'-').replace(/\//g,'_').replace(/=+$/,'')).join('\n')
 return {parse,excel,fingerprints}
})()
