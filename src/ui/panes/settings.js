import qrcode from 'qrcode-generator';
import { el, clear, fmtDate, fr1 } from '../../core/util.js';
import { app, registerScreen } from '../app.js';
import { nav } from '../nav.js';
import { pageTitle, settingRow, hints, button, shead, clock } from '../components.js';
import { icon } from '../icons.js';
import { prefs } from '../../core/storage.js';
import { listSources, activeId, renameSource, removeSource, expiryOf, TYPE_LABEL, getSource } from '../../data/sources.js';
import { forgetClient } from '../../data/media.js';
import { clearHistory, receiverFavs } from '../../data/library.js';
import { hasPin, setPin, clearPin, checkPin, pinState, recoverWithCode, openAdminSession, adminSession } from '../../core/security.js';
import { displayId } from '../../core/device.js';
import { APP_VERSION, BUILD, PORTAL_ENABLED } from '../../core/config.js';
import { PLATFORM, PLATFORM_LABEL } from '../../platform/index.js';
import { diagLines, diag, qualityBadges, qualityName } from '../../player/diag.js';
import { caps } from '../../player/uq.js';
import { MODES } from '../screens/setup.js';
import { pairing } from '../../data/portal.js';
import { platformInfo } from '../../data/remote.js';
import { licenseState } from '../../data/license.js';
// Réglages (rubrique) et réglages avancés (écrans plein format) : playlists, mode, PIN, appareil,
// diagnostic vidéo, diagnostic du catalogue, à propos. Tout réglage sensible passe par le PIN s'il existe.

/** Demande le PIN administrateur s'il existe (session de 5 minutes ensuite). */
export async function requireAdmin(reason) {
  if (!hasPin() || adminSession()) return true;
  for (;;) {
    const st = pinState();
    if (st.lockedFor > 0) { app.toast('Trop d’essais. Nouvel essai possible dans ' + Math.ceil(st.lockedFor / 60) + ' min.', 3000); return false; }
    const v = await app.pinPad('Code administrateur', reason || 'Saisissez le PIN pour continuer.', { extra: [{ id: 'forgot', label: 'PIN oublié' }], note: 'Après 5 erreurs, un délai d’attente s’applique.' });
    if (v == null) return false;
    if (v.extra === 'forgot') { await forgotPin(); return false; }
    const r = checkPin(v);
    if (r.ok) { openAdminSession(); return true; }
    app.toast(r.lockedFor ? 'PIN incorrect. Saisie bloquée ' + Math.ceil(r.lockedFor / 60) + ' min.' : 'PIN incorrect. Essais restants avant blocage : ' + r.left + '.', 2500);
  }
}
async function forgotPin() {
  const how = await app.choose('PIN oublié', [
    { id: 'code', label: 'Saisir mon code de récupération' },
    ...(PORTAL_ENABLED ? [{ id: 'portal', label: 'Réinitialiser depuis mon espace sur le portail' }] : []),
  ]);
  if (how === 'portal') { await app.ask('Réinitialisation à distance', 'Connectez-vous à votre espace sur tvplayerone.laplateforme.ma, ouvrez cet appareil (identifiant ' + displayId() + ') et choisissez « Réinitialiser le PIN ». Le téléviseur applique la demande à sa prochaine connexion.', [{ id: 'ok', label: 'Compris', primary: true }]); return; }
  if (how !== 'code') return;
  const input = el('input', { class: 'input f', placeholder: 'XXXX-XXXX', maxlength: '9', autocomplete: 'off', spellcheck: 'false' });
  const v = await new Promise((resolve) => {
    const m = app.modal((box, mm) => {
      box.appendChild(el('h2', { text: 'Code de récupération' }));
      box.appendChild(el('p', { text: 'Le code de 8 caractères affiché lors de la création du PIN.' }));
      input.__ok = () => input.focus(); input.__done = () => mm.close(input.value); box.appendChild(input);
      const row = el('div', { class: 'actions' }); const ok = el('div', { class: 'btn primary f', text: 'Valider' }); ok.__ok = () => mm.close(input.value); row.appendChild(ok);
      const c = el('div', { class: 'btn f', text: 'Annuler' }); c.__ok = () => mm.close(null); row.appendChild(c); box.appendChild(row);
    });
    m.onClose = resolve;
  });
  if (!v) return;
  const r = recoverWithCode(v);
  app.toast(r.ok ? 'PIN supprimé. Vous pouvez en définir un nouveau dans Réglages.' : (r.lockedFor ? 'Trop d’essais, réessayez plus tard.' : 'Code incorrect.'), 3000);
}
export async function definePin() {
  const a = await app.pinPad('Nouveau PIN', '4 à 8 chiffres. Il protège les réglages et la sortie du mode Récepteur.');
  if (a == null) return false;
  const b = await app.pinPad('Confirmez le PIN', 'Saisissez à nouveau le même PIN.', { validate: (v) => (v === a ? null : 'Les deux PIN sont différents. Recommencez.') });
  if (b == null) return false;
  const code = setPin(a); openAdminSession();
  await app.ask('PIN enregistré', 'Notez ce code de récupération, il ne sera plus affiché : ' + code + '. Il permet d’effacer le PIN en cas d’oubli.', [{ id: 'ok', label: 'Je l’ai noté', primary: true }]);
  return true;
}

/** Réglages (maquette « Réglages ») : catégories à gauche, options de la catégorie à droite. */
const CATS = [['play', 'Lecture'], ['list', 'Playlists'], ['tv', 'Mode d’affichage'], ['child', 'Contrôle parental'], ['remote', 'Récepteur'], ['pulse', 'Diagnostic'], ['globe', 'Langue'], ['info', 'À propos']];
export function settingsPane(ctx) {
  const root = el('div', { class: 'pane setpane' });
  if (ctx.full) root.appendChild(shead('Réglages', '', () => app.back())); else root.appendChild(shead('Réglages'));
  root.appendChild(clock());
  const cats = el('div', { class: 'setcats', 'data-zone': 'scat' }); root.appendChild(cats);
  const panel = el('div', { class: 'setpanel' }); root.appendChild(panel);
  const h1 = el('h1'); panel.appendChild(h1);
  const list = el('div', { class: 'setlist', 'data-zone': 'set', 'data-scroll': 'y', 'data-pad': '40' }); panel.appendChild(list);
  root.appendChild(hints([['▲ ▼', 'Parcourir'], ['OK', 'Ouvrir'], ['back', 'Retour']]));
  let cur = 0;
  const items = CATS.map(([ic, t], i) => {
    const n = el('div', { class: 'item f noscale', html: icon(ic) }); n.appendChild(el('span', { text: t }));
    n.__focus = () => { if (cur !== i) { cur = i; build(); } };
    n.__ok = () => nav.enterZone(list);
    cats.appendChild(n); return n;
  });
  const row = (o) => list.appendChild(settingRow(o));
  const again = (fn) => async () => { await fn(); build(); };
  const toggle = (key, def) => () => { prefs.set(key, !prefs.get(key, def)); const i = Array.prototype.indexOf.call(list.children, nav.cur); build(); if (list.children[i]) nav.focus(list.children[i]); };
  function build() {
    items.forEach((n, i) => n.classList.toggle('sel', i === cur));
    h1.textContent = CATS[cur][1]; clear(list);
    const src = app.source; const mode = MODES.find((m) => m.id === prefs.get('mode', 'advanced'));
    if (cur === 0) {
      row({ ic: 'tv', title: 'Mode d’affichage', value: mode ? mode.title : '—', onOk: async () => { if (await requireAdmin('Changer de mode d’affichage.')) app.go('mode', { change: true }); } });
      row({ ic: 'layers', title: 'Thème', sub: 'Sombre ou clair, pour ce téléviseur', value: prefs.get('theme', 'dark') === 'light' ? 'Clair' : 'Sombre', onOk: () => { prefs.set('theme', prefs.get('theme', 'dark') === 'light' ? 'dark' : 'light'); app.theme(); const i = Array.prototype.indexOf.call(list.children, nav.cur); build(); if (list.children[i]) nav.focus(list.children[i]); } });
      row({ ic: 'clock', title: 'Reprendre là où je m’étais arrêté', sub: 'Films et épisodes', toggle: prefs.get('autoResume', true), onOk: toggle('autoResume', true) });
      row({ ic: 'sparkle', title: 'Qualité automatique Ultra Quality', sub: 'Toujours activée, sans réglage', value: 'Toujours activée', chevron: false, onOk: () => app.go('diag') });
      row({ ic: 'pulse', title: 'Afficher le diagnostic pendant la lecture', sub: 'Petit encadré en haut à droite', toggle: prefs.get('diagOverlay', false), onOk: toggle('diagOverlay', false) });
    } else if (cur === 1) {
      listSources().forEach((s) => { const e = expiryOf(s); row({ ic: s.id === activeId() ? 'check' : 'list', title: s.name, sub: TYPE_LABEL[s.type] + (e ? ' · expiration ' + fmtDate(e) : ''), value: s.id === activeId() ? 'Active' : null, onOk: () => app.go('playlists') }); });
      row({ ic: 'plus', title: 'Ajouter une playlist', onOk: () => app.go('addsource', { fromSettings: true }) });
      row({ ic: 'qr', title: 'Configurer depuis mon téléphone', sub: PORTAL_ENABLED ? 'QR code ou code à 4 chiffres' : 'Disponible à l’ouverture du portail', onOk: () => app.go('pairing') });
    } else if (cur === 2) {
      MODES.forEach((m) => row({ ic: m.id === 'simple' ? 'grid' : m.id === 'advanced' ? 'tv' : 'remote', title: m.title, sub: m.text, value: mode && mode.id === m.id ? 'Mode actuel' : null, onOk: async () => { if (await requireAdmin('Changer de mode d’affichage.')) app.go('mode', { change: true }); } }));
    } else if (cur === 3) {
      row({ ic: 'lock', title: 'PIN administrateur', sub: hasPin() ? 'Protège les réglages et la sortie du mode Récepteur' : 'Aucun PIN pour le moment', value: hasPin() ? 'Défini' : 'Définir', onOk: again(async () => {
        if (!hasPin()) { await definePin(); return; }
        if (!(await requireAdmin())) return;
        const c = await app.choose('PIN administrateur', [{ id: 'change', label: 'Changer le PIN' }, { id: 'remove', label: 'Supprimer le PIN' }]);
        if (c === 'change') await definePin();
        if (c === 'remove' && await app.confirm('Supprimer le PIN ?', 'Les réglages et la sortie du mode Récepteur ne seront plus protégés.', 'Supprimer', { danger: true })) clearPin();
      }) });
      row({ ic: 'trash', title: 'Effacer l’historique et les reprises', sub: 'Les favoris et les playlists sont conservés', onOk: async () => { if (!(await requireAdmin())) return; if (await app.confirm('Effacer l’historique ?', 'Les favoris et les playlists sont conservés.', 'Effacer', { danger: true })) { clearHistory(); app.toast('Historique effacé.'); } } });
    } else if (cur === 4) {
      const n = src ? receiverFavs(src.id).length : 0;
      row({ ic: 'remote', title: 'Préparer le mode Récepteur', sub: 'Démarrage, chaînes, télécommande, protection', onOk: async () => { if (await requireAdmin()) app.go('receiverSetup', {}); } });
      row({ ic: 'tv', title: 'Chaînes du récepteur', sub: n ? n + ' chaîne(s) choisie(s)' : 'Toute la playlist', onOk: async () => { if (await requireAdmin()) app.go('recvChannels'); } });
      row({ ic: 'lock', title: 'Demander le PIN pour quitter', sub: hasPin() ? 'Empêche de sortir du récepteur sans le PIN' : 'Définissez d’abord un PIN', toggle: prefs.get('recvProtect', false) && hasPin(), onOk: again(async () => { if (!hasPin()) { app.toast('Définissez d’abord un PIN.'); return; } if (!(await requireAdmin())) return; prefs.set('recvProtect', !prefs.get('recvProtect', false)); }) });
    } else if (cur === 5) {
      row({ ic: 'pulse', title: 'Diagnostic vidéo', sub: 'Résolution, affichage, débit, décodage, coupures', onOk: () => app.go('diag') });
      row({ ic: 'list', title: 'Diagnostic du catalogue', sub: 'Chargement, cache, nombre de chaînes', onOk: () => app.go('catalogDiag') });
    } else if (cur === 6) {
      row({ ic: 'globe', title: 'Langue de l’interface', sub: 'L’écran d’expiration suit la langue du téléviseur (français, anglais, arabe)', value: 'Français', chevron: false, onOk: () => app.toast('Cette version est en français.') });
    } else {
      row({ ic: 'info', title: 'TVPlayer One ' + APP_VERSION, sub: PLATFORM_LABEL + ' · identifiant ' + displayId(), onOk: () => app.go('about') });
      row({ ic: 'tv', title: 'Lecteur multimédia', sub: 'Aucun contenu fourni : seules vos playlists sont lues', chevron: false, onOk: () => app.go('about') });
      row({ ic: 'msg', title: 'Assistance', value: 'contact@laplateforme.ma', chevron: false, onOk: () => app.go('about') });
    }
  }
  build();
  return {
    el: root,
    enter(how) { build(); if (how !== 'menu') nav.focus(items[cur]); },
    key(a) { if (a === 'LEFT' && list.contains(nav.cur)) { nav.focus(items[cur]); return true; } if (a === 'RIGHT' && cats.contains(nav.cur)) { nav.enterZone(list); return true; } return false; },
  };
}

/** Gestion des playlists : activer, renommer, rafraîchir, supprimer, ajouter. */
registerScreen('playlists', () => {
  const root = el('div', { class: 'screen' });
  root.appendChild(shead('Mes playlists', '', () => app.back()));
  const list = el('div', { class: 'setlist', 'data-zone': 'pl', 'data-scroll': 'y', 'data-pad': '40' }); root.appendChild(list);
  root.appendChild(hints([['OK', 'options'], ['back', 'retour']]));
  function build() {
    clear(list); const act = activeId();
    listSources().forEach((s) => {
      const e = expiryOf(s);
      list.appendChild(settingRow({ ic: s.id === act ? 'check' : 'list', title: s.name, sub: TYPE_LABEL[s.type] + (e ? ' · expiration ' + fmtDate(e) : '') + (s.origin === 'portal' ? ' · ajoutée depuis le portail' : ''), value: s.id === act ? 'Active' : null, on: s.id === act, onOk: () => options(s) }));
    });
    list.appendChild(settingRow({ ic: 'plus', title: 'Ajouter une playlist', onOk: () => app.go('addsource', { fromSettings: true }) }));
  }
  async function options(s) {
    const c = await app.choose(s.name, [
      ...(s.id !== activeId() ? [{ id: 'use', label: 'Utiliser cette playlist' }] : []),
      { id: 'refresh', label: 'Recharger les chaînes et le catalogue' },
      { id: 'rename', label: 'Renommer' },
      { id: 'remove', label: 'Supprimer de ce téléviseur' },
    ]);
    if (c === 'use') { app.useSource(s.id); app.toast('Playlist active : ' + s.name); }
    if (c === 'refresh') { const cat = app.catalog(getSource(s.id)); try { await cat.clear(); await cat.loadLive(true); app.toast('Playlist rechargée.'); } catch (e) { app.toast(e.message || 'Rechargement impossible.', 3000); } }
    if (c === 'rename') {
      const input = el('input', { class: 'input f', value: s.name, maxlength: '60' });
      const v = await new Promise((resolve) => { const m = app.modal((box, mm) => { box.appendChild(el('h2', { text: 'Renommer' })); input.__ok = () => input.focus(); input.__done = () => mm.close(input.value); box.appendChild(input); const row = el('div', { class: 'actions' }); const ok = el('div', { class: 'btn primary f', text: 'Enregistrer' }); ok.__ok = () => mm.close(input.value); row.appendChild(ok); box.appendChild(row); }); m.onClose = resolve; });
      if (v && v.trim()) renameSource(s.id, v.trim().slice(0, 60));
    }
    if (c === 'remove') {
      if (!(await requireAdmin('Supprimer une playlist.'))) return;
      if (await app.confirm('Supprimer « ' + s.name + ' » ?', 'Ses favoris et son historique sur ce téléviseur seront aussi retirés.', 'Supprimer', { danger: true })) {
        const cat = app.catalog(s); try { await cat.clear(); } catch (e) { /* cache déjà vide */ }
        removeSource(s.id); forgetClient(s.id); app.dropCatalog(s.id);
        if (!listSources().length) { app.route(); return; }
        app.emit('source');
      }
    }
    build(); nav.enterZone(list);
  }
  build();
  return { el: root, enter(back, last) { build(); if (last && root.contains(last)) nav.focus(last); else nav.enterZone(list); } };
});

/** Diagnostic vidéo (maquette « Diagnostic ») : 8 tuiles mesurées, puis le détail de l'appareil. */
registerScreen('diag', () => {
  const root = el('div', { class: 'screen diag-screen' });
  const head = shead('Diagnostic vidéo', '', () => app.back()); root.appendChild(head);
  root.appendChild(clock());
  const tag = el('span', { class: 'pill gq', html: icon('sparkle') }); tag.appendChild(document.createTextNode('Ultra Quality active'));
  const sub = el('div', { class: 'dsub' }); root.appendChild(sub);
  const grid = el('div', { class: 'dgrid' }); root.appendChild(grid);
  const list = el('div', { class: 'setlist dlist', 'data-zone': 'dg', 'data-scroll': 'y', 'data-pad': '40' }); root.appendChild(list);
  root.appendChild(el('div', { class: 'dnote', text: 'L’image n’est jamais présentée comme de la 4K native quand le flux est en Full HD.' }));
  const tile = (l, v, s2, cls) => { const t = el('div', { class: 'dtile glass' }); t.appendChild(el('div', { class: 'l', text: l })); t.appendChild(el('div', { class: 'v' + (cls && cls.c ? ' c' : ''), text: v })); t.appendChild(el('div', { class: 's' + (cls && cls.g ? ' g' : ''), text: s2 })); grid.appendChild(t); };
  const kv = (a, b) => { const r = el('div', { class: 'kv f' }); r.appendChild(el('b', { text: a })); r.appendChild(el('span', { text: b })); return r; };
  let timer = 0;
  function tiles() {
    clear(grid); const c = caps(); const d = diag; const on = d.height > 0;
    if (!head.contains(tag)) head.insertBefore(tag, head.__sub);
    sub.textContent = d.engine && d.engine !== '—' ? (d.title || 'Dernière lecture') + ' · mesuré en direct' : 'Aucune lecture depuis l’ouverture : lancez une chaîne pour mesurer.';
    const q = qualityBadges(c);
    tile('Image du flux', on ? d.width + ' × ' + d.height : '—', on ? q[0] || qualityName(d.height) : 'en attente', { c: 1 });
    tile('Affichage', c.displayW + ' × ' + c.displayH, on && q.indexOf('4K Upscaled') >= 0 ? '4K Upscaled' : on && d.height >= c.displayH * 0.95 ? 'résolution native' : c.refreshHz ? c.refreshHz + ' Hz' : 'écran du téléviseur', { c: 1 });
    const br = d.measured > 0 ? d.measured : d.bitrate;
    tile('Débit', br > 0 ? (Math.round(br / 1e5) / 10).toFixed(1).replace('.', ',') + ' Mb/s' : '—', d.measured > 0 ? 'mesuré' : d.bitrate > 0 ? 'annoncé' : 'non communiqué');
    tile('Images par seconde', d.fps > 0 ? String(Math.round(d.fps)) : '—', d.fps > 0 ? 'i/s' : 'non communiqué');
    tile('Codec', d.codec || '—', d.hdr || (on ? 'SDR' : '—'));
    tile('Décodage', d.hardware === true ? 'Matériel' : d.hardware === false ? 'Logiciel' : '—', d.hardware === true ? 'économe' : d.decoder || 'non communiqué');
    tile('Images perdues', d.dropped == null ? '—' : String(d.dropped), d.dropped == null ? 'non communiqué' : 'depuis le début', { g: d.dropped === 0 });
    tile('Coupures', on ? String(d.stalls) : '—', d.stalls ? fr1(d.totalStallMs() / 1000) + ' s au total' : 'depuis le lancement', { g: on && !d.stalls });
  }
  function build() {
    clear(list); const c = caps(); const i = c.info || {};
    list.appendChild(settingRow({ ic: 'pulse', title: 'Afficher le diagnostic pendant la lecture', sub: 'Petit encadré en haut à droite, désactivé par défaut', toggle: prefs.get('diagOverlay', false), onOk: () => { prefs.set('diagOverlay', !prefs.get('diagOverlay', false)); build(); nav.focus(list.firstChild); } }));
    list.appendChild(el('div', { class: 'section-t', text: 'Cet appareil' }));
    list.appendChild(kv('Modèle', (i.model || '—') + (i.year ? ' · ' + i.year : '')));
    list.appendChild(kv('Système', (i.osVersion || '—') + (i.firmware ? ' · ' + i.firmware : '')));
    list.appendChild(kv('HDR', c.hdr.length ? c.hdr.join(', ') : 'Non pris en charge ou non communiqué'));
    list.appendChild(kv('Décodeurs matériels', c.hardwareCodecs.length ? c.hardwareCodecs.join(', ') : 'Non communiqué'));
    list.appendChild(kv('Qualité maximale choisie', (c.maxH >= 2160 ? '4K UHD' : 'Full HD') + (c.lowMemory ? ' (appareil modeste : plafond Full HD)' : '')));
    list.appendChild(kv('Moteur de lecture', diag.engine || '—'));
    list.appendChild(el('div', { class: 'small sec', style: { padding: '10px 4px' }, text: 'Ces informations restent sur ce téléviseur. Aucune adresse de flux n’est affichée ni envoyée.' }));
  }
  return {
    el: root,
    enter() { tiles(); build(); nav.enterZone(list); clearInterval(timer); timer = setInterval(tiles, 1000); },
    leave() { clearInterval(timer); }, destroy() { clearInterval(timer); },
  };
});

/** Diagnostic du catalogue. */
registerScreen('catalogDiag', () => {
  const root = el('div', { class: 'screen' });
  root.appendChild(shead('Diagnostic du catalogue', '', () => app.back()));
  const list = el('div', { class: 'setlist', 'data-zone': 'cd', 'data-scroll': 'y', 'data-pad': '40' }); root.appendChild(list);
  root.appendChild(hints([['back', 'retour']]));
  const kv = (a, b) => { const r = el('div', { class: 'kv f' }); r.appendChild(el('b', { text: a })); r.appendChild(el('span', { text: String(b) })); return r; };
  async function build() {
    clear(list); const src = app.source; if (!src) return;
    const cat = app.catalog(src); const t0 = performance.now();
    try { await cat.loadLive(); } catch (e) { list.appendChild(kv('Chaînes', 'Erreur : ' + (e.message || 'inconnue'))); }
    const L = cat.live;
    list.appendChild(kv('Playlist', src.name + ' · ' + TYPE_LABEL[src.type]));
    if (L) { list.appendChild(kv('Chaînes', L.channels.length + ' dans ' + L.groups.length + ' bouquets')); list.appendChild(kv('Mise à jour', L.at ? fmtDate(L.at) + ' ' + new Date(L.at).toLocaleTimeString('fr-FR', { hour: '2-digit', minute: '2-digit' }) : '—')); }
    list.appendChild(kv('Ouverture (cache)', Math.round(performance.now() - t0) + ' ms'));
    list.appendChild(kv('Démarrage de l’application', app.perf.boot + ' ms'));
    const k = app.perf.keys; if (k.length) { const s = k.slice().sort((a, b) => a - b); list.appendChild(kv('Réponse aux touches', 'médiane ' + Math.round(s[s.length >> 1]) + ' ms · 95 % ≤ ' + Math.round(s[Math.floor(s.length * 0.95)]) + ' ms')); }
    if (performance.memory) list.appendChild(kv('Mémoire JavaScript', Math.round(performance.memory.usedJSHeapSize / 1048576) + ' Mo'));
    nav.enterZone(list);
  }
  return { el: root, enter() { build(); } };
});

/** À propos et mises à jour. */
registerScreen('about', () => {
  const root = el('div', { class: 'screen' });
  root.appendChild(shead('À propos', '', () => app.back()));
  const list = el('div', { class: 'setlist', 'data-zone': 'ab', 'data-scroll': 'y', 'data-pad': '40' }); root.appendChild(list);
  root.appendChild(hints([['back', 'retour']]));
  const kv = (a, b) => { const r = el('div', { class: 'kv f' }); r.appendChild(el('b', { text: a })); r.appendChild(el('span', { text: b })); return r; };
  const i = app.info || {};
  list.appendChild(kv('Application', 'TVPlayer One ' + APP_VERSION + ' (' + BUILD + ')'));
  list.appendChild(kv('Plateforme', PLATFORM_LABEL + (i.model ? ' · ' + i.model : '')));
  list.appendChild(kv('Identifiant de l’appareil', displayId()));
  if (__LICENSED__) { const l = licenseState(); list.appendChild(kv('Licence', l.status === 'active' ? 'Active' + (l.expiresAt ? ' jusqu’au ' + fmtDate(l.expiresAt) : '') : l.status === 'trial' ? 'Essai' + (l.expiresAt ? ' jusqu’au ' + fmtDate(l.expiresAt) : '') : l.status === 'expired' ? 'Expirée' : 'Non vérifiée')); }
  list.appendChild(kv('Mises à jour', PLATFORM === 'tizen' ? 'Par Samsung Smart Hub (Applications › Paramètres › Mise à jour automatique)' : PLATFORM === 'webos' ? 'Par LG Content Store (Applications › Mises à jour)' : 'Version d’essai dans un navigateur'));
  list.appendChild(kv('Contenu', 'TVPlayer One est un lecteur multimédia. Il ne fournit aucune chaîne, aucun film ni aucune série : il lit uniquement les playlists et sources autorisées que vous ajoutez.'));
  list.appendChild(kv('Assistance', 'contact@laplateforme.ma'));
  list.appendChild(kv('Éditeur', 'LaPlateforme.ma'));
  return { el: root, enter() { nav.enterZone(list); } };
});

/** Configuration depuis le téléphone : QR + code à 4 chiffres, renouvelés à expiration. */
registerScreen('pairing', () => {
  const root = el('div', { class: 'screen' });
  root.appendChild(shead('Configurer depuis mon téléphone', '', () => app.back())); root.appendChild(clock());
  const body = el('div', { class: 'panel glass pair-body' }); root.appendChild(body);
  const foot = el('div', { 'data-zone': 'pf', style: { position: 'absolute', left: '40px', bottom: '40px' } }); root.appendChild(foot);
  let timer = 0, alive = true;
  async function load() {
    clear(body); clear(foot);
    if (!PORTAL_ENABLED) {
      body.appendChild(el('p', { text: 'La configuration à distance passe par le portail tvplayerone.laplateforme.ma. Il n’est pas encore ouvert pour cette version.' }));
      body.appendChild(el('p', { class: 'sec nowrap', text: 'Identifiant de ce téléviseur : ' + displayId() }));
      body.classList.add('off'); foot.style.bottom = 'auto'; foot.style.top = '196px';
      foot.appendChild(button('Saisir sur le téléviseur', () => app.replace('addsource', { fromSettings: true }), { primary: true }));
      nav.enterZone(foot); return;
    }
    body.appendChild(el('div', { class: 'spinner' }));
    try {
      const r = await pairing(platformInfo(app.info, app.caps)); if (!alive) return;
      clear(body);
      const qr = el('div', { class: 'qr' });
      const q = qrcode(0, 'M'); q.addData(r.qrUrl); q.make();
      qr.innerHTML = q.createSvgTag({ cellSize: 4, margin: 2, scalable: true });
      body.appendChild(qr);
      const tx = el('div', { class: 'txt' });
      tx.appendChild(el('h2', { text: 'Scannez le QR code avec votre téléphone' }));
      tx.appendChild(el('p', { text: 'ou ouvrez tvplayerone.laplateforme.ma et saisissez le code :' }));
      tx.appendChild(el('div', { class: 'big-code', text: r.code }));
      tx.appendChild(el('p', { class: 'sec', text: 'Code valable jusqu’à ' + new Date(r.expiresAt).toLocaleTimeString('fr-FR', { hour: '2-digit', minute: '2-digit' }) + ' · appareil ' + displayId() }));
      tx.appendChild(el('p', { class: 'sec', text: 'Vos playlists sont envoyées au téléviseur de façon chiffrée ; elles ne s’affichent pas à l’écran.' }));
      body.appendChild(tx);
      foot.appendChild(button('Nouveau code', () => load()));
      nav.enterZone(foot);
      clearTimeout(timer); timer = setTimeout(load, Math.max(30e3, new Date(r.expiresAt).getTime() - Date.now()));
    } catch (e) {
      clear(body); body.appendChild(el('p', { text: 'Le portail ne répond pas pour le moment. Vérifiez la connexion Internet du téléviseur.' }));
      foot.appendChild(button('Réessayer', () => load(), { primary: true })); nav.enterZone(foot);
    }
  }
  return { el: root, enter() { load(); }, destroy() { alive = false; clearTimeout(timer); } };
});
