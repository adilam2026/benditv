import { el, clear, debounce, fmtTime } from '../../core/util.js';
import { app } from '../app.js';
import { nav, VirtualGrid } from '../nav.js';
import { icon } from '../icons.js';
import { pageTitle, clock, channelRow, listRow, hints, setBg, emptyState } from '../components.js';
import { favorites, isFav, toggleFav, lastChannel } from '../../data/library.js';
import { nowNextOf, warmEpg } from '../../data/media.js';
import { player } from '../../player/index.js';
import { playChannel, now, stopPlayback } from '../playback.js';
// TV en direct (maquette 02) : bouquets, chaînes, aperçu avec le programme en cours et le suivant.
// L'aperçu et le plein écran partagent le même flux : une seule connexion au fournisseur.

const PREVIEW_DELAY = 1000; // l'aperçu démarre quand le focus reste une seconde sur une chaîne

export function livePane(ctx) {
  const root = el('div', { class: 'pane' });
  root.appendChild(pageTitle('tv', 'TV en direct'));
  const top = el('div', { class: 'topbar' }); const clk = clock(); top.appendChild(clk); root.appendChild(top);
  const cols = el('div', { class: 'cols' }); root.appendChild(cols);
  const c1 = el('div', { class: 'col', style: { width: ctx.full ? '230px' : '200px' } });
  const c2 = el('div', { class: 'col', style: { width: ctx.full ? '330px' : '280px' } });
  const c3 = el('div', { class: 'col preview' });
  cols.appendChild(c1); cols.appendChild(c2); cols.appendChild(c3);
  c1.appendChild(el('div', { class: 'col-h', html: icon('bouquet') + 'Bouquets' }));
  const chHead = el('div', { class: 'col-h', html: icon('list') + '<b>Chaînes</b> <span></span>' }); c2.appendChild(chHead);
  root.appendChild(hints([['OK', 'regarder'], ['★', 'jaune : favori'], ['Guide', 'guide TV'], ['back', ctx.full ? 'retour' : 'menu principal']]));

  const src = app.source; const cat = app.catalog(src);
  let groups = [], group = null, channels = [], focusedCh = null, previewT = 0, epgToken = 0;

  const gList = new VirtualGrid({ zone: 'groups', rowH: 34, gap: 5, render: (g) => listRow(g.name, g.count, { sel: group && g.id === group.id, ic: g.id === 'fav' ? 'star' : g.id === '*' ? 'list' : null }),
    key: (g) => g.id, onFocus: (g) => pickGroupSoon(g), onOk: (g) => { pickGroup(g); chList.enter(); } });
  const chList = new VirtualGrid({ zone: 'channels', rowH: 38, gap: 5, key: (c) => c.k,
    render: (c) => channelRow(c, { fav: isFav(src.id, c.k), playing: now.ch && now.ch.k === c.k && now.src && now.src.id === src.id }),
    onFocus: (c) => focusChannel(c), onOk: (c) => watch(c) });
  c1.appendChild(gList.el); c2.appendChild(chList.el);

  // Aperçu et informations
  const pv = el('div', { class: 'pv' }); const pvMsg = el('div', { class: 'msg' }); const pvLive = el('span', { class: 'chip live', text: 'EN DIRECT' }); const pvLogo = el('div', { class: 'plogo' });
  const spin = el('div', { class: 'spinner hidden' });
  pv.appendChild(pvMsg); pv.appendChild(spin); pv.appendChild(pvLive); pv.appendChild(pvLogo); c3.appendChild(pv);
  const info = el('div', { class: 'pinfo' }); c3.appendChild(info);
  pvLive.style.display = 'none';

  const pickGroupSoon = debounce((g) => pickGroup(g), 220);
  function pickGroup(g) {
    if (group && g.id === group.id && channels.length) return;
    group = g; gList.refreshAll();
    channels = g.id === 'fav' ? favorites(src.id, 'live').map((f) => cat.byKey[f.k]).filter(Boolean) : cat.channelsOf(g.id === '*' ? '*' : g.id);
    chHead.lastChild.textContent = '(' + g.name + ')';
    chList.setItems(channels);
    if (!channels.length) { clear(info); info.appendChild(el('div', { class: 'small sec', style: { paddingTop: '10px' }, text: g.id === 'fav' ? 'Aucun favori pour le moment. Appuyez sur la touche jaune sur une chaîne pour l’ajouter.' : 'Ce bouquet est vide.' })); }
  }
  function buildGroups() {
    const L = cat.live; const fav = favorites(src.id, 'live').filter((f) => cat.byKey[f.k]);
    groups = [{ id: 'fav', name: 'Favoris', count: fav.length }, { id: '*', name: 'Toutes les chaînes', count: L.channels.length }].concat(L.groups);
    gList.setItems(groups, true);
  }
  function focusChannel(c) {
    focusedCh = c; drawInfo(c, null);
    const tok = ++epgToken;
    nowNextOf(src, c).then((nn) => { if (tok === epgToken) drawInfo(c, nn); });
    clearTimeout(previewT);
    previewT = setTimeout(() => { if (focusedCh === c && nav.cur && chList.el.contains(nav.cur)) startPreview(c); }, PREVIEW_DELAY);
  }
  function drawInfo(c, nn) {
    clear(info);
    info.appendChild(el('h2', { text: c.n }));
    setBg(pvLogo, c.logo);
    const grp = groups.find((g) => g.id === c.g); if (grp) info.appendChild(el('div', { class: 'small sec', text: grp.name }));
    if (!nn) return;
    if (nn.now) {
      const p = Math.max(0, Math.min(1, (Date.now() - nn.now.start) / (nn.now.end - nn.now.start)));
      const row = el('div', { class: 'now' }); row.appendChild(el('span', { text: fmtTime(nn.now.start) }));
      const bar = el('div', { class: 'bar' }); bar.appendChild(el('i', { style: { width: Math.round(p * 100) + '%' } })); row.appendChild(bar);
      row.appendChild(el('span', { text: fmtTime(nn.now.end) })); info.appendChild(row);
      info.appendChild(el('div', { class: 'ttl', text: nn.now.title }));
      if (nn.now.desc) info.appendChild(el('div', { class: 'small sec', style: { marginTop: '4px', maxHeight: '34px', overflow: 'hidden' }, text: nn.now.desc }));
    }
    if (nn.next) { const n = el('div', { class: 'next', html: '<b>Suivant : </b>' }); n.appendChild(document.createTextNode(fmtTime(nn.next.start) + '  ' + nn.next.title)); info.appendChild(n); }
    if (!nn.now && !nn.next) info.appendChild(el('div', { class: 'small muted', style: { marginTop: '10px' }, text: 'Programme non communiqué par le fournisseur.' }));
  }
  function rect() { const r = pv.getBoundingClientRect(); return { x: r.left, y: r.top, w: r.width, h: r.height }; }
  function startPreview(c) {
    player.setRect(rect());
    if (playChannel(src, c)) { spin.classList.remove('hidden'); pvMsg.textContent = ''; pvLive.style.display = 'none'; chList.refreshAll(); }
  }
  function watch(c) {
    clearTimeout(previewT);
    playChannel(src, c);
    const list = channels.slice(); const idx = list.findIndex((x) => x.k === c.k);
    app.go('player', { kind: 'live', src, list, index: idx < 0 ? 0 : idx });
  }

  const offs = [
    player.on('firstframe', () => { spin.classList.add('hidden'); pvLive.style.display = ''; }),
    player.on('error', (e) => { spin.classList.add('hidden'); pvLive.style.display = 'none'; pvMsg.textContent = (e && e.message) || 'Lecture impossible.'; }),
    player.on('reconnecting', () => { spin.classList.remove('hidden'); }),
  ];
  cat.on((ev) => { if (ev.type === 'refresh-done' && cat.live && root.isConnected) { buildGroups(); if (group) { const g = group; group = null; pickGroup(groups.find((x) => x.id === g.id) || groups[1]); } } });

  let loaded = false, loading = null;
  async function load() {
    if (loaded) return true;
    if (!src) { root.appendChild(emptyState('Aucune playlist.', 'Ajouter une playlist', () => app.go('addsource', { fromSettings: true }))); return false; }
    if (!loading) {
      const wait = emptyState('Chargement des chaînes…'); root.appendChild(wait);
      cat.on((ev) => { if (ev.type === 'progress') wait.firstChild.textContent = 'Chargement des chaînes… ' + ev.count; });
      loading = cat.loadLive().then(() => { wait.remove(); return true; }, (e) => { wait.remove(); root.appendChild(emptyState(e.message || 'Chargement impossible.', 'Réessayer', () => { root.lastChild.remove(); loading = null; load().then((ok) => ok && enterLists()); })); return false; });
    }
    const ok = await loading; if (!ok) return false;
    loaded = true; buildGroups(); warmEpg(src, cat.live.channels);
    // Ouverture sur le bouquet de la dernière chaîne regardée, chaîne sélectionnée.
    const last = lastChannel(src.id); const lc = last && cat.byKey[last];
    const favCount = groups[0].count;
    pickGroup(lc ? (groups.find((g) => g.id === lc.g) || groups[1]) : (favCount ? groups[0] : groups[1]));
    if (lc) { const i = channels.findIndex((c) => c.k === lc.k); if (i >= 0) chList.select(i, false); }
    return true;
  }
  function enterLists(fromReturn) {
    if (!loaded) return;
    // Retour du plein écran : la chaîne regardée (peut-être après zapping) reste sélectionnée et l'aperçu continue.
    if (now.kind === 'live' && now.ch && now.src && now.src.id === src.id) {
      let i = channels.findIndex((c) => c.k === now.ch.k);
      if (i < 0) { pickGroup(groups.find((g) => g.id === now.ch.g) || groups[1]); i = channels.findIndex((c) => c.k === now.ch.k); }
      if (i >= 0) chList.select(i, false);
      player.setRect(rect()); spin.classList.add('hidden'); pvLive.style.display = player.cur ? '' : 'none';
      chList.refreshAll();
    }
    if (fromReturn !== 'menu') chList.enter();
  }

  return {
    el: root,
    async enter(how) { const ok = await load(); if (ok) enterLists(how); else nav.enterZone(root); },
    leave() { clearTimeout(previewT); },
    /** Changement de rubrique : l'aperçu s'arrête (aucune connexion gardée ouverte inutilement). */
    hide() { clearTimeout(previewT); if (now.kind === 'live') stopPlayback(); },
    destroy() { offs.forEach((f) => f()); if (clk.__stop) clk.__stop(); },
    key(a, k) {
      if (!loaded) return false;
      const inCh = nav.cur && chList.el.contains(nav.cur);
      if (a === 'YELLOW' || (a === 'PLAY' && inCh)) { if (inCh && focusedCh) { const on = toggleFav(src.id, focusedCh); app.toast(on ? 'Ajoutée aux favoris.' : 'Retirée des favoris.', 1600); chList.refreshItem(chList.sel); const fg = groups[0]; fg.count = favorites(src.id, 'live').length; gList.refreshAll(); } return true; }
      if (a === 'CH_UP' || a === 'CH_DOWN') { if (inCh) chList.page(a === 'CH_UP' ? -1 : 1); else gList.page(a === 'CH_UP' ? -1 : 1); return true; }
      if (a === 'GUIDE' || a === 'BLUE') { app.go('guide', { src, channels: channels.length ? channels : cat.channelsOf('*'), index: Math.max(0, chList.sel) }); return true; }
      if (a === 'DIGIT') { jumpDigits(k.digit); return true; }
      if (a === 'RIGHT' && inCh) return true; // rien à droite de la liste : l'aperçu ne prend pas le focus
      return false;
    },
  };

  // Accès direct par numéro : « 1 », « 12 », « 125 » (validation après 1 s sans nouveau chiffre).
  function jumpDigits(d) {
    jumpDigits.buf = (jumpDigits.buf || '') + d; clearTimeout(jumpDigits.t);
    app.toast(jumpDigits.buf, 1100);
    jumpDigits.t = setTimeout(() => {
      const n = parseInt(jumpDigits.buf, 10); jumpDigits.buf = '';
      const all = cat.channelsOf('*'); const c = all.find((x) => x.num === n);
      if (!c) { app.toast('Chaîne introuvable.'); return; }
      if (!group || group.id !== '*') pickGroup(groups[1]);
      chList.select(channels.findIndex((x) => x.k === c.k), true);
    }, 1000);
  }
}
