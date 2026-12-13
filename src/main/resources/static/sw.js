/* Sân Nhà service worker: one job only. When a page cannot be reached at all (server or VPS down, or the
 * visitor is offline), show the saved "sân đang tạm nghỉ" page instead of the browser's error screen.
 * Nothing else is cached: every other request goes to the network as usual.
 * Change VERSION when offline.html changes so visitors get the new copy. */
const VERSION = 'sn-offline-v1';
const PAGE = '/offline.html';

self.addEventListener('install', event => {
  event.waitUntil(caches.open(VERSION).then(cache => cache.add(new Request(PAGE, { cache: 'reload' }))).then(() => self.skipWaiting()));
});

self.addEventListener('activate', event => {
  event.waitUntil(caches.keys()
    .then(keys => Promise.all(keys.filter(k => k.startsWith('sn-offline-') && k !== VERSION).map(k => caches.delete(k))))
    .then(() => self.clients.claim()));
});

self.addEventListener('fetch', event => {
  const request = event.request;
  if (request.mode !== 'navigate' || request.method !== 'GET') return;
  event.respondWith(fetch(request).catch(async () => (await caches.match(PAGE)) || Response.error()));
});
