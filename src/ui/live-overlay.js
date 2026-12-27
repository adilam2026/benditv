import { el, clear, fmtTime } from '../core/util.js';
import { prefs } from '../core/storage.js';
import { app } from './app.js';
import { clog, hints, pill, progressBar, channelRow, gbtn } from './components.js';
import { nav, VirtualGrid } from './nav.js';
import { icon } from './icons.js';
import { player } from '../player/index.js';
import { diag, diagLines, qualityBadges } from '../player/diag.js';
import { caps } from '../player/uq.js';
import { nowNextOf } from '../data/media.js';
import { playChannel, now } from './playback.js';
// Direct en plein écran, partagé par le lecteur (modes Simplifié et Avancé) et par le mode Récepteur.
// Maquette validée « Chaîne en direct » : pastilles en haut à gauche (EN DIRECT, qualité mesurée,
// Ultra Quality), bandeau vitré en bas (numéro, logo, nom, programme, progression, suivant), aide.

/** Pastilles de qualité : uniquement ce qui est mesuré sur le flux en cours, jamais une promesse. */
export function qualityPills(box, live) {
  clear(box);
  if (live) box.appendChild(pill('EN DIRECT', 'live'));
  const q = qualityBadges(caps()); if (!q.length) return;
  const fps = diag.fps > 0 ? ' · ' + Math.round(diag.fps) + ' i/s' : '';
  const main = q[0] === '4K Native' ? '4K Native 2160p' : q[0] === 'Full HD' ? 'Full HD 1080p' : q[0] === 'HD' ? 'HD 720p' : q[0];
  box.appendChild(el('span', { class: 'pill ' + (q[0] === '4K Native' ? 'gq' : 'q'), text: main + fps }));
  q.slice(1).forEach((x) => box.appendChild(el('span', { class: 'pill ' + (x === 'HDR' ? 'gq' : 'q'), text: x })));
  const uq = el('span', { class: 'pill gq', html: icon('sparkle') }); uq.appendChild(document.createTextNode('Ultra Quality')); box.appendChild(uq);
}

export class LiveView {
  constructor(root, src, list, index, opts) {
    this.root = root; this.src = src; this.list = list; this.index = index; this.digits = '';
    this.opts = opts || {};
    this.spin = el('div', { class: 'spinner' }); root.appendChild(this.spin);
    this.msg = el('div', { class: 'state hidden' }); root.appendChild(this.msg);
    this.shade = el('div', { class: 'lvshade off' }); root.appendChild(this.shade);
    this.tags = el('div', { class: 'lvtags off' }); root.appendChild(this.tags);
    this.banner = el('div', { class: 'banner glass off' }); root.appendChild(this.banner);
    this.help = el('div', { class: 'lvhints off' }); root.appendChild(this.help);
    if (this.opts.hints) this.help.appendChild(hints(this.opts.hints));
    this.dig = el('div', { class: 'digits hidden' }); root.appendChild(this.dig);
    this.diagBox = el('div', { class: 'diagbox hidden' }); root.appendChild(this.diagBox);
    this.offs = [
      player.on('opening', () => { this.spin.classList.remove('hidden'); this.msg.classList.add('hidden'); }),
      player.on('firstframe', () => { this.spin.classList.add('hidden'); this.msg.classList.add('hidden'); this.drawBanner(); }),
      player.on('buffering', (b) => this.spin.classList.toggle('hidden', !b)),
      player.on('reconnecting', (r) => { this.spin.classList.remove('hidden'); this.message('Reconnexion au serveur… (essai ' + r.attempt + ' sur 4)'); }),
      player.on('error', (e) => { this.spin.classList.add('hidden'); this.message(((e && e.message) || 'Lecture impossible.') + '\nZappez ou appuyez sur OK pour réessayer.'); }),
    ];
    this.diagT = setInterval(() => this.drawDiag(), 1000);
    this.lastZap = 0;
    if (player.cur && diag.firstFrame) this.spin.classList.add('hidden');
  }
  get ch() { return this.list[this.index]; }
  message(t) { this.msg.textContent = t; this.msg.style.whiteSpace = 'pre-line'; this.msg.classList.remove('hidden'); }
  setOn(on) { [this.shade, this.tags, this.banner, this.help].forEach((n) => n.classList.toggle('off', !on)); }
  /** Bandeau : numéro, logo, nom, programme et progression, suivant. Masqué après 4 s. */
  async drawBanner(keep) {
    const c = this.ch; if (!c) return;
    if (this.opts.card) return this.drawCard(c);
    const b = this.banner; clear(b);
    qualityPills(this.tags, true);
    b.appendChild(el('div', { class: 'num', text: c.num != null ? String(c.num) : '' }));
    b.appendChild(clog(c, 'xxl'));
    const info = el('div', { class: 'info' });
    info.appendChild(el('b', { text: c.n }));
    const np = el('div', { class: 'np' }); const pt = el('span', { class: 'pt', text: ' ' }); const pr = el('span', { class: 'pr' });
    np.appendChild(pt); np.appendChild(pr); info.appendChild(np);
    const bar = progressBar(0); bar.style.visibility = 'hidden'; info.appendChild(bar);
    b.appendChild(info);
    const nx = el('div', { class: 'nxt hidden' }); const nxl = el('div', { class: 'l' }); const nxt = el('b'); nx.appendChild(nxl); nx.appendChild(nxt); b.appendChild(nx);
    this.setOn(true);
    clearTimeout(this.bT); if (!keep) this.bT = setTimeout(() => this.setOn(false), 4000);
    const tok = this.bTok = (this.bTok || 0) + 1;
    const nn = await nowNextOf(this.src, c); if (tok !== this.bTok) return;
    if (nn.now) {
      pt.textContent = nn.now.title; pr.textContent = fmtTime(nn.now.start) + ' – ' + fmtTime(nn.now.end);
      const r = (Date.now() - nn.now.start) / Math.max(1, nn.now.end - nn.now.start);
      bar.firstChild.style.width = Math.max(0, Math.min(100, Math.round(100 * r))) + '%'; bar.style.visibility = '';
    } else { pt.textContent = 'Programme non communiqué'; pt.classList.add('none'); }
    if (nn.next) { nxl.textContent = 'Suivant · ' + fmtTime(nn.next.start); nxt.textContent = nn.next.title; nx.classList.remove('hidden'); }
  }
  hideBanner() { clearTimeout(this.bT); this.setOn(false); }
  /** Mode Récepteur (maquette « Plein écran ») : carte vitrée en haut à gauche et heure, 4 s. */
  async drawCard(c) {
    if (!this.card) {
      this.card = el('div', { class: 'rcard glass off' }); this.root.insertBefore(this.card, this.dig);
      this.rclock = el('div', { class: 'rclock off' }); this.root.insertBefore(this.rclock, this.dig);
    }
    const b = this.card; clear(b);
    b.appendChild(el('div', { class: 'num', text: c.num != null ? String(c.num) : '' }));
    const info = el('div', { class: 'info' }); info.appendChild(el('b', { text: c.n }));
    const np = el('div', { class: 'np' }); const pt = el('span', { class: 'pt', text: ' ' }); np.appendChild(pt);
    const q = qualityBadges(caps()); if (q.length) np.appendChild(el('span', { class: 'pill ' + (q[0] === '4K Native' ? 'gq' : 'q'), text: q[0] }));
    info.appendChild(np); b.appendChild(info);
    this.rclock.textContent = fmtTime(Date.now());
    [b, this.rclock, this.shade].forEach((n) => n.classList.remove('off'));
    clearTimeout(this.bT); this.bT = setTimeout(() => [b, this.rclock, this.shade].forEach((n) => n.classList.add('off')), 4000);
    const tok = this.bTok = (this.bTok || 0) + 1;
    const nn = await nowNextOf(this.src, c); if (tok !== this.bTok) return;
    pt.textContent = nn.now ? nn.now.title : 'Programme non communiqué';
  }
  /** Zapping : immédiat au premier appui ; en cas d'appuis rapprochés, seule la dernière chaîne est ouverte. */
  zap(delta) {
    if (!this.list.length) return;
    this.index = (this.index + delta + this.list.length) % this.list.length;
    this.go();
  }
  goTo(i) { if (i < 0 || i >= this.list.length) return; this.index = i; this.go(); }
  go() {
    const t = Date.now(); const quick = t - this.lastZap < 450; this.lastZap = t;
    this.drawBanner();
    clearTimeout(this.zT);
    const open = () => { playChannel(this.src, this.ch); if (this.onChange) this.onChange(this.index); };
    if (quick) this.zT = setTimeout(open, 380); else open();
  }
  retry() { playChannel(this.src, this.ch, { force: true }); }
  /** Numéros : affichés en haut à droite, validés 0,9 s après le dernier chiffre. */
  digit(d, all) {
    this.digits = (this.digits + d).slice(-4); this.dig.textContent = this.digits; this.dig.classList.remove('hidden');
    clearTimeout(this.dT);
    this.dT = setTimeout(() => {
      const n = parseInt(this.digits, 10); this.digits = ''; this.dig.classList.add('hidden');
      let i = this.list.findIndex((c) => c.num === n);
      if (i < 0 && all) { const c = all.find((x) => x.num === n); if (c) { this.list = all; i = all.indexOf(c); } }
      if (i < 0) { app.toast('Chaîne introuvable.'); return; }
      this.goTo(i);
    }, 900);
  }
  drawDiag() {
    const on = prefs.get('diagOverlay', false);
    this.diagBox.classList.toggle('hidden', !on); if (!on) return;
    clear(this.diagBox);
    diagLines(caps()).forEach(([k, v]) => { const r = el('div'); r.appendChild(el('b', { text: k + ' : ' })); r.appendChild(document.createTextNode(v)); this.diagBox.appendChild(r); });
  }
  destroy() { if (this.panel) this.panel.close(); this.offs.forEach((f) => f()); clearInterval(this.diagT); clearTimeout(this.bT); clearTimeout(this.dT); clearTimeout(this.zT); }
}

/** Liste des chaînes par-dessus l'image (maquette « Liste des chaînes ») : la vidéo continue,
 *  OK change de chaîne, Retour ou Droite ferme. Partagée par le lecteur Direct et le Récepteur. */
export class ChannelPanel {
  constructor(lv, opts) {
    this.lv = lv; opts = opts || {};
    const p = this.el = el('div', { class: 'rpanel', 'data-zone': 'rp' });
    const head = el('div', { class: 'rhead' });
    const t = el('div'); t.appendChild(el('h2', { text: opts.title || 'Chaînes' })); t.appendChild(el('small', { text: opts.sub || (lv.list.length + ' chaînes') })); head.appendChild(t);
    if (opts.lock) { const b = this.lockB = gbtn('lock', () => { this.close(); opts.lock(); }, true); b.title = 'Administration'; head.appendChild(b); }
    p.appendChild(head);
    const src = lv.src;
    this.grid = new VirtualGrid({ zone: 'rlist', rowH: 37.5, gap: 3, key: (c) => c.k,
      render: (c) => channelRow(c, { logoCls: 'lg2', live: now.ch && now.ch.k === c.k ? 'EN COURS' : null }),
      onOk: (c) => { this.close(); const i = lv.list.indexOf(c); if (i !== lv.index) lv.goTo(i); else lv.drawBanner(); } });
    p.appendChild(this.grid.el);
    p.appendChild(hints([['▲ ▼', 'Parcourir'], ['OK', 'Regarder'], ['0-9', 'Numéro direct']]));
    lv.root.appendChild(p); lv.hideBanner(); lv.panel = this;
    nav.pushLayer(p);
    this.grid.setItems(lv.list); this.grid.select(lv.index, true);
  }
  close() { if (!this.el) return; nav.popLayer(); this.el.remove(); this.el = null; this.lv.panel = null; nav.cur = null; }
  key(a, k, all) {
    if (a === 'BACK' || a === 'RIGHT' || a === 'LEFT') { this.close(); return true; }
    if (this.lockB && nav.cur === this.lockB) { if (a === 'DOWN') { this.grid.select(this.grid.sel, true); return true; } return a !== 'OK'; }
    if (a === 'UP' && this.lockB && this.grid.sel === 0) { nav.focus(this.lockB); return true; }
    if (a === 'UP' || a === 'DOWN') { this.grid.move(a); return true; }
    if (a === 'CH_UP' || a === 'CH_DOWN') { this.grid.page(a === 'CH_UP' ? -1 : 1); return true; }
    if (a === 'DIGIT') { this.close(); this.lv.digit(k.digit, all); return true; }
    return a !== 'OK' ? true : false;
  }
}
