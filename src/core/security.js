import { prefs } from './storage.js';
import { pbkdf2Hex, randomHex } from './hash.js';
// PIN administrateur (4 à 8 chiffres) : jamais stocké en clair, temporisation après 5 essais erronés
// (conservée après redémarrage), code de récupération propriétaire affiché une seule fois.
// Pas de PIN universel de secours.

const ITER = 4000; // compromis : vérification < 1 s sur un moteur JavaScript de téléviseur ancien
const K = 'pin';

export function hasPin() { return !!prefs.get(K, null); }
export function pinState() {
  const s = prefs.get('pinLock', { fails: 0, until: 0 });
  return { fails: s.fails, lockedFor: Math.max(0, Math.ceil((s.until - Date.now()) / 1000)) };
}
function hashOf(pin, salt) { return pbkdf2Hex(String(pin), salt, ITER); }

/** Définit le PIN. Renvoie un code de récupération à noter (8 caractères) ; seul son empreinte est gardée. */
export function setPin(pin) {
  if (!/^\d{4,8}$/.test(String(pin))) throw new Error('Le PIN doit contenir 4 à 8 chiffres.');
  const salt = randomHex(16);
  const recovery = randomHex(4).toUpperCase();
  const rsalt = randomHex(16);
  prefs.set(K, { salt, hash: hashOf(pin, salt), rsalt, rhash: hashOf(recovery, rsalt), at: Date.now() });
  prefs.set('pinLock', { fails: 0, until: 0 });
  return recovery.slice(0, 4) + '-' + recovery.slice(4);
}
export function clearPin() { prefs.remove(K); prefs.set('pinLock', { fails: 0, until: 0 }); prefs.set('recvProtect', false); }

/** Vérifie un PIN. { ok } ou { ok:false, lockedFor, left }. */
export function checkPin(pin) {
  const p = prefs.get(K, null); if (!p) return { ok: true };
  const st = prefs.get('pinLock', { fails: 0, until: 0 });
  if (st.until > Date.now()) return { ok: false, lockedFor: Math.ceil((st.until - Date.now()) / 1000) };
  if (hashOf(pin, p.salt) === p.hash) { prefs.set('pinLock', { fails: 0, until: 0 }); return { ok: true }; }
  st.fails++;
  let left = 5 - (st.fails % 5 || 5);
  if (st.fails % 5 === 0) { const step = Math.min(15 * 60, 30 * Math.pow(2, st.fails / 5 - 1)); st.until = Date.now() + step * 1000; left = 0; }
  prefs.set('pinLock', st);
  return { ok: false, left: st.until > Date.now() ? 0 : left, lockedFor: st.until > Date.now() ? Math.ceil((st.until - Date.now()) / 1000) : 0 };
}
/** Récupération par le propriétaire : le code noté à la création du PIN efface le PIN (aucun secret révélé). */
export function recoverWithCode(code) {
  const p = prefs.get(K, null); if (!p) return true;
  const st = prefs.get('pinLock', { fails: 0, until: 0 });
  if (st.until > Date.now()) return false;
  const c = String(code || '').toUpperCase().replace(/[^0-9A-F]/g, '');
  if (c.length === 8 && hashOf(c, p.rsalt) === p.rhash) { clearPin(); return true; }
  st.fails++; if (st.fails % 5 === 0) st.until = Date.now() + Math.min(15 * 60, 30 * Math.pow(2, st.fails / 5 - 1)) * 1000;
  prefs.set('pinLock', st); return false;
}
/** Session d'administration temporaire après un PIN correct (5 minutes). */
let adminUntil = 0;
export function openAdminSession() { adminUntil = Date.now() + 5 * 60e3; }
export function adminSession() { return Date.now() < adminUntil; }
export function closeAdminSession() { adminUntil = 0; }
