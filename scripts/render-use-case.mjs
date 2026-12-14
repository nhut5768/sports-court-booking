// Vẽ sơ đồ use case từ docs/use-case/*.puml ra SVG (và PNG nếu có Chrome/Edge), cùng phong cách với bộ sơ đồ của nhóm.
// Chỉ hiểu tập con PlantUML dùng trong thư mục đó: actor, usecase trong rectangle, "--", "--|>", ".> : <<include>>/<<extend>>".
// Dùng: node scripts/render-use-case.mjs docs/use-case/01-tong-quan.puml [...]
import { readFileSync, writeFileSync, existsSync, mkdtempSync, rmSync } from 'node:fs';
import { execFileSync } from 'node:child_process';
import { tmpdir } from 'node:os';
import { join, resolve } from 'node:path';
import { pathToFileURL } from 'node:url';

const INK = '#13261e', LINE = '#4a5a52', GREEN = '#1a7a55', FRAME = '#7a8580';
const FONT = "'Be Vietnam Pro', 'Segoe UI', system-ui, sans-serif";
const ROW = 74, EH = 56, FS = 15;

function parse(text) {
  const actors = [], usecases = [], links = [], rels = [], gens = [];
  let system = 'Hệ thống';
  const right = new Set(); // chú thích PlantUML "' layout: right <alias>" đặt tác nhân người sang bên phải
  for (const raw of text.split(/\r?\n/)) {
    const line = raw.trim();
    let m;
    if ((m = line.match(/^'\s*layout:\s*right\s+(\w+)/))) right.add(m[1]);
    else if ((m = line.match(/^actor\s+"([^"]+)"\s+as\s+(\w+)(\s+<<.+>>)?/))) actors.push({ name: m[1], id: m[2], system: !!m[3] });
    else if ((m = line.match(/^rectangle\s+"([^"]+)"/))) system = m[1];
    else if ((m = line.match(/^usecase\s+"([^"]+)"\s+as\s+(\w+)/))) usecases.push({ label: m[1], id: m[2] });
    else if ((m = line.match(/^(\w+)\s+--\|>\s+(\w+)$/))) gens.push({ child: m[1], parent: m[2] });
    else if ((m = line.match(/^(\w+)\s+--\s+(\w+)$/))) links.push([m[1], m[2]]);
    else if ((m = line.match(/^(\w+)\s+\.>\s+(\w+)\s*:\s*<<(include|extend)>>/))) rels.push({ from: m[1], to: m[2], kind: m[3] });
  }
  for (const a of actors) a.side = a.system || right.has(a.id) ? 'right' : 'left';
  return { actors, usecases, links, rels, gens, system };
}

const esc = s => s.replace(/&/g, '&amp;').replace(/</g, '&lt;').replace(/>/g, '&gt;').replace(/"/g, '&quot;');
const textWidth = s => s.length * FS * 0.54;
function wrap(s, max) {
  const out = []; let cur = '';
  for (const w of s.split(' ')) {
    if (cur && (cur + ' ' + w).length > max) { out.push(cur); cur = w; } else cur = cur ? cur + ' ' + w : w;
  }
  if (cur) out.push(cur);
  return out;
}

function layout(d) {
  const actorById = new Map(d.actors.map(a => [a.id, a]));
  const ucById = new Map(d.usecases.map(u => [u.id, u]));
  const actorLinks = d.links.map(([a, b]) => actorById.has(a) ? { actor: a, uc: b } : { actor: b, uc: a });
  const hasRel = d.rels.length > 0;
  const second = new Set();
  for (const r of d.rels) second.add(r.kind === 'include' ? r.to : r.from);
  if (hasRel) for (const u of d.usecases) {
    const ls = actorLinks.filter(l => l.uc === u.id);
    if (ls.length && ls.every(l => actorById.get(l.actor).system)) second.add(u.id);
  }
  const col1 = d.usecases.filter(u => !second.has(u.id)), col2 = d.usecases.filter(u => second.has(u.id));
  // Mỗi use case cột 1 nằm cùng hàng với use case include/extend đầu tiên của nó; có nhiều thì cột 1 chừa hàng trống.
  col1.forEach(u => { u.col = 1; });
  col2.forEach(u => { u.col = 2; });
  // Use case dùng chung (nhiều use case include nó) đứng ngang use case gốc ở giữa, mũi tên tỏa đều lên và xuống.
  const partnerOf = u => {
    const ps = d.rels.filter(r => (r.kind === 'include' ? r.to : r.from) === u.id)
      .map(r => ucById.get(r.kind === 'include' ? r.from : r.to)).filter(p => p && p.col === 1);
    return ps.length ? ps[Math.floor((ps.length - 1) / 2)] : null;
  };
  let cursor = 0;
  for (const u of col1) {
    u.row = cursor;
    const mine = col2.filter(v => partnerOf(v) === u);
    mine.forEach((v, i) => { v.row = cursor + i; });
    cursor += Math.max(1, mine.length);
  }
  for (const v of col2) if (v.row === undefined) v.row = cursor++;
  const rows = Math.max(...d.usecases.map(u => u.row + 1));
  const w1 = Math.max(...col1.map(u => textWidth(u.label))) + 64;
  const w2 = col2.length ? Math.max(...col2.map(u => textWidth(u.label))) + 64 : 0;
  const left = d.actors.filter(a => a.side === 'left'), right = d.actors.filter(a => a.side === 'right');
  const leftZone = 220, rightZone = right.length ? 220 : 0;
  const bx = 24 + leftZone, by = 24, top = by + 64;
  const c1 = bx + 32 + w1 / 2;
  const c2 = col2.length ? c1 + w1 / 2 + 110 + w2 / 2 : 0;
  const bw = (col2.length ? c2 + w2 / 2 : c1 + w1 / 2) + 32 - bx;
  const bh = 64 + rows * ROW + 8;
  const W = bx + bw + (rightZone ? 40 + rightZone : 0) + 24;
  const H = by + bh + 24;
  for (const u of d.usecases) { u.cx = u.col === 1 ? c1 : c2; u.cy = top + u.row * ROW + EH / 2; u.rx = (u.col === 1 ? w1 : w2) / 2; u.ry = EH / 2; }
  const place = (list, x, minGap) => {
    for (const a of list) {
      const ys = actorLinks.filter(l => l.actor === a.id).map(l => ucById.get(l.uc).cy);
      a.y = ys.length ? ys.reduce((s, v) => s + v, 0) / ys.length : top + 40;
      a.x = x;
    }
    for (const g of d.gens) { // cha đứng trên con
      const c = actorById.get(g.child), p = actorById.get(g.parent);
      if (c && p && list.includes(c) && p.y > c.y) [p.y, c.y] = [c.y, p.y];
    }
    const sorted = [...list].sort((a, b) => a.y - b.y);
    let prev = -Infinity;
    for (const a of sorted) { a.y = Math.max(a.y, prev + minGap, top + 50); prev = a.y; }
    const over = prev - (H - 90);
    if (over > 0) for (const a of sorted) a.y -= over;
  };
  place(left, 24 + 70, 150);
  place(right, bx + bw + 40 + rightZone / 2, 120);
  return { W, H, bx, by, bw, bh, actorById, ucById, actorLinks };
}

function render(d, title) {
  const L = layout(d);
  const out = [];
  out.push(`<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 ${Math.ceil(L.W)} ${Math.ceil(L.H)}" width="${Math.ceil(L.W)}" height="${Math.ceil(L.H)}" role="img" aria-label="${esc(title)}" font-family="${esc(FONT)}">`);
  out.push(`<defs><marker id="open" viewBox="0 0 12 12" refX="11" refY="6" markerWidth="12" markerHeight="12" orient="auto-start-reverse"><path d="M1 1L11 6L1 11" fill="none" stroke="${GREEN}" stroke-width="1.6"/></marker>`
    + `<marker id="gen" viewBox="0 0 14 14" refX="13" refY="7" markerWidth="14" markerHeight="14" orient="auto"><path d="M1 1L13 7L1 13z" fill="#fff" stroke="${LINE}" stroke-width="1.3"/></marker></defs>`);
  out.push(`<rect width="100%" height="100%" fill="#fff"/>`);
  out.push(`<rect x="${L.bx}" y="${L.by}" width="${L.bw}" height="${L.bh}" rx="12" fill="none" stroke="${FRAME}" stroke-width="1.5"/>`);
  out.push(`<text x="${L.bx + 24}" y="${L.by + 34}" font-size="17" font-weight="700" fill="${INK}">${esc(d.system)}</text>`);
  const edge = (u, px, py) => { const vx = px - u.cx, vy = py - u.cy; const s = 1 / Math.sqrt((vx / u.rx) ** 2 + (vy / u.ry) ** 2); return [u.cx + vx * s, u.cy + vy * s]; };
  const anchor = a => a.system ? [a.x - 95, a.y] : a.side === 'right' ? [a.x - 30, a.y - 18] : [a.x + 30, a.y - 18];
  for (const l of L.actorLinks) {
    const a = L.actorById.get(l.actor), u = L.ucById.get(l.uc);
    // Đầu nối là đỉnh trái (tác nhân bên trái) hoặc đỉnh phải của elip: đường nối không cắt qua elip khác cùng cột.
    const [ax, ay] = anchor(a); const ex = a.side === 'right' ? u.cx + u.rx : u.cx - u.rx, ey = u.cy;
    out.push(`<line x1="${ax.toFixed(1)}" y1="${ay.toFixed(1)}" x2="${ex.toFixed(1)}" y2="${ey.toFixed(1)}" stroke="${LINE}" stroke-width="1.2"/>`);
  }
  for (const u of d.usecases) {
    out.push(`<ellipse cx="${u.cx}" cy="${u.cy}" rx="${u.rx}" ry="${u.ry}" fill="#fff" stroke="${INK}" stroke-width="1.6"/>`);
    out.push(`<text x="${u.cx}" y="${u.cy + FS / 3}" text-anchor="middle" font-size="${FS}" fill="${INK}">${esc(u.label)}</text>`);
  }
  for (const r of d.rels) {
    const a = L.ucById.get(r.from), b = L.ucById.get(r.to);
    const [x1, y1] = edge(a, b.cx, b.cy), [x2, y2] = edge(b, a.cx, a.cy);
    out.push(`<line x1="${x1.toFixed(1)}" y1="${y1.toFixed(1)}" x2="${x2.toFixed(1)}" y2="${y2.toFixed(1)}" stroke="${GREEN}" stroke-width="1.5" stroke-dasharray="7 6" marker-end="url(#open)"/>`);
    const mx = (x1 + x2) / 2, my = (y1 + y2) / 2;
    const label = `«${r.kind}»`, lw = label.length * 7.4 + 8;
    out.push(`<rect x="${(mx - lw / 2).toFixed(1)}" y="${(my - 19).toFixed(1)}" width="${lw.toFixed(1)}" height="18" fill="#fff"/>`);
    out.push(`<text x="${mx.toFixed(1)}" y="${(my - 5).toFixed(1)}" text-anchor="middle" font-size="13" font-style="italic" fill="${GREEN}">${label}</text>`);
  }
  for (const g of d.gens) {
    const c = L.actorById.get(g.child), p = L.actorById.get(g.parent);
    if (!c || !p) continue;
    const pLines = wrap(p.name, 16).length;
    out.push(`<line x1="${c.x}" y1="${c.y - 58}" x2="${p.x}" y2="${p.y + 50 + pLines * 18}" stroke="${LINE}" stroke-width="1.3" marker-end="url(#gen)"/>`);
  }
  for (const a of d.actors) {
    if (a.system) {
      const lines = wrap(a.name, 22), w = 190, h = 34 + lines.length * 19;
      out.push(`<rect x="${a.x - w / 2}" y="${a.y - h / 2}" width="${w}" height="${h}" rx="8" fill="#eef4f0" stroke="${INK}" stroke-width="1.4"/>`);
      out.push(`<text x="${a.x}" y="${a.y - h / 2 + 20}" text-anchor="middle" font-size="12" font-style="italic" fill="${GREEN}">«hệ thống»</text>`);
      lines.forEach((t, i) => out.push(`<text x="${a.x}" y="${a.y - h / 2 + 40 + i * 19}" text-anchor="middle" font-size="15" font-weight="700" fill="${INK}">${esc(t)}</text>`));
    } else {
      const { x, y } = a;
      out.push(`<g fill="none" stroke="${INK}" stroke-width="2"><circle cx="${x}" cy="${y - 44}" r="13" fill="#fff"/><line x1="${x}" y1="${y - 31}" x2="${x}" y2="${y + 6}"/><line x1="${x - 22}" y1="${y - 18}" x2="${x + 22}" y2="${y - 18}"/><line x1="${x}" y1="${y + 6}" x2="${x - 17}" y2="${y + 32}"/><line x1="${x}" y1="${y + 6}" x2="${x + 17}" y2="${y + 32}"/></g>`);
      wrap(a.name, 16).forEach((t, i) => out.push(`<text x="${x}" y="${y + 56 + i * 18}" text-anchor="middle" font-size="15" font-weight="700" fill="${INK}" stroke="#fff" stroke-width="6" paint-order="stroke">${esc(t)}</text>`));
    }
  }
  out.push('</svg>');
  return { svg: out.join('\n'), W: Math.ceil(L.W), H: Math.ceil(L.H) };
}

function browser() {
  const list = [process.env.CHROME, 'C:/Program Files/Google/Chrome/Application/chrome.exe', 'C:/Program Files (x86)/Microsoft/Edge/Application/msedge.exe', '/usr/bin/google-chrome', '/usr/bin/chromium'];
  return list.find(p => p && existsSync(p));
}

const files = process.argv.slice(2);
if (!files.length) { console.error('Dùng: node scripts/render-use-case.mjs <file.puml> ...'); process.exit(1); }
const chrome = browser();
for (const f of files) {
  const d = parse(readFileSync(f, 'utf8'));
  const actorNames = d.actors.map(a => a.name).join(', ');
  const { svg, W, H } = render(d, `${d.usecases.length} use case. Tác nhân: ${actorNames}.`);
  const base = f.replace(/\.puml$/, '');
  writeFileSync(base + '.svg', '<?xml version="1.0" encoding="UTF-8"?>\n' + svg + '\n');
  if (!chrome) { console.log(`${base}.svg (không tìm thấy Chrome/Edge nên bỏ qua PNG)`); continue; }
  const dir = mkdtempSync(join(tmpdir(), 'uc-'));
  const html = join(dir, 'p.html');
  writeFileSync(html, `<!doctype html><meta charset="utf-8"><style>html,body{margin:0;background:#fff}svg{display:block}</style>${svg}`);
  execFileSync(chrome, ['--headless=new', '--disable-gpu', '--hide-scrollbars', '--force-device-scale-factor=2', `--window-size=${W},${H}`, `--screenshot=${resolve(base + '.png')}`, pathToFileURL(html).href], { stdio: 'ignore' });
  rmSync(dir, { recursive: true, force: true });
  console.log(`${base}.svg, ${base}.png (${W}x${H})`);
}
