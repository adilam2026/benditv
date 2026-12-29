import { el, clear, fold } from '../core/util.js';
import { app } from './app.js';
import { nav, VirtualGrid } from './nav.js';
import { icon } from './icons.js';
import { miniVisual, splitName } from './bqvis.js';
import { pinsOf, togglePin, setPinOrder } from '../data/pins.js';
// Menu Catégories en trois parties (maquettes validées le 29 décembre 2026), partagé par Direct, Films et Séries :
// barre de recherche fixe, puis Raccourcis, puis les bouquets épinglés (fond teinté, épingle, ordre choisi),
// puis tous les bouquets ou catégories du serveur, dans son ordre, avec leurs compteurs.
// Appui long sur OK (ou touche jaune) : épingler ou retirer. Les épingles restent sur ce téléviseur et cette playlist.

const nf = (n) => String(n).replace(/\B(?=(\d{3})+(?!\d))/g, '\u202f');
const AR = 'ابتثجحخدذرزسشصضطظعغفقكلمنهوي'.split('').concat(['ء', 'ة', 'ى']);
const LAT = 'ABCDEFGHIJKLMNOPQRSTUVWXYZ'.split('');
const DIG = '0123456789'.split('');
export const sameCat = (a, b) => !!a && !!b && String(a.id) === String(b.id) && !!a.smart === !!b.smart;
const rowKey = (c) => (c.h ? 'h:' : c.info ? 'i:' : c.act ? 'a:' : c.smart ? 's:' : c.pin ? 'p:' : 'c:') + c.id;

const LABELS = {
  live: { pinned: 'Bouquets favoris', all: 'Tous les bouquets', one: 'bouquet', help: 'Appui long sur OK pour épingler.', reo: 'Réorganiser mes bouquets', title: 'Réorganiser mes bouquets favoris', pinOk: 'Bouquet épinglé sur ce téléviseur.', unpin: 'Bouquet retiré des favoris.' },
  movie: { pinned: 'Catégories épinglées', all: 'Toutes les catégories', one: 'catégorie', help: 'Appui long sur OK pour épingler.', reo: 'Réorganiser mes catégories', title: 'Réorganiser mes catégories épinglées', pinOk: 'Catégorie épinglée sur ce téléviseur.', unpin: 'Catégorie retirée des épingles.' },
};
LABELS.series = LABELS.movie;

/**
 * o : { kind, src, zone, rowH, gap, host (élément du volet, pour le clavier), kbdCls,
 *       shortcuts() → [{ id, name, ic }], server() → [{ id, name, count? }], countOf(c), isSel(c),
 *       onFocus(c), onOpen(c), onSearch(on), onPins() }
 */
export function catMenu(o) {
  const L = LABELS[o.kind];
  const col = el('div', { class: 'cm' });
  const qz = el('div', { 'data-zone': o.zone + '-q' });
  const qbox = el('div', { class: 'vx-q cm-q f noscale', html: icon('search') });
  const qtxt = el('span', { class: 'qt', text: 'Rechercher une catégorie' }); qbox.appendChild(qtxt);
  const input = el('input', { class: 'vx-in', autocomplete: 'off', spellcheck: 'false' }); input.setAttribute('autocapitalize', 'off'); qbox.appendChild(input);
  qz.appendChild(qbox); col.appendChild(qz);
  const list = new VirtualGrid({ zone: o.zone, rowH: o.rowH || 28, gap: o.gap == null ? 2 : o.gap, pad: 4, overscan: 2, key: rowKey,
    skip: (c) => !!(c.h || c.info), render: renderRow,
    onFocus: (c) => { if (!c.h && !c.info && !c.act && o.onFocus) o.onFocus(c); },
    onOk: (c) => { if (c.act === 'reorder') reorder(); else if (!c.h && !c.info) open(c); },
    onLong: (c) => { if (c.h || c.info || c.act || c.smart) return false; toggle(c); return true; } });
  list.el.classList.add('vx-list', 'cm-list'); col.appendChild(list.el);
  const kbd = el('div', { class: 'vx-kbd ' + (o.kbdCls || ''), 'data-zone': o.zone + '-kbd' }); kbd.style.display = 'none'; o.host.appendChild(kbd);

  let rows = [], all = [], query = '', searching = false, layout = 'lat', pinned = {};
  const sid = () => (o.src ? o.src.id : '');

  function renderRow(c) {
    if (c.h) {
      const r = el('div', { class: 'vx-h cm-h' + (c.pinH ? ' pinrow top' : '') });
      if (c.ic) r.insertAdjacentHTML('beforeend', icon(c.ic, c.pinH ? 'red' : ''));
      r.appendChild(el('b', { text: c.name }));
      if (c.count != null) r.appendChild(el('span', { text: nf(c.count) }));
      return r;
    }
    if (c.info) { const r = el('div', { class: 'cm-info pinrow bot' }); r.appendChild(el('span', { text: c.name })); return r; }
    if (c.act) { const r = el('div', { class: 'lrow cm-act pinrow bot', html: icon('updown') }); r.appendChild(el('span', { class: 'nm', text: c.name })); return r; }
    const r = el('div', { class: 'lrow' + (o.isSel(c) ? ' sel' : '') + (c.smart ? ' smart' : '') + (c.pin ? ' pinrow' + (c.last ? ' bot' : '') : '') });
    if (c.smart) { if (c.ic) r.insertAdjacentHTML('beforeend', icon(c.ic)); }
    else { const mv = miniVisual(c.name); if (mv) r.insertAdjacentHTML('beforeend', mv); else if (c.pin) r.insertAdjacentHTML('beforeend', icon('pinf', 'red')); else r.appendChild(el('span', { class: 'bqm none' })); }
    r.appendChild(el('span', { class: 'nm', text: c.name }));
    if (!c.pin && pinned[String(c.id)]) r.insertAdjacentHTML('beforeend', icon('pinf', 'pm'));
    const n = o.countOf(c); if (n != null) r.appendChild(el('span', { class: 'ct', text: nf(n) }));
    return r;
  }
  function build() {
    const sc = o.shortcuts() || []; const sv = o.server() || [];
    const byId = {}; sv.forEach((c) => { byId[String(c.id)] = c; });
    const pins = pinsOf(sid(), o.kind).filter((id) => byId[id]);
    pinned = {}; pins.forEach((id) => { pinned[id] = 1; });
    const q = fold(query.trim()); const match = (c) => !q || fold(c.name).indexOf(q) >= 0;
    const scf = sc.filter(match), pf = pins.map((id) => byId[id]).filter(match), svf = sv.filter(match);
    const out = [];
    if (scf.length) { out.push({ h: 1, id: 'sc', name: 'Raccourcis', ic: 'bolt' }); scf.forEach((c) => out.push(Object.assign({ smart: true }, c))); }
    if (pf.length || !q) {
      out.push({ h: 1, id: 'pin', name: L.pinned, ic: 'pinf', pinH: 1, count: pins.length || null });
      pf.forEach((c, i) => out.push(Object.assign({}, c, { pin: 1, last: i === pf.length - 1 && (pins.length < 2 || q) })));
      if (!pins.length) out.push({ info: 1, id: 'help', name: L.help });
      else if (pins.length > 1 && !q) out.push({ act: 'reorder', id: 'reorder', name: L.reo });
    }
    if (svf.length) out.push({ h: 1, id: 'all', name: q ? (o.kind === 'live' ? (svf.length > 1 ? svf.length + ' bouquets trouvés' : '1 bouquet trouvé') : (svf.length > 1 ? svf.length + ' catégories trouvées' : '1 catégorie trouvée')) : L.all, count: q ? null : svf.length });
    svf.forEach((c) => out.push(c));
    if (q && !scf.length && !pf.length && !svf.length) out.push({ h: 1, id: 'none', name: o.kind === 'live' ? 'Aucun bouquet trouvé' : 'Aucune catégorie trouvée' });
    rows = out; all = sc.map((c) => Object.assign({ smart: true }, c)).concat(sv);
  }
  function redraw(keep) {
    const cur = nav.cur && list.el.contains(nav.cur) ? list.items[list.sel] : null;
    build(); list.setItems(rows, keep);
    if (cur && keep) { const k = rowKey(cur); let i = rows.findIndex((r) => rowKey(r) === k); if (i < 0 && cur.pin) i = rows.findIndex((r) => !r.h && !r.smart && !r.pin && String(r.id) === String(cur.id)); if (i >= 0) list.select(i, true); else list.focusSel(); }
  }
  function toggle(c) {
    const on = togglePin(sid(), o.kind, c.id);
    app.toast(on ? L.pinOk : L.unpin, 1600);
    redraw(true); app.emit('pins', { kind: o.kind }); if (o.onPins) o.onPins();
  }
  function open(c) { if (searching) closeSearch(true); o.onOpen(c); }
  /** Sélectionne la ligne de la catégorie c (la ligne épinglée d'abord). */
  function toSel(c, focus) {
    const i = c ? rows.findIndex((r) => !r.h && !r.info && !r.act && sameCat(r, c)) : -1;
    if (i >= 0) { list.select(i, focus !== false); return true; }
    if (focus !== false) { if (!list.enter()) nav.focus(qbox); }
    return false;
  }

  // Réorganiser : OK prend un bouquet, ▲ ▼ le déplace, OK le pose ; Valider l'ordre enregistre sur ce téléviseur.
  function reorder() {
    const sv = o.server() || []; const byId = {}; sv.forEach((c) => { byId[String(c.id)] = c; });
    const order = pinsOf(sid(), o.kind).filter((id) => byId[id]); let moving = -1;
    if (order.length < 2) return;
    app.modal((box, m) => {
      const h = el('h2', { text: L.title }); box.appendChild(h);
      box.appendChild(el('p', { text: 'OK pour prendre, ▲ ▼ pour déplacer, OK pour poser. L’ordre reste sur ce téléviseur et c’est aussi celui de l’Accueil.' }));
      const lw = el('div', { class: 'reo', 'data-zone': 'reo', 'data-scroll': 'y' }); box.appendChild(lw);
      const act = el('div', { class: 'actions', 'data-zone': 'reo-act' });
      const ok = el('div', { class: 'btn primary f', html: icon('check') }); ok.appendChild(document.createTextNode('Valider l’ordre'));
      ok.__ok = () => { setPinOrder(sid(), o.kind, order); m.close('ok'); };
      const no = el('div', { class: 'btn f', text: 'Annuler' }); no.__ok = () => m.close(null);
      act.appendChild(ok); act.appendChild(no); box.appendChild(act);
      function draw(focusIdx) {
        clear(lw);
        order.forEach((id, i) => {
          const c = byId[id]; const r = el('div', { class: 'reo-row f noscale' + (i === moving ? ' moving' : ''), html: icon(i === moving ? 'updown' : 'grip') });
          r.appendChild(el('span', { class: 'n', text: String(i + 1) }));
          const mv = miniVisual(c.name); if (mv) r.insertAdjacentHTML('beforeend', mv);
          r.appendChild(el('span', { class: 'nm', text: c.name }));
          r.__ok = () => { moving = i; const sn = splitName(c.name); h.textContent = 'Déplacez « ' + (sn.pfx ? sn.pfx + ' · ' : '') + sn.rest + ' »'; draw(i); };
          lw.appendChild(r);
        });
        if (focusIdx != null && lw.children[focusIdx]) nav.focus(lw.children[focusIdx]);
      }
      m.key = (a) => {
        if (moving < 0) return false;
        if (a === 'UP' || a === 'DOWN') {
          const j = moving + (a === 'UP' ? -1 : 1);
          if (j >= 0 && j < order.length) { const t = order[moving]; order[moving] = order[j]; order[j] = t; moving = j; }
          draw(moving); return true;
        }
        if (a === 'OK' || a === 'BACK') { const i = moving; moving = -1; h.textContent = L.title; draw(i); return true; }
        return a === 'LEFT' || a === 'RIGHT';
      };
      draw();
    }, { cls: 'reorder' }).onClose = (v) => { redraw(true); if (v) app.emit('pins', { kind: o.kind }); if (v && o.onPins) o.onPins(); if (v) app.toast('Ordre enregistré sur ce téléviseur.', 1600); };
  }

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
  function setQuery(q) { query = q; qtxt.textContent = q || 'Rechercher une catégorie'; qbox.classList.toggle('has', !!q); redraw(false); }
  input.addEventListener('input', () => setQuery(input.value));
  input.__done = () => { setQuery(input.value); nav.focus(kbd.firstChild); };
  function openSearch() { layout = 'lat'; searching = true; if (o.onSearch) o.onSearch(true); kbd.style.display = ''; drawKbd(); nav.focus(kbd.firstChild); }
  function closeSearch(silent) {
    searching = false; if (o.onSearch) o.onSearch(false); kbd.style.display = 'none';
    query = ''; qtxt.textContent = 'Rechercher une catégorie'; qbox.classList.remove('has'); redraw(false);
    if (!silent && o.afterClose) o.afterClose();
  }
  qbox.__ok = () => (searching ? nav.focus(kbd.firstChild) : openSearch());

  /** Touches propres au menu ; renvoie vrai si la touche est prise. Les panneaux gèrent ◀ ▶ et Retour. */
  function key(a, k) {
    const c0 = nav.cur; const inList = c0 && list.el.contains(c0), inKbd = c0 && kbd.contains(c0), inQ = c0 === qbox;
    if (inKbd) {
      if (a === 'BACK') { closeSearch(); return true; }
      if (a === 'DIGIT') { setQuery(query + k.digit); return true; }
      if (a === 'LEFT' && !nav.move('LEFT')) { if (!list.enter()) nav.focus(qbox); return true; }
      return a === 'LEFT';
    }
    if (inList || inQ) {
      if (a === 'CH_UP' || a === 'CH_DOWN') { if (inList) list.page(a === 'CH_UP' ? -1 : 1); return true; }
      if ((a === 'YELLOW' || a === 'GREEN') && inList) { const c = list.items[list.sel]; if (c && !c.h && !c.info && !c.act && !c.smart) toggle(c); return true; }
      if (a === 'UP' && inList && !list.move('UP')) { nav.focus(qbox); return true; }
      if (a === 'UP' && inQ) return true;
      if (a === 'DOWN' && inQ) { list.enter(); return true; }
      if (a === 'BACK' && searching) { closeSearch(); return true; }
    }
    return false;
  }
  return {
    col, list, qbox, kbd,
    rows: () => rows, all: () => all, searching: () => searching, query: () => query,
    redraw, toSel, key, closeSearch, openSearch, isPinned: (id) => !!pinned[String(id)],
    has: (n) => !!n && (list.el.contains(n) || n === qbox || kbd.contains(n)),
    inKbd: (n) => !!n && kbd.contains(n),
  };
}
