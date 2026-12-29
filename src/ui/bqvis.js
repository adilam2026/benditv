import { el, fold } from '../core/util.js';
import { clog } from './components.js';
// Visuels des bouquets (maquettes validées le 29 décembre 2026), dessinés sur le téléviseur :
// 1. un thème reconnu dans le nom (sport, documentaires, jeunesse, cinéma, information) ;
// 2. sinon le drapeau du pays indiqué par le préfixe ou le nom (« FR| », « MA - », « Maroc »…) ;
// 3. sinon une composition des logos des principales chaînes du bouquet (logos de la playlist).
// Aucune image téléchargée, aucun service extérieur : rien ne coûte ni ne ralentit le démarrage.

let uid = 0;
const svg = (inner, cls) => '<svg class="' + (cls || 'bqs') + '" viewBox="0 0 150 100" preserveAspectRatio="xMidYMid slice" aria-hidden="true">' + inner + '</svg>';
function star(cx, cy, R, r, n) {
  n = n || 5; const pts = [];
  for (let i = 0; i < n * 2; i++) { const a = -Math.PI / 2 + (i * Math.PI) / n; const d = i % 2 ? r : R; pts.push((cx + d * Math.cos(a)).toFixed(1) + ',' + (cy + d * Math.sin(a)).toFixed(1)); }
  return pts.join(' ');
}
function pentagram(cx, cy, R) {
  const p = []; for (let i = 0; i < 5; i++) { const a = -Math.PI / 2 + (i * 2 * Math.PI) / 5; p.push([cx + R * Math.cos(a), cy + R * Math.sin(a)]); }
  return [0, 2, 4, 1, 3].map((i) => p[i][0].toFixed(1) + ',' + p[i][1].toFixed(1)).join(' ');
}
const v3 = (a, b, c) => '<rect width="50" height="100" fill="' + a + '"/><rect x="50" width="50" height="100" fill="' + b + '"/><rect x="100" width="50" height="100" fill="' + c + '"/>';
const h3 = (a, b, c) => '<rect width="150" height="34" fill="' + a + '"/><rect y="33" width="150" height="34" fill="' + b + '"/><rect y="66" width="150" height="34" fill="' + c + '"/>';

const FLAGS = {
  fr: () => v3('#0055a4', '#ffffff', '#ef4135'),
  it: () => v3('#009246', '#ffffff', '#ce2b37'),
  be: () => v3('#1a1a1a', '#fdda24', '#ef3340'),
  de: () => h3('#1a1a1a', '#dd0000', '#ffce00'),
  nl: () => h3('#ae1c28', '#ffffff', '#21468b'),
  es: () => '<rect width="150" height="100" fill="#aa151b"/><rect y="25" width="150" height="50" fill="#f1bf00"/>',
  eg: () => h3('#ce1126', '#ffffff', '#1a1a1a') + '<circle cx="75" cy="50" r="8" fill="#c09300"/>',
  ma: () => '<rect width="150" height="100" fill="#c1272d"/><polygon points="' + pentagram(75, 52, 24) + '" fill="none" stroke="#006233" stroke-width="4.5" stroke-linejoin="round"/>',
  dz: (id) => '<defs><mask id="' + id + '"><rect width="150" height="100" fill="#fff"/><circle cx="82" cy="50" r="19" fill="#000"/></mask></defs>'
    + '<rect width="75" height="100" fill="#006233"/><rect x="75" width="75" height="100" fill="#ffffff"/>'
    + '<circle cx="75" cy="50" r="24" fill="#d21034" mask="url(#' + id + ')"/><polygon points="' + star(90, 50, 11, 4.4) + '" fill="#d21034" transform="rotate(-18 90 50)"/>',
  tn: (id) => '<defs><mask id="' + id + '"><rect width="150" height="100" fill="#fff"/><circle cx="80" cy="50" r="15" fill="#000"/></mask></defs>'
    + '<rect width="150" height="100" fill="#e70013"/><circle cx="75" cy="50" r="27" fill="#ffffff"/>'
    + '<circle cx="75" cy="50" r="19" fill="#e70013" mask="url(#' + id + ')"/><polygon points="' + star(83, 50, 10, 4) + '" fill="#e70013" transform="rotate(-18 83 50)"/>',
  tr: (id) => '<defs><mask id="' + id + '"><rect width="150" height="100" fill="#fff"/><circle cx="68" cy="50" r="20" fill="#000"/></mask></defs>'
    + '<rect width="150" height="100" fill="#e30a17"/><circle cx="60" cy="50" r="25" fill="#ffffff" mask="url(#' + id + ')"/>'
    + '<polygon points="' + star(92, 50, 11, 4.4) + '" fill="#ffffff" transform="rotate(-18 92 50)"/>',
  pt: () => '<rect width="150" height="100" fill="#ff0000"/><rect width="60" height="100" fill="#006600"/><circle cx="60" cy="50" r="17" fill="none" stroke="#ffcc00" stroke-width="5"/>',
  ch: () => '<rect width="150" height="100" fill="#da291c"/><rect x="66" y="25" width="18" height="50" fill="#fff"/><rect x="50" y="41" width="50" height="18" fill="#fff"/>',
  gb: () => '<rect width="150" height="100" fill="#012169"/><path d="M0 0 150 100M150 0 0 100" stroke="#fff" stroke-width="20"/><path d="M0 0 150 100M150 0 0 100" stroke="#c8102e" stroke-width="7"/>'
    + '<path d="M75 0v100M0 50h150" stroke="#fff" stroke-width="28"/><path d="M75 0v100M0 50h150" stroke="#c8102e" stroke-width="16"/>',
  us: () => {
    let s = '<rect width="150" height="100" fill="#ffffff"/>';
    for (let i = 0; i < 13; i += 2) s += '<rect y="' + (i * 100 / 13).toFixed(2) + '" width="150" height="' + (100 / 13).toFixed(2) + '" fill="#b22234"/>';
    s += '<rect width="64" height="54" fill="#3c3b6e"/>';
    for (let r = 0; r < 5; r++) for (let c = 0; c < 6; c++) s += '<circle cx="' + (6 + c * 10.4) + '" cy="' + (6 + r * 10.5) + '" r="2" fill="#fff"/>';
    return s;
  },
  sa: () => '<rect width="150" height="100" fill="#006c35"/><path d="M45 44h60M50 64h50" stroke="#fff" stroke-width="5" stroke-linecap="round"/><path d="M100 64l8-4" stroke="#fff" stroke-width="4" stroke-linecap="round"/>',
};
const THEMES = {
  sport: (id) => '<defs><linearGradient id="' + id + '" x1="0" y1="0" x2="0" y2="1"><stop offset="0" stop-color="#1b9a4b"/><stop offset="1" stop-color="#0a4a24"/></linearGradient></defs>'
    + '<rect width="150" height="100" fill="url(#' + id + ')"/><g fill="none" stroke="rgba(255,255,255,.55)" stroke-width="2"><rect x="8" y="10" width="134" height="80"/><path d="M75 10v80"/><circle cx="75" cy="50" r="15"/><rect x="8" y="32" width="18" height="36"/><rect x="124" y="32" width="18" height="36"/></g>'
    + '<circle cx="104" cy="66" r="13" fill="#fff"/><polygon points="' + star(104, 66, 5.6, 5.6, 5) + '" fill="#1a1a1a"/><path d="M104 53v7M92 62l6 2M116 62l-6 2M96 77l3-6M112 77l-3-6" stroke="#1a1a1a" stroke-width="1.6"/>',
  doc: (id) => '<defs><linearGradient id="' + id + '" x1="0" y1="0" x2="0" y2="1"><stop offset="0" stop-color="#f6a95c"/><stop offset=".6" stop-color="#b8566a"/><stop offset="1" stop-color="#3a2755"/></linearGradient></defs>'
    + '<rect width="150" height="100" fill="url(#' + id + ')"/><circle cx="104" cy="38" r="13" fill="#ffe2a8"/>'
    + '<polygon points="0,100 0,70 30,44 52,62 78,30 112,66 130,52 150,64 150,100" fill="#2a1d40"/><polygon points="0,100 0,84 40,66 70,82 104,70 150,86 150,100" fill="#170f26"/>',
  kids: (id) => '<defs><linearGradient id="' + id + '" x1="0" y1="0" x2="0" y2="1"><stop offset="0" stop-color="#5ec8f8"/><stop offset="1" stop-color="#2179d6"/></linearGradient></defs>'
    + '<rect width="150" height="100" fill="url(#' + id + ')"/><g fill="none" stroke-width="7">'
    + ['#ff5252', '#ffa726', '#ffee58', '#66bb6a', '#42a5f5'].map((c, i) => '<path d="M' + (25 + i * 7) + ' 92a' + (50 - i * 7) + ' ' + (50 - i * 7) + ' 0 0 1 ' + (100 - i * 14) + ' 0" stroke="' + c + '"/>').join('')
    + '</g><g fill="#fff"><circle cx="30" cy="84" r="10"/><circle cx="42" cy="88" r="9"/><circle cx="120" cy="84" r="10"/><circle cx="108" cy="88" r="9"/></g>',
  cine: (id) => '<defs><linearGradient id="' + id + '" x1="0" y1="0" x2="1" y2="1"><stop offset="0" stop-color="#3b1556"/><stop offset="1" stop-color="#12061c"/></linearGradient></defs>'
    + '<rect width="150" height="100" fill="url(#' + id + ')"/><rect x="18" y="24" width="114" height="52" rx="4" fill="#0b0b0f"/>'
    + [0, 1, 2, 3, 4, 5, 6].map((i) => '<rect x="' + (24 + i * 15.5) + '" y="28" width="8" height="6" rx="1" fill="#e8e1d0"/><rect x="' + (24 + i * 15.5) + '" y="66" width="8" height="6" rx="1" fill="#e8e1d0"/>').join('')
    + '<path d="M66 40v20l18-10z" fill="#ee2e50"/>',
  news: (id) => '<defs><linearGradient id="' + id + '" x1="0" y1="0" x2="0" y2="1"><stop offset="0" stop-color="#1a5fc4"/><stop offset="1" stop-color="#0a1d44"/></linearGradient></defs>'
    + '<rect width="150" height="100" fill="url(#' + id + ')"/><g fill="none" stroke="rgba(255,255,255,.7)" stroke-width="2"><circle cx="75" cy="44" r="26"/><ellipse cx="75" cy="44" rx="11" ry="26"/><path d="M49 44h52M53 31h44M53 57h44"/></g>'
    + '<rect y="80" width="150" height="20" fill="#ee2e50"/><rect x="8" y="86" width="60" height="8" rx="2" fill="rgba(255,255,255,.85)"/>',
};
const THEME_WORDS = [
  ['sport', ['sport', 'bein', 'foot', 'soccer', 'ligue', 'eurosport', 'ssc', 'nba', 'rugby', 'tennis', 'golf', 'رياض', 'كرة']],
  ['kids', ['jeunesse', 'enfant', 'kids', 'cartoon', 'disney', 'junior', 'toon', 'dessin anim', 'اطفال', 'أطفال', 'كرتون']],
  ['doc', ['docu', 'decouverte', 'discovery', 'geographic', 'nat geo', 'histoire', 'history', 'animal', 'nature', 'وثائق']],
  ['cine', ['cinema', 'film', 'movie', 'osn', 'box office', 'سينما', 'افلام', 'أفلام']],
  ['news', ['info', 'news', 'actualit', 'اخبار', 'أخبار']],
];
const CODES = { fr: 'fr', fra: 'fr', ma: 'ma', mar: 'ma', dz: 'dz', alg: 'dz', tn: 'tn', tun: 'tn', tr: 'tr', tur: 'tr', eg: 'eg', egy: 'eg', es: 'es', esp: 'es', be: 'be', bel: 'be', it: 'it', ita: 'it', de: 'de', ger: 'de', deu: 'de', nl: 'nl', uk: 'gb', gb: 'gb', us: 'us', usa: 'us', pt: 'pt', por: 'pt', ch: 'ch', sui: 'ch', sa: 'sa', ksa: 'sa' };
const NAMES = [['ma', ['maroc', 'morocco', 'marocain', 'المغرب']], ['fr', ['france', 'francais', 'فرنسا']], ['dz', ['algerie', 'algeria', 'الجزائر']], ['tn', ['tunisie', 'tunisia', 'تونس']],
  ['tr', ['turquie', 'turkey', 'turk', 'تركيا']], ['eg', ['egypte', 'egypt', 'مصر']], ['es', ['espagne', 'spain', 'espana']], ['be', ['belgique', 'belgium']], ['it', ['italie', 'italy', 'italia']],
  ['de', ['allemagne', 'germany', 'deutsch']], ['nl', ['pays-bas', 'netherlands', 'nederland']], ['gb', ['royaume-uni', 'united kingdom', 'england']], ['us', ['etats-unis', 'usa ', 'united states']],
  ['pt', ['portugal']], ['ch', ['suisse', 'switzerland', 'schweiz']], ['sa', ['arabie saoudite', 'saudi', 'السعودية']]];

const cache = {};
/** Ce que montre le visuel d'un bouquet : { t: 'theme'|'flag'|'logos', k }. */
export function visualOf(name) {
  const n = String(name || ''); if (cache[n]) return cache[n];
  const f = ' ' + fold(n).replace(/[|:_\-–—[\]()]/g, ' ').replace(/\s+/g, ' ') + ' ';
  let out = null;
  for (const [k, words] of THEME_WORDS) if (words.some((w) => f.indexOf(w) >= 0)) { out = { t: 'theme', k }; break; }
  if (!out) {
    const m = /^[\s|[(]*([A-Za-z]{2,3})\s*[|:\-–—\])]/.exec(n) || /^\s*([A-Za-z]{2,3})\s+/.exec(n);
    const code = m && CODES[m[1].toLowerCase()];
    if (code) out = { t: 'flag', k: code };
  }
  if (!out) for (const [k, words] of NAMES) if (words.some((w) => f.indexOf(' ' + w) >= 0)) { out = { t: 'flag', k }; break; }
  out = out || { t: 'logos' };
  cache[n] = out; return out;
}
function art(v) {
  const id = 'bq' + (++uid);
  if (v.t === 'theme') return THEMES[v.k](id);
  if (v.t === 'flag') return FLAGS[v.k](id);
  return '';
}
/** Grand visuel (cartes de l'Accueil et de Favoris). channels : chaînes du bouquet, pour la composition de logos. */
export function bqVisual(name, channels) {
  const v = visualOf(name); const box = el('div', { class: 'bqv ' + v.t + (v.k ? ' ' + v.t + '-' + v.k : '') });
  if (v.t !== 'logos') { box.innerHTML = svg(art(v)); return box; }
  const grid = el('div', { class: 'bqlogos' });
  const list = (channels || []).filter((c) => c && c.logo).slice(0, 4);
  const fill = list.length ? list : (channels || []).slice(0, 4);
  fill.forEach((c) => { const cell = el('div', { class: 'cell' }); cell.appendChild(clog(c, 'bq')); grid.appendChild(cell); });
  for (let i = fill.length; i < 4; i++) grid.appendChild(el('div', { class: 'cell empty' }));
  box.appendChild(grid); return box;
}
/** Petit visuel des lignes du menu Catégories (drapeau ou thème), ou null. */
export function miniVisual(name) {
  const v = visualOf(name); if (v.t === 'logos') return null;
  return svg(art(v), 'bqm');
}

/** Préfixe de pays ou de langue d'un nom de bouquet (« AR| BEIN SPORTS ») séparé du nom, pour l'affichage seulement. */
export function splitName(name) {
  const m = /^\s*([A-Za-z0-9]{2,4})\s*[|:\u2013-]\s*(\S.*)$/.exec(name || '');
  return m ? { pfx: m[1].toUpperCase(), rest: m[2] } : { pfx: '', rest: name || '' };
}
