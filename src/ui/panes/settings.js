import qrcode from 'qrcode-generator';
import { el, clear, fmtDate } from '../../core/util.js';
import { app, registerScreen } from '../app.js';
import { nav } from '../nav.js';
import { pageTitle, settingRow, hints, button } from '../components.js';
import { prefs } from '../../core/storage.js';
import { listSources, activeId, renameSource, removeSource, expiryOf, TYPE_LABEL, getSource } from '../../data/sources.js';
import { forgetClient } from '../../data/media.js';
import { clearHistory } from '../../data/library.js';
import { hasPin, setPin, clearPin, checkPin, pinState, recoverWithCode, openAdminSession, adminSession } from '../../core/security.js';
import { displayId } from '../../core/device.js';
import { APP_VERSION, BUILD, PORTAL_ENABLED } from '../../core/config.js';
import { PLATFORM, PLATFORM_LABEL } from '../../platform/index.js';
import { diagLines, diag } from '../../player/diag.js';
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
    const v = await app.pinPad('PIN administrateur', reason || 'Saisissez le PIN pour continuer.', { extra: [{ id: 'forgot', label: 'PIN oublié' }] });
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

export function settingsPane(ctx) {
  const root = el('div', { class: 'pane' });
  root.appendChild(pageTitle('gear', 'Réglages'));
  const list = el('div', { class: 'setlist', 'data-zone': 'set', 'data-scroll': 'y', 'data-pad': '40' }); root.appendChild(list);
  root.appendChild(hints([['OK', 'ouvrir'], ['back', ctx.full ? 'retour' : 'menu principal']]));
  function build() {
    clear(list);
    const src = app.source; const e = expiryOf(src);
    list.appendChild(el('div', { class: 'section-t', text: 'Contenu' }));
    list.appendChild(settingRow({ ic: 'list', title: 'Mes playlists', sub: listSources().length + ' playlist(s) · active : ' + (src ? src.name : '—') + (e ? ' · expiration ' + fmtDate(e) : ''), onOk: () => app.go('playlists') }));
    list.appendChild(settingRow({ ic: 'qr', title: 'Configurer depuis mon téléphone', sub: PORTAL_ENABLED ? 'QR code ou code à 4 chiffres, sans saisie au clavier' : 'Disponible à l’ouverture du portail', onOk: () => app.go('pairing') }));
    list.appendChild(el('div', { class: 'section-t', text: 'Affichage' }));
    const mode = MODES.find((m) => m.id === prefs.get('mode', 'advanced'));
    list.appendChild(settingRow({ ic: 'layers', title: 'Mode d’affichage', value: mode ? mode.title : '—', onOk: async () => { if (await requireAdmin('Changer de mode d’affichage.')) app.go('mode', { change: true }); } }));
    list.appendChild(settingRow({ ic: 'clock', title: 'Reprendre là où je m’étais arrêté', sub: 'Proposer la reprise des films et épisodes', value: prefs.get('autoResume', true) ? 'Oui' : 'Non', on: prefs.get('autoResume', true), onOk: () => { prefs.set('autoResume', !prefs.get('autoResume', true)); build(); nav.focus(list.children[6]); } }));
    list.appendChild(el('div', { class: 'section-t', text: 'Protection' }));
    list.appendChild(settingRow({ ic: 'lock', title: 'PIN administrateur', sub: hasPin() ? 'Défini · protège réglages et mode Récepteur' : 'Aucun PIN', onOk: async () => {
      if (!hasPin()) { await definePin(); build(); return; }
      if (!(await requireAdmin())) return;
      const c = await app.choose('PIN administrateur', [{ id: 'change', label: 'Changer le PIN' }, { id: 'remove', label: 'Supprimer le PIN' }]);
      if (c === 'change') await definePin();
      if (c === 'remove' && await app.confirm('Supprimer le PIN ?', 'Les réglages et la sortie du mode Récepteur ne seront plus protégés.', 'Supprimer', { danger: true })) clearPin();
      build();
    } }));
    list.appendChild(el('div', { class: 'section-t', text: 'Réglages avancés' }));
    list.appendChild(settingRow({ ic: 'chart', title: 'Diagnostic vidéo', sub: 'Ultra Quality : résolution, débit, décodage, interruptions', onOk: () => app.go('diag') }));
    list.appendChild(settingRow({ ic: 'list', title: 'Diagnostic du catalogue', sub: 'Chargement, cache, nombre de chaînes et de films', onOk: () => app.go('catalogDiag') }));
    list.appendChild(settingRow({ ic: 'trash', title: 'Effacer l’historique et les reprises', onOk: async () => { if (!(await requireAdmin())) return; if (await app.confirm('Effacer l’historique ?', 'Les favoris et les playlists sont conservés.', 'Effacer', { danger: true })) { clearHistory(); app.toast('Historique effacé.'); } } }));
    list.appendChild(settingRow({ ic: 'info', title: 'À propos et mises à jour', sub: 'Version ' + APP_VERSION + ' · ' + PLATFORM_LABEL + ' · identifiant ' + displayId(), onOk: () => app.go('about') }));
  }
  build();
  return { el: root, enter(how) { build(); if (how !== 'menu') nav.enterZone(list); } };
}

/** Gestion des playlists : activer, renommer, rafraîchir, supprimer, ajouter. */
registerScreen('playlists', () => {
  const root = el('div', { class: 'screen' });
  root.appendChild(pageTitle('list', 'Mes playlists'));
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

/** Diagnostic vidéo : format commun Android / Samsung / LG. */
registerScreen('diag', () => {
  const root = el('div', { class: 'screen' });
  root.appendChild(pageTitle('chart', 'Diagnostic vidéo'));
  const list = el('div', { class: 'setlist', 'data-zone': 'dg', 'data-scroll': 'y', 'data-pad': '40' }); root.appendChild(list);
  root.appendChild(hints([['back', 'retour']]));
  const kv = (a, b) => { const r = el('div', { class: 'kv f' }); r.appendChild(el('b', { text: a })); r.appendChild(el('span', { text: b })); return r; };
  function build() {
    clear(list); const c = caps(); const i = c.info || {};
    const tog = settingRow({ ic: 'chart', title: 'Afficher le diagnostic pendant la lecture', sub: 'Petit encadré en haut à droite, désactivé par défaut', value: prefs.get('diagOverlay', false) ? 'Oui' : 'Non', on: prefs.get('diagOverlay', false), onOk: () => { prefs.set('diagOverlay', !prefs.get('diagOverlay', false)); build(); nav.focus(list.firstChild); } });
    list.appendChild(tog);
    list.appendChild(el('div', { class: 'section-t', text: diag.engine ? 'Dernière lecture' : 'Dernière lecture : aucune depuis l’ouverture' }));
    if (diag.engine) diagLines(c).forEach(([a, b]) => list.appendChild(kv(a, b)));
    list.appendChild(el('div', { class: 'section-t', text: 'Cet appareil' }));
    list.appendChild(kv('Modèle', (i.model || '—') + (i.year ? ' · ' + i.year : '')));
    list.appendChild(kv('Système', (i.osVersion || '—') + (i.firmware ? ' · ' + i.firmware : '')));
    list.appendChild(kv('Écran', c.displayW + '×' + c.displayH + (c.refreshHz ? ' · ' + c.refreshHz + ' Hz' : '')));
    list.appendChild(kv('HDR', c.hdr.length ? c.hdr.join(', ') : 'Non pris en charge ou non communiqué'));
    list.appendChild(kv('Décodeurs matériels', c.hardwareCodecs.length ? c.hardwareCodecs.join(', ') : 'Non communiqué'));
    list.appendChild(kv('Qualité maximale choisie', (c.maxH >= 2160 ? '4K UHD' : 'Full HD') + (c.lowMemory ? ' (appareil modeste : plafond Full HD)' : '')));
    list.appendChild(kv('Ultra Quality', 'Actif · traitement d’image assuré par le circuit vidéo du téléviseur'));
    list.appendChild(el('div', { class: 'small sec', style: { padding: '10px 4px' }, text: 'Ces informations restent sur ce téléviseur. Aucune adresse de flux n’est affichée ni envoyée.' }));
  }
  build();
  return { el: root, enter() { build(); nav.enterZone(list); } };
});

/** Diagnostic du catalogue. */
registerScreen('catalogDiag', () => {
  const root = el('div', { class: 'screen' });
  root.appendChild(pageTitle('list', 'Diagnostic du catalogue'));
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
  root.appendChild(pageTitle('info', 'À propos'));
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
  root.appendChild(pageTitle('qr', 'Configurer depuis mon téléphone'));
  const body = el('div', { class: 'panel pair-body' }); root.appendChild(body);
  const foot = el('div', { 'data-zone': 'pf', style: { position: 'absolute', left: '40px', bottom: '40px' } }); root.appendChild(foot);
  let timer = 0, alive = true;
  async function load() {
    clear(body); clear(foot);
    if (!PORTAL_ENABLED) {
      body.appendChild(el('p', { text: 'La configuration à distance passe par le portail tvplayerone.laplateforme.ma. Il n’est pas encore ouvert pour cette version.' }));
      body.appendChild(el('p', { class: 'sec', text: 'Identifiant de ce téléviseur : ' + displayId() }));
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
