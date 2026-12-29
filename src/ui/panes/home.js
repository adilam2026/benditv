import { el, clear, debounce } from '../../core/util.js';
import { app } from '../app.js';
import { nav } from '../nav.js';
import { icon } from '../icons.js';
import { shead, clock, gbtn, posterCard, resumeCard, channelRow, button, setBg, emptyState, hints, pill } from '../components.js';
import { resumeList, favorites, history } from '../../data/library.js';
import { listSources } from '../../data/sources.js';
import { playVod, playChannel } from '../playback.js';
import { pinsOf } from '../../data/pins.js';
import { bqVisual, splitName } from '../bqvis.js';
// Accueil du mode Avancé (film à la une, Reprendre…), Recherche (clavier à l'écran, toutes les playlists) et Favoris.

function strip(title, items, render, onOk) {
  const row = el('div', { class: 'row' }); row.appendChild(el('h2', { text: title }));
  const s = el('div', { class: 'strip', 'data-zone': 'row-' + title, 'data-scroll': 'x', 'data-pad': '60' });
  items.forEach((it) => { const c = render(it); c.classList.add('f'); c.__ok = () => onOk(it); s.appendChild(c); });
  row.appendChild(s); return row;
}
const nf = (n) => String(n).replace(/\B(?=(\d{3})+(?!\d))/g, '\u202f');
/** Bouquets épinglés sur ce téléviseur pour cette playlist, dans l'ordre choisi (bouquets encore présents). */
function pinnedGroups(cat, srcId) {
  if (!cat.live) return [];
  const byId = {}; cat.live.groups.forEach((g) => { byId[String(g.id)] = g; });
  return pinsOf(srcId, 'live').map((id) => byId[id]).filter(Boolean);
}
/** Carte d'un bouquet : visuel (drapeau, thème ou logos des chaînes), nom et nombre de chaînes. */
function bqCard(cat, g) {
  const c = el('div', { class: 'bqcard' });
  c.appendChild(bqVisual(g.name, cat.channelsOf(g.id).slice(0, 12)));
  const t = el('div', { class: 'bqt' }); const sn = splitName(g.name); const b = el('b'); if (sn.pfx) b.appendChild(el('small', { class: 'pfx', text: sn.pfx })); b.appendChild(document.createTextNode(sn.rest)); t.appendChild(b); t.appendChild(el('span', { text: nf(g.count) + (g.count > 1 ? ' chaînes' : ' chaîne') }));
  c.appendChild(t); return c;
}
function addCard(label, sub, onOk) {
  const c = el('div', { class: 'bqcard add f', html: '<div class="bqv add">' + icon('pin') + '</div>' });
  const t = el('div', { class: 'bqt' }); t.appendChild(el('b', { text: label })); if (sub) t.appendChild(el('span', { text: sub })); c.appendChild(t);
  c.__ok = onOk; return c;
}
function rowHead(title, ic, sub) {
  const h = el('h2', { class: 'rh' }); if (ic) h.insertAdjacentHTML('beforeend', icon(ic, 'red'));
  h.appendChild(el('span', { text: title })); if (sub) h.appendChild(el('small', { text: sub })); return h;
}
/** Rangée « Bouquets favoris » (Accueil et Favoris). */
function bouquetRow(ctx, src, cat, opts) {
  opts = opts || {};
  const gs = pinnedGroups(cat, src.id);
  const row = el('div', { class: 'row bqrow' });
  row.appendChild(rowHead(opts.title || 'Bouquets favoris', 'pinf', gs.length ? (opts.sub || 'épinglés sur ce téléviseur · dans votre ordre') : null));
  const openG = (g) => ctx.open('live', { src: src.id, id: g.id });
  const choose = () => ctx.open('live', { src: src.id, menu: true });
  if (!gs.length) {
    const box = el('div', { class: 'bqempty', 'data-zone': 'bq-empty' });
    box.insertAdjacentHTML('beforeend', '<div class="pinic">' + icon('pin') + '</div>');
    const tx = el('div', { class: 'tx' }); tx.appendChild(el('b', { text: 'Aucun bouquet favori sur ce téléviseur' }));
    tx.appendChild(el('p', { text: 'Épinglez vos bouquets préférés pour les retrouver ici, dans l’ordre de votre choix. Tous les bouquets restent dans Direct.' }));
    box.appendChild(tx); box.appendChild(button('Choisir mes bouquets', choose, { primary: true, ic: 'pin' }));
    row.appendChild(box); return row;
  }
  const s = el('div', { class: 'strip', 'data-zone': 'row-bouquets', 'data-scroll': 'x', 'data-pad': '60' });
  gs.forEach((g) => { const c = bqCard(cat, g); c.classList.add('f'); c.__ok = () => openG(g); s.appendChild(c); });
  s.appendChild(addCard(opts.addLabel || 'Gérer mes bouquets', 'Dans Direct', choose));
  row.appendChild(s); return row;
}
const chipRow = (c) => { const n = channelRow(c, { noNum: true, logoCls: 'lg2' }); n.classList.add('glass', 'chcard'); return n; };
export function openResume(r) {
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
  const clk = clock([gbtn('search', () => ctx.open('search'))]); root.appendChild(clk);
  const scroller = el('div', { class: 'rows', 'data-scroll': 'y', 'data-pad': '30' }); root.appendChild(scroller);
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
      const tags = el('div', { class: 'tags' }); tags.appendChild(pill('À LA UNE', 'gq')); hero.appendChild(tags);
      hero.appendChild(el('h1', { text: heroItem.name }));
      const meta = el('div', { class: 'meta' }); const bits = [heroItem.year, heroItem.genre].filter(Boolean);
      bits.forEach((b, i) => { if (i) meta.appendChild(el('span', { text: '·' })); meta.appendChild(el('span', { text: String(b) })); }); hero.appendChild(meta);
      hero.appendChild(el('p', { text: heroItem.plot || 'Le dernier film ajouté à votre playlist.' }));
      const act = el('div', { class: 'actions' });
      act.appendChild(button('Lecture', () => { playVod(src, heroItem); app.go('player', { kind: 'movie', src, item: heroItem }); }, { primary: true, ic: 'play' }));
      act.appendChild(button('Plus d’infos', () => app.go('detail', { src, item: heroItem, kind: 'movie' }), { ic: 'info' }));
      hero.appendChild(act);
    } else {
      const h = new Date().getHours();
      hero.appendChild(el('h1', { text: h >= 18 || h < 4 ? 'Bonsoir' : 'Bonjour' }));
      hero.appendChild(el('p', { text: src.name }));
      const act = el('div', { class: 'actions' }); act.appendChild(button('Direct', () => ctx.open('live'), { primary: true, ic: 'tv' })); hero.appendChild(act);
      hero.classList.add('plain');
    }
    scroller.appendChild(hero);
    scroller.appendChild(bqSlot); await drawBouquets();
    if (resumes.length) scroller.appendChild(strip('Reprendre', resumes, (r) => resumeCard(r), openResume));
    const favCh = favorites(src.id, 'live');
    if (favCh.length && cat.live) scroller.appendChild(strip('Chaînes favorites', favCh.map((f) => cat.byKey[f.k]).filter(Boolean).slice(0, 20), chipRow, (c) => openChannel(src, c)));
    if (latest.length > 1) scroller.appendChild(strip('Derniers ajouts', latest.slice(1), (x) => posterCard(x, { h: 150 }), (x) => app.go('detail', { src, item: x, kind: 'movie' })));
    const hist = history(src.id, 'live').slice(0, 12);
    if (hist.length && cat.live) scroller.appendChild(strip('Regardées récemment', hist.map((h) => cat.byKey[h.k]).filter(Boolean), chipRow, (c) => openChannel(src, c)));
  }
  // Bouquets favoris : seule cette rangée est redessinée quand on épingle, retire ou réordonne (pas de rechargement).
  const bqSlot = el('div', { class: 'bqslot' });
  async function drawBouquets() {
    if (!src) return;
    if (pinsOf(src.id, 'live').length && !cat.live) { try { await cat.loadLive(); } catch (e) { /* hors ligne : rangée vide */ } }
    clear(bqSlot); bqSlot.appendChild(bouquetRow(ctx, src, cat));
  }
  const offPins = app.on('pins', (e) => { if (built && e && e.kind === 'live') drawBouquets(); });
  let built = null;
  return {
    el: root,
    async enter(how) { if (!built) built = build(); await built; if (how !== 'menu') nav.enterZone(scroller.querySelector('[data-zone]')); },
    refresh() { built = null; },
    destroy() { offPins(); if (clk.__stop) clk.__stop(); },
  };
}

/** Recherche : clavier A–Z à l'écran (et clavier du téléviseur), résultats à droite. */
export function searchPane(ctx) {
  const root = el('div', { class: 'pane search' });
  root.appendChild(shead('Recherche', '', ctx.full ? () => ctx.toMenu() : null));
  const clk = clock(); root.appendChild(clk);
  const qbox = el('div', { class: 'qbox glass', html: icon('search') });
  const input = el('input', { class: 'qin', placeholder: 'Chaîne, film ou série', autocomplete: 'off', spellcheck: 'false' });
  input.setAttribute('autocapitalize', 'off'); qbox.appendChild(input); root.appendChild(qbox);
  const kbd = el('div', { class: 'kbd', 'data-zone': 'kbd' }); root.appendChild(kbd);
  const key = (label, fn, cls, html) => { const k = el('div', { class: 'key f noscale' + (cls ? ' ' + cls : ''), text: html ? null : label }); if (html) k.innerHTML = html; k.__ok = fn; kbd.appendChild(k); return k; };
  'ABCDEFGHIJKLMNOPQRSTUVWXYZ'.split('').forEach((c) => key(c, () => type(c)));
  key('Espace', () => type(' '), 'w2'); key('Effacer', () => { input.value = input.value.slice(0, -1); changed(); }, 'w2');
  key('0-9', () => digits(), 'w2');
  key('Tout effacer', () => { input.value = ''; changed(); }, 'w2');
  key('', () => input.focus(), 'w2', icon('msg') + '<span style="margin-left:6px">Clavier TV</span>');
  const opts = el('div', { class: 'opt2', 'data-zone': 'sopts' }); kbd.appendChild(opts);
  let deep = false, allSources = false;
  const allB = el('div', { class: 'fpill f noscale', text: 'Toutes les playlists' });
  allB.__ok = () => { allSources = !allSources; allB.classList.toggle('sel', allSources); run(); };
  if (listSources().length > 1) opts.appendChild(allB);
  const res = el('div', { class: 'sres', 'data-scroll': 'y', 'data-pad': '20' }); root.appendChild(res);
  root.appendChild(hints([['OK', 'Saisir'], ['▶', 'Résultats'], ['back', ctx.full ? 'Retour' : 'Menu']]));
  function type(c) { input.value += c; changed(); }
  function digits() { const d = '0123456789'; const cur = input.value.slice(-1); if (d.indexOf(cur) >= 0 && input.value.length) input.value = input.value.slice(0, -1) + d[(d.indexOf(cur) + 1) % 10]; else input.value += '1'; changed(); }
  function changed() { deep = false; run(); }
  let tok = 0;
  const run = debounce(async () => {
    const q = input.value.trim(); const t = ++tok; clear(res);
    if (q.length < 2) { res.appendChild(el('div', { class: 'note', text: 'Saisissez au moins deux lettres. La recherche porte sur les chaînes et sur les films et séries déjà parcourus ; « Chercher dans tout le catalogue » interroge le serveur.' })); return; }
    const sources = allSources ? listSources() : [app.source].filter(Boolean);
    let n = 0;
    for (const src of sources) {
      const cat = app.catalog(src);
      try { if (!cat.live) await cat.loadLive(); } catch (e) { continue; }
      const r = await cat.search(q, { deep }); if (t !== tok) return;
      const tag = sources.length > 1 ? ' · ' + src.name : '';
      if (r.live.length) {
        n++; res.appendChild(el('div', { class: 'col-h', html: '<b></b>' })); res.lastChild.firstChild.textContent = 'Chaînes' + tag + ' · ' + r.live.length;
        const l = el('div', { class: 'slist', 'data-zone': 'sl-' + src.id });
        r.live.slice(0, 8).forEach((c) => { const row = channelRow(c, { noNum: true, logoCls: 'lg2' }); row.classList.add('f', 'noscale'); row.__ok = () => { if (src.id !== app.source.id) app.useSource(src.id); openChannel(src, c); }; l.appendChild(row); });
        res.appendChild(l);
      }
      const vod = r.movies.concat(r.series);
      if (vod.length) {
        n++; res.appendChild(el('div', { class: 'col-h', html: '<b></b>' })); res.lastChild.firstChild.textContent = 'Films et séries' + tag + ' · ' + vod.length;
        const s = el('div', { class: 'strip', 'data-zone': 'sv-' + src.id, 'data-scroll': 'x', 'data-pad': '40' });
        vod.forEach((x) => { const c = posterCard(x, { h: 144, kind: x.kind }); c.style.width = '96px'; c.classList.add('f'); c.__ok = () => app.go('detail', { src, item: x, kind: x.kind === 'series' ? 'series' : 'movie' }); s.appendChild(c); });
        res.appendChild(s);
      }
    }
    if (t !== tok) return;
    if (!n) res.appendChild(el('div', { class: 'note', text: 'Aucun résultat pour « ' + q + ' ».' }));
    if (!deep && app.source && (app.source.type === 'xtream' || app.source.type === 'm3u')) {
      const b = button('Chercher dans tout le catalogue', () => { deep = true; run(); }, { ic: 'search', cls: 'sm' });
      const w = el('div', { 'data-zone': 'deep', style: { marginTop: '12px' } }); w.appendChild(b); res.appendChild(w);
    }
  }, 400);
  input.addEventListener('input', () => { deep = false; run(); });
  input.__done = () => { run(); nav.focus(kbd.firstChild); };
  return {
    el: root,
    enter(how, last) { if (!res.firstChild) run(); if (how === 'menu') return; if (last && root.contains(last)) nav.focus(last); else nav.focus(kbd.firstChild); },
    destroy() { if (clk.__stop) clk.__stop(); },
    key(a, k) {
      if (a === 'DIGIT' && nav.cur && kbd.contains(nav.cur)) { type(String(k.digit)); return true; }
      return false;
    },
  };
}

/** Favoris (29 décembre) : quatre parties, de grandes cartes et un accès direct.
 *  Mes bouquets favoris (épinglés sur ce téléviseur), Mes chaînes favorites, Mes films favoris, Mes séries favorites.
 *  Les favoris individuels gardent leurs règles actuelles ; seuls les bouquets épinglés sont propres au téléviseur. */
export function favPane(ctx) {
  const root = el('div', { class: 'pane favx' });
  root.appendChild(shead('Favoris', '', ctx.full ? () => ctx.toMenu() : null));
  const clk = clock(ctx.full ? [] : [gbtn('search', () => ctx.open('search'))]); root.appendChild(clk);
  const rows = el('div', { class: 'rows', 'data-scroll': 'y', 'data-pad': '30', style: { top: '66px' } }); root.appendChild(rows);
  root.appendChild(hints([['OK', 'Ouvrir'], ['▲ ▼', 'Parties'], ['back', ctx.full ? 'Retour' : 'Menu']]));
  const emptyRow = (title, msg) => {
    const row = el('div', { class: 'row' }); row.appendChild(rowHead(title));
    const e = el('div', { class: 'favempty' }); e.appendChild(el('b', { text: msg[0] })); e.appendChild(el('span', { text: msg[1] })); row.appendChild(e); return row;
  };
  const counted = (r, n) => { r.firstChild.lastChild.textContent += ' · ' + n; return r; };
  let sig = '';
  async function build() {
    const src = app.source; if (!src) { clear(rows); return true; }
    const cat = app.catalog(src); try { await cat.loadLive(); } catch (e) { /* hors ligne : favoris des films seulement */ }
    const gs = pinnedGroups(cat, src.id);
    const ch = favorites(src.id, 'live').map((f) => cat.byKey && cat.byKey[f.k]).filter(Boolean);
    const mv = favorites(src.id, 'movie'), sr = favorites(src.id, 'series');
    // Rien n'a changé depuis le dernier passage : l'écran reste tel quel (focus et défilement compris).
    const s2 = [src.id, gs.map((g) => g.id).join(','), ch.map((c) => c.k).join(','), mv.map((f) => f.k).join(','), sr.map((f) => f.k).join(',')].join('|');
    if (s2 === sig && rows.firstChild) return false;
    sig = s2; clear(rows);
    if (!gs.length && !ch.length && !mv.length && !sr.length) {
      const box = el('div', { class: 'favnone', 'data-zone': 'fav-none' });
      box.insertAdjacentHTML('beforeend', '<div class="pinic">' + icon('heart') + '</div>');
      box.appendChild(el('h2', { text: 'Pas encore de favoris' }));
      box.appendChild(el('p', { text: 'Épinglez un bouquet ou ajoutez une chaîne, un film ou une série à vos favoris. Tout ce que vous gardez apparaîtra ici, rangé en quatre parties.' }));
      const act = el('div', { class: 'actions' });
      act.appendChild(button('Aller au Direct', () => ctx.open('live'), { primary: true, ic: 'tv' }));
      act.appendChild(button('Films', () => ctx.open('movie'), { ic: 'film' }));
      act.appendChild(button('Séries', () => ctx.open('series'), { ic: 'series' }));
      box.appendChild(act); rows.appendChild(box); return true;
    }
    rows.appendChild(bouquetRow(ctx, src, cat, { title: 'Mes bouquets favoris', sub: gs.length + ' · ce téléviseur', addLabel: 'Ajouter un bouquet' }));
    const poster = (kind) => (f) => posterCard(Object.assign({ name: f.n, poster: f.poster }, f.ref || {}), { kind, h: 150 });
    rows.appendChild(ch.length ? counted(strip('Mes chaînes favorites', ch, chipRow, (c) => openChannel(src, c)), ch.length)
      : emptyRow('Mes chaînes favorites', ['Aucune chaîne favorite', 'Dans Direct, appuyez sur la touche jaune sur une chaîne.']));
    rows.appendChild(mv.length ? counted(strip('Mes films favoris', mv, poster('movie'), (f) => app.go('detail', { src, item: f.ref, kind: 'movie' })), mv.length)
      : emptyRow('Mes films favoris', ['Aucun film favori', 'Sur la fiche d’un film, choisissez « Ajouter aux favoris ».']));
    rows.appendChild(sr.length ? counted(strip('Mes séries favorites', sr, poster('series'), (f) => app.go('detail', { src, item: f.ref, kind: 'series' })), sr.length)
      : emptyRow('Mes séries favorites', ['Aucune série favorite', 'Sur la fiche d’une série, choisissez « Ajouter aux favoris ».']));
    return true;
  }
  const offPins = app.on('pins', () => { sig = ''; });
  return {
    el: root,
    async enter(how, last) {
      const changed = await build();
      if (how === 'menu') return;
      if (!changed && last && root.contains(last) && document.body.contains(last)) { nav.focus(last); return; }
      nav.enterZone(rows.querySelector('[data-zone]') || rows);
    },
    destroy() { offPins(); if (clk.__stop) clk.__stop(); },
  };
}
