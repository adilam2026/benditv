import { Inflate } from 'pako';
// Guide TV. Deux sources :
// - Xtream : programme court par chaîne (maintenant / ensuite), demandé à la volée ;
// - XMLTV (url-tvg de la playlist ou xmltv.php) : lu en flux, compressé ou non, en ne gardant
//   que les chaînes connues et la fenêtre utile (2 h avant, 24 h après) pour ménager la mémoire du téléviseur.

export function parseXmltvDate(s) {
  const m = /^(\d{4})(\d{2})(\d{2})(\d{2})(\d{2})(\d{2})?\s*([+-]\d{4})?/.exec(String(s || '').trim());
  if (!m) return 0;
  let t = Date.UTC(+m[1], +m[2] - 1, +m[3], +m[4], +m[5], +(m[6] || 0));
  if (m[7]) { const sign = m[7][0] === '-' ? -1 : 1; t -= sign * ((+m[7].slice(1, 3)) * 60 + (+m[7].slice(3, 5))) * 60000; }
  return t;
}
const ENT = { amp: '&', lt: '<', gt: '>', quot: '"', apos: "'" };
export function xmlText(s) {
  return String(s || '').replace(/<!\[CDATA\[([\s\S]*?)\]\]>/g, '$1').replace(/&(#x?[0-9a-f]+|amp|lt|gt|quot|apos);/gi, (m, e) => {
    if (e[0] === '#') return String.fromCharCode(e[1] === 'x' || e[1] === 'X' ? parseInt(e.slice(2), 16) : parseInt(e.slice(1), 10));
    return ENT[e.toLowerCase()] || m;
  }).trim();
}
const attr = (tag, name) => { const m = new RegExp('\\s' + name + '="([^"]*)"').exec(tag); return m ? m[1] : null; };

/** Analyseur XMLTV progressif. wanted : ensemble des identifiants de chaînes (ou null pour tout garder). */
export function createXmltvParser(wanted, opts) {
  opts = opts || {};
  const now = opts.now || Date.now();
  const from = now - 2 * 3600e3, to = now + (opts.hours || 24) * 3600e3;
  const perChannel = opts.maxPerChannel || 40;
  const out = {}; let rest = ''; let count = 0;
  function take(block) {
    const head = block.slice(0, block.indexOf('>') + 1);
    const ch = attr(head, 'channel'); if (!ch) return;
    const id = ch.toLowerCase();
    if (wanted && !wanted[id]) return;
    const start = parseXmltvDate(attr(head, 'start')), end = parseXmltvDate(attr(head, 'stop'));
    if (!start || !end || end < from || start > to) return;
    const list = out[id] || (out[id] = []); if (list.length >= perChannel) return;
    const t = /<title[^>]*>([\s\S]*?)<\/title>/.exec(block); const d = /<desc[^>]*>([\s\S]*?)<\/desc>/.exec(block);
    list.push({ title: t ? xmlText(t[1]) : '', desc: d ? xmlText(d[1]).slice(0, 600) : '', start, end }); count++;
  }
  return {
    feed(text) {
      let s = rest + text; let i = 0;
      for (;;) {
        const a = s.indexOf('<programme', i); if (a < 0) { rest = s.length - i > 20 ? s.slice(Math.max(i, s.length - 20)) : s.slice(i); return; }
        const b = s.indexOf('</programme>', a); if (b < 0) { rest = s.slice(a); return; }
        take(s.slice(a, b)); i = b + 12;
      }
    },
    end() { Object.keys(out).forEach((k) => out[k].sort((x, y) => x.start - y.start)); return { programmes: out, count }; },
  };
}

/** Télécharge un XMLTV (gz ou non) en flux et renvoie les programmes utiles. */
export async function loadXmltv(url, wanted, opts) {
  const parser = createXmltvParser(wanted, opts);
  const dec = new TextDecoder('utf-8');
  if (typeof fetch === 'function' && typeof ReadableStream !== 'undefined') {
    const res = await fetch(url);
    if (!res.ok) throw new Error('Guide TV indisponible (' + res.status + ').');
    const reader = res.body.getReader();
    let inflater = null, sniffed = false;
    for (;;) {
      const r = await reader.read(); if (r.done) break;
      let chunk = r.value;
      if (!sniffed) { sniffed = true; if (chunk[0] === 0x1f && chunk[1] === 0x8b) { inflater = new Inflate(); inflater.onData = (d) => parser.feed(dec.decode(d, { stream: true })); } }
      if (inflater) inflater.push(chunk, false); else parser.feed(dec.decode(chunk, { stream: true }));
      await new Promise((ok) => setTimeout(ok, 0)); // laisse respirer l'interface
    }
    if (inflater) inflater.push(new Uint8Array(0), true);
  } else {
    const x = await new Promise((ok, ko) => { const q = new XMLHttpRequest(); q.open('GET', url); q.onload = () => ok(q); q.onerror = () => ko(new Error('Guide TV indisponible.')); q.send(); });
    parser.feed(x.responseText);
  }
  return parser.end();
}
export function nowNext(list, t) {
  t = t || Date.now(); if (!list || !list.length) return { now: null, next: null };
  for (let i = 0; i < list.length; i++) if (list[i].start <= t && list[i].end > t) return { now: list[i], next: list[i + 1] || null };
  const nx = list.find((p) => p.start > t); return { now: null, next: nx || null };
}
