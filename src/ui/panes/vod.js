import { el, clear } from '../../core/util.js';
import { app } from '../app.js';
import { nav, VirtualGrid } from '../nav.js';
import { pageTitle, clock, posterCard, emptyState, hints } from '../components.js';
// Films et Séries : catégories en haut, affiches en grille virtualisée. Une catégorie est chargée
// à la fois, à la demande, puis gardée en cache (jamais de requêtes parallèles vers le serveur).

export function vodPane(ctx, kind) {
  const root = el('div', { class: 'pane' });
  root.appendChild(pageTitle(kind === 'movie' ? 'film' : 'layers', kind === 'movie' ? 'Films' : 'Séries'));
  const top = el('div', { class: 'topbar' }); const clk = clock(); top.appendChild(clk); root.appendChild(top);
  const filters = el('div', { class: 'filters', 'data-zone': 'filters', 'data-scroll': 'x', 'data-pad': '40' }); root.appendChild(filters);
  const cols = ctx.full ? 7 : 6;
  const grid = new VirtualGrid({ zone: 'posters', cols, rowH: 168, gap: 12, key: (x) => x.id,
    render: (x) => posterCard(x, { kind }), onOk: (x) => app.go('detail', { src: app.source, item: x, kind }) });
  grid.el.style.position = 'absolute'; grid.el.style.top = '112px'; grid.el.style.left = '24px'; grid.el.style.right = '20px'; grid.el.style.bottom = '34px';
  root.appendChild(grid.el);
  root.appendChild(hints([['OK', 'ouvrir la fiche'], ['back', ctx.full ? 'retour' : 'menu principal']]));
  const state = el('div'); root.appendChild(state);
  const src = app.source; const cat = app.catalog(src);
  let cats = [], cur = null, token = 0, loaded = false;

  function drawPills() {
    clear(filters);
    cats.forEach((c) => { const p = el('div', { class: 'pill f' + (cur && c.id === cur.id ? ' sel' : ''), text: c.name }); p.__ok = () => { pick(c); grid.enter(); }; p.__focus = () => pickSoon(c); filters.appendChild(p); });
  }
  let pickT = 0; function pickSoon(c) { clearTimeout(pickT); pickT = setTimeout(() => pick(c), 350); }
  async function pick(c) {
    if (cur && cur.id === c.id && grid.items.length) return;
    cur = c; Array.prototype.forEach.call(filters.children, (p, i) => p.classList.toggle('sel', cats[i] === c));
    const tok = ++token; clear(state); grid.setItems([]);
    const wait = emptyState('Chargement…'); state.appendChild(wait);
    try {
      const items = await cat.itemsOf(kind, c.id); if (tok !== token) return;
      clear(state); grid.setItems(items);
      if (!items.length) state.appendChild(emptyState('Cette catégorie est vide.'));
    } catch (e) { if (tok !== token) return; clear(state); state.appendChild(emptyState(e.message || 'Chargement impossible.', 'Réessayer', () => { cur = null; pick(c); })); }
  }
  async function load() {
    if (loaded) return true;
    if (!src) { state.appendChild(emptyState('Aucune playlist.')); return false; }
    try {
      if (src.type === 'm3u') await cat.loadLive();
      cats = await cat.categories(kind);
    } catch (e) { state.appendChild(emptyState(e.message || 'Chargement impossible.')); return false; }
    if (!cats.length) { state.appendChild(emptyState(src.type === 'stalker' ? 'Les films et séries des portails MAC ne sont pas encore pris en charge.' : kind === 'movie' ? 'Cette playlist ne contient pas de films.' : 'Cette playlist ne contient pas de séries.')); return false; }
    loaded = true; drawPills(); await pick(cats[0]); return true;
  }
  return {
    el: root,
    async enter(how) { const ok = await load(); if (!ok) return; if (how === 'menu') return; if (grid.items.length) grid.enter(); else nav.enterZone(filters); },
    leave() { clearTimeout(pickT); },
    destroy() { if (clk.__stop) clk.__stop(); },
    key(a) {
      if (a === 'CH_UP' || a === 'CH_DOWN') { if (nav.cur && grid.el.contains(nav.cur)) grid.page(a === 'CH_UP' ? -1 : 1); return true; }
      return false;
    },
  };
}
