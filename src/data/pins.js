import { prefs } from '../core/storage.js';
// Bouquets et catégories épinglés (validé le 29 décembre 2026).
// Strictement propres à ce téléviseur ET à cette playlist : rangés dans la mémoire locale du téléviseur
// (localStorage de l'application), jamais envoyés au portail ni synchronisés. Ils survivent à la fermeture,
// au redémarrage et à la mise à jour de l'application (même identifiant d'application, même stockage).
// kind : 'live' (bouquets du Direct), 'movie' ou 'series' (catégories des Films et des Séries).

const KINDS = { live: 1, movie: 1, series: 1 };
const keyOf = (srcId, kind) => 'pins:' + srcId + ':' + kind;

export function pinsOf(srcId, kind) {
  if (!srcId || !KINDS[kind]) return [];
  const v = prefs.get(keyOf(srcId, kind), []);
  return Array.isArray(v) ? v.map(String) : [];
}
export function isPinned(srcId, kind, id) { return pinsOf(srcId, kind).indexOf(String(id)) >= 0; }
/** Épingle (à la fin, dans l'ordre choisi) ou retire. Renvoie vrai si la catégorie est maintenant épinglée. */
export function togglePin(srcId, kind, id) {
  const list = pinsOf(srcId, kind); const s = String(id); const i = list.indexOf(s);
  if (i >= 0) list.splice(i, 1); else list.push(s);
  prefs.set(keyOf(srcId, kind), list);
  return i < 0;
}
export function setPinOrder(srcId, kind, ids) {
  const seen = {}; const out = [];
  (ids || []).forEach((x) => { const s = String(x); if (!seen[s]) { seen[s] = 1; out.push(s); } });
  prefs.set(keyOf(srcId, kind), out);
}
/** Épingles d'une playlist supprimée de ce téléviseur. */
export function forgetPins(srcId) { Object.keys(KINDS).forEach((k) => prefs.remove(keyOf(srcId, k))); }
