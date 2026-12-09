// Trang chờ thanh toán khi chủ sân / Sân Nhà bật xác nhận tự động: hỏi trạng thái mỗi 5 giây,
// trạng thái đổi (tiền đã về) thì tải lại trang. Dừng sau khoảng 20 phút.
(function () {
  var el = document.querySelector('[data-auto-pay-watch]');
  if (!el || !window.fetch) return;
  var url = el.getAttribute('data-state-url'), state = el.getAttribute('data-state'), tries = 0;
  function next(ms) { if (++tries < 240) setTimeout(tick, ms); }
  function tick() {
    if (document.hidden) { setTimeout(tick, 5000); return; }
    fetch(url, { headers: { Accept: 'application/json' }, credentials: 'same-origin' })
      .then(function (r) { return r.ok ? r.json() : null; })
      .then(function (d) { if (d && d.state && d.state !== state) { location.reload(); } else { next(5000); } })
      .catch(function () { next(10000); });
  }
  setTimeout(tick, 5000);
})();
