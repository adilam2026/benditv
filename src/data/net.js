// Accès réseau commun. Les applications TV emballées (Tizen avec <access origin="*">, webOS en file://)
// peuvent lire les serveurs des fournisseurs directement. Les en-têtes interdits par le navigateur
// (User-Agent, Cookie) ne peuvent pas être fixés ici : c'est une limite connue des applications web TV.

export class SourceError extends Error {
  constructor(kind, message) { super(message); this.kind = kind; }
}
const MSG = {
  network: "Le serveur ne répond pas. Vérifiez la connexion Internet du téléviseur.",
  timeout: "Le serveur met trop de temps à répondre.",
  auth: "Identifiant ou mot de passe refusé par le fournisseur.",
  format: "Réponse inattendue du serveur.",
};
export const err = (kind, message) => new SourceError(kind, message || MSG[kind] || MSG.format);

/** Requête GET avec délai maximal. Renvoie { status, text } ou { status, stream } si onChunk est fourni. */
export function get(url, opts) {
  opts = opts || {};
  const timeout = opts.timeout || 20000;
  return new Promise((resolve, reject) => {
    const x = new XMLHttpRequest();
    let seen = 0, done = false;
    const finish = (fn, v) => { if (!done) { done = true; clearTimeout(t); fn(v); } };
    const t = setTimeout(() => { try { x.abort(); } catch (e) { /* rien */ } finish(reject, err('timeout')); }, timeout);
    x.open('GET', url, true);
    if (opts.headers) Object.keys(opts.headers).forEach((k) => { try { x.setRequestHeader(k, opts.headers[k]); } catch (e) { /* en-tête refusé */ } });
    if (opts.onChunk) {
      // Lecture progressive : on transmet le texte reçu au fur et à mesure (playlists de plusieurs Mo).
      x.onprogress = () => {
        const txt = x.responseText; if (txt.length > seen) { opts.onChunk(txt.slice(seen)); seen = txt.length; }
        clearTimeout(t);
      };
    }
    x.onerror = () => finish(reject, err('network'));
    x.onload = () => {
      if (opts.onChunk) { const txt = x.responseText; if (txt.length > seen) opts.onChunk(txt.slice(seen)); }
      if (x.status === 401 || x.status === 403) return finish(reject, err('auth'));
      if (x.status === 0) return finish(reject, err('network'));
      if (x.status >= 400) return finish(reject, err('http', 'Le serveur a répondu par une erreur (' + x.status + ').'));
      finish(resolve, { status: x.status, text: opts.onChunk ? '' : x.responseText, finalUrl: x.responseURL || url });
    };
    x.send();
  });
}
export async function getJson(url, opts) {
  const r = await get(url, opts);
  const s = (r.text || '').trim();
  if (!s) return null;
  try { return JSON.parse(s); } catch (e) { throw err('format'); }
}
