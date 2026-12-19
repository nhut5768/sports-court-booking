/* Cộng đồng Sân Nhà: thích không tải lại trang, chia sẻ, tự phát video trên bảng tin, kiểm tra ảnh/video trước khi đăng. */
(function () {
  'use strict';
  if (!document.querySelector('.sn-community, .community-share-cta')) return;

  function csrf() {
    var token = document.querySelector('meta[name="_csrf"]');
    var header = document.querySelector('meta[name="_csrf_header"]');
    return token && header ? { name: header.content, value: token.content } : null;
  }

  function toast(text) {
    var el = document.createElement('div');
    el.className = 'sn-toast-copy';
    el.setAttribute('role', 'status');
    el.textContent = text;
    document.body.appendChild(el);
    setTimeout(function () { el.remove(); }, 2200);
  }

  function absolute(url) { return new URL(url, window.location.origin).href; }

  function copy(url) {
    if (navigator.clipboard && navigator.clipboard.writeText) {
      navigator.clipboard.writeText(url).then(function () { toast('Đã chép link bài viết'); }, function () { window.prompt('Chép link bài viết:', url); });
    } else {
      window.prompt('Chép link bài viết:', url);
    }
  }

  // Lọc theo môn: đổi là lọc ngay.
  document.querySelectorAll('[data-auto-submit]').forEach(function (select) {
    select.addEventListener('change', function () { select.form.submit(); });
  });

  // Hỏi lại trước khi xóa hoặc báo cáo.
  document.querySelectorAll('form[data-confirm]').forEach(function (form) {
    form.addEventListener('submit', function (event) {
      if (!window.confirm(form.getAttribute('data-confirm'))) event.preventDefault();
    });
  });

  // Bấm tim: gửi ngầm, cập nhật số ngay; chưa đăng nhập thì sang trang đăng nhập.
  document.querySelectorAll('form[data-like]').forEach(function (form) {
    form.addEventListener('submit', function (event) {
      if (!window.fetch) return;
      event.preventDefault();
      var button = form.querySelector('button');
      var headers = { Accept: 'application/json' };
      var token = csrf();
      if (token) headers[token.name] = token.value;
      button.disabled = true;
      fetch(form.action, { method: 'POST', headers: headers, credentials: 'same-origin' })
        .then(function (response) {
          if (response.status === 401) { window.location.href = '/login'; return null; }
          var type = response.headers.get('Content-Type') || '';
          if (response.redirected || !response.ok || type.indexOf('application/json') < 0) {
            window.location.href = response.url && response.url.indexOf('/login') >= 0 ? response.url : form.action.replace(/\/like$/, '');
            return null;
          }
          return response.json();
        })
        .then(function (result) {
          if (!result) return;
          button.classList.toggle('is-liked', result.liked);
          button.setAttribute('aria-pressed', String(result.liked));
          var count = button.querySelector('[data-like-count]');
          if (count) count.textContent = result.likes;
        })
        .catch(function () { form.submit(); })
        .finally(function () { button.disabled = false; });
    });
  });

  // Chia sẻ: bảng chia sẻ của điện thoại (Zalo, Facebook, Messenger), không có thì chép link.
  document.querySelectorAll('[data-share]').forEach(function (button) {
    button.addEventListener('click', function () {
      var url = absolute(button.getAttribute('data-url'));
      var title = button.getAttribute('data-title') || 'Sân Nhà';
      if (navigator.share) {
        navigator.share({ title: title, text: title + ' | Cộng đồng Sân Nhà', url: url }).catch(function () {});
      } else {
        copy(url);
      }
    });
  });
  document.querySelectorAll('[data-copy-link]').forEach(function (button) {
    button.addEventListener('click', function () { copy(button.getAttribute('data-url')); });
  });

  // Video trên bảng tin tự phát không tiếng khi lướt tới, rời khỏi màn hình thì dừng.
  var videos = document.querySelectorAll('video[data-feed-video]');
  if (videos.length && 'IntersectionObserver' in window) {
    var reduce = window.matchMedia && window.matchMedia('(prefers-reduced-motion: reduce)').matches;
    var observer = new IntersectionObserver(function (entries) {
      entries.forEach(function (entry) {
        var video = entry.target;
        if (entry.isIntersecting && entry.intersectionRatio >= 0.6 && !reduce) {
          var played = video.play();
          if (played && played.catch) played.catch(function () {});
        } else {
          video.pause();
        }
      });
    }, { threshold: [0, 0.6] });
    videos.forEach(function (video) { video.muted = true; observer.observe(video); });
  }

  // Trang đăng bài.
  var form = document.querySelector('form[data-community-form]');
  if (!form) return;
  var title = form.querySelector('[data-title]');
  var body = form.querySelector('[data-body]');
  var sport = form.querySelector('[data-sport]');
  var input = form.querySelector('[data-media]');
  var preview = form.querySelector('[data-preview]');
  var error = form.querySelector('[data-media-error]');
  var counter = form.querySelector('[data-counter]');
  var submit = form.querySelector('[data-submit]');
  var maxVideo = Number(form.getAttribute('data-max-video-mb') || 20) * 1024 * 1024;
  var mediaOk = true;

  form.querySelectorAll('[data-kind]').forEach(function (button) {
    button.addEventListener('click', function () {
      form.querySelectorAll('[data-kind]').forEach(function (b) { b.classList.toggle('is-active', b === button); });
      if (!title.value.trim()) title.value = button.getAttribute('data-title');
      body.placeholder = button.getAttribute('data-body');
      body.focus();
    });
  });

  function count() {
    if (!counter) return;
    counter.textContent = body.value.length + '/' + counter.getAttribute('data-max') + ' ký tự';
  }
  body.addEventListener('input', count);
  count();

  // Gắn trận hoặc sân: môn lấy theo sân đó.
  form.querySelectorAll('select[data-played]').forEach(function (select) {
    function sync() {
      var option = select.options[select.selectedIndex];
      var value = option && option.getAttribute('data-sport');
      if (value) sport.value = value;
    }
    select.addEventListener('change', sync);
    sync();
  });

  function fail(message) {
    mediaOk = false;
    error.textContent = message;
    error.hidden = false;
  }

  input.addEventListener('change', function () {
    preview.innerHTML = '';
    error.hidden = true;
    mediaOk = true;
    var files = Array.prototype.slice.call(input.files || []);
    var videoFiles = files.filter(function (f) { return f.type.indexOf('video/') === 0; });
    if (videoFiles.length > 1 || (videoFiles.length === 1 && files.length > 1)) return fail('Mỗi bài có tối đa 4 ảnh hoặc 1 video, không kèm cả hai.');
    if (files.length > 4) return fail('Mỗi bài có tối đa 4 ảnh.');
    files.forEach(function (file) {
      var url = URL.createObjectURL(file);
      if (file.type.indexOf('video/') === 0) {
        if (file.size > maxVideo) return fail('Video vượt quá ' + (maxVideo / 1024 / 1024) + ' MB. Hãy cắt ngắn hoặc quay ở chất lượng thấp hơn.');
        var video = document.createElement('video');
        video.src = url;
        video.muted = true;
        video.controls = true;
        video.preload = 'metadata';
        video.addEventListener('loadedmetadata', function () {
          if (video.duration > 31) fail('Video dài ' + Math.round(video.duration) + ' giây. Hãy chọn clip dưới 30 giây.');
        });
        preview.appendChild(video);
      } else {
        if (file.size > 10 * 1024 * 1024) return fail('Ảnh "' + file.name + '" vượt quá 10 MB.');
        var img = document.createElement('img');
        img.src = url;
        img.alt = '';
        preview.appendChild(img);
      }
    });
  });

  form.addEventListener('submit', function (event) {
    if (!mediaOk) {
      event.preventDefault();
      error.hidden = false;
      error.focus && error.focus();
      return;
    }
    submit.disabled = true;
    submit.textContent = input.files && input.files.length ? 'Đang tải lên...' : 'Đang đăng...';
  });
})();
