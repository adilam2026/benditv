// Contrôle de mise en page de l'écran TV en direct en 720p, 1080p et 4K (navigateur Chromium sans écran, PAS un téléviseur).
// Vérifie la répartition (menu 15 %, volet compact 225 px, chaînes 30 %, aperçu ≈ 30 %), l'aperçu en 16:9, le lecteur calé sur l'aperçu, les libellés longs sur une ligne,
// la distinction rubrique active / focus et la taille réelle du plus petit texte. Captures dans out/layout/.
import { mkdirSync, writeFileSync, rmSync } from 'node:fs';
import { join } from 'node:path';
import { launchPersistent } from './browser.mjs';
import { start, longNames } from '../fixtures/server.mjs';

const OUT = process.env.OUT || 'out/layout';
const PORT = 8098, BASE = 'http://localhost:' + PORT;
const SIZES = [['720p', 1280, 720], ['1080p', 1920, 1080], ['4K', 3840, 2160]];
mkdirSync(OUT, { recursive: true });
longNames();
const srv = await start(PORT);
const results = []; const report = {};
function ok(name, cond, detail) { results.push({ name, ok: !!cond, detail: detail == null ? '' : String(detail) }); console.log((cond ? 'OK   ' : 'ÉCHEC') + ' ' + name + (detail != null ? ' — ' + detail : '')); }

async function measure(p) {
  return p.evaluate(() => {
    const R = (e) => { const r = e.getBoundingClientRect(); return { l: r.left, t: r.top, r: r.right, b: r.bottom, w: r.width, h: r.height }; };
    const W = R(document.getElementById('app')).w;
    const side = document.querySelector('.side'); const cols = document.querySelector('.cols.live');
    const [c1, c2, c3] = cols.querySelectorAll(':scope > .col');
    const sideR = side && side.offsetParent ? R(side) : { r: 0, w: 0 };
    const c1R = R(c1), c2R = R(c2), c3R = R(c3);
    const pct = (v) => Math.round(v / W * 1000) / 10;
    const pv = R(document.querySelector('.pv'));
    const host = document.querySelector('#video-host .video, #video-host video, #video-host .avplayer');
    const vid = host ? R(host) : null;
    // Lignes de liste : une seule ligne, rien ne dépasse de la colonne.
    let multi = 0, out = 0, rows = 0; const rowH = [];
    document.querySelectorAll('.cols.live .lrow').forEach((r) => {
      rows++; const col = r.closest('.col'); const rr = R(r), cr = R(col);
      if (rr.r > cr.r + 1 || rr.l < cr.l - 1) out++;
      const nm = r.querySelector('.nm'); if (nm && nm.getClientRects().length > 1) multi++;
      if (nm && nm.scrollHeight > nm.clientHeight + 2) multi++;
      rowH.push(Math.round(rr.h));
    });
    // Logos, numéros et noms alignés : même abscisse sur toutes les lignes visibles.
    const xs = (sel) => Array.from(document.querySelectorAll('.c-channels .lrow ' + sel)).map((e) => Math.round(R(e).l));
    const spread = (a) => a.length ? Math.max(...a) - Math.min(...a) : 0;
    const info = document.querySelector('.pinfo');
    const h2 = info.querySelector('h2'); const desc = info.querySelector('.desc'); const ttl = info.querySelector('.ttl'); const next = info.querySelector('.nx');
    const lines = (e) => e ? Math.round((e.clientHeight - parseFloat(getComputedStyle(e).paddingTop) - parseFloat(getComputedStyle(e).paddingBottom)) / parseFloat(getComputedStyle(e).lineHeight === 'normal' ? parseFloat(getComputedStyle(e).fontSize) * 1.2 : getComputedStyle(e).lineHeight)) : 0;
    const zoom = parseFloat(document.documentElement.style.zoom || '1');
    let minFont = 99; document.querySelectorAll('.side *, .cols.live *, .hints *').forEach((e) => {
      if (!e.childNodes.length || ![...e.childNodes].some((n) => n.nodeType === 3 && n.textContent.trim())) return;
      if (!e.offsetParent) return; minFont = Math.min(minFont, parseFloat(getComputedStyle(e).fontSize));
    });
    const infoOverflow = info.scrollWidth > info.clientWidth + 1;
    const pinfoBottom = R(info).b, colBottom = c3R.b;
    return {
      W, zoom, side: pct(sideR.w), groups: pct(c2R.l - (sideR.r || 0)), channels: pct(c3R.l - c2R.l), preview: pct(W - c3R.l),
      widths: { groups: Math.round(c1R.w), channels: Math.round(c2R.w), preview: Math.round(c3R.w) },
      pvRatio: Math.round(pv.w / pv.h * 1000) / 1000, pv, vid,
      rows, multi, out, rowH: Math.max(...rowH), alignNum: spread(xs('.num')), alignLogo: spread(xs('.clog')), alignName: spread(xs('.nm')),
      h2Lines: lines(h2), ttlLines: lines(ttl), descLines: lines(desc), nextLines: lines(next), infoOverflow, infoFits: pinfoBottom <= colBottom + 1,
      minFontCss: minFont, minFontPx: Math.round(minFont * zoom * 10) / 10,
    };
  });
}

for (const [label, w, h] of SIZES) {
  const PROFILE = '/tmp/tvp1-layout-' + label; rmSync(PROFILE, { recursive: true, force: true });
  const ctx = await launchPersistent(PROFILE, { width: w, height: h });
  const p = ctx.pages()[0] || await ctx.newPage();
  const errors = []; p.on('pageerror', (e) => errors.push(e.message));
  const wait = (ms) => p.waitForTimeout(ms);
  const key = async (k, n, gap) => { for (let i = 0; i < (n || 1); i++) { await p.keyboard.press(k); await wait(gap || 200); } };
  const shot = async (name, caption) => {
    await p.evaluate((t) => { let d = document.getElementById('__lbl'); if (!d) { d = document.createElement('div'); d.id = '__lbl'; d.style.cssText = 'position:fixed;right:4px;top:2px;z-index:99999;font:10px Arial;color:#fff;background:rgba(0,0,0,.65);padding:1px 4px;border-radius:3px'; document.body.appendChild(d); } d.textContent = t; }, 'Capture : Chromium sans écran ' + w + '×' + h + ' – pas un téléviseur');
    await p.screenshot({ path: join(OUT, label + '-' + name + '.png') }); console.log('   capture ' + label + '-' + name + '.png — ' + caption);
  };
  try {
    await p.goto(BASE + '/'); await p.waitForFunction(() => window.__tvp1 && window.__tvp1.app.top(), null, { timeout: 15000 }); await wait(400);
    const focusText = (l, s2) => p.evaluate(([a, b]) => { const x = [...document.querySelectorAll('.screen:last-child ' + b)].find((y) => y.textContent.includes(a)); if (x) window.__tvp1.nav.focus(x); return !!x; }, [l, s2]);
    await focusText('Xtream Codes', '.aopt'); await key('Enter'); await wait(500);
    await key('Enter'); await p.keyboard.type('http://localhost:' + PORT); await key('Enter'); await key('ArrowDown'); await key('Enter'); await p.keyboard.type('demo'); await key('Enter'); await key('ArrowDown'); await key('Enter'); await p.keyboard.type('essai'); await key('Enter');
    await focusText('Vérifier et ajouter', '.btn'); await key('Enter'); await p.waitForFunction(() => window.__tvp1.app.top().name === 'mode', null, { timeout: 20000 });
    await focusText('Avancé', '.mode');
    await key('Enter'); await wait(1500);
    // Menu → TV en direct, puis la chaîne au nom long (n° 2) avec son aperçu.
    for (let i = 0; i < 3; i++) { if (await p.evaluate(() => !!document.querySelector('.side .focused'))) break; await key('Escape'); }
    await key('ArrowUp', 8, 50); await key('ArrowDown', 1, 120); await key('Enter'); await wait(1200);
    await key('ArrowRight'); await key('ArrowDown'); await wait(3800);
    const m = await measure(p); report[label] = m;
    await shot('direct-apercu', 'Focus sur une chaîne au nom long, aperçu en cours');
    const near = (a, b, t) => Math.abs(a - b) <= t;
    ok(label + ' : menu 15 %', near(m.side, 15, 0.6), m.side + ' %');
    ok(label + ' : volet des bouquets compact (225 px de scène, maquette du 29 déc.)', near(m.widths.groups / m.zoom, 225, 1), m.groups + ' % (' + m.widths.groups + ' px)');
    ok(label + ' : chaînes 30 %', near(m.channels, 30, 1.5), m.channels + ' % (' + m.widths.channels + ' px)');
    ok(label + ' : aperçu + programme ≈ 30 %', near(m.preview, 30.5, 1.5), m.preview + ' % (' + m.widths.preview + ' px)');
    ok(label + ' : aperçu en 16:9', near(m.pvRatio, 16 / 9, 0.012), m.pvRatio);
    ok(label + ' : vidéo calée sur l\'aperçu', m.vid && near(m.vid.l, m.pv.l, 2) && near(m.vid.t, m.pv.t, 2) && near(m.vid.w, m.pv.w, 2) && near(m.vid.h, m.pv.h, 2), m.vid ? [m.vid.l, m.vid.t, m.vid.w, m.vid.h].map(Math.round).join(',') + ' / ' + [m.pv.l, m.pv.t, m.pv.w, m.pv.h].map(Math.round).join(',') : 'pas de vidéo');
    ok(label + ' : libellés sur une seule ligne, rien ne déborde', m.multi === 0 && m.out === 0 && !m.infoOverflow, m.rows + ' lignes, ' + m.multi + ' sur plusieurs lignes, ' + m.out + ' débordent');
    ok(label + ' : numéros, logos et noms alignés', m.alignNum <= 1 && m.alignLogo <= 1 && m.alignName <= 1, 'écarts ' + m.alignNum + '/' + m.alignLogo + '/' + m.alignName + ' px');
    ok(label + ' : nom et titre du programme sur une ligne, résumé ≤ 2 lignes', m.h2Lines === 1 && m.ttlLines === 1 && m.descLines <= 2 && m.nextLines === 1 && m.infoFits, 'nom ' + m.h2Lines + ', titre ' + m.ttlLines + ', résumé ' + m.descLines + ', suivant ' + m.nextLines);
    ok(label + ' : plus petit texte lisible (11 px de scène, compteurs)', m.minFontCss >= 11, m.minFontCss + ' px de maquette → ' + m.minFontPx + ' px à l\'écran');

    // Focus dans les bouquets : bouquet ouvert (sélection) et focus bien distincts.
    await key('ArrowLeft'); await key('ArrowDown'); await key('ArrowDown'); await wait(500);
    await shot('direct-bouquets', 'Focus dans les bouquets (bouquet au nom long)');
    // Focus sur le menu : rubrique active « TV en direct » et élément au focus « Accueil ».
    await key('ArrowLeft'); await wait(300); await key('ArrowUp'); await wait(400);
    const st = await p.evaluate(() => {
      const sel = document.querySelector('.side .item.sel'), foc = document.querySelector('.side .item.focused');
      const cs = (e) => e ? getComputedStyle(e).backgroundColor + '|' + getComputedStyle(e).color : '';
      return { selText: sel && sel.textContent.trim(), focText: foc && foc.textContent.trim(), sel: cs(sel), foc: cs(foc), bar: sel ? getComputedStyle(sel, '::before').width : '' };
    });
    await shot('menu-actif-et-focus', 'Rubrique active « TV en direct » et focus sur « Accueil »');
    ok(label + ' : rubrique active ≠ élément au focus', st.selText === 'TV en direct' && st.focText === 'Accueil' && st.sel !== st.foc && parseFloat(st.bar) >= 2, st.selText + ' [' + st.sel + '] / ' + st.focText + ' [' + st.foc + ']');

    // Mode Simplifié : même écran sans menu, colonnes dans le même rapport.
    await p.evaluate(() => { localStorage.setItem('tvp1.mode', JSON.stringify('simple')); }); await p.reload(); await p.waitForFunction(() => window.__tvp1 && window.__tvp1.app.top(), null, { timeout: 15000 }); await wait(1200);
    await key('Enter'); await wait(1500); await key('ArrowDown'); await wait(3800);
    const s = await measure(p); report[label + '-simplifie'] = s;
    await shot('simplifie-direct', 'Mode Simplifié : Direct sans menu');
    const tot = s.groups + s.channels + s.preview;
    ok(label + ' Simplifié : rapport 23/30/32 conservé', near(s.groups / tot, 23 / 85, 0.02) && near(s.preview / tot, 32 / 85, 0.02) && near(s.pvRatio, 16 / 9, 0.012), [s.groups, s.channels, s.preview].join(' / ') + ' %, aperçu ' + s.pvRatio);
    ok(label + ' : aucune erreur JavaScript', errors.length === 0, errors.join(' | ') || 'aucune');
  } catch (e) { ok(label + ' : parcours', false, e.message); }
  await ctx.close();
}
srv.close();
writeFileSync(join(OUT, 'layout.json'), JSON.stringify({ results, report }, null, 1));
const bad = results.filter((r) => !r.ok).length;
console.log('\n' + (results.length - bad) + '/' + results.length + ' contrôles réussis');
process.exit(bad ? 1 : 0);
