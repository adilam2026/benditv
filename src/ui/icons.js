// Pictogrammes au trait de la charte premium validée le 27 décembre 2026 (maquettes, carte 27).
// Dessins propres à TVPlayer One : aucune icône d'un service tiers.
const OLD = {
  home: '<path d="M3 11l9-7 9 7v9a1 1 0 0 1-1 1h-5v-6H9v6H4a1 1 0 0 1-1-1z"/>',
  tv: '<rect x="3" y="6" width="18" height="13" rx="2"/><path d="M8 2l4 4 4-4"/><path d="M10 10l5 2.5-5 2.5z"/>',
  film: '<rect x="3" y="5" width="18" height="15" rx="2"/><path d="M3 9h18M7 5l2 4M12 5l2 4M17 5l2 4"/><path d="M10 12.5l4.5 2.5-4.5 2.5z"/>',
  layers: '<path d="M12 3l9 5-9 5-9-5z"/><path d="M3 13l9 5 9-5"/><path d="M3 17.5l9 5 9-5" opacity=".6"/>',
  search: '<circle cx="11" cy="11" r="7"/><path d="M20 20l-4-4"/>',
  star: '<path d="M12 3l2.8 5.8 6.2.9-4.5 4.4 1.1 6.3L12 17.5 6.4 20.4l1.1-6.3L3 9.7l6.2-.9z"/>',
  gear: '<circle cx="12" cy="12" r="3"/><path d="M19.4 15a1.7 1.7 0 0 0 .3 1.8l.1.1a2 2 0 1 1-2.8 2.8l-.1-.1a1.7 1.7 0 0 0-1.8-.3 1.7 1.7 0 0 0-1 1.5V21a2 2 0 0 1-4 0v-.1a1.7 1.7 0 0 0-1.1-1.5 1.7 1.7 0 0 0-1.8.3l-.1.1a2 2 0 1 1-2.8-2.8l.1-.1a1.7 1.7 0 0 0 .3-1.8 1.7 1.7 0 0 0-1.5-1H3a2 2 0 0 1 0-4h.1a1.7 1.7 0 0 0 1.5-1.1 1.7 1.7 0 0 0-.3-1.8l-.1-.1a2 2 0 1 1 2.8-2.8l.1.1a1.7 1.7 0 0 0 1.8.3H9a1.7 1.7 0 0 0 1-1.5V3a2 2 0 0 1 4 0v.1a1.7 1.7 0 0 0 1 1.5 1.7 1.7 0 0 0 1.8-.3l.1-.1a2 2 0 1 1 2.8 2.8l-.1.1a1.7 1.7 0 0 0-.3 1.8V9a1.7 1.7 0 0 0 1.5 1H21a2 2 0 0 1 0 4h-.1a1.7 1.7 0 0 0-1.5 1z"/>',
  crown: '<path d="M3 8l4.5 4L12 5l4.5 7L21 8l-2 11H5z"/>',
  back: '<path d="M9 14L4 9l5-5"/><path d="M4 9h11a5 5 0 0 1 0 10h-3"/>',
  play: '<path d="M7 4l13 8-13 8z" fill="currentColor" stroke="none"/>',
  pause: '<path d="M7 4h3v16H7zM14 4h3v16h-3z" fill="currentColor" stroke="none"/>',
  plus: '<path d="M12 5v14M5 12h14"/>',
  list: '<path d="M8 6h13M8 12h13M8 18h13"/><circle cx="4" cy="6" r="1"/><circle cx="4" cy="12" r="1"/><circle cx="4" cy="18" r="1"/>',
  grid: '<rect x="3" y="3" width="7" height="7" rx="1"/><rect x="14" y="3" width="7" height="7" rx="1"/><rect x="3" y="14" width="7" height="7" rx="1"/><rect x="14" y="14" width="7" height="7" rx="1"/>',
  lock: '<rect x="4" y="11" width="16" height="10" rx="2"/><path d="M8 11V7a4 4 0 0 1 8 0v4"/>',
  wifi: '<path d="M2 9a15 15 0 0 1 20 0M5 12.5a10 10 0 0 1 14 0M8.5 16a5 5 0 0 1 7 0"/><circle cx="12" cy="19.5" r="1"/>',
  audio: '<path d="M4 9v6h4l5 4V5L8 9z"/><path d="M16.5 8.5a5 5 0 0 1 0 7M19 6a8.5 8.5 0 0 1 0 12"/>',
  subs: '<rect x="3" y="5" width="18" height="14" rx="2"/><path d="M7 13h4M13 13h4M7 16h10"/>',
  guide: '<rect x="3" y="4" width="18" height="17" rx="2"/><path d="M3 9h18M8 4v5M16 4v5M7 13h4M7 17h7"/>',
  prev: '<path d="M6 5v14M19 5L9 12l10 7z"/>',
  next: '<path d="M18 5v14M5 5l10 7-10 7z"/>',
  rw: '<path d="M11 5L3 12l8 7zM21 5l-8 7 8 7z"/>',
  ff: '<path d="M13 5l8 7-8 7zM3 5l8 7-8 7z"/>',
  info: '<circle cx="12" cy="12" r="9"/><path d="M12 11v6M12 7.5v.5"/>',
  chart: '<path d="M4 20V10M10 20V4M16 20v-7M22 20H2"/>',
  qr: '<rect x="3" y="3" width="7" height="7"/><rect x="14" y="3" width="7" height="7"/><rect x="3" y="14" width="7" height="7"/><path d="M14 14h3v3h-3zM18 18h3v3h-3zM18 14h3M14 18v3"/>',
  keypad: '<rect x="4" y="3" width="16" height="18" rx="2"/><path d="M8 7h.01M12 7h.01M16 7h.01M8 11h.01M12 11h.01M16 11h.01M8 15h.01M12 15h.01M16 15h.01"/>',
  power: '<path d="M12 3v9"/><path d="M6.3 7a8 8 0 1 0 11.4 0"/>',
  check: '<path d="M5 12.5l4.5 4.5L19 7.5"/>',
  chevron: '<path d="M9 5l7 7-7 7"/>',
  bouquet: '<path d="M12 3l9 5-9 5-9-5z"/><path d="M3 13l9 5 9-5"/>',
  playlist: '<path d="M4 6h11M4 11h11M4 16h7"/><path d="M17 13v8l5-4z"/>',
  clock: '<circle cx="12" cy="12" r="9"/><path d="M12 7v5l3 2"/>',
  trash: '<path d="M4 7h16M10 11v6M14 11v6M6 7l1 13h10l1-13M9 7V4h6v3"/>',
  remote: '<rect x="7" y="2" width="10" height="20" rx="3"/><circle cx="12" cy="8" r="2"/><path d="M10 14h.01M14 14h.01M10 17h.01M14 17h.01"/>',
};
const UI = {
search:'<circle cx="11" cy="11" r="7"/><path d="m20 20-3.6-3.6"/>',
gear:'<path d="M12 8.6a3.4 3.4 0 1 0 0 6.8 3.4 3.4 0 0 0 0-6.8Z"/><path d="M19.4 13.5a7.6 7.6 0 0 0 0-3l2-1.6-2-3.4-2.4 1a7.8 7.8 0 0 0-2.6-1.5L14 2.5h-4l-.4 2.5a7.8 7.8 0 0 0-2.6 1.5l-2.4-1-2 3.4 2 1.6a7.6 7.6 0 0 0 0 3l-2 1.6 2 3.4 2.4-1a7.8 7.8 0 0 0 2.6 1.5l.4 2.5h4l.4-2.5a7.8 7.8 0 0 0 2.6-1.5l2.4 1 2-3.4z"/>',
back:'<path d="m15 5-7 7 7 7"/>',
chev:'<path d="m9 5 7 7-7 7"/>',
heart:'<path d="M12 20s-7.5-4.6-9.2-9.3C1.7 7.5 3.8 4.5 7 4.5c2 0 3.4 1.1 5 3 1.6-1.9 3-3 5-3 3.2 0 5.3 3 4.2 6.2C19.5 15.4 12 20 12 20Z"/>',
home:'<path d="M3.5 10.5 12 3.5l8.5 7V20a1 1 0 0 1-1 1h-5v-6h-5v6h-5a1 1 0 0 1-1-1z"/>',
tv:'<rect x="2.5" y="5" width="19" height="13" rx="2.5"/><path d="M8 21h8M9 2.5l3 2.5 3-2.5"/>',
film:'<rect x="3" y="3" width="18" height="18" rx="3"/><path d="M7.5 3v18M16.5 3v18M3 8h4.5M3 16h4.5M16.5 8H21M16.5 16H21"/>',
series:'<rect x="3" y="7.5" width="18" height="13" rx="2.5"/><path d="M6.5 4.5h11"/><path d="m10.5 11.2 4 2.8-4 2.8z"/>',
guide:'<rect x="3" y="4" width="18" height="16" rx="2.5"/><path d="M3 9h18M9 9v11M15 9v11"/>',
star:'<path d="m12 3 2.7 5.6 6.1.9-4.4 4.3 1 6.1L12 17l-5.4 2.9 1-6.1-4.4-4.3 6.1-.9z"/>',
lock:'<rect x="5" y="10.5" width="14" height="10" rx="2.5"/><path d="M8 10.5V7.5a4 4 0 0 1 8 0v3"/>',
user:'<circle cx="12" cy="8" r="4"/><path d="M4 21c1.2-4 4.3-6 8-6s6.8 2 8 6"/>',
play:'<path d="M7 4.5v15l13-7.5z" fill="currentColor" stroke="none"/>',
pause:'<rect x="6" y="4.5" width="4" height="15" rx="1" fill="currentColor" stroke="none"/><rect x="14" y="4.5" width="4" height="15" rx="1" fill="currentColor" stroke="none"/>',
r10:'<path d="M4.5 12a7.5 7.5 0 1 0 2.2-5.3M4.5 3.5v4h4"/>',
f10:'<path d="M19.5 12a7.5 7.5 0 1 1-2.2-5.3M19.5 3.5v4h-4"/>',
info:'<circle cx="12" cy="12" r="9"/><path d="M12 11v6M12 7.6v.4"/>',
cc:'<rect x="3" y="5" width="18" height="14" rx="2.5"/><path d="M10.5 10.2a2.2 2.2 0 1 0 0 3.6M17 10.2a2.2 2.2 0 1 0 0 3.6"/>',
audio:'<path d="M4 9.5h3.5L12 5.5v13l-4.5-4H4zM16 9a4 4 0 0 1 0 6M18.5 6.5a7.5 7.5 0 0 1 0 11"/>',
plus:'<path d="M12 5v14M5 12h14"/>',
check:'<path d="m5 12.5 4.5 4.5L19 7.5"/>',
list:'<path d="M8 6h13M8 12h13M8 18h13M3.5 6h.01M3.5 12h.01M3.5 18h.01"/>',
pulse:'<path d="M3 12h4l2.5-6 4 12 2.5-6H21"/>',
qr:'<rect x="3.5" y="3.5" width="6.5" height="6.5" rx="1"/><rect x="14" y="3.5" width="6.5" height="6.5" rx="1"/><rect x="3.5" y="14" width="6.5" height="6.5" rx="1"/><path d="M14 14h3v3M20.5 14v6.5H17M14 20.5v-3"/>',
link:'<path d="M10 14a4.5 4.5 0 0 0 6.4 0l3-3a4.5 4.5 0 0 0-6.4-6.4l-1 1M14 10a4.5 4.5 0 0 0-6.4 0l-3 3a4.5 4.5 0 0 0 6.4 6.4l1-1"/>',
sparkle:'<path d="M12 3v4M12 17v4M3 12h4M17 12h4M6 6l2.5 2.5M15.5 15.5 18 18M18 6l-2.5 2.5M8.5 15.5 6 18"/>',
child:'<circle cx="12" cy="6" r="2.6"/><path d="M7 21l1.5-7h7L17 21M6 10.5l6 2 6-2"/>',
power:'<path d="M12 3v8M6.6 6.6a7.5 7.5 0 1 0 10.8 0"/>',
globe:'<circle cx="12" cy="12" r="9"/><path d="M3 12h18M12 3c3 3.2 3 14.8 0 18M12 3c-3 3.2-3 14.8 0 18"/>',
msg:'<path d="M4 5h16v11H9l-5 4z"/>',
pin:'<path d="M9 3.5h6l-1 5.5 3.5 3.5v1.5h-11V12.5L10 9z"/><path d="M12 14v6.5"/>',
pinf:'<path d="M9 3.5h6l-1 5.5 3.5 3.5v1.5h-11V12.5L10 9z" fill="currentColor"/><path d="M12 14v6.5"/>',
bolt:'<path d="M13 2.5 4.5 13.5H11l-1 8 8.5-11H12z"/>',
grip:'<path d="M9 6h.01M15 6h.01M9 12h.01M15 12h.01M9 18h.01M15 18h.01" stroke-width="3"/>',
updown:'<path d="m8 9 4-4 4 4M8 15l4 4 4-4"/>'
};
// Anciens noms gardés pour les écrans qui les utilisent encore.
const ALIAS = { layers: 'series', subs: 'cc', rw: 'r10', ff: 'f10', chevron: 'chev', chart: 'pulse', bouquet: 'list' };
export function icon(name, cls) {
  const n = ALIAS[name] || name;
  const d = UI[n] || OLD[n] || '';
  return '<svg class="ic' + (cls ? ' ' + cls : '') + '" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.9" stroke-linecap="round" stroke-linejoin="round" aria-hidden="true">' + d + '</svg>';
}

let uid = 0;
/* Pastilles des rubriques (Direct, Films, Séries, Favoris) : dégradé, reflet et pictogramme plein. */
const BADGE = {
direct:{g:['#3bb4ff','#0b5fd6','#062a66'],d:'#0a4fb4',p:c=>`<rect x="2.2" y="5.2" width="19.6" height="13.4" rx="3.4" fill="#fff"/><path d="M8.2 21h7.6" stroke="#fff" stroke-width="2" stroke-linecap="round"/><path d="M10.1 9v5.8l5-2.9z" fill="${c}"/><circle cx="19" cy="4.6" r="2.7" fill="#ff3b52" stroke="#fff" stroke-width="1.2"/>`},
films:{g:['#ff8a5c','#e2304a','#6b0b2b'],d:'#b81e3d',p:c=>`<path d="M3 9.6h18v8.6a2.8 2.8 0 0 1-2.8 2.8H5.8A2.8 2.8 0 0 1 3 18.2z" fill="#fff"/><path d="m2.7 6.9 16.8-4.2a1 1 0 0 1 1.2.7l.6 2.4L3.6 10.1 3 7.9a.9.9 0 0 1-.3-1z" fill="#fff"/><path d="m7.2 5.8 2.6 3.1M12 4.6l2.6 3.1M16.8 3.4l2.4 2.9" stroke="${c}" stroke-width="1.7" stroke-linecap="round"/><path d="M10.3 12.6v5.2l4.4-2.6z" fill="${c}"/>`},
series:{g:['#52e0c4','#0f9e8a','#05433f'],d:'#0b7d6d',p:c=>`<rect x="6.4" y="2.6" width="11.2" height="2.2" rx="1.1" fill="#fff" opacity=".55"/><rect x="4.2" y="5.9" width="15.6" height="2.3" rx="1.15" fill="#fff" opacity=".8"/><rect x="2.2" y="9.3" width="19.6" height="12.2" rx="3" fill="#fff"/><path d="M10.2 12.5v5.8l5-2.9z" fill="${c}"/>`},
favoris:{g:['#ffe08a','#e8a62e','#7a4a07'],d:'#b9781a',p:c=>`<path d="m12 2.4 2.95 6 6.6.95-4.78 4.66 1.13 6.57L12 17.47 6.1 20.58l1.13-6.57L2.45 9.35l6.6-.95z" fill="#fff"/><path d="m12 7.6 1.3 2.7 3 .4-2.15 2.1.5 2.95L12 14.35l-2.65 1.4.5-2.95L7.7 10.7l3-.4z" fill="${c}"/>`}
};
export function badge(k, cls, r) {
  r = r == null ? 0.28 : r; const b = BADGE[k]; const id = 'bdg' + (uid++);
  return `<svg class="bdg${cls ? ' ' + cls : ''}" viewBox="0 0 48 48" aria-hidden="true"><defs><linearGradient id="${id}" x1="0" y1="0" x2="1" y2="1"><stop offset="0" stop-color="${b.g[0]}"/><stop offset=".55" stop-color="${b.g[1]}"/><stop offset="1" stop-color="${b.g[2]}"/></linearGradient><linearGradient id="${id}h" x1="0" y1="0" x2="0" y2="1"><stop offset="0" stop-color="#fff" stop-opacity=".45"/><stop offset=".5" stop-color="#fff" stop-opacity="0"/></linearGradient></defs><rect width="48" height="48" rx="${48*r}" fill="url(#${id})"/><rect x="1" y="1" width="46" height="23" rx="${48*r-1}" fill="url(#${id}h)"/><rect x=".75" y=".75" width="46.5" height="46.5" rx="${48*r-.75}" fill="none" stroke="#fff" stroke-opacity=".25" stroke-width="1.5"/><g transform="translate(9.6 9.6) scale(1.2)">${b.p(b.d)}</g></svg>`;
}
