// Vẽ sơ đồ hoạt động (có làn), sơ đồ luồng dữ liệu (DFD) và sơ đồ thực thể liên kết (ERD) từ docs/use-case/nguon/*.json
// ra SVG và PNG (PNG cần Chrome hoặc Edge), cùng phong cách với sơ đồ use case (scripts/render-use-case.mjs).
// Dùng: node scripts/render-diagrams.mjs docs/use-case/nguon/10-hd-dat-san.json [...]
// Mỗi tệp JSON có "kind": "activity" | "dfd" | "erd"; vị trí các hình do người vẽ đặt trong tệp để sơ đồ dễ đọc.
import { readFileSync, writeFileSync, existsSync, mkdtempSync, rmSync } from 'node:fs';
import { execFileSync } from 'node:child_process';
import { tmpdir } from 'node:os';
import { join, resolve, basename, dirname } from 'node:path';
import { pathToFileURL } from 'node:url';

const INK = '#13261e', LINE = '#4a5a52', GREEN = '#1a7a55', DARK = '#0f5c45', FRAME = '#7a8580', TINT = '#eef4f0';
const FONT = "'Be Vietnam Pro', 'Segoe UI', system-ui, sans-serif";
const esc = s => String(s).replace(/&/g, '&amp;').replace(/</g, '&lt;').replace(/>/g, '&gt;').replace(/"/g, '&quot;');
const charW = size => size * 0.52;
function wrap(text, maxChars) {
  const out = [];
  for (const para of String(text).split('\n')) {
    let cur = '';
    for (const w of para.split(' ')) {
      if (cur && (cur + ' ' + w).length > maxChars) { out.push(cur); cur = w; } else cur = cur ? cur + ' ' + w : w;
    }
    out.push(cur);
  }
  return out;
}
const textLines = (lines, x, y, size, opts = '') => lines.map((t, i) => `<text x="${r(x)}" y="${r(y + i * size * 1.3)}" text-anchor="middle" font-size="${size}" fill="${INK}" ${opts}>${esc(t)}</text>`).join('');
const r = v => Math.round(v * 10) / 10;
const pathD = pts => 'M' + pts.map(p => `${r(p[0])} ${r(p[1])}`).join('L');
function arrowDefs() {
  return `<defs><marker id="arr" viewBox="0 0 10 10" refX="9.5" refY="5" markerWidth="9" markerHeight="9" orient="auto-start-reverse"><path d="M0 0L10 5L0 10z" fill="${INK}"/></marker></defs>`;
}
// Nhãn trên đường nối: nền trắng để không bị nét vẽ cắt ngang.
function label(text, x, y, anchor = 'middle', size = 12.5, color = INK, maxChars = 28) {
  const lines = wrap(text, maxChars);
  const w = Math.max(...lines.map(l => l.length)) * charW(size) + 8, h = lines.length * size * 1.3 + 4;
  const x0 = anchor === 'middle' ? x - w / 2 : anchor === 'start' ? x - 4 : x - w + 4;
  return `<rect x="${r(x0)}" y="${r(y - size - 1)}" width="${r(w)}" height="${r(h)}" fill="#fff"/>`
    + lines.map((t, i) => `<text x="${r(x)}" y="${r(y + i * size * 1.3)}" text-anchor="${anchor}" font-size="${size}" fill="${color}">${esc(t)}</text>`).join('');
}

// ---------- Sơ đồ hoạt động ----------
// Toạ độ: hàng "row" (có thể lẻ, 0.5 là nửa hàng), cột theo làn "lane" và độ lệch "dx" trong làn.
// Đường nối: mặc định từ đáy hình đi xuống đỉnh hình kế; "route" cho các đường rẽ:
//   {"exit":"left|right|bottom","x":"L0L+24"} đi ngang ra kênh dọc x rồi vào cạnh bên của hình đích (vòng lặp);
//   {"exit":"bottom","y":"r9.5"} đi xuống tới độ cao y rồi ngang tới hình đích và xuống vào đỉnh;
//   {"exit":"left|right"} đi ngang ra rồi xuống/lên vào hình đích; cùng hàng thì vào thẳng cạnh đối diện.
function activity(spec) {
  const ROW = spec.rowHeight || 92, HEAD = 52, TOP = 24 + HEAD + 40;
  const widths = spec.lanes.map(l => l.width || 300);
  const laneX = []; let acc = 24; for (const w of widths) { laneX.push(acc); acc += w; }
  const W = acc + 24;
  const X = expr => {
    if (typeof expr === 'number') return expr;
    const m = String(expr).match(/^L(\d+)([LCR])([+-]\d+(?:\.\d+)?)?$/);
    if (!m) throw new Error('x không hợp lệ: ' + expr);
    const i = +m[1], base = m[2] === 'L' ? laneX[i] : m[2] === 'R' ? laneX[i] + widths[i] : laneX[i] + widths[i] / 2;
    return base + (m[3] ? +m[3] : 0);
  };
  const Y = expr => {
    if (typeof expr === 'number') return expr;
    const m = String(expr).match(/^r(\d+(?:\.\d+)?)([+-]\d+(?:\.\d+)?)?$/);
    if (!m) throw new Error('y không hợp lệ: ' + expr);
    return TOP + +m[1] * ROW + (m[2] ? +m[2] : 0);
  };
  const nodes = new Map();
  for (const n of spec.nodes) {
    n.cx = laneX[n.lane] + widths[n.lane] / 2 + (n.dx || 0);
    n.cy = TOP + n.row * ROW;
    if (n.type === 'action') {
      n.w = n.w || 220; n.lines = wrap(n.text, Math.floor((n.w - 24) / charW(14)));
      n.h = Math.max(46, 20 + n.lines.length * 18.2);
    } else if (n.type === 'decision') {
      n.lines = wrap(n.text, 22); n.w = n.w || Math.max(150, Math.max(...n.lines.map(l => l.length)) * charW(14) + 100); n.h = 40 + n.lines.length * 18;
    } else { n.w = n.h = 26; }
    nodes.set(n.id, n);
  }
  const maxRow = Math.max(...spec.nodes.map(n => n.row));
  const H = TOP + maxRow * ROW + 60;
  const out = [];
  out.push(`<rect width="100%" height="100%" fill="#fff"/>${arrowDefs()}`);
  spec.lanes.forEach((l, i) => {
    out.push(`<rect x="${laneX[i]}" y="24" width="${widths[i]}" height="${HEAD}" fill="${TINT}" stroke="${FRAME}" stroke-width="1.2"/>`);
    out.push(`<text x="${laneX[i] + widths[i] / 2}" y="${24 + HEAD / 2 + 6}" text-anchor="middle" font-size="16" font-weight="700" fill="${INK}">${esc(l.name)}</text>`);
    out.push(`<rect x="${laneX[i]}" y="${24 + HEAD}" width="${widths[i]}" height="${H - 24 - HEAD - 12}" fill="none" stroke="${FRAME}" stroke-width="1.2"/>`);
  });
  const side = (n, s) => s === 'left' ? [n.cx - n.w / 2, n.cy] : s === 'right' ? [n.cx + n.w / 2, n.cy] : s === 'top' ? [n.cx, n.cy - n.h / 2] : [n.cx, n.cy + n.h / 2];
  for (const e of spec.edges) {
    const a = nodes.get(e.from), b = nodes.get(e.to);
    if (!a || !b) throw new Error('Thiếu hình: ' + e.from + ' → ' + e.to);
    const ro = e.route || {};
    let pts;
    if (ro.x !== undefined) {
      const cx = X(ro.x), out1 = ro.exit === 'bottom' ? side(a, 'bottom') : side(a, ro.exit || (cx < a.cx ? 'left' : 'right'));
      const into = ro.enter || (cx < b.cx ? 'left' : 'right');
      const end = side(b, into);
      pts = ro.exit === 'bottom' ? [out1, [out1[0], out1[1] + 18], [cx, out1[1] + 18], [cx, end[1]], end] : [out1, [cx, out1[1]], [cx, end[1]], end];
      if (into === 'top') pts = [out1, [cx, out1[1]], [cx, end[1] - 20], [end[0], end[1] - 20], end];
    } else if (ro.y !== undefined) {
      const cy = Y(ro.y), s = side(a, ro.exit || 'bottom'), end = side(b, ro.enter || (b.cy > cy ? 'top' : 'bottom'));
      pts = ro.exit === 'left' || ro.exit === 'right' ? [s, [s[0] + (ro.exit === 'left' ? -20 : 20), s[1]], [s[0] + (ro.exit === 'left' ? -20 : 20), cy], [end[0], cy], end] : [s, [s[0], cy], [end[0], cy], end];
    } else if (ro.exit === 'left' || ro.exit === 'right') {
      const s = side(a, ro.exit);
      if (Math.abs(a.cy - b.cy) < 1) pts = [s, side(b, ro.exit === 'left' ? 'right' : 'left')];
      else { const end = side(b, b.cy > a.cy ? 'top' : 'bottom'); pts = [s, [end[0], s[1]], end]; }
    } else {
      const s = side(a, 'bottom'), end = side(b, 'top');
      if (Math.abs(s[0] - end[0]) < 1) pts = [s, end];
      else { const my = ro.mid !== undefined ? Y(ro.mid) : (s[1] + end[1]) / 2; pts = [s, [s[0], my], [end[0], my], end]; }
    }
    out.push(`<path d="${pathD(pts)}" fill="none" stroke="${INK}" stroke-width="1.4" marker-end="url(#arr)"/>`);
    if (e.label) {
      const [p0, p1] = pts; const horiz = Math.abs(p0[1] - p1[1]) < 1;
      const dir = horiz ? Math.sign(p1[0] - p0[0]) : 0;
      const txt = `[${e.label}]`, lw = txt.length * 7.4, gap = Math.abs(p1[0] - p0[0]);
      if (horiz && gap < lw + 18) out.push(label(txt, p0[0] + dir * 4, p0[1] - 12, 'middle'));
      else if (horiz) out.push(label(txt, p0[0] + dir * 8, p0[1] - 8, dir > 0 ? 'start' : 'end'));
      else out.push(label(`[${e.label}]`, p0[0] + 8, p0[1] + 22, 'start'));
    }
  }
  for (const n of spec.nodes) {
    if (n.type === 'start') out.push(`<circle cx="${n.cx}" cy="${n.cy}" r="13" fill="${INK}"/>`);
    else if (n.type === 'end') out.push(`<circle cx="${n.cx}" cy="${n.cy}" r="14" fill="#fff" stroke="${INK}" stroke-width="2"/><circle cx="${n.cx}" cy="${n.cy}" r="8.5" fill="${INK}"/>`);
    else if (n.type === 'action') {
      out.push(`<rect x="${r(n.cx - n.w / 2)}" y="${r(n.cy - n.h / 2)}" width="${n.w}" height="${r(n.h)}" rx="14" fill="#fff" stroke="${INK}" stroke-width="1.5"/>`);
      out.push(textLines(n.lines, n.cx, n.cy - (n.lines.length - 1) * 9.1 + 5, 14));
    } else if (n.type === 'decision') {
      out.push(`<polygon points="${r(n.cx)},${r(n.cy - n.h / 2)} ${r(n.cx + n.w / 2)},${r(n.cy)} ${r(n.cx)},${r(n.cy + n.h / 2)} ${r(n.cx - n.w / 2)},${r(n.cy)}" fill="${TINT}" stroke="${INK}" stroke-width="1.5"/>`);
      out.push(textLines(n.lines, n.cx, n.cy - (n.lines.length - 1) * 9 + 5, 14));
    }
  }
  return { W, H, body: out.join('\n') };
}

// ---------- Sơ đồ luồng dữ liệu ----------
// Hình: "entity" (tác nhân ngoài, chữ nhật), "process" (tiến trình, tròn), "store" (kho dữ liệu, chữ nhật hở);
// luồng: đường thẳng giữa hai hình, "via" là các điểm gãy tuỳ chọn, "offset" dời song song cho cặp luồng hai chiều,
// "at" (0..1) là vị trí nhãn dọc đường, "dy"/"dx" dời nhãn.
function dfd(spec) {
  const nodes = new Map(spec.nodes.map(n => [n.id, n]));
  for (const n of spec.nodes) {
    if (n.type === 'process') { n.rad = n.r || 62; }
    else if (n.type === 'store') { n.w = n.w || 220; n.h = 40; }
    else { n.lines = wrap(n.text, Math.floor(((n.w || 170) - 20) / charW(15))); n.w = n.w || 170; n.h = n.h || Math.max(52, 24 + n.lines.length * 19); }
  }
  const boundary = (n, toward) => {
    const dx = toward[0] - n.x, dy = toward[1] - n.y, len = Math.hypot(dx, dy) || 1;
    if (n.type === 'process') return [n.x + dx / len * n.rad, n.y + dy / len * n.rad];
    const sx = Math.abs(dx) > 0 ? (n.w / 2) / Math.abs(dx) : Infinity, sy = Math.abs(dy) > 0 ? (n.h / 2) / Math.abs(dy) : Infinity;
    const s = Math.min(sx, sy); return [n.x + dx * s, n.y + dy * s];
  };
  const out = [`<rect width="100%" height="100%" fill="#fff"/>${arrowDefs()}`];
  const labels = [];
  for (const f of spec.flows) {
    const a = nodes.get(f.from), b = nodes.get(f.to);
    if (!a || !b) throw new Error('Thiếu hình: ' + f.from + ' → ' + f.to);
    const via = f.via || [];
    let ax = a.x, ay = a.tall ? b.y : a.y, bx = b.x, by = b.tall ? a.y : b.y;
    if (f.offset) { // dời song song theo pháp tuyến của đoạn a→b
      const first = via[0] || [b.x, b.y], dx = first[0] - a.x, dy = first[1] - a.y, len = Math.hypot(dx, dy);
      const nx = -dy / len * f.offset, ny = dx / len * f.offset;
      ax += nx; ay += ny;
      const last = via.at(-1) || [a.x, a.y], dx2 = b.x - last[0], dy2 = b.y - last[1], len2 = Math.hypot(dx2, dy2);
      bx += -dy2 / len2 * f.offset; by += dx2 / len2 * f.offset;
    }
    // điểm đầu/cuối: tia xuất phát từ tâm đã dời, cắt đúng đường viền thật của hình
    const exit = (n, o, toward) => {
      const dx = toward[0] - o[0], dy = toward[1] - o[1], len = Math.hypot(dx, dy) || 1, ux = dx / len, uy = dy / len;
      if (n.type === 'process') { const ox = o[0] - n.x, oy = o[1] - n.y, bq = ox * ux + oy * uy, t = -bq + Math.sqrt(Math.max(0, bq * bq - (ox * ox + oy * oy - n.rad * n.rad))); return [o[0] + ux * t, o[1] + uy * t]; }
      const ox = o[0] - n.x, oy = o[1] - n.y;
      const tx = ux > 0 ? (n.w / 2 - ox) / ux : ux < 0 ? (-n.w / 2 - ox) / ux : Infinity;
      const ty = uy > 0 ? (n.h / 2 - oy) / uy : uy < 0 ? (-n.h / 2 - oy) / uy : Infinity;
      const t = Math.min(tx, ty); return [o[0] + ux * t, o[1] + uy * t];
    };
    const p0 = f.fromPt || exit(a, [ax, ay], via[0] || [bx, by]), pn = f.toPt || exit(b, [bx, by], via.at(-1) || [ax, ay]);
    const pts = [p0, ...via, pn];
    out.push(`<path d="${pathD(pts)}" fill="none" stroke="${LINE}" stroke-width="1.4" marker-end="url(#arr)"${f.both ? ' marker-start="url(#arr)"' : ''}/>`);
    if (f.label) {
      // nhãn đặt tại vị trí "at" dọc theo đoạn dài nhất
      let best = 0, bl = 0; for (let i = 0; i < pts.length - 1; i++) { const l = Math.hypot(pts[i + 1][0] - pts[i][0], pts[i + 1][1] - pts[i][1]); if (l > bl) { bl = l; best = i; } }
      const t = f.at ?? 0.5, q0 = pts[best], q1 = pts[best + 1];
      let lx = q0[0] + (q1[0] - q0[0]) * t, ly = q0[1] + (q1[1] - q0[1]) * t;
      const lines = wrap(f.label, f.wrap || 26), lw = Math.max(...lines.map(l => l.length)) * charW(12.5) + 8, lh = lines.length * 12.5 * 1.3 + 4;
      if (f.side !== undefined || (f.offset && f.dx === undefined && f.dy === undefined)) {
        // đặt nhãn về phía đường được dời, cách đường một khoảng vừa đủ với kích thước nhãn
        const sgn = Math.sign(f.side ?? f.offset), L = Math.hypot(q1[0] - q0[0], q1[1] - q0[1]) || 1, nx = -(q1[1] - q0[1]) / L, ny = (q1[0] - q0[0]) / L;
        const d = 10 + Math.abs(nx) * lw / 2 + Math.abs(ny) * lh / 2;
        lx += nx * d * sgn; ly += ny * d * sgn;
      }
      lx += f.dx || 0; ly += f.dy || 0;
      labels.push(label(f.label, lx, ly - (lines.length - 1) * 8 + 4, 'middle', 12.5, GREEN, f.wrap || 26));
    }
  }
  for (const n of spec.nodes) {
    if (n.type === 'process') {
      out.push(`<circle cx="${n.x}" cy="${n.y}" r="${n.rad}" fill="#fff" stroke="${INK}" stroke-width="1.6"/>`);
      const lines = wrap(n.text, Math.floor(n.rad * 1.6 / charW(14)));
      out.push(`<text x="${n.x}" y="${r(n.y - (lines.length) * 9.5 - 4)}" text-anchor="middle" font-size="14" font-weight="700" fill="${GREEN}">${esc(n.num)}</text>`);
      out.push(`<line x1="${n.x - n.rad * 0.6}" y1="${r(n.y - lines.length * 9.5 + 4)}" x2="${n.x + n.rad * 0.6}" y2="${r(n.y - lines.length * 9.5 + 4)}" stroke="${FRAME}"/>`);
      out.push(textLines(lines, n.x, n.y - lines.length * 9.5 + 22, 14));
    } else if (n.type === 'store') {
      const x0 = n.x - n.w / 2, y0 = n.y - n.h / 2;
      out.push(`<rect x="${x0}" y="${y0}" width="${n.w}" height="${n.h}" fill="${TINT}" stroke="none"/>`);
      out.push(`<path d="M${x0 + n.w} ${y0}H${x0}V${y0 + n.h}H${x0 + n.w}M${x0 + 46} ${y0}V${y0 + n.h}" fill="none" stroke="${INK}" stroke-width="1.5"/>`);
      out.push(`<text x="${x0 + 23}" y="${n.y + 5}" text-anchor="middle" font-size="14" font-weight="700" fill="${GREEN}">${esc(n.num)}</text>`);
      out.push(`<text x="${x0 + 46 + (n.w - 46) / 2}" y="${n.y + 5}" text-anchor="middle" font-size="14" fill="${INK}">${esc(n.text)}</text>`);
    } else {
      out.push(`<rect x="${n.x - n.w / 2}" y="${r(n.y - n.h / 2)}" width="${n.w}" height="${r(n.h)}" rx="4" fill="${TINT}" stroke="${INK}" stroke-width="1.6"/>`);
      out.push(textLines(n.lines, n.x, n.y - (n.lines.length - 1) * 9.75 + 5, 15, 'font-weight="700"'));
    }
  }
  out.push(...labels);
  return { W: spec.width, H: spec.height, body: out.join('\n') };
}

// ---------- Sơ đồ thực thể liên kết ----------
// Bảng: "x","y" (góc trên trái), "w"; trường: "PK name", "FK name" hoặc "name".
// Quan hệ: "from"/"to" là tên bảng, "fromSide"/"toSide" là cạnh (top|bottom|left|right), "fromAt"/"toAt" (0..1) là vị trí trên cạnh,
// "fromCard"/"toCard" là "one" (||) hoặc "many" (o{). Đường gấp khúc vuông góc; "mid" đặt toạ độ đoạn giữa.
function erd(spec) {
  const HEADH = 36, ROWH = 22;
  const tables = new Map();
  for (const t of spec.tables) { t.w = t.w || 230; t.h = HEADH + 10 + t.fields.length * ROWH + 6; tables.set(t.name, t); }
  const out = [`<rect width="100%" height="100%" fill="#fff"/>`];
  const pt = (t, s, at = 0.5) => s === 'top' ? [t.x + t.w * at, t.y] : s === 'bottom' ? [t.x + t.w * at, t.y + t.h] : s === 'left' ? [t.x, t.y + t.h * at] : [t.x + t.w, t.y + t.h * at];
  const dirOf = s => ({ top: [0, -1], bottom: [0, 1], left: [-1, 0], right: [1, 0] })[s];
  function marker(p, s, card) {
    const [dx, dy] = dirOf(s), px = -dy, py = dx; // dx,dy hướng ra ngoài bảng
    const at = d => [p[0] + dx * d, p[1] + dy * d];
    const tick = (d, half = 8) => { const c = at(d); return `<line x1="${r(c[0] + px * half)}" y1="${r(c[1] + py * half)}" x2="${r(c[0] - px * half)}" y2="${r(c[1] - py * half)}" stroke="${INK}" stroke-width="1.5"/>`; };
    if (card === 'one') return tick(10) + tick(16);
    const tip = at(0), base = at(16);
    const crow = `<path d="M${r(base[0])} ${r(base[1])}L${r(tip[0] + px * 9)} ${r(tip[1] + py * 9)}M${r(base[0])} ${r(base[1])}L${r(tip[0])} ${r(tip[1])}M${r(base[0])} ${r(base[1])}L${r(tip[0] - px * 9)} ${r(tip[1] - py * 9)}" fill="none" stroke="${INK}" stroke-width="1.5"/>`;
    const c = at(24);
    return crow + `<circle cx="${r(c[0])}" cy="${r(c[1])}" r="6" fill="#fff" stroke="${INK}" stroke-width="1.5"/>`;
  }
  for (const rel of spec.relations) {
    const a = tables.get(rel.from), b = tables.get(rel.to);
    if (!a || !b) throw new Error('Thiếu bảng: ' + rel.from + ' → ' + rel.to);
    const p = pt(a, rel.fromSide, rel.fromAt), q = pt(b, rel.toSide, rel.toAt);
    const [adx, ady] = dirOf(rel.fromSide), [bdx, bdy] = dirOf(rel.toSide);
    const p1 = [p[0] + adx * 30, p[1] + ady * 30], q1 = [q[0] + bdx * 30, q[1] + bdy * 30];
    let pts;
    const vA = ady !== 0, vB = bdy !== 0;
    if (vA && vB) { const my = rel.mid ?? (p1[1] + q1[1]) / 2; pts = [p, [p[0], my], [q[0], my], q]; }
    else if (!vA && !vB) { const mx = rel.mid ?? (p1[0] + q1[0]) / 2; pts = [p, [mx, p[1]], [mx, q[1]], q]; }
    else if (vA) pts = [p, [p[0], q[1]], q];
    else pts = [p, [q[0], p[1]], q];
    out.push(`<path d="${pathD(pts)}" fill="none" stroke="${INK}" stroke-width="1.5"/>`);
    out.push(marker(p, rel.fromSide, rel.fromCard || 'one'), marker(q, rel.toSide, rel.toCard || 'many'));
  }
  for (const t of spec.tables) {
    out.push(`<rect x="${t.x}" y="${t.y}" width="${t.w}" height="${t.h}" rx="8" fill="#fff" stroke="${INK}" stroke-width="1.6"/>`);
    out.push(`<path d="M${t.x} ${t.y + HEADH}V${t.y + 8}a8 8 0 0 1 8 -8H${t.x + t.w - 8}a8 8 0 0 1 8 8V${t.y + HEADH}z" fill="${DARK}"/>`);
    out.push(`<text x="${t.x + t.w / 2}" y="${t.y + 24}" text-anchor="middle" font-size="15" font-weight="700" fill="#fff">${esc(t.name.toUpperCase())}</text>`);
    t.fields.forEach((f, i) => {
      const m = f.match(/^(PK|FK|UK)\s+(.*)$/), y = t.y + HEADH + 10 + i * ROWH + 15;
      if (m) out.push(`<text x="${t.x + 14}" y="${y}" font-size="12" font-weight="700" fill="${GREEN}">${m[1]}</text>`);
      out.push(`<text x="${t.x + 50}" y="${y}" font-size="14" fill="${INK}" ${m && m[1] === 'PK' ? 'font-weight="700"' : ''}>${esc(m ? m[2] : f)}</text>`);
    });
  }
  return { W: spec.width, H: spec.height, body: out.join('\n') };
}

function browser() {
  const list = [process.env.CHROME, 'C:/Program Files/Google/Chrome/Application/chrome.exe', 'C:/Program Files (x86)/Microsoft/Edge/Application/msedge.exe', '/usr/bin/google-chrome', '/usr/bin/chromium'];
  return list.find(p => p && existsSync(p));
}

const files = process.argv.slice(2);
if (!files.length) { console.error('Dùng: node scripts/render-diagrams.mjs docs/use-case/nguon/<tệp>.json ...'); process.exit(1); }
const chrome = browser();
for (const f of files) {
  const spec = JSON.parse(readFileSync(f, 'utf8'));
  const draw = { activity, dfd, erd }[spec.kind];
  if (!draw) throw new Error(f + ': "kind" phải là activity, dfd hoặc erd');
  const { W, H, body } = draw(spec);
  const svg = `<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 ${Math.ceil(W)} ${Math.ceil(H)}" width="${Math.ceil(W)}" height="${Math.ceil(H)}" role="img" aria-label="${esc(spec.title)}" font-family="${esc(FONT)}">\n${body}\n</svg>`;
  const base = join(dirname(dirname(f)), basename(f, '.json'));
  writeFileSync(base + '.svg', '<?xml version="1.0" encoding="UTF-8"?>\n' + svg + '\n');
  if (!chrome) { console.log(`${base}.svg (không tìm thấy Chrome/Edge nên bỏ qua PNG)`); continue; }
  const dir = mkdtempSync(join(tmpdir(), 'dg-'));
  const html = join(dir, 'p.html');
  writeFileSync(html, `<!doctype html><meta charset="utf-8"><style>html,body{margin:0;background:#fff}svg{display:block}</style>${svg}`);
  execFileSync(chrome, ['--headless=new', '--disable-gpu', '--hide-scrollbars', '--force-device-scale-factor=2', `--window-size=${Math.ceil(W)},${Math.ceil(H)}`, `--screenshot=${resolve(base + '.png')}`, pathToFileURL(html).href], { stdio: 'ignore' });
  rmSync(dir, { recursive: true, force: true });
  console.log(`${base}.svg, ${base}.png (${Math.ceil(W)}x${Math.ceil(H)})`);
}
