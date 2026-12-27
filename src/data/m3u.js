import { resolveUrl } from '../core/util.js';
// Analyseur M3U progressif (portage du M3uParser Android) : on lui donne le texte par morceaux.
export const DEFAULT_GROUP = 'Sans groupe';
const HLS_TAGS = ['#EXT-X-TARGETDURATION', '#EXT-X-STREAM-INF', '#EXT-X-MEDIA-SEQUENCE', '#EXT-X-PLAYLIST-TYPE', '#EXT-X-KEY', '#EXT-X-MAP', '#EXT-X-MEDIA:', '#EXT-X-I-FRAME-STREAM-INF', '#EXT-X-ENDLIST', '#EXT-X-PART'];
const SCHEMES = ['http', 'https', 'rtmp', 'rtsp', 'udp', 'rtp'];

export function parseAttributes(s) {
  const out = {}; let i = 0; const n = s.length;
  while (i < n) {
    while (i < n && (/\s/.test(s[i]) || s[i] === ',')) i++;
    const ks = i;
    while (i < n && s[i] !== '=' && !/\s/.test(s[i])) i++;
    const key = s.slice(ks, i);
    if (i >= n || s[i] !== '=') { if (i < n) i++; continue; }
    i++;
    let value;
    if (i < n && s[i] === '"') { const end = s.indexOf('"', i + 1); if (end < 0) { value = s.slice(i + 1); i = n; } else { value = s.slice(i + 1, end); i = end + 1; } }
    else { const st = i; while (i < n && !/\s/.test(s[i])) i++; value = s.slice(st, i); }
    if (key) out[key.toLowerCase()] = value;
  }
  return out;
}
function parseExtInf(line, lineNo) {
  const c = line.indexOf(':'); const body = c >= 0 ? line.slice(c + 1) : '';
  let q = false, comma = -1;
  for (let i = 0; i < body.length; i++) { const ch = body[i]; if (ch === '"') q = !q; else if (ch === ',' && !q) { comma = i; break; } }
  return { lineNo, attrs: parseAttributes(comma >= 0 ? body.slice(0, comma) : body), title: comma >= 0 ? body.slice(comma + 1).trim() : '' };
}

/** Crée un analyseur : feed(texte) autant de fois que nécessaire, puis end(). */
export function createM3uParser(baseUrl, onChannel) {
  const stats = { channels: 0, errors: 0, samples: [], headerEpgUrl: null, isHlsManifest: false };
  const error = (line, msg) => { stats.errors++; if (stats.samples.length < 20) stats.samples.push('Ligne ' + line + ' : ' + msg); };
  let rest = '', lineNo = 0, pending = null, looseUa = null, looseRef = null, looseGroup = null, sniffed = false, head = [];

  function consume(raw) {
    lineNo++;
    const line = (lineNo === 1 ? raw.replace(/^\uFEFF/, '') : raw).trim();
    if (!line) return;
    const up = line.slice(0, 12).toUpperCase();
    if (up.indexOf('#EXTM3U') === 0) {
      const a = parseAttributes(line.slice(7));
      const e = a['url-tvg'] || a['x-tvg-url'] || a['tvg-url'];
      if (e) stats.headerEpgUrl = e.split(',')[0].trim() || null;
    } else if (up.indexOf('#EXTINF') === 0) {
      if (pending) error(pending.lineNo, 'entrée #EXTINF sans lien de flux');
      pending = parseExtInf(line, lineNo); pending.group = looseGroup; pending.ua = looseUa; pending.ref = looseRef;
      looseGroup = looseUa = looseRef = null;
    } else if (up.indexOf('#EXTGRP:') === 0) {
      const g = line.slice(8).trim(); if (pending) pending.group = g; else looseGroup = g;
    } else if (up.indexOf('#EXTVLCOPT:') === 0) {
      const opt = line.slice(11).trim(); const eq = opt.indexOf('=');
      if (eq > 0) {
        const k = opt.slice(0, eq).trim().toLowerCase(), v = opt.slice(eq + 1).trim();
        if (k === 'http-user-agent') { if (pending) pending.ua = v; else looseUa = v; }
        if (k === 'http-referrer' || k === 'http-referer') { if (pending) pending.ref = v; else looseRef = v; }
      }
    } else if (line[0] === '#') { /* autres directives ignorées */ } else handleUrl(line);
  }
  function handleUrl(line) {
    const p = pending; pending = null;
    const url = resolveUrl(line.replace(/ /g, '%20'), baseUrl);
    if (!url) { error(lineNo, line.indexOf('://') >= 0 ? 'lien invalide' : 'lien relatif sans adresse de base'); return; }
    const scheme = url.slice(0, url.indexOf('://')).toLowerCase();
    if (SCHEMES.indexOf(scheme) < 0) { error(lineNo, 'protocole non pris en charge (' + scheme + ')'); return; }
    const a = p ? p.attrs : {};
    const name = ((p && p.title) || a['tvg-name'] || ('Chaîne ' + (stats.channels + 1))).trim();
    const group = (((p && p.group) || a['group-title'] || looseGroup || '') + '').trim() || DEFAULT_GROUP;
    const logo = a['tvg-logo'] ? resolveUrl(a['tvg-logo'].trim(), baseUrl) : null;
    onChannel({ name, group, logo, tvgId: (a['tvg-id'] || '').trim() || null, chno: parseInt(a['tvg-chno'], 10) || 0, url, ua: (p && p.ua) || a['user-agent'] || looseUa || null, ref: (p && p.ref) || a['referrer'] || looseRef || null });
    looseUa = looseRef = null; stats.channels++;
  }
  function sniff() {
    sniffed = true;
    if (head.some((l) => { const t = l.trim().toUpperCase(); return HLS_TAGS.some((h) => t.indexOf(h) === 0); })) { stats.isHlsManifest = true; return; }
    head.forEach(consume); head = null;
  }
  return {
    stats,
    feed(text) {
      if (stats.isHlsManifest) return;
      const lines = (rest + text).split(/\r?\n|\r/); rest = lines.pop();
      for (const l of lines) { if (!sniffed) { head.push(l); if (head.length >= 60) sniff(); } else if (!stats.isHlsManifest) consume(l); }
    },
    end() {
      if (rest) { if (!sniffed) head.push(rest); else consume(rest); rest = ''; }
      if (!sniffed) sniff();
      if (pending) error(pending.lineNo, 'entrée #EXTINF sans lien de flux');
      pending = null; return stats;
    },
  };
}
/** Classe une entrée M3U : direct, film ou épisode de série. */
export function kindOf(ch) {
  const u = ch.url.toLowerCase();
  if (/\/movie\//.test(u)) return 'movie';
  if (/\/series\//.test(u)) return 'series';
  if (/\.(mp4|mkv|avi|mov|m4v)(\?|$)/.test(u)) return /s\d{1,2}\s?e\d{1,3}/i.test(ch.name) ? 'series' : 'movie';
  return 'live';
}
