import qrcode from 'qrcode-generator';
import { el, clear } from '../../core/util.js';
import { prefs } from '../../core/storage.js';
import { app, registerScreen } from '../app.js';
import { nav } from '../nav.js';
import { icon, badge } from '../icons.js';
import { logoTopLeft, clock, button, hints, shead } from '../components.js';
import { addSource, listSources } from '../../data/sources.js';
import { detectLink } from '../../data/link.js';
import { displayId } from '../../core/device.js';
import { portalAvailable, pairing } from '../../data/portal.js';
import { platformInfo } from '../../data/remote.js';
import { DEMO } from '../../core/config.js';
// Premier lancement : ajout d'une playlist (QR code à gauche, saisie sur le téléviseur à droite),
// puis choix du mode d'affichage (maquettes 02 et 03).

const POSITIONING = 'TVPlayer One est un lecteur multimédia. Il ne fournit aucune chaîne ni aucun contenu : vous utilisez vos propres playlists et sources autorisées.';

/** Carte QR code : code d'appairage du portail, renouvelé à l'expiration. */
function qrCard(root) {
  const card = el('div', { class: 'qrcard glass' });
  const qw = el('div', { class: 'qrw' }); card.appendChild(qw);
  const tx = el('div', { class: 'tx' }); card.appendChild(tx);
  tx.appendChild(el('h2', { text: 'Depuis votre téléphone' }));
  const p = el('p'); tx.appendChild(p);
  tx.appendChild(el('div', { class: 'lbl', text: portalAvailable() ? 'Code de l’appareil' : 'Identifiant de l’appareil' }));
  const code = el('div', { class: 'code' + (portalAvailable() ? '' : ' long'), text: portalAvailable() ? '· · · ·' : displayId() }); tx.appendChild(code);
  let timer = 0, alive = true, started = false;
  async function load() {
    alive = true;
    if (!portalAvailable()) {
      if (started) return; started = true;
      qw.appendChild(el('div', { class: 'off', text: 'Le portail tvplayerone.laplateforme.ma n’est pas encore ouvert.' }));
      p.textContent = 'La configuration depuis le téléphone arrive avec l’ouverture du portail. En attendant, saisissez votre playlist à droite.';
      return;
    }
    p.textContent = 'Scannez le code, puis collez le lien de votre playlist. Elle arrive ici, chiffrée.';
    clear(qw); qw.appendChild(el('div', { class: 'spinner' }));
    try {
      const r = await pairing(platformInfo(app.info, app.caps)); if (!alive) return;
      const q = qrcode(0, 'M'); q.addData(r.qrUrl); q.make();
      qw.innerHTML = q.createSvgTag({ cellSize: 4, margin: 0, scalable: true });
      code.textContent = r.code;
      clearTimeout(timer); timer = setTimeout(load, Math.max(30e3, new Date(r.expiresAt).getTime() - Date.now()));
    } catch (e) {
      if (!alive) return; clear(qw); qw.appendChild(el('div', { class: 'off', text: 'Le portail ne répond pas. Vérifiez la connexion Internet.' }));
      clearTimeout(timer); timer = setTimeout(load, 30e3);
    }
  }
  root.appendChild(card);
  return { load, stop() { alive = false; clearTimeout(timer); } };
}

registerScreen('welcome', () => {
  const root = el('div', { class: 'screen' });
  root.appendChild(logoTopLeft());
  const clk = clock(); root.appendChild(clk);
  const head = el('div', { class: 'ahead' });
  head.appendChild(el('h1', { text: 'Ajoutez votre playlist' }));
  head.appendChild(el('p', { text: portalAvailable() ? 'Le plus simple : scannez le code avec votre téléphone et collez le lien.' : 'Saisissez votre lien M3U, votre compte Xtream ou votre portail avec la télécommande.' }));
  root.appendChild(head);
  const qr = qrCard(root);
  const opts = el('div', { class: 'aopts', 'data-zone': 'aopts' });
  const row = (ic, title, sub, onOk) => {
    const r = el('div', { class: 'aopt glass f noscale', html: '<span class="ib">' + icon(ic) + '</span><div class="tx"><b></b><span></span></div>' + icon('chev') });
    r.querySelector('b').textContent = title; r.querySelector('.tx span').textContent = sub; r.__ok = onOk; opts.appendChild(r); return r;
  };
  row('link', 'Lien M3U', 'Collez l’adresse de votre playlist', () => app.go('addsource', { type: 'm3u' }));
  row('user', 'Xtream Codes', 'Serveur, identifiant et mot de passe', () => app.go('addsource', { type: 'xtream' }));
  row('tv', 'Portail', 'Adresse du portail et adresse MAC', () => app.go('addsource', { type: 'stalker' }));
  if (portalAvailable()) row('qr', 'Importer depuis un autre appareil', 'Avec un code temporaire', () => app.go('pairing'));
  if (DEMO) row('play', 'Playlist de démonstration', 'Quelques flux libres pour essayer', async () => {
    try { await addSource({ type: 'm3u', url: DEMO, name: 'Démonstration' }); app.route(); } catch (e) { app.toast(e.message); }
  });
  root.appendChild(opts);
  root.appendChild(el('div', { class: 'apos', text: POSITIONING }));
  const off = app.on('source', () => { if (listSources().length) app.route(); });
  return {
    el: root,
    enter(back, last) { qr.load(); if (last && root.contains(last)) nav.focus(last); else nav.enterZone(opts); },
    leave() { qr.stop(); },
    destroy() { qr.stop(); off(); clk.__stop(); },
  };
});

/** Formulaire d'ajout : M3U, Xtream ou portail MAC. Les identifiants sont chiffrés sur le téléviseur. */
registerScreen('addsource', (p) => {
  const root = el('div', { class: 'screen' });
  root.appendChild(shead(p.edit ? 'Modifier la playlist' : 'Ajouter une playlist', 'OK dans un champ ouvre le clavier', () => app.back()));
  const panel = el('div', { class: 'panel', style: { position: 'absolute', left: '30px', top: '72px', width: '540px', bottom: '28px' } });
  root.appendChild(panel);
  const side = el('div', { style: { position: 'absolute', left: '600px', right: '40px', top: '80px' } });
  side.appendChild(el('div', { class: 'lockb', html: icon('lock'), style: { margin: '0 0 14px' } }));
  side.appendChild(el('div', { class: 'small sec', style: { lineHeight: '1.55' }, text: 'Vos identifiants restent sur ce téléviseur, chiffrés. Ils ne sont jamais affichés en clair ni envoyés ailleurs qu’à votre serveur.' }));
  side.appendChild(el('div', { class: 'small mut', style: { marginTop: '14px', lineHeight: '1.55' }, text: POSITIONING }));
  root.appendChild(side);
  let type = p.type || 'm3u';
  const seg = el('div', { class: 'seg', 'data-zone': 'seg' });
  const fields = el('div', { 'data-zone': 'fields' });
  const status = el('div', { class: 'small', style: { minHeight: '18px', margin: '2px 0 10px' } });
  const inputs = {};
  const TYPES = [['m3u', 'Lien M3U'], ['xtream', 'Xtream Codes'], ['stalker', 'Portail MAC']];
  TYPES.forEach(([id, label]) => { const b = el('div', { class: 'fpill f noscale', text: label }); b.__ok = () => { type = id; draw(); }; b.dataset.t = id; seg.appendChild(b); });
  function field(key, label, ph, kind) {
    const f = el('div', { class: 'field' }); f.appendChild(el('label', { text: label }));
    const i = el('input', { class: 'input f noscale', type: kind || 'text', placeholder: ph || '', autocomplete: 'off', spellcheck: 'false' });
    i.setAttribute('autocapitalize', 'off'); i.__ok = () => i.focus(); i.value = inputs[key] ? inputs[key].value : '';
    inputs[key] = i; f.appendChild(i); return f;
  }
  function draw() {
    Array.prototype.forEach.call(seg.children, (b) => b.classList.toggle('sel', b.dataset.t === type));
    clear(fields); status.textContent = '';
    if (type === 'm3u') { fields.appendChild(field('url', 'Adresse de la playlist', 'http://…')); fields.appendChild(field('epg', 'Guide TV (XMLTV, facultatif)', 'http://…')); }
    if (type === 'xtream') { fields.appendChild(field('url', 'Serveur', 'http://serveur:port')); fields.appendChild(field('user', 'Identifiant')); fields.appendChild(field('pass', 'Mot de passe', '', 'password')); }
    if (type === 'stalker') { fields.appendChild(field('url', 'Adresse du portail', 'http://serveur/c/')); fields.appendChild(field('mac', 'Adresse MAC activée chez votre fournisseur', '00:1A:79:…')); }
    fields.appendChild(field('name', 'Nom affiché (facultatif)', 'Ma playlist'));
  }
  panel.appendChild(seg); panel.appendChild(fields); panel.appendChild(status);
  const actions = el('div', { 'data-zone': 'act', style: { display: 'flex', gap: '10px' } });
  let busy = false;
  const go = button('Vérifier et ajouter', async () => {
    if (busy) return;
    const v = (k) => (inputs[k] && inputs[k].value || '').trim();
    let def = { type, url: v('url'), name: v('name') };
    if (!def.url) { status.textContent = 'Saisissez l’adresse.'; status.className = 'small err'; return; }
    if (type === 'm3u') {
      const d = detectLink(def.url);
      if (d && d.type === 'xtream') { def = { type: 'xtream', url: d.url, user: d.username, pass: d.password, name: def.name }; status.textContent = d.note; }
      else if (v('epg')) def.epgUrl = v('epg');
    }
    if (type === 'xtream') { def.user = v('user'); def.pass = v('pass'); if (!def.user || !def.pass) { status.textContent = 'Saisissez l’identifiant et le mot de passe.'; status.className = 'small err'; return; } }
    if (type === 'stalker') { def.mac = v('mac'); if (!def.mac) { status.textContent = 'Saisissez l’adresse MAC.'; status.className = 'small err'; return; } }
    busy = true; status.className = 'small sec'; status.textContent = 'Vérification auprès du serveur…';
    try {
      await addSource(def, { activate: true });
      app.toast('Playlist ajoutée.');
      if (p.fromSettings) app.back(); else app.route();
    } catch (e) { status.className = 'small err'; status.textContent = e.message || 'Le serveur a refusé la connexion.'; }
    busy = false;
  }, { primary: true, ic: 'check' });
  actions.appendChild(go);
  actions.appendChild(button('Annuler', () => app.back()));
  panel.appendChild(actions);
  draw();
  return { el: root, enter(back, last) { if (last && root.contains(last)) nav.focus(last); else nav.focus(fields.querySelector('.f') || seg.firstChild); } };
});

/** Choix du mode : trois cartes illustrées, Simplifié recommandé ; « Changer de mode » dans Réglages. */
export const MODES = [
  { id: 'simple', title: 'Simplifié', text: 'Quatre grandes rubriques, sans détour. Idéal pour toute la famille.' },
  { id: 'advanced', title: 'Avancé', text: 'Accueil cinéma, menu fixe, guide TV et recherche complète.' },
  { id: 'receiver', title: 'Récepteur', text: 'La TV démarre seule, en plein écran. Zapping comme un décodeur.' },
];
function illustration(id) {
  const box = el('div', { class: 'ill' });
  if (id === 'simple') {
    box.innerHTML = '<div class="bdgs">' + badge('direct') + badge('films') + '</div><div class="bdgs">' + badge('series') + badge('favoris') + '</div>';
  } else if (id === 'advanced') {
    box.innerHTML = '<div class="mini-adv"><div class="r">' + icon('home', 'on') + icon('tv') + icon('film') + icon('series') + icon('search') + '</div><div class="m"><div class="h"></div><div class="s"><i></i><i></i><i></i></div></div></div>';
  } else {
    box.innerHTML = '<div class="mini-rec"><div class="bn"><b>7</b><span>Ma chaîne HD</span></div></div>';
  }
  return box;
}
registerScreen('mode', (p) => {
  const root = el('div', { class: 'screen' });
  root.appendChild(logoTopLeft());
  const head = el('div', { class: 'mhead' });
  head.appendChild(el('h1', { text: 'Comment voulez-vous regarder la TV ?' }));
  head.appendChild(el('p', { text: 'Vous pourrez changer à tout moment dans Réglages.' }));
  root.appendChild(head);
  const box = el('div', { class: 'modes', 'data-zone': 'modes' });
  const cur = prefs.get('mode', null);
  MODES.forEach((m) => {
    const c = el('div', { class: 'mode glass f' + (m.id === (cur || 'simple') ? ' default' : '') });
    c.appendChild(illustration(m.id));
    c.appendChild(el('h2', { text: m.title }));
    c.appendChild(el('p', { text: m.text }));
    if (m.id === cur) c.appendChild(el('div', { class: 'rec', style: { color: '#ff4a55' }, html: icon('check') + '<span>Mode actuel</span>' }));
    else if (m.id === 'simple') c.appendChild(el('div', { class: 'rec', html: icon('check') + '<span>Recommandé</span>' }));
    c.__ok = () => {
      prefs.set('mode', m.id);
      if (m.id === 'receiver' && !prefs.get('receiverReady', false)) return app.reset('receiverSetup', { first: true });
      app.reset(m.id === 'simple' ? 'simple' : m.id === 'receiver' ? 'receiver' : 'advanced');
    };
    box.appendChild(c);
  });
  root.appendChild(box);
  root.appendChild(hints(p.change ? [['◀ ▶', 'Parcourir'], ['OK', 'Choisir'], ['back', 'Garder le mode actuel']] : [['◀ ▶', 'Parcourir'], ['OK', 'Choisir']]));
  return { el: root, enter() { const d = box.querySelector('.default') || box.firstChild; nav.focus(d); } };
});
