// Serveur de test local : sert l'application construite (dist/web) et simule un fournisseur Xtream / M3U
// avec des mires générées par make-media.sh. Limite volontairement les connexions simultanées à 1 par
// compte, comme beaucoup de fournisseurs, pour vérifier que l'application n'en ouvre jamais deux.
import http from 'node:http';
import { createReadStream, readFileSync, statSync, existsSync } from 'node:fs';
import { join, extname } from 'node:path';

const FX = process.env.FX || '/tmp/tvp-fx';
const WEB = process.env.WEB || new URL('../../dist/web', import.meta.url).pathname;
const PORT = +(process.env.PORT || 8099);
const USER = 'demo', PASS = 'essai';
const CH = [
  { id: 101, name: 'Mire SD', file: 'sd576', cat: '1', num: 1, dur: 30 },
  { id: 102, name: 'Mire HD 720', file: 'hd720', cat: '1', num: 2, dur: 30 },
  { id: 103, name: 'Mire Full HD 50 i/s', file: 'fhd1080p50', cat: '2', num: 3, dur: 30 },
  { id: 104, name: 'Mire Full HD entrelacée', file: 'fhd1080i', cat: '2', num: 4, dur: 30 },
  { id: 105, name: 'Mire 4K UHD', file: 'uhd2160', cat: '3', num: 5, dur: 20 },
  { id: 106, name: 'Serveur lent (4 s)', file: 'hd720', cat: '4', num: 6, dur: 30, delay: 4000 },
  { id: 107, name: 'Coupure toutes les 6 s', file: 'hd720', cat: '4', num: 7, dur: 30, cut: 6000 },
  { id: 108, name: 'Chaîne hors service', file: null, cat: '4', num: 8 },
];
for (let i = 0; i < 1200; i++) CH.push({ id: 1000 + i, name: 'Chaîne de charge ' + (i + 1), file: 'sd576', cat: '5', num: 100 + i, dur: 30 });
const CATS = [{ category_id: '1', category_name: 'Mires SD et HD' }, { category_id: '2', category_name: 'Mires Full HD' }, { category_id: '3', category_name: 'Mires 4K' }, { category_id: '4', category_name: 'Cas difficiles' }, { category_id: '5', category_name: 'Charge (1 200 chaînes)' }];
const MOVIES = []; for (let i = 0; i < 300; i++) MOVIES.push({ stream_id: 5000 + i, name: 'Film de test ' + (i + 1), category_id: String(1 + (i % 6)), container_extension: 'mp4', added: String(1735000000 + i * 3600), rating: '7', stream_icon: '' });
const VCATS = ['Action', 'Comédie', 'Documentaire', 'Famille', 'Drame', 'Science-fiction'].map((n, i) => ({ category_id: String(i + 1), category_name: n }));
const SERIES = []; for (let i = 0; i < 40; i++) SERIES.push({ series_id: 7000 + i, name: 'Série de test ' + (i + 1), category_id: String(1 + (i % 3)), cover: '', rating: '8', last_modified: String(1735000000 + i) });
const SCATS = ['Policier', 'Animation', 'Découverte'].map((n, i) => ({ category_id: String(i + 1), category_name: n }));

/** Libellés longs (test de mise en page) : nom de chaîne, bouquet et programme qui ne tiennent pas sur une ligne. */
let LONG = false;
/** Noms de bouquets réalistes (pays et thèmes) pour les tests des Bouquets favoris. */
export function liveNames(names) { names.forEach((n, i) => { if (CATS[i]) CATS[i].category_name = n; }); }
export function longNames() {
  LONG = true;
  CH[1].name = 'Chaîne Internationale d\'Information Continue Édition Spéciale HD';
  CATS[1].category_name = 'Documentaires, Découverte et Grands Reportages du Monde';
}
export const stats = { open: 0, maxOpen: 0, refused: 0, opened: [], requests: 0, api: {}, apiOpen: 0, apiMax: 0, posters: 0 };

/**
 * Gros catalogue (test des Films et Séries) : 480 catégories de films dans l'ordre du serveur, dont des noms arabes,
 * des noms très longs et quelques catégories vides ; 30 000 films ; 120 catégories et 6 000 séries.
 */
const AR_CATS = ['أفلام مغربية', 'أفلام عربية', 'أفلام مصرية كلاسيكية', 'أفلام هندية مدبلجة', 'أفلام تركية', 'أفلام أكشن', 'أفلام كوميدية', 'أفلام وثائقية', 'أفلام الأطفال والعائلة', 'أفلام رمضان ٢٠٢٦'];
export function bigCatalog(base) {
  const B = base || ('http://localhost:' + PORT);
  const vc = [];
  for (let i = 0; i < 480; i++) {
    let n = i < AR_CATS.length ? AR_CATS[i] : i % 37 === 5 ? 'FR| Films français — Grands classiques du cinéma restaurés en haute définition (' + i + ')' : ['FR|', 'MA|', 'AR|', 'EN|', 'DE|', 'ES|', 'IT|', 'TR|'][i % 8] + ' Catégorie ' + (i + 1);
    if (i === 12) n = 'MA| Films marocains';
    vc.push({ category_id: String(1000 + i), category_name: n });
  }
  VCATS.splice(0, VCATS.length, ...vc);
  const mv = [];
  for (let i = 0; i < 30000; i++) {
    const c = i % 470; // les 10 dernières catégories restent vides
    const name = c < AR_CATS.length && i % 3 === 0 ? 'فيلم رقم ' + (i + 1) + ' (' + (1990 + (i % 36)) + ')' : 'Film ' + (i + 1) + (i % 11 === 0 ? ' : une histoire au titre particulièrement long pour tester l\u2019affichage' : '');
    mv.push({ stream_id: 100000 + i, name, category_id: String(1000 + c), container_extension: 'mp4', added: String(1760000000 + i * 1200), rating: '7', year: String(1990 + (i % 36)), stream_icon: B + '/poster/' + (100000 + i) + '.svg' });
  }
  MOVIES.splice(0, MOVIES.length, ...mv);
  const sc = []; for (let i = 0; i < 120; i++) sc.push({ category_id: String(2000 + i), category_name: i < 3 ? AR_CATS[i].replace('أفلام', 'مسلسلات') : 'Séries ' + (i + 1) });
  SCATS.splice(0, SCATS.length, ...sc);
  const sr = []; for (let i = 0; i < 6000; i++) sr.push({ series_id: 300000 + i, name: 'Série ' + (i + 1), category_id: String(2000 + (i % 120)), cover: B + '/poster/' + (300000 + i) + '.svg', rating: '8', last_modified: String(1760000000 + i * 600), releaseDate: String(2000 + (i % 26)) + '-01-01' });
  SERIES.splice(0, SERIES.length, ...sr);
}
if (process.env.BIGVOD) bigCatalog();
const API_DELAY = +(process.env.API_DELAY || 0);
const live = new Set();

function json(res, o) { const b = JSON.stringify(o); res.writeHead(200, { 'content-type': 'application/json', 'access-control-allow-origin': '*' }); res.end(b); }
function epg(id) { const now = Math.floor(Date.now() / 1000); const s = now - (now % 1800); const b64 = (t) => Buffer.from(t).toString('base64'); return { epg_listings: [0, 1, 2, 3, 4, 5].map((k) => ({ id: String(k), title: b64(LONG ? 'Le grand magazine de l\'actualité internationale, en direct et en public — partie ' + (k + 1) : 'Programme ' + (k + 1) + ' de la chaîne ' + id), description: b64(LONG ? 'Un long résumé de programme pour vérifier que le texte reste lisible : il passe à la ligne entre les mots, jamais au milieu d\'un mot, et il est coupé proprement au bout de deux lignes avec des points de suspension.' : 'Description de test.'), start_timestamp: String(s + k * 1800), stop_timestamp: String(s + (k + 1) * 1800) })) }; }

function api(q, res) {
  if (q.get('username') !== USER || q.get('password') !== PASS) return json(res, { user_info: { auth: 0 } });
  const a = q.get('action');
  if (!a) return json(res, { user_info: { auth: 1, username: USER, status: 'Active', exp_date: String(Math.floor(Date.now() / 1000) + 90 * 86400), max_connections: '1', active_cons: String(stats.open) }, server_info: { url: 'localhost', port: String(PORT), server_protocol: 'http', timezone: 'Africa/Casablanca' } });
  if (a === 'get_live_categories') return json(res, CATS);
  if (a === 'get_live_streams') return json(res, CH.map((c) => ({ num: c.num, name: c.name, stream_id: c.id, category_id: c.cat, stream_icon: '', epg_channel_id: 'ch' + c.id, tv_archive: 0 })));
  if (a === 'get_vod_categories') return json(res, VCATS);
  if (a === 'get_vod_streams') { const c = q.get('category_id'); return json(res, c ? MOVIES.filter((m) => m.category_id === c) : MOVIES); }
  if (a === 'get_series_categories') return json(res, SCATS);
  if (a === 'get_series') { const c = q.get('category_id'); return json(res, c ? SERIES.filter((m) => m.category_id === c) : SERIES); }
  if (a === 'get_vod_info') return json(res, { info: { plot: 'Mire de test de 60 secondes, 1920×1080, 24 i/s.', genre: 'Test', duration_secs: 60, releasedate: '2026-12-27' }, movie_data: { stream_id: q.get('vod_id'), container_extension: 'mp4' } });
  if (a === 'get_series_info') { const eps = {}; [1, 2].forEach((s) => { eps[s] = [1, 2, 3, 4].map((e) => ({ id: String(s * 100 + e), episode_num: e, season: s, title: 'Épisode ' + e, container_extension: 'mp4', info: { plot: 'Épisode de test.', duration_secs: 60 } })); }); return json(res, { info: { name: 'Série', plot: 'Série de test.' }, episodes: eps }); }
  if (a === 'get_short_epg') return json(res, epg(q.get('stream_id')));
  return json(res, []);
}

/** Flux du direct : la mire en boucle, envoyée au rythme de son débit (comme un vrai direct). */
function streamLive(req, res, ch) {
  if (live.size >= 1) { stats.refused++; res.writeHead(403); return res.end('Max connections reached'); }
  const token = {}; live.add(token); stats.open = live.size; stats.maxOpen = Math.max(stats.maxOpen, live.size); stats.opened.push({ id: ch.id, at: Date.now() });
  const done = () => { if (live.delete(token)) stats.open = live.size; };
  req.on('close', done); res.on('close', done);
  const go = () => {
    if (res.destroyed) return done();
    const f = join(FX, ch.file + '.ts'); const size = statSync(f).size; const bps = size / ch.dur; const t0 = Date.now(); let sent = 0; const burst = bps * 2;
    res.writeHead(200, { 'content-type': 'video/mp2t', 'access-control-allow-origin': '*', 'cache-control': 'no-cache' });
    const pump = () => {
      if (res.destroyed) return done();
      const allowed = burst + bps * (Date.now() - t0) / 1000;
      if (ch.cut && Date.now() - t0 > ch.cut) { res.destroy(); return done(); }
      if (sent >= allowed) return setTimeout(pump, 40);
      const s = createReadStream(f, { start: sent % size, end: Math.min(size - 1, (sent % size) + 188 * 700 - 1) });
      s.on('data', (d) => { sent += d.length; res.write(d); }); s.on('end', () => setImmediate(pump)); s.on('error', () => { res.destroy(); done(); });
    };
    pump();
  };
  ch.delay ? setTimeout(go, ch.delay) : go();
}
function serveFile(req, res, f, type) {
  if (!existsSync(f)) { res.writeHead(404); return res.end(); }
  const size = statSync(f).size; const range = /bytes=(\d+)-(\d*)/.exec(req.headers.range || '');
  const h = { 'content-type': type, 'accept-ranges': 'bytes', 'access-control-allow-origin': '*' };
  if (range) { const a = +range[1], b = range[2] ? +range[2] : size - 1; res.writeHead(206, Object.assign(h, { 'content-range': 'bytes ' + a + '-' + b + '/' + size, 'content-length': b - a + 1 })); return createReadStream(f, { start: a, end: b }).pipe(res); }
  res.writeHead(200, Object.assign(h, { 'content-length': size })); createReadStream(f).pipe(res);
}
const TYPES = { '.html': 'text/html; charset=utf-8', '.js': 'text/javascript', '.css': 'text/css', '.png': 'image/png', '.woff2': 'font/woff2', '.json': 'application/json' };

export function start(port) {
  const srv = http.createServer((req, res) => {
    stats.requests++;
    const u = new URL(req.url, 'http://x'); const p = u.pathname; let m;
    if (p === '/player_api.php') {
      const a = u.searchParams.get('action') || 'login'; stats.api[a] = (stats.api[a] || 0) + 1;
      stats.apiOpen++; stats.apiMax = Math.max(stats.apiMax, stats.apiOpen); res.on('finish', () => { stats.apiOpen--; });
      return API_DELAY ? setTimeout(() => api(u.searchParams, res), API_DELAY) : api(u.searchParams, res);
    }
    m = /^\/poster\/(\d+)\.svg$/.exec(p);
    if (m) {
      stats.posters++; const h = (+m[1] * 47) % 360;
      res.writeHead(200, { 'content-type': 'image/svg+xml', 'cache-control': 'max-age=86400', 'access-control-allow-origin': '*' });
      return res.end('<svg xmlns="http://www.w3.org/2000/svg" width="200" height="300"><defs><linearGradient id="g" x1="0" y1="0" x2="0" y2="1"><stop offset="0" stop-color="hsl(' + h + ',45%,38%)"/><stop offset="1" stop-color="hsl(' + ((h + 40) % 360) + ',50%,14%)"/></linearGradient></defs><rect width="200" height="300" fill="url(#g)"/><circle cx="150" cy="70" r="46" fill="rgba(255,255,255,.12)"/><rect x="18" y="226" width="120" height="10" rx="5" fill="rgba(255,255,255,.55)"/><rect x="18" y="246" width="80" height="8" rx="4" fill="rgba(255,255,255,.3)"/></svg>');
    }
    m = /^\/live\/([^/]+)\/([^/]+)\/(\d+)\.(ts|m3u8)$/.exec(p);
    if (m) { if (m[1] !== USER || m[2] !== PASS) { res.writeHead(401); return res.end(); } const ch = CH.find((c) => c.id === +m[3]); if (!ch || !ch.file) { res.writeHead(404); return res.end(); } return streamLive(req, res, ch); }
    m = /^\/(movie|series)\/[^/]+\/[^/]+\/(\d+)\.mp4$/.exec(p);
    if (m) return serveFile(req, res, join(FX, 'film.mp4'), 'video/mp4');
    if (p === '/playlist.m3u') { const base = 'http://' + (req.headers.host || ('localhost:' + (port || PORT))); res.writeHead(200, { 'content-type': 'audio/x-mpegurl', 'access-control-allow-origin': '*' }); return res.end('#EXTM3U\n' + CH.slice(0, 8).map((c) => '#EXTINF:-1 tvg-id="ch' + c.id + '" tvg-chno="' + c.num + '" group-title="' + CATS.find((k) => k.category_id === c.cat).category_name + '",' + c.name + '\n' + base + '/live/' + USER + '/' + PASS + '/' + c.id + '.ts').join('\n') + '\n'); }
    if (p === '/__stats') return json(res, stats);
    if (p === '/__reset') { stats.maxOpen = stats.open; stats.refused = 0; stats.opened = []; stats.api = {}; stats.apiMax = stats.apiOpen; stats.posters = 0; return json(res, stats); }
    const f = join(WEB, p === '/' ? 'index.html' : decodeURIComponent(p));
    if (!f.startsWith(WEB)) { res.writeHead(403); return res.end(); }
    return serveFile(req, res, f, TYPES[extname(f)] || 'application/octet-stream');
  });
  return new Promise((r) => srv.listen(port || PORT, process.env.HOST || '127.0.0.1', () => r(srv)));
}
if (process.argv[1] && process.argv[1].endsWith('server.mjs')) start().then(() => console.log('Serveur de test sur le port ' + PORT + (process.env.HOST ? ' (adresse ' + process.env.HOST + ')' : ' (cet ordinateur seulement ; HOST=0.0.0.0 pour un téléviseur)')));
