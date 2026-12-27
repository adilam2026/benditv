import { parseUrl } from '../core/util.js';
const STREAM_PATH = ['live', 'movie', 'series'];
/** Reconnaît le type d'un lien collé (même logique que la version Android). */
export function detectLink(input) {
  let s = String(input || '').trim();
  if (!s) return null;
  if (s.indexOf('://') < 0) { if (s.indexOf('.') < 0 && s.indexOf(':') < 0) return null; s = 'http://' + s; }
  const u = parseUrl(s); if (!u) return null;
  const server = u.scheme + '://' + u.host;
  const segs = u.segments; const last = (segs[segs.length - 1] || '').toLowerCase();
  const user = u.query.username, pass = u.query.password;
  if ((last === 'get.php' || last === 'player_api.php' || last === 'xmltv.php') && user && pass) {
    return { type: 'xtream', url: server, username: user, password: pass, note: 'Lien Xtream reconnu : ajout comme compte Xtream (direct, films et séries).' };
  }
  if (segs.length >= 4 && STREAM_PATH.indexOf(segs[segs.length - 4].toLowerCase()) >= 0) {
    return { type: 'xtream', url: server, username: segs[segs.length - 3], password: segs[segs.length - 2], note: 'Lien de flux Xtream reconnu : ajout du compte complet.' };
  }
  if (segs.length === 3 && STREAM_PATH.indexOf(segs[0].toLowerCase()) < 0 && /^\d+(\.ts)?$/.test(segs[2])) {
    return { type: 'xtream', url: server, username: segs[0], password: segs[1], note: 'Lien de flux Xtream reconnu : ajout du compte complet.' };
  }
  const lower = s.toLowerCase();
  if (last === 'c' || lower.indexOf('stalker_portal') >= 0 || last === 'portal.php' || /\/c\/?$/.test(lower)) {
    return { type: 'stalker', url: s, note: "Adresse de portail reconnue : saisissez l'adresse MAC activée chez votre fournisseur." };
  }
  return { type: 'm3u', url: s, note: 'Playlist M3U.' };
}
