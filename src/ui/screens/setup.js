import { el, clear } from '../../core/util.js';
import { prefs } from '../../core/storage.js';
import { app, registerScreen } from '../app.js';
import { nav } from '../nav.js';
import { icon } from '../icons.js';
import { brand, clock, button, hints } from '../components.js';
import { addSource, listSources } from '../../data/sources.js';
import { detectLink } from '../../data/link.js';
import { displayId } from '../../core/device.js';
import { portalAvailable } from '../../data/portal.js';
import { DEMO } from '../../core/config.js';
// Premier lancement : ajout d'une playlist (sur le téléviseur ou depuis le téléphone), puis choix du mode.

const POSITIONING = 'TVPlayer One est un lecteur multimédia. Il ne fournit aucune chaîne ni aucun contenu : vous utilisez vos propres playlists et sources autorisées.';

registerScreen('welcome', () => {
  const root = el('div', { class: 'screen' });
  const head = el('div', { class: 'center-head' }); head.appendChild(brand());
  head.appendChild(el('p', { text: 'Ajoutez votre playlist pour commencer.' })); root.appendChild(head);
  const box = el('div', { class: 'welcome-cards' });
  const card = (ic, title, text, onOk) => {
    const c = el('div', { class: 'mode f', html: icon(ic) + '<h2></h2><p></p>' });
    c.querySelector('h2').textContent = title; c.querySelector('p').textContent = text; c.__ok = onOk; return c;
  };
  box.appendChild(card('keypad', 'Saisir sur le téléviseur', 'Lien M3U, compte Xtream ou portail MAC, avec la télécommande.', () => app.go('addsource')));
  box.appendChild(card('qr', 'Depuis mon téléphone', portalAvailable() ? 'Scannez un QR code et saisissez la playlist sur votre téléphone.' : "Disponible dès la mise en ligne du portail TVPlayer One.", () => app.go('pairing')));
  if (DEMO) box.appendChild(card('play', 'Playlist de démonstration', 'Quelques flux libres de droits pour essayer l’application.', async () => {
    try { await addSource({ type: 'm3u', url: DEMO, name: 'Démonstration' }); app.route(); } catch (e) { app.toast(e.message); }
  }));
  root.appendChild(box);
  const foot = el('div', { style: { position: 'absolute', left: '120px', right: '120px', bottom: '34px', textAlign: 'center' } });
  foot.appendChild(el('div', { class: 'small sec', text: POSITIONING }));
  foot.appendChild(el('div', { class: 'small', style: { marginTop: '10px' }, html: 'Identifiant de ce téléviseur : <b></b>' }));
  foot.lastChild.querySelector('b').textContent = displayId();
  root.appendChild(foot);
  return { el: root };
});

/** Formulaire d'ajout : M3U, Xtream ou portail MAC. Les identifiants sont chiffrés sur le téléviseur. */
registerScreen('addsource', (p) => {
  const root = el('div', { class: 'screen' });
  const title = el('div', { style: { position: 'absolute', left: '60px', top: '30px' } });
  title.appendChild(el('h1', { text: p.edit ? 'Modifier la playlist' : 'Ajouter une playlist' }));
  title.appendChild(el('div', { class: 'small sec', style: { marginTop: '6px' }, text: 'Choisissez le type, puis appuyez sur OK dans chaque champ pour ouvrir le clavier.' }));
  root.appendChild(title);
  const panel = el('div', { class: 'panel', style: { position: 'absolute', left: '60px', top: '96px', width: '520px', bottom: '30px' } });
  root.appendChild(panel);
  const side = el('div', { style: { position: 'absolute', left: '610px', right: '50px', top: '96px' } });
  side.appendChild(el('div', { class: 'small sec', text: POSITIONING }));
  side.appendChild(el('div', { class: 'small sec', style: { marginTop: '14px' }, text: 'Vos identifiants restent sur ce téléviseur, chiffrés. Ils ne sont jamais affichés en clair ni envoyés ailleurs qu’à votre serveur.' }));
  root.appendChild(side);
  let type = 'm3u';
  const seg = el('div', { class: 'seg', 'data-zone': 'seg' });
  const fields = el('div', { 'data-zone': 'fields' });
  const status = el('div', { class: 'small', style: { minHeight: '18px', margin: '4px 0 10px' } });
  const inputs = {};
  const TYPES = [['m3u', 'Lien M3U'], ['xtream', 'Xtream'], ['stalker', 'Portail MAC']];
  TYPES.forEach(([id, label]) => { const b = el('div', { class: 'pill f', text: label }); b.__ok = () => { type = id; draw(); }; b.dataset.t = id; seg.appendChild(b); });
  function field(key, label, ph, kind) {
    const f = el('div', { class: 'field' }); f.appendChild(el('label', { text: label }));
    const i = el('input', { class: 'input f', type: kind || 'text', placeholder: ph || '', autocomplete: 'off', spellcheck: 'false' });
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
  const actions = el('div', { style: { display: 'flex', gap: '10px' } });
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
  if (listSources().length || p.fromSettings) actions.appendChild(button('Annuler', () => app.back()));
  panel.appendChild(actions);
  draw();
  return { el: root, enter() { nav.enterZone(seg); } };
});

/** Choix du mode au premier lancement : trois cartes, pas de bouton Continuer ; « Changer de mode » dans Réglages. */
export const MODES = [
  { id: 'simple', ic: 'grid', title: 'Simplifié', text: 'Quatre grandes icônes : Direct, Films, Séries et Recherche. Idéal pour toute la famille.' },
  { id: 'advanced', ic: 'film', title: 'Avancé', text: 'Interface cinéma avec menu fixe à gauche, accueil, favoris, guide TV et réglages complets.' },
  { id: 'receiver', ic: 'tv', title: 'Récepteur', text: 'Comme un décodeur : la dernière chaîne en plein écran, zapping et numéros, réglages protégés par PIN.' },
];
registerScreen('mode', (p) => {
  const root = el('div', { class: 'screen' });
  const head = el('div', { class: 'center-head' }); head.appendChild(brand());
  head.appendChild(el('p', { text: p.change ? 'Choisissez le nouveau mode d’affichage.' : 'Comment souhaitez-vous utiliser TVPlayer One ?' })); root.appendChild(head);
  const box = el('div', { class: 'modes', 'data-zone': 'modes' });
  const cur = prefs.get('mode', null);
  MODES.forEach((m) => {
    const c = el('div', { class: 'mode f' + (m.id === (cur || 'advanced') ? ' default' : ''), html: icon(m.ic) + '<h2></h2><p></p>' });
    c.querySelector('h2').textContent = m.title; c.querySelector('p').textContent = m.text;
    c.__ok = () => {
      prefs.set('mode', m.id);
      if (m.id === 'receiver' && !prefs.get('receiverReady', false)) return app.reset('receiverSetup', { first: true });
      app.reset(m.id === 'simple' ? 'simple' : m.id === 'receiver' ? 'receiver' : 'advanced');
    };
    box.appendChild(c);
  });
  root.appendChild(box);
  root.appendChild(el('div', { class: 'small sec', style: { position: 'absolute', left: 0, right: 0, bottom: '60px', textAlign: 'center' }, text: 'Vous pourrez changer de mode à tout moment dans Réglages.' }));
  if (p.change) root.appendChild(hints([['back', 'garder le mode actuel']]));
  return { el: root, enter() { const d = box.querySelector('.default') || box.firstChild; nav.focus(d); } };
});
void clock;
