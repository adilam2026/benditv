import { el, clear, debounce, fmtTime } from '../../core/util.js';
import { app } from '../app.js';
import { nav, VirtualGrid } from '../nav.js';
import { shead, clock, gbtn, channelRow, hints, clog, emptyState, pill, progressBar, ptabs } from '../components.js';
import { qualityBadges } from '../../player/diag.js';
import { caps } from '../../player/uq.js';
import { favorites, isFav, toggleFav, lastChannel, history } from '../../data/library.js';
import { catMenu, sameCat } from '../catmenu.js';
import { nowNextOf, warmEpg } from '../../data/media.js';
import { player } from '../../player/index.js';
import { playChannel, now, stopPlayback } from '../playback.js';
// Direct (maquette 02) : bouquets, chaînes, aperçu avec le programme en cours et le suivant.
// Volet gauche compact (29 décembre, après la recette) : recherche, bouquets épinglés, séparateur, autres bouquets.
// Toutes les chaînes, Mes favoris et Vues récemment sont des onglets de l'en-tête.
// L'aperçu et le plein écran partagent le même flux : une seule connexion au fournisseur.

const PREVIEW_DELAY = 1000; // l'aperçu démarre quand le focus reste une seconde sur une chaîne

export function livePane(ctx) {
  const root = el('div', { class: 'pane' });
  const head = shead('TV en direct', '', ctx.full ? () => ctx.toMenu() : null); root.appendChild(head);
  const tabs = ptabs('livetabs', (t) => tabOk(t)); head.insertBefore(tabs, head.__sub);
  const clk = clock([gbtn('search', () => ctx.open('search'))]); root.appendChild(clk);
  const cols = el('div', { class: 'cols live' }); root.appendChild(cols);
  const c1 = el('div', { class: 'col c-groups' });
  const c2 = el('div', { class: 'col c-channels' });
  const c3 = el('div', { class: 'col preview' });
  cols.appendChild(c1); cols.appendChild(c2); cols.appendChild(c3);
  const chHead = el('div', { class: 'col-h', html: '<b>Chaînes</b><span></span>' }); c2.appendChild(chHead);
  const hintBar = el('div'); root.appendChild(hintBar);

  const src = app.source; const cat = app.catalog(src);
  let groups = [], group = null, channels = [], focusedCh = null, previewT = 0, epgToken = 0;

  let recent = [];
  const menu = catMenu({ kind: 'live', src, zone: 'groups', rowH: 27, gap: 2, host: cols, kbdCls: 'lv-kbd',
    server: () => groups, onTop: () => tabs.focusActive(), onMove: () => { hintZone = ''; hook(nav.cur); }, countOf: (g) => countOf(g), isSel: (g) => sameCat(group, g),
    onFocus: (g) => pickGroupSoon(g), onOpen: (g) => { pickGroup(g); chList.enter(); },
    onSearch: (on) => { root.classList.toggle('searching', on); if (on) menu.kbd.style.left = c2.offsetLeft + 'px'; }, afterClose: () => menu.toSel(group, true) });
  const gList = menu.list; c1.appendChild(menu.col);
  const chList = new VirtualGrid({ zone: 'channels', rowH: 32, gap: 3, pad: 3, key: (c) => c.k,
    render: (c) => channelRow(c, { fav: isFav(src.id, c.k), playing: now.ch && now.ch.k === c.k && now.src && now.src.id === src.id }),
    onFocus: (c) => focusChannel(c), onOk: (c) => watch(c) });
  c2.appendChild(chList.el);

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
  let smartL = [];
  function shortcuts() {
    const fav = favorites(src.id, 'live').filter((f) => cat.byKey[f.k]);
    const seen = {}; recent = [];
    history(src.id, 'live').forEach((h) => { const c = cat.byKey[h.k]; if (c && !seen[c.k]) { seen[c.k] = 1; recent.push(c); } });
    const out = [{ id: '*', name: 'Toutes les chaînes', smart: true, count: cat.live.channels.length }];
    out.push({ id: 'fav', name: 'Mes favoris', smart: true, count: fav.length });
    if (recent.length) out.push({ id: '@recent', name: 'Vues récemment', smart: true, count: recent.length });
    smartL = out; return out;
  }
  /** Onglets : Bouquets, puis les raccourcis avec leur nombre ; l'onglet du choix en cours est teinté. */
  function drawTabs() { if (!cat.live) return; tabs.draw([{ id: '@cats', name: 'Bouquets' }].concat(shortcuts()), group && group.smart ? group.id : '@cats'); }
  function tabOk(t) {
    if (t.id === '@cats') { menu.toSel(group && !group.smart ? group : null, true); return; }
    const g = smartL.find((x) => x.id === t.id) || t; pickGroup(g, true); if (channels.length) chList.enter();
  }
  function countOf(g) {
    if (!g.smart) return g.count;
    if (g.id === 'fav') return favorites(src.id, 'live').filter((f) => cat.byKey[f.k]).length;
    if (g.id === '@recent') return recent.length;
    return g.count;
  }
  const ALL = () => smartL.find((g) => g.id === '*') || { id: '*', name: 'Toutes les chaînes', smart: true };
  function pickGroup(g, force) {
    if (sameCat(group, g) && channels.length && !force) return;
    group = g; gList.refreshAll(); drawTabs();
    channels = g.smart && g.id === 'fav' ? favorites(src.id, 'live').map((f) => cat.byKey[f.k]).filter(Boolean) : g.smart && g.id === '@recent' ? recent.slice() : cat.channelsOf(g.smart ? '*' : g.id);
    chHead.firstChild.textContent = g.name; chHead.lastChild.textContent = String(channels.length);
    chList.setItems(channels);
    if (!channels.length) { clear(info); info.appendChild(el('div', { class: 'epg glass none', text: g.smart && g.id === 'fav' ? 'Aucun favori pour le moment. Appuyez sur la touche jaune sur une chaîne pour l’ajouter.' : 'Ce bouquet est vide.' })); }
  }
  function buildGroups() { groups = cat.live.groups; shortcuts(); menu.redraw(true); drawTabs(); }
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
  cat.on((ev) => { if (ev.type === 'refresh-done' && cat.live && root.isConnected) { buildGroups(); if (group) { const g = group; group = null; pickGroup(g.smart ? (smartL.find((x) => x.id === g.id) || ALL()) : (groups.find((x) => sameCat(x, g)) || ALL())); } } });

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
    const favG = smartL.find((g) => g.id === 'fav');
    pickGroup(lc ? (groups.find((g) => g.id === lc.g) || ALL()) : (favG && countOf(favG) ? favG : ALL()));
    if (lc) { const i = channels.findIndex((c) => c.k === lc.k); if (i >= 0) chList.select(i, false); }
    menu.toSel(group, false);
    return true;
  }
  function enterLists(fromReturn) {
    if (!loaded) return;
    // Retour du plein écran : la chaîne regardée (peut-être après zapping) reste sélectionnée et l'aperçu continue.
    if (now.kind === 'live' && now.ch && now.src && now.src.id === src.id) {
      let i = channels.findIndex((c) => c.k === now.ch.k);
      if (i < 0) { pickGroup(groups.find((g) => g.id === now.ch.g) || ALL()); menu.toSel(group, false); i = channels.findIndex((c) => c.k === now.ch.k); }
      if (i >= 0) chList.select(i, false);
      player.setRect(rect()); spin.classList.add('hidden'); drawPills(!!player.cur);
      chList.refreshAll();
    }
    if (takePending()) return;
    if (fromReturn !== 'menu') chList.enter();
  }
  /** Bouquet demandé depuis l'Accueil ou Favoris : ses chaînes s'ouvrent directement. */
  function takePending() {
    const p = app.pendingGroup; if (!p || !src || p.src !== src.id) return false;
    app.pendingGroup = null;
    if (p.menu) { // « Choisir mes bouquets » : focus sur le premier bouquet du serveur, pour épingler tout de suite.
      const rs = menu.rows(); const i = rs.findIndex((r) => !r.info && !r.pin);
      if (i < 0) return false; menu.list.select(i, true); return true;
    }
    const g = groups.find((x) => String(x.id) === String(p.id)); if (!g) return false;
    pickGroup(g); menu.toSel(g, false); chList.select(0, false); chList.enter(); return true;
  }
  let hintZone = '';
  function setHints(zone) {
    if (zone === hintZone) return; hintZone = zone; clear(hintBar);
    hintBar.appendChild(hints(zone === 'cats' ? [['OK', 'Ouvrir'], ['OK long', 'Épingler, déplacer'], ['▶', 'Chaînes'], ['back', ctx.full ? 'Retour' : 'Menu']]
      : zone === 'move' ? [['▲ ▼', 'Déplacer'], ['OK', 'Poser ici'], ['back', 'Annuler']]
        : zone === 'tabs' ? [['◀ ▶', 'Onglets'], ['OK', 'Afficher'], ['▼', 'Liste']]
          : zone === 'kbd' ? [['OK', 'Saisir'], ['◀', 'Bouquets trouvés'], ['back', 'Fermer la recherche']]
        : [['OK', 'Regarder'], ['▲ ▼', 'Chaînes'], ['Jaune', 'Favori'], ['Guide', 'Guide TV'], ['back', ctx.full ? 'Retour' : 'Menu']]));
  }
  const hook = (n) => { if (root.contains(n)) setHints(menu.moving() ? 'move' : menu.inKbd(n) ? 'kbd' : tabs.has(n) ? 'tabs' : menu.has(n) ? 'cats' : 'ch'); };
  nav.hooks.push(hook); setHints('ch');

  return {
    el: root,
    async enter(how) { const ok = await load(); if (ok) enterLists(how); else nav.enterZone(root); },
    leave() { clearTimeout(previewT); },
    /** Changement de rubrique : l'aperçu s'arrête (aucune connexion gardée ouverte inutilement). */
    hide() { clearTimeout(previewT); if (now.kind === 'live') stopPlayback(); },
    destroy() { offs.forEach((f) => f()); if (clk.__stop) clk.__stop(); const i = nav.hooks.indexOf(hook); if (i >= 0) nav.hooks.splice(i, 1); },
    key(a, k) {
      if (!loaded) return false;
      const inCh = nav.cur && chList.el.contains(nav.cur);
      if (tabs.has(nav.cur)) {
        if (a === 'DOWN') { if (group && !group.smart) menu.toSel(group, true); else if (channels.length) chList.enter(); else menu.toSel(null, true); return true; }
        if (a === 'UP') return true;
        if (a === 'LEFT' && nav.cur === tabs.firstChild) { if (!ctx.full) ctx.toMenu(); return true; }
        if (a === 'RIGHT' && nav.cur === tabs.lastChild) return true;
        if (a === 'BACK') { menu.toSel(group && !group.smart ? group : null, true); return true; }
        return false;
      }
      if (!inCh && menu.key(a, k)) return true;
      if (menu.inKbd(nav.cur)) return false;
      if (!inCh && menu.has(nav.cur)) {
        if (a === 'RIGHT') { const g = gList.items[gList.sel]; if (nav.cur === menu.qbox) { if (menu.searching()) nav.focus(menu.kbd.firstChild); return true; } if (g && !g.info) { if (menu.searching()) menu.closeSearch(true); pickGroup(g); chList.enter(); } return true; }
        if (a === 'GUIDE' || a === 'BLUE') { app.go('guide', { src, channels: channels.length ? channels : cat.channelsOf('*'), index: 0 }); return true; }
        return false;
      }
      if (a === 'YELLOW' || (a === 'PLAY' && inCh)) { if (inCh && focusedCh) { const on = toggleFav(src.id, focusedCh); app.toast(on ? 'Ajoutée aux favoris.' : 'Retirée des favoris.', 1600); chList.refreshItem(chList.sel); drawTabs(); } return true; }
      if (a === 'CH_UP' || a === 'CH_DOWN') { if (inCh) chList.page(a === 'CH_UP' ? -1 : 1); else gList.page(a === 'CH_UP' ? -1 : 1); return true; }
      if (a === 'GUIDE' || a === 'BLUE') { app.go('guide', { src, channels: channels.length ? channels : cat.channelsOf('*'), index: Math.max(0, chList.sel) }); return true; }
      if (a === 'DIGIT') { jumpDigits(k.digit); return true; }
      if (a === 'LEFT' && inCh) { menu.toSel(group, true); return true; }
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
      if (!group || !(group.smart && group.id === '*')) { pickGroup(ALL()); menu.toSel(group, false); }
      chList.select(channels.findIndex((x) => x.k === c.k), true);
    }, 1000);
  }
}
