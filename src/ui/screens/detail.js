import { el, clear, fmtRemaining } from '../../core/util.js';
import { app, registerScreen } from '../app.js';
import { nav, VirtualGrid } from '../nav.js';
import { icon } from '../icons.js';
import { button, setBg, hints } from '../components.js';
import { movieInfo, seriesInfo } from '../../data/media.js';
import { isFav, toggleFav, resumeOf } from '../../data/library.js';
import { playVod, epLabel } from '../playback.js';
// Fiche d'un film ou d'une série : résumé, Regarder / Reprendre, Ma liste, saisons et épisodes.

registerScreen('detail', (p) => {
  const { src, item, kind } = p;
  const root = el('div', { class: 'screen detail' });
  const inner = el('div', { class: 'in' }); root.appendChild(inner);
  const poster = el('div', { class: 'poster' }); setBg(poster, item.poster); inner.appendChild(poster);
  const txt = el('div', { class: 'txt' }); inner.appendChild(txt);
  txt.appendChild(el('h1', { text: item.name }));
  const facts = el('div', { class: 'facts' }); txt.appendChild(facts);
  const plot = el('p', { text: item.plot || '' }); txt.appendChild(plot);
  const actions = el('div', { class: 'actions', 'data-zone': 'actions' }); txt.appendChild(actions);
  const seasons = el('div', { class: 'seasons', 'data-zone': 'seasons', 'data-scroll': 'x' });
  const epWrap = el('div', { class: 'eplist' });
  root.appendChild(hints([['OK', 'choisir'], ['back', 'retour']]));
  const favKey = (kind === 'series' ? 'sr:' : 'mv:') + item.id;
  let episodes = [], season = null, epGrid = null;

  function drawFacts(info) {
    const bits = [];
    if (item.year) bits.push(item.year);
    if (info.genre || item.genre) bits.push(info.genre || item.genre);
    if (info.duration) bits.push(info.duration);
    if (item.rating || info.rating) bits.push('★ ' + (item.rating || info.rating));
    facts.textContent = bits.join(' · ');
    if (info.plot) plot.textContent = info.plot;
    if (info.backdrop) setBg(root, info.backdrop);
    if (info.cast) txt.insertBefore(el('div', { class: 'facts', text: 'Avec : ' + info.cast }), actions);
  }
  function favBtn() {
    const b = button(isFav(src.id, favKey) ? 'Dans ma liste' : 'Ma liste', () => {
      const on = toggleFav(src.id, { k: favKey, n: item.name, kind, poster: item.poster, ref: { id: item.id, name: item.name, poster: item.poster, ext: item.ext, url: item.url, year: item.year } });
      b.lastChild.textContent = on ? 'Dans ma liste' : 'Ma liste'; b.firstChild.outerHTML = icon(on ? 'check' : 'plus');
    }, { ic: isFav(src.id, favKey) ? 'check' : 'plus' });
    return b;
  }
  function movieActions() {
    clear(actions);
    const r = resumeOf(src.id, 'mv:' + item.id);
    if (r) actions.appendChild(button('Reprendre · ' + fmtRemaining(r.dur - r.pos), () => open(r.pos), { primary: true, ic: 'play' }));
    actions.appendChild(button(r ? 'Depuis le début' : 'Regarder', () => open(0), { primary: !r, ic: r ? 'prev' : 'play' }));
    actions.appendChild(favBtn());
  }
  function open(startAt, ep) {
    playVod(src, item, { startAt, episode: ep });
    app.go('player', { kind: ep ? 'series' : 'movie', src, item, episode: ep, episodes: ep ? episodes : null });
  }
  function drawSeasons() {
    clear(seasons); const list = [];
    episodes.forEach((e) => { if (list.indexOf(e.season) < 0) list.push(e.season); });
    list.forEach((s) => { const b = el('div', { class: 'pill f' + (s === season ? ' sel' : ''), text: 'Saison ' + s }); b.__ok = () => { pickSeason(s); epGrid.enter(); }; b.__focus = () => pickSeason(s); seasons.appendChild(b); });
  }
  function pickSeason(s) {
    if (season === s && epGrid.items.length) return;
    season = s; Array.prototype.forEach.call(seasons.children, (b) => b.classList.toggle('sel', b.textContent === 'Saison ' + s));
    epGrid.setItems(episodes.filter((e) => e.season === s));
  }
  function seriesActions() {
    clear(actions);
    // Reprise : le dernier épisode entamé de la série.
    let best = null; episodes.forEach((e) => { const r = resumeOf(src.id, 'ep:' + e.id); if (r && (!best || r.at > best.r.at)) best = { e, r }; });
    if (best) actions.appendChild(button('Reprendre ' + epLabel(best.e).split(' · ')[0], () => open(best.r.pos, best.e), { primary: true, ic: 'play' }));
    else if (episodes.length) actions.appendChild(button('Regarder ' + epLabel(episodes[0]).split(' · ')[0], () => open(0, episodes[0]), { primary: true, ic: 'play' }));
    actions.appendChild(favBtn());
    txt.appendChild(seasons);
    epGrid = new VirtualGrid({ zone: 'episodes', rowH: 40, gap: 5, key: (e) => e.id,
      render: (e) => { const r = el('div', { class: 'lrow' }); r.appendChild(el('span', { class: 'nm', text: epLabel(e) })); const rs = resumeOf(src.id, 'ep:' + e.id); if (rs) r.appendChild(el('span', { class: 'ct', text: fmtRemaining(rs.dur - rs.pos) })); return r; },
      onOk: (e) => { const rs = resumeOf(src.id, 'ep:' + e.id); open(rs ? rs.pos : 0, e); } });
    epWrap.appendChild(epGrid.el); epGrid.el.style.height = '100%'; txt.appendChild(epWrap);
    drawSeasons(); if (episodes.length) pickSeason(best ? best.e.season : episodes[0].season);
  }

  let loaded = false;
  async function load() {
    if (kind === 'series') {
      actions.appendChild(el('div', { class: 'small sec', text: 'Chargement des épisodes…' }));
      try { const r = await seriesInfo(src, item); episodes = r.episodes; drawFacts(r.info || {}); }
      catch (e) { clear(actions); actions.appendChild(el('div', { class: 'small err', text: e.message || 'Épisodes indisponibles.' })); actions.appendChild(favBtn()); return; }
      seriesActions();
      if (!episodes.length) txt.appendChild(el('div', { class: 'small sec', text: 'Aucun épisode n’est disponible pour cette série.' }));
    } else { movieActions(); movieInfo(src, item).then(drawFacts); }
    loaded = true;
  }
  return {
    el: root,
    async enter(back, last) {
      if (!loaded) { await load(); nav.enterZone(actions); return; }
      if (kind === 'movie') movieActions(); else if (epGrid) epGrid.refreshAll();
      if (last && root.contains(last) && document.body.contains(last)) nav.focus(last); else nav.enterZone(actions);
    },
  };
});
