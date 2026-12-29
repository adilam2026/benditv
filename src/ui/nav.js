import { perfNow } from '../core/util.js';
// Moteur de focus pour télécommande : déplacement spatial, mémoire du dernier élément par zone,
// listes et grilles virtualisées, survol au pointeur (Magic Remote, Smart Remote en mode pointeur).

const DIRS = { LEFT: [-1, 0], RIGHT: [1, 0], UP: [0, -1], DOWN: [0, 1] };
export const nav = {
  layers: [], hooks: [], cur: null, pointer: false, lastKeyMs: 0, onMeasure: null,
  root() { return this.layers[this.layers.length - 1] || document.body; },
  pushLayer(el) { this.layers.push({ el, prev: this.cur }); },
  popLayer() { const l = this.layers.pop(); if (l && l.prev && document.body.contains(l.prev)) this.focus(l.prev); },
  rootEl() { const l = this.layers[this.layers.length - 1]; return l ? l.el : null; },
  candidates() { const r = this.rootEl(); return r ? Array.prototype.filter.call(r.querySelectorAll('.f'), visible) : []; },
  focus(el, opts) {
    if (!el) return;
    if (this.cur === el) return;
    const prev = this.cur;
    if (prev) { prev.classList.remove('focused'); if (prev.__blur) prev.__blur(); }
    this.cur = el; el.classList.add('focused');
    const zone = el.closest ? el.closest('[data-zone]') : null;
    if (zone) zone.__last = el;
    if (!(opts && opts.noScroll)) keepVisible(el);
    if (el.__focus) el.__focus(el);
    for (let i = 0; i < this.hooks.length; i++) this.hooks[i](el, prev);
  },
  /** Donne le focus à une zone : dernier élément mémorisé, sinon le premier. */
  enterZone(zone, fromRect) {
    if (!zone) return false;
    if (zone.__ctrl && zone.__ctrl.enter) { zone.__ctrl.enter(fromRect); return true; }
    if (zone.__last && zone.contains(zone.__last) && visible(zone.__last)) { this.focus(zone.__last); return true; }
    const items = Array.prototype.filter.call(zone.querySelectorAll('.f'), visible);
    if (!items.length) return false;
    this.focus(fromRect ? nearest(items, fromRect) : items[0]); return true;
  },
  move(dir) {
    const t0 = perfNow();
    const cur = this.cur && document.body.contains(this.cur) && visible(this.cur) ? this.cur : null;
    if (!cur) { const c = this.candidates(); if (c.length) this.focus(c[0]); return true; }
    const zone = cur.closest('[data-zone]');
    if (zone && zone.__ctrl && zone.__ctrl.move && zone.__ctrl.move(dir)) { this.measure(t0); return true; }
    const target = spatial(cur, this.candidates(), dir, zone);
    if (!target) return false;
    const tz = target.closest('[data-zone]');
    if (tz && tz !== zone && (tz.__ctrl || tz.dataset.memory !== 'off')) { const r = cur.getBoundingClientRect(); if (this.enterZone(tz, r)) { this.measure(t0); return true; } }
    this.focus(target); this.measure(t0); return true;
  },
  measure(t0) { const ms = perfNow() - t0; if (this.onMeasure) this.onMeasure('dpad', ms); },
  ok() { const c = this.cur; if (c && document.body.contains(c)) { if (c.__ok) c.__ok(c); else c.click(); return true; } return false; },
};
function visible(el) {
  if (el.classList.contains('off')) return false;
  const r = el.getBoundingClientRect();
  if (r.width === 0 && r.height === 0) return false;
  let p = el; while (p && p !== document.body) { if (p.hidden || (p.style && p.style.display === 'none')) return false; p = p.parentElement; }
  return true;
}
function center(r) { return { x: r.left + r.width / 2, y: r.top + r.height / 2 }; }
function nearest(items, r) {
  const c = center(r); let best = items[0], bd = Infinity;
  items.forEach((el) => { const e = center(el.getBoundingClientRect()); const d = Math.abs(e.x - c.x) * 0.3 + Math.abs(e.y - c.y); if (d < bd) { bd = d; best = el; } });
  return best;
}
/** Élément le plus proche dans la direction, en privilégiant ceux qui chevauchent l'axe. */
function spatial(cur, items, dir, zone) {
  const [dx, dy] = DIRS[dir]; const a = cur.getBoundingClientRect(); const ca = center(a);
  let best = null, bestScore = Infinity;
  for (const el of items) {
    if (el === cur) continue;
    const b = el.getBoundingClientRect(); const cb = center(b);
    const ahead = dx ? (dx > 0 ? b.left >= a.right - 4 : b.right <= a.left + 4) : (dy > 0 ? b.top >= a.bottom - 4 : b.bottom <= a.top + 4);
    if (!ahead) continue;
    const main = dx ? Math.abs(cb.x - ca.x) : Math.abs(cb.y - ca.y);
    const overlap = dx ? Math.min(a.bottom, b.bottom) - Math.max(a.top, b.top) : Math.min(a.right, b.right) - Math.max(a.left, b.left);
    const side = overlap > 0 ? 0 : (dx ? Math.abs(cb.y - ca.y) : Math.abs(cb.x - ca.x));
    let score = main + side * 2.5;
    if (zone && !zone.contains(el)) score += 40; // reste dans la zone si possible
    if (score < bestScore) { bestScore = score; best = el; }
  }
  return best;
}
/** Fait défiler les conteneurs [data-scroll] pour garder l'élément visible, sans animation coûteuse. */
function keepVisible(el) {
  let p = el.parentElement;
  while (p && p !== document.body) {
    const mode = p.dataset && p.dataset.scroll;
    if (mode) {
      const pr = p.getBoundingClientRect(), r = el.getBoundingClientRect(); const pad = parseInt(p.dataset.pad || '24', 10);
      if (mode === 'x' || mode === 'both') { if (r.right > pr.right - pad) p.scrollLeft += r.right - pr.right + pad; else if (r.left < pr.left + pad) p.scrollLeft -= pr.left + pad - r.left; }
      if (mode === 'y' || mode === 'both') { if (r.bottom > pr.bottom - pad) p.scrollTop += r.bottom - pr.bottom + pad; else if (r.top < pr.top + pad) p.scrollTop -= pr.top + pad - r.top; }
    }
    p = p.parentElement;
  }
}

/**
 * Liste ou grille virtualisée : seules les lignes visibles existent dans la page, même pour
 * 20 000 chaînes. Haut/Bas (et Gauche/Droite dans une grille) sont gérés ici ; au bord, la main
 * repasse au déplacement spatial (par exemple vers le menu à gauche).
 */
export class VirtualGrid {
  constructor(opts) {
    this.o = Object.assign({ cols: 1, rowH: 48, gap: 6, overscan: 3 }, opts);
    this.el = document.createElement('div'); this.el.className = 'vgrid ' + (this.o.cls || '');
    this.el.dataset.zone = this.o.zone || 'vgrid'; this.el.__ctrl = this;
    this.inner = document.createElement('div'); this.inner.className = 'vgrid-in'; this.el.appendChild(this.inner);
    // Marge intérieure : le contour de focus n'est jamais rogné par le bord de la colonne.
    if (this.o.pad) this.el.style.padding = this.o.pad + 'px';
    this.items = []; this.sel = 0; this.top = 0; this.pool = {}; this.gi = -1; this.gx = 0; this.sepAt = -1; this.sepH = 0; this.el.addEventListener('wheel', (e) => { e.preventDefault(); this.scrollBy(e.deltaY > 0 ? 3 : -3); }, { passive: false });
  }
  setItems(items, keepSel) {
    const prevKey = keepSel && this.items[this.sel] && this.o.key ? this.o.key(this.items[this.sel]) : null;
    this.items = items || [];
    if (prevKey != null) { const i = this.items.findIndex((x) => this.o.key(x) === prevKey); this.sel = i >= 0 ? i : Math.min(this.sel, this.items.length - 1); } else if (!keepSel) { this.sel = 0; this.top = 0; }
    if (this.sel < 0) this.sel = 0;
    const had = !!(nav.cur && this.el.contains(nav.cur)); // le focus était ici : il y reste, sur le même élément
    Object.keys(this.pool).forEach((k) => { this.pool[k].remove(); }); this.pool = {}; this.gi = -1; this.gx = 0;
    this.layout(); this.render();
    if (had) { if (nav.cur && !document.body.contains(nav.cur)) nav.cur = null; this.focusSel(); }
  }
  rowsVisible() { const h = (this.el.clientHeight ? this.el.clientHeight - 2 * (this.o.pad || 0) : 0) || this.o.height || 400; return Math.max(1, Math.floor((h + this.o.gap) / (this.o.rowH + this.o.gap))); }
  /** Position verticale d'un élément : séparateur fin (opts.sepAt, opts.sepH) et ligne agrandie au focus (opts.grow). */
  posOf(i) { const r = Math.floor(i / this.o.cols); return r * (this.o.rowH + this.o.gap) + (this.sepAt >= 0 && i >= this.sepAt ? this.sepH : 0) + (this.gi >= 0 && i > this.gi ? this.gx : 0); }
  layout() {
    if (this.sepAt >= 0 && this.sepAt < this.items.length) { if (!this.sepEl) { this.sepEl = document.createElement('div'); this.sepEl.className = 'vsep'; } if (!this.sepEl.parentNode) this.inner.appendChild(this.sepEl); this.sepEl.style.top = Math.round(this.posOf(this.sepAt) - (this.sepH + this.o.gap) / 2 - 0.5) + 'px'; } else if (this.sepEl && this.sepEl.parentNode) this.sepEl.remove();
    const rows = Math.ceil(this.items.length / this.o.cols); this.inner.style.height = Math.max(0, rows * (this.o.rowH + this.o.gap) - this.o.gap + (this.sepAt >= 0 && this.sepAt < this.items.length ? this.sepH : 0) + (this.gi >= 0 ? this.gx : 0)) + 'px'; }
  /** Séparateur fin avant l'élément i (−1 : aucun). */
  setSep(i, h) { this.sepAt = i == null ? -1 : i; this.sepH = h || 0; }
  /** Nom complet au focus : la ligne s'agrandit, les suivantes descendent, rien ne se chevauche. */
  grow(i) {
    if (!this.o.grow) return;
    this.shrink(true);
    const n = this.pool[i]; if (!n) return;
    // Mesure indépendante du zoom de la scène (les moteurs des téléviseurs ne le comptent pas tous pareil) :
    // rapport entre la hauteur mesurée à rowH et rowH, puis hauteur naturelle ramenée à la scène.
    const k = (n.offsetHeight || this.o.rowH) / this.o.rowH;
    n.style.height = ''; n.style.minHeight = this.o.rowH + 'px'; n.classList.add('vgrow');
    const h = Math.ceil(n.offsetHeight / k);
    if (h <= this.o.rowH + 1) { n.classList.remove('vgrow'); n.style.height = this.o.rowH + 'px'; this.reflow(); return; }
    this.gi = i; this.gx = h - this.o.rowH; n.style.height = h + 'px'; this.reflow();
    const bottom = this.posOf(i) + h + (this.o.pad || 0), view = this.el.scrollTop + this.el.clientHeight / k;
    if (bottom > view) this.el.scrollTop += bottom - view;
  }
  shrink(quiet) {
    if (this.gi < 0) return;
    const n = this.pool[this.gi]; if (n) { n.classList.remove('vgrow'); n.style.height = this.o.rowH + 'px'; }
    this.gi = -1; this.gx = 0; if (!quiet) this.reflow();
  }
  reflow() { this.layout(); Object.keys(this.pool).forEach((k) => { this.pool[k].style.top = this.posOf(+k) + 'px'; }); }
  ensureVisible() {
    const row = Math.floor(this.sel / this.o.cols), vis = this.rowsVisible();
    if (row < this.top + (this.top > 0 ? 1 : 0)) this.top = Math.max(0, row - 1);
    else if (row > this.top + vis - 2) this.top = Math.max(0, Math.min(row - vis + 2, Math.ceil(this.items.length / this.o.cols) - vis));
    this.el.scrollTop = this.posOf(this.top * this.o.cols);
  }
  render() {
    const { cols, rowH, gap, overscan } = this.o; const vis = this.rowsVisible();
    const first = Math.max(0, this.top - overscan) * cols, last = Math.min(this.items.length, (this.top + vis + overscan) * cols);
    const keep = {};
    for (let i = first; i < last; i++) {
      keep[i] = 1;
      let n = this.pool[i];
      if (!n) {
        n = this.o.render(this.items[i], i); n.classList.add('vitem'); if (!this.skips(i)) n.classList.add('f'); n.__vi = i;
        n.style.position = 'absolute'; n.style.top = this.posOf(i) + 'px';
        if (cols > 1) { n.style.left = 'calc(' + ((i % cols) * 100 / cols) + '% + ' + ((i % cols) * gap / cols) + 'px)'; n.style.width = 'calc(' + (100 / cols) + '% - ' + (gap * (cols - 1) / cols) + 'px)'; } else { n.style.left = '0'; n.style.right = '0'; }
        n.style.height = rowH + 'px';
        if (i === this.gi) { n.classList.add('vgrow'); n.style.height = (rowH + this.gx) + 'px'; }
        if (this.o.grow) n.__blur = () => { if (this.gi === n.__vi) this.shrink(); };
        n.__focus = () => { this.sel = n.__vi; if (this.o.grow) this.grow(n.__vi); if (this.o.onFocus) this.o.onFocus(this.items[n.__vi], n.__vi); };
        n.__ok = () => { if (this.o.onOk) this.o.onOk(this.items[n.__vi], n.__vi, n); };
        if (this.o.onLong) n.__long = () => { const it = this.items[n.__vi]; if (this.o.onLong(it, n.__vi, n) === false && this.o.onOk) this.o.onOk(it, n.__vi, n); };
        this.inner.appendChild(n); this.pool[i] = n;
      }
    }
    Object.keys(this.pool).forEach((k) => { if (!keep[k]) { if (nav.cur === this.pool[k]) nav.cur = null; this.pool[k].remove(); delete this.pool[k]; } });
  }
  /** Lignes non focalisables (intertitres d'une liste) : opts.skip(item) renvoie vrai. */
  skips(i) { return !!(this.o.skip && this.items[i] && this.o.skip(this.items[i])); }
  firstOk(i, step) { const n = this.items.length; while (i >= 0 && i < n && this.skips(i)) i += step; return i >= 0 && i < n ? i : -1; }
  focusSel() { if (!this.items.length) return; if (this.skips(this.sel)) { const j = this.firstOk(this.sel, 1); const k = j < 0 ? this.firstOk(this.sel, -1) : j; if (k < 0) return; this.sel = k; } this.ensureVisible(); this.render(); const n = this.pool[this.sel]; if (n) nav.focus(n, { noScroll: true }); }
  select(i, focus) { this.sel = Math.max(0, Math.min(this.items.length - 1, i)); if (focus) this.focusSel(); else { this.ensureVisible(); this.render(); } }
  enter() { if (!this.items.length) return false; this.focusSel(); return true; }
  move(dir) {
    const c = this.o.cols, n = this.items.length; if (!n) return false;
    let s = this.sel;
    if (this.o.skip && c === 1 && (dir === 'UP' || dir === 'DOWN')) { const j = this.firstOk(s + (dir === 'UP' ? -1 : 1), dir === 'UP' ? -1 : 1); if (j < 0) { if (dir === 'UP' && s > 0) { this.top = 0; this.el.scrollTop = 0; this.render(); } return false; } this.select(j, true); return true; }
    if (dir === 'UP') { if (s - c < 0) return this.o.wrap ? (this.select(n - 1, true), true) : false; s -= c; }
    else if (dir === 'DOWN') { if (s + c >= n) { if (Math.floor(s / c) < Math.floor((n - 1) / c)) s = n - 1; else return this.o.wrap ? (this.select(0, true), true) : false; } else s += c; }
    else if (dir === 'LEFT') { if (c === 1 || s % c === 0) return false; s -= 1; }
    else if (dir === 'RIGHT') { if (c === 1 || s % c === c - 1 || s === n - 1) return false; s += 1; }
    this.select(s, true); return true;
  }
  page(delta) { let i = Math.max(0, Math.min(this.items.length - 1, this.sel + delta * this.rowsVisible() * this.o.cols)); if (this.skips(i)) { const j = this.firstOk(i, delta > 0 ? 1 : -1); i = j < 0 ? this.firstOk(i, delta > 0 ? -1 : 1) : j; } if (i >= 0) this.select(i, true); }
  scrollBy(rows) { this.top = Math.max(0, Math.min(this.top + rows, Math.ceil(this.items.length / this.o.cols) - this.rowsVisible())); this.el.scrollTop = this.posOf(this.top * this.o.cols); this.render(); }
  refreshItem(i) { const n = this.pool[i]; if (n) { const m = this.o.render(this.items[i], i); n.innerHTML = m.innerHTML; n.className = m.className + (this.skips(i) ? '' : ' f') + ' vitem' + (i === this.gi ? ' vgrow' : '') + (nav.cur === n ? ' focused' : ''); } }
  refreshAll() { Object.keys(this.pool).forEach((k) => this.refreshItem(+k)); }
}
