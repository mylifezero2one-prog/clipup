/* clipup service worker: lets the site install as an app and shows a simple page when there's no internet.
   Pages and files always come from the network first, so people never get stuck on an old version. */
const CACHE = "clipup-v2";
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

/* Pop-up notifications: show what the server sent, and open the offer when tapped. */
self.addEventListener("push", e => {
  let d = {};
  try { d = e.data ? e.data.json() : {}; } catch (x) { d = { body: e.data ? e.data.text() : "" }; }
  e.waitUntil(self.registration.showNotification(d.title || "clipup", {
    body: d.body || "You have something new on clipup.",
    icon: "/icon-192.png",
    badge: "/icon-192.png",
    tag: d.tag || "clipup",
    renotify: true,
    data: { url: d.url || "/#offers" }
  }));
});
self.addEventListener("notificationclick", e => {
  e.notification.close();
  const url = (e.notification.data && e.notification.data.url) || "/#offers";
  e.waitUntil(self.clients.matchAll({ type: "window", includeUncontrolled: true }).then(list => {
    for (const c of list) {
      if (new URL(c.url).origin === location.origin) { c.navigate(url).catch(() => {}); return c.focus(); }
    }
    return self.clients.openWindow(url);
  }));
});
