import { get, getJson, err } from './net.js';
import { parseUrl, withQuery, yearOf } from '../core/util.js';
// Client Xtream Codes (portage du XtreamClient Android).

export function normalizeServer(input) {
  let s = String(input || '').trim(); if (!s) return null;
  if (s.indexOf('://') < 0) s = 'http://' + s;
  const u = parseUrl(s); if (!u) return null;
  const segs = u.segments.filter((x) => !/\.php$/i.test(x));
  return u.scheme + '://' + u.host + (segs.length ? '/' + segs.map(encodeURIComponent).join('/') : '');
}
const str = (v) => (v === null || v === undefined ? null : typeof v === 'boolean' ? (v ? '1' : '0') : String(v));
const nz = (v) => { const s = str(v); return s && s.trim() ? s.trim() : null; };

export class XtreamClient {
  constructor(server, username, password) {
    this.base = normalizeServer(server);
    if (!this.base) throw err('format', 'Adresse du serveur Xtream invalide.');
    this.u = username; this.p = password;
  }
  api(action, extra) { return withQuery(this.base + '/player_api.php', Object.assign({ username: this.u, password: this.p, action: action || null }, extra || {})); }
  epgUrl() { return withQuery(this.base + '/xmltv.php', { username: this.u, password: this.p }); }
  path(kind, id, ext) { return this.base + '/' + kind + '/' + encodeURIComponent(this.u) + '/' + encodeURIComponent(this.p) + '/' + id + '.' + (ext || 'ts'); }
  liveUrl(id, ext) { return this.path('live', id, ext || 'ts'); }
  movieUrl(id, ext) { return this.path('movie', id, ext || 'mp4'); }
  episodeUrl(id, ext) { return this.path('series', id, ext || 'mp4'); }

  async authenticate() {
    const j = await getJson(this.api(null));
    const ui = j && j.user_info;
    if (!ui || str(ui.auth) !== '1') throw err('auth');
    const status = str(ui.status);
    if (status && status.toLowerCase() !== 'active') throw err('auth', 'Abonnement inactif (' + status + ').');
    return { expiresAt: (parseInt(str(ui.exp_date), 10) || 0) * 1000, maxConnections: parseInt(str(ui.max_connections), 10) || 0, status, serverTz: j.server_info && j.server_info.timezone };
  }
  async categories(kind) {
    const action = kind === 'movie' ? 'get_vod_categories' : kind === 'series' ? 'get_series_categories' : 'get_live_categories';
    const j = await getJson(this.api(action), { timeout: 30000 });
    return Array.isArray(j) ? j.map((c) => ({ id: str(c.category_id) || '', name: str(c.category_name) || '' })) : [];
  }
  async liveStreams() {
    const j = await getJson(this.api('get_live_streams'), { timeout: 60000 });
    if (!Array.isArray(j)) throw err('format', 'Réponse Xtream inattendue pour la liste des chaînes.');
    const out = [];
    for (const m of j) {
      const id = parseInt(str(m && m.stream_id), 10); if (!(id >= 0)) continue;
      out.push({ id, name: nz(m.name) || ('Chaîne ' + id), cat: str(m.category_id) || '', logo: nz(m.stream_icon), epg: nz(m.epg_channel_id), num: parseInt(str(m.num), 10) || 0, archive: str(m.tv_archive) === '1' });
    }
    return out;
  }
  /** Films d'une catégorie (chargement progressif : jamais tout le catalogue d'un coup). */
  async movies(catId, timeout) {
    const j = await getJson(this.api('get_vod_streams', catId != null ? { category_id: catId } : null), { timeout: timeout || 60000 });
    if (!Array.isArray(j)) return [];
    const out = [];
    for (const m of j) {
      const id = parseInt(str(m && m.stream_id), 10); if (!(id >= 0)) continue;
      const r = nz(m.rating);
      out.push({ id, name: nz(m.name) || ('Film ' + id), cat: str(m.category_id) || '', poster: nz(m.stream_icon), rating: r && r !== '0' ? r : null, ext: nz(m.container_extension) || 'mp4', added: (parseInt(str(m.added), 10) || 0) * 1000, year: nz(m.year) || yearOf(m.name), genre: nz(m.genre) });
    }
    return out;
  }
  async series(catId, timeout) {
    const j = await getJson(this.api('get_series', catId != null ? { category_id: catId } : null), { timeout: timeout || 60000 });
    if (!Array.isArray(j)) return [];
    const out = [];
    for (const m of j) {
      const id = parseInt(str(m && m.series_id), 10); if (!(id >= 0)) continue;
      const r = nz(m.rating); const rd = nz(m.releaseDate) || nz(m.release_date);
      out.push({ id, name: nz(m.name) || ('Série ' + id), cat: str(m.category_id) || '', poster: nz(m.cover), rating: r && r !== '0' ? r : null, plot: nz(m.plot), year: (rd && /^\d{4}/.test(rd) ? rd.slice(0, 4) : null) || yearOf(m.name), added: (parseInt(str(m.last_modified), 10) || 0) * 1000, genre: nz(m.genre) });
    }
    return out;
  }
  async seriesInfo(seriesId) {
    const j = await getJson(this.api('get_series_info', { series_id: seriesId }));
    const eps = []; if (!j) return { episodes: eps, info: {} };
    const push = (arr, seasonKey) => (Array.isArray(arr) ? arr : []).forEach((e) => {
      if (!e || e.id == null) return;
      const info = e.info || {}; const num = parseInt(str(e.episode_num), 10) || 0;
      eps.push({ id: str(e.id), season: parseInt(str(e.season), 10) || seasonKey, episode: num, title: nz(e.title) || ('Épisode ' + num), ext: nz(e.container_extension) || 'mp4', plot: nz(info.plot), image: nz(info.movie_image), duration: parseInt(str(info.duration_secs), 10) || 0 });
    });
    if (Array.isArray(j.episodes)) j.episodes.forEach((a, i) => push(a, i + 1));
    else if (j.episodes) Object.keys(j.episodes).forEach((k) => push(j.episodes[k], parseInt(k, 10) || 0));
    eps.sort((a, b) => a.season - b.season || a.episode - b.episode);
    const i = j.info || {};
    return { episodes: eps, info: { plot: nz(i.plot), cast: nz(i.cast), director: nz(i.director), genre: nz(i.genre), backdrop: Array.isArray(i.backdrop_path) ? nz(i.backdrop_path[0]) : nz(i.backdrop_path), rating: nz(i.rating) } };
  }
  async movieInfo(vodId) {
    const j = await getJson(this.api('get_vod_info', { vod_id: vodId }));
    const i = (j && j.info) || {};
    return { plot: nz(i.plot) || nz(i.description), cast: nz(i.cast) || nz(i.actors), director: nz(i.director), genre: nz(i.genre), duration: nz(i.duration), releaseDate: nz(i.releasedate) || nz(i.release_date), backdrop: Array.isArray(i.backdrop_path) ? nz(i.backdrop_path[0]) : nz(i.backdrop_path), rating: nz(i.rating), video: i.video || null, audio: i.audio || null };
  }
  /** Programme court d'une chaîne (maintenant / ensuite), titres en base64. */
  async shortEpg(streamId, limit) {
    const j = await getJson(this.api('get_short_epg', { stream_id: streamId, limit: limit || 4 }), { timeout: 8000 });
    const list = (j && j.epg_listings) || [];
    return list.map((e) => ({ title: b64(e.title), desc: b64(e.description), start: (parseInt(str(e.start_timestamp), 10) || 0) * 1000, end: (parseInt(str(e.stop_timestamp), 10) || 0) * 1000 })).filter((e) => e.start && e.end);
  }
}
export function b64(s) {
  if (!s) return '';
  try { return decodeURIComponent(escape(atob(String(s)))); } catch (e) { return String(s); }
}
export { get };
