import { el, clear, debounce } from '../../core/util.js';
import { app } from '../app.js';
import { nav } from '../nav.js';
import { pageTitle, clock, posterCard, resumeCard, channelRow, button, setBg, emptyState, hints } from '../components.js';
import { resumeList, favorites, history } from '../../data/library.js';
import { listSources } from '../../data/sources.js';
import { playVod, playChannel } from '../playback.js';
// Accueil cinéma (maquette 01), Recherche (toutes les playlists) et Favoris.

function strip(title, items, render, onOk) {
  const row = el('div', { class: 'row' }); row.appendChild(el('h2', { text: title }));
  const s = el('div', { class: 'strip', 'data-zone': 'row-' + title, 'data-scroll': 'x', 'data-pad': '60' });
  items.forEach((it) => { const c = render(it); c.classList.add('f'); c.__ok = () => onOk(it); s.appendChild(c); });
  row.appendChild(s); return row;
}
function openResume(r) {
  const src = app.source; const ref = r.ref || {};
  if (!ref.item) return;
  playVod(src, ref.item, { startAt: r.pos, episode: ref.ep || null });
  app.go('player', { kind: ref.ep ? 'series' : 'movie', src, item: ref.item, episode: ref.ep || null });
}
function openChannel(src, ch) {
  const cat = app.catalog(src); const list = cat.channelsOf(ch.g);
  playChannel(src, ch); app.go('player', { kind: 'live', src, list, index: Math.max(0, list.findIndex((c) => c.k === ch.k)) });
}

export function homePane(ctx) {
  const root = el('div', { class: 'pane' });
  const top = el('div', { class: 'topbar' }); const clk = clock(); top.appendChild(clk); root.appendChild(top);
  const scroller = el('div', { class: 'rows', 'data-scroll': 'y', 'data-pad': '30', style: { overflow: 'hidden' } }); root.appendChild(scroller);
  const src = app.source; const cat = app.catalog(src);
  async function build() {
    clear(scroller);
    if (!src) { scroller.appendChild(emptyState('Aucune playlist.', 'Ajouter une playlist', () => app.go('addsource', { fromSettings: true }))); return; }
    const resumes = resumeList(src.id).slice(0, 12);
    let latest = [];
    try { if (src.type === 'm3u') await cat.loadLive(); latest = await cat.latest('movie', 14); } catch (e) { latest = []; }
    const heroItem = latest[0] || null;
    const hero = el('div', { class: 'hero', 'data-zone': 'hero' });
    if (heroItem) {
      setBg(hero, heroItem.poster);
      hero.appendChild(el('h1', { text: heroItem.name }));
      const meta = el('div', { class: 'meta' }); if (heroItem.genre) meta.appendChild(el('span', { text: heroItem.genre })); if (heroItem.year) meta.appendChild(el('span', { text: heroItem.year })); hero.appendChild(meta);
      hero.appendChild(el('p', { text: heroItem.plot || 'Dernier ajout de votre playlist.' }));
      const act = el('div', { class: 'actions' });
      act.appendChild(button('Regarder', () => { playVod(src, heroItem); app.go('player', { kind: 'movie', src, item: heroItem }); }, { primary: true, ic: 'play' }));
      act.appendChild(button('Fiche', () => app.go('detail', { src, item: heroItem, kind: 'movie' }), { ic: 'info' }));
      hero.appendChild(act);
    } else {
      hero.appendChild(el('h1', { text: 'Bonsoir' }));
      hero.appendChild(el('p', { text: src.name }));
      const act = el('div', { class: 'actions' }); act.appendChild(button('TV en direct', () => ctx.open('live'), { primary: true, ic: 'tv' })); hero.appendChild(act);
    }
    scroller.appendChild(hero);
    if (resumes.length) scroller.appendChild(strip('Reprendre la lecture', resumes, (r) => resumeCard(r), openResume));
    const favCh = favorites(src.id, 'live');
    if (favCh.length && cat.live) scroller.appendChild(strip('Chaînes favorites', favCh.map((f) => cat.byKey[f.k]).filter(Boolean).slice(0, 20), (c) => { const n = channelRow(c); n.style.width = '220px'; n.style.height = '44px'; n.style.flex = 'none'; return n; }, (c) => openChannel(src, c)));
    if (latest.length) scroller.appendChild(strip('Derniers ajouts', latest, (x) => posterCard(x), (x) => app.go('detail', { src, item: x, kind: 'movie' })));
    const hist = history(src.id, 'live').slice(0, 12);
    if (hist.length && cat.live) scroller.appendChild(strip('Regardées récemment', hist.map((h) => cat.byKey[h.k]).filter(Boolean), (c) => { const n = channelRow(c); n.style.width = '220px'; n.style.height = '44px'; n.style.flex = 'none'; return n; }, (c) => openChannel(src, c)));
  }
  let built = null;
  return {
    el: root,
    async enter(how) { if (!built) built = build(); await built; if (how !== 'menu') nav.enterZone(scroller.querySelector('[data-zone]')); },
    refresh() { built = null; },
    destroy() { if (clk.__stop) clk.__stop(); },
  };
}

export function searchPane(ctx) {
  const root = el('div', { class: 'pane' });
  root.appendChild(pageTitle('search', 'Recherche'));
  const box = el('div', { style: { position: 'absolute', left: '24px', right: '24px', top: '72px' }, 'data-zone': 'q' });
  const input = el('input', { class: 'input f', placeholder: 'Chaîne, film ou série', autocomplete: 'off', spellcheck: 'false' });
  input.__ok = () => input.focus();
  box.appendChild(input);
  const all = el('div', { class: 'pill f', style: { position: 'absolute', right: '0', top: '-40px' }, text: 'Toutes les playlists : non' });
  let deep = false, allSources = false;
  all.__ok = () => { allSources = !allSources; all.textContent = 'Toutes les playlists : ' + (allSources ? 'oui' : 'non'); run(); };
  box.appendChild(all);
  root.appendChild(box);
  const res = el('div', { class: 'rows', 'data-scroll': 'y', style: { top: '124px', overflow: 'hidden' } }); root.appendChild(res);
  root.appendChild(hints([['OK', 'ouvrir le clavier'], ['back', ctx.full ? 'retour' : 'menu principal']]));
  let tok = 0;
  const run = debounce(async () => {
    const q = input.value.trim(); const t = ++tok; clear(res);
    if (q.length < 2) { res.appendChild(el('div', { class: 'small sec', style: { padding: '0 24px' }, text: 'Saisissez au moins deux lettres. La recherche porte sur les chaînes, puis sur les films et séries déjà chargés ; « Chercher dans tout le catalogue » interroge le serveur.' })); return; }
    const sources = allSources ? listSources() : [app.source].filter(Boolean);
    for (const src of sources) {
      const cat = app.catalog(src);
      try { if (!cat.live) await cat.loadLive(); } catch (e) { continue; }
      const r = await cat.search(q, { deep }); if (t !== tok) return;
      const tag = sources.length > 1 ? ' · ' + src.name : '';
      if (r.live.length) res.appendChild(strip('Chaînes' + tag + ' (' + r.live.length + ')', r.live.slice(0, 30), (c) => { const n = channelRow(c); n.style.width = '230px'; n.style.height = '44px'; n.style.flex = 'none'; return n; }, (c) => { if (src.id !== app.source.id) app.useSource(src.id); openChannel(src, c); }));
      if (r.movies.length) res.appendChild(strip('Films' + tag + ' (' + r.movies.length + ')', r.movies, (x) => posterCard(x), (x) => app.go('detail', { src, item: x, kind: 'movie' })));
      if (r.series.length) res.appendChild(strip('Séries' + tag + ' (' + r.series.length + ')', r.series, (x) => posterCard(x, { kind: 'series' }), (x) => app.go('detail', { src, item: x, kind: 'series' })));
    }
    if (t !== tok) return;
    if (!res.querySelector('.row')) res.appendChild(el('div', { class: 'small sec', style: { padding: '0 24px' }, text: 'Aucun résultat pour « ' + q + ' ».' }));
    if (!deep && (app.source && app.source.type === 'xtream')) { const b = button('Chercher dans tout le catalogue', () => { deep = true; run(); }, { ic: 'search' }); b.style.marginLeft = '24px'; res.appendChild(el('div', { 'data-zone': 'deep' }, b)); }
  }, 450);
  input.addEventListener('input', () => { deep = false; run(); });
  input.__done = () => run();
  return {
    el: root,
    enter(how) { if (how !== 'menu') nav.focus(input); if (!res.firstChild) run(); },
  };
}

export function favPane(ctx) {
  const root = el('div', { class: 'pane' });
  root.appendChild(pageTitle('star', 'Favoris'));
  const rows = el('div', { class: 'rows', 'data-scroll': 'y', style: { top: '72px', overflow: 'hidden' } }); root.appendChild(rows);
  root.appendChild(hints([['OK', 'ouvrir'], ['back', ctx.full ? 'retour' : 'menu principal']]));
  async function build() {
    clear(rows); const src = app.source; if (!src) return;
    const cat = app.catalog(src); try { await cat.loadLive(); } catch (e) { /* hors ligne : favoris des films seulement */ }
    const ch = favorites(src.id, 'live').map((f) => cat.byKey && cat.byKey[f.k]).filter(Boolean);
    const mv = favorites(src.id, 'movie'), sr = favorites(src.id, 'series');
    if (ch.length) rows.appendChild(strip('Chaînes', ch, (c) => { const n = channelRow(c); n.style.width = '230px'; n.style.height = '44px'; n.style.flex = 'none'; return n; }, (c) => openChannel(src, c)));
    if (mv.length) rows.appendChild(strip('Films', mv, (f) => posterCard(Object.assign({ name: f.n, poster: f.poster }, f.ref || {})), (f) => app.go('detail', { src, item: f.ref, kind: 'movie' })));
    if (sr.length) rows.appendChild(strip('Séries', sr, (f) => posterCard(Object.assign({ name: f.n, poster: f.poster }, f.ref || {}), { kind: 'series' }), (f) => app.go('detail', { src, item: f.ref, kind: 'series' })));
    if (!rows.firstChild) rows.appendChild(emptyState('Aucun favori. Ajoutez une chaîne avec la touche jaune, ou un film avec « Ma liste ».'));
  }
  return { el: root, async enter(how) { await build(); if (how !== 'menu') nav.enterZone(rows.querySelector('[data-zone]') || rows); } };
}
