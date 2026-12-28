import { big } from '../core/storage.js';
import { get } from './net.js';
import { createM3uParser, kindOf, DEFAULT_GROUP } from './m3u.js';
import { secretsOf, clientFor, updateSource } from './sources.js';
import { norm, sleep } from '../core/util.js';
// Catalogue d'une source : affichage immédiat depuis le cache local, actualisation en arrière-plan,
// films et séries chargés catégorie par catégorie (jamais tout d'un coup sur un téléviseur).

const STALE_MS = 12 * 3600e3;
const key = (src, part) => 'cat:' + src.id + ':' + part;

export class Catalog {
  constructor(src) { this.idx = {}; this.netQ = Promise.resolve(); this.src = src; this.live = null; this.vodCats = null; this.seriesCats = null; this.items = {}; this.m3u = null; this.listeners = []; this.busy = null; }
  on(fn) { this.listeners.push(fn); return () => { this.listeners = this.listeners.filter((f) => f !== fn); }; }
  emit(ev) { this.listeners.forEach((f) => { try { f(ev); } catch (e) { /* écouteur fautif ignoré */ } }); }

  /** Charge le direct : cache d'abord, réseau si absent ou ancien. */
  async loadLive(force) {
    if (!this.live) { const c = await big.get(key(this.src, 'live')); if (c) { this.live = c; this.index(); } }
    const fresh = this.live && Date.now() - this.live.at < STALE_MS;
    if (this.live && fresh && !force) return this.live;
    if (this.live && !force) { this.refresh(); return this.live; } // affiché tout de suite, mis à jour derrière
    await this.refresh();
    return this.live;
  }
  refresh() {
    if (this.busy) return this.busy;
    this.emit({ type: 'refresh-start' });
    const t0 = Date.now();
    this.busy = this.fetchLive().then((live) => {
      live.at = Date.now(); live.ms = Date.now() - t0; this.live = live; this.index();
      this.items = {}; this.vodCats = null; this.seriesCats = null; if (live.m3uVod) { this.idx = {}; }
      this.emit({ type: 'refresh-done', ms: live.ms }); return big.set(key(this.src, 'live'), live);
    }).catch((e) => { this.emit({ type: 'refresh-error', error: e }); if (!this.live) throw e; }).then(() => { this.busy = null; }, (e) => { this.busy = null; throw e; });
    return this.busy;
  }
  async fetchLive() {
    const t = this.src.type;
    if (t === 'xtream') {
      const c = await clientFor(this.src);
      const [cats, list] = await Promise.all([c.categories('live'), c.liveStreams()]);
      try { updateSource(this.src.id, { account: await c.authenticate() }); } catch (e) { /* état de compte facultatif */ }
      return build(cats, list.map((s) => ({ n: s.name, g: s.cat, logo: s.logo, num: s.num, epg: s.epg, ref: s.id })));
    }
    if (t === 'stalker') {
      const c = await clientFor(this.src);
      const cats = await c.genres(); const list = await c.channels();
      return build(cats, list.map((s) => ({ n: s.name, g: s.cat, logo: s.logo, num: s.num, epg: s.epg, ref: s.cmd })));
    }
    // M3U : lecture progressive ; films et séries rangés à part.
    const sec = await secretsOf(this.src);
    const live = [], movies = [], series = []; const groups = {};
    const parser = createM3uParser(sec.url, (ch) => {
      const k = kindOf(ch);
      const row = { n: ch.name, g: ch.group, logo: ch.logo, num: ch.chno, epg: ch.tvgId, ref: ch.url, ua: ch.ua || undefined };
      if (k === 'live') live.push(row); else (k === 'movie' ? movies : series).push(row);
      groups[k + '|' + ch.group] = 1;
    });
    let n = 0;
    await get(sec.url, { timeout: 120000, onChunk: (t2) => { parser.feed(t2); if (++n % 20 === 0) this.emit({ type: 'progress', count: parser.stats.channels }); } });
    const stats = parser.end();
    if (stats.isHlsManifest) { live.push({ n: this.src.name, g: DEFAULT_GROUP, ref: sec.url }); }
    if (!live.length && !movies.length && !series.length) throw new Error("La playlist ne contient aucune chaîne lisible.");
    if (stats.headerEpgUrl && !this.src.epgHeader) updateSource(this.src.id, { epgHeader: stats.headerEpgUrl });
    const cats = []; const seen = {};
    live.forEach((c) => { if (!seen[c.g]) { seen[c.g] = 1; cats.push({ id: c.g, name: c.g }); } });
    const out = build(cats, live);
    out.m3uVod = { movies: groupRows(movies), series: groupRows(series) };
    out.errors = stats.errors; out.errorSamples = stats.samples;
    return out;
  }
  index() {
    const L = this.live; if (!L) return;
    this.byKey = {}; L.channels.forEach((c, i) => { c.i = i; this.byKey[c.k] = c; });
  }
  channelsOf(groupId) { const L = this.live; if (!L) return []; return groupId == null || groupId === '*' ? L.channels : L.channels.filter((c) => c.g === groupId); }

  async categories(kind) {
    const slot = kind === 'movie' ? 'vodCats' : 'seriesCats';
    if (this[slot]) return this[slot];
    if (this.live && this.live.m3uVod) { this[slot] = this.live.m3uVod[kind === 'movie' ? 'movies' : 'series'].cats; return this[slot]; }
    const cached = await big.get(key(this.src, kind + 'Cats'));
    if (cached && Date.now() - cached.at < STALE_MS) { this[slot] = cached.list; return cached.list; }
    if (this.src.type !== 'xtream') { this[slot] = []; return []; }
    const list = await this.queue(async () => (await clientFor(this.src)).categories(kind));
    this[slot] = list; big.set(key(this.src, kind + 'Cats'), { at: Date.now(), list }); return list;
  }
  /**
   * Index local d'un catalogue de films ou de séries : tous les éléments en une seule requête (Xtream), gardé sur
   * le téléviseur et relu au lancement suivant. Il donne le nombre de contenus par catégorie, « Tous les contenus »
   * et « Récemment ajoutés », et permet de changer de catégorie sans rien redemander au serveur.
   * Renvoie null si le serveur ne le fournit pas (on revient alors au chargement catégorie par catégorie).
   */
  async vodIndex(kind, opts) {
    const force = opts && opts.force;
    if (this.idx[kind] && !force) return this.idx[kind];
    if (this.live && this.live.m3uVod) {
      const g = this.live.m3uVod[kind === 'movie' ? 'movies' : 'series'];
      const list = []; g.cats.forEach((c) => { (g.items[c.id] || []).forEach((x) => list.push(x)); });
      this.idx[kind] = makeIndex(list, this.live.at || Date.now()); return this.idx[kind];
    }
    if (this.src.type !== 'xtream') return null;
    if (!force) {
      const c = await big.get(key(this.src, kind + 'Index'));
      if (c && c.list) {
        this.idx[kind] = makeIndex(c.list, c.at);
        if (Date.now() - c.at > STALE_MS) this.refreshIndex(kind); // affiché tout de suite, actualisé derrière
        return this.idx[kind];
      }
    }
    return this.refreshIndex(kind);
  }
  /** Télécharge l'index (une requête à la fois pour toute la source : jamais de requêtes parallèles). */
  refreshIndex(kind) {
    if (this['idxBusy' + kind]) return this['idxBusy' + kind];
    const run = async () => {
      const c = await clientFor(this.src); const t0 = Date.now();
      const list = (kind === 'movie' ? await c.movies(null, 180000) : await c.series(null, 180000)).map(slim);
      const at = Date.now(); this.idx[kind] = makeIndex(list, at); this.idx[kind].ms = at - t0;
      Object.keys(this.items).forEach((k) => { if (k.indexOf(kind + ':') === 0) delete this.items[k]; });
      big.set(key(this.src, kind + 'Index'), { at, list });
      this.emit({ type: 'vod-index', kind }); return this.idx[kind];
    };
    const p = this.queue(run).then((r) => { this['idxBusy' + kind] = null; return r; }, (e) => { this['idxBusy' + kind] = null; if (this.idx[kind]) return this.idx[kind]; throw e; });
    this['idxBusy' + kind] = p; return p;
  }
  /** File unique des requêtes du catalogue de films et séries. */
  queue(fn) { const p = this.netQ.then(fn, fn); this.netQ = p.then(() => null, () => null); return p; }

  /** Éléments d'une catégorie de films ou séries, dans l'ordre du serveur, mis en cache. */
  async itemsOf(kind, catId) {
    const ix = this.idx[kind]; if (ix) return ix.byCat[catId] || [];
    const k = kind + ':' + catId;
    if (this.items[k]) return this.items[k];
    if (this.live && this.live.m3uVod) { const g = this.live.m3uVod[kind === 'movie' ? 'movies' : 'series']; this.items[k] = g.items[catId] || []; return this.items[k]; }
    const cached = await big.get(key(this.src, k));
    if (cached && Date.now() - cached.at < STALE_MS) { this.items[k] = cached.list; return cached.list; }
    const list = await this.queue(async () => { const c = await clientFor(this.src); return kind === 'movie' ? c.movies(catId) : c.series(catId); });
    this.items[k] = list; big.set(key(this.src, k), { at: Date.now(), list }); return list;
  }
  /** Derniers ajouts : on lit les premières catégories seulement, l'une après l'autre (pas de requêtes parallèles). */
  async latest(kind, max) {
    const cats = await this.categories(kind); const out = [];
    for (const c of cats.slice(0, 3)) { try { (await this.itemsOf(kind, c.id)).slice(0, max).forEach((x) => out.push(x)); } catch (e) { /* catégorie indisponible */ } if (out.length >= max) break; }
    out.sort((a, b) => (b.added || 0) - (a.added || 0)); return out.slice(0, max);
  }
  /** Recherche locale : direct, puis films et séries déjà chargés ; index complet Xtream à la demande. */
  async search(q, opts) {
    const n = norm(q); if (n.length < 2) return { live: [], movies: [], series: [] };
    const match = (s) => norm(s).indexOf(n) >= 0;
    const live = (this.live ? this.live.channels.filter((c) => match(c.n)) : []).slice(0, 60);
    const idx = opts && opts.deep ? await this.searchIndex() : null;
    const pick = (kind) => {
      const seen = {}; const res = [];
      const add = (x) => { if (res.length < 60 && !seen[x.id] && match(x.name)) { seen[x.id] = 1; res.push(Object.assign({ kind }, x)); } };
      Object.keys(this.items).filter((k) => k.indexOf(kind + ':') === 0).forEach((k) => this.items[k].forEach(add));
      if (this.idx[kind]) this.idx[kind].items.forEach(add);
      if (idx) idx[kind].forEach(add);
      return res.slice(0, 60);
    };
    return { live, movies: pick('movie'), series: pick('series') };
  }
  async searchIndex() {
    if (this.src.type === 'xtream') { const m = await this.vodIndex('movie'); await sleep(50); const sr = await this.vodIndex('series'); return { movie: m ? m.items : [], series: sr ? sr.items : [] }; }
    if (this.sIdx) return this.sIdx;
    const res = { at: Date.now(), movie: [], series: [] };
    if (this.live && this.live.m3uVod) {
      const flat = (g) => Object.keys(g.items).reduce((a, k) => a.concat(g.items[k]), []);
      res.movie = flat(this.live.m3uVod.movies); res.series = flat(this.live.m3uVod.series);
    }
    this.sIdx = res; return res;
  }
  async clear() { for (const p of ['live', 'movieCats', 'seriesCats', 'searchIndex', 'movieIndex', 'seriesIndex']) await big.remove(key(this.src, p)); this.live = null; this.items = {}; this.sIdx = null; this.idx = {}; }
}
const slim = (x) => ({ id: x.id, name: x.name, cat: x.cat, poster: x.poster, year: x.year, ext: x.ext, added: x.added, rating: x.rating });
/** Regroupe une liste plate par catégorie, en un seul passage, sans changer l'ordre du serveur. */
function makeIndex(list, at) {
  const byCat = {}, counts = {};
  for (let i = 0; i < list.length; i++) { const x = list[i]; const c = x.cat == null ? '' : String(x.cat); (byCat[c] || (byCat[c] = [])).push(x); }
  Object.keys(byCat).forEach((c) => { counts[c] = byCat[c].length; });
  return { at, items: list, byCat, counts };
}

function build(cats, rows) {
  const counts = {}; rows.forEach((r) => { counts[r.g] = (counts[r.g] || 0) + 1; });
  const groups = cats.filter((c) => counts[c.id]).map((c) => ({ id: c.id, name: c.name || 'Sans nom', count: counts[c.id] }));
  const known = {}; groups.forEach((g) => { known[g.id] = 1; });
  if (rows.some((r) => !known[r.g])) groups.push({ id: '', name: DEFAULT_GROUP, count: rows.filter((r) => !known[r.g]).length });
  // Numérotation : celle du fournisseur si elle est complète et sans doublon, sinon l'ordre de la liste.
  const nums = {}; let providerOk = rows.length > 0;
  rows.forEach((r) => { if (!r.num || nums[r.num]) providerOk = false; nums[r.num] = 1; });
  const channels = rows.map((r, i) => ({ k: (r.g || '') + '|' + norm(r.n), n: r.n, g: known[r.g] ? r.g : '', logo: r.logo || null, num: providerOk ? r.num : i + 1, epg: r.epg || null, ref: r.ref, ua: r.ua }));
  return { groups, channels };
}
function groupRows(rows) {
  const cats = []; const items = {}; let id = 0;
  rows.forEach((r) => { if (!items[r.g]) { items[r.g] = []; cats.push({ id: r.g, name: r.g }); } items[r.g].push({ id: 'm' + (id++), name: r.n, poster: r.logo, url: r.ref, cat: r.g }); });
  return { cats, items };
}
