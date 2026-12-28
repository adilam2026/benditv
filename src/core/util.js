// Petits outils partagés : DOM, texte, dates, attente.
export function $(sel, root) { return (root || document).querySelector(sel); }
export function el(tag, props, children) {
  const n = document.createElement(tag);
  if (props) {
    for (const k in props) {
      const v = props[k];
      if (v == null || v === false) continue;
      if (k === 'class') n.className = v;
      else if (k === 'text') n.textContent = v;
      else if (k === 'html') n.innerHTML = v;
      else if (k === 'style' && typeof v === 'object') Object.assign(n.style, v);
      else if (k.startsWith('on') && typeof v === 'function') n.addEventListener(k.slice(2), v);
      else if (k === 'dataset') Object.assign(n.dataset, v);
      else n.setAttribute(k, v === true ? '' : v);
    }
  }
  if (children != null) append(n, children);
  return n;
}
export function append(n, children) {
  if (!Array.isArray(children)) children = [children];
  for (const c of children) {
    if (c == null || c === false) continue;
    n.appendChild(typeof c === 'string' || typeof c === 'number' ? document.createTextNode(String(c)) : c);
  }
  return n;
}
export function clear(n) { while (n.firstChild) n.removeChild(n.firstChild); return n; }
export const sleep = (ms) => new Promise((r) => setTimeout(r, ms));
export const now = () => Date.now();
export function perfNow() { return (typeof performance !== 'undefined' && performance.now) ? performance.now() : Date.now(); }

/** Clé de comparaison sans accents ni casse (recherche). */
export function norm(s) {
  return String(s || '').toLowerCase().normalize ? String(s || '').toLowerCase().normalize('NFD').replace(/[\u0300-\u036f]/g, '') : String(s || '').toLowerCase();
}
/** Forme de recherche qui ignore accents, voyelles arabes, variantes de alif, tatweel et chiffres arabes. */
export function fold(s) {
  return norm(s).replace(/[\u064B-\u065F\u0670\u0640]/g, '').replace(/[\u0622\u0623\u0625\u0671]/g, '\u0627').replace(/\u0629/g, '\u0647').replace(/\u0649/g, '\u064A')
    .replace(/[\u0660-\u0669]/g, (d) => String(d.charCodeAt(0) - 0x660)).replace(/[\u06F0-\u06F9]/g, (d) => String(d.charCodeAt(0) - 0x6F0));
}
export function channelKey(name, group) { return norm(group) + '|' + norm(name); }

const MONTHS = ['janv.', 'févr.', 'mars', 'avr.', 'mai', 'juin', 'juil.', 'août', 'sept.', 'oct.', 'nov.', 'déc.'];
const DAYS = ['Dim.', 'Lun.', 'Mar.', 'Mer.', 'Jeu.', 'Ven.', 'Sam.'];
export function fmtDate(ms) { const d = new Date(ms); return d.getDate() + ' ' + MONTHS[d.getMonth()] + ' ' + d.getFullYear(); }
export function fmtDay(ms) { const d = new Date(ms); return DAYS[d.getDay()] + ' ' + d.getDate() + ' ' + MONTHS[d.getMonth()] + ' ' + d.getFullYear(); }
export function fmtTime(ms) { const d = new Date(ms); return pad(d.getHours()) + ':' + pad(d.getMinutes()); }
export function pad(n) { return n < 10 ? '0' + n : '' + n; }
export function fmtDuration(sec) {
  sec = Math.max(0, Math.round(sec));
  const h = Math.floor(sec / 3600), m = Math.floor((sec % 3600) / 60), s = sec % 60;
  return h > 0 ? h + ':' + pad(m) + ':' + pad(s) : m + ':' + pad(s);
}
export function fmtRemaining(sec) {
  sec = Math.max(0, Math.round(sec)); const h = Math.floor(sec / 3600), m = Math.round((sec % 3600) / 60);
  return 'Il reste ' + (h > 0 ? h + 'h' + pad(m) : m + ' min');
}
/** Nombre décimal à la française : 6,0 */
export function fr1(x) { return (Math.round(x * 10) / 10).toFixed(1).replace('.', ','); }
export function yearOf(name) { const m = /[(\[](19\d{2}|20\d{2})[)\]]/.exec(name || ''); return m ? m[1] : null; }

/** Exécute fn par paquets pour ne jamais bloquer l'interface longtemps. */
export async function chunked(items, size, fn) {
  for (let i = 0; i < items.length; i += size) {
    for (let j = i; j < Math.min(items.length, i + size); j++) fn(items[j], j);
    await sleep(0);
  }
}
export function debounce(fn, ms) {
  let t = null;
  const d = function () { const a = arguments; clearTimeout(t); t = setTimeout(() => fn.apply(null, a), ms); };
  d.cancel = () => clearTimeout(t);
  return d;
}
/** URL : ajoute des paramètres encodés. */
export function withQuery(base, params) {
  const q = Object.keys(params).filter((k) => params[k] != null).map((k) => encodeURIComponent(k) + '=' + encodeURIComponent(params[k])).join('&');
  return base + (base.indexOf('?') >= 0 ? '&' : '?') + q;
}
/** Découpe une URL http(s) sans dépendre de l'objet URL (absent ou partiel sur les anciens moteurs). */
export function parseUrl(s) {
  const m = /^([a-z][a-z0-9+.-]*):\/\/([^/?#]*)([^?#]*)(\?[^#]*)?(#.*)?$/i.exec(String(s || '').trim());
  if (!m) return null;
  const query = {};
  (m[4] || '').replace(/^\?/, '').split('&').forEach((kv) => {
    if (!kv) return; const i = kv.indexOf('=');
    const k = safeDecode(i < 0 ? kv : kv.slice(0, i)); const v = i < 0 ? '' : safeDecode(kv.slice(i + 1));
    if (!(k in query)) query[k] = v;
  });
  return { scheme: m[1].toLowerCase(), host: m[2], path: m[3] || '/', query, segments: (m[3] || '').split('/').filter(Boolean).map(safeDecode) };
}
function safeDecode(s) { try { return decodeURIComponent(s.replace(/\+/g, ' ')); } catch (e) { return s; } }
export function resolveUrl(link, base) {
  link = String(link || '').trim();
  if (!link) return null;
  if (/^[a-z][a-z0-9+.-]*:\/\//i.test(link)) return link;
  if (!base) return null;
  const b = parseUrl(base); if (!b) return null;
  const origin = b.scheme + '://' + b.host;
  if (link.startsWith('//')) return b.scheme + ':' + link;
  if (link.startsWith('/')) return origin + link;
  const dir = b.path.replace(/[^/]*$/, '');
  const parts = (dir + link).split('/'); const out = [];
  for (const p of parts) { if (p === '..') out.pop(); else if (p !== '.') out.push(p); }
  return origin + out.join('/').replace(/^([^/])/, '/$1');
}
export function hostName(url) { const u = parseUrl(url); return u ? u.host.replace(/:\d+$/, '') : String(url || ''); }
