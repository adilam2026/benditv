// Bouquets favoris, menu Catégories en trois parties et espace Favoris (maquettes validées le 29 décembre 2026).
// Navigateur Chromium sans écran piloté au clavier comme une télécommande. Ce n'est PAS un test sur téléviseur.
import { mkdirSync, writeFileSync, rmSync } from 'node:fs';
import { join } from 'node:path';
import { launchPersistent } from './browser.mjs';
import { start, stats, liveNames } from '../fixtures/server.mjs';

const OUT = process.env.OUT || 'out/e2e-pins';
const PORT = 8099, BASE = 'http://localhost:' + PORT;
rmSync(join(OUT, 'captures'), { recursive: true, force: true }); mkdirSync(join(OUT, 'captures'), { recursive: true });
const PROFILE = '/tmp/tvp1-e2e-pins'; rmSync(PROFILE, { recursive: true, force: true });
liveNames(['MA| MAROC', 'FR| DOCUMENTAIRES', 'AR| BEIN SPORTS 4K', 'FR| JEUNESSE', 'Bouquet Charge (1 200 chaînes)']);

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
const menuRows = () => p.evaluate(() => { const l = [...[...document.querySelectorAll('.screen')].pop().querySelectorAll('.cm-list')].find((x) => x.offsetParent); if (!l) return null; return l.__ctrl.items.map((x) => (x.h ? '#' : x.info ? 'i:' : x.act ? 'a:' : x.smart ? 's:' : x.pin ? 'p:' : 'c:') + x.name); });
/** Sélectionne une ligne du menu Catégories par son type (p épinglée, c serveur, s raccourci, a action) et son nom. */
const selRow = (t, name) => p.evaluate(([t2, n]) => { const l = [...[...document.querySelectorAll('.screen')].pop().querySelectorAll('.cm-list')].find((x) => x.offsetParent); if (!l) return false; const c = l.__ctrl; const i = c.items.findIndex((x) => (t2 === 'p' ? x.pin : t2 === 's' ? x.smart : t2 === 'a' ? x.act : (!x.h && !x.info && !x.act && !x.smart && !x.pin)) && x.name === n); if (i < 0) return false; c.select(i, true); return true; }, [t, name]);
const focusModal = (label) => p.evaluate((l) => { const b = [...document.querySelectorAll('.modal .dialog .f')].find((x) => x.textContent.includes(l)); if (b) window.__tvp1.nav.focus(b); return !!b; }, label);
const homeCards = () => p.evaluate(() => [...[...document.querySelectorAll('.screen')].pop().querySelectorAll('.bqrow .bqcard:not(.add) .bqt b')].filter((x) => x.offsetParent).map((x) => (x.querySelector('.pfx') ? x.querySelector('.pfx').textContent + '| ' : '') + x.lastChild.textContent));
/** Chevauchements et débordements : menu Catégories (Direct) et cartes de bouquets. */
const layoutCheck = () => p.evaluate(() => {
  const bad = []; const vis = (x) => x.offsetParent !== null;
  const col = [...[...document.querySelectorAll('.screen')].pop().querySelectorAll('.c-groups, .vx-cats')].find(vis);
  if (col) {
    const cr = col.getBoundingClientRect();
    col.querySelectorAll('.cm-list .vitem').forEach((r) => { if (!vis(r)) return; const a = r.getBoundingClientRect(); if (a.bottom < cr.top || a.top > cr.bottom) return; if (a.right > cr.right + 1 || a.left < cr.left - 1) bad.push('ligne hors colonne'); const ct = r.querySelector('.ct'), nm = r.querySelector('.nm, b'); if (ct && nm && nm.getBoundingClientRect().right > ct.getBoundingClientRect().left + 1) bad.push('nom sur le compteur'); if (r.scrollHeight > r.clientHeight + 2) bad.push('texte sur deux lignes : ' + r.textContent.slice(0, 30)); });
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

  // 3. « Choisir mes bouquets » ouvre Direct ; menu en trois parties.
  await menu('Accueil'); await wait(600);
  const fc = await focusText('Choisir mes bouquets', '.bqempty .btn'); const w0 = await where(); const sc = await p.evaluate(() => [...document.querySelectorAll('.screen')].map((x) => x.className).join(' / '));
  ok('Accueil : bouton « Choisir mes bouquets » atteint', fc && /Choisir/.test(w0), w0 + ' — ' + sc);
  await key('Enter'); await wait(1500);
  const rows0 = await menuRows();
  ok('Direct : Raccourcis, Bouquets favoris, Tous les bouquets du serveur', rows0 && rows0.indexOf('#Raccourcis') === 0 && rows0.indexOf('#Bouquets favoris') > 0 && rows0.indexOf('#Tous les bouquets') > rows0.indexOf('#Bouquets favoris'), rows0 && rows0.filter((x) => x[0] === '#').join(' | '));
  ok('Direct : raccourcis Toutes les chaînes et Mes favoris', rows0 && rows0.includes('s:Toutes les chaînes') && rows0.includes('s:Mes favoris'), rows0 && rows0.filter((x) => x.startsWith('s:')).join(', '));
  ok('Direct : aide pour épingler tant que rien n’est épinglé', rows0 && rows0.some((x) => x.startsWith('i:')), rows0 && rows0.find((x) => x.startsWith('i:')));
  ok('« Choisir mes bouquets » : focus sur le premier bouquet du serveur', /^categorie:MA\| MAROC/.test(await where()), await where());

  // 4. OK bref : ouvre les chaînes, n'épingle pas.
  await key('Enter'); await wait(500);
  ok('OK bref sur un bouquet : ses chaînes, sans épingler', /^chaine:/.test(await where()) && (await pinsStored(A, 'live')).length === 0, await where());
  await key('ArrowLeft'); await wait(300);
  ok('◀ depuis les chaînes : retour sur le bouquet ouvert', /^categorie:MA\| MAROC/.test(await where()), await where());

  // 5. Appui long : épingler. Quatre bouquets, l'un avec la touche jaune.
  let t0 = 0; await longOk(900);
  ok('Appui long sur OK : bouquet épinglé', JSON.stringify(await pinsStored(A, 'live')) === '["1"]', JSON.stringify(await pinsStored(A, 'live')));
  ok('Appui long : le focus reste sur le bouquet, rien ne s’ouvre', /^categorie:/.test(await where()) && (await top()) === 'advanced', await where());
  for (const n of ['AR| BEIN SPORTS 4K', 'FR| DOCUMENTAIRES']) { await selRow('c', n); await wait(150); await longOk(900); }
  await selRow('c', 'FR| JEUNESSE'); await wait(150); await key('F3'); await wait(300);
  ok('Touche jaune : épingler aussi', JSON.stringify(await pinsStored(A, 'live')) === '["1","3","2","4"]', JSON.stringify(await pinsStored(A, 'live')));
  const rows1 = await menuRows();
  ok('Bouquets épinglés en tête, dans l’ordre d’épinglage, puis « Réorganiser »', rows1.filter((x) => x.startsWith('p:')).join(',') === 'p:MA| MAROC,p:AR| BEIN SPORTS 4K,p:FR| DOCUMENTAIRES,p:FR| JEUNESSE' && rows1.some((x) => x.startsWith('a:')), rows1.filter((x) => x.startsWith('p:') || x.startsWith('a:')).join(', '));
  ok('Tous les bouquets du serveur restent listés (rien ne disparaît)', rows1.filter((x) => x.startsWith('c:')).length === 5, rows1.filter((x) => x.startsWith('c:')).length + ' bouquets');
  await selRow('p', 'AR| BEIN SPORTS 4K'); await wait(400);
  await shot('direct-categories-trois-parties', 'Direct : Raccourcis, Bouquets favoris (fond teinté, épingle), tous les bouquets du serveur');

  // 6. Retirer : appui long sur un bouquet épinglé.
  await selRow('p', 'FR| JEUNESSE'); await wait(150); await longOk(900);
  ok('Appui long sur un bouquet épinglé : retiré', JSON.stringify(await pinsStored(A, 'live')) === '["1","3","2"]', JSON.stringify(await pinsStored(A, 'live')));
  ok('Après retrait : le focus reste dans le menu', /^categorie:/.test(await where()), await where());

  // 7. Réorganiser : BEIN SPORTS remonte en tête.
  await selRow('a', 'Réorganiser mes bouquets'); await key('Enter'); await wait(500);
  ok('Réorganiser : fenêtre avec les bouquets épinglés', /^reorg:/.test(await where()), await where());
  await key('ArrowDown'); await key('Enter'); await wait(200); await key('ArrowUp'); await wait(300);
  await shot('direct-reorganiser', 'Réorganiser : « AR| BEIN SPORTS 4K » pris et remonté (▲ ▼ puis OK)');
  await key('Enter'); await wait(200);
  const before = await pinsStored(A, 'live');
  ok('Réorganiser : rien n’est enregistré avant « Valider l’ordre »', JSON.stringify(before) === '["1","3","2"]', JSON.stringify(before));
  ok('Réorganiser : bouton « Valider l’ordre » présent', await focusModal('Valider l’ordre')); await key('Enter'); await wait(500);
  ok('Valider l’ordre : nouvel ordre enregistré sur ce téléviseur', JSON.stringify(await pinsStored(A, 'live')) === '["3","1","2"]', JSON.stringify(await pinsStored(A, 'live')));
  await selRow('a', 'Réorganiser mes bouquets'); await key('Enter'); await wait(400); await key('Enter'); await key('ArrowDown'); await key('Enter'); await key('Escape'); await wait(400);
  ok('Annuler (Retour) : l’ordre ne change pas', JSON.stringify(await pinsStored(A, 'live')) === '["3","1","2"]', JSON.stringify(await pinsStored(A, 'live')));

  // 8. Une chaîne favorite (règle actuelle, inchangée : touche jaune sur la chaîne).
  await selRow('s', 'Toutes les chaînes'); await key('Enter'); await wait(500); await key('F3'); await wait(400);
  const favs = await p.evaluate(() => Object.keys(JSON.parse(localStorage.getItem('tvp1.library') || '{}')).length);
  void favs;

  // 9. Recherche dans le menu : les trois parties se filtrent.
  await key('ArrowLeft'); await wait(200);
  await p.evaluate(() => { const q = [...document.querySelectorAll('.screen')].pop().querySelector('.c-groups .cm-q'); window.__tvp1.nav.focus(q); }); await key('Enter'); await wait(300);
  for (const ch of 'SPORT') { await focusText(ch, '.vx-kbd .key'); await key('Enter'); await wait(120); }
  const rq = await menuRows();
  ok('Recherche « SPORT » : bouquet épinglé et bouquet du serveur trouvés', rq.includes('p:AR| BEIN SPORTS 4K') && rq.includes('c:AR| BEIN SPORTS 4K') && !rq.includes('c:MA| MAROC'), rq.join(' | '));
  await shot('direct-recherche-categorie', 'Direct : recherche « SPORT » dans le menu des bouquets');
  await key('Escape'); await wait(300);
  const rb = await menuRows();
  ok('Retour : recherche fermée, liste complète', rb.includes('#Tous les bouquets') && rb.filter((x) => x.startsWith('c:')).length === 5 && rb.filter((x) => x.startsWith('p:')).length === 3, rb.length + ' lignes');

  // 10. Accueil : Bouquets favoris dans l'ordre choisi, visuels ; OK ouvre directement les chaînes du bouquet.
  await menu('Accueil'); await wait(600);
  ok('Accueil : Bouquets favoris dans l’ordre choisi', (await homeCards()).join(',') === 'AR| BEIN SPORTS 4K,MA| MAROC,FR| DOCUMENTAIRES', (await homeCards()).join(', '));
  const vis = await p.evaluate(() => [...[...document.querySelectorAll('.screen')].pop().querySelectorAll('.bqrow .bqv')].map((x) => x.className.replace('bqv ', '')));
  ok('Visuels : thème sport, drapeau du Maroc, thème documentaires, carte « Gérer mes bouquets »', vis.join(',') === 'theme theme-sport,flag flag-ma,theme theme-doc,add', vis.join(', '));
  const others = await p.evaluate(() => [...[...document.querySelectorAll('.screen')].pop().querySelectorAll('.row > h2')].map((x) => x.textContent));
  ok('Accueil : les autres rangées sont gardées', others.some((x) => /Regardées récemment|Chaînes favorites|Derniers ajouts|Reprendre/.test(x)), others.join(' | '));
  await focusText('BEIN SPORTS 4K', '.bqrow .bqcard'); await wait(400);
  await shot('accueil-bouquets-favoris', 'Accueil : Bouquets favoris épinglés sur ce téléviseur, dans l’ordre choisi');
  t0 = Date.now(); await p.keyboard.press('Enter'); await p.waitForFunction(() => { const c = window.__tvp1.nav.cur; return c && c.closest('.c-channels'); }, null, { timeout: 5000 }); metrics.homeCardToChannelsMs = Date.now() - t0; await wait(400);
  const opened = await p.evaluate(() => { const h = [...document.querySelectorAll('.screen')].pop().querySelector('.c-channels .col-h b'); return h ? h.textContent : ''; });
  ok('Carte d’un bouquet : Direct ouvert sur ses chaînes', opened === 'AR| BEIN SPORTS 4K' && /^chaine:/.test(await where()), opened + ' / ' + await where());

  // 11. Films : épingler une catégorie (catégories épinglées propres aux Films).
  await menu('Films'); await wait(1500);
  await selRow('c', 'Comédie'); await wait(150); await longOk(900);
  const fr = await menuRows();
  ok('Films : Raccourcis, Catégories épinglées, Toutes les catégories du serveur', fr.indexOf('#Raccourcis') === 0 && fr.includes('#Catégories épinglées') && fr.includes('#Toutes les catégories'), fr.filter((x) => x[0] === '#').join(' | '));
  ok('Films : « Comédie » épinglée, à part des bouquets du Direct', JSON.stringify(await pinsStored(A, 'movie')) === '["2"]' && (await pinsStored(A, 'live')).length === 3, JSON.stringify(await pinsStored(A, 'movie')));
  await wait(300); await shot('films-categories-epinglees', 'Films : catégorie épinglée, raccourcis et toutes les catégories du serveur');
  await menu('Séries'); await wait(1500);
  const sr = await menuRows();
  ok('Séries : même menu en trois parties, sans épingle des Films', sr.includes('#Catégories épinglées') && !sr.some((x) => x.startsWith('p:')), sr.filter((x) => x[0] === '#').join(' | '));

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

  // 14. Réactivité dans le menu en trois parties.
  await menu('TV en direct'); await wait(600); await key('ArrowLeft'); await resetKeys();
  await key('ArrowDown', 8, 90); await key('ArrowUp', 8, 90);
  const km = await keysP95(); metrics.menuKeys = km;
  ok('Touches dans le menu des bouquets (objectif 200 ms)', km.p95 < 200, 'médiane ' + km.med + ' ms, 95 % < ' + km.p95 + ' ms (' + km.n + ' appuis)');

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
  ok('Une seule connexion vidéo à la fois chez le fournisseur', stats.maxOpen <= 1, 'max ' + stats.maxOpen);
} catch (e) { ok('Parcours sans interruption', false, e && e.message); try { await shot('erreur', 'État au moment de l\'erreur'); } catch (_) {} }

ok('Aucune erreur JavaScript', errors.length === 0, errors.slice(0, 5).join(' | '));
writeFileSync(join(OUT, 'resultats-bouquets-favoris.json'), JSON.stringify({ date: new Date().toISOString(), results, metrics, captures, note: 'Navigateur Chromium sans écran, pas un téléviseur' }, null, 2));
await ctx.close(); srv.close();
const failed = results.filter((r) => !r.ok).length; console.log(failed ? failed + ' échec(s)' : 'Tout est passé'); process.exit(failed ? 1 : 0);
