import { player } from '../player/index.js';
import { liveUrl, movieUrl, episodeUrl } from '../data/media.js';
import { setLastChannel, pushHistory } from '../data/library.js';
import { app } from './app.js';
// Lancement des lectures : une seule à la fois (règle du fournisseur sur les connexions simultanées).

export const now = { src: null, ch: null, item: null, kind: null };

/** Lance une chaîne du direct, sauf si elle est déjà en cours (aperçu → plein écran sans reconnexion). */
export function playChannel(src, ch, opts) {
  opts = opts || {};
  if (now.kind === 'live' && now.src && now.src.id === src.id && now.ch && now.ch.k === ch.k && player.cur && !opts.force) return false;
  now.src = src; now.ch = ch; now.item = null; now.kind = 'live';
  setLastChannel(src.id, ch.k);
  pushHistory({ src: src.id, k: ch.k, kind: 'live', title: ch.n, poster: ch.logo || null });
  player.play({ key: src.id + '|' + ch.k, title: ch.n, live: true, ua: ch.ua, resolve: () => liveUrl(src, ch) });
  app.emit('nowplaying');
  return true;
}
/** Film ou épisode. item : { id, name, poster, ext, url } ; ep facultatif pour une série. */
export function playVod(src, item, opts) {
  opts = opts || {};
  const ep = opts.episode || null;
  const k = ep ? 'ep:' + (ep.id) : 'mv:' + item.id;
  now.src = src; now.ch = null; now.item = { item, ep, k }; now.kind = ep ? 'series' : 'movie';
  pushHistory({ src: src.id, k, kind: now.kind, title: ep ? item.name + ' · ' + epLabel(ep) : item.name, poster: item.poster || null, ref: { item: slim(item), ep: ep || null } });
  player.play({ key: src.id + '|' + k, title: ep ? item.name + ' · ' + epLabel(ep) : item.name, live: false, startAt: opts.startAt || 0, resolve: () => (ep ? episodeUrl(src, ep) : movieUrl(src, item)) });
  app.emit('nowplaying');
  return k;
}
export function stopPlayback() { now.src = null; now.ch = null; now.item = null; now.kind = null; player.stop(); app.emit('nowplaying'); }
export function epLabel(ep) { return 'S' + pad2(ep.season) + 'E' + pad2(ep.episode) + (ep.title && !/^Épisode \d+$/.test(ep.title) ? ' · ' + ep.title : ''); }
function pad2(n) { return n < 10 ? '0' + n : String(n); }
const slim = (x) => ({ id: x.id, name: x.name, poster: x.poster, ext: x.ext, url: x.url, year: x.year, kind: x.kind });
