import { nav } from './ui/nav.js';
import { diag } from './player/diag.js';
import { player } from './player/index.js';
// Point d'entrée commun Samsung (Tizen) et LG (webOS).
import { app } from './ui/app.js';
import './ui/screens/setup.js';
import './ui/screens/detail.js';
import './ui/screens/player.js';
import './ui/screens/shells.js';
import './ui/panes/settings.js';
import './ui/screens/receiver.js';
import { startRemoteSync, platformInfo } from './data/remote.js';
import { isExpired, refreshLicense } from './data/license.js';

// Les téléviseurs 2020-2021 (Chromium 68 à 79) ne gèrent pas « gap » dans une boîte flexible :
// la classe no-flexgap active les marges de remplacement générées à la construction.
function flexGapSupported() {
  const d = document.createElement('div'); d.style.cssText = 'display:flex;flex-direction:column;gap:1px;position:absolute;visibility:hidden';
  d.appendChild(document.createElement('div')); d.appendChild(document.createElement('div'));
  document.body.appendChild(d); const ok = d.scrollHeight === 1; d.remove(); return ok;
}
if (!flexGapSupported()) document.documentElement.classList.add('no-flexgap');

window.addEventListener('error', (e) => { try { console.error('[TVPlayer One]', e.message); } catch (x) { /* rien */ } });
app.start().then(() => {
  const info = () => platformInfo(app.info, app.caps);
  startRemoteSync(info, () => {
    if (__LICENSED__ && isExpired()) { app.reset('expired'); return; }
    app.emit('source'); app.toast('Configuration mise à jour depuis le portail.', 2500);
  });
  if (__LICENSED__) refreshLicense(info()).then(() => { if (isExpired()) app.reset('expired'); }).catch(() => {});
}).catch((e) => {
  const s = document.getElementById('splash'); const sm = s && (s.querySelector('.m') || s); if (sm) sm.textContent = 'Démarrage impossible : ' + (e && e.message ? e.message : e);
});
window.__tvp1 = { app, player, diag, nav }; // accès aux mesures pour les tests automatisés
