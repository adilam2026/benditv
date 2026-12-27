import { el } from '../../core/util.js';
import { app, registerScreen } from '../app.js';
import { nav } from '../nav.js';
import { icon } from '../icons.js';
import { brand, clock, sidebar } from '../components.js';
import { livePane } from '../panes/live.js';
import { vodPane } from '../panes/vod.js';
import { homePane, searchPane, favPane } from '../panes/home.js';
import { settingsPane } from '../panes/settings.js';
import { expiryOf } from '../../data/sources.js';
import { fmtDate } from '../../core/util.js';
import { isExpired } from '../../data/license.js';
// Mode Avancé (menu fixe à gauche + rubriques) et mode Simplifié (quatre grandes tuiles).

function makePane(id, ctx) {
  if (id === 'home') return homePane(ctx);
  if (id === 'live') return livePane(ctx);
  if (id === 'movie') return vodPane(ctx, 'movie');
  if (id === 'series') return vodPane(ctx, 'series');
  if (id === 'search') return searchPane(ctx);
  if (id === 'fav') return favPane(ctx);
  return settingsPane(ctx);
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
  const ctx = { full: false, open: (id) => show(id, true), toMenu: () => toMenu() };
  const side = sidebar((id, ok) => { if (ok) show(id, true); });
  side.setSource(app.source);
  root.appendChild(side.el); root.appendChild(content);
  const offSrc = app.on('source', () => { Object.keys(panes).forEach((k) => { if (panes[k].destroy) panes[k].destroy(); panes[k].el.remove(); }); Object.keys(panes).forEach((k) => delete panes[k]); side.setSource(app.source); const id = cur; cur = null; show(id || 'home', false); });
  function show(id, focus) {
    if (cur !== id) {
      if (cur && panes[cur]) { const p = panes[cur]; p.lastFocus = nav.cur && p.el.contains(nav.cur) ? nav.cur : p.lastFocus; if (p.hide) p.hide(); if (p.leave) p.leave(); p.el.style.display = 'none'; }
      cur = id; side.select(id); side.el.__last = side.items[id];
      if (!panes[id]) { panes[id] = makePane(id, ctx); content.appendChild(panes[id].el); }
      panes[id].el.style.display = '';
      const p = panes[id];
      if (focus) { if (p.lastFocus && p.el.contains(p.lastFocus) && document.body.contains(p.lastFocus)) { if (p.enter) p.enter('menu'); nav.focus(p.lastFocus); } else if (p.enter) p.enter(); else nav.enterZone(p.el); }
      else if (p.enter) p.enter('menu');
      return;
    }
    if (focus) { const p = panes[id]; if (p.lastFocus && p.el.contains(p.lastFocus) && document.body.contains(p.lastFocus)) nav.focus(p.lastFocus); else if (p.enter) p.enter(); else nav.enterZone(p.el); }
  }
  function toMenu() { const p = panes[cur]; if (p) p.lastFocus = nav.cur && p.el.contains(nav.cur) ? nav.cur : p.lastFocus; nav.focus(side.items[cur]); }
  return {
    el: root,
    enter(back, last) {
      side.setSource(app.source);
      if (!cur) { show('home', false); nav.focus(side.items.home); show('home', true); return; }
      const p = panes[cur];
      if (back && p && p.enter) p.enter(true, last);
      else if (last && root.contains(last)) nav.focus(last);
    },
    leave() { const p = panes[cur]; if (p) { p.lastFocus = nav.cur && p.el.contains(nav.cur) ? nav.cur : p.lastFocus; if (p.leave) p.leave(); } },
    destroy() { offSrc(); Object.keys(panes).forEach((k) => { const p = panes[k]; if (p.hide) p.hide(); if (p.destroy) p.destroy(); }); },
    key(a, k) {
      const inMenu = nav.cur && side.el.contains(nav.cur);
      if (inMenu) {
        if (a === 'RIGHT' || a === 'OK') { const id = Object.keys(side.items).find((x) => side.items[x] === nav.cur); show(id, true); return true; }
        if (a === 'BACK') { if (cur !== 'home') { show('home', false); nav.focus(side.items.home); return true; } return false; }
        return false;
      }
      const p = panes[cur];
      if (p && p.key && p.key(a, k)) return true;
      if (a === 'BACK') { toMenu(); return true; }
      if (a === 'LEFT') { if (!nav.move('LEFT') || side.el.contains(nav.cur)) toMenu(); return true; }
      return false;
    },
  };
});

/** Mode Simplifié : TV en direct (focus au départ), Films, Séries, Recherche ; petit bouton Réglages à part. */
registerScreen('simple', () => {
  if (isExpired()) return expiredRedirect();
  const root = el('div', { class: 'screen' });
  const head = el('div', { class: 'simple-head' }); head.appendChild(brand()); const clk = clock(); head.appendChild(clk); root.appendChild(head);
  const tiles = el('div', { class: 'tiles', 'data-zone': 'tiles' });
  [['live', 'tv', 'TV en direct'], ['movie', 'film', 'Films'], ['series', 'layers', 'Séries'], ['search', 'search', 'Recherche']].forEach(([id, ic, label], i) => {
    const t = el('div', { class: 'tile f' + (i === 0 ? ' default' : ''), html: icon(ic) + '<span></span>' }); t.lastChild.textContent = label;
    t.__ok = () => app.go('pane', { rubric: id }); tiles.appendChild(t);
  });
  root.appendChild(tiles);
  const foot = el('div', { class: 'simple-foot' });
  const info = el('div', { class: 'small sec' }); foot.appendChild(info);
  const set = el('div', { class: 'btn f', html: icon('gear') + '<span>Réglages</span>' }); set.__ok = () => app.go('pane', { rubric: 'settings' }); foot.appendChild(set);
  root.appendChild(foot);
  const drawInfo = () => { const s = app.source; const e = expiryOf(s); info.textContent = s ? s.name + (e ? ' · ' + (e < Date.now() ? 'expirée le ' : 'exp. : ') + fmtDate(e) : '') : ''; };
  return {
    el: root,
    enter(back, last) { drawInfo(); if (last && root.contains(last)) nav.focus(last); else nav.focus(tiles.firstChild); },
    destroy() { if (clk.__stop) clk.__stop(); },
    key(a) { if (a === 'DOWN' && nav.cur && tiles.contains(nav.cur)) { nav.focus(set); return true; } if (a === 'UP' && nav.cur === set) { nav.focus(tiles.lastChild); return true; } return false; },
  };
});

/** Une rubrique en plein écran (mode Simplifié) : Retour revient aux tuiles. */
registerScreen('pane', (p) => {
  const root = el('div', { class: 'screen' });
  const content = el('div', { class: 'content full', style: { left: '0' } }); root.appendChild(content);
  const pane = makePane(p.rubric, { full: true, open: (id) => app.replace('pane', { rubric: id }), toMenu: () => app.back() });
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
