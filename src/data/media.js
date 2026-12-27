import { clientFor } from './sources.js';
import { loadXmltv, nowNext } from './epg.js';
import { big, open } from '../core/storage.js';
// Accès aux flux et au guide pour une source : liens de lecture (calculés au dernier moment, jamais
// affichés ni journalisés) et programmes « maintenant / ensuite ».

const clients = {};
async function client(src) { if (!clients[src.id]) clients[src.id] = await clientFor(src); return clients[src.id]; }
export function forgetClient(id) { delete clients[id]; delete epgState[id]; }

/** Lien de lecture d'une chaîne du direct. */
export async function liveUrl(src, ch) {
  if (src.type === 'xtream') return (await client(src)).liveUrl(ch.ref, 'ts');
  if (src.type === 'stalker') return (await client(src)).createLink(ch.ref);
  return ch.ref;
}
/** Lien de lecture d'un film. item : { id, ext } (Xtream) ou { url } (M3U). */
export async function movieUrl(src, item) {
  if (item.url) return item.url;
  return (await client(src)).movieUrl(item.id, item.ext);
}
export async function episodeUrl(src, ep) {
  if (ep.url) return ep.url;
  return (await client(src)).episodeUrl(ep.id, ep.ext);
}
export async function movieInfo(src, item) { if (src.type !== 'xtream') return {}; try { return await (await client(src)).movieInfo(item.id); } catch (e) { return {}; } }
export async function seriesInfo(src, item) {
  if (src.type !== 'xtream') return { episodes: item.url ? [{ id: item.id, season: 1, episode: 1, title: item.name, url: item.url }] : [], info: {} };
  return (await client(src)).seriesInfo(item.id);
}

/* Guide TV. Xtream : programme court par chaîne, gardé 10 minutes. M3U ou portail avec un guide XMLTV :
   chargé une fois en arrière-plan (chaînes connues seulement), gardé 6 heures sur le téléviseur. */
const epgState = {};
const SHORT_TTL = 10 * 60e3, XML_TTL = 6 * 3600e3;
function st(src) { return epgState[src.id] || (epgState[src.id] = { short: {}, xml: null, loading: null }); }

export async function epgUrlOf(src) {
  if (src.type === 'xtream') return null; // programme court, plus léger pour un téléviseur
  if (src.epgUrl) return open(src.epgUrl);
  return src.epgHeader || null;
}
/** Prépare le guide XMLTV d'une source (sans bloquer l'interface). */
export function warmEpg(src, channels) {
  const S = st(src); if (src.type === 'xtream' || S.xml || S.loading) return S.loading;
  S.loading = (async () => {
    const cached = await big.get('epg:' + src.id);
    if (cached && Date.now() - cached.at < XML_TTL) { S.xml = cached.programmes; return; }
    const url = await epgUrlOf(src); if (!url) { S.xml = {}; return; }
    const wanted = {}; channels.forEach((c) => { if (c.epg) wanted[c.epg] = 1; });
    try { const r = await loadXmltv(url, wanted, { hours: 24, maxPerChannel: 40 }); S.xml = r.programmes; big.set('epg:' + src.id, { at: Date.now(), programmes: r.programmes }); }
    catch (e) { S.xml = {}; }
  })().then(() => { S.loading = null; }, () => { S.loading = null; });
  return S.loading;
}
/** Programmes connus d'une chaîne (liste triée), ou [] si aucun guide. */
export async function programmes(src, ch) {
  const S = st(src);
  if (src.type === 'xtream') {
    const hit = S.short[ch.ref]; if (hit && Date.now() - hit.at < SHORT_TTL) return hit.list;
    try { const list = await (await client(src)).shortEpg(ch.ref, 6); S.short[ch.ref] = { at: Date.now(), list }; return list; } catch (e) { return []; }
  }
  if (!S.xml && S.loading) await S.loading;
  return (S.xml && ch.epg && S.xml[ch.epg]) || [];
}
export async function nowNextOf(src, ch) { return nowNext(await programmes(src, ch)); }
