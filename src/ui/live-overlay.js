import { el, clear, fmtTime } from '../core/util.js';
import { prefs } from '../core/storage.js';
import { app } from './app.js';
import { setBg } from './components.js';
import { player } from '../player/index.js';
import { diag, diagLines, qualityBadges } from '../player/diag.js';
import { caps } from '../player/uq.js';
import { nowNextOf } from '../data/media.js';
import { playChannel } from './playback.js';
// Direct en plein écran, partagé par le lecteur (modes Simplifié et Avancé) et par le mode Récepteur :
// bandeau de chaîne, zapping Haut/Bas et CH+/CH-, numéros, attente, reconnexion, encadré de diagnostic.

export class LiveView {
  constructor(root, src, list, index) {
    this.root = root; this.src = src; this.list = list; this.index = index; this.digits = '';
    this.spin = el('div', { class: 'spinner' }); root.appendChild(this.spin);
    this.msg = el('div', { class: 'state hidden' }); root.appendChild(this.msg);
    this.banner = el('div', { class: 'banner off' }); root.appendChild(this.banner);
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
  /** Bandeau : numéro, logo, nom, programme, badges de qualité mesurée. Masqué après 4 s. */
  async drawBanner(keep) {
    const c = this.ch; if (!c) return;
    const b = this.banner; clear(b);
    b.appendChild(el('div', { class: 'num', text: c.num != null ? String(c.num) : '' }));
    const logo = el('div', { class: 'logo' }); setBg(logo, c.logo); b.appendChild(logo);
    const info = el('div', { class: 'info' });
    const head = el('div', { class: 'bhead' }); head.appendChild(el('b', { text: c.n }));
    qualityBadges(caps()).forEach((q) => head.appendChild(el('span', { class: 'chip' + (q === 'HDR' || q === '4K Native' ? ' gold' : ''), text: q })));
    info.appendChild(head);
    const np = el('div', { class: 'np', text: ' ' }); info.appendChild(np); b.appendChild(info);
    b.appendChild(el('div', { class: 'clock', html: fmtTime(Date.now()) }));
    b.classList.remove('off');
    clearTimeout(this.bT); if (!keep) this.bT = setTimeout(() => b.classList.add('off'), 4000);
    const tok = this.bTok = (this.bTok || 0) + 1;
    const nn = await nowNextOf(this.src, c); if (tok !== this.bTok) return;
    np.textContent = nn.now ? fmtTime(nn.now.start) + ' – ' + fmtTime(nn.now.end) + '  ' + nn.now.title + (nn.next ? '   ·   Ensuite : ' + nn.next.title : '') : 'Programme non communiqué';
  }
  hideBanner() { clearTimeout(this.bT); this.banner.classList.add('off'); }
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
  destroy() { this.offs.forEach((f) => f()); clearInterval(this.diagT); clearTimeout(this.bT); clearTimeout(this.dT); clearTimeout(this.zT); }
}
