/* Registers /sw.js, which keeps the "sân đang tạm nghỉ" page (offline.html) for when the site cannot be reached.
 * Only on https (or localhost); failures are ignored, the site works the same without it. */
(() => {
  'use strict';
  if (!('serviceWorker' in navigator)) return;
  if (location.protocol !== 'https:' && !/^(localhost|127\.0\.0\.1)$/.test(location.hostname)) return;
  addEventListener('load', () => { navigator.serviceWorker.register('/sw.js', { scope: '/' }).catch(() => {}); });
})();
