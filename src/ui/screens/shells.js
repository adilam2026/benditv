import { el } from '../../core/util.js';
import { app, registerScreen } from '../app.js';
import { nav } from '../nav.js';
import { logoTopLeft, clock, gbtn, sidebar, hints } from '../components.js';
import { ART_DEFS, art3d } from '../art3d.js';
import { livePane } from '../panes/live.js';
import { vodPane } from '../panes/vod.js';
import { homePane, searchPane, favPane } from '../panes/home.js';
import { settingsPane } from '../panes/settings.js';
import { favorites } from '../../data/library.js';
import { pinsOf } from '../../data/pins.js';
import { isExpired } from '../../data/license.js';
// Mode Avancé (menu fixe à gauche + rubriques) et mode Simplifié (quatre grandes rubriques, rien d'autre).

function makePane(id, ctx) {
  if (id === 'home') return homePane(ctx);
  if (id === 'live') return livePane(ctx);
  if (id === 'movie') return vodPane(ctx, 'movie');
  if (id === 'series') return vodPane(ctx, 'series');
  if (id === 'search') return searchPane(ctx);
  if (id === 'fav') return favPane(ctx);
  return settingsPane(ctx);
}
const nf = (n) => String(n).replace(/\B(?=(\d{3})+(?!\d))/g, '\u202f');

/** Guide TV depuis le menu : toutes les chaînes de la playlist, à partir de la dernière regardée. */
async function openGuide() {
  const src = app.source; if (!src) return;
  const cat = app.catalog(src);
  try { await cat.loadLive(); } catch (e) { app.toast(e.message || 'Chaînes indisponibles.', 2500); return; }
  const chans = cat.channelsOf('*');
  if (!chans.length) { app.toast('Aucune chaîne dans cette playlist.', 2500); return; }
  app.go('guide', { src, channels: chans, index: 0 });
}

/**
 * Mode Avancé. Gauche au bord d'une rubrique → menu ; Retour dans une rubrique → menu ; Retour dans le menu →
 * Accueil, puis fenêtre de sortie. Chaque rubrique garde son focus quand on y revient.
 */
registerScreen('advanced', () => {
  if (isExpired()) return expiredRedirect();
  const root = el('div', { class: 'screen' });
  const content = el('div', { class: 'content' });
  const panes = {}; let cur = null;
  const ctx = { full: false, open: (id, arg) => { if (id === 'guide') return openGuide(); if (arg) { app.pendingGroup = arg; if (panes[id]) panes[id].lastFocus = null; } show(id, true); }, toMenu: () => toMenu() };
  const side = sidebar((id, ok) => { if (!ok) return; if (id === 'guide') openGuide(); else show(id, true); });
  side.setSource(app.source);
  root.appendChild(side.el); root.appendChild(content);
  const offSrc = app.on('source', () => { Object.keys(panes).forEach((k) => { if (panes[k].destroy) panes[k].destroy(); panes[k].el.remove(); }); Object.keys(panes).forEach((k) => delete panes[k]); side.setSource(app.source); const id = cur; cur = null; show(id || 'home', false); });
  function show(id, focus) {
    if (cur !== id) {
      if (cur && panes[cur]) { const p = panes[cur]; p.lastFocus = nav.cur && p.el.contains(nav.cur) ? nav.cur : p.lastFocus; if (p.hide) p.hide(); if (p.leave) p.leave(); p.el.style.display = 'none'; }
      cur = id; side.select(id); side.el.__last = side.items[id];
      root.classList.toggle('vodmode', id === 'movie' || id === 'series'); // menu réduit à des icônes
      if (!panes[id]) { panes[id] = makePane(id, ctx); content.appendChild(panes[id].el); }
      panes[id].el.style.display = '';
      const p = panes[id];
      if (focus) { if (!app.pendingGroup && p.lastFocus && p.el.contains(p.lastFocus) && document.body.contains(p.lastFocus)) { if (p.enter) p.enter('menu'); nav.focus(p.lastFocus); } else if (p.enter) p.enter(); else nav.enterZone(p.el); }
      else if (p.enter) p.enter('menu');
      return;
    }
    if (focus) { const p = panes[id]; if (!app.pendingGroup && p.lastFocus && p.el.contains(p.lastFocus) && document.body.contains(p.lastFocus)) nav.focus(p.lastFocus); else if (p.enter) p.enter(); else nav.enterZone(p.el); }
  }
  // Menu réduit (Films, Séries) : il se déploie avec ses libellés dès que le focus y entre.
  const sideHook = (n) => { side.el.classList.toggle('open', !!n && side.el.contains(n)); };
  nav.hooks.push(sideHook);
  function toMenu() { const p = panes[cur]; if (p) p.lastFocus = nav.cur && p.el.contains(nav.cur) ? nav.cur : p.lastFocus; nav.focus(side.items[cur]); }
  return {
    el: root,
    enter(back, last) {
      side.setSource(app.source);
      if (!cur) { show('home', false); nav.focus(side.items.home); show('home', true); return; }
      if (last && side.el.contains(last)) { nav.focus(side.items[cur]); return; }
      const p = panes[cur];
      if (back && p && p.enter) p.enter(true, last);
      else if (last && root.contains(last)) nav.focus(last);
    },
    leave() { const p = panes[cur]; if (p) { p.lastFocus = nav.cur && p.el.contains(nav.cur) ? nav.cur : p.lastFocus; if (p.leave) p.leave(); } },
    destroy() { offSrc(); const hi = nav.hooks.indexOf(sideHook); if (hi >= 0) nav.hooks.splice(hi, 1); Object.keys(panes).forEach((k) => { const p = panes[k]; if (p.hide) p.hide(); if (p.destroy) p.destroy(); }); },
    key(a, k) {
      const inMenu = nav.cur && side.el.contains(nav.cur);
      if (inMenu) {
        if (a === 'RIGHT' || a === 'OK') { const id = Object.keys(side.items).find((x) => side.items[x] === nav.cur); if (id === 'guide') { if (a === 'OK') openGuide(); return true; } show(id, true); return true; }
        // Retour depuis le menu en Films ou Séries : on revient à la catégorie, jamais sur Accueil.
        if (a === 'BACK' && (cur === 'movie' || cur === 'series')) { show(cur, true); return true; }
        if (a === 'BACK') { if (cur !== 'home') { show('home', false); nav.focus(side.items.home); return true; } return false; }
        // ▲ ▼ restent dans le menu (les onglets de l'en-tête ne sont pas au-dessus de « Accueil »).
        if ((a === 'UP' || a === 'DOWN') && !nav.move(a)) return true;
        if ((a === 'UP' || a === 'DOWN') && !side.el.contains(nav.cur)) { nav.focus(side.items[a === 'UP' ? Object.keys(side.items)[0] : Object.keys(side.items).slice(-1)[0]]); }
        return a === 'UP' || a === 'DOWN' ? true : false;
      }
      const p = panes[cur];
      if (p && p.key && p.key(a, k)) return true;
      if (a === 'BACK') { toMenu(); return true; }
      if (a === 'LEFT') { if (!nav.move('LEFT') || side.el.contains(nav.cur)) toMenu(); return true; }
      if (a === 'GUIDE') { openGuide(); return true; }
      return false;
    },
  };
});

/** Mode Simplifié : quatre grandes rubriques, Direct, Films, Séries et Favoris (29 décembre). Réglages en haut à droite ;
 *  la recherche reste dans chaque rubrique, et le bouton Recherche en haut à droite est gardé. */
registerScreen('simple', () => {
  if (isExpired()) return expiredRedirect();
  const root = el('div', { class: 'screen r3home' });
  root.appendChild(logoTopLeft());
  const top = el('div', { 'data-zone': 'top', style: { display: 'flex', gap: '13.5px' } });
  const sB = gbtn('search', () => app.go('pane', { rubric: 'search' }), true);
  const gB = gbtn('gear', () => app.go('pane', { rubric: 'settings' }), true);
  top.appendChild(sB); top.appendChild(gB);
  const clk = clock([top]); root.appendChild(clk);
  // Quatre cartes « Objets en relief » (maquette validée le 29 décembre) : liseré fin au repos, contour et halo rouges au focus.
  root.insertAdjacentHTML('beforeend', ART_DEFS);
  const h = new Date().getHours();
  root.appendChild(el('div', { class: 'r3hello', text: (h >= 5 && h < 18 ? 'Bonjour.' : 'Bonsoir.') + ' Que voulez-vous regarder ?' }));
  const tiles = el('div', { class: 'tiles r3tiles', 'data-zone': 'tiles' });
  const T = [['live', 'Direct'], ['movie', 'Films'], ['series', 'Séries'], ['fav', 'Favoris']];
  const subs = {};
  T.forEach(([id, label], i) => {
    const t = el('div', { class: 'tile r3d r3-' + id + ' f' + (i === 0 ? ' default' : ''), html: art3d(id) + '<div class="r3t"><b></b><small></small></div>' });
    t.querySelector('b').textContent = label; subs[id] = t.querySelector('small');
    t.__ok = () => app.go('pane', { rubric: id }); tiles.appendChild(t);
  });
  root.appendChild(tiles);
  root.appendChild(hints([['◀ ▶', 'Choisir'], ['OK', 'Ouvrir'], ['', 'La recherche est dans chaque rubrique']]));
  let gen = 0;
  async function drawCounts() {
    const src = app.source; const g = ++gen; if (!src) return;
    const fv = favorites(src.id);
    const fl = fv.filter((x) => x.kind === 'live').length, fo = fv.length - fl;
    void fl; void fo; subs.fav.textContent = 'Bouquets, chaînes, films';
    const pc = pinsOf(src.id, 'live').length;
    subs.movie.textContent = 'Par catégorie'; subs.series.textContent = 'Saisons et épisodes';
    const cat = app.catalog(src);
    try {
      await cat.loadLive(); if (g !== gen) return;
      const n = cat.live ? cat.live.channels.length : 0;
      const known = {}; (cat.live ? cat.live.groups : []).forEach((x) => { known[String(x.id)] = 1; });
      const pn = pinsOf(src.id, 'live').filter((id) => known[id]).length; void pc;
      subs.live.textContent = pn ? pn + (pn > 1 ? ' bouquets favoris' : ' bouquet favori') : (n ? nf(n) + (n > 1 ? ' chaînes' : ' chaîne') : 'Aucune chaîne');
      if (cat.live && cat.live.m3uVod) {
        const cnt = (k) => { const v = cat.live.m3uVod[k]; let s = 0; Object.keys(v.items).forEach((c) => { s += v.items[c].length; }); return s; };
        const m = cnt('movies'), s = cnt('series');
        if (m) subs.movie.textContent = nf(m) + (m > 1 ? ' films' : ' film');
        if (s) subs.series.textContent = nf(s) + (s > 1 ? ' séries' : ' série');
      }
    } catch (e) { if (g === gen) subs.live.textContent = 'Chaînes indisponibles'; }
  }
  return {
    el: root,
    enter(back, last) { drawCounts(); if (last && root.contains(last)) nav.focus(last); else nav.focus(tiles.firstChild); },
    destroy() { gen++; if (clk.__stop) clk.__stop(); },
    key(a) {
      if (a === 'UP' && nav.cur && tiles.contains(nav.cur)) { nav.focus(sB); return true; }
      if (a === 'DOWN' && nav.cur && top.contains(nav.cur)) { nav.focus(tiles.querySelector('.default') || tiles.firstChild); return true; }
      return false;
    },
  };
});

/** Une rubrique en plein écran (mode Simplifié) : Retour revient aux quatre rubriques. */
registerScreen('pane', (p) => {
  const root = el('div', { class: 'screen' });
  const content = el('div', { class: 'content full' }); root.appendChild(content);
  const pane = makePane(p.rubric, { full: true, open: (id, arg) => { if (id === 'guide') return openGuide(); if (arg) { app.pendingGroup = arg; app.go('pane', { rubric: id }); } else app.replace('pane', { rubric: id }); }, toMenu: () => app.back() });
  content.appendChild(pane.el);
  return {
    el: root,
    enter(back, last) { if (back && pane.enter) pane.enter(true, last); else if (pane.enter) pane.enter(); else nav.enterZone(pane.el); },
    leave() { if (pane.leave) pane.leave(); },
    destroy() { if (pane.hide) pane.hide(); if (pane.destroy) pane.destroy(); },
    key(a, k) { return pane.key ? pane.key(a, k) : false; },
  };
});

function expiredRedirect() { setTimeout(() => app.reset('expired'), 0); return { el: el('div', { class: 'screen' }) }; }
