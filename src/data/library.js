import { big } from '../core/storage.js';
import { debounce } from '../core/util.js';
// Favoris, historique, reprise de lecture et dernière chaîne, par source. Tout reste sur le téléviseur.

const state = { loaded: false, data: { fav: {}, recv: {}, history: [], resume: {}, last: {} } };
const persist = debounce(() => big.set('library', state.data), 400);
export async function loadLibrary() { if (state.loaded) return; const d = await big.get('library'); if (d) state.data = Object.assign(state.data, d); state.loaded = true; }
const D = () => state.data;

export function isFav(srcId, k) { return !!(D().fav[srcId] && D().fav[srcId][k]); }
export function toggleFav(srcId, item) {
  const f = D().fav[srcId] || (D().fav[srcId] = {});
  if (f[item.k]) delete f[item.k]; else f[item.k] = { k: item.k, n: item.n, kind: item.kind || 'live', poster: item.poster || null, ref: item.ref || null, at: Date.now() };
  persist(); return !!f[item.k];
}
export function favorites(srcId, kind) { const f = D().fav[srcId] || {}; return Object.keys(f).map((k) => f[k]).filter((x) => !kind || x.kind === kind).sort((a, b) => a.at - b.at); }

/** Favoris du mode Récepteur : liste ordonnée de clés de chaînes. */
export function receiverFavs(srcId) { return (D().recv[srcId] || []).slice(); }
export function setReceiverFavs(srcId, keys) { D().recv[srcId] = keys.slice(0, 500); persist(); }

export function pushHistory(entry) {
  const h = D().history.filter((x) => !(x.src === entry.src && x.k === entry.k));
  h.unshift(Object.assign({ at: Date.now() }, entry)); D().history = h.slice(0, 60); persist();
}
export function history(srcId, kind) { return D().history.filter((x) => x.src === srcId && (!kind || x.kind === kind)); }
export function clearHistory() { D().history = []; D().resume = {}; persist(); }

/** Reprise de lecture des films et épisodes : conservée entre 30 s et 95 % de la durée. */
export function saveResume(srcId, k, pos, dur, meta) {
  const r = D().resume; const id = srcId + '|' + k;
  if (!dur || pos < 30 || pos > dur * 0.95) delete r[id]; else r[id] = Object.assign({ pos, dur, at: Date.now() }, meta || {});
  persist();
}
export function resumeOf(srcId, k) { return D().resume[srcId + '|' + k] || null; }
export function resumeList(srcId) { const r = D().resume; return Object.keys(r).filter((id) => id.indexOf(srcId + '|') === 0).map((id) => Object.assign({ k: id.slice(srcId.length + 1) }, r[id])).sort((a, b) => b.at - a.at); }

export function setLastChannel(srcId, k) { D().last[srcId] = k; persist(); }
export function lastChannel(srcId) { return D().last[srcId] || null; }
export function flushLibrary() { persist.cancel && persist.cancel(); return big.set('library', state.data); }
