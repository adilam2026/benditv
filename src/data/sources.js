import { prefs, seal, open } from '../core/storage.js';
import { XtreamClient } from './xtream.js';
import { StalkerClient } from './stalker.js';
import { randomHex } from '../core/hash.js';
import { hostName } from '../core/util.js';
import { forgetPins } from './pins.js';
// Playlists et sources de l'utilisateur. Les identifiants sont chiffrés au repos.

export const TYPE_LABEL = { m3u: 'Playlist M3U', xtream: 'Compte Xtream', stalker: 'Portail MAC' };

export function listSources() { return prefs.get('sources', []); }
function save(list) { prefs.set('sources', list); }
export function activeId() { const l = listSources(); const a = prefs.get('activeSource', null); return l.some((s) => s.id === a) ? a : (l[0] && l[0].id) || null; }
export function setActive(id) { prefs.set('activeSource', id); }
export function getSource(id) { return listSources().find((s) => s.id === id) || null; }

/** Secrets déchiffrés d'une source (jamais journalisés, jamais affichés). */
export async function secretsOf(src) {
  return { url: src.url ? await open(src.url) : '', user: src.user ? await open(src.user) : '', pass: src.pass ? await open(src.pass) : '', mac: src.mac ? await open(src.mac) : '' };
}
export async function clientFor(src) {
  const s = await secretsOf(src);
  if (src.type === 'xtream') return new XtreamClient(s.url, s.user, s.pass);
  if (src.type === 'stalker') return new StalkerClient(s.url, s.mac);
  return null;
}

/** Vérifie puis enregistre une source. def : { type, name?, url, user?, pass?, mac?, epgUrl? }. */
export async function addSource(def, opts) {
  opts = opts || {};
  let account = null;
  if (def.type === 'xtream') account = await new XtreamClient(def.url, def.user, def.pass).authenticate();
  else if (def.type === 'stalker') { const c = new StalkerClient(def.url, def.mac); await c.token(true); account = await c.account(); }
  const src = {
    id: opts.id || 's' + randomHex(6), type: def.type,
    name: (def.name || '').trim() || (TYPE_LABEL[def.type] + ' · ' + hostName(def.url)),
    url: await seal(def.url), user: def.user ? await seal(def.user) : null, pass: def.pass ? await seal(def.pass) : null, mac: def.mac ? await seal(def.mac) : null,
    epgUrl: def.epgUrl ? await seal(def.epgUrl) : null,
    account, createdAt: Date.now(), origin: opts.origin || 'local',
  };
  const list = listSources().filter((s) => s.id !== src.id); list.push(src); save(list);
  if (!prefs.get('activeSource', null) || opts.activate !== false) setActive(src.id);
  return src;
}
export function renameSource(id, name) { save(listSources().map((s) => (s.id === id ? Object.assign({}, s, { name }) : s))); }
export function updateSource(id, patch) { save(listSources().map((s) => (s.id === id ? Object.assign({}, s, patch) : s))); }
export function removeSource(id) { forgetPins(id); save(listSources().filter((s) => s.id !== id)); if (prefs.get('activeSource') === id) prefs.remove('activeSource'); }
export function expiryOf(src) { return src && src.account && src.account.expiresAt ? src.account.expiresAt : 0; }
