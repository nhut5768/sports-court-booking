/* Seasonal weather layer (presentation only): snow for Christmas, apricot/peach blossoms around Tet,
 * spring petals, summer light, rainy-season drizzle and autumn leaves, chosen from the date in Vietnam.
 * Drawn on one canvas that never takes clicks; off with prefers-reduced-motion, in print, and by the
 * visitor's own toggle (remembered in localStorage). ?mua=tuyet|tet|xuan|nang|mua|thu|tat previews a season. */
(() => {
  'use strict';
  if (matchMedia('(prefers-reduced-motion: reduce)').matches || !document.body) return;
  const STORE = 'sn-season-off';
  // Tet (first day of the lunar year) for the coming years.
  const TET = ['2027-02-06', '2028-01-26', '2029-02-13', '2030-02-03', '2031-01-23'];
  const SEASONS = {
    tuyet: {label: 'tuyết rơi', kind: 'snow'},
    tet: {label: 'hoa Tết', kind: 'blossom'},
    xuan: {label: 'cánh hoa xuân', kind: 'petal'},
    nang: {label: 'nắng hè', kind: 'sun'},
    mua: {label: 'mưa', kind: 'rain'},
    thu: {label: 'lá thu', kind: 'leaf'}
  };

  const today = () => {
    const [y, m, d] = new Date().toLocaleDateString('en-CA', {timeZone: 'Asia/Ho_Chi_Minh'}).split('-').map(Number);
    return {y, m, d, time: Date.UTC(y, m - 1, d)};
  };
  const pick = () => {
    const forced = new URLSearchParams(location.search).get('mua');
    if (forced === 'tat') return null;
    if (forced && SEASONS[forced]) return forced;
    const {m, time} = today();
    const day = 86400000;
    if (TET.some(t => { const tet = Date.parse(t + 'T00:00:00Z'); return time >= tet - 21 * day && time <= tet + 10 * day; })) return 'tet';
    if (m === 12) return 'tuyet';
    if (m <= 3) return 'xuan';
    if (m <= 5) return 'nang';
    if (m <= 8) return 'mua';
    return 'thu';
  };
  const key = pick();
  if (!key) return;
  const season = SEASONS[key];
  const workspace = !!document.querySelector('.workspace-nav');

  // Visitor toggle, bottom left.
  const toggle = document.createElement('button');
  toggle.type = 'button';
  toggle.className = 'sn-season-toggle sn-season-' + season.kind;
  toggle.innerHTML = '<span class="sn-season-icon" aria-hidden="true"></span><span class="sn-season-text"></span>';
  document.body.append(toggle);

  const canvas = document.createElement('canvas');
  canvas.className = 'sn-season-canvas';
  canvas.setAttribute('aria-hidden', 'true');
  document.body.append(canvas);
  const ctx = canvas.getContext('2d');
  if (!ctx) { toggle.remove(); canvas.remove(); return; }

  let width = 0, height = 0, ratio = 1, particles = [], frame = 0, last = 0, running = false;
  const rand = (a, b) => a + Math.random() * (b - a);
  const BLOSSOM = ['#ffd23f', '#ffc41a', '#ffb3cf', '#ff8fb8', '#ffe27a'];
  const PETAL = ['#ffc8dd', '#ffafcc', '#fde2e4', '#ffd6e0'];
  const LEAF = ['#d9822b', '#c0592b', '#e3a33b', '#a8471f', '#cf9a2e'];

  const make = (fresh) => {
    const p = {x: rand(0, width), y: fresh ? rand(-height, height) : rand(-60, -10), r: 0, vx: 0, vy: 0, a: rand(0, Math.PI * 2), va: 0, sway: rand(0, Math.PI * 2), o: 1};
    switch (season.kind) {
      case 'snow': p.r = rand(1.2, 3.8); p.vy = rand(.35, 1.1) + p.r * .12; p.vx = rand(-.2, .2); p.o = rand(.55, .95); break;
      case 'blossom': p.r = rand(5, 9); p.vy = rand(.5, 1.1); p.va = rand(-.025, .025); p.c = BLOSSOM[(Math.random() * BLOSSOM.length) | 0]; p.flower = Math.random() < .45; break;
      case 'petal': p.r = rand(4, 7); p.vy = rand(.45, .95); p.va = rand(-.03, .03); p.c = PETAL[(Math.random() * PETAL.length) | 0]; break;
      case 'leaf': p.r = rand(6, 11); p.vy = rand(.6, 1.3); p.va = rand(-.035, .035); p.c = LEAF[(Math.random() * LEAF.length) | 0]; break;
      case 'rain': p.r = rand(12, 24); p.vy = rand(9, 14); p.vx = -p.vy * .18; p.o = rand(.18, .4); break;
      case 'sun': p.r = rand(2, 6); p.y = fresh ? rand(0, height) : height + 10; p.vy = -rand(.15, .45); p.vx = rand(-.15, .15); p.o = rand(.15, .55); break;
    }
    return p;
  };
  const density = {snow: 1, blossom: .38, petal: .32, leaf: .28, rain: .9, sun: .3}[season.kind];
  const resize = () => {
    ratio = Math.min(devicePixelRatio || 1, 2);
    width = innerWidth; height = innerHeight;
    canvas.width = width * ratio; canvas.height = height * ratio;
    canvas.style.width = width + 'px'; canvas.style.height = height + 'px';
    ctx.setTransform(ratio, 0, 0, ratio, 0, 0);
    const target = Math.round(Math.min(150, width * height / 9000) * density * (workspace ? .45 : 1) * (width < 640 ? .6 : 1));
    while (particles.length < target) particles.push(make(true));
    particles.length = target;
  };

  const drawPetal = (p) => {
    ctx.save(); ctx.translate(p.x, p.y); ctx.rotate(p.a); ctx.scale(1, .55 + .45 * Math.abs(Math.sin(p.sway)));
    ctx.fillStyle = p.c; ctx.beginPath(); ctx.ellipse(0, 0, p.r, p.r * .6, 0, 0, Math.PI * 2); ctx.fill(); ctx.restore();
  };
  const drawFlower = (p) => {
    ctx.save(); ctx.translate(p.x, p.y); ctx.rotate(p.a); ctx.fillStyle = p.c;
    for (let i = 0; i < 5; i++) { ctx.rotate(Math.PI * 2 / 5); ctx.beginPath(); ctx.ellipse(0, -p.r * .55, p.r * .42, p.r * .6, 0, 0, Math.PI * 2); ctx.fill(); }
    ctx.fillStyle = '#c0392b'; ctx.beginPath(); ctx.arc(0, 0, p.r * .22, 0, Math.PI * 2); ctx.fill(); ctx.restore();
  };
  const drawLeaf = (p) => {
    ctx.save(); ctx.translate(p.x, p.y); ctx.rotate(p.a); ctx.scale(1, .5 + .5 * Math.abs(Math.cos(p.sway)));
    ctx.fillStyle = p.c; ctx.beginPath(); ctx.moveTo(0, -p.r);
    ctx.quadraticCurveTo(p.r * .8, 0, 0, p.r); ctx.quadraticCurveTo(-p.r * .8, 0, 0, -p.r); ctx.fill();
    ctx.strokeStyle = 'rgba(80,30,10,.45)'; ctx.lineWidth = 1; ctx.beginPath(); ctx.moveTo(0, -p.r); ctx.lineTo(0, p.r); ctx.stroke(); ctx.restore();
  };

  const step = (now) => {
    frame = requestAnimationFrame(step);
    const dt = Math.min(3, (now - (last || now)) / 16.7); last = now;
    ctx.clearRect(0, 0, width, height);
    if (season.kind === 'rain') { ctx.strokeStyle = 'rgba(174,194,224,1)'; ctx.lineWidth = 1.1; ctx.lineCap = 'round'; }
    for (let i = 0; i < particles.length; i++) {
      const p = particles[i];
      p.sway += .02 * dt; p.a += p.va * dt;
      p.x += (p.vx + Math.sin(p.sway) * (season.kind === 'snow' ? .35 : season.kind === 'rain' || season.kind === 'sun' ? 0 : .8)) * dt;
      p.y += p.vy * dt;
      const out = p.vy > 0 ? p.y > height + 30 : p.y < -20;
      if (out || p.x < -40 || p.x > width + 40) { particles[i] = make(false); continue; }
      switch (season.kind) {
        case 'snow':
          ctx.globalAlpha = p.o; ctx.fillStyle = '#f6faff'; ctx.shadowColor = 'rgba(110,145,200,.95)'; ctx.shadowBlur = 6;
          ctx.beginPath(); ctx.arc(p.x, p.y, p.r, 0, Math.PI * 2); ctx.fill(); ctx.shadowBlur = 0; break;
        case 'rain':
          ctx.globalAlpha = p.o; ctx.beginPath(); ctx.moveTo(p.x, p.y); ctx.lineTo(p.x + p.vx * 1.6, p.y + p.r); ctx.stroke(); break;
        case 'sun': {
          ctx.globalAlpha = p.o * (.6 + .4 * Math.sin(p.sway * 2));
          const g = ctx.createRadialGradient(p.x, p.y, 0, p.x, p.y, p.r * 3);
          g.addColorStop(0, 'rgba(255,236,150,1)'); g.addColorStop(1, 'rgba(255,200,60,0)');
          ctx.fillStyle = g; ctx.beginPath(); ctx.arc(p.x, p.y, p.r * 3, 0, Math.PI * 2); ctx.fill(); break;
        }
        case 'leaf': ctx.globalAlpha = .9; drawLeaf(p); break;
        case 'blossom': ctx.globalAlpha = .92; if (p.flower) drawFlower(p); else drawPetal(p); break;
        default: ctx.globalAlpha = .85; drawPetal(p);
      }
    }
    ctx.globalAlpha = 1;
  };

  const start = () => { if (running) return; running = true; last = 0; canvas.hidden = false; frame = requestAnimationFrame(step); };
  const stop = () => { running = false; cancelAnimationFrame(frame); ctx.clearRect(0, 0, width, height); canvas.hidden = true; };
  let off = false;
  try { off = localStorage.getItem(STORE) === key; } catch (e) { /* storage blocked: keep the default */ }
  const render = () => {
    toggle.setAttribute('aria-pressed', String(!off));
    toggle.querySelector('.sn-season-text').textContent = (off ? 'Bật ' : 'Tắt ') + season.label;
    toggle.title = (off ? 'Bật' : 'Tắt') + ' hiệu ứng ' + season.label;
    document.documentElement.dataset.season = off ? '' : key;
    if (off || document.hidden) stop(); else start();
  };
  toggle.addEventListener('click', () => {
    off = !off;
    try { if (off) localStorage.setItem(STORE, key); else localStorage.removeItem(STORE); } catch (e) { /* ignore */ }
    render();
  });
  document.addEventListener('visibilitychange', render);
  let resizeTimer = 0;
  addEventListener('resize', () => { clearTimeout(resizeTimer); resizeTimer = setTimeout(resize, 150); }, {passive: true});
  resize();
  render();
})();

/* Chat mascot: greeting per role, and eyes that follow the pointer (presentation only). */
(() => {
  'use strict';
  const launch = document.querySelector('.sn-assistant > .sn-chat-launch');
  const bubble = launch && launch.querySelector('.sn-chat-bubble');
  if (bubble && launch.closest('.sn-assistant').dataset.role === 'OWNER') bubble.textContent = 'Chào chủ sân! Cần hỗ trợ?';
  if (!launch || matchMedia('(prefers-reduced-motion: reduce)').matches || !matchMedia('(hover: hover)').matches) return;
  let frame = 0, x = 0, y = 0;
  document.addEventListener('pointermove', event => {
    x = event.clientX; y = event.clientY;
    if (frame) return;
    frame = requestAnimationFrame(() => {
      frame = 0;
      const box = launch.getBoundingClientRect();
      const dx = x - (box.left + box.width / 2), dy = y - (box.top + box.height / 2);
      const length = Math.hypot(dx, dy) || 1, reach = Math.min(1, length / 300);
      launch.style.setProperty('--ex', (dx / length * 3 * reach).toFixed(2) + 'px');
      launch.style.setProperty('--ey', (dy / length * 2.4 * reach).toFixed(2) + 'px');
    });
  }, {passive: true});
})();
