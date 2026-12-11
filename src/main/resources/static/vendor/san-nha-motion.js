/* Presentation only: back-to-top button, header state after scrolling, and stat counters.
 * Never changes data or submits anything. Content is always visible: nothing waits for an animation. */
(() => {
  'use strict';
  const reduced = matchMedia('(prefers-reduced-motion: reduce)').matches;
  const body = document.body;
  if (!body) return;

  const top = document.createElement('a');
  top.href = '#main-content';
  top.className = 'sn-back-top';
  top.setAttribute('aria-label', 'Lên đầu trang');
  top.innerHTML = '<svg viewBox="0 0 24 24" width="20" height="20" fill="none" stroke="currentColor" stroke-width="2.2" stroke-linecap="round" stroke-linejoin="round" aria-hidden="true"><path d="M12 19V5M5 12l7-7 7 7"/></svg>';
  top.addEventListener('click', event => {
    event.preventDefault();
    scrollTo({top: 0, behavior: reduced ? 'auto' : 'smooth'});
    document.getElementById('main-content')?.focus({preventScroll: true});
  });
  body.append(top);
  let ticking = false;
  const onScroll = () => {
    ticking = false;
    body.classList.toggle('sn-scrolled', scrollY > 24);
    top.classList.toggle('is-visible', scrollY > 600);
  };
  addEventListener('scroll', () => { if (!ticking) { ticking = true; requestAnimationFrame(onScroll); } }, {passive: true});
  onScroll();

  if (reduced) return;
  document.documentElement.classList.add('sn-motion');
  if (!('IntersectionObserver' in window)) return;

  // Count numbers up when a stat card comes into view ("180.000đ", "12"). The final text is always restored.
  const COUNTERS = '.owner-stat-card > strong, .admin-stats article strong, .metric-card strong';
  const count = el => {
    const match = /^(\D*)(\d{1,3}(?:\.\d{3})*|\d+)(\D*)$/.exec(el.textContent.trim());
    if (!match) return;
    const target = Number(match[2].replace(/\./g, ''));
    if (!Number.isFinite(target) || target === 0) return;
    const format = n => match[1] + n.toLocaleString('vi-VN') + match[3];
    const final = el.textContent;
    el.setAttribute('aria-label', final.trim());
    const start = performance.now(), duration = 900;
    const step = now => {
      const t = Math.min(1, (now - start) / duration), eased = 1 - Math.pow(1 - t, 3);
      el.textContent = format(Math.round(target * eased));
      if (t < 1) requestAnimationFrame(step); else { el.textContent = final; el.removeAttribute('aria-label'); }
    };
    requestAnimationFrame(step);
  };
  const observer = new IntersectionObserver(entries => {
    entries.forEach(entry => {
      if (!entry.isIntersecting) return;
      count(entry.target);
      observer.unobserve(entry.target);
    });
  }, {threshold: .4});
  document.querySelectorAll(COUNTERS).forEach(el => observer.observe(el));
})();
