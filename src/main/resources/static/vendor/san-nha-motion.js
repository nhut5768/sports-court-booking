/* Presentation only: entrance/scroll animations, header state, back-to-top, counters and button ripple.
 * Never changes data or submits anything. Content stays visible without JavaScript or with reduced motion. */
(() => {
  'use strict';
  const reduced = matchMedia('(prefers-reduced-motion: reduce)').matches;
  const body = document.body;
  if (!body) return;

  // Back to top (slanted, like the Fitness template) and compact header after scrolling.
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
    body.classList.toggle('sn-scrolled', scrollY > 40);
    top.classList.toggle('is-visible', scrollY > 600);
  };
  addEventListener('scroll', () => { if (!ticking) { ticking = true; requestAnimationFrame(onScroll); } }, {passive: true});
  onScroll();

  if (reduced) return;
  document.documentElement.classList.add('sn-motion');

  // Button ripple from the pointer position.
  document.addEventListener('pointerdown', event => {
    const button = event.target.closest('.btn');
    if (!button || button.disabled || button.getAttribute('aria-disabled') === 'true' || event.button !== 0 || !Element.prototype.animate) return;
    const box = button.getBoundingClientRect();
    const size = Math.max(box.width, box.height) * 2;
    const ripple = document.createElement('span');
    ripple.className = 'sn-ripple';
    ripple.setAttribute('aria-hidden', 'true');
    Object.assign(ripple.style, {width: size + 'px', height: size + 'px', left: (event.clientX - box.left - size / 2) + 'px', top: (event.clientY - box.top - size / 2) + 'px'});
    button.append(ripple);
    ripple.animate([{transform: 'scale(0)', opacity: .32}, {transform: 'scale(1)', opacity: 0}], {duration: 550, easing: 'ease-out'})
      .finished.catch(() => {}).finally(() => ripple.remove());
  });

  if (!('IntersectionObserver' in window)) return;

  // Count numbers up when a stat card scrolls into view ("180.000đ", "12").
  const counted = new WeakSet();
  const count = el => {
    if (counted.has(el)) return;
    counted.add(el);
    const match = /^(\D*)(\d{1,3}(?:\.\d{3})*|\d+)(\D*)$/.exec(el.textContent.trim());
    if (!match) return;
    const target = Number(match[2].replace(/\./g, ''));
    if (!Number.isFinite(target) || target === 0) return;
    const format = n => match[1] + n.toLocaleString('vi-VN') + match[3];
    const final = el.textContent;
    el.setAttribute('aria-label', final.trim());
    const start = performance.now(), duration = 1000;
    const step = now => {
      const t = Math.min(1, (now - start) / duration), eased = 1 - Math.pow(1 - t, 3);
      el.textContent = format(Math.round(target * eased));
      if (t < 1) requestAnimationFrame(step); else { el.textContent = final; el.removeAttribute('aria-label'); }
    };
    requestAnimationFrame(step);
  };

  // Reveal on scroll, staggered among siblings. Skips the hero, chat and menus.
  const REVEAL = [
    '.section-heading', '.court-card', '.sport-photo-card', '.step-grid > article', '.home-highlights > div',
    '.owner-invitation', '.surface', '.admin-card', '.search-panel', '.cf-card', '.match-card', '.editorial-note',
    '.owner-stat-card', '.admin-stats article', '.workspace-chart', '.owner-filter-panel', '.workspace-heading',
    '.owner-dashboard-heading', '.matches-heading', '.match-summary'
  ].join(',');
  const COUNTERS = '.owner-stat-card > strong, .admin-stats article strong, .metric-card strong';
  const observer = new IntersectionObserver(entries => {
    entries.forEach(entry => {
      if (!entry.isIntersecting) return;
      entry.target.classList.add('is-in');
      const delay = parseFloat(entry.target.style.getPropertyValue('--sn-delay')) || 0;
      setTimeout(() => entry.target.classList.add('sn-settled'), delay + 750);
      entry.target.querySelectorAll(COUNTERS).forEach(count);
      observer.unobserve(entry.target);
    });
  }, {threshold: .1, rootMargin: '0px 0px -40px 0px'});
  document.querySelectorAll(REVEAL).forEach(el => {
    if (el.closest('.discovery-hero, .sn-assistant, .workspace-nav, dialog, [role=dialog]') || el.parentElement.closest('.sn-reveal')) return;
    const siblings = [...el.parentElement.children].filter(child => child.matches(REVEAL));
    el.style.setProperty('--sn-delay', Math.min(Math.max(siblings.indexOf(el), 0), 6) * 90 + 'ms');
    el.classList.add('sn-reveal');
    observer.observe(el);
  });

  // 3D: the workspace menu flips in item by item.
  document.querySelectorAll('.workspace-nav nav a').forEach((a, i) => a.style.setProperty('--i', Math.min(i, 12)));

  // 3D: cards tilt towards a mouse pointer and catch a moving glare (not on touch screens).
  if (matchMedia('(hover: hover) and (pointer: fine)').matches) {
    const max = document.querySelector('.workspace-nav') ? 7 : 11;
    const TILT = '.court-card, .sport-photo-card, .step-grid > article, .home-highlights > div, .match-card, .owner-stat-card, .admin-stats article';
    document.querySelectorAll(TILT).forEach(el => {
      if (el.closest('.discovery-hero, .sn-assistant, dialog, [role=dialog]')) return;
      el.classList.add('sn-tilt');
      if (!el.classList.contains('sn-reveal')) el.classList.add('sn-settled');
      if (getComputedStyle(el).position === 'static') el.style.position = 'relative';
      const glare = document.createElement('span');
      glare.className = 'sn-glare';
      glare.setAttribute('aria-hidden', 'true');
      el.append(glare);
      let frame = 0, last = null;
      el.addEventListener('pointermove', event => {
        last = event;
        if (frame) return;
        frame = requestAnimationFrame(() => {
          frame = 0;
          const box = el.getBoundingClientRect();
          const x = Math.min(1, Math.max(0, (last.clientX - box.left) / box.width));
          const y = Math.min(1, Math.max(0, (last.clientY - box.top) / box.height));
          el.style.setProperty('--ry', ((x - .5) * 2 * max).toFixed(2) + 'deg');
          el.style.setProperty('--rx', ((.5 - y) * 2 * max).toFixed(2) + 'deg');
          el.style.setProperty('--gx', (x * 100).toFixed(1) + '%');
          el.style.setProperty('--gy', (y * 100).toFixed(1) + '%');
          el.classList.add('is-tilting');
        });
      });
      el.addEventListener('pointerleave', () => {
        cancelAnimationFrame(frame);
        frame = 0;
        el.classList.remove('is-tilting');
        el.style.removeProperty('--rx');
        el.style.removeProperty('--ry');
      });
    });
  }

  // 3D: a floating pitch with a bouncing ball in the home hero, following the pointer and the scroll.
  const hero = document.querySelector('.sn-home .discovery-hero');
  if (hero) {
    const scene = document.createElement('div');
    scene.className = 'sn-hero-3d';
    scene.setAttribute('aria-hidden', 'true');
    scene.innerHTML = '<div class="sn-stage"><div class="sn-court"><i class="sn-court-base"></i><i class="sn-court-scan"></i>'
      + '<i class="sn-court-box sn-court-box-a"></i><i class="sn-court-box sn-court-box-b"></i>'
      + '<i class="sn-court-goal sn-court-goal-a"></i><i class="sn-court-goal sn-court-goal-b"></i><i class="sn-ball-shadow"></i></div>'
      + '<i class="sn-ball"></i><i class="sn-shard sn-shard-1"></i><i class="sn-shard sn-shard-2"></i>'
      + '<i class="sn-shard sn-shard-3"></i><i class="sn-shard sn-shard-4"></i></div>';
    const content = hero.querySelector(':scope > .discovery-hero-content');
    if (content) hero.insertBefore(scene, content); else hero.append(scene);
    hero.addEventListener('pointermove', event => {
      const box = hero.getBoundingClientRect();
      scene.style.setProperty('--px', (((event.clientX - box.left) / box.width - .5) * 2).toFixed(3));
      scene.style.setProperty('--py', (((event.clientY - box.top) / box.height - .5) * 2).toFixed(3));
    });
    hero.addEventListener('pointerleave', () => { scene.style.setProperty('--px', 0); scene.style.setProperty('--py', 0); });
    let pending = false;
    const parallax = () => { pending = false; hero.style.setProperty('--hy', Math.round(Math.min(scrollY, 800))); };
    addEventListener('scroll', () => { if (!pending) { pending = true; requestAnimationFrame(parallax); } }, {passive: true});
    parallax();
  }
})();
