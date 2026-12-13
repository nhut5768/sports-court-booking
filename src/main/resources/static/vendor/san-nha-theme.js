/* Sân Nhà light/dark theme. Loaded (not deferred) at the top of <head> so the page paints in the right
 * colours from the first frame. Dark is the default; the choice is remembered on this device.
 * Toggle buttons: any [data-theme-toggle]. The switch spreads as a circle from the button that was pressed
 * (View Transitions API); browsers without it, or with reduced motion, switch instantly. */
(() => {
  'use strict';
  const KEY = 'sn-theme', root = document.documentElement;
  const read = () => { try { const v = localStorage.getItem(KEY); return v === 'light' || v === 'dark' ? v : null; } catch { return null; } };
  const apply = theme => {
    root.dataset.theme = theme;
    document.querySelectorAll('[data-theme-toggle]').forEach(button => {
      const dark = theme === 'dark';
      button.setAttribute('aria-pressed', String(dark));
      const label = dark ? 'Chuyển sang giao diện sáng' : 'Chuyển sang giao diện tối';
      button.setAttribute('aria-label', label); button.title = label;
    });
  };
  root.dataset.theme = read() || 'dark';

  function toggle(event) {
    const next = root.dataset.theme === 'dark' ? 'light' : 'dark';
    try { localStorage.setItem(KEY, next); } catch { /* private mode: still switch for this page */ }
    const still = !document.startViewTransition || matchMedia('(prefers-reduced-motion: reduce)').matches;
    if (still) { apply(next); return; }
    const rect = event.currentTarget.getBoundingClientRect();
    const x = rect.left + rect.width / 2, y = rect.top + rect.height / 2;
    const r = Math.hypot(Math.max(x, innerWidth - x), Math.max(y, innerHeight - y));
    root.classList.add('sn-theme-switching');
    const t = document.startViewTransition(() => apply(next));
    t.ready.then(() => root.animate(
      { clipPath: [`circle(0px at ${x}px ${y}px)`, `circle(${r}px at ${x}px ${y}px)`] },
      { duration: 620, easing: 'cubic-bezier(.22,.7,.18,1)', pseudoElement: '::view-transition-new(root)' }
    )).catch(() => {});
    t.finished.finally(() => root.classList.remove('sn-theme-switching'));
  }

  document.addEventListener('DOMContentLoaded', () => {
    apply(root.dataset.theme);
    document.querySelectorAll('[data-theme-toggle]').forEach(b => b.addEventListener('click', toggle));
  });
  /* Another tab changed the theme: follow it. */
  addEventListener('storage', e => { if (e.key === KEY && (e.newValue === 'light' || e.newValue === 'dark')) apply(e.newValue); });
})();
