// Luon lay ban moi khi co mang; mat mang thi dung ban da luu
const NAME="s-baohanh";
self.addEventListener("install",e=>{self.skipWaiting();e.waitUntil(caches.open(NAME).then(c=>c.addAll(["./","index.html","sync.js","web.js","qrcode.js","scanner.js","logo.svg","manifest.webmanifest","icon.png"])))});
self.addEventListener("fetch",e=>{if(e.request.method!=="GET"||new URL(e.request.url).origin!==location.origin)return;
e.respondWith(fetch(e.request).then(r=>{if(r.ok){const copy=r.clone();caches.open(NAME).then(c=>c.put(e.request,copy))}return r}).catch(()=>caches.match(e.request,{ignoreSearch:true})))});
