import { el, fmtTime, fmtDate, fmtRemaining } from '../core/util.js';
import { icon } from './icons.js';
import { nav } from './nav.js';
import { expiryOf } from '../data/sources.js';
// Éléments d'interface partagés par les écrans (charte premium validée le 27 décembre 2026).

const LOGO = 'assets/icon.jpg';
/** Signature : icône + « TVPlayer » blanc + « One » rouge du logo. stack : sur deux lignes (menu fixe). */
export function brand(stack) {
  return el('div', { class: 'brand', html: '<img src="' + LOGO + '" alt="">' + (stack ? '<span>TVPlayer<br><b>One</b></span>' : '<span>TVPlayer <b>One</b></span>') });
}
export function logoTopLeft() { const b = brand(); b.classList.add('lg'); return b; }

/** Horloge en haut à droite, précédée de boutons ronds facultatifs (recherche, réglages). */
export function clock(btns) {
  const c = el('div', { class: 'clock' });
  (btns || []).forEach((b) => c.appendChild(b));
  const t = el('span', { class: 't' }); c.appendChild(t);
  const draw = () => { t.textContent = fmtTime(Date.now()); };
  draw();
  const h = setInterval(draw, 30e3); c.__stop = () => clearInterval(h);
  return c;
}
/** Bouton rond (recherche, réglages, retour). focusable : il entre dans la navigation à la télécommande. */
export function gbtn(ic, onOk, focusable) {
  const b = el('div', { class: 'gbtn' + (focusable ? ' f noscale' : ''), html: icon(ic) });
  b.__ok = onOk;
  if (!focusable && onOk) b.addEventListener('click', () => onOk());
  return b;
}
/** En-tête d'un écran plein : bouton retour (souris / Magic Remote), titre, précision en gris. */
export function shead(title, sub, onBack) {
  const h = el('div', { class: 'shead' });
  if (onBack) h.appendChild(gbtn('back', onBack));
  h.appendChild(el('span', { text: title }));
  const s = el('span', { class: 'sub', text: sub || '' }); h.appendChild(s); h.__sub = s;
  return h;
}
/**
 * Onglets en pastilles de l'en-tête (maquettes du 29 décembre) : Bouquets ou Catégories, puis les raccourcis
 * (toutes, favoris, reprendre, récents) avec leur nombre. L'onglet actif est teinté de rouge ; le focus est rouge plein.
 */
export function ptabs(zone, onOk) {
  const w = el('div', { class: 'ptabs', 'data-zone': zone });
  const nf = (n) => String(n).replace(/\B(?=(\d{3})+(?!\d))/g, '\u202f');
  w.draw = (items, active) => {
    const had = nav.cur && w.contains(nav.cur) ? nav.cur.__id : null;
    while (w.firstChild) w.firstChild.remove();
    items.forEach((t) => {
      const b = el('div', { class: 'ptab f noscale' + (t.id === active ? ' on' : '') });
      b.appendChild(el('span', { text: t.name })); if (t.count != null) b.appendChild(el('b', { text: nf(t.count) }));
      b.__id = t.id; b.__ok = () => onOk(t); w.appendChild(b);
    });
    if (had != null) { const n = [...w.children].find((x) => x.__id === had) || w.firstChild; if (n) nav.focus(n, { noScroll: true }); }
  };
  w.focusActive = () => { const n = w.querySelector('.ptab.on') || w.firstChild; if (n) nav.focus(n); return !!n; };
  w.has = (n) => !!n && w.contains(n);
  return w;
}
export function pageTitle(ic, text, sub) { return shead(text, sub); }

export const RUBRICS = [
  { id: 'home', label: 'Accueil', ic: 'home' },
  { id: 'live', label: 'TV en direct', ic: 'tv' },
  { id: 'movie', label: 'Films', ic: 'film' },
  { id: 'series', label: 'Séries', ic: 'series' },
  { id: 'guide', label: 'Guide TV', ic: 'guide' },
  { id: 'fav', label: 'Favoris', ic: 'heart' },
  { id: 'search', label: 'Recherche', ic: 'search' },
  { id: 'settings', label: 'Réglages', ic: 'gear' },
];
/** Menu fixe du mode Avancé : signature, huit rubriques, pastille de la playlist active en bas. */
export function sidebar(onPick) {
  const side = el('div', { class: 'side', 'data-zone': 'side' });
  side.appendChild(brand(true));
  const items = {};
  RUBRICS.forEach((r) => {
    const n = el('div', { class: 'item f noscale', html: icon(r.ic) + '<span>' + r.label + '</span>' });
    n.__ok = () => onPick(r.id, true);
    n.__focus = () => onPick(r.id, false);
    items[r.id] = n; side.appendChild(n);
  });
  side.appendChild(el('div', { class: 'spacer' }));
  const av = el('div', { class: 'avatar' }); side.appendChild(av);
  return {
    el: side, items, prem: av,
    select(id) { Object.keys(items).forEach((k) => items[k].classList.toggle('sel', k === id)); },
    setSource(src) {
      av.innerHTML = '';
      const name = src ? src.name : 'Aucune playlist';
      av.appendChild(el('i', { text: (initials(name) || '?').slice(0, 1) }));
      const d = el('div'); d.appendChild(el('b', { text: name }));
      const exp = expiryOf(src);
      if (exp) d.appendChild(el('small', { text: (exp < Date.now() ? 'Expirée le ' : 'Jusqu’au ') + fmtDate(exp) }));
      av.appendChild(d);
    },
  };
}

/** Affiche de film ou de série, titre dessous. opts.h : hauteur de l'affiche ; opts.noTitle. */
export function posterCard(item, opts) {
  opts = opts || {};
  const c = el('div', { class: 'card' + (opts.cls ? ' ' + opts.cls : '') });
  const p = el('div', { class: 'post' }); if (opts.h) p.style.height = opts.h + 'px';
  if (item.poster) setBg(p, item.poster);
  else { const ph = el('div', { class: 'ph', html: icon(opts.kind === 'series' || item.kind === 'series' ? 'series' : 'film') }); ph.appendChild(el('b', { text: item.name || '' })); p.appendChild(ph); }
  if (opts.progress != null) { const g = el('div', { class: 'pg' }); g.appendChild(el('i', { style: { width: Math.round(100 * opts.progress) + '%' } })); p.appendChild(g); }
  c.appendChild(p);
  if (!opts.noTitle) c.appendChild(el('div', { class: 'ptit', text: item.name || '' }));
  return c;
}
/** Vignette « Reprendre » : image 16:9, barre rouge, titre. */
export function resumeCard(r) {
  const c = posterCard({ name: r.title || 'Lecture en cours', poster: r.poster }, { h: 105, progress: r.dur ? r.pos / r.dur : 0, cls: 'wide' });
  c.style.width = '187.5px';
  return c;
}
export function initials(n) {
  const w = String(n || '').replace(/\b(HD|FHD|UHD|SD|4K|TV)\b/gi, ' ').replace(/[^0-9A-Za-zÀ-ÿ\u0600-\u06FF ]+/g, ' ').trim().split(/\s+/).filter(Boolean);
  const s = w.length > 1 ? w[0][0] + w[1][0] : (w[0] || String(n || '?')).slice(0, 2);
  return s.toUpperCase();
}
const CC = ['#2f6fe0', '#d64545', '#1f9d6b', '#8a55d6', '#d9822b', '#1a8fb3', '#c23f86', '#5b6b82', '#2bb39a', '#b9852a'];
function hash(s) { let h = 0; s = String(s || ''); for (let i = 0; i < s.length; i++) h = (h * 31 + s.charCodeAt(i)) | 0; return Math.abs(h); }
/** Logo de chaîne : celui de la playlist, sinon initiales sur un dégradé propre à la chaîne. */
export function clog(ch, cls) {
  const n = el('span', { class: 'clog' + (cls ? ' ' + cls : '') });
  if (/^https?:\/\//i.test(ch.logo || '')) { n.classList.add('img'); setBg(n, ch.logo); }
  else { const i = hash(ch.n) % 10; n.style.backgroundImage = 'linear-gradient(135deg, ' + CC[i] + ', ' + CC[(i + 3) % 10] + ')'; n.textContent = initials(ch.n); }
  return n;
}
/** Ligne de chaîne : numéro, logo, nom, cœur des favoris. */
export function channelRow(ch, opts) {
  opts = opts || {};
  const r = el('div', { class: 'lrow' + (opts.playing ? ' playing' : '') + (opts.sel ? ' sel' : '') });
  if (!opts.noNum) r.appendChild(el('span', { class: 'num', text: ch.num != null ? String(ch.num) : '' }));
  r.appendChild(clog(ch, opts.logoCls));
  r.appendChild(el('span', { class: 'nm', text: ch.n }));
  if (opts.fav != null) r.insertAdjacentHTML('beforeend', icon('heart', 'fav' + (opts.fav ? ' on' : '')));
  if (opts.live) r.appendChild(el('span', { class: 'pill live', text: opts.live === true ? 'EN DIRECT' : opts.live }));
  if (opts.src) r.appendChild(el('span', { class: 'ct', text: opts.src }));
  return r;
}
/** Ligne de liste simple (bouquet, catégorie, saison). */
export function listRow(label, count, opts) {
  opts = opts || {};
  const r = el('div', { class: 'lrow' + (opts.sel ? ' sel' : '') });
  if (opts.ic) r.insertAdjacentHTML('beforeend', icon(opts.ic));
  r.appendChild(el('span', { class: 'nm', text: label }));
  if (count != null) r.appendChild(el('span', { class: 'ct', text: String(count) }));
  return r;
}
/** Aide en bas d'écran : [['OK', 'Ouvrir'], ['back', 'Retour'], ['◀ ▶', 'Parcourir']]. */
export function hints(list) {
  const h = el('div', { class: 'hints' });
  list.forEach((p) => {
    const s = el('span');
    const k = el('span', { class: 'k' });
    if (p[0] === 'back') k.innerHTML = icon('back'); else k.textContent = p[0];
    if (p[0]) s.appendChild(k); s.appendChild(document.createTextNode(p[1]));
    h.appendChild(s);
  });
  return h;
}
export function emptyState(text, btnLabel, onOk) {
  const s = el('div', { class: 'state' });
  s.appendChild(el('div', { text }));
  if (btnLabel) { const b = el('div', { class: 'btn primary f', text: btnLabel }); b.__ok = onOk; s.appendChild(el('div', null, b)); }
  return s;
}
export function button(label, onOk, opts) {
  opts = opts || {};
  const b = el('div', { class: 'btn f' + (opts.primary ? ' primary' : '') + (opts.danger ? ' danger' : '') + (opts.cls ? ' ' + opts.cls : ''), html: (opts.ic ? icon(opts.ic) : '') + (label ? '<span></span>' : '') });
  if (label) b.lastChild.textContent = label; b.__ok = onOk; return b;
}
export function pill(text, cls) { return el('span', { class: 'pill ' + (cls || 'q'), text }); }
export function progressBar(ratio, red) { const b = el('div', { class: 'bar' + (red ? ' r' : '') }); b.appendChild(el('i', { style: { width: Math.max(0, Math.min(100, Math.round(100 * (ratio || 0)))) + '%' } })); return b; }
/** Image de fond chargée sans bloquer : une affiche absente laisse le fond uni. */
export function setBg(node, url) {
  if (!url || !/^https?:\/\//i.test(url)) return;
  node.style.backgroundImage = 'url("' + String(url).replace(/["\\\n]/g, '') + '")';
}
/** Ligne de réglage : pictogramme bleu, titre, précision, valeur + chevron, ou interrupteur (toggle). */
export function settingRow(o) {
  const r = el('div', { class: 'srow f noscale' });
  if (o.ic) r.insertAdjacentHTML('beforeend', icon(o.ic));
  const tx = el('div', { class: 'tx' }); tx.appendChild(el('b', { text: o.title })); if (o.sub) tx.appendChild(el('span', { text: o.sub })); r.appendChild(tx);
  if (o.toggle != null) r.appendChild(el('span', { class: 'tog' + (o.toggle ? ' on' : '') }));
  else {
    if (o.value != null) r.appendChild(el('div', { class: 'val', text: o.value }));
    if (o.chevron !== false) r.insertAdjacentHTML('beforeend', icon('chev', 'chv'));
  }
  r.__ok = o.onOk; return r;
}
/** Pastille dorée au cadenas (sortie du récepteur, code administrateur, licence). */
export function lockBadge() { return el('div', { class: 'lockb', html: icon('lock') }); }
