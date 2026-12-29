import { el, clear, perfNow } from '../core/util.js';
import { prefs } from '../core/storage.js';
import { PLATFORM, keyAction, registerKeys, exitApp, deviceInfo, onVisibility, onPointer } from '../platform/index.js';
import { nav } from './nav.js';
import { icon } from './icons.js';
import { player } from '../player/index.js';
import { computeCaps } from '../player/uq.js';
import { loadLibrary, flushLibrary } from '../data/library.js';
import { listSources, activeId, getSource, setActive } from '../data/sources.js';
import { Catalog } from '../data/catalog.js';
import { APP_VERSION } from '../core/config.js';
// Cœur de l'interface : scène 960×540 agrandie à l'écran, pile d'écrans avec retour du focus,
// répartition des touches de la télécommande, fenêtres de dialogue et messages courts.

const LONG_MS = 650; // appui long sur OK (épingler)
const screens = {};
export function registerScreen(name, factory) { screens[name] = factory; }

export const app = {
  stack: [], modals: [], info: null, caps: null, perf: { boot: 0, keys: [] },
  catalogs: {},

  async start() {
    const t0 = perfNow();
    this.root = document.getElementById('app');
    this.host = document.getElementById('video-host');
    fitStage(); window.addEventListener('resize', fitStage);
    registerKeys();
    this.info = deviceInfo(); this.caps = computeCaps(this.info);
    player.init(this.host);
    player.on('opening', () => this.host.classList.add('on'));
    player.on('stopped', () => this.host.classList.remove('on'));
    document.addEventListener('keydown', (e) => this.onKey(e), true);
    document.addEventListener('keyup', (e) => this.onKeyUp(e), true);
    window.addEventListener('blur', () => this.cancelPress());
    bindPointer();
    // Coupure réseau : un message reste affiché tant que la connexion n'est pas revenue.
    window.addEventListener('offline', () => this.toast('Connexion Internet perdue. La lecture reprendra dès son retour.', 36e5));
    window.addEventListener('online', () => this.toast('Connexion Internet rétablie.', 2500));
    onVisibility((visible) => { if (!visible) { flushLibrary(); player.suspend(); } else player.restore(); const s = this.top(); if (s && s.visibility) s.visibility(visible); });
    window.__onExit = () => { flushLibrary(); player.stop(); };
    nav.onMeasure = (kind, ms) => { const k = this.perf.keys; k.push(ms); if (k.length > 200) k.shift(); };
    await loadLibrary();
    this.perf.boot = Math.round(perfNow()); // depuis le lancement de la page (inclut le chargement du code)
    this.perf.init = Math.round(perfNow() - t0);
    this.route();
  },
  /** Premier écran selon l'état : aucune playlist → accueil d'ajout ; aucun mode → choix du mode. */
  route() {
    const splash = document.getElementById('splash'); if (splash) splash.remove();
    if (!listSources().length) return this.reset('welcome');
    const mode = prefs.get('mode', null);
    if (!mode) return this.reset('mode');
    this.reset(mode === 'receiver' ? 'receiver' : mode === 'simple' ? 'simple' : 'advanced');
  },
  get source() { const id = activeId(); return id ? getSource(id) : null; },
  catalog(src) {
    src = src || this.source; if (!src) return null;
    const c = this.catalogs[src.id];
    if (c) { c.src = src; return c; }
    return (this.catalogs[src.id] = new Catalog(src));
  },
  dropCatalog(id) { delete this.catalogs[id]; },
  useSource(id) { setActive(id); this.emit('source'); },

  // Pile d'écrans --------------------------------------------------------------------------
  top() { return this.stack[this.stack.length - 1] || null; },
  /** Thème clair (réglage local, sombre par défaut). Le lecteur, la fiche, le récepteur et l'écran d'expiration restent sombres. */
  theme() {
    const t = this.top(); const keepDark = t && /(^| )(detail|expired|playing|receiver)( |$)/.test(t.el.className);
    document.body.classList.toggle('light', prefs.get('theme', 'dark') === 'light' && !keepDark);
  },
  go(name, params) {
    const prev = this.top();
    if (prev) { prev.lastFocus = nav.cur; if (prev.leave) prev.leave(); prev.el.style.display = 'none'; }
    const s = screens[name](params || {}); s.name = name;
    this.stack.push(s); this.root.appendChild(s.el); this.theme();
    nav.layers = nav.layers.filter((l) => !l.screen); nav.layers.unshift({ el: s.el, screen: true });
    nav.cur = null;
    if (s.enter) s.enter(false); else nav.enterZone(s.el);
    return s;
  },
  replace(name, params) { const old = this.stack.pop(); if (old) this.destroy(old); return this.go(name, params); },
  reset(name, params) { while (this.stack.length) this.destroy(this.stack.pop()); return this.go(name, params); },
  back() {
    if (this.stack.length <= 1) return this.askExit();
    this.destroy(this.stack.pop());
    const s = this.top(); s.el.style.display = ''; this.theme();
    nav.layers = nav.layers.filter((l) => !l.screen); nav.layers.unshift({ el: s.el, screen: true });
    nav.cur = null;
    if (s.enter) s.enter(true, s.lastFocus);
    else if (s.lastFocus && s.el.contains(s.lastFocus)) nav.focus(s.lastFocus); else nav.enterZone(s.el);
  },
  destroy(s) { if (s.leave) s.leave(); if (s.destroy) s.destroy(); s.el.remove(); },
  restoreFocus(s, fallback) { if (s.lastFocus && s.el.contains(s.lastFocus) && document.body.contains(s.lastFocus)) nav.focus(s.lastFocus, { noScroll: true }); else if (fallback) fallback(); else nav.enterZone(s.el); },

  // Événements internes (changement de playlist, mise à jour du catalogue…) -----------------
  listeners: {},
  on(n, f) { (this.listeners[n] = this.listeners[n] || []).push(f); return () => { this.listeners[n] = (this.listeners[n] || []).filter((x) => x !== f); }; },
  emit(n, a) { (this.listeners[n] || []).slice().forEach((f) => { try { f(a); } catch (e) { /* écouteur fautif */ } }); },

  // Touches --------------------------------------------------------------------------------
  onKey(e) {
    const k = keyAction(e); if (!k) return;
    const t0 = perfNow();
    const ae = document.activeElement;
    // Champ de saisie ouvert : le clavier du téléviseur garde la main, sauf pour en sortir.
    if (ae && (ae.tagName === 'INPUT' || ae.tagName === 'TEXTAREA')) {
      if (e.keyCode === 8) return; // effacement d'un caractère au clavier physique
      if (k.action === 'BACK' || k.action === 'OK' || k.action === 'UP' || k.action === 'DOWN') { ae.blur(); e.preventDefault(); if (ae.__done) ae.__done(); if (k.action === 'UP' || k.action === 'DOWN') nav.move(k.action); }
      return;
    }
    e.preventDefault(); e.stopPropagation();
    const m = this.modals[this.modals.length - 1];
    // Appui long sur OK (épingler un bouquet) : seulement sur les éléments qui le proposent (__long).
    // OK bref : action habituelle au relâchement. Appui maintenu LONG_MS : action longue, une seule fois.
    if (k.action === 'OK') {
      const p = this.press;
      // Répétition automatique pendant l'appui, y compris après l'ouverture du menu de l'appui long.
      if (p) { if (perfNow() - p.t0 < (p.done ? 10000 : 2500)) return; this.cancelPress(); }
    }
    if (k.action === 'OK' && !m) {
      const c = nav.cur;
      if (c && c.__long && document.body.contains(c)) {
        const np = this.press = { node: c, t0: perfNow(), done: false };
        // Minuterie en retard (processeur occupé, appareil lent) : le relâchement attend peut-être dans la file ;
        // on lui laisse le temps d'arriver avant de conclure à un appui long, pour qu'un OK bref ne devienne jamais un menu.
        const fire = () => {
          if (this.press !== np || np.done) return;
          const late = perfNow() - np.t0 - LONG_MS;
          if (late > 150 && !np.recheck) { np.recheck = true; np.timer = setTimeout(fire, 160); return; }
          np.done = true; try { c.__long(c); } catch (er) { /* sans effet */ }
        };
        np.timer = setTimeout(fire, LONG_MS);
        return;
      }
    }
    let handled = false;
    if (m) handled = m.key ? m.key(k.action, k) : false;
    else { const s = this.top(); if (s && s.key) handled = s.key(k.action, k); }
    if (!handled) {
      if (k.action === 'LEFT' || k.action === 'RIGHT' || k.action === 'UP' || k.action === 'DOWN') nav.move(k.action);
      else if (k.action === 'OK') nav.ok();
      else if (k.action === 'BACK') { if (m) m.close(); else this.back(); }
      else if (k.action === 'EXIT') { if (!m) this.askExit(); }
    }
    // Mesure jusqu'à l'image suivante : la touche est « ressentie » quand l'écran a changé.
    requestAnimationFrame(() => { const kk = this.perf.keys; kk.push(perfNow() - t0); if (kk.length > 200) kk.shift(); });
  },

  onKeyUp(e) {
    const p = this.press; if (!p) return;
    const k = keyAction(e); if (!k || k.action !== 'OK') return;
    e.preventDefault(); this.cancelPress();
    if (p.done || !document.body.contains(p.node)) return;
    const s = this.top(); if (s && s.key && s.key('OK', k)) return;
    if (nav.cur === p.node) nav.ok();
  },
  cancelPress() { const p = this.press; if (p) { clearTimeout(p.timer); this.press = null; } },

  // Fenêtres --------------------------------------------------------------------------------
  /** Ouvre une fenêtre modale. build(box, close) remplit la boîte. Renvoie { close }. */
  modal(build, opts) {
    opts = opts || {};
    const wrap = el('div', { class: 'modal' }); const box = el('div', { class: 'dialog' + (opts.cls ? ' ' + opts.cls : '') });
    wrap.appendChild(box); document.getElementById('app').appendChild(wrap);
    const prevFocus = nav.cur;
    const m = { wrap, box, key: null, closed: false,
      close: (v) => {
        if (m.closed) return; m.closed = true; wrap.remove();
        this.modals = this.modals.filter((x) => x !== m);
        nav.layers = nav.layers.filter((l) => l.el !== wrap);
        nav.cur = null; if (prevFocus && document.body.contains(prevFocus)) nav.focus(prevFocus, { noScroll: true });
        if (m.onClose) m.onClose(v);
      } };
    this.modals.push(m); nav.layers.push({ el: wrap });
    build(box, m);
    nav.cur = null;
    const first = box.querySelector('.f.default') || box.querySelector('.f');
    if (first) nav.focus(first);
    return m;
  },
  /** Question à boutons. Renvoie une promesse avec l'identifiant du bouton (ou null si Retour). */
  ask(title, text, buttons, opts) {
    opts = opts || {};
    return new Promise((resolve) => {
      const m = this.modal((box, mm) => {
        if (opts.lock) box.appendChild(el('div', { class: 'lockb', html: icon('lock') }));
        box.appendChild(el('h2', { text: title }));
        if (text) box.appendChild(el('p', { text }));
        const row = el('div', { class: 'actions' });
        buttons.forEach((b) => { const n = el('div', { class: 'btn f' + (b.primary ? ' primary' : '') + (b.danger ? ' danger' : '') + (b.default ? ' default' : ''), html: b.ic ? icon(b.ic) : '' }); n.appendChild(document.createTextNode(b.label)); n.__ok = () => mm.close(b.id); row.appendChild(n); });
        box.appendChild(row);
      }, { cls: opts.cls });
      m.onClose = (v) => resolve(v == null ? null : v);
    });
  },
  /** Confirmation. opts.center : maquette « Quitter le mode Récepteur », bouton par défaut en premier, pleine largeur. */
  confirm(title, text, okLabel, opts) {
    opts = opts || {};
    const no = { id: 'no', label: opts.cancel || 'Annuler', default: !opts.okFirst };
    const yes = { id: 'yes', label: okLabel, primary: !opts.danger, danger: !!opts.danger, default: !!opts.okFirst, ic: opts.okIc };
    const list = opts.center ? (opts.okFirst ? [yes, no] : [no, yes]) : [no, yes];
    return this.ask(title, text, list, { cls: opts.center ? 'center' : null, lock: opts.lock }).then((v) => v === 'yes');
  },
  /** Liste de choix (pistes audio, sous-titres, playlists…). options : [{ id, label, on }]. */
  choose(title, options) {
    return new Promise((resolve) => {
      const m = this.modal((box, mm) => {
        box.appendChild(el('h2', { text: title }));
        const list = el('div', { class: 'opts', 'data-scroll': 'y', style: { maxHeight: '360px', overflowY: 'hidden' } });
        options.forEach((o) => {
          const n = el('div', { class: 'opt f' + (o.on ? ' default' : ''), html: (o.on ? icon('check') : '<span style="width:18px;display:inline-block"></span>') });
          n.appendChild(el('span', { text: o.label })); n.__ok = () => mm.close(o.id); list.appendChild(n);
        });
        box.appendChild(list);
      });
      m.onClose = (v) => resolve(v === undefined ? null : v);
    });
  },
  /** Saisie d'un PIN au pavé virtuel ou avec les chiffres de la télécommande. Renvoie le PIN ou null. */
  pinPad(title, text, opts) {
    opts = opts || {};
    const min = opts.min || 4, max = opts.max || 8;
    return new Promise((resolve) => {
      let value = '';
      const dots = el('div', { class: 'pindots' });
      const draw = () => { clear(dots); const n = Math.max(min, value.length); for (let i = 0; i < n; i++) dots.appendChild(el('i', { class: i < value.length ? 'on' : '' })); };
      const m = this.modal((box, mm) => {
        box.appendChild(el('h2', { text: title }));
        const info = el('p', { text: text || (min === max ? min + ' chiffres' : '') }); box.appendChild(info); m.info = info;
        draw(); box.appendChild(dots);
        const pad = el('div', { class: 'pinpad', 'data-zone': 'pad' });
        ['1', '2', '3', '4', '5', '6', '7', '8', '9', '⌫', '0', 'OK'].forEach((d, i) => {
          const k = el('div', { class: 'k f' + (i === 0 ? ' default' : '') + (d === 'OK' ? ' ok' : ''), text: d });
          k.__ok = () => { if (d === '⌫') value = value.slice(0, -1); else if (d === 'OK') return submit(); else if (value.length < max) value += d; draw(); if (opts.autoSubmit && value.length === max) submit(); };
          pad.appendChild(k);
        });
        box.appendChild(pad);
        // Pas de bouton Annuler (maquette « Code administrateur ») : Retour efface puis ferme.
        if (opts.extra) { const row = el('div', { class: 'actions' }); opts.extra.forEach((b) => { const n = el('div', { class: 'btn sm f', text: b.label }); n.__ok = () => mm.close({ extra: b.id }); row.appendChild(n); }); box.appendChild(row); }
        if (opts.note) box.appendChild(el('div', { class: 'note', text: opts.note }));
        function submit() {
          if (value.length < min) { info.textContent = 'Le PIN compte au moins ' + min + ' chiffres.'; return; }
          if (opts.validate) { const err = opts.validate(value); if (err) { info.textContent = err; value = ''; draw(); return; } }
          mm.close(value);
        }
        mm.key = (a, k) => {
          if (a === 'DIGIT') { if (value.length < max) { value += k.digit; draw(); if (opts.autoSubmit && value.length === max) submit(); } return true; }
          if (a === 'BACK' && value.length) { value = value.slice(0, -1); draw(); return true; }
          return false;
        };
      }, { cls: 'center narrow pin' });
      m.onClose = (v) => resolve(v == null ? null : v);
    });
  },
  toast(text, ms) {
    if (this._toast) this._toast.remove();
    const t = el('div', { class: 'toast', text }); document.getElementById('app').appendChild(t); this._toast = t;
    clearTimeout(this._toastT); this._toastT = setTimeout(() => { t.remove(); if (this._toast === t) this._toast = null; }, ms || 3200);
  },
  /** Fenêtre de sortie (exigée par Samsung depuis l'écran d'accueil). Annuler a le focus. */
  async askExit() {
    if (this.modals.length) return;
    const ok = await this.confirm('Quitter TVPlayer One ?', null, 'Quitter');
    if (ok) { flushLibrary(); player.stop(); exitApp(); }
  },
  version: APP_VERSION,
};

/** Agrandit la scène 960×540 à la taille de l'écran : le texte reste net à toutes les définitions. */
function fitStage() {
  // Rapport le plus contraignant : rien ne déborde, même sur un écran qui n'est pas en 16:9.
  const z = Math.max(0.5, Math.min(window.innerWidth / 960, (window.innerHeight || 540) / 540));
  document.documentElement.style.zoom = String(z);
}
/** Magic Remote LG et pointeur Samsung : le survol donne le focus, le clic valide. */
function bindPointer() {
  let pointer = false;
  onPointer((v) => { pointer = v; document.body.classList.toggle('pointer', v); });
  document.addEventListener('mouseover', (e) => {
    const t = e.target && e.target.closest ? e.target.closest('.f') : null;
    if (!t) return;
    const layer = nav.rootEl(); if (layer && !layer.contains(t)) return;
    nav.focus(t, { noScroll: true });
  });
  let down = null;
  document.addEventListener('mousedown', (e) => { const t = e.target && e.target.closest ? e.target.closest('.f') : null; down = t && t.__long ? { t, at: perfNow() } : null; }, true);
  document.addEventListener('click', (e) => {
    if (e.isTrusted === false) return;
    const d = down; down = null;
    const t = e.target && e.target.closest ? e.target.closest('.f') : null;
    if (!t) return;
    const layer = nav.rootEl(); if (layer && !layer.contains(t)) return;
    if (t.tagName === 'INPUT') { t.focus(); return; }
    e.preventDefault(); nav.focus(t, { noScroll: true });
    if (d && d.t === t && t.__long && perfNow() - d.at >= LONG_MS) { t.__long(t); return; } // appui long de la Magic Remote
    if (t.__ok) t.__ok(t);
  }, true);
  void pointer; void PLATFORM;
}
