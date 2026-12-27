import qrcode from 'qrcode-generator';
import { el, clear, fmtTime } from '../../core/util.js';
import { app, registerScreen } from '../app.js';
import { nav, VirtualGrid } from '../nav.js';
import { icon } from '../icons.js';
import { brand, channelRow, hints, settingRow, button, pageTitle, setBg, shead, clock, clog, logoTopLeft } from '../components.js';
import { prefs } from '../../core/storage.js';
import { player } from '../../player/index.js';
import { receiverFavs, setReceiverFavs, lastChannel, isFav, toggleFav } from '../../data/library.js';
import { hasPin, closeAdminSession } from '../../core/security.js';
import { exitApp } from '../../platform/index.js';
import { LiveView, ChannelPanel } from '../live-overlay.js';
import { playChannel, stopPlayback, now } from '../playback.js';
import { requireAdmin, definePin } from '../panes/settings.js';
import { programmes, warmEpg } from '../../data/media.js';
import { expiryTexts, refreshLicense, isExpired } from '../../data/license.js';
import { platformInfo } from '../../data/remote.js';
import { displayId } from '../../core/device.js';
// Mode Récepteur : la dernière chaîne en plein écran dès l'ouverture, zapping haut/bas, numéros,
// OK = liste des chaînes du récepteur, Gauche = administration (confirmation puis PIN), Retour = quitter
// (protégé par PIN si demandé). Mêmes règles que la version Android 4.0.

async function channelsFor(src) {
  const cat = app.catalog(src); await cat.loadLive();
  const keys = receiverFavs(src.id);
  const all = cat.live ? cat.live.channels : [];
  const list = keys.length ? keys.map((k) => cat.byKey[k]).filter(Boolean) : all;
  return { list: list.length ? list : all, all };
}

registerScreen('receiver', () => {
  if (isExpired()) { setTimeout(() => app.reset('expired'), 0); return { el: el('div', { class: 'screen' }) }; }
  const root = el('div', { class: 'screen see-through receiver' });
  document.body.classList.add('transparent');
  let lv = null, all = [];
  const src = app.source;
  async function start() {
    if (!src) return app.reset('welcome');
    let r; try { r = await channelsFor(src); } catch (e) { root.appendChild(el('div', { class: 'state', text: (e.message || 'Playlist injoignable.') + ' Appuyez sur OK pour réessayer.' })); root.__retry = true; return; }
    all = r.all; const list = r.list;
    const last = lastChannel(src.id); let idx = Math.max(0, list.findIndex((c) => c.k === last));
    lv = new LiveView(root, src, list, idx, { card: true });
    player.setRect(null);
    playChannel(src, list[idx]);
    warmEpg(src, list);
  }
  start();
  function openPanel() {
    if (!lv) return;
    const n = receiverFavs(src.id).length;
    new ChannelPanel(lv, { title: 'Mes chaînes', sub: n ? n + ' favorites' : lv.list.length + ' chaînes', lock: admin });
  }
  async function admin() {
    // Maquette « Sortie protégée » : Continuer la TV a le focus, l'accès administrateur demande le PIN.
    const go = await app.confirm('Quitter le mode Récepteur ?', 'L’accès est réservé à l’administrateur.', 'Accès administrateur', { cancel: 'Continuer la TV', center: true, lock: true, okIc: 'lock' });
    if (!go) return;
    if (!(await requireAdmin('Saisissez le PIN administrateur pour ouvrir l’administration.'))) return;
    const c = await app.choose('Administration', [
      { id: 'channels', label: 'Choisir les chaînes du récepteur' },
      { id: 'setup', label: 'Réglages du récepteur' },
      { id: 'settings', label: 'Playlists et réglages généraux' },
      { id: 'mode', label: 'Changer de mode d’affichage' },
    ]);
    if (c === 'channels') app.go('recvChannels');
    else if (c === 'setup') app.go('receiverSetup', {});
    else if (c === 'settings') app.go('pane', { rubric: 'settings' });
    else if (c === 'mode') app.go('mode', { change: true });
  }
  async function quit() {
    if (prefs.get('recvProtect', false) && hasPin()) { if (!(await requireAdmin('Le PIN est demandé pour quitter le récepteur.'))) return; closeAdminSession(); }
    else if (!(await app.confirm('Quitter TVPlayer One ?', 'La télévision s’arrête.', 'Quitter', { cancel: 'Continuer la TV', center: true }))) return;
    exitApp();
  }
  return {
    el: root,
    async enter(back) {
      document.body.classList.add('transparent'); player.setRect(null);
      if (back && lv && src) { const r = await channelsFor(src).catch(() => null); if (r) { const cur = lv.ch; lv.list = r.list; all = r.all; const i = cur ? r.list.findIndex((c) => c.k === cur.k) : -1; lv.index = i >= 0 ? i : 0; if (i < 0) lv.go(); } }
      if (back && (!player.cur || !now.ch) && lv) lv.go();
    },
    destroy() { if (lv) lv.destroy(); document.body.classList.remove('transparent'); stopPlayback(); },
    visibility(v) { if (v && lv && !player.cur) lv.go(); },
    key(a, k) {
      if (lv && lv.panel) return lv.panel.key(a, k, all);
      if (!lv) { if (a === 'OK' && root.__retry) { clear(root); root.__retry = false; start(); return true; } if (a === 'BACK') { quit(); return true; } return a !== 'EXIT' ? true : false; }
      if (a === 'UP' || a === 'CH_UP') { lv.zap(1); return true; }
      if (a === 'DOWN' || a === 'CH_DOWN') { lv.zap(-1); return true; }
      if (a === 'OK') { if (lv.msg && !lv.msg.classList.contains('hidden')) { lv.retry(); return true; } openPanel(); return true; }
      if (a === 'LEFT') { admin(); return true; }
      if (a === 'RIGHT') return true;
      if (a === 'INFO') { lv.drawBanner(); return true; }
      if (a === 'DIGIT') { lv.digit(k.digit, all); return true; }
      if (a === 'YELLOW') { const on = toggleFav(src.id, lv.ch); app.toast(on ? 'Ajoutée aux favoris.' : 'Retirée des favoris.', 1500); return true; }
      if (a === 'BACK' || a === 'EXIT') { quit(); return true; }
      return true;
    },
  };
});

/** Choix des chaînes du récepteur (ordre de la playlist conservé). */
registerScreen('recvChannels', () => {
  const root = el('div', { class: 'screen' });
  root.appendChild(shead('Chaînes du récepteur', '', () => app.back()));
  const info = el('div', { class: 'small sec', style: { position: 'absolute', left: '24px', top: '62px' } }); root.appendChild(info);
  const box = el('div', { style: { position: 'absolute', left: '24px', right: '24px', top: '88px', bottom: '48px' } }); root.appendChild(box);
  root.appendChild(hints([['OK', 'ajouter ou retirer'], ['YELLOW', 'tout retirer'], ['back', 'enregistrer et revenir']]));
  const src = app.source; let sel = new Set(receiverFavs(src.id)); let grid = null; let list = [];
  const draw = () => { info.textContent = sel.size ? sel.size + ' chaîne(s) choisie(s). Le récepteur ne montre que celles-ci.' : 'Aucune chaîne choisie : le récepteur montre toute la playlist.'; };
  async function build() {
    const cat = app.catalog(src); await cat.loadLive(); list = cat.live ? cat.live.channels : [];
    grid = new VirtualGrid({ zone: 'rc', cols: 2, rowH: 38, gap: 5, key: (c) => c.k,
      render: (c) => { const n = channelRow(c); if (sel.has(c.k)) n.insertAdjacentHTML('beforeend', icon('check')); return n; },
      onOk: (c, i) => { if (sel.has(c.k)) sel.delete(c.k); else sel.add(c.k); grid.refreshItem(grid.sel); draw(); } });
    box.appendChild(grid.el); grid.setItems(list); grid.enter(); draw();
  }
  build();
  const save = () => setReceiverFavs(src.id, list.filter((c) => sel.has(c.k)).map((c) => c.k));
  return {
    el: root,
    leave: save, destroy: save,
    key(a) { if (a === 'YELLOW') { sel = new Set(); grid.refreshAll(); draw(); return true; } if (a === 'CH_UP' || a === 'CH_DOWN') { grid.page(a === 'CH_UP' ? -1 : 1); return true; } return false; },
  };
});

/** Préparation du mode Récepteur en quatre blocs. */
registerScreen('receiverSetup', (p) => {
  const root = el('div', { class: 'screen' });
  root.appendChild(shead('Préparer le mode Récepteur', '', () => app.back()));
  const list = el('div', { class: 'setlist', 'data-zone': 'rs', 'data-scroll': 'y', 'data-pad': '40' }); root.appendChild(list);
  function build() {
    clear(list);
    list.appendChild(el('div', { class: 'section-t', text: '1. Démarrage' }));
    list.appendChild(settingRow({ ic: 'play', title: 'Reprendre la dernière chaîne à l’ouverture', sub: 'Toujours actif en mode Récepteur', value: 'Oui', on: true, onOk: () => {} }));
    list.appendChild(settingRow({ ic: 'power', title: 'Ouvrir TVPlayer One à l’allumage du téléviseur', sub: 'Samsung et LG ne permettent pas à une application du store de s’ouvrir seule. Astuce : sur la plupart des modèles, le téléviseur rouvre la dernière application utilisée.', value: 'Non disponible', onOk: () => {} }));
    list.appendChild(el('div', { class: 'section-t', text: '2. Mes chaînes' }));
    const n = receiverFavs(app.source ? app.source.id : '').length;
    list.appendChild(settingRow({ ic: 'tv', title: 'Chaînes du récepteur', sub: n ? n + ' chaîne(s) choisie(s)' : 'Toute la playlist', onOk: () => app.go('recvChannels') }));
    list.appendChild(el('div', { class: 'section-t', text: '3. Télécommande' }));
    list.appendChild(settingRow({ ic: 'remote', title: 'Haut / Bas ou P+ / P- : chaîne suivante ou précédente', sub: 'Chiffres : accès direct au numéro · OK : liste des chaînes · Gauche : administration · Retour : quitter', chevron: false, onOk: () => {} }));
    list.appendChild(el('div', { class: 'section-t', text: '4. Protection et sortie' }));
    list.appendChild(settingRow({ ic: 'lock', title: 'PIN administrateur', sub: hasPin() ? 'Défini' : 'Aucun PIN : l’administration reste ouverte à tous', value: hasPin() ? 'Défini' : 'Définir', on: hasPin(), onOk: async () => { if (!hasPin()) await definePin(); build(); nav.enterZone(list); } }));
    list.appendChild(settingRow({ ic: 'lock', title: 'Demander le PIN pour quitter', sub: hasPin() ? 'Empêche de sortir du récepteur sans le PIN' : 'Définissez d’abord un PIN', value: prefs.get('recvProtect', false) && hasPin() ? 'Oui' : 'Non', on: prefs.get('recvProtect', false) && hasPin(), onOk: async () => { if (!hasPin()) { app.toast('Définissez d’abord un PIN.'); return; } if (!(await requireAdmin())) return; prefs.set('recvProtect', !prefs.get('recvProtect', false)); build(); nav.enterZone(list); } }));
    const fin = el('div', { 'data-zone': 'fin', style: { padding: '14px 0' } });
    fin.appendChild(button(p.first ? 'Lancer le récepteur' : 'Terminé', () => { prefs.set('receiverReady', true); if (p.first) app.reset('receiver'); else app.back(); }, { primary: true, ic: 'play' }));
    list.appendChild(fin);
  }
  build();
  return { el: root, enter(back, last) { build(); if (last && root.contains(last)) nav.focus(last); else nav.enterZone(list); } };
});

/** Guide des programmes (maquette « Guide TV ») : chaînes à gauche, programmes sur 2 heures,
 *  trait rouge à l'heure actuelle, programme en cours en bleu sur la ligne choisie. */
registerScreen('guide', (p) => {
  const root = el('div', { class: 'screen guide-screen' });
  const d = new Date(); const day = ['Dimanche', 'Lundi', 'Mardi', 'Mercredi', 'Jeudi', 'Vendredi', 'Samedi'][d.getDay()] + ' ' + d.getDate() + ' ' + ['janvier', 'février', 'mars', 'avril', 'mai', 'juin', 'juillet', 'août', 'septembre', 'octobre', 'novembre', 'décembre'][d.getMonth()];
  root.appendChild(shead('Guide TV', day, () => app.back()));
  root.appendChild(clock());
  const WIN = 2 * 3600e3, W = 735, PX = W / WIN; const start = Math.floor(Date.now() / 1800e3) * 1800e3;
  const hours = el('div', { class: 'ghours' }); for (let t = start; t < start + WIN; t += 1800e3) { const s = el('span', { text: fmtTime(t) }); s.style.left = ((t - start) * PX) + 'px'; hours.appendChild(s); } root.appendChild(hours);
  const line = el('div', { class: 'gline' }); line.style.left = (203 + (Date.now() - start) * PX) + 'px'; root.appendChild(line);
  const src = p.src; const chans = p.channels || [];
  const grid = new VirtualGrid({ zone: 'guide', rowH: 54, gap: 6, key: (c) => c.k,
    render: (c) => {
      const r = el('div', { class: 'grow' });
      const h = el('div', { class: 'gch' }); h.appendChild(clog(c, 'lg2')); h.appendChild(el('span', { text: (c.num != null ? c.num + '  ' : '') + c.n })); r.appendChild(h);
      const pr = el('div', { class: 'gprogs' }); r.appendChild(pr); fill(pr, c); return r;
    },
    onOk: (c) => { playChannel(src, c); app.replace('player', { kind: 'live', src, list: chans, index: chans.indexOf(c), title: 'Guide TV' }); } });
  async function fill(box, c) {
    const list = await programmes(src, c); if (!box.isConnected && !list) return;
    clear(box); const vis = (list || []).filter((x) => x.end > start && x.start < start + WIN);
    if (!vis.length) { box.appendChild(el('div', { class: 'gp empty', text: 'Programme non communiqué' })); return; }
    vis.forEach((x) => {
      const a = Math.max(x.start, start), b = Math.min(x.end, start + WIN);
      const g = el('div', { class: 'gp' + (x.start <= Date.now() && x.end > Date.now() ? ' now' : '') });
      g.appendChild(el('b', { text: x.title || '' })); g.appendChild(el('span', { text: Math.round((x.end - x.start) / 60e3) + ' min' }));
      g.style.left = ((a - start) * PX) + 'px'; g.style.width = Math.max(2, (b - a) * PX - 6) + 'px'; box.appendChild(g);
    });
  }
  const box = el('div', { class: 'gbox' }); box.appendChild(grid.el); root.appendChild(box);
  root.appendChild(hints([['▲ ▼', 'Chaînes'], ['OK', 'Regarder'], ['back', 'Retour']]));
  warmEpg(src, chans);
  return {
    el: root,
    enter() { grid.setItems(chans); grid.select(Math.max(0, p.index || 0), true); },
    key(a) { if (a === 'CH_UP' || a === 'CH_DOWN') { grid.page(a === 'CH_UP' ? -1 : 1); return true; } return false; },
  };
});

/** Licence expirée (variante sous licence uniquement) : navigation et lecture bloquées, données conservées. */
if (__LICENSED__) registerScreen('expired', () => {
  const root = el('div', { class: 'screen expired' });
  stopPlayback();
  root.appendChild(logoTopLeft());
  // Maquette « Licence expirée » : textes et coordonnées réglés depuis le portail, éléments d'affichage seulement.
  const box = el('div', { class: 'lic glass' }); root.appendChild(box);
  let busy = false;
  function draw() {
    const t = expiryTexts(); clear(box);
    box.dir = t.rtl ? 'rtl' : 'ltr'; root.dir = box.dir;
    box.appendChild(el('div', { class: 'lockb', html: icon('lock') }));
    box.appendChild(el('h1', { text: t.title })); box.appendChild(el('p', { text: t.message }));
    const c = t.contact; const ct = c ? [c.phone, c.email, c.hours].filter(Boolean).join(' · ') : '';
    const acts = el('div', { class: 'actions', 'data-zone': 'ex' });
    acts.appendChild(button(t.check, check, { primary: true, ic: 'check' }));
    if (ct) acts.appendChild(button(t.support, () => app.ask(t.support, ct, [{ id: 'ok', label: 'OK', primary: true, default: true }], { cls: 'center' }), { ic: 'msg' }));
    box.appendChild(acts);
    if (t.url) {
      // Lien autorisé (https, *.laplateforme.ma) montré en QR code à scanner avec le téléphone, avec l'adresse en clair.
      const qr = el('div', { class: 'qr small' }); box.appendChild(qr);
      { const q = qrcode(0, 'M'); q.addData(t.url); q.make(); qr.innerHTML = q.createSvgTag({ cellSize: 3, margin: 2, scalable: true }); }
      box.appendChild(el('div', { class: 'foot', text: t.link + ' : ' + t.url.replace(/^https:\/\//, '') }));
    }
    box.appendChild(el('div', { class: 'foot', text: 'Identifiant de l’appareil : ' + displayId() }));
    nav.enterZone(acts);
  }
  async function check() {
    if (busy) return; busy = true; app.toast('Vérification en cours…', 1500);
    try { await refreshLicense(platformInfo(app.info, app.caps)); } catch (e) { /* hors ligne : écran conservé */ }
    busy = false;
    if (!isExpired()) { app.toast('Licence active. Bon visionnage !'); app.route(); } else { draw(); app.toast('La licence est toujours expirée.', 2500); }
  }
  draw();
  if (__LICENSED__) refreshLicense(platformInfo(app.info, app.caps)).then(() => { if (!isExpired()) app.route(); else draw(); }).catch(() => {});
  return { el: root, enter() { draw(); }, key(a) { if (a === 'BACK') { app.askExit(); return true; } return false; } };
});
