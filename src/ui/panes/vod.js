import { el, clear } from '../../core/util.js';
import { app } from '../app.js';
import { nav, VirtualGrid } from '../nav.js';
import { shead, clock, gbtn, posterCard, emptyState, hints, listRow } from '../components.js';
// Films et Séries. Avancé : catégories en pastilles en haut, six affiches par ligne.
// Simplifié : catégories à gauche, cinq affiches par ligne, rien d'autre.
// Une catégorie est chargée à la fois, à la demande, puis gardée en cache (jamais de requêtes parallèles).

const nf = (n) => String(n).replace(/\B(?=(\d{3})+(?!\d))/g, '\u202f');

export function vodPane(ctx, kind) {
  const simple = !!ctx.full;
  const word = kind === 'movie' ? ['film', 'films'] : ['série', 'séries'];
  const root = el('div', { class: 'pane' });
  const head = shead(kind === 'movie' ? 'Films' : 'Séries', '', simple ? () => ctx.toMenu() : null); root.appendChild(head);
  const clk = clock([gbtn('search', () => ctx.open('search'))]); root.appendChild(clk);
  const src = app.source; const cat = app.catalog(src);
  let cats = [], cur = null, token = 0, loaded = false;

  let filters = null, catList = null;
  if (simple) {
    const box = el('div', { class: 'cats' }); box.appendChild(el('div', { class: 'col-h', html: '<b>Catégories</b>' }));
    catList = new VirtualGrid({ zone: 'cats', rowH: 30, gap: 3, pad: 3, key: (c) => c.id,
      render: (c) => listRow(c.name, countOf(c), { sel: cur && c.id === cur.id }),
      onFocus: (c) => pickSoon(c), onOk: (c) => { pick(c); if (grid.items.length) grid.enter(); } });
    box.appendChild(catList.el); root.appendChild(box);
  } else {
    filters = el('div', { class: 'filters', 'data-zone': 'filters', 'data-scroll': 'x', 'data-pad': '40' }); root.appendChild(filters);
  }
  const G = simple ? { cols: 5, rowH: 214, gap: 16, left: '232px', top: '66px', right: '14px' } : { cols: 6, rowH: 152, gap: 15, left: '22px', top: '106px', right: '20px' };
  const grid = new VirtualGrid({ zone: 'posters', cols: G.cols, rowH: G.rowH, gap: G.gap, pad: 8, key: (x) => x.id,
    render: (x) => posterCard(x, { kind, h: G.rowH - 24 }), onOk: (x) => app.go('detail', { src: app.source, item: x, kind, cat: cur && cur.name }) });
  Object.assign(grid.el.style, { position: 'absolute', top: G.top, left: G.left, right: G.right, bottom: '30px' });
  root.appendChild(grid.el);
  root.appendChild(hints([['OK', 'Ouvrir la fiche'], ['CH ▲▼', 'Page'], ['back', simple ? 'Retour' : 'Menu']]));
  const state = el('div'); root.appendChild(state);
  if (simple) state.style.cssText = 'position:absolute;left:232px;right:0;top:0;bottom:0;pointer-events:none';

  function countOf(c) {
    if (c.count != null) return nf(c.count);
    if (cat.items[kind + ':' + c.id]) return nf(cat.items[kind + ':' + c.id].length);
    return null;
  }
  function drawHead() { head.__sub.textContent = cur ? cur.name + (grid.items.length ? ' · ' + nf(grid.items.length) + ' ' + word[grid.items.length > 1 ? 1 : 0] : '') : ''; }
  function drawPills() {
    clear(filters);
    cats.forEach((c) => { const p = el('div', { class: 'fpill f noscale' + (cur && c.id === cur.id ? ' sel' : ''), text: c.name }); p.__ok = () => { pick(c); if (grid.items.length) grid.enter(); }; p.__focus = () => pickSoon(c); filters.appendChild(p); });
  }
  let pickT = 0; function pickSoon(c) { clearTimeout(pickT); pickT = setTimeout(() => pick(c), 350); }
  async function pick(c) {
    clearTimeout(pickT);
    if (cur && cur.id === c.id && grid.items.length) return;
    cur = c;
    if (filters) Array.prototype.forEach.call(filters.children, (p, i) => p.classList.toggle('sel', cats[i] === c));
    if (catList) catList.refreshAll();
    const tok = ++token; clear(state); grid.setItems([]); drawHead();
    const wait = emptyState('Chargement…'); state.appendChild(wait);
    try {
      const items = await cat.itemsOf(kind, c.id); if (tok !== token) return;
      clear(state); grid.setItems(items); drawHead(); if (catList) catList.refreshAll();
      if (!items.length) state.appendChild(emptyState('Cette catégorie est vide.'));
    } catch (e) { if (tok !== token) return; clear(state); const s = emptyState(e.message || 'Chargement impossible.', 'Réessayer', () => { cur = null; pick(c); }); s.style.pointerEvents = 'auto'; state.appendChild(s); }
  }
  async function load() {
    if (loaded) return true;
    if (!src) { state.appendChild(emptyState('Aucune playlist.')); return false; }
    const wait = emptyState('Chargement des catégories…'); state.appendChild(wait);
    try {
      if (src.type === 'm3u') await cat.loadLive();
      cats = await cat.categories(kind);
    } catch (e) { clear(state); state.appendChild(emptyState(e.message || 'Chargement impossible.')); return false; }
    clear(state);
    if (!cats.length) { state.appendChild(emptyState(src.type === 'stalker' ? 'Les films et séries des portails MAC ne sont pas encore pris en charge.' : 'Cette playlist ne contient pas de ' + word[1] + '.')); return false; }
    loaded = true;
    if (catList) catList.setItems(cats); else drawPills();
    await pick(cats[0]); return true;
  }
  return {
    el: root,
    async enter(how) {
      const ok = await load(); if (!ok) { nav.enterZone(root); return; }
      if (how === 'menu') return;
      if (grid.items.length) grid.enter(); else if (catList) catList.enter(); else nav.enterZone(filters);
    },
    leave() { clearTimeout(pickT); },
    destroy() { if (clk.__stop) clk.__stop(); },
    key(a) {
      if (a === 'CH_UP' || a === 'CH_DOWN') { if (nav.cur && grid.el.contains(nav.cur)) grid.page(a === 'CH_UP' ? -1 : 1); else if (catList && nav.cur && catList.el.contains(nav.cur)) catList.page(a === 'CH_UP' ? -1 : 1); return true; }
      if (simple && a === 'LEFT' && nav.cur && grid.el.contains(nav.cur) && grid.sel % G.cols === 0) { catList.enter(); return true; }
      return false;
    },
  };
}
