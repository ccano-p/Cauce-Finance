const version="cauce-0641bc7562f17657",assets=["app.webmanifest", "bundle.js", "icon-180.png", "icon-192.png", "icon-512.png", "index.html", "io.js", "local.js", "pdf.js"] 
const local=path=>new URL(path==='index.html'?'./':path,self.registration.scope).href
self.addEventListener('install',e=>e.waitUntil(caches.open(version).then(store=>store.addAll(assets.map(path=>new Request(local(path),{cache:"reload"}))))))
self.addEventListener('activate',e=>e.waitUntil((async()=>{
  for(const name of await caches.keys())if(name.startsWith('cauce-')&&name!==version)await caches.delete(name)
  await self.clients.claim()
})()))
self.addEventListener('fetch',e=>{
 const url=new URL(e.request.url)
 if(e.request.method==='POST'&&/^https:\/\/[a-z0-9-]+\.[a-z0-9-]+\.workers\.dev\/v1$/.test(url.href)){e.respondWith(fetch(e.request));return}
 if(e.request.method!=='GET'||url.origin!==location.origin){e.respondWith(Response.error());return}
 const file=e.request.mode==='navigate'?'index.html':assets.find(path=>local(path)===url.href)
 if(file)e.respondWith(caches.open(version).then(async s=>await s.match(local(file))||fetch(local(file))))
 else e.respondWith(new Response('',{status:404}))
})
