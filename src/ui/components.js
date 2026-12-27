import { el, fmtTime, fmtDay, fmtDate, fmtRemaining } from '../core/util.js';
import { icon } from './icons.js';
import { expiryOf } from '../data/sources.js';
// Éléments d'interface partagés par les écrans : signature, horloge, menu fixe, cartes, aides.

const MARK = '<svg class="mark" viewBox="0 0 24 26" aria-hidden="true"><path d="M5 3.5v19a1.2 1.2 0 0 0 1.8 1l15-9.5a1.2 1.2 0 0 0 0-2L6.8 2.5A1.2 1.2 0 0 0 5 3.5z" fill="#108CFF"/><path d="M5 3.5v19l7.5-4.8V8.3z" fill="#39B7FF" opacity=".55"/></svg>';
export function brand() { return el('div', { class: 'brand', html: MARK + '<span>TVPlayer <b>One</b></span>' }); }

/** Horloge en haut à droite (mise à jour à la minute, sans minuterie à la seconde). */
export function clock() {
  const c = el('div', { class: 'clock' });
  const draw = () => { const n = Date.now(); c.innerHTML = fmtTime(n) + '<small>' + fmtDay(n) + '</small>'; };
  draw();
  const t = setInterval(draw, 30e3); c.__stop = () => clearInterval(t);
  return c;
}

export const RUBRICS = [
  { id: 'home', label: 'Accueil', ic: 'home' },
  { id: 'live', label: 'TV en direct', ic: 'tv' },
  { id: 'movie', label: 'Films', ic: 'film' },
  { id: 'series', label: 'Séries', ic: 'layers' },
  { id: 'search', label: 'Recherche', ic: 'search' },
  { id: 'fav', label: 'Favoris', ic: 'star' },
  { id: 'settings', label: 'Réglages', ic: 'gear' },
];
/** Menu fixe du mode Avancé (maquette 01) avec l'encadré Premium : nom de la playlist et expiration. */
export function sidebar(onPick) {
  const side = el('div', { class: 'side', 'data-zone': 'side' });
  side.appendChild(brand());
  const items = {};
  RUBRICS.forEach((r) => {
    const n = el('div', { class: 'item f noscale', html: icon(r.ic) + '<span>' + r.label + '</span>' });
    n.__ok = () => onPick(r.id, true);
    n.__focus = () => onPick(r.id, false);
    items[r.id] = n; side.appendChild(n);
  });
  side.appendChild(el('div', { class: 'spacer' }));
  const prem = el('div', { class: 'premium' }); side.appendChild(prem);
  return {
    el: side, items, prem,
    select(id) { Object.keys(items).forEach((k) => items[k].classList.toggle('sel', k === id)); },
    setSource(src) {
      const exp = expiryOf(src);
      prem.innerHTML = '<div class="t">' + icon('crown') + 'Premium</div>';
      prem.appendChild(el('div', { class: 'n', text: src ? src.name : 'Aucune playlist' }));
      if (exp) prem.appendChild(el('div', { class: 'd', text: (exp < Date.now() ? 'Expirée le ' : 'Exp. : ') + fmtDate(exp) }));
    },
  };
}

/** Affiche de film ou de série. */
export function posterCard(item, opts) {
  opts = opts || {};
  const c = el('div', { class: 'card' + (opts.cls ? ' ' + opts.cls : '') });
  if (item.poster) setBg(c, item.poster); else { const ph = el('div', { class: 'ph' }); ph.innerHTML = icon(item.kind === 'series' ? 'layers' : 'film'); c.appendChild(ph); }
  const cap = el('div', { class: 'cap', text: item.name });
  const chips = el('div', { class: 'chips' });
  if (item.year) chips.appendChild(el('span', { class: 'chip', text: item.year }));
  if (item.rating) chips.appendChild(el('span', { class: 'chip', text: '★ ' + item.rating }));
  if (opts.kind === 'series') chips.appendChild(el('span', { class: 'chip', text: 'Série' }));
  if (chips.firstChild) cap.appendChild(chips);
  c.appendChild(cap);
  return c;
}
/** Carte large « Reprendre la lecture » avec la barre de progression. */
export function resumeCard(r) {
  const c = el('div', { class: 'card wide' });
  const th = el('div', { class: 'thumb' }); if (r.poster) setBg(th, r.poster); c.appendChild(th);
  const b = el('div', { class: 'body' });
  b.appendChild(el('b', { text: r.title || 'Lecture en cours' }));
  b.appendChild(el('div', { class: 'tiny sec', text: fmtRemaining(r.dur - r.pos) }));
  const bar = el('div', { class: 'bar' }); bar.appendChild(el('i', { style: { width: Math.round(100 * r.pos / r.dur) + '%' } })); b.appendChild(bar);
  c.appendChild(b); return c;
}
/** Ligne de chaîne : numéro, logo, nom, étoile des favoris. */
function initials(n) {
  const w = String(n || '').replace(/[^0-9A-Za-zÀ-ÿ\u0600-\u06FF ]+/g, ' ').trim().split(/\s+/).filter(Boolean);
  return (w.length > 1 ? w[0][0] + w[1][0] : (w[0] || '').slice(0, 2)).toUpperCase();
}
export function channelRow(ch, opts) {
  opts = opts || {};
  const r = el('div', { class: 'lrow' + (opts.playing ? ' playing' : '') + (opts.sel ? ' sel' : '') });
  r.appendChild(el('span', { class: 'num', text: ch.num != null ? String(ch.num) : '' }));
  // Emplacement du logo toujours présent (initiales si la playlist n'en fournit pas) : les noms restent alignés.
  const hasLogo = /^https?:\/\//i.test(ch.logo || '');
  const logo = el('span', { class: 'logo' + (hasLogo ? '' : ' ph') }); if (hasLogo) setBg(logo, ch.logo); else logo.textContent = initials(ch.n); r.appendChild(logo);
  r.appendChild(el('span', { class: 'nm', text: ch.n }));
  if (opts.fav != null) r.insertAdjacentHTML('beforeend', icon('star', 'fav' + (opts.fav ? ' on' : '')));
  if (opts.src) r.appendChild(el('span', { class: 'ct', text: opts.src }));
  return r;
}
/** Ligne de liste simple (bouquet, catégorie, réglage court). */
export function listRow(label, count, opts) {
  opts = opts || {};
  const r = el('div', { class: 'lrow' + (opts.sel ? ' sel' : '') });
  if (opts.ic) r.insertAdjacentHTML('beforeend', icon(opts.ic));
  r.appendChild(el('span', { class: 'nm', text: label }));
  if (count != null) r.appendChild(el('span', { class: 'ct', text: String(count) }));
  return r;
}
/** Aide en bas d'écran : [['OK', 'regarder'], ['back', 'menu principal']]. */
export function hints(list) {
  const h = el('div', { class: 'hints' });
  list.forEach((p, i) => {
    if (i) h.appendChild(el('span', { class: 'dot', text: '·' }));
    const k = el('span', { class: 'k' });
    if (p[0] === 'back') k.innerHTML = icon('back'); else k.textContent = p[0];
    h.appendChild(k); h.appendChild(el('span', { text: p[1] }));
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
  const b = el('div', { class: 'btn f' + (opts.primary ? ' primary' : '') + (opts.danger ? ' danger' : ''), html: (opts.ic ? icon(opts.ic) : '') + '<span></span>' });
  b.lastChild.textContent = label; b.__ok = onOk; return b;
}
/** Image de fond chargée sans bloquer : une affiche absente laisse le fond uni. */
export function setBg(node, url) {
  if (!url || !/^https?:\/\//i.test(url)) return;
  node.style.backgroundImage = 'url("' + String(url).replace(/["\\\n]/g, '') + '")';
}
/** Ligne de réglage : pictogramme, titre, sous-titre, valeur à droite. */
export function settingRow(o) {
  const r = el('div', { class: 'srow f' });
  if (o.ic) r.insertAdjacentHTML('beforeend', icon(o.ic));
  const tx = el('div', { class: 'tx' }); tx.appendChild(el('b', { text: o.title })); if (o.sub) tx.appendChild(el('span', { text: o.sub })); r.appendChild(tx);
  if (o.value != null) r.appendChild(el('div', { class: 'val' + (o.on ? ' on' : ''), text: o.value }));
  if (o.chevron !== false && !o.value) r.insertAdjacentHTML('beforeend', icon('chevron'));
  r.__ok = o.onOk; return r;
}
export function pageTitle(ic, text) { const t = el('div', { class: 'page-title', html: icon(ic) + '<h1></h1>' }); t.lastChild.textContent = text; return t; }
