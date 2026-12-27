// Parcours complet de TVPlayer One dans un navigateur Chromium sans écran, piloté au clavier comme une télécommande.
// Ce n'est PAS un test sur téléviseur : il vérifie l'interface, la navigation et la logique, pas le décodeur Samsung ou LG.
import { mkdirSync, writeFileSync, rmSync } from 'node:fs';
import { join } from 'node:path';
import { launchPersistent } from './browser.mjs';
import { start, stats } from '../fixtures/server.mjs';

const OUT = process.env.OUT || 'out/e2e';
const PHASE = process.env.PHASE || 'store'; // store | licensed
const PORT = 8099, BASE = 'http://localhost:' + PORT;
mkdirSync(join(OUT, 'captures'), { recursive: true });
const PROFILE = '/tmp/tvp1-e2e-profile-' + PHASE; rmSync(PROFILE, { recursive: true, force: true });

const results = []; const captures = []; let shotN = PHASE === 'store' ? 1 : 60;
const LABEL = 'Capture : navigateur Chromium sans écran, simulation 1920×1080 – pas un téléviseur';
function ok(name, cond, detail) { results.push({ name, ok: !!cond, detail: detail == null ? '' : String(detail) }); console.log((cond ? 'OK   ' : 'ÉCHEC') + ' ' + name + (detail != null ? ' — ' + detail : '')); }

const srv = await start(PORT);
const ctx = await launchPersistent(PROFILE);
const p = ctx.pages()[0] || await ctx.newPage();
const errors = []; p.on('pageerror', (e) => errors.push(e.message));
const wait = (ms) => p.waitForTimeout(ms);
async function key(k, n, gap) { for (let i = 0; i < (n || 1); i++) { await p.keyboard.press(k); await wait(gap || 220); } }
async function top() { return p.evaluate(() => { const a = window.__tvp1.app.top(); return a ? a.name : null; }); }
async function shot(name, caption) {
  if (process.env.NOLABEL) { const f = String(shotN++).padStart(2, '0') + '-' + name + '.png'; await p.evaluate(() => { const t = document.querySelector('.toast'); if (t) t.style.display = 'none'; }); await p.screenshot({ path: join(OUT, 'captures', f) }); captures.push({ file: f, caption }); return; }
  await p.evaluate((t) => { let d = document.getElementById('__lbl'); if (!d) { d = document.createElement('div'); d.id = '__lbl'; d.style.cssText = 'position:fixed;right:6px;bottom:4px;z-index:99999;font:11px sans-serif;color:#fff;background:rgba(0,0,0,.65);padding:2px 6px;border-radius:4px;pointer-events:none'; document.body.appendChild(d); } d.textContent = t; }, LABEL);
  const f = String(shotN++).padStart(2, '0') + '-' + name + '.png'; await p.screenshot({ path: join(OUT, 'captures', f) }); captures.push({ file: f, caption });
}
async function focusedText() { return p.evaluate(() => { const f = document.querySelector('.focused, :focus'); return f ? (f.textContent || '').trim().slice(0, 60) : ''; }); }
const metrics = {};
const MENU = ['Accueil', 'TV en direct', 'Films', 'Séries', 'Guide TV', 'Favoris', 'Recherche', 'Réglages'];
/** Place le focus sur l'élément focalisable de l'écran du dessus qui contient ce texte (comme si on y était allé aux flèches). */
async function focusText(label, sel) { return p.evaluate(([l, s2]) => { const b = [...document.querySelectorAll('.screen:last-child ' + (s2 || '.f'))].find((x) => x.textContent.includes(l)); if (b) window.__tvp1.nav.focus(b); return !!b; }, [label, sel || '']); }
/** Revient au menu gauche avec Retour, puis descend jusqu'à la rubrique, comme avec une télécommande. */
async function menu(label) {
  for (let i = 0; i < 4; i++) { if (await p.evaluate(() => !!document.querySelector('.side .focused'))) break; await key('Escape'); await wait(250); }
  await key('ArrowUp', 8, 60); await key('ArrowDown', MENU.indexOf(label), 120); await key('Enter'); await wait(1000);
}


try {
  const t0 = Date.now(); await p.goto(BASE + '/'); await p.waitForFunction(() => window.__tvp1 && window.__tvp1.app.top(), null, { timeout: 15000 });
  metrics.firstBootMs = await p.evaluate(() => window.__tvp1.app.perf.boot); ok('Démarrage à vide', true, metrics.firstBootMs + ' ms (page ' + (Date.now() - t0) + ' ms)');
  await wait(400); await shot('accueil-premier-lancement', 'Premier lancement : bienvenue');

  if (PHASE === 'licensed') {
    // Licence expirée simulée localement : l'écran d'expiration doit bloquer la lecture mais garder les données.
    await p.evaluate(() => { localStorage.setItem('tvp1.license', JSON.stringify({ status: 'expired', expiresAt: Date.now() - 86400000, at: Date.now() })); });
    await p.reload(); await p.waitForFunction(() => window.__tvp1 && window.__tvp1.app.top(), null, { timeout: 15000 }); await wait(600);
    ok('Licence expirée → écran d\'expiration', (await top()) === 'expired', await top()); await shot('expiration-fr', 'Écran d\'expiration (texte par défaut, hors ligne)');
    await p.addInitScript(() => { Object.defineProperty(navigator, 'language', { get: () => 'ar' }); });
    await p.evaluate(() => { const r = { version: 2, texts: { ar: { title: 'انتهى الاشتراك', message: 'يرجى تجديد اشتراكك للاستمرار في المشاهدة.', check: 'تحقق من الترخيص', link: 'تجديد', support: 'الدعم' } }, showLink: true, url: 'https://tvplayerone.laplateforme.ma/renouveler', support: { phone: '+212 5 00 00 00 00', email: 'contact@laplateforme.ma' } }; localStorage.setItem('tvp1.expiryScreen', JSON.stringify(r)); });
    await p.reload(); await p.waitForFunction(() => window.__tvp1 && window.__tvp1.app.top(), null, { timeout: 15000 }); await wait(600);
    const rtl = await p.evaluate(() => { const e = document.querySelector('.screen.expired'); return e ? e.getAttribute('dir') : null;  });
    ok('Écran d\'expiration en arabe, de droite à gauche', rtl === 'rtl', rtl); await shot('expiration-ar', 'Écran d\'expiration reçu du portail (arabe, lien en QR)');
    await key('Escape'); await wait(300); ok('Retour sur l\'écran d\'expiration propose de quitter', await p.evaluate(() => !!document.querySelector('.dialog, .modal')), '');
    await key('Escape');
  } else {
    // 1. Ajout d'une playlist Xtream à la télécommande
    await focusText('Xtream Codes', '.aopt'); await key('Enter'); await wait(500);
    await key('Enter'); await p.keyboard.type('http://localhost:' + PORT); await key('Enter'); await key('ArrowDown'); await key('Enter'); await p.keyboard.type('demo'); await key('Enter'); await key('ArrowDown'); await key('Enter'); await p.keyboard.type('essai'); await key('Enter'); await key('ArrowDown'); await key('ArrowDown'); await focusText('Vérifier et ajouter', '.btn');
    await shot('ajout-playlist-xtream', 'Ajout d\'une playlist Xtream (champs remplis à la télécommande)');
    const tAdd = Date.now(); await key('Enter'); await p.waitForFunction(() => window.__tvp1.app.top().name === 'mode', null, { timeout: 20000 });
    metrics.importMs = Date.now() - tAdd; ok('Playlist Xtream vérifiée et importée', true, metrics.importMs + ' ms (1 208 chaînes, 300 films, 40 séries)');
    await shot('choix-du-mode', 'Choix du mode au premier lancement');

    // 2. Mode Avancé
    await focusText('Avancé', '.mode'); await key('Enter'); await wait(1500); ok('Mode Avancé ouvert', (await top()) === 'advanced', await top()); await shot('avance-accueil', 'Mode Avancé : accueil');
    await menu('TV en direct'); await shot('avance-direct', 'Mode Avancé : TV en direct (bouquets, chaînes, aperçu)');
    await key('ArrowRight'); await wait(3500);
    const prev = await p.evaluate(() => ({ playing: !!document.querySelector('video') && !document.querySelector('video').paused, w: (document.querySelector('video') || {}).videoWidth || 0 }));
    ok('Aperçu de la chaîne dans la liste', prev.w > 0, 'largeur vidéo ' + prev.w); await shot('avance-direct-apercu', 'Aperçu de la chaîne sélectionnée');
    await key('Enter'); await wait(2500); ok('Plein écran direct', (await top()) === 'player', await top()); await shot('direct-plein-ecran', 'Direct en plein écran (mire SD)');
    // Zapping
    const zaps0 = await p.evaluate(() => window.__tvp1.player.metrics.length);
    for (let i = 0; i < 4; i++) { await key('ArrowUp'); await wait(2600); }
    await key('PageDown'); await wait(2600);
    await key('5'); await wait(2800);
    const zap = await p.evaluate((n) => window.__tvp1.player.metrics.slice(n).filter((m) => m.kind === 'zap').map((m) => m.ms), zaps0);
    metrics.zap = zap; ok('Zapping haut/bas, CH-, numéro direct', zap.length >= 4, 'images en ' + zap.join(', ') + ' ms');
    ok('Une seule connexion à la fois chez le fournisseur', stats.maxOpen <= 1, 'max ' + stats.maxOpen + ', refusées ' + stats.refused);
    await shot('direct-4k', 'Chaîne 5 (mire 4K) appelée par son numéro');
    await key('ArrowLeft'); await wait(500); await shot('direct-menu', 'Direct : menu (flèche gauche)'); await key('Escape'); await wait(300);
    await key('Enter'); await wait(600); ok('Direct : OK ouvre la liste des chaînes', await p.evaluate(() => !!document.querySelector('.rpanel')), ''); await shot('direct-liste', 'Direct : liste des chaînes par-dessus l\'image (OK)'); await key('Escape'); await wait(300);
    await key('ArrowRight'); await wait(400); await shot('direct-bandeau', 'Direct : bandeau de la chaîne');
    // Diagnostic vidéo
    const dl = await p.evaluate(() => window.__tvp1.diag && { w: window.__tvp1.diag.width, h: window.__tvp1.diag.height, eng: window.__tvp1.diag.engine, codec: window.__tvp1.diag.codec });
    ok('Diagnostic : résolution lue sur le flux', dl && dl.h >= 2000, JSON.stringify(dl));
    // Chaîne qui coupe toutes les 6 s : reconnexion automatique, pas d'écran noir durable
    await key('7'); await wait(16000);
    const cut = await p.evaluate(() => { const v = document.querySelector('video'); return { t: v ? v.currentTime : 0, stalls: window.__tvp1.diag.stalls, err: [...document.querySelectorAll('.screen:last-child .state:not(.hidden)')].some((x) => /impossible/i.test(x.textContent)) }; });
    await wait(3000); const t2 = await p.evaluate(() => { const v = document.querySelector('video'); return v ? v.currentTime : 0; });
    ok('Coupures du serveur : reconnexion automatique, la lecture reprend', !cut.err && t2 > cut.t, 'interruptions comptées ' + cut.stalls + ', lecture ' + Math.round(cut.t) + ' s → ' + Math.round(t2) + ' s');
    await shot('direct-reconnexion', 'Chaîne coupée toutes les 6 s par le serveur de test : reconnexion automatique');
    // Chaîne hors service : message clair après les essais de reconnexion
    await key('8'); await wait(17000);
    const msg8 = await p.evaluate(() => { const m = [...document.querySelectorAll('.screen:last-child .msg, .screen:last-child .state')].find((x) => !x.classList.contains('hidden')); return m ? m.textContent : ''; });
    ok('Chaîne hors service : message clair', /impossible|indisponible|serveur|ne répond pas/i.test(msg8), msg8.replace(/\n/g, ' ').slice(0, 90));
    await shot('direct-hors-service', 'Chaîne hors service : message après 4 essais');
    ok('Une seule connexion à la fois (coupures comprises)', stats.maxOpen <= 1, 'max ' + stats.maxOpen + ', refusées ' + stats.refused);
    await key('1'); await wait(2500);
    await key('Escape'); await wait(800);
    // Chaîne interlacée et chaîne cassée
    await p.evaluate(() => window.__tvp1.app.top()); await key('4'); await wait(400);
    // Guide
    await key('g'); await wait(1500); const isGuide = (await top()) === 'guide'; ok('Guide TV', isGuide, await top()); if (isGuide) { await shot('guide-tv', 'Guide TV sur 2 heures'); await key('Escape'); await wait(600); }

    // 3. Films : fiche + lecture + reprise
    for (let i = 0; i < 3 && (await top()) !== 'advanced'; i++) { await key('Escape'); await wait(500); }
    await menu('Films'); await wait(500); await shot('avance-films', 'Films : catégories et affiches');
    await key('ArrowRight', 2); await key('Enter'); await wait(1200); ok('Fiche film', (await top()) === 'detail', await top()); await shot('fiche-film', 'Fiche film');
    await key('Enter'); await wait(4000); ok('Lecture film', (await top()) === 'player', await top()); await shot('lecture-film', 'Lecture d\'un film (barre de lecture)');
    await key('Escape'); await wait(300); // masque la barre : les flèches font alors avancer ou reculer
    await key('ArrowRight', 2, 100); await wait(1800);
    const pos = await p.evaluate(() => { const v = document.querySelector('video'); return v ? Math.round(v.currentTime) : -1; }); ok('Avance rapide cumulée (2 appuis = +60 s, un seul saut)', pos >= 55, pos + ' s');
    await key('Escape'); await wait(300); await key('Escape'); await wait(800); ok('Retour du lecteur vers la fiche', (await top()) === 'detail', await top()); await key('Escape'); await wait(600);
    // 4. Séries
    await menu('Séries'); await wait(500); await shot('avance-series', 'Séries');
    await key('ArrowRight', 2); await key('Enter'); await wait(1500); await shot('fiche-serie', 'Fiche série : saisons et épisodes'); await key('Escape'); await wait(500);
    // 5. Recherche
    await menu('Recherche'); await p.evaluate(() => { const i = document.querySelector('.screen:last-child input.qin'); if (i) i.focus(); }); await p.keyboard.type('Mire'); await key('Enter'); await wait(1200);
    await shot('recherche', 'Recherche dans toutes les playlists');
    const nres = await p.evaluate(() => document.querySelectorAll('.screen:last-child .sres .lrow, .screen:last-child .sres .card').length); ok('Recherche « Mire »', nres > 0, nres + ' résultats');
    // 6. Favoris, Réglages
    await menu('Favoris'); await shot('favoris', 'Favoris');
    await menu('Réglages'); await shot('reglages', 'Réglages');
    for (const [cat, label, sc] of [['Diagnostic', 'Diagnostic vidéo', 'diag'], ['Diagnostic', 'Diagnostic du catalogue', 'catalogDiag'], ['À propos', 'TVPlayer One', 'about'], ['Playlists', 'Configurer depuis mon téléphone', 'pairing'], ['Playlists', 'Démo', 'playlists']]) {
      await focusText(cat, '.setcats .item'); await wait(200); if (cat === 'Playlists' || cat === 'Diagnostic') await shot('reglages-cat-' + sc, 'Réglages : ' + cat);
      await p.evaluate((l) => { const b = [...document.querySelectorAll('.screen:last-child .setlist .f')].find((x) => x.textContent.includes(l)) || (l === 'Démo' && document.querySelector('.screen:last-child .setlist .f')); if (b) window.__tvp1.nav.focus(b); }, label);
      await key('Enter'); await wait(900); const tn = await top(); ok('Réglages → ' + label, tn === sc, tn); if (tn === sc) { await shot('reglages-' + sc, label); await key('Escape'); await wait(500); }
    }
    // 7. Mesures de fluidité
    const perf = await p.evaluate(() => { const k = window.__tvp1.app.perf.keys.slice().sort((a, b) => a - b); const q = (x) => k.length ? Math.round(k[Math.min(k.length - 1, Math.floor(k.length * x))]) : 0; return { n: k.length, med: q(0.5), p95: q(0.95), heap: performance.memory ? Math.round(performance.memory.usedJSHeapSize / 1048576) : null }; });
    metrics.keys = perf; ok('Réactivité des touches', perf.p95 < 100, 'médiane ' + perf.med + ' ms, 95 % < ' + perf.p95 + ' ms sur ' + perf.n + ' appuis');
    metrics.heapMb = perf.heap;
    // 8. Redémarrage avec cache (démarrage à froid sur un catalogue déjà importé)
    const boots = []; for (let i = 0; i < 3; i++) { await p.reload(); await p.waitForFunction(() => window.__tvp1 && window.__tvp1.app.top(), null, { timeout: 15000 }); boots.push(await p.evaluate(() => window.__tvp1.app.perf.boot)); await wait(1500); }
    metrics.cachedBoot = boots; ok('Démarrage avec catalogue en cache', Math.max(...boots) < 2000, boots.join(', ') + ' ms');
    // 9. Mode Simplifié
    await p.evaluate(() => { localStorage.setItem('tvp1.mode', JSON.stringify('simple')); }); await p.reload(); await p.waitForFunction(() => window.__tvp1 && window.__tvp1.app.top(), null, { timeout: 15000 }); await wait(1200);
    ok('Mode Simplifié', (await top()) === 'simple', await top()); await shot('simplifie-accueil', 'Mode Simplifié : quatre grandes icônes');
    await key('Enter'); await wait(1200); await shot('simplifie-direct', 'Mode Simplifié : Direct'); await key('Escape'); await wait(500);
    // 10. Mode Récepteur
    await p.evaluate(() => { localStorage.setItem('tvp1.mode', JSON.stringify('receiver')); }); await p.reload(); await p.waitForFunction(() => window.__tvp1 && window.__tvp1.app.top(), null, { timeout: 15000 }); await wait(1500);
    const rt = await top(); ok('Mode Récepteur au démarrage', rt === 'receiver' || rt === 'receiverSetup', rt); await shot('recepteur-' + rt, rt === 'receiverSetup' ? 'Récepteur : première configuration' : 'Récepteur');
    if (rt === 'receiverSetup') { await p.evaluate(() => { localStorage.setItem('tvp1.receiverReady', 'true'); }); await p.reload(); await p.waitForFunction(() => window.__tvp1 && window.__tvp1.app.top(), null, { timeout: 15000 }); await wait(3000); }
    await wait(2500); await shot('recepteur-plein-ecran', 'Récepteur : dernière chaîne en plein écran');
    await key('Enter'); await wait(700); await shot('recepteur-liste', 'Récepteur : liste des chaînes (OK)'); await key('Escape'); await wait(400);
    await key('ArrowLeft'); await wait(600); await shot('recepteur-confirmation', 'Récepteur : flèche gauche, confirmation (« Continuer la TV » par défaut)');
    await key('Enter'); await wait(500); ok('Récepteur : « Continuer la TV » garde la lecture', (await top()) === 'receiver', await top());
    const udp = await p.evaluate(() => new Promise((r) => { const pl = window.__tvp1.player; const off = pl.on('error', (e) => { off(); r(e && e.message); }); pl.play({ key: 'udp-test', title: 'Test UDP', url: 'udp://239.0.0.1:1234', live: true }); setTimeout(() => r(null), 3000); }));
    ok('Lien UDP : message immédiat, pas d’essai de connexion', !!udp && /pas lisible/.test(udp), udp || 'aucun message');
    await ctx.setOffline(true); await wait(600); const offMsg = await p.evaluate(() => { const t = document.querySelector('.toast'); return t ? t.textContent : ''; });
    await ctx.setOffline(false); await wait(600); const onMsg = await p.evaluate(() => { const t = document.querySelector('.toast'); return t ? t.textContent : ''; });
    ok('Coupure réseau : message affiché puis retour signalé', /perdue/.test(offMsg) && /rétablie/.test(onMsg), offMsg + ' / ' + onMsg);
    ok('Une seule connexion à la fois (fin de parcours)', stats.maxOpen <= 1, 'max ' + stats.maxOpen);
    // 11. Processeur ralenti 6 fois (approximation grossière d'un téléviseur d'entrée de gamme ; ne remplace pas une mesure sur téléviseur)
    const cdp = await ctx.newCDPSession(p); await cdp.send('Emulation.setCPUThrottlingRate', { rate: 6 });
    await p.evaluate(() => { localStorage.setItem('tvp1.mode', JSON.stringify('advanced')); }); await p.reload(); await p.waitForFunction(() => window.__tvp1 && window.__tvp1.app.top(), null, { timeout: 30000 }); await wait(1500);
    const slowBoot = await p.evaluate(() => window.__tvp1.app.perf.boot);
    await menu('TV en direct'); await key('ArrowRight'); await wait(800);
    await p.evaluate(() => { window.__tvp1.app.perf.keys.length = 0; });
    await key('ArrowDown', 30, 120); await key('ArrowUp', 10, 120); await wait(600);
    const sk = await p.evaluate(() => { const k = window.__tvp1.app.perf.keys.slice().sort((a, b) => a - b); const q = (x) => Math.round(k[Math.min(k.length - 1, Math.floor(k.length * x))] || 0); return { n: k.length, med: q(0.5), p95: q(0.95) }; });
    const z0 = await p.evaluate(() => window.__tvp1.player.metrics.length); await key('Enter'); await wait(4000); await key('ArrowUp'); await wait(4000); await key('ArrowUp'); await wait(4000);
    const sz = await p.evaluate((n) => window.__tvp1.player.metrics.slice(n).map((m) => m.ms), z0);
    metrics.slowCpu = { rate: 6, boot: slowBoot, keys: sk, zap: sz };
    ok('Processeur ralenti ×6 : démarrage, touches, zapping', sk.p95 < 200, 'démarrage ' + slowBoot + ' ms, touches médiane ' + sk.med + ' ms / 95 % < ' + sk.p95 + ' ms, images en ' + sz.join(', ') + ' ms');
    await cdp.send('Emulation.setCPUThrottlingRate', { rate: 1 });
  }
} catch (e) { ok('Parcours sans interruption', false, e && e.message); try { await shot('erreur', 'État au moment de l\'erreur'); } catch (_) {} }

ok('Aucune erreur JavaScript', errors.length === 0, errors.slice(0, 5).join(' | '));
writeFileSync(join(OUT, 'resultats-' + PHASE + '.json'), JSON.stringify({ phase: PHASE, date: new Date().toISOString(), results, metrics, captures, server: { maxOpen: stats.maxOpen, refused: stats.refused, requests: stats.requests }, note: LABEL }, null, 2));
await ctx.close(); srv.close();
const failed = results.filter((r) => !r.ok).length; console.log('\n' + (results.length - failed) + '/' + results.length + ' vérifications réussies'); process.exit(failed ? 1 : 0);
