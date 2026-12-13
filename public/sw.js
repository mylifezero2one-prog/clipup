/* clipup service worker: lets the site install as an app and shows a simple page when there's no internet.
   Pages and files always come from the network first, so people never get stuck on an old version. */
const CACHE = "clipup-v1";
const SHELL = ["/", "/assets/style.css", "/assets/app.js", "/icon-192.png", "/assets/fonts/figtree-latin-400-normal.woff2", "/assets/fonts/figtree-latin-700-normal.woff2"];
self.addEventListener("install", e => {
  e.waitUntil(caches.open(CACHE).then(c => c.addAll(SHELL)).then(() => self.skipWaiting()));
});
self.addEventListener("activate", e => {
  e.waitUntil(caches.keys().then(ks => Promise.all(ks.filter(k => k !== CACHE).map(k => caches.delete(k)))).then(() => self.clients.claim()));
});
self.addEventListener("fetch", e => {
  const r = e.request;
  if (r.method !== "GET") return;
  const u = new URL(r.url);
  if (u.origin !== location.origin) return;
  if (u.pathname.startsWith("/api/") || u.pathname.startsWith("/webhooks/") || u.pathname.startsWith("/photos/")) return;
  e.respondWith(
    fetch(r).then(res => {
      if (res.ok && (r.mode === "navigate" || SHELL.includes(u.pathname))) {
        const copy = res.clone();
        caches.open(CACHE).then(c => c.put(r.mode === "navigate" ? "/" : r, copy));
      }
      return res;
    }).catch(() => caches.match(r.mode === "navigate" ? "/" : r).then(m => m || Response.error()))
  );
});
