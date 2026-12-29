import { el, clear, fold } from '../core/util.js';
import { app } from './app.js';
import { nav, VirtualGrid } from './nav.js';
import { icon } from './icons.js';
import { miniVisual, splitName } from './bqvis.js';
import { pinsOf, togglePin, setPinOrder } from '../data/pins.js';
// Volet gauche compact (maquettes validées le 29 décembre 2026, après la recette sur téléviseur), partagé par Direct,
// Films et Séries : recherche, puis les bouquets épinglés (petite épingle, fond légèrement teinté, ordre choisi),
// un séparateur fin, puis les autres catégories du serveur dans son ordre. Pas d'intertitre ni de bouton permanent.
// Les raccourcis (toutes, favoris, récents, reprendre) sont des onglets de l'en-tête, gérés par chaque volet.
// Appui long sur OK : menu Épingler, Retirer, Déplacer, Ouvrir. Les épingles restent sur ce téléviseur et cette playlist.

const nf = (n) => String(n).replace(/\B(?=(\d{3})+(?!\d))/g, '\u202f');
const AR = 'ابتثجحخدذرزسشصضطظعغفقكلمنهوي'.split('').concat(['ء', 'ة', 'ى']);
const LAT = 'ABCDEFGHIJKLMNOPQRSTUVWXYZ'.split('');
const DIG = '0123456789'.split('');
export const sameCat = (a, b) => !!a && !!b && String(a.id) === String(b.id) && !!a.smart === !!b.smart;
const rowKey = (c) => (c.info ? 'i:' : c.pin ? 'p:' : 'c:') + c.id;

const LABELS = {
  live: { q: 'Rechercher un bouquet', open: 'Ouvrir le bouquet', pinOk: 'Bouquet épinglé sur ce téléviseur.', unpin: 'Bouquet retiré des épinglés.', none: 'Aucun bouquet trouvé' },
  movie: { q: 'Rechercher une catégorie', open: 'Ouvrir la catégorie', pinOk: 'Catégorie épinglée sur ce téléviseur.', unpin: 'Catégorie retirée des épinglées.', none: 'Aucune catégorie trouvée' },
};
LABELS.series = LABELS.movie;
const SEP = 7; // espace du séparateur fin entre épinglées et autres catégories

/**
 * o : { kind, src, zone, rowH, gap, host (élément du volet, pour le clavier), kbdCls,
 *       server() → [{ id, name, count? }], countOf(c), isSel(c),
 *       onFocus(c), onOpen(c), onSearch(on), onPins(), onMove(on), afterClose() }
 */
export function catMenu(o) {
  const L = LABELS[o.kind];
  const col = el('div', { class: 'cm' });
  const qz = el('div', { 'data-zone': o.zone + '-q' });
  const qbox = el('div', { class: 'vx-q cm-q f noscale', html: icon('search') });
  const qtxt = el('span', { class: 'qt', text: L.q }); qbox.appendChild(qtxt);
  const input = el('input', { class: 'vx-in', autocomplete: 'off', spellcheck: 'false' }); input.setAttribute('autocapitalize', 'off'); qbox.appendChild(input);
  qz.appendChild(qbox); col.appendChild(qz);
  const list = new VirtualGrid({ zone: o.zone, rowH: o.rowH || 27, gap: o.gap == null ? 2 : o.gap, pad: 4, overscan: 2, key: rowKey, grow: true,
    skip: (c) => !!c.info, render: renderRow,
    onFocus: (c) => { if (!c.info && !mv && o.onFocus) o.onFocus(c); },
    onOk: (c) => { if (mv) drop(); else if (!c.info) open(c); },
    onLong: (c) => { if (c.info || mv) return true; actions(c); return true; } });
  list.el.classList.add('vx-list', 'cm-list'); col.appendChild(list.el);
  const kbd = el('div', { class: 'vx-kbd ' + (o.kbdCls || ''), 'data-zone': o.zone + '-kbd' }); kbd.style.display = 'none'; o.host.appendChild(kbd);

  let rows = [], all = [], query = '', searching = false, layout = 'lat', pinned = {};
  let mv = null; // déplacement en cours : { id, order, orig }
  let hasVis = false; // au moins un drapeau ou visuel : les noms restent alignés
  const sid = () => (o.src ? o.src.id : '');

  function renderRow(c) {
    if (c.info) { const r = el('div', { class: 'cm-info' }); r.appendChild(el('span', { text: c.name })); return r; }
    const moving = mv && c.pin && String(c.id) === mv.id;
    const r = el('div', { class: 'lrow cm-row' + (o.isSel(c) ? ' sel' : '') + (c.pin ? ' pinrow' : '') + (moving ? ' moving' : '') });
    const vis = miniVisual(c.name); if (vis) r.insertAdjacentHTML('beforeend', vis); else if (hasVis) r.appendChild(el('span', { class: 'bqm none' }));
    const nm = el('span', { class: 'nm', text: c.name }); nm.setAttribute('dir', 'auto'); r.appendChild(nm);
    if (moving) r.insertAdjacentHTML('beforeend', icon('updown', 'mvi'));
    else if (c.pin) r.insertAdjacentHTML('beforeend', icon('pinf', 'pm'));
    const n = o.countOf(c); if (n != null) r.appendChild(el('span', { class: 'ct', text: nf(n) }));
    return r;
  }
  function build() {
    const sv = o.server() || [];
    const byId = {}; sv.forEach((c) => { byId[String(c.id)] = c; });
    const pins = (mv ? mv.order : pinsOf(sid(), o.kind)).filter((id) => byId[id]);
    pinned = {}; pins.forEach((id) => { pinned[id] = 1; });
    const q = fold(query.trim()); const match = (c) => !q || fold(c.name).indexOf(q) >= 0;
    const pf = pins.map((id) => byId[id]).filter(match), rest = sv.filter((c) => !pinned[String(c.id)] && match(c));
    const out = pf.map((c) => Object.assign({}, c, { pin: 1 }));
    const sepAt = pf.length && rest.length ? out.length : -1;
    rest.forEach((c) => out.push(c));
    if (q && !out.length) out.push({ info: 1, id: 'none', name: L.none });
    rows = out; all = sv; hasVis = out.some((c) => !c.info && miniVisual(c.name));
    list.setSep(sepAt, SEP);
  }
  function redraw(keep) {
    const cur = nav.cur && list.el.contains(nav.cur) ? list.items[list.sel] : null;
    build(); list.setItems(rows, keep);
    if (cur && keep) { const i = rows.findIndex((r) => !r.info && String(r.id) === String(cur.id)); if (i >= 0) list.select(i, true); else list.focusSel(); }
  }
  function toggle(c) {
    const on = togglePin(sid(), o.kind, c.id);
    app.toast(on ? L.pinOk : L.unpin, 1600);
    redraw(true); app.emit('pins', { kind: o.kind }); if (o.onPins) o.onPins();
  }
  function open(c) { if (searching) closeSearch(true); o.onOpen(c); }
  /** Sélectionne la ligne de la catégorie c. */
  function toSel(c, focus) {
    const i = c && !c.smart ? rows.findIndex((r) => !r.info && String(r.id) === String(c.id)) : -1;
    if (i >= 0) { list.select(i, focus !== false); return true; }
    if (focus !== false) { if (!list.enter()) nav.focus(qbox); }
    return false;
  }

  // Appui long sur OK : petit menu sur la ligne. Rien n'est envoyé au serveur.
  function actions(c) {
    const isPin = !!pinned[String(c.id)];
    const many = Object.keys(pinned).length > 1 && !query;
    const opts = isPin
      ? [['unpin', 'Retirer des épinglés', 'pinf'], many ? ['move', 'Déplacer', 'updown'] : null, ['open', L.open, 'chevron'], ['no', 'Annuler', 'back']]
      : [['pin', 'Épingler', 'pinf'], ['open', L.open, 'chevron'], ['no', 'Annuler', 'back']];
    const m = app.modal((box, mm) => {
      const sn = splitName(c.name);
      const h = el('h2', { text: (sn.pfx ? sn.pfx + ' · ' : '') + sn.rest }); h.setAttribute('dir', 'auto'); box.appendChild(h);
      box.appendChild(el('p', { text: isPin ? 'Épinglé sur ce téléviseur, pour cette playlist.' : 'L’épingle reste sur ce téléviseur, pour cette playlist.' }));
      const lw = el('div', { class: 'opts' });
      opts.filter(Boolean).forEach((a) => { const n = el('div', { class: 'opt f' + (a[0] === 'no' ? '' : '') + (a === opts[0] ? ' default' : ''), html: icon(a[2]) }); n.appendChild(el('span', { text: a[1] })); n.__ok = () => mm.close(a[0]); lw.appendChild(n); });
      box.appendChild(lw);
    }, { cls: 'catact narrow' });
    m.onClose = (v) => {
      if (v === 'pin' || v === 'unpin') toggle(c);
      else if (v === 'open') open(c);
      else if (v === 'move') startMove(c);
    };
  }
  function startMove(c) {
    const order = pinsOf(sid(), o.kind).filter((id) => all.some((x) => String(x.id) === id));
    mv = { id: String(c.id), order: order.slice(), orig: order.slice() };
    redraw(true); if (o.onMove) o.onMove(true);
  }
  function step(d) {
    const i = mv.order.indexOf(mv.id), j = i + d;
    if (i < 0 || j < 0 || j >= mv.order.length) return;
    mv.order[i] = mv.order[j]; mv.order[j] = mv.id;
    build(); list.setItems(rows, true);
    const k = rows.findIndex((r) => r.pin && String(r.id) === mv.id); if (k >= 0) list.select(k, true);
  }
  function endMove(save) {
    const id = mv.id; if (save) setPinOrder(sid(), o.kind, mv.order); mv = null;
    redraw(true); const k = rows.findIndex((r) => r.pin && String(r.id) === id); if (k >= 0) list.select(k, true);
    if (o.onMove) o.onMove(false);
    if (save) { app.toast('Ordre enregistré sur ce téléviseur.', 1600); app.emit('pins', { kind: o.kind }); if (o.onPins) o.onPins(); }
  }
  function drop() { endMove(true); }

  // Recherche : la liste se filtre à chaque lettre ; clavier latin, arabe et chiffres.
  function drawKbd() {
    clear(kbd);
    const key = (label, fn, cls, html) => { const k = el('div', { class: 'key f noscale' + (cls ? ' ' + cls : '') }); if (html) k.innerHTML = html; else k.textContent = label; k.__ok = fn; kbd.appendChild(k); return k; };
    (layout === 'ar' ? AR : layout === 'dig' ? DIG : LAT).forEach((c) => key(c, () => setQuery(query + c), layout === 'ar' ? 'ar' : ''));
    key('Espace', () => setQuery(query + ' '), 'w2');
    key('Effacer', () => setQuery(query.slice(0, -1)), 'w2');
    key(layout === 'ar' ? 'ABC' : 'ع', () => { layout = layout === 'ar' ? 'lat' : 'ar'; drawKbd(); nav.focus(kbd.firstChild); }, 'w1 ar');
    key(layout === 'dig' ? 'ABC' : '123', () => { layout = layout === 'dig' ? 'lat' : 'dig'; drawKbd(); nav.focus(kbd.firstChild); }, 'w1');
    key('', () => { input.value = query; input.focus(); }, 'w2', icon('msg') + '<span>Clavier TV</span>');
    key('Fermer', () => closeSearch(), 'w2');
  }
  function setQuery(q) { query = q; qtxt.textContent = q || L.q; qbox.classList.toggle('has', !!q); redraw(false); }
  input.addEventListener('input', () => setQuery(input.value));
  input.__done = () => { setQuery(input.value); nav.focus(kbd.firstChild); };
  function openSearch() { layout = 'lat'; searching = true; if (o.onSearch) o.onSearch(true); kbd.style.display = ''; drawKbd(); nav.focus(kbd.firstChild); }
  function closeSearch(silent) {
    searching = false; if (o.onSearch) o.onSearch(false); kbd.style.display = 'none';
    query = ''; qtxt.textContent = L.q; qbox.classList.remove('has'); redraw(false);
    if (!silent && o.afterClose) o.afterClose();
  }
  qbox.__ok = () => (searching ? nav.focus(kbd.firstChild) : openSearch());

  /** Touches propres au menu ; renvoie vrai si la touche est prise. Les panneaux gèrent ◀ ▶ et Retour. */
  function key(a, k) {
    const c0 = nav.cur; const inList = c0 && list.el.contains(c0), inKbd = c0 && kbd.contains(c0), inQ = c0 === qbox;
    if (mv) { // déplacement : ▲ ▼ déplacent, OK pose, Retour annule
      if (a === 'UP' || a === 'DOWN') { step(a === 'UP' ? -1 : 1); return true; }
      if (a === 'OK') { drop(); return true; }
      if (a === 'BACK') { endMove(false); app.toast('Déplacement annulé.', 1200); return true; }
      return true;
    }
    if (inKbd) {
      if (a === 'BACK') { closeSearch(); return true; }
      if (a === 'DIGIT') { setQuery(query + k.digit); return true; }
      if (a === 'LEFT' && !nav.move('LEFT')) { if (!list.enter()) nav.focus(qbox); return true; }
      return a === 'LEFT';
    }
    if (inList || inQ) {
      if (a === 'CH_UP' || a === 'CH_DOWN') { if (inList) list.page(a === 'CH_UP' ? -1 : 1); return true; }
      if ((a === 'YELLOW' || a === 'GREEN') && inList) { const c = list.items[list.sel]; if (c && !c.info) toggle(c); return true; }
      if (a === 'UP' && inList && !list.move('UP')) { nav.focus(qbox); return true; }
      if (a === 'UP' && inQ) return o.onTop ? o.onTop() : true;
      if (a === 'DOWN' && inQ) { list.enter(); return true; }
      if (a === 'BACK' && searching) { closeSearch(); return true; }
    }
    return false;
  }
  return {
    col, list, qbox, kbd,
    rows: () => rows, all: () => all, searching: () => searching, query: () => query,
    redraw, toSel, key, closeSearch, openSearch, isPinned: (id) => !!pinned[String(id)], moving: () => !!mv,
    has: (n) => !!n && (list.el.contains(n) || n === qbox || kbd.contains(n)),
    inKbd: (n) => !!n && kbd.contains(n),
  };
}
