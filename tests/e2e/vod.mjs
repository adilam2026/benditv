// Films et Séries (refonte du 28 décembre 2026) sur un gros catalogue : 480 catégories de films (noms arabes et
// très longs compris), 30 000 films, 120 catégories et 6 000 séries.
// Navigateur Chromium sans écran piloté au clavier comme une télécommande. Ce n'est PAS un test sur téléviseur.
import { mkdirSync, writeFileSync, rmSync } from 'node:fs';
import { join } from 'node:path';
import { launchPersistent } from './browser.mjs';
import { start, stats, bigCatalog } from '../fixtures/server.mjs';

const OUT = process.env.OUT || 'out/e2e-vod';
const PORT = 8098, BASE = 'http://localhost:' + PORT;
mkdirSync(join(OUT, 'captures'), { recursive: true });
const PROFILE = '/tmp/tvp1-e2e-vod'; rmSync(PROFILE, { recursive: true, force: true });
bigCatalog(BASE);

const results = []; const captures = []; let shotN = 1; const metrics = {};
function ok(name, cond, detail) { results.push({ name, ok: !!cond, detail: detail == null ? '' : String(detail) }); console.log((cond ? 'OK   ' : 'ÉCHEC') + ' ' + name + (detail != null ? ' — ' + detail : '')); }
const srv = await start(PORT);
let ctx = await launchPersistent(PROFILE);
let p = ctx.pages()[0] || await ctx.newPage();
const errors = []; p.on('pageerror', (e) => errors.push(e.message));
const wait = (ms) => p.waitForTimeout(ms);
async function key(k, n, gap) { for (let i = 0; i < (n || 1); i++) { await p.keyboard.press(k); await wait(gap || 160); } }
async function top() { return p.evaluate(() => { const a = window.__tvp1.app.top(); return a ? a.name : null; }); }
async function shot(name, caption) { const f = String(shotN++).padStart(2, '0') + '-' + name + '.png'; await p.evaluate(() => { const t = document.querySelector('.toast'); if (t) t.style.display = 'none'; }); await p.screenshot({ path: join(OUT, 'captures', f) }); captures.push({ file: f, caption }); }
async function focusText(label, sel) { return p.evaluate(([l, s2]) => { const b = [...document.querySelectorAll('.screen:last-child ' + (s2 || '.f'))].find((x) => x.textContent.trim() === l || x.textContent.includes(l)); if (b) window.__tvp1.nav.focus(b); return !!b; }, [label, sel || '']); }
const where = () => p.evaluate(() => { const c = window.__tvp1.nav.cur; if (!c) return 'aucun'; if (c.closest('.side')) return 'menu:' + c.textContent.trim(); if (c.closest('.vx-grid')) return 'grille:' + c.__vi; if (c.closest('.vx-list')) return 'categorie:' + c.textContent.trim(); if (c.closest('.vx-kbd')) return 'clavier:' + c.textContent.trim(); if (c.closest('.vx-q')) return 'recherche'; return 'autre:' + c.className; });
const upToSearch = async () => { for (let i = 0; i < 40 && (await where()) !== 'recherche'; i++) await key('ArrowUp', 1, 40); };
const gridSel = () => p.evaluate(() => { const g = [...document.querySelectorAll('.screen:last-child .vx-grid')].find((x) => x.offsetParent); return g ? g.__ctrl.sel : -1; });
const heading = () => p.evaluate(() => { const g = [...document.querySelectorAll('.vx-gh')].find((x) => x.offsetParent); return g ? g.textContent : ''; });
const MENU = ['Accueil', 'TV en direct', 'Films', 'Séries', 'Guide TV', 'Favoris', 'Recherche', 'Réglages'];
async function menu(label) {
  for (let i = 0; i < 5; i++) { if (await p.evaluate(() => !!document.querySelector('.side .focused'))) break; await key('Escape'); await wait(250); }
  await key('ArrowUp', 8, 50); await key('ArrowDown', MENU.indexOf(label), 90); await key('Enter');
}
async function keysP95() { return p.evaluate(() => { const k = window.__tvp1.app.perf.keys.slice().sort((a, b) => a - b); const q = (x) => Math.round(k[Math.min(k.length - 1, Math.floor(k.length * x))] || 0); return { n: k.length, med: q(0.5), p95: q(0.95) }; }); }
const resetKeys = () => p.evaluate(() => { window.__tvp1.app.perf.keys.length = 0; });
async function boot() { await p.waitForFunction(() => window.__tvp1 && window.__tvp1.app.top(), null, { timeout: 30000 }); }
/** Chevauchements et débordements dans la page affichée (coordonnées réelles, toutes résolutions). */
const layoutCheck = () => p.evaluate(() => {
  const pane = [...document.querySelectorAll('.screen:last-child .vodx')].find((x) => x.offsetParent !== null); if (!pane) return { err: 'pas de page Films' };
  const pr = pane.getBoundingClientRect(); const bad = [];
  const cards = [...pane.querySelectorAll('.vx-grid .card')].map((c) => ({ c, r: c.querySelector('.post').getBoundingClientRect() })).filter((x) => x.r.bottom > 0);
  for (let i = 0; i < cards.length; i++) for (let j = i + 1; j < cards.length; j++) { const a = cards[i].r, b = cards[j].r; if (a.left < b.right - 1 && b.left < a.right - 1 && a.top < b.bottom - 1 && b.top < a.bottom - 1) bad.push('affiches superposées'); }
  const gl = pane.querySelector('.vx-grid').getBoundingClientRect(), cl = pane.querySelector('.vx-cats').getBoundingClientRect();
  if (cl.right > gl.left + 9) bad.push('colonne sur la grille');
  pane.querySelectorAll('.vx-list .lrow').forEach((r) => { const a = r.getBoundingClientRect(); if (a.right > cl.right + 1 || a.left < cl.left - 1) bad.push('ligne hors colonne'); const ct = r.querySelector('.ct'), nm = r.querySelector('.nm'); if (ct && nm && nm.getBoundingClientRect().right > ct.getBoundingClientRect().left + 1) bad.push('nom sur le compteur'); });
  pane.querySelectorAll('.vx-grid .ptit').forEach((t) => { const a = t.getBoundingClientRect(), c = t.parentNode.getBoundingClientRect(); if (a.right > c.right + 1) bad.push('titre hors affiche'); });
  const gh = pane.querySelector('.vx-gh'); if (gh.scrollWidth > gh.clientWidth + 1) bad.push('en-tête de grille débordant');
  if (pr.right > innerWidth + 1 || pr.bottom > innerHeight + 1) bad.push('page hors écran');
  return { cards: cards.length, bad: [...new Set(bad)] };
});

try {
  await p.goto(BASE + '/'); await boot(); await wait(500);
  await focusText('Xtream Codes', '.aopt'); await key('Enter'); await wait(500);
  await key('Enter'); await p.keyboard.type('http://localhost:' + PORT); await key('Enter'); await key('ArrowDown'); await key('Enter'); await p.keyboard.type('demo'); await key('Enter'); await key('ArrowDown'); await key('Enter'); await p.keyboard.type('essai'); await key('Enter'); await key('ArrowDown'); await key('ArrowDown'); await focusText('Vérifier et ajouter', '.btn');
  await key('Enter'); await p.waitForFunction(() => window.__tvp1.app.top().name === 'mode', null, { timeout: 30000 });
  await focusText('Avancé', '.mode'); await key('Enter'); await wait(1500);
  ok('Mode Avancé', (await top()) === 'advanced', await top());

  // 1. Première ouverture de Films : une seule requête pour tout le catalogue (30 000 films), jamais en parallèle.
  await fetch(BASE + '/__reset');
  let t0 = Date.now(); await menu('Films');
  await p.waitForFunction(() => document.querySelectorAll('.screen:last-child .vx-grid .card').length > 0, null, { timeout: 60000 });
  metrics.filmsFirstOpenMs = Date.now() - t0;
  const s1 = await (await fetch(BASE + '/__stats')).json();
  ok('Films, premier chargement (480 catégories, 30 000 films)', true, metrics.filmsFirstOpenMs + ' ms, requêtes : ' + JSON.stringify(s1.api));
  ok('Catalogue des films demandé en une seule fois', (s1.api.get_vod_streams || 0) === 1, (s1.api.get_vod_streams || 0) + ' requête(s)');
  ok('Jamais deux requêtes du catalogue en même temps', s1.apiMax <= 1, 'au plus ' + s1.apiMax);
  ok('Focus sur la grille à l\'ouverture', /^grille/.test(await where()), await where());
  const cats = await p.evaluate(() => { const g = window.__tvp1.nav.cur.closest('.vodx'); const l = g.querySelector('.vx-list').__ctrl; return { rows: l.items.length, server: l.items.filter((x) => !x.h && !x.smart && !x.info && !x.act && !x.pin).length, smart: l.items.filter((x) => x.smart).map((x) => x.name), arabic: l.items.filter((x) => /[\u0600-\u06FF]/.test(x.name)).length, first: l.items.filter((x) => !x.h && !x.smart && !x.info && !x.act && !x.pin).slice(0, 3).map((x) => x.name) }; });
  ok('Toutes les catégories réelles du serveur, dans son ordre', cats.server === 470 && cats.first[0] === 'أفلام مغربية', cats.server + ' catégories affichées (10 vides masquées), ' + cats.arabic + ' en arabe ; premières : ' + cats.first.join(' / '));
  const tabsN = await p.evaluate(() => [...document.querySelectorAll('.screen:last-child .ptabs .ptab')].map((x) => x.firstChild.textContent.trim()));
  ok('Catégories intelligentes en onglets, volet réservé aux catégories', tabsN.join(',') === 'Catégories,Tous les films,Mes films favoris,Ajoutés récemment' && cats.smart.length === 0, tabsN.join(', ') + ' (Reprendre et Vus récemment masqués tant qu\'ils sont vides)');
  ok('Compteurs par catégorie', await p.evaluate(() => [...document.querySelectorAll('.screen:last-child .vx-list .lrow .ct')].length > 5), await p.evaluate(() => [...document.querySelectorAll('.screen:last-child .vx-list .lrow')].slice(0, 4).map((r) => r.textContent).join(' | ')));
  await wait(500); await shot('avance-films-grille', 'Avancé, Films : focus sur la grille, catégorie à gauche, menu réduit à des icônes');

  // 2. Retour depuis la grille → la catégorie choisie (en rouge), pas le haut de la liste ni l'Accueil.
  await key('ArrowRight', 3); await key('Escape'); await wait(300);
  ok('Retour dans la grille → catégorie sélectionnée', /^categorie/.test(await where()), await where());
  await shot('avance-films-categories', 'Avancé, Films : focus rouge sur la catégorie');
  await key('ArrowDown', 3); await wait(400); const hA = await heading();
  ok('Haut/Bas dans les catégories : la grille suit', /Catégorie|ﺃ|أ|Films/.test(hA), hA);
  // Gauche → menu déployé ; Retour dans le menu → on revient aux Films, jamais à l'Accueil.
  await key('ArrowLeft'); await wait(300);
  const side = await p.evaluate(() => ({ open: document.querySelector('.screen:last-child .side').classList.contains('open'), w: document.querySelector('.screen:last-child .side').getBoundingClientRect().width }));
  ok('Gauche depuis les catégories → menu principal déployé', /^menu/.test(await where()) && side.open, await where() + ', largeur ' + Math.round(side.w) + ' px');
  await shot('avance-menu-deploye', 'Avancé : le menu se déploie avec ses libellés quand le focus y entre');
  await key('Escape'); await wait(400);
  ok('Retour dans le menu → retour aux Films (pas l\'Accueil)', /^categorie/.test(await where()) && (await p.evaluate(() => !!document.querySelector('.screen:last-child .side .item.sel') && document.querySelector('.screen:last-child .side .item.sel').textContent.trim())) === 'Films', await where());

  // 3. Changement de catégorie : données locales, pas de requête, mesure du temps d'affichage.
  await fetch(BASE + '/__reset');
  const sw = [];
  for (let i = 0; i < 8; i++) {
    await key('ArrowDown'); const ta = await p.evaluate(() => performance.now());
    await p.keyboard.press('Enter');
    const tb = await p.evaluate(() => new Promise((r) => { const s0 = performance.now(); const t = () => { const c = window.__tvp1.nav.cur; if (c && c.closest('.vx-grid')) requestAnimationFrame(() => r(performance.now())); else if (performance.now() - s0 > 4000) r(s0 + 99999); else setTimeout(t, 5); }; t(); }));
    sw.push(Math.round(tb - ta)); await key('Escape'); await wait(120);
  }
  const s2 = await (await fetch(BASE + '/__stats')).json();
  metrics.categorySwitchMs = sw; ok('Ouvrir une catégorie (OK) : grille affichée', Math.max(...sw) < 300, sw.join(', ') + ' ms');
  ok('Aucune requête au serveur en changeant de catégorie', !s2.api.get_vod_streams, JSON.stringify(s2.api));
  // CH+/CH- : des centaines de catégories parcourues sans remonter une à une.
  await key('PageDown', 6, 120); const deep = await where(); await key('PageUp', 6, 120);
  ok('CH ▲▼ dans les catégories : page par page', /^categorie/.test(deep), deep);

  // 4. Mémoire de position : catégorie « MA| Films marocains », 8e affiche, aller-retour par l'Accueil puis redémarrage.
  await focusText('MA| Films marocains', '.vx-list .lrow'); await key('Enter'); await wait(300); await key('ArrowDown'); await key('ArrowRight', 1); await wait(300);
  const before = { w: await where(), h: await heading(), s: await gridSel() };
  await shot('avance-films-marocains', 'Avancé, Films : « MA| Films marocains », ordre du serveur, compteur');
  await menu('Accueil'); await wait(800); await menu('Films'); await wait(800);
  const after = { w: await where(), h: await heading(), s: await gridSel() };
  ok('Retour dans Films : même catégorie, même position dans la grille', after.h === before.h && after.s === before.s && /^categorie/.test(after.w), before.h + ' · affiche ' + before.s + ' → affiche ' + after.s + ', focus ' + after.w + ' (on avait quitté par la catégorie)');
  await key('ArrowRight'); ok('Droite → la grille reprend à la même affiche', (await where()) === before.w, await where());
  await p.reload(); await boot(); await wait(800); await menu('Films'); await wait(1500);
  const afterBoot = { w: await where(), h: await heading() };
  ok('Après redémarrage : même catégorie, même affiche', afterBoot.h === before.h && afterBoot.w === before.w, afterBoot.h + ' · ' + afterBoot.w);

  // 5. Recherche rapide de catégories, en arabe (clavier ع) puis en latin.
  await key('Escape'); await wait(200); await upToSearch();
  ok('Haut en tête de liste → champ « Rechercher une catégorie »', (await where()) === 'recherche', await where());
  await key('Enter'); await wait(300);
  await focusText('ع', '.vx-kbd .key'); await key('Enter');
  for (const ch of ['ا', 'ف', 'ل', 'ا', 'م']) { await focusText(ch, '.vx-kbd .key.ar'); await key('Enter', 1, 90); }
  await wait(300);
  const arRes = await p.evaluate(() => [...document.querySelectorAll('.screen:last-child .vx-list .lrow .nm')].map((x) => x.textContent));
  ok('Recherche en arabe « افلام » (sans hamza) trouve « أفلام … »', arRes.length >= 8 && arRes.every((x) => /أفلام/.test(x)), arRes.length + ' catégories : ' + arRes.slice(0, 3).join(' / '));
  await shot('avance-recherche-arabe', 'Recherche de catégories en arabe : résultats filtrés sur le téléviseur, clavier arabe');
  await key('Escape'); await wait(300); await upToSearch(); await key('Enter'); await wait(200);
  for (const ch of ['M', 'A', '|']) { if (ch === '|') break; await focusText(ch, '.vx-kbd .key'); await key('Enter', 1, 90); }
  const maRes = await p.evaluate(() => [...document.querySelectorAll('.screen:last-child .vx-list .lrow .nm')].map((x) => x.textContent));
  ok('Recherche « MA »', maRes.some((x) => x === 'MA| Films marocains'), maRes.length + ' catégories');
  await key('ArrowLeft', 8, 60); await wait(200);
  if (!/^categorie/.test(await where())) await p.evaluate(() => { const l = document.querySelector('.screen:last-child .vx-list').__ctrl; l.enter(); });
  await focusText('MA| Films marocains', '.vx-list .lrow'); await key('Enter'); await wait(400);
  ok('Résultat choisi → grille de la catégorie, recherche fermée', /^grille/.test(await where()) && /marocains/.test(await heading()), await heading());

  // 6. Grille, mise en page aux trois résolutions.
  for (const [w, h] of [[1280, 720], [1920, 1080], [3840, 2160]]) {
    await p.setViewportSize({ width: w, height: h }); await wait(500);
    const lc = await layoutCheck(); ok('Mise en page ' + w + '×' + h + ' : ni chevauchement ni débordement', lc.bad && !lc.bad.length, (lc.bad || [lc.err]).join(', ') || lc.cards + ' affiches visibles');
  }
  await p.setViewportSize({ width: 1920, height: 1080 }); await wait(400);
  const dom = await p.evaluate(() => ({ cards: document.querySelectorAll('.screen:last-child .vx-grid .card').length, rows: document.querySelectorAll('.screen:last-child .vx-list .vitem').length }));
  // Défilement rapide (10 lignes, une touche toutes les 60 ms) : les affiches ne sont demandées qu'à l'arrêt.
  await fetch(BASE + '/__reset'); await focusText('Tous les films', '.ptabs .ptab'); await key('Enter'); await wait(800);
  const pz0 = (await (await fetch(BASE + '/__stats')).json()).posters;
  await key('ArrowDown', 10, 60); await wait(800);
  const pz1 = (await (await fetch(BASE + '/__stats')).json()).posters;
  metrics.posters = { openAll: pz0, afterFastScroll10Rows: pz1 - pz0 };
  ok('Affiches chargées à la vue : ouverture puis défilement rapide de 10 lignes', pz0 <= 24 && pz1 - pz0 <= 24, pz0 + ' images à l\'ouverture, ' + (pz1 - pz0) + ' après le défilement (60 affiches traversées)');
  await shot('avance-films-tous', 'Films : « Tous les films », affiches chargées à l\'arrêt du défilement');
  metrics.dom = dom; ok('Affiches créées seulement autour de la zone visible', dom.cards <= 30 && dom.rows <= 30, dom.cards + ' affiches et ' + dom.rows + ' lignes de catégories dans la page');

  // 7. Reprendre la lecture et Récemment regardés : un film lu puis arrêté à 35 s.
  await key('Enter'); await wait(1200); ok('Fiche du film', (await top()) === 'detail', await top());
  await key('Enter'); await wait(3000); ok('Lecture du film', (await top()) === 'player', await top());
  await p.evaluate(() => { const v = document.querySelector('video'); if (v) v.currentTime = 35; }); await wait(1500); // arrêt à 35 s (comme après une avance rapide)
  for (let i = 0; i < 4 && (await top()) !== 'advanced'; i++) { await key('Escape'); await wait(700); }
  ok('Retour du lecteur et de la fiche vers Films', (await top()) === 'advanced' && !/^menu/.test(await where()), await where());
  const smart2 = await p.evaluate(() => [...document.querySelectorAll('.screen:last-child .ptabs .ptab')].filter((x) => x.offsetParent).map((x) => x.textContent));
  ok('Reprendre et Vus récemment apparaissent', smart2.some((x) => /Reprendre/.test(x)) && smart2.some((x) => /Vus récemment/.test(x)), smart2.join(' | '));
  await focusText('Reprendre', '.ptabs .ptab'); await key('Enter'); await wait(500);
  ok('Reprendre : affiche avec barre de progression', await p.evaluate(() => !!document.querySelector('.screen:last-child .vx-grid .card .pg')), await heading());
  await shot('avance-films-reprendre', 'Films : « Reprendre » (barre rouge, temps restant)');

  // 8. Actualisation du catalogue en arrière-plan : le focus et la position ne bougent pas.
  await focusText('MA| Films marocains', '.vx-list .lrow'); await key('Enter'); await wait(300); await key('ArrowRight', 2); const w0 = await where();
  await p.evaluate(() => window.__tvp1.app.catalog(window.__tvp1.app.source).refreshIndex('movie')); await wait(4000);
  ok('Catalogue actualisé en arrière-plan : focus conservé', (await where()) === w0, w0 + ' → ' + await where());

  // 9. Séries.
  await fetch(BASE + '/__reset'); t0 = Date.now(); await menu('Séries');
  await p.waitForFunction(() => [...document.querySelectorAll('.screen:last-child .vx-grid .card')].some((c) => c.offsetParent), null, { timeout: 60000 }); metrics.seriesFirstOpenMs = Date.now() - t0;
  const s3 = await (await fetch(BASE + '/__stats')).json();
  ok('Séries, premier chargement (120 catégories, 6 000 séries)', (s3.api.get_series || 0) === 1 && s3.apiMax <= 1, metrics.seriesFirstOpenMs + ' ms, ' + JSON.stringify(s3.api));
  await wait(600); await key('Escape'); await wait(300); await shot('avance-series', 'Avancé, Séries');

  // 10. Réactivité au processeur ralenti ×6 (approximation d'un téléviseur ou d'une Mi Box d'entrée de gamme).
  const cdp = await ctx.newCDPSession(p); await cdp.send('Emulation.setCPUThrottlingRate', { rate: 6 });
  await p.reload(); await boot(); await wait(1500);
  t0 = Date.now(); await menu('Films'); await p.waitForFunction(() => [...document.querySelectorAll('.screen:last-child .vx-grid .card')].some((c) => c.offsetParent), null, { timeout: 60000 });
  metrics.slowFilmsCachedOpenMs = Date.now() - t0 - 8 * 50 - 2 * 90 - 160;
  await wait(800); await resetKeys(); await key('ArrowDown', 12, 120); await key('ArrowRight', 10, 120); await key('ArrowUp', 6, 120); const gk = await keysP95();
  await key('Escape'); await wait(300); await resetKeys(); await key('ArrowDown', 20, 120); await key('ArrowUp', 10, 120); const lk = await keysP95();
  const sw6 = [];
  for (let i = 0; i < 5; i++) { await key('ArrowDown'); const ta = await p.evaluate(() => performance.now()); await p.keyboard.press('Enter'); const tb = await p.evaluate(() => new Promise((r) => { const s0 = performance.now(); const t = () => { const c = window.__tvp1.nav.cur; if (c && c.closest('.vx-grid')) requestAnimationFrame(() => r(performance.now())); else if (performance.now() - s0 > 4000) r(s0 + 99999); else setTimeout(t, 5); }; t(); })); sw6.push(Math.round(tb - ta)); await key('Escape'); await wait(150); }
  const heap = await p.evaluate(() => (performance.memory ? Math.round(performance.memory.usedJSHeapSize / 1048576) : null));
  metrics.slowCpu = { rate: 6, filmsCachedOpenMs: metrics.slowFilmsCachedOpenMs, gridKeys: gk, listKeys: lk, categorySwitchMs: sw6, heapMb: heap };
  ok('Processeur ×6 : ouverture de Films avec catalogue en mémoire locale', metrics.slowFilmsCachedOpenMs < 2500, metrics.slowFilmsCachedOpenMs + ' ms');
  ok('Processeur ×6 : touches dans la grille', gk.p95 < 200, 'médiane ' + gk.med + ' ms, 95 % < ' + gk.p95 + ' ms (' + gk.n + ' appuis)');
  ok('Processeur ×6 : touches dans les catégories', lk.p95 < 200, 'médiane ' + lk.med + ' ms, 95 % < ' + lk.p95 + ' ms (' + lk.n + ' appuis)');
  ok('Processeur ×6 : ouvrir une catégorie', Math.max(...sw6) < 500, sw6.join(', ') + ' ms');
  ok('Mémoire JavaScript avec 36 000 titres indexés', heap == null || heap < 120, heap + ' Mo');
  await cdp.send('Emulation.setCPUThrottlingRate', { rate: 1 });

  // 11. Mode Simplifié : pas de menu latéral, toutes les catégories.
  const lastHead = await heading();
  await p.evaluate(() => { localStorage.setItem('tvp1.mode', JSON.stringify('simple')); }); await p.reload(); await boot(); await wait(1200);
  await key('ArrowRight'); await key('Enter'); await wait(1500);
  const simp = await p.evaluate(() => { const pane = document.querySelector('.screen:last-child .vodx'); const l = pane && pane.querySelector('.vx-list').__ctrl; return pane ? { side: !!document.querySelector('.screen:last-child .side'), simple: pane.classList.contains('simple'), server: l.items.filter((x) => !x.h && !x.smart && !x.info && !x.act && !x.pin).length, smart: l.items.filter((x) => x.smart).length } : null; });
  ok('Simplifié : pas de menu latéral, toutes les catégories du serveur', simp && !simp.side && simp.simple && simp.server === 470, JSON.stringify(simp));
  ok('Simplifié : position mémorisée reprise', (await heading()) === lastHead, lastHead + ' → ' + await heading());
  await shot('simplifie-films-grille', 'Simplifié, Films : catégories à gauche, cinq affiches par ligne');
  await key('Escape'); await wait(300); await shot('simplifie-films-categories', 'Simplifié, Films : focus rouge sur la catégorie');
  for (const [w, h] of [[1280, 720], [3840, 2160]]) { await p.setViewportSize({ width: w, height: h }); await wait(500); const lc = await layoutCheck(); ok('Simplifié ' + w + '×' + h + ' : mise en page', lc.bad && !lc.bad.length, (lc.bad || [lc.err]).join(', ') || lc.cards + ' affiches'); }
  await p.setViewportSize({ width: 1920, height: 1080 }); await wait(300);
  await key('Escape'); await wait(600); ok('Simplifié : Retour depuis les catégories → les quatre rubriques', (await top()) === 'simple', await top());
  await key('ArrowRight', 2); await key('Enter'); await wait(1500); await key('Escape'); await wait(300); await shot('simplifie-series', 'Simplifié, Séries');
  await key('Escape'); await wait(400);
  ok('Une seule connexion vidéo à la fois chez le fournisseur', stats.maxOpen <= 1, 'max ' + stats.maxOpen);
} catch (e) { ok('Parcours sans interruption', false, e && e.message); try { await shot('erreur', 'État au moment de l\'erreur'); } catch (_) {} }

ok('Aucune erreur JavaScript', errors.length === 0, errors.slice(0, 5).join(' | '));
writeFileSync(join(OUT, 'resultats-films-series.json'), JSON.stringify({ date: new Date().toISOString(), results, metrics, captures, note: 'Navigateur Chromium sans écran, pas un téléviseur' }, null, 2));
await ctx.close(); srv.close();
const failed = results.filter((r) => !r.ok).length; console.log(failed ? failed + ' échec(s)' : 'Tout est passé'); process.exit(failed ? 1 : 0);
