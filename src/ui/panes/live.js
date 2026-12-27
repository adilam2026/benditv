import { el, clear, debounce, fmtTime } from '../../core/util.js';
import { app } from '../app.js';
import { nav, VirtualGrid } from '../nav.js';
import { shead, clock, gbtn, channelRow, listRow, hints, clog, emptyState, pill, progressBar } from '../components.js';
import { qualityBadges } from '../../player/diag.js';
import { caps } from '../../player/uq.js';
import { favorites, isFav, toggleFav, lastChannel } from '../../data/library.js';
import { nowNextOf, warmEpg } from '../../data/media.js';
import { player } from '../../player/index.js';
import { playChannel, now, stopPlayback } from '../playback.js';
// TV en direct (maquette 02) : bouquets, chaînes, aperçu avec le programme en cours et le suivant.
// L'aperçu et le plein écran partagent le même flux : une seule connexion au fournisseur.

const PREVIEW_DELAY = 1000; // l'aperçu démarre quand le focus reste une seconde sur une chaîne

export function livePane(ctx) {
  const root = el('div', { class: 'pane' });
  root.appendChild(shead('TV en direct', '', ctx.full ? () => ctx.toMenu() : null));
  const clk = clock([gbtn('search', () => ctx.open('search'))]); root.appendChild(clk);
  const cols = el('div', { class: 'cols live' }); root.appendChild(cols);
  const c1 = el('div', { class: 'col c-groups' });
  const c2 = el('div', { class: 'col c-channels' });
  const c3 = el('div', { class: 'col preview' });
  cols.appendChild(c1); cols.appendChild(c2); cols.appendChild(c3);
  c1.appendChild(el('div', { class: 'col-h', html: '<b>Bouquets</b>' }));
  const chHead = el('div', { class: 'col-h', html: '<b>Chaînes</b><span></span>' }); c2.appendChild(chHead);
  root.appendChild(hints([['OK', 'Regarder'], ['▲ ▼', 'Chaînes'], ['Jaune', 'Favori'], ['Guide', 'Guide TV'], ['back', ctx.full ? 'Retour' : 'Menu']]));

  const src = app.source; const cat = app.catalog(src);
  let groups = [], group = null, channels = [], focusedCh = null, previewT = 0, epgToken = 0;

  const gList = new VirtualGrid({ zone: 'groups', rowH: 30, gap: 3, pad: 3, render: (g) => listRow(g.name, g.count, { sel: group && g.id === group.id, ic: g.id === 'fav' ? 'heart' : null }),
    key: (g) => g.id, onFocus: (g) => pickGroupSoon(g), onOk: (g) => { pickGroup(g); chList.enter(); } });
  const chList = new VirtualGrid({ zone: 'channels', rowH: 32, gap: 3, pad: 3, key: (c) => c.k,
    render: (c) => channelRow(c, { fav: isFav(src.id, c.k), playing: now.ch && now.ch.k === c.k && now.src && now.src.id === src.id }),
    onFocus: (c) => focusChannel(c), onOk: (c) => watch(c) });
  c1.appendChild(gList.el); c2.appendChild(chList.el);

  // Aperçu 16:9 (pastilles EN DIRECT + qualité mesurée), puis chaîne et programme dans un encart.
  const pv = el('div', { class: 'pv' }); const pvMsg = el('div', { class: 'msg' }); const pills = el('div', { class: 'pills' });
  const spin = el('div', { class: 'spinner hidden' });
  pv.appendChild(pvMsg); pv.appendChild(spin); pv.appendChild(pills);
  const pvBox = el('div', { class: 'pvbox' }); pvBox.appendChild(pv); c3.appendChild(pvBox);
  const info = el('div', { class: 'pinfo' }); c3.appendChild(info);
  function drawPills(on) {
    clear(pills); if (!on) return;
    pills.appendChild(pill('EN DIRECT', 'live'));
    qualityBadges(caps()).forEach((q) => pills.appendChild(pill(q, q === 'HDR' || q === '4K Native' ? 'gq' : 'q')));
  }

  const pickGroupSoon = debounce((g) => pickGroup(g), 220);
  function pickGroup(g) {
    if (group && g.id === group.id && channels.length) return;
    group = g; gList.refreshAll();
    channels = g.id === 'fav' ? favorites(src.id, 'live').map((f) => cat.byKey[f.k]).filter(Boolean) : cat.channelsOf(g.id === '*' ? '*' : g.id);
    chHead.firstChild.textContent = g.name; chHead.lastChild.textContent = String(channels.length);
    chList.setItems(channels);
    if (!channels.length) { clear(info); info.appendChild(el('div', { class: 'epg glass none', text: g.id === 'fav' ? 'Aucun favori pour le moment. Appuyez sur la touche jaune sur une chaîne pour l’ajouter.' : 'Ce bouquet est vide.' })); }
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
    const who = el('div', { class: 'who' }); who.appendChild(clog(c, 'xl'));
    const t = el('div'); t.appendChild(el('h2', { text: c.n }));
    const grp = groups.find((g) => g.id === c.g);
    t.appendChild(el('div', { class: 'small', text: [c.num != null ? 'Chaîne ' + c.num : '', grp ? grp.name : ''].filter(Boolean).join(' · ') }));
    who.appendChild(t); info.appendChild(who);
    const box = el('div', { class: 'epg glass' }); info.appendChild(box);
    if (!nn) { box.appendChild(el('div', { class: 'none', text: 'Programme en cours de chargement…' })); return; }
    if (nn.now) {
      const hd = el('div', { class: 'hd' }); hd.appendChild(el('span', { text: 'Maintenant' })); hd.appendChild(el('span', { text: fmtTime(nn.now.start) + ' – ' + fmtTime(nn.now.end) })); box.appendChild(hd);
      box.appendChild(el('div', { class: 'ttl', text: nn.now.title }));
      if (nn.now.desc) box.appendChild(el('div', { class: 'desc', text: nn.now.desc }));
      box.appendChild(progressBar((Date.now() - nn.now.start) / (nn.now.end - nn.now.start)));
    }
    if (nn.next) { const n = el('div', { class: 'nx' }); n.appendChild(el('span', { text: 'Suivant' })); n.appendChild(el('b', { text: fmtTime(nn.next.start) + ' · ' + nn.next.title })); box.appendChild(n); }
    if (!nn.now && !nn.next) box.appendChild(el('div', { class: 'none', text: 'Programme non communiqué par le fournisseur.' }));
  }
  function rect() { const r = pv.getBoundingClientRect(); return { x: r.left, y: r.top, w: r.width, h: r.height }; }
  function startPreview(c) {
    player.setRect(rect());
    if (playChannel(src, c)) { spin.classList.remove('hidden'); pvMsg.textContent = ''; drawPills(false); chList.refreshAll(); }
  }
  function watch(c) {
    clearTimeout(previewT);
    playChannel(src, c);
    const list = channels.slice(); const idx = list.findIndex((x) => x.k === c.k);
    app.go('player', { kind: 'live', src, list, index: idx < 0 ? 0 : idx, title: group ? group.name : 'Chaînes' });
  }

  const offs = [
    player.on('firstframe', () => { spin.classList.add('hidden'); drawPills(true); }),
    player.on('error', (e) => { spin.classList.add('hidden'); drawPills(false); pvMsg.textContent = (e && e.message) || 'Lecture impossible.'; }),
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
      player.setRect(rect()); spin.classList.add('hidden'); drawPills(!!player.cur);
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
