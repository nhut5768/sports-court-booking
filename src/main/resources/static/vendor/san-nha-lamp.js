/*
 * Sân Nhà: desk lamp on the login and register pages.
 * A small lamp sits in the top corner of the form card and lights it. Pull its cord
 * (drag down and let go, click, or Enter/Space) to switch it; focusing the form turns
 * it on, and it switches on by itself shortly after the page opens, so nobody has to
 * fill in a dim form. Without JavaScript the pages keep their normal look.
 */
(() => {
  const layout = document.querySelector('.login-page .login-layout');
  const panel = layout && layout.querySelector('.login-panel');
  if (!panel) return;
  const body = document.body;
  const reduce = window.matchMedia('(prefers-reduced-motion: reduce)').matches;

  // The page's own court photo becomes the background behind everything.
  const photo = layout.querySelector('.login-sports-visual img');
  if (photo) {
    const src = photo.currentSrc || photo.getAttribute('src');
    body.style.setProperty('--lamp-photo', `url("${src}")`);
  }
  body.classList.add('sn-lamp');

  const svg = `
<svg class="lamp-svg" viewBox="0 0 120 150" aria-hidden="true" focusable="false">
  <ellipse cx="42" cy="142" rx="30" ry="5" fill="#02100b" opacity=".55"/>
  <ellipse cx="42" cy="138" rx="25" ry="4.5" fill="#1d382c" stroke="#3b5a4c"/>
  <line x1="42" y1="135" x2="30" y2="84" stroke="#6f8f80" stroke-width="4" stroke-linecap="round"/>
  <line x1="30" y1="84" x2="58" y2="44" stroke="#6f8f80" stroke-width="3.6" stroke-linecap="round"/>
  <circle cx="42" cy="134" r="3.4" fill="#0e2119" stroke="#c8f169" stroke-opacity=".7" stroke-width="1.4"/>
  <circle cx="30" cy="84" r="3.8" fill="#0e2119" stroke="#c8f169" stroke-opacity=".8" stroke-width="1.6"/>
  <circle cx="58" cy="44" r="3.2" fill="#0e2119" stroke="#c8f169" stroke-opacity=".8" stroke-width="1.4"/>
  <g transform="translate(74 56) rotate(-62)">
    <ellipse class="lamp-halo" cx="0" cy="5" rx="30" ry="13"/>
    <path d="M-25 0 Q-23 -29 0 -31 Q23 -29 25 0 Z" fill="#24443a" stroke="#56786a" stroke-width="1"/>
    <path d="M-15 -20 Q-7 -27 4 -28" fill="none" stroke="#ffffff38" stroke-width="1.6" stroke-linecap="round"/>
    <ellipse class="lamp-mouth" cx="0" cy="0" rx="25" ry="5.2" stroke="#56786a" stroke-width="1"/>
    <ellipse class="lamp-bulb" cx="0" cy="1.2" rx="10" ry="3.2"/>
  </g>
</svg>`;

  const lamp = document.createElement('div');
  lamp.className = 'lamp';
  lamp.innerHTML = `${svg}<button type="button" class="lamp-cord" aria-pressed="false" aria-label="Bật đèn"><span class="lamp-string"></span><span class="lamp-knob"></span></button>`;
  const beam = document.createElement('div');
  beam.className = 'lamp-beam';
  beam.setAttribute('aria-hidden', 'true');
  beam.innerHTML = '<div class="lamp-beam-shape"><i></i><i></i><i></i><i></i><i></i></div>';
  // Appended last so keyboard users reach the form before the cord.
  panel.append(beam, lamp);

  const cord = lamp.querySelector('.lamp-cord');
  let on = false;
  const set = v => {
    on = v;
    body.classList.toggle('sn-lamp-on', v);
    cord.setAttribute('aria-pressed', String(v));
    cord.setAttribute('aria-label', v ? 'Tắt đèn' : 'Bật đèn');
  };
  const tug = () => {
    cord.style.transform = 'translateY(14px)';
    setTimeout(() => { cord.style.transform = ''; }, 140);
  };

  let startY = null, pulled = 0, moved = false;
  cord.addEventListener('pointerdown', e => {
    startY = e.clientY; pulled = 0; moved = false;
    cord.classList.add('dragging');
    cord.setPointerCapture(e.pointerId);
  });
  cord.addEventListener('pointermove', e => {
    if (startY === null) return;
    pulled = Math.max(0, Math.min(46, e.clientY - startY));
    if (pulled > 4) moved = true;
    cord.style.transform = `translateY(${pulled}px)`;
  });
  const release = () => {
    if (startY === null) return;
    startY = null;
    cord.classList.remove('dragging');
    cord.style.transform = '';
    if (!moved) tug();
    set(!on);
  };
  cord.addEventListener('pointerup', release);
  cord.addEventListener('pointercancel', () => { startY = null; cord.classList.remove('dragging'); cord.style.transform = ''; });
  // Pointer presses are handled above; keyboard presses arrive as a click with detail 0.
  cord.addEventListener('click', e => { if (e.detail === 0) { tug(); set(!on); } });

  panel.addEventListener('focusin', e => { if (!on && e.target !== cord) set(true); });

  if (reduce) { set(true); return; }
  // Switch on by itself after a moment, with a short flicker.
  setTimeout(() => {
    if (on) return;
    set(true);
    setTimeout(() => set(false), 90);
    setTimeout(() => set(true), 180);
  }, 900);
})();
