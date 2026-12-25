// Stránka vždy napřed ze sítě (ať je trasa čerstvá), knihovny, obrázky a mapa z paměti telefonu.
var PAMET="navigace-2",DLAZDICE="navigace-3d-mapa-1";
self.addEventListener("install",function(){self.skipWaiting();});
self.addEventListener("activate",function(e){                 // stará paměť plná 3D modelů jen zabírá místo
  e.waitUntil(caches.keys().then(function(k){return Promise.all(k.filter(function(x){return /^navigace/.test(x)&&x!==PAMET&&x!==DLAZDICE;}).map(function(x){return caches.delete(x);}));}).then(function(){return self.clients.claim();}));
});
self.addEventListener("fetch",function(e){
  var u=new URL(e.request.url);if(e.request.method!=="GET")return;
  var nase=u.hostname===self.location.hostname&&/\/navigace(-3d)?\//.test(u.pathname),mapa=u.hostname==="tiles.openfreemap.org"&&/\.pbf$/.test(u.pathname);
  var stale=u.hostname==="unpkg.com"||u.hostname==="raw.githubusercontent.com"||mapa;
  if(!nase&&!stale&&u.hostname!=="tiles.openfreemap.org")return;
  e.respondWith(caches.open(mapa?DLAZDICE:PAMET).then(function(c){
    function ulozit(o){if(o.ok)c.put(e.request,o.clone()).then(function(){if(mapa&&Math.random()<.02)return c.keys().then(function(k){return Promise.all(k.slice(0,Math.max(0,k.length-700)).map(function(x){return c.delete(x);}));});}).catch(function(){});return o;}
    if(stale)return c.match(e.request).then(function(o){return o||fetch(e.request).then(ulozit);});
    return fetch(e.request,{cache:"no-cache"}).then(ulozit).catch(function(x){return c.match(e.request,{ignoreSearch:true}).then(function(o){if(o)return o;throw x;});});
  }));
});
