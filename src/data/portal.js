import { PORTAL_BASE, PORTAL_ENABLED, APP_VERSION } from '../core/config.js';
import { prefs, seal, open } from '../core/storage.js';
import { installId } from '../core/device.js';
// Client du portail commun tvplayerone.laplateforme.ma (contrat partagé Android / Samsung / LG,
// voir docs/contrat-portail.md). Les flux vidéo ne passent jamais par le portail.

function req(method, path, body, token, etag) {
  return new Promise((resolve, reject) => {
    const x = new XMLHttpRequest();
    x.open(method, PORTAL_BASE + '/api/v1' + path, true);
    x.timeout = 15000;
    x.setRequestHeader('Content-Type', 'application/json');
    if (token) x.setRequestHeader('Authorization', 'Bearer ' + token);
    if (etag) x.setRequestHeader('If-None-Match', etag);
    x.onload = () => { let j = null; try { j = x.responseText ? JSON.parse(x.responseText) : null; } catch (e) { /* corps vide */ } resolve({ status: x.status, body: j, etag: x.getResponseHeader('ETag') }); };
    x.onerror = x.ontimeout = () => reject(new Error('Portail injoignable.'));
    x.send(body ? JSON.stringify(body) : null);
  });
}
export const portalAvailable = () => PORTAL_ENABLED;

async function token(platformInfo) {
  const saved = prefs.get('portalToken', null);
  if (saved) return open(saved);
  const r = await req('POST', '/devices/register', Object.assign({ installId: installId(), appVersion: APP_VERSION }, platformInfo));
  if (r.status !== 200 && r.status !== 201) throw new Error('Enregistrement refusé par le portail (' + r.status + ').');
  prefs.set('portalToken', await seal(r.body.deviceToken));
  return r.body.deviceToken;
}
/** Code d'association temporaire + lien du QR (jeton à usage unique, sans aucun mot de passe). */
export async function pairing(platformInfo) {
  if (!PORTAL_ENABLED) throw new Error('portail-indisponible');
  const t = await token(platformInfo);
  const r = await req('POST', '/devices/pairing', {}, t);
  if (r.status === 401) { prefs.remove('portalToken'); throw new Error('Session de l’appareil expirée, nouvel essai.'); }
  if (r.status !== 200) throw new Error('Le portail n’a pas fourni de code (' + r.status + ').');
  return r.body; // { code, qrUrl, expiresAt }
}
/** Lit la configuration distante si elle a changé. Renvoie null si rien de nouveau. */
export async function pullConfig(platformInfo, opts) {
  if (!PORTAL_ENABLED) return null;
  const t = await token(platformInfo);
  const r = await req('GET', '/devices/config', null, t, opts && opts.force ? null : prefs.get('portalEtag', null));
  if (r.status === 304 || r.status === 204) return null;
  if (r.status !== 200 || !r.body) return null;
  if (r.etag) prefs.set('portalEtag', r.etag);
  return r.body;
}
export async function ack(platformInfo, version, status, message) {
  if (!PORTAL_ENABLED) return;
  try { const t = await token(platformInfo); await req('POST', '/devices/config/ack', { version, status, message: message || null }, t); } catch (e) { /* réessayé au prochain passage */ }
}
/** Vérification immédiate de la licence (variante soumise à licence seulement). */
export async function checkLicense(platformInfo) {
  if (!PORTAL_ENABLED) return null;
  const t = await token(platformInfo);
  const r = await req('POST', '/devices/license/check', {}, t);
  return r.status === 200 && r.body ? r.body.license || null : null;
}
