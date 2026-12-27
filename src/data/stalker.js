import { get, err } from './net.js';
import { md5Hex } from '../core/hash.js';
import { parseUrl, withQuery } from '../core/util.js';
// Portail MAC (Stalker/Ministra). Limite propre aux applications web TV : les en-têtes Cookie et
// User-Agent ne peuvent pas être imposés par le code JavaScript. Les portails qui les exigent
// refuseront la connexion ; la version Android reste la référence pour ces portails.

const MAC_RE = /^([0-9A-Fa-f]{2})([:-]?)([0-9A-Fa-f]{2})\2([0-9A-Fa-f]{2})\2([0-9A-Fa-f]{2})\2([0-9A-Fa-f]{2})\2([0-9A-Fa-f]{2})$/;
export function normalizeMac(input) {
  const m = MAC_RE.exec(String(input || '').trim()); if (!m) return null;
  return [1, 3, 4, 5, 6, 7].map((i) => m[i].toUpperCase()).join(':');
}
export function normalizePortal(input) {
  let s = String(input || '').trim(); if (!s) return null;
  if (s.indexOf('://') < 0) s = 'http://' + s;
  const u = parseUrl(s); if (!u) return null;
  const segs = u.segments.slice();
  while (segs.length && (segs[segs.length - 1] === 'c' || /\.php$/.test(segs[segs.length - 1]) || segs[segs.length - 1] === 'server')) segs.pop();
  return u.scheme + '://' + u.host + (segs.length ? '/' + segs.join('/') : '');
}
export const snFromMac = (mac) => md5Hex(mac).toUpperCase().slice(0, 13);
export function cleanCmd(cmd) {
  const p = String(cmd || '').trim().split(' ').filter(Boolean);
  for (const x of p) if (/^(https?:\/\/|rtmp|udp)/.test(x)) return x;
  return null;
}
const TOKENS = {};
const TTL = 10 * 60000;

export class StalkerClient {
  constructor(portal, mac) {
    this.mac = normalizeMac(mac); if (!this.mac) throw err('format', 'Adresse MAC invalide (format 00:1A:79:XX:XX:XX).');
    this.base = normalizePortal(portal); if (!this.base) throw err('format', 'Adresse du portail invalide.');
    const a = this.base + '/server/load.php', b = this.base + '/portal.php';
    this.endpoints = this.base.indexOf('stalker_portal') >= 0 ? [a, b] : [b, a];
    this.key = this.base + '|' + this.mac;
    this.endpoint = (TOKENS[this.key] && TOKENS[this.key].ep) || this.endpoints[0];
  }
  async call(params, token) {
    const url = withQuery(this.endpoint, Object.assign({}, params, { JsHttpRequest: '1-xml', mac: this.mac }));
    const headers = { 'X-User-Agent': 'Model: MAG250; Link: WiFi' };
    if (token) headers.Authorization = 'Bearer ' + token;
    const r = await get(url, { headers, timeout: 20000 });
    let j; try { j = JSON.parse(r.text); } catch (e) { throw err('format', "Réponse du portail illisible : est-ce bien l'adresse du portail ?"); }
    const js = j && j.js;
    return Array.isArray(js) ? { data: js } : (js && typeof js === 'object' ? js : { value: js });
  }
  async token(force) {
    const t = TOKENS[this.key];
    if (!force && t && Date.now() - t.at < TTL) { this.endpoint = t.ep; return t.token; }
    let last = null;
    for (const ep of this.endpoints) {
      this.endpoint = ep;
      try {
        const js = await this.call({ type: 'stb', action: 'handshake', token: '', prehash: '0' });
        if (js.token) {
          try { await this.call({ type: 'stb', action: 'get_profile', hd: '1', sn: snFromMac(this.mac), stb_type: 'MAG250', image_version: '218', video_out: 'hdmi', auth_second_step: '1', hw_version: '1.7-BD-00', not_valid_token: '0', api_signature: '262', num_banks: '2' }, js.token); } catch (e) { /* profil facultatif */ }
          TOKENS[this.key] = { token: js.token, at: Date.now(), ep };
          return js.token;
        }
      } catch (e) { last = e; }
    }
    throw last && last.kind === 'auth' ? last : err('auth', 'Portail : connexion refusée. Ce portail exige peut-être des en-têtes que les téléviseurs ne permettent pas d’envoyer.');
  }
  async withToken(params) {
    const t = await this.token();
    try { return await this.call(params, t); } catch (e) { if (e.kind === 'auth') return this.call(params, await this.token(true)); throw e; }
  }
  async account() {
    try { const js = await this.withToken({ type: 'account_info', action: 'get_main_info' }); const d = Date.parse(String(js.end_date || js.phone || '').replace(' ', 'T')); return { expiresAt: isNaN(d) ? 0 : d, status: js.tariff_plan || null }; } catch (e) { return { expiresAt: 0, status: null }; }
  }
  async genres() {
    const js = await this.withToken({ type: 'itv', action: 'get_genres' });
    return (js.data || []).filter((g) => g && g.id != null && g.id !== '*').map((g) => ({ id: String(g.id), name: String(g.title || '') }));
  }
  async channels() {
    const js = await this.withToken({ type: 'itv', action: 'get_all_channels' });
    const list = js.data; if (!Array.isArray(list)) throw err('format', "Le portail n'a renvoyé aucune chaîne.");
    return list.filter((m) => m && m.id != null && m.cmd).map((m) => ({ id: String(m.id), name: String(m.name || ('Chaîne ' + m.id)), num: parseInt(m.number, 10) || 0, cmd: String(m.cmd), logo: /^http/.test(m.logo || '') ? m.logo : null, cat: String(m.tv_genre_id || ''), epg: m.xmltv_id || null }));
  }
  async createLink(cmd) {
    const js = await this.withToken({ type: 'itv', action: 'create_link', cmd, series: '', forced_storage: '0', disable_ad: '0', download: '0' });
    const link = cleanCmd(js.cmd || cmd); if (!link) throw err('format', "Le portail n'a pas fourni de lien pour cette chaîne.");
    return link;
  }
}
