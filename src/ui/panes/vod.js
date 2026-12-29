import { el, clear, fold } from '../../core/util.js';
import { prefs } from '../../core/storage.js';
import { app } from '../app.js';
import { nav, VirtualGrid } from '../nav.js';
import { icon } from '../icons.js';
import { shead, clock, gbtn, emptyState, hints, setBg, ptabs } from '../components.js';
import { favorites, history, resumeList } from '../../data/library.js';
import { openResume } from './home.js';
import { catMenu, sameCat } from '../catmenu.js';
// Films et Séries (maquettes validées le 28 décembre 2026) : trois zones, de gauche à droite.
// Avancé : menu réduit à des icônes, colonne de catégories, grille de six affiches.
// Simplifié : pas de menu latéral, la même colonne de catégories, grille de cinq affiches.
// Les catégories sont celles du serveur, dans son ordre et avec ses noms. Volet compact (29 décembre, après la recette) :
// recherche, catégories épinglées, séparateur, autres catégories. Tous, Favoris, Reprendre et Récents sont des onglets.
// Un seul index local par catalogue : changer de catégorie ne redemande rien au serveur.

const nf = (n) => String(n).replace(/\B(?=(\d{3})+(?!\d))/g, '\u202f');
const same = sameCat;

function ago(at) {
  const m = Math.max(0, Math.round((Date.now() - at) / 60000));
  if (m < 1) return 'à l’instant'; if (m < 60) return 'il y a ' + m + ' min';
  const h = Math.round(m / 60); if (h < 48) return 'il y a ' + h + ' h';
  return 'il y a ' + Math.round(h / 24) + ' jours';
}

export function vodPane(ctx, kind) {
  const simple = !!ctx.full;
  const word = kind === 'movie' ? ['film', 'films'] : ['série', 'séries'];
  const root = el('div', { class: 'pane vodx' + (simple ? ' simple' : '') });
  const head = shead(kind === 'movie' ? 'Films' : 'Séries', '', simple ? () => ctx.toMenu() : null); root.appendChild(head);
  const tabs = ptabs('vxtabs', (t) => tabOk(t)); head.insertBefore(tabs, head.__sub); head.__sub.style.display = 'none';
  const clk = clock(simple ? [] : [gbtn('search', () => ctx.open('search'))]); root.appendChild(clk);
  const src = app.source; const cat = app.catalog(src);
  const posKey = 'vodpos:' + (src ? src.id : '-') + ':' + kind;

  // Colonne des catégories : recherche fixe en haut, puis la liste virtualisée en trois parties (des centaines de lignes).
  const vcol = el('div', { class: 'vx-cats' }); root.appendChild(vcol);
  const menu = catMenu({ kind, src, zone: 'vxcats', rowH: 27, gap: 2, host: root,
    server: () => serverCats(), onTop: () => tabs.focusActive(), onMove: () => { hintZone = ''; hook(nav.cur); }, countOf: (c) => countOf(c), isSel: (c) => same(cur, c),
    onFocus: (c) => pickSoon(c), onOpen: (c) => openCat(c),
    onSearch: (on) => { searching = on; root.classList.toggle('searching', on); }, afterClose: () => toCats() });
  vcol.appendChild(menu.col);
  const list = menu.list; const qbox = menu.qbox; const kbd = menu.kbd;

  // Grille d'affiches.
  const G = simple ? { cols: 5, post: 170, rowH: 194, gap: 12 } : { cols: 6, post: 140, rowH: 176, gap: 14 };
  const ghead = el('div', { class: 'vx-gh' }); const gname = el('b'); const gcount = el('span', { class: 'n' }); const gorder = el('span', { class: 'o' });
  ghead.appendChild(gname); ghead.appendChild(gcount); ghead.appendChild(gorder); root.appendChild(ghead);
  const grid = new VirtualGrid({ zone: 'vxgrid', cols: G.cols, rowH: G.rowH, gap: G.gap, pad: 8, overscan: 1, key: (x) => x.id,
    render: renderCard, onOk: (x) => openItem(x) });
  grid.el.classList.add('vx-grid'); root.appendChild(grid.el);
  const state = el('div', { class: 'vx-state' }); root.appendChild(state);

  const hintBar = el('div'); root.appendChild(hintBar);

  let server = [], cur = null, token = 0, loaded = false, ix = null, searching = false, pickT = 0, offCat = null;
  const smartCache = {};

  // Affiche : l'image n'est demandée qu'une fois la grille arrêtée (pas pendant un défilement rapide) ;
  // une image déjà vue s'affiche tout de suite (cache du navigateur du téléviseur).
  function renderCard(x) {
    const c = el('div', { class: 'card' }); const p = el('div', { class: 'post' }); p.style.height = G.post + 'px';
    if (x.poster && /^https?:\/\//i.test(x.poster)) { if (seenImg[x.poster]) setBg(p, x.poster); else { p.__img = x.poster; lazy(); } }
    else { const ph = el('div', { class: 'ph', html: icon(kind === 'series' ? 'series' : 'film') }); ph.appendChild(el('b', { text: x.name || '' })); p.appendChild(ph); }
    if (x.__pg != null) { const g = el('div', { class: 'pg' }); g.appendChild(el('i', { style: { width: Math.round(100 * x.__pg) + '%' } })); p.appendChild(g); }
    c.appendChild(p); c.appendChild(el('div', { class: 'ptit', text: x.name || '' }));
    if (!simple) { const sub = x.__sub || x.year; if (sub) c.appendChild(el('div', { class: 'pyr', text: String(sub) })); }
    return c;
  }
  const seenImg = {}; let lazyT = 0;
  function lazy() { clearTimeout(lazyT); lazyT = setTimeout(flushImg, 90); }
  function flushImg() {
    Object.keys(grid.pool).forEach((k) => { const p = grid.pool[k].firstChild; if (p && p.__img) { setBg(p, p.__img); seenImg[p.__img] = 1; p.__img = null; } });
  }
  function countOf(c) {
    if (c.smart) { const l = smart(c.id); return l ? l.length : null; }
    if (ix) return ix.counts[String(c.id)] || 0;
    const k = kind + ':' + c.id; return cat.items[k] ? cat.items[k].length : null;
  }

  // Catégories intelligentes, calculées sur le téléviseur à partir de l'index et de la bibliothèque.
  // « Tendances » n'apparaît pas : aucun serveur ne fournit aujourd'hui de données de popularité fiables.
  function smart(id) {
    if (smartCache[id]) return smartCache[id];
    const sid = src.id; let out = null;
    if (id === '@all') out = ix ? ix.items : null;
    else if (id === '@fav') out = favorites(sid, kind).map((f) => Object.assign({ name: f.n, poster: f.poster }, f.ref || {})).filter((x) => x.id != null);
    else if (id === '@new') { if (ix) { if (!ix.recent) { const a = ix.items.filter((x) => x.added > 0); a.sort((p, q) => q.added - p.added); ix.recent = a.slice(0, 200); } out = ix.recent; } }
    else if (id === '@resume') {
      const seen = {}; out = [];
      resumeList(sid).forEach((r) => {
        const ref = r.ref || {}; if (!ref.item || (ref.kind || (ref.ep ? 'series' : 'movie')) !== kind || seen[ref.item.id]) return; seen[ref.item.id] = 1;
        const left = Math.max(1, Math.round((r.dur - r.pos) / 60));
        const sub = (ref.ep ? 'S' + (ref.ep.season || 1) + ' · É' + (ref.ep.episode || 1) + ' · ' : '') + 'reste ' + left + ' min';
        out.push(Object.assign({}, ref.item, { __pg: r.dur ? r.pos / r.dur : 0, __sub: sub, __resume: r }));
      });
    } else if (id === '@seen') {
      const seen = {}; out = [];
      history(sid, kind).forEach((h) => { const it = h.ref && h.ref.item; if (!it || seen[it.id]) return; seen[it.id] = 1; out.push(it); });
    }
    smartCache[id] = out; return out;
  }
  const SC = kind === 'movie'
    ? [['@all', 'Tous les films', 'grid'], ['@resume', 'Reprendre', 'play'], ['@fav', 'Mes films favoris', 'star'], ['@new', 'Ajoutés récemment', 'plus'], ['@seen', 'Vus récemment', 'clock']]
    : [['@all', 'Toutes les séries', 'grid'], ['@resume', 'Reprendre', 'play'], ['@fav', 'Mes séries favorites', 'star'], ['@new', 'Ajoutées récemment', 'plus'], ['@seen', 'Vues récemment', 'clock']];
  let smartL = [];
  function shortcuts() {
    Object.keys(smartCache).forEach((k) => delete smartCache[k]);
    smartL = SC.map((s) => ({ id: s[0], name: s[1], ic: s[2], smart: true })).filter((c) => { const l = smart(c.id); return l && (l.length || c.id === '@fav'); });
    return smartL;
  }
  /** Onglets de l'en-tête : Catégories, puis les raccourcis non vides avec leur nombre. */
  function drawTabs() { tabs.draw([{ id: '@cats', name: 'Catégories' }].concat(smartL.map((c) => ({ id: c.id, name: c.name, count: (smart(c.id) || []).length }))), cur && cur.smart ? cur.id : '@cats'); }
  function tabOk(t) {
    if (t.id === '@cats') { menu.toSel(cur && !cur.smart ? cur : null, true); return; }
    const c = smartL.find((x) => x.id === t.id); if (!c) return;
    pick(c).then(() => { if (grid.items.length) grid.enter(); });
  }
  const findCat = (c) => (c.smart ? smartL.find((x) => x.id === c.id) : serverCats().find((x) => same(x, c)));
  function serverCats() {
    let cats = server;
    if (ix) {
      const known = {}; server.forEach((c) => { known[String(c.id)] = 1; });
      cats = server.filter((c) => ix.counts[String(c.id)]); // catégories vides masquées
      Object.keys(ix.counts).filter((k) => !known[k]).forEach((k) => cats.push({ id: k, name: k ? 'Catégorie ' + k : 'Sans catégorie' }));
    }
    return cats;
  }
  function redraw(keep) { shortcuts(); menu.redraw(keep); drawTabs(); }

  function drawHead() {
    const n = grid.items.length;
    gname.textContent = cur ? cur.name : '';
    gcount.textContent = cur ? ' · ' + nf(n) + ' ' + word[n > 1 ? 1 : 0] : '';
    gorder.textContent = (!cur ? '' : cur.id === '@new' || cur.id === '@resume' || cur.id === '@seen' ? 'Les plus récents d’abord' : cur.id === '@fav' ? 'Dans l’ordre d’ajout' : 'Ordre du serveur') + (ix && ix.at ? ' · à jour ' + ago(ix.at) : '');
  }
  let hintZone = '';
  function setHints(zone) {
    if (zone === hintZone) return; hintZone = zone; clear(hintBar);
    const h = zone === 'grid' ? [['OK', cur && cur.id === '@resume' ? 'Reprendre' : 'Ouvrir la fiche'], ['CH ▲▼', 'Page'], ['back', 'Revenir à la catégorie']]
      : zone === 'kbd' ? [['OK', 'Saisir'], ['◀', 'Catégories trouvées'], ['back', 'Fermer la recherche']]
        : zone === 'move' ? [['▲ ▼', 'Déplacer'], ['OK', 'Poser ici'], ['back', 'Annuler']]
          : zone === 'tabs' ? [['◀ ▶', 'Onglets'], ['OK', 'Afficher'], ['▼', 'Liste']]
            : [['▲▼', 'Catégories'], ['OK ▶', 'Ouvrir la grille'], ['OK long', 'Épingler, déplacer'], simple ? ['back', 'Retour'] : ['◀ / ', 'Menu']];
    const hb = hints(h); if (!simple && zone === 'cats') { const k = hb.lastChild.firstChild; k.innerHTML = '◀ / ' + icon('back'); }
    hintBar.appendChild(hb);
  }
  const hook = (n) => { if (root.contains(n)) setHints(menu.moving() ? 'move' : grid.el.contains(n) ? 'grid' : kbd.contains(n) ? 'kbd' : tabs.has(n) ? 'tabs' : 'cats'); };

  function pickSoon(c) { clearTimeout(pickT); pickT = setTimeout(() => pick(c), ix || c.smart ? 200 : 450); }
  async function pick(c, keepSel) {
    clearTimeout(pickT);
    if (same(cur, c) && grid.items.length && !keepSel) return;
    const changed = !same(cur, c); cur = c; list.refreshAll(); drawTabs();
    const tok = ++token; clear(state);
    let items = c.smart ? smart(c.id) || [] : null;
    if (!items) {
      if (ix) items = ix.byCat[String(c.id)] || [];
      else {
        grid.setItems([]); drawHead(); state.appendChild(emptyState('Chargement…'));
        try { items = await cat.itemsOf(kind, c.id); } catch (e) {
          if (tok !== token) return; clear(state);
          state.appendChild(emptyState(e.message || 'Chargement impossible.', 'Réessayer', () => { cur = null; pick(c); })); return;
        }
        if (tok !== token) return; clear(state); list.refreshAll();
      }
    }
    grid.setItems(items, keepSel || !changed); drawHead();
    if (!items.length) state.appendChild(emptyState('Cette catégorie est vide.'));
    savePos();
  }
  function openCat(c) { pick(c).then(() => { if (grid.items.length) grid.enter(); else toCats(); }); }
  function openItem(x) {
    savePos();
    if (x.__resume) { openResume(x.__resume); return; }
    app.go('detail', { src: app.source, item: x, kind, cat: cur && cur.name });
  }
  function toCats() { menu.toSel(cur, true); }
  function savePos() { if (!cur) return; const x = grid.items[grid.sel]; prefs.set(posKey, { cat: cur.id, smart: !!cur.smart, item: x ? x.id : null }); }

  async function load() {
    if (loaded) return true;
    if (!src) { state.appendChild(emptyState('Aucune playlist.')); return false; }
    state.appendChild(emptyState('Chargement des catégories…'));
    try {
      if (src.type === 'm3u') await cat.loadLive();
      server = await cat.categories(kind);
      try { ix = await cat.vodIndex(kind); } catch (e) { ix = null; } // sans index : chargement catégorie par catégorie
    } catch (e) { clear(state); state.appendChild(emptyState(e.message || 'Chargement impossible.')); return false; }
    clear(state);
    if (!server.length && !(ix && ix.items.length)) { state.appendChild(emptyState(src.type === 'stalker' ? 'Les films et séries des portails MAC ne sont pas encore pris en charge.' : 'Cette playlist ne contient pas de ' + word[1] + '.')); return false; }
    loaded = true;
    offCat = cat.on((ev) => { if (ev.type === 'vod-index' && ev.kind === kind) { ix = cat.idx[kind]; refreshKeep(); } });
    redraw(false);
    const pos = prefs.get(posKey, null);
    const lists = { all: smartL.concat(menu.all()) };
    let start = pos && lists.all.find((c) => String(c.id) === String(pos.cat) && !!c.smart === !!pos.smart);
    if (!start) start = menu.rows().find((c) => !c.info) || lists.all.find((c) => !c.smart) || lists.all[0];
    if (start) {
      await pick(start);
      if (pos && pos.item != null && same(start, { id: pos.cat, smart: pos.smart })) { const i = grid.items.findIndex((x) => x.id === pos.item); if (i >= 0) grid.select(i, false); }
      menu.toSel(start, false);
    }
    return true;
  }
  /** Catalogue actualisé en arrière-plan : nouveaux compteurs et contenus, sans perdre le focus ni la position. */
  function refreshKeep() {
    if (searching) return;
    const inList = nav.cur && list.el.contains(nav.cur);
    redraw(true);
    if (cur) { const again = findCat(cur); if (again) pick(again, true); }
    if (inList) list.focusSel();
    drawHead();
  }
  nav.hooks.push(hook);
  setHints('cats');

  return {
    el: root,
    async enter(how, last) {
      const ok = await load(); if (!ok) { nav.enterZone(root); return; }
      if (how === true && !searching) { // retour d'une fiche ou du lecteur : Favoris, Reprendre et Récemment regardés à jour
        const inList = nav.cur && list.el.contains(nav.cur); redraw(true);
        if (cur && cur.smart) { const again = findCat(cur); if (again) pick(again, true); }
        if (inList) list.focusSel();
      }
      if (how === 'menu') return;
      if (last && root.contains(last) && document.body.contains(last)) { nav.focus(last); return; }
      if (grid.items.length) grid.focusSel(); else toCats();
    },
    leave() { clearTimeout(pickT); clearTimeout(lazyT); savePos(); },
    destroy() { savePos(); if (clk.__stop) clk.__stop(); if (offCat) offCat(); const i = nav.hooks.indexOf(hook); if (i >= 0) nav.hooks.splice(i, 1); },
    key(a, k) {
      const c0 = nav.cur;
      const inGrid = c0 && grid.el.contains(c0), inList = c0 && list.el.contains(c0), inQ = c0 === qbox;
      if (a === 'CH_UP' || a === 'CH_DOWN') { if (inGrid) { grid.page(a === 'CH_UP' ? -1 : 1); return true; } }
      if (tabs.has(c0)) {
        if (a === 'DOWN') { if (cur && cur.smart && grid.items.length) grid.enter(); else toCats(); return true; }
        if (a === 'UP') return true;
        if (a === 'LEFT' && c0 === tabs.firstChild) { if (!simple) ctx.toMenu(); return true; }
        if (a === 'RIGHT' && c0 === tabs.lastChild) return true;
        if (a === 'BACK') { toCats(); return true; } // Retour depuis les onglets : la liste des catégories, jamais un saut au menu
        return false;
      }
      if (menu.key(a, k)) return true;
      if (c0 && kbd.contains(c0)) return false;
      if (inGrid) {
        if (a === 'BACK' || (a === 'LEFT' && grid.sel % G.cols === 0)) { savePos(); toCats(); return true; }
        return false;
      }
      if (inList || inQ) {
        if (a === 'RIGHT') {
          if (searching) { if (inList) { const c = list.items[list.sel]; if (c && !c.info) { menu.closeSearch(true); openCat(c); } } else nav.focus(kbd.firstChild); return true; }
          const c = inList ? list.items[list.sel] : cur;
          if (c && !c.info) { if (!same(c, cur)) pick(c).then(() => grid.enter()); else if (grid.items.length) grid.enter(); }
          return true;
        }
        if (a === 'LEFT' || a === 'BACK') { if (!(simple && a === 'LEFT')) ctx.toMenu(); return true; }
      }
      return false;
    },
  };
}
