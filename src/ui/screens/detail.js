import { el, clear } from '../../core/util.js';
import { prefs } from '../../core/storage.js';
import { app, registerScreen } from '../app.js';
import { nav, VirtualGrid } from '../nav.js';
import { icon } from '../icons.js';
import { button, setBg, hints, gbtn, pill, progressBar, posterCard, sidebar, listRow } from '../components.js';
import { movieInfo, seriesInfo } from '../../data/media.js';
import { isFav, toggleFav, resumeOf } from '../../data/library.js';
import { playVod } from '../playback.js';
// Fiche d'un film (titre cinéma, Reprendre / Depuis le début / favori, barre de reprise) ou d'une série
// (saisons à gauche, épisodes à droite avec ce qui est vu). Mode Avancé : menu à gauche et
// « Dans la même catégorie » ; mode Simplifié : aucune recommandation.

const dur = (sec) => { sec = Math.max(0, Math.round(sec)); const h = Math.floor(sec / 3600), m = Math.round((sec % 3600) / 60); return h ? h + ' h ' + (m < 10 ? '0' : '') + m : m + ' min'; };

registerScreen('detail', (p) => {
  const { src, item, kind } = p;
  const adv = prefs.get('mode', 'advanced') === 'advanced';
  const root = el('div', { class: 'screen detail' + (kind === 'series' ? ' series' : '') + (adv ? ' withrail' : '') });
  if (item.poster) setBg(root, item.poster);
  if (adv) { const s = sidebar(() => {}); s.setSource(src); s.select(kind); Object.keys(s.items).forEach((k) => s.items[k].classList.remove('f')); root.appendChild(s.el); }
  else {
    const cr = el('div', { class: 'crumb' }); cr.appendChild(gbtn('back', () => app.back()));
    cr.appendChild(el('span', { text: (kind === 'series' ? 'Séries' : 'Films') + (p.cat ? ' · ' + p.cat : '') })); root.appendChild(cr);
  }
  const txt = el('div', { class: 'dtxt' }); root.appendChild(txt);
  txt.appendChild(el('h1', { text: item.name }));
  const meta = el('div', { class: 'dmeta' }); txt.appendChild(meta);
  const plot = el('p', { text: item.plot || '' }); txt.appendChild(plot);
  const cast = el('div', { class: 'cast' }); txt.appendChild(cast);
  const actions = el('div', { class: 'actions', 'data-zone': 'actions' }); txt.appendChild(actions);
  const prog = el('div', { class: 'dprog' }); txt.appendChild(prog);
  const favKey = (kind === 'series' ? 'sr:' : 'mv:') + item.id;
  let info = {}, episodes = [], season = null, epGrid = null, seasonList = null;

  function drawMeta() {
    clear(meta);
    const bits = [];
    if (kind === 'series' && episodes.length) { const n = {}; episodes.forEach((e) => { n[e.season] = 1; }); const c = Object.keys(n).length; bits.push(c + (c > 1 ? ' saisons' : ' saison')); }
    if (item.year) bits.push(String(item.year));
    if (info.duration) bits.push(info.duration);
    if (info.genre || item.genre) bits.push(String(info.genre || item.genre).split(/[,/]/)[0].trim());
    bits.forEach((b, i) => { if (i) meta.appendChild(el('span', { text: '·' })); meta.appendChild(el('span', { text: b })); });
    const r = item.rating || info.rating; if (r && parseFloat(r) > 0) meta.appendChild(pill('★ ' + String(r).slice(0, 3)));
    if (isFav(src.id, favKey)) meta.appendChild(el('span', { class: 'pill q', html: icon('heart') + '<span>Favori</span>' }));
  }
  function drawInfo(i) {
    info = i || {};
    if (info.plot) plot.textContent = info.plot;
    if (info.backdrop) setBg(root, info.backdrop);
    cast.textContent = info.cast ? 'Avec ' + info.cast : '';
    drawMeta();
  }
  function toggle() {
    const on = toggleFav(src.id, { k: favKey, n: item.name, kind, poster: item.poster, ref: { id: item.id, name: item.name, poster: item.poster, ext: item.ext, url: item.url, year: item.year } });
    app.toast(on ? 'Ajouté aux favoris.' : 'Retiré des favoris.', 1600); drawMeta(); return on;
  }
  function favBtn() {
    const on = isFav(src.id, favKey);
    const b = button('', () => { const v = toggle(); b.classList.toggle('on', v); }, { ic: 'heart', cls: 'sq' + (on ? ' on' : '') });
    b.title = 'Favori'; return b;
  }
  function open(startAt, ep) {
    playVod(src, item, { startAt, episode: ep });
    app.go('player', { kind: ep ? 'series' : 'movie', src, item, episode: ep, episodes: ep ? episodes : null });
  }
  function movieActions() {
    clear(actions); clear(prog);
    const r = resumeOf(src.id, 'mv:' + item.id);
    if (r && r.dur > 0) {
      actions.appendChild(button('Reprendre à ' + dur(r.pos), () => open(r.pos), { primary: true, ic: 'play' }));
      actions.appendChild(button('Depuis le début', () => open(0), { ic: 'r10' }));
      prog.appendChild(progressBar(r.pos / r.dur, true)); prog.appendChild(el('span', { text: dur(r.dur - r.pos) + ' restantes' }));
    } else actions.appendChild(button('Lecture', () => open(0), { primary: true, ic: 'play' }));
    actions.appendChild(favBtn());
  }

  // Série : saisons à gauche, épisodes à droite.
  function seasonsOf() { const list = []; episodes.forEach((e) => { if (list.indexOf(e.season) < 0) list.push(e.season); }); return list; }
  function epRow(e) {
    const r = el('div', { class: 'ep' });
    const th = el('div', { class: 'th', html: icon('play') }); setBg(th, e.image || info.backdrop || item.poster); r.appendChild(th);
    const tx = el('div', { class: 'tx' }); tx.appendChild(el('b', { text: e.episode + '. ' + (e.title || 'Épisode ' + e.episode) }));
    tx.appendChild(el('span', { text: e.duration ? dur(e.duration) : 'Saison ' + e.season })); r.appendChild(tx);
    const rs = resumeOf(src.id, 'ep:' + e.id); const pr = el('div', { class: 'pr' });
    if (rs && rs.dur > 0) { if (rs.pos / rs.dur > 0.95) pr.appendChild(el('span', { class: 'pill q', html: icon('check') + '<span>Vu</span>' })); else pr.appendChild(progressBar(rs.pos / rs.dur, true)); }
    r.appendChild(pr); return r;
  }
  function pickSeason(s) {
    if (season === s && epGrid.items.length) return;
    season = s; seasonList.refreshAll();
    epGrid.setItems(episodes.filter((e) => e.season === s));
  }
  function buildSeries() {
    actions.remove(); prog.remove();
    const ss = seasonsOf();
    const sw = el('div', { class: 'seasons' }); root.appendChild(sw);
    seasonList = new VirtualGrid({ zone: 'seasons', rowH: 39, gap: 3, pad: 3, key: (s) => s,
      render: (s) => listRow('Saison ' + s, episodes.filter((e) => e.season === s).length + ' ép.', { sel: s === season }),
      onFocus: (s) => pickSeason(s), onOk: () => epGrid.enter() });
    sw.appendChild(seasonList.el); seasonList.el.style.height = '100%';
    const ew = el('div', { class: 'eplist' }); root.appendChild(ew);
    epGrid = new VirtualGrid({ zone: 'episodes', rowH: 66, gap: 6, pad: 3, key: (e) => e.id, render: epRow,
      onOk: (e) => { const rs = resumeOf(src.id, 'ep:' + e.id); open(rs && rs.pos / rs.dur < 0.95 ? rs.pos : 0, e); } });
    ew.appendChild(epGrid.el); epGrid.el.style.height = '100%';
    seasonList.setItems(ss);
    // Ouverture sur le dernier épisode entamé.
    let best = null; episodes.forEach((e) => { const r = resumeOf(src.id, 'ep:' + e.id); if (r && (!best || r.at > best.r.at)) best = { e, r }; });
    const s0 = best ? best.e.season : ss[0];
    seasonList.select(ss.indexOf(s0), false); pickSeason(s0);
    if (best) { const i = epGrid.items.indexOf(best.e); if (i >= 0) epGrid.select(i, false); }
  }

  // Avancé : « Dans la même catégorie », pris dans la catégorie déjà chargée (aucune requête de plus).
  function same() {
    if (!adv || kind !== 'movie' || !item.cat) return;
    const list = (app.catalog(src).items['movie:' + item.cat] || []).filter((x) => x.id !== item.id).slice(0, 20);
    if (!list.length) return;
    const w = el('div', { class: 'same' }); w.appendChild(el('h2', { text: 'Dans la même catégorie' }));
    const row = el('div', { class: 'srow2', 'data-zone': 'same', 'data-scroll': 'x', 'data-pad': '30' });
    list.forEach((x) => { const c = posterCard(x, { h: 150, noTitle: true }); c.classList.add('f'); c.__ok = () => app.replace('detail', { src, item: x, kind, cat: p.cat }); row.appendChild(c); });
    w.appendChild(row); root.appendChild(w);
    root.classList.add('hassame');
  }

  root.appendChild(hints(kind === 'series' ? [['OK', 'Regarder'], ['◀ ▶', 'Saisons / épisodes'], ['Jaune', 'Favori'], ['back', 'Retour']] : [['OK', 'Choisir'], ['Jaune', 'Favori'], ['back', 'Retour']]));
  let loaded = false;
  async function load() {
    drawMeta();
    if (kind === 'series') {
      const w = el('div', { class: 'state', text: 'Chargement des épisodes…' }); root.appendChild(w);
      try { const r = await seriesInfo(src, item); episodes = r.episodes || []; w.remove(); drawInfo(r.info); }
      catch (e) { w.textContent = e.message || 'Épisodes indisponibles.'; return false; }
      if (!episodes.length) { root.appendChild(el('div', { class: 'state', text: 'Aucun épisode n’est disponible pour cette série.' })); return false; }
      buildSeries();
    } else { movieActions(); same(); movieInfo(src, item).then(drawInfo); }
    loaded = true; return true;
  }
  return {
    el: root,
    async enter(back, last) {
      if (!loaded) { const ok = await load(); if (ok) { if (epGrid) epGrid.enter(); else nav.enterZone(actions); } return; }
      if (kind === 'movie') movieActions(); else { epGrid.refreshAll(); }
      if (last && root.contains(last) && document.body.contains(last)) nav.focus(last); else if (epGrid) epGrid.enter(); else nav.enterZone(actions);
    },
    key(a) {
      if (a === 'YELLOW') { toggle(); const b = actions.querySelector('.sq'); if (b) b.classList.toggle('on', isFav(src.id, favKey)); return true; }
      if (epGrid && (a === 'CH_UP' || a === 'CH_DOWN')) { epGrid.page(a === 'CH_UP' ? -1 : 1); return true; }
      return false;
    },
  };
});
