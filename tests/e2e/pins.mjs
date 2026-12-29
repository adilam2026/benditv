// Bouquets favoris, volet gauche compact (épinglés, séparateur, autres), onglets, appui long et espace Favoris
// (maquettes validées le 29 décembre 2026, puis maquettes compactes validées le même jour après la recette).
// Navigateur Chromium sans écran piloté au clavier comme une télécommande. Ce n'est PAS un test sur téléviseur.
import { mkdirSync, writeFileSync, rmSync } from 'node:fs';
import { join } from 'node:path';
import { launchPersistent } from './browser.mjs';
import { start, stats, liveNames } from '../fixtures/server.mjs';

const OUT = process.env.OUT || 'out/e2e-pins';
const PORT = 8099, BASE = 'http://localhost:' + PORT;
rmSync(join(OUT, 'captures'), { recursive: true, force: true }); mkdirSync(join(OUT, 'captures'), { recursive: true });
const PROFILE = '/tmp/tvp1-e2e-pins'; rmSync(PROFILE, { recursive: true, force: true });
const LONGAR = 'AR| قنوات عربية متنوعة · Bouquet Charge 1 200 chaînes';
liveNames(['MA| MAROC', 'FR| DOCUMENTAIRES', 'AR| BEIN SPORTS 4K', 'FR| JEUNESSE', LONGAR]);

const results = []; const captures = []; let shotN = 1; const metrics = {};
function ok(name, cond, detail) { results.push({ name, ok: !!cond, detail: detail == null ? '' : String(detail) }); console.log((cond ? 'OK   ' : 'ÉCHEC') + ' ' + name + (detail != null ? ' — ' + detail : '')); }
const srv = await start(PORT);
const ctx = await launchPersistent(PROFILE);
const p = ctx.pages()[0] || await ctx.newPage();
const errors = []; p.on('pageerror', (e) => errors.push(e.message));
const wait = (ms) => p.waitForTimeout(ms);
async function key(k, n, gap) { for (let i = 0; i < (n == null ? 1 : n); i++) { await p.keyboard.press(k); await wait(gap || 160); } }
/** Appui long sur OK, comme une télécommande maintenue : touche enfoncée, répétitions, puis relâchée. */
async function longOk(ms) { await p.keyboard.down('Enter'); for (let t = 0; t < (ms || 900); t += 150) { await wait(150); } await p.keyboard.up('Enter'); await wait(300); }
async function top() { return p.evaluate(() => { const a = window.__tvp1.app.top(); return a ? a.name : null; }); }
async function shot(name, caption) { const f = String(shotN++).padStart(2, '0') + '-' + name + '.png'; await p.evaluate(() => { const t = document.querySelector('.toast'); if (t) t.style.display = 'none'; }); await p.screenshot({ path: join(OUT, 'captures', f) }); captures.push({ file: f, caption }); }
async function focusText(label, sel) { return p.evaluate(([l, s2]) => { const b = [...[...document.querySelectorAll('.screen')].pop().querySelectorAll('' + (s2 || '.f'))].filter((x) => x.offsetParent).find((x) => x.textContent.trim() === l || x.textContent.includes(l)); if (b) window.__tvp1.nav.focus(b); return !!b; }, [label, sel || '']); }
const where = () => p.evaluate(() => { const c = window.__tvp1.nav.cur; if (!c) return 'aucun'; if (c.closest('.side')) return 'menu:' + c.textContent.trim(); if (c.closest('.c-channels')) return 'chaine:' + c.textContent.trim(); if (c.closest('.cm-list')) return 'categorie:' + c.textContent.trim(); if (c.closest('.reo')) return 'reorg:' + c.textContent.trim(); return 'autre:' + c.className + ':' + c.textContent.trim().slice(0, 40); });
const MENU = ['Accueil', 'TV en direct', 'Films', 'Séries', 'Guide TV', 'Favoris', 'Recherche', 'Réglages'];
async function menu(label) {
  for (let i = 0; i < 5; i++) { if (await p.evaluate(() => !!document.querySelector('.side .focused'))) break; await key('Escape'); await wait(250); }
  await key('ArrowUp', 8, 50);
  await key('ArrowDown', MENU.indexOf(label), 90); await key('Enter'); await wait(900);
}
async function boot() { await p.waitForFunction(() => window.__tvp1 && window.__tvp1.app.top(), null, { timeout: 30000 }); }
const srcId = () => p.evaluate(() => JSON.parse(localStorage.getItem('tvp1.activeSource')));
const pinsStored = (sid, kind) => p.evaluate(([s, k]) => JSON.parse(localStorage.getItem('tvp1.pins:' + s + ':' + k) || '[]'), [sid, kind]);
/** Lignes du volet : p: épinglée, c: autre catégorie, i: message ; « — » marque le séparateur fin. */
const menuRows = () => p.evaluate(() => { const l = [...[...document.querySelectorAll('.screen')].pop().querySelectorAll('.cm-list')].find((x) => x.offsetParent); if (!l) return null; const c = l.__ctrl; const out = []; c.items.forEach((x, i) => { if (i === c.sepAt) out.push('—'); out.push((x.info ? 'i:' : x.pin ? 'p:' : 'c:') + x.name); }); return out; });
/** Sélectionne une ligne du volet par son type (p épinglée, c autre) et son nom. */
const selRow = (t, name) => p.evaluate(([t2, n]) => { const l = [...[...document.querySelectorAll('.screen')].pop().querySelectorAll('.cm-list')].find((x) => x.offsetParent); if (!l) return false; const c = l.__ctrl; const i = c.items.findIndex((x) => (t2 === 'p' ? x.pin : (!x.info && !x.pin)) && x.name === n); if (i < 0) return false; c.select(i, true); return true; }, [t, name]);
const tabsText = () => p.evaluate(() => [...[...document.querySelectorAll('.screen')].pop().querySelectorAll('.ptabs .ptab')].filter((x) => x.offsetParent).map((x) => (x.classList.contains('on') ? '*' : '') + x.textContent));
const modalOpts = () => p.evaluate(() => [...document.querySelectorAll('.modal .dialog .opt')].map((x) => x.textContent.trim()));
/** Appui long sur OK puis choix dans le menu de la ligne. */
async function longChoose(label) { await longOk(900); const o = await modalOpts(); if (label) { await focusModal(label); await key('Enter'); await wait(300); } return o; }
/** Aucun bleu pour l'interaction : couleurs calculées des éléments visibles, hors affiches, logos, drapeaux et vidéo. */
/** Thème clair : texte illisible (clair sur clair, sombre sur sombre), d'après la couleur du texte et du premier fond opaque. */
const contrastScan = () => p.evaluate(() => {
  const L = (c) => { const v = (c.match(/[\d.]+/g) || []).map(Number); if (v.length < 3) return null; const a = v.length > 3 ? v[3] : 1; return { l: (0.2126 * v[0] + 0.7152 * v[1] + 0.0722 * v[2]) / 255, a }; };
  const bad = []; const scr = [...document.querySelectorAll('.screen')].pop(); const roots = [scr].concat([...document.querySelectorAll('.modal')]);
  roots.forEach((root) => root.querySelectorAll('*').forEach((e) => {
    if (!e.getClientRects().length || ![...e.childNodes].some((n) => n.nodeType === 3 && n.textContent.trim())) return;
    if (e.closest('.post, .pv, .tile.r3d, .bqv, .bqlogos, .clog, video, .ph')) return;
    const t = L(getComputedStyle(e).color); if (!t || t.a < 0.4) return;
    let x = e, bg = null; while (x && x.nodeType === 1) { const cs = getComputedStyle(x); const b = L(cs.backgroundColor); if (b && b.a >= 0.5) { bg = b.l; break; } if (cs.backgroundImage && cs.backgroundImage !== 'none' && !x.classList.contains('screen')) { bg = -1; break; } x = x.parentElement; }
    if (bg == null) bg = getComputedStyle(document.body).backgroundColor ? L(getComputedStyle(document.body).backgroundColor).l : 0;
    if (bg < 0) return;
    if (Math.abs(t.l - bg) < 0.35) bad.push(e.className + ' « ' + e.textContent.trim().slice(0, 18) + ' »');
  }));
  return [...new Set(bad)].slice(0, 10);
});
const blueScan = () => p.evaluate(() => {
  const hits = []; const scr = [...document.querySelectorAll('.screen')].pop(); const roots = [scr].concat([...document.querySelectorAll('.modal')]);
  const blue = (str) => { const re = /rgba?\(([^)]+)\)/g; let m; while ((m = re.exec(str))) { const v = m[1].split(',').map((x) => parseFloat(x)); const [r, g, b] = v; const a = v.length > 3 ? v[3] : 1; if (a < 0.12) continue; const mx = Math.max(r, g, b) / 255, mn = Math.min(r, g, b) / 255; const l = (mx + mn) / 2, d = mx - mn; if (d < 0.08) continue; const sat = d / (1 - Math.abs(2 * l - 1)); let h; if (mx === r / 255) h = 60 * (((g - b) / 255 / d) % 6); else if (mx === g / 255) h = 60 * ((b - r) / 255 / d + 2); else h = 60 * ((r - g) / 255 / d + 4); if (h < 0) h += 360; if (h >= 185 && h <= 260 && sat > 0.25) return true; } return false; };
  roots.forEach((root) => root.querySelectorAll('*').forEach((e) => {
    if (!e.getClientRects().length || e.closest('.clog, .bqm, .bqv, .post, .pv, .ph, .lg, svg.bqm, img, video, .tvic, .rubic')) return;
    const cs = getComputedStyle(e); const s = [cs.color, cs.backgroundColor, cs.borderTopColor, cs.borderLeftColor, cs.boxShadow, cs.backgroundImage, cs.outlineColor, cs.fill, cs.stroke].join(' ');
    if (blue(s)) hits.push((e.className && e.className.baseVal == null ? e.className : e.tagName) + '');
  }));
  return [...new Set(hits)].slice(0, 12);
});
const focusModal = (label) => p.evaluate((l) => { const b = [...document.querySelectorAll('.modal .dialog .f')].find((x) => x.textContent.includes(l)); if (b) window.__tvp1.nav.focus(b); return !!b; }, label);
const homeCards = () => p.evaluate(() => [...[...document.querySelectorAll('.screen')].pop().querySelectorAll('.bqrow .bqcard:not(.add) .bqt b')].filter((x) => x.offsetParent).map((x) => (x.querySelector('.pfx') ? x.querySelector('.pfx').textContent + '| ' : '') + x.lastChild.textContent));
/** Chevauchements et débordements : menu Catégories (Direct) et cartes de bouquets. */
const layoutCheck = () => p.evaluate(() => {
  const bad = []; const vis = (x) => x.offsetParent !== null;
  const col = [...[...document.querySelectorAll('.screen')].pop().querySelectorAll('.c-groups, .vx-cats')].find(vis);
  if (col) {
    const cr = col.getBoundingClientRect();
    col.querySelectorAll('.cm-list .vitem').forEach((r) => { if (!vis(r)) return; const a = r.getBoundingClientRect(); if (a.bottom < cr.top || a.top > cr.bottom) return; if (a.right > cr.right + 1 || a.left < cr.left - 1) bad.push('ligne hors colonne'); const ct = r.querySelector('.ct'), nm = r.querySelector('.nm, b'); if (ct && nm && nm.getBoundingClientRect().right > ct.getBoundingClientRect().left + 1) bad.push('nom sur le compteur'); if (!r.classList.contains('vgrow') && r.scrollHeight > r.clientHeight + 2) bad.push('texte sur deux lignes : ' + r.textContent.slice(0, 30)); });
    const rs = [...col.querySelectorAll('.cm-list .vitem')].filter(vis).map((x) => x.getBoundingClientRect()).sort((a, b) => a.top - b.top); for (let i = 1; i < rs.length; i++) if (rs[i].top < rs[i - 1].bottom - 0.5) bad.push('lignes superposées');
    const q = col.querySelector('.cm-q').getBoundingClientRect(); const first = col.querySelector('.cm-list').getBoundingClientRect(); if (q.bottom > first.top + 1) bad.push('recherche sur la liste');
  }
  const cards = [...[...document.querySelectorAll('.screen')].pop().querySelectorAll('.bqcard')].filter(vis).map((c) => ({ c, r: c.getBoundingClientRect() }));
  for (let i = 0; i < cards.length; i++) {
    const t = cards[i].c.querySelector('.bqt b'); if (t && t.getBoundingClientRect().right > cards[i].r.right + 1) bad.push('nom hors carte');
    for (let j = i + 1; j < cards.length; j++) { const a = cards[i].r, b = cards[j].r; if (a.left < b.right - 1 && b.left < a.right - 1 && a.top < b.bottom - 1 && b.top < a.bottom - 1) bad.push('cartes superposées'); }
  }
  return { rows: col ? col.querySelectorAll('.cm-list .vitem').length : 0, cards: cards.length, bad: [...new Set(bad)] };
});
async function keysP95() { return p.evaluate(() => { const k = window.__tvp1.app.perf.keys.slice().sort((a, b) => a - b); const q = (x) => Math.round(k[Math.min(k.length - 1, Math.floor(k.length * x))] || 0); return { n: k.length, med: q(0.5), p95: q(0.95) }; }); }
const resetKeys = () => p.evaluate(() => { window.__tvp1.app.perf.keys.length = 0; });

try {
  await p.goto(BASE + '/'); await boot(); await wait(500);
  await focusText('Xtream Codes', '.aopt'); await key('Enter'); await wait(500);
  await key('Enter'); await p.keyboard.type('http://localhost:' + PORT); await key('Enter'); await key('ArrowDown'); await key('Enter'); await p.keyboard.type('demo'); await key('Enter'); await key('ArrowDown'); await key('Enter'); await p.keyboard.type('essai'); await key('Enter'); await key('ArrowDown'); await key('ArrowDown'); await focusText('Vérifier et ajouter', '.btn');
  await key('Enter'); await p.waitForFunction(() => window.__tvp1.app.top().name === 'mode', null, { timeout: 30000 });
  await focusText('Avancé', '.mode'); await key('Enter'); await wait(1800);
  ok('Mode Avancé', (await top()) === 'advanced', await top());
  const A = await srcId();

  // 1. Accueil sans épingle : bouton « Choisir mes bouquets », rien d'autre ne change.
  const e0 = await p.evaluate(() => { const b = [...document.querySelectorAll('.screen')].pop().querySelector('.bqempty'); return b ? b.textContent : ''; });
  ok('Accueil : rangée vide et bouton « Choisir mes bouquets »', /Aucun bouquet favori sur ce téléviseur/.test(e0) && /Choisir mes bouquets/.test(e0), e0.slice(0, 90));
  await p.evaluate(() => { const r = [...document.querySelectorAll('.screen')].pop().querySelector('.rows'); if (r) r.scrollTop = 0; });
  await focusText('Choisir mes bouquets', '.bqempty .btn'); await wait(300); await shot('accueil-sans-bouquet', 'Accueil : aucun bouquet épinglé, bouton « Choisir mes bouquets »');

  // 2. Favoris entièrement vide.
  await menu('Favoris'); await wait(500);
  const fe = await p.evaluate(() => { const b = [...document.querySelectorAll('.screen')].pop().querySelector('.favnone'); return b ? b.textContent : ''; });
  ok('Favoris vide : « Pas encore de favoris » et trois boutons', /Pas encore de favoris/.test(fe) && /Aller au Direct/.test(fe) && /Films/.test(fe) && /Séries/.test(fe), fe.slice(0, 80));
  await shot('favoris-vide', 'Favoris : rien d’épinglé ni de favori, trois accès directs');

  // 3. « Choisir mes bouquets » ouvre Direct ; volet compact sans intertitre, onglets dans l'en-tête.
  await menu('Accueil'); await wait(600);
  const fc = await focusText('Choisir mes bouquets', '.bqempty .btn'); const w0 = await where(); const sc = await p.evaluate(() => [...document.querySelectorAll('.screen')].map((x) => x.className).join(' / '));
  ok('Accueil : bouton « Choisir mes bouquets » atteint', fc && /Choisir/.test(w0), w0 + ' — ' + sc);
  await key('Enter'); await wait(1500);
  const rows0 = await menuRows();
  ok('Volet compact : seulement les bouquets du serveur (ni intertitre, ni raccourci, ni bouton Réorganiser)', rows0 && rows0.length === 5 && rows0.every((x) => x.startsWith('c:')), rows0 && rows0.join(' | '));
  const tb0 = await tabsText();
  ok('Onglets de l’en-tête : Bouquets, Toutes les chaînes, Mes favoris', /^\*Bouquets,Toutes les chaînes[\d\u202f]+,Mes favoris0$/.test(tb0.join(',')), tb0.join(', '));
  ok('« Choisir mes bouquets » : focus sur le premier bouquet du serveur', /^categorie:MA\| MAROC/.test(await where()), await where());
  const qtxt = await p.evaluate(() => [...document.querySelectorAll('.screen')].pop().querySelector('.c-groups .cm-q .qt').textContent);
  ok('Recherche en tête du volet : « Rechercher un bouquet »', qtxt === 'Rechercher un bouquet', qtxt);

  // 4. OK bref : ouvre les chaînes, n'épingle pas.
  await key('Enter'); await wait(500);
  ok('OK bref sur un bouquet : ses chaînes, sans épingler', /^chaine:/.test(await where()) && (await pinsStored(A, 'live')).length === 0, await where());
  await key('ArrowLeft'); await wait(300);
  ok('◀ depuis les chaînes : retour sur le bouquet ouvert', /^categorie:MA\| MAROC/.test(await where()), await where());

  // 5. Appui long : menu de la ligne, puis Épingler. Quatre bouquets, l'un avec la touche jaune.
  let t0 = 0; const o1 = await longChoose(null);
  ok('Appui long sur un bouquet : menu Épingler, Ouvrir, Annuler', o1.join(',') === 'Épingler,Ouvrir le bouquet,Annuler', o1.join(', '));
  await shot('direct-appui-long-epingler', 'Appui long sur OK : menu de la ligne (Épingler, Ouvrir le bouquet, Annuler)');
  ok('Appui maintenu : le menu reste ouvert (pas de choix involontaire)', (await pinsStored(A, 'live')).length === 0 && o1.length === 3, JSON.stringify(await pinsStored(A, 'live')));
  await key('Enter'); await wait(400);
  ok('Épingler : bouquet épinglé', JSON.stringify(await pinsStored(A, 'live')) === '["1"]', JSON.stringify(await pinsStored(A, 'live')));
  ok('Après épinglage : le focus reste sur le bouquet, rien ne s’ouvre', /^categorie:MA\| MAROC/.test(await where()) && (await top()) === 'advanced', await where());
  for (const n of ['AR| BEIN SPORTS 4K', 'FR| DOCUMENTAIRES']) { await selRow('c', n); await wait(150); await longChoose('Épingler'); }
  await selRow('c', 'FR| JEUNESSE'); await wait(150); await key('F3'); await wait(300);
  ok('Touche jaune : épingler aussi', JSON.stringify(await pinsStored(A, 'live')) === '["1","3","2","4"]', JSON.stringify(await pinsStored(A, 'live')));
  const rows1 = await menuRows();
  ok('Épinglés en tête dans l’ordre choisi, séparateur fin, puis les autres bouquets', rows1.join(',') === 'p:MA| MAROC,p:AR| BEIN SPORTS 4K,p:FR| DOCUMENTAIRES,p:FR| JEUNESSE,—,c:' + LONGAR, rows1.join(' | '));
  ok('Aucun bouquet ne disparaît : épinglés + autres = bouquets du serveur', rows1.filter((x) => /^[pc]:/.test(x)).length === 5, rows1.filter((x) => /^[pc]:/.test(x)).length + ' bouquets');
  const sepOk = await p.evaluate(() => { const l = [...[...document.querySelectorAll('.screen')].pop().querySelectorAll('.cm-list')].find((x) => x.offsetParent); const s2 = l.querySelector('.vsep'); if (!s2) return 'absent'; const r = s2.getBoundingClientRect(); const a = l.__ctrl.pool[3].getBoundingClientRect(), b = l.__ctrl.pool[4].getBoundingClientRect(); return r.top >= a.bottom - 0.5 && r.bottom <= b.top + 0.5 ? 'ok' : 'mal placé'; });
  ok('Séparateur fin entre épinglés et autres, sans chevauchement', sepOk === 'ok', sepOk);
  const pinVis = await p.evaluate(() => { const l = [...[...document.querySelectorAll('.screen')].pop().querySelectorAll('.cm-list')].find((x) => x.offsetParent); return [...l.querySelectorAll('.lrow.pinrow')].map((r) => !!r.querySelector('.ic.pm')).every(Boolean) && l.querySelectorAll('.lrow.pinrow').length === 4; });
  ok('Lignes épinglées : petite épingle et fond légèrement teinté', pinVis);
  await selRow('p', 'AR| BEIN SPORTS 4K'); await wait(400);
  await shot('direct-volet-compact', 'Direct : volet compact (recherche, épinglés, séparateur, autres) et onglets en pastilles');

  // 5 bis. Nom complet au focus, arabe et français mêlés : la ligne s'agrandit, rien ne se chevauche.
  await selRow('c', LONGAR); await wait(400);
  const gr = await p.evaluate(() => { const l = [...[...document.querySelectorAll('.screen')].pop().querySelectorAll('.cm-list')].find((x) => x.offsetParent); const c = l.__ctrl; const n = window.__tvp1.nav.cur; const nm = n.querySelector('.nm'); const r = n.getBoundingClientRect(); const others = Object.values(c.pool).filter((x) => x !== n).map((x) => x.getBoundingClientRect()); return { h: Math.round(r.height), rowH: c.o.rowH, full: nm.scrollWidth <= nm.clientWidth + 1 && nm.scrollHeight <= nm.clientHeight + 1, dir: getComputedStyle(nm).unicodeBidi, overlap: others.some((o2) => o2.top < r.bottom - 0.5 && o2.bottom > r.top + 0.5) }; });
  ok('Focus sur un nom long arabe et français : nom complet sur deux lignes, sans points de suspension', gr.h > gr.rowH && gr.full, gr.h + ' px pour ' + gr.rowH + ' px');
  ok('Nom long : aucune ligne ne chevauche la ligne agrandie ; texte bidirectionnel', !gr.overlap && gr.dir === 'plaintext', JSON.stringify(gr));
  await shot('direct-nom-complet-au-focus', 'Focus sur un nom long arabe et français : la ligne s’agrandit pour montrer le nom entier');
  await key('ArrowRight'); await wait(250);
  const gr2 = await p.evaluate(() => { const l = [...[...document.querySelectorAll('.screen')].pop().querySelectorAll('.cm-list')].find((x) => x.offsetParent); return { gi: l.__ctrl.gi, h: Math.round(l.__ctrl.pool[4].getBoundingClientRect().height) }; });
  ok('Focus sur les chaînes : la ligne reprend sa hauteur', gr2.gi === -1, JSON.stringify(gr2));
  await key('ArrowLeft'); await wait(250);

  // 6. Retirer : appui long sur un bouquet épinglé, menu Retirer / Déplacer / Ouvrir / Annuler.
  await selRow('p', 'FR| JEUNESSE'); await wait(150);
  const o2 = await longChoose(null);
  ok('Appui long sur un épinglé : Retirer des épinglés, Déplacer, Ouvrir le bouquet, Annuler', o2.join(',') === 'Retirer des épinglés,Déplacer,Ouvrir le bouquet,Annuler', o2.join(', '));
  await shot('direct-appui-long-epingle', 'Appui long sur un bouquet épinglé : Retirer, Déplacer, Ouvrir, Annuler');
  await focusModal('Retirer des épinglés'); await key('Enter'); await wait(400);
  ok('Retirer des épinglés : retiré', JSON.stringify(await pinsStored(A, 'live')) === '["1","3","2"]', JSON.stringify(await pinsStored(A, 'live')));
  ok('Après retrait : le focus reste dans le volet', /^categorie:/.test(await where()), await where());
  await selRow('p', 'MA| MAROC'); await wait(150); await longChoose('Annuler');
  ok('Annuler : rien ne change', JSON.stringify(await pinsStored(A, 'live')) === '["1","3","2"]', JSON.stringify(await pinsStored(A, 'live')));

  // 7. Déplacer sur place : BEIN SPORTS remonte en tête (▲ ▼ puis OK ; Retour annule).
  await selRow('p', 'AR| BEIN SPORTS 4K'); await wait(150); await longChoose('Déplacer');
  const mv = await p.evaluate(() => { const n = window.__tvp1.nav.cur; return n && n.classList.contains('moving') ? n.textContent : ''; });
  ok('Déplacer : la ligne est prise, sans fenêtre', /BEIN/.test(mv) && !(await p.evaluate(() => !!document.querySelector('.modal'))), mv);
  await key('ArrowUp'); await wait(300);
  await shot('direct-deplacer', 'Déplacer : « AR| BEIN SPORTS 4K » remonté en tête (▲ ▼, OK pour poser, Retour pour annuler)');
  ok('Déplacer : rien n’est enregistré avant OK', JSON.stringify(await pinsStored(A, 'live')) === '["1","3","2"]', JSON.stringify(await pinsStored(A, 'live')));
  const hm = await p.evaluate(() => [...[...document.querySelectorAll('.screen')].pop().querySelectorAll('.hints')].filter((x) => x.offsetParent).map((x) => x.textContent).join(' / '));
  ok('Aide pendant le déplacement : Déplacer, Poser ici, Annuler', /Poser ici/.test(hm) && /Annuler/.test(hm), hm);
  await key('Enter'); await wait(400);
  ok('OK : nouvel ordre enregistré sur ce téléviseur', JSON.stringify(await pinsStored(A, 'live')) === '["3","1","2"]', JSON.stringify(await pinsStored(A, 'live')));
  const rows2 = await menuRows();
  ok('Volet dans le nouvel ordre', rows2.slice(0, 3).join(',') === 'p:AR| BEIN SPORTS 4K,p:MA| MAROC,p:FR| DOCUMENTAIRES', rows2.join(' | '));
  await selRow('p', 'MA| MAROC'); await wait(150); await longChoose('Déplacer'); await key('ArrowDown'); await key('Escape'); await wait(400);
  ok('Retour pendant le déplacement : l’ordre ne change pas', JSON.stringify(await pinsStored(A, 'live')) === '["3","1","2"]', JSON.stringify(await pinsStored(A, 'live')));

  // 8. Onglet « Toutes les chaînes », puis une chaîne favorite (règle actuelle, inchangée : touche jaune).
  await key('ArrowUp', 6, 80); await key('ArrowUp'); await wait(200);
  ok('▲ en haut du volet, puis ▲ sur la recherche : onglets de l’en-tête', /ptab/.test(await where()), await where());
  await focusText('Toutes les chaînes', '.ptab'); await key('Enter'); await wait(500);
  ok('Onglet « Toutes les chaînes » : la liste des chaînes', /^chaine:/.test(await where()) && (await tabsText()).some((x) => x.startsWith('*Toutes les chaînes')), await where());
  await key('F3'); await wait(400);
  const tb1 = await tabsText();
  ok('Favori ajouté : le compteur de « Mes favoris » suit', tb1.some((x) => /Mes favoris1$/.test(x)), tb1.join(', '));

  // 9. Recherche dans le volet : épinglés et autres se filtrent.
  await p.evaluate(() => { const q = [...document.querySelectorAll('.screen')].pop().querySelector('.c-groups .cm-q'); window.__tvp1.nav.focus(q); }); await key('Enter'); await wait(300);
  for (const ch of 'SPORT') { await focusText(ch, '.vx-kbd .key'); await key('Enter'); await wait(120); }
  const rq = await menuRows();
  ok('Recherche « SPORT » : seul le bouquet épinglé correspondant', rq.join(',') === 'p:AR| BEIN SPORTS 4K', rq.join(' | '));
  await shot('direct-recherche-categorie', 'Direct : recherche « SPORT » dans le volet');
  await key('Escape'); await wait(300);
  const rb = await menuRows();
  ok('Retour : recherche fermée, volet complet', rb.filter((x) => x.startsWith('c:')).length === 2 && rb.filter((x) => x.startsWith('p:')).length === 3 && rb.includes('—'), rb.length + ' lignes');
  const bl1 = await blueScan(); ok('Direct : aucun bleu pour l’interaction', !bl1.length, bl1.join(', ') || 'aucun');

  // 10. Accueil : Bouquets favoris dans l'ordre choisi, visuels ; OK ouvre directement les chaînes du bouquet.
  await menu('Accueil'); await wait(600);
  ok('Accueil : Bouquets favoris dans l’ordre choisi', (await homeCards()).join(',') === 'AR| BEIN SPORTS 4K,MA| MAROC,FR| DOCUMENTAIRES', (await homeCards()).join(', '));
  const vis = await p.evaluate(() => [...[...document.querySelectorAll('.screen')].pop().querySelectorAll('.bqrow .bqv')].map((x) => x.className.replace('bqv ', '')));
  ok('Visuels : thème sport, drapeau du Maroc, thème documentaires, carte « Gérer mes bouquets »', vis.join(',') === 'theme theme-sport,flag flag-ma,theme theme-doc,add', vis.join(', '));
  const others = await p.evaluate(() => [...[...document.querySelectorAll('.screen')].pop().querySelectorAll('.row > h2')].map((x) => x.textContent));
  ok('Accueil : les autres rangées sont gardées', others.some((x) => /Regardées récemment|Chaînes favorites|Derniers ajouts|Reprendre/.test(x)), others.join(' | '));
  await focusText('BEIN SPORTS 4K', '.bqrow .bqcard'); await wait(400);
  await shot('accueil-bouquets-favoris', 'Accueil : Bouquets favoris épinglés sur ce téléviseur, dans l’ordre choisi');
  const bl2 = await blueScan(); ok('Accueil : aucun bleu pour l’interaction', !bl2.length, bl2.join(', ') || 'aucun');
  t0 = Date.now(); await p.keyboard.press('Enter'); await p.waitForFunction(() => { const c = window.__tvp1.nav.cur; return c && c.closest('.c-channels'); }, null, { timeout: 5000 }); metrics.homeCardToChannelsMs = Date.now() - t0; await wait(400);
  const opened = await p.evaluate(() => { const h = [...document.querySelectorAll('.screen')].pop().querySelector('.c-channels .col-h b'); return h ? h.textContent : ''; });
  ok('Carte d’un bouquet : Direct ouvert sur ses chaînes', opened === 'AR| BEIN SPORTS 4K' && /^chaine:/.test(await where()), opened + ' / ' + await where());

  // 11. Films : épingler une catégorie (épingles propres aux Films), onglets des raccourcis.
  await menu('Films'); await wait(1500);
  const ft = await tabsText();
  ok('Films : onglets Catégories, Tous les films, Mes films favoris, Ajoutés récemment', ft[0] === '*Catégories' && ft.some((x) => /^Tous les films/.test(x)) && ft.some((x) => /^Mes films favoris/.test(x)) && ft.some((x) => /^Ajoutés récemment/.test(x)), ft.join(', '));
  await selRow('c', 'Comédie'); await wait(150); await longChoose('Épingler');
  const fr = await menuRows();
  ok('Films : « Comédie » épinglée en tête, séparateur, autres catégories', fr[0] === 'p:Comédie' && fr[1] === '—' && fr.filter((x) => x.startsWith('c:')).length === 5, fr.join(' | '));
  ok('Films : épingles à part des bouquets du Direct', JSON.stringify(await pinsStored(A, 'movie')) === '["2"]' && (await pinsStored(A, 'live')).length === 3, JSON.stringify(await pinsStored(A, 'movie')));
  await wait(300); await shot('films-volet-compact', 'Films : volet compact, catégorie épinglée et onglets des raccourcis');
  const bl3 = await blueScan(); ok('Films : aucun bleu pour l’interaction', !bl3.length, bl3.join(', ') || 'aucun');
  await focusText('Tous les films', '.ptab'); await key('Enter'); await wait(600);
  const gh = await p.evaluate(() => [...document.querySelectorAll('.screen')].pop().querySelector('.vx-gh b').textContent);
  ok('Onglet « Tous les films » : la grille de tous les films', gh === 'Tous les films' && /card/.test(await where()), gh + ' / ' + await where());
  await menu('Séries'); await wait(1500);
  const sr = await menuRows();
  ok('Séries : même volet, sans épingle des Films', sr.length === 3 && sr.every((x) => x.startsWith('c:')), sr.join(' | '));

  // 12. Favoris : quatre parties.
  await menu('Favoris'); await wait(800);
  const fh = await p.evaluate(() => [...[...document.querySelectorAll('.screen')].pop().querySelectorAll('.favx .row > h2')].map((x) => x.textContent));
  ok('Favoris : quatre parties dans l’ordre', fh.length === 4 && /^Mes bouquets favoris/.test(fh[0]) && /^Mes chaînes favorites/.test(fh[1]) && /^Mes films favoris/.test(fh[2]) && /^Mes séries favorites/.test(fh[3]), fh.join(' | '));
  const fempty = await p.evaluate(() => [...[...document.querySelectorAll('.screen')].pop().querySelectorAll('.favempty b')].map((x) => x.textContent));
  ok('Favoris : partie vide avec la marche à suivre', fempty.includes('Aucun film favori') && fempty.includes('Aucune série favorite'), fempty.join(', '));
  await shot('favoris-quatre-parties', 'Favoris : bouquets de ce téléviseur, chaînes, films et séries (films et séries encore vides)');
  await focusText('MAROC', '.favx .bqcard'); await key('Enter'); await wait(900);
  const op2 = await p.evaluate(() => { const h = [...document.querySelectorAll('.screen')].pop().querySelector('.c-channels .col-h b'); return h ? h.textContent : ''; });
  ok('Favoris → carte d’un bouquet : chaînes du bouquet', op2 === 'MA| MAROC', op2);

  // 13. Mise en page aux trois résolutions.
  await menu('TV en direct'); await wait(800); await key('ArrowLeft'); await wait(300);
  for (const [w, h] of [[1280, 720], [1920, 1080], [3840, 2160]]) { await p.setViewportSize({ width: w, height: h }); await wait(500); const lc = await layoutCheck(); ok('Direct ' + w + '×' + h + ' : menu sans chevauchement ni débordement', lc.bad && !lc.bad.length, (lc.bad || []).join(', ') || lc.rows + ' lignes'); }
  await p.setViewportSize({ width: 1920, height: 1080 }); await wait(300);
  await menu('Accueil'); await wait(400);
  for (const [w, h] of [[1280, 720], [3840, 2160]]) { await p.setViewportSize({ width: w, height: h }); await wait(500); const lc = await layoutCheck(); ok('Accueil ' + w + '×' + h + ' : cartes des bouquets', lc.bad && !lc.bad.length && lc.cards >= 4, (lc.bad || []).join(', ') || lc.cards + ' cartes'); }
  await p.setViewportSize({ width: 1920, height: 1080 }); await wait(300);

  // 14. Réactivité dans le volet compact.
  await menu('TV en direct'); await wait(600); await key('ArrowLeft'); await resetKeys();
  await key('ArrowDown', 8, 90); await key('ArrowUp', 8, 90);
  const km = await keysP95(); metrics.menuKeys = km;
  ok('Touches dans le volet des bouquets (objectif 200 ms)', km.p95 < 200, 'médiane ' + km.med + ' ms, 95 % < ' + km.p95 + ' ms (' + km.n + ' appuis)');

  // 15. Après redémarrage : épingles conservées.
  await p.reload(); await boot(); await wait(1800);
  ok('Redémarrage : épingles conservées, même ordre', JSON.stringify(await pinsStored(A, 'live')) === '["3","1","2"]' && (await homeCards()).join(',') === 'AR| BEIN SPORTS 4K,MA| MAROC,FR| DOCUMENTAIRES', (await homeCards()).join(', '));

  // 16. Une autre playlist sur le même téléviseur : aucune épingle (même serveur, mêmes bouquets).
  const B = await p.evaluate(() => { const L = JSON.parse(localStorage.getItem('tvp1.sources')); const b = Object.assign({}, L[0], { id: L[0].id + 'b', name: 'Deuxième playlist' }); L.push(b); localStorage.setItem('tvp1.sources', JSON.stringify(L)); window.__tvp1.app.useSource(b.id); return b.id; });
  await wait(2500);
  const eB = await p.evaluate(() => !![...document.querySelectorAll('.screen')].pop().querySelector('.bqempty'));
  ok('Autre playlist : aucun bouquet épinglé (épingles propres à chaque playlist)', eB && (await pinsStored(B, 'live')).length === 0, 'playlist B : ' + JSON.stringify(await pinsStored(B, 'live')));
  await p.evaluate((a) => window.__tvp1.app.useSource(a), A); await wait(2000);
  ok('Retour à la première playlist : ses épingles reviennent', (await homeCards()).join(',') === 'AR| BEIN SPORTS 4K,MA| MAROC,FR| DOCUMENTAIRES', (await homeCards()).join(', '));
  const sent = await p.evaluate(() => Object.keys(localStorage).filter((k) => /^tvp1\.pins:/.test(k)));
  ok('Épingles rangées dans la mémoire de ce téléviseur uniquement (clé par playlist)', sent.length === 2 && sent.every((k) => k.indexOf(A) > 0), sent.join(', '));

  // 17. Mode Simplifié : Direct, Films, Séries, Favoris.
  await p.evaluate(() => { localStorage.setItem('tvp1.mode', JSON.stringify('simple')); }); await p.reload(); await boot(); await wait(1800);
  const tiles = await p.evaluate(() => [...[...document.querySelectorAll('.screen')].pop().querySelectorAll('.tile')].map((t) => t.querySelector('b').textContent + ' — ' + t.querySelector('small').textContent));
  ok('Simplifié : Direct, Films, Séries, Favoris', tiles.length === 4 && /^Direct/.test(tiles[0]) && /^Films/.test(tiles[1]) && /^Séries/.test(tiles[2]) && /^Favoris/.test(tiles[3]), tiles.join(' | '));
  ok('Simplifié : Direct indique les bouquets favoris', /3 bouquets favoris/.test(tiles[0]), tiles[0]);
  const cut = await p.evaluate(() => [...[...document.querySelectorAll('.screen')].pop().querySelectorAll('.tile b, .tile small')].filter((x) => x.scrollWidth > x.clientWidth + 1).map((x) => x.textContent));
  ok('Simplifié : textes des rubriques entiers (sans points de suspension)', !cut.length, cut.join(', ') || 'aucun texte coupé');
  await shot('simplifie-quatre-rubriques', 'Simplifié : Direct, Films, Séries et Favoris');
  await key('ArrowRight', 3); await key('Enter'); await wait(1200);
  await focusText('DOCUMENTAIRES', '.favx .bqcard'); await key('Enter'); await wait(1200);
  const op3 = await p.evaluate(() => { const h = [...document.querySelectorAll('.screen')].pop().querySelector('.c-channels .col-h b'); return h ? h.textContent : ''; });
  ok('Simplifié, Favoris → bouquet : ses chaînes', op3 === 'FR| DOCUMENTAIRES', op3);
  await key('Escape'); await wait(700);
  ok('Simplifié : Retour revient à Favoris', !!(await p.evaluate(() => [...document.querySelectorAll('.screen')].pop().querySelector('.favx'))), await top());
  await shot('simplifie-favoris', 'Simplifié, Favoris : quatre parties');
  // 14. Thème clair (réglage local) : mêmes écrans, aucun bleu, texte lisible.
  await p.evaluate(() => { localStorage.setItem('tvp1.theme', JSON.stringify('light')); window.__tvp1.app.theme(); });
  await wait(300); ok('Thème clair : classe appliquée', await p.evaluate(() => document.body.classList.contains('light')), '');
  ok('Clair, Simplifié : texte lisible', (await contrastScan()).length === 0, (await contrastScan()).join(' | '));
  await shot('clair-simplifie', 'Thème clair : Simplifié');
  await p.evaluate(() => { window.__tvp1.app.reset('advanced'); }); await wait(900);
  await menu('TV en direct'); await wait(900);
  const lc1 = await contrastScan(), lb1 = await blueScan();
  ok('Clair, Direct : texte lisible et aucun bleu', !lc1.length && !lb1.length, lc1.concat(lb1).join(' | '));
  await shot('clair-direct', 'Thème clair : Direct, volet compact');
  await menu('Films'); await wait(1200);
  const lc2 = await contrastScan(), lb2 = await blueScan();
  ok('Clair, Films : texte lisible et aucun bleu', !lc2.length && !lb2.length, lc2.concat(lb2).join(' | '));
  await shot('clair-films', 'Thème clair : Films');
  await menu('Favoris'); await wait(800);
  const lc3 = await contrastScan(); ok('Clair, Favoris : texte lisible', !lc3.length, lc3.join(' | '));
  await shot('clair-favoris', 'Thème clair : Favoris');
  await menu('Accueil'); await wait(800);
  const lc4 = await contrastScan(); ok('Clair, Accueil : texte lisible', !lc4.length, lc4.join(' | '));
  await shot('clair-accueil', 'Thème clair : Accueil');
  await menu('Réglages'); await wait(800);
  const lc5 = await contrastScan(); ok('Clair, Réglages : texte lisible', !lc5.length, lc5.join(' | '));
  await shot('clair-reglages', 'Thème clair : Réglages, choix du thème');

  ok('Une seule connexion vidéo à la fois chez le fournisseur', stats.maxOpen <= 1, 'max ' + stats.maxOpen);
} catch (e) { ok('Parcours sans interruption', false, e && e.message); try { await shot('erreur', 'État au moment de l\'erreur'); } catch (_) {} }

ok('Aucune erreur JavaScript', errors.length === 0, errors.slice(0, 5).join(' | '));
writeFileSync(join(OUT, 'resultats-bouquets-favoris.json'), JSON.stringify({ date: new Date().toISOString(), results, metrics, captures, note: 'Navigateur Chromium sans écran, pas un téléviseur' }, null, 2));
await ctx.close(); srv.close();
const failed = results.filter((r) => !r.ok).length; console.log(failed ? failed + ' échec(s)' : 'Tout est passé'); process.exit(failed ? 1 : 0);
