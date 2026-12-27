import { test } from 'node:test';
import assert from 'node:assert/strict';
import { load, storage } from './load.mjs';
import { flexGapFallback } from '../../tools/css.mjs';

test('M3U : attributs, groupes, numéros, BOM et fins de ligne mélangées', async () => {
  const { createM3uParser, kindOf } = await load('src/data/m3u.js');
  const got = []; const p = createM3uParser('http://h/', (c) => got.push(c));
  p.feed('\uFEFF#EXTM3U url-tvg="http://h/epg.xml"\r\n#EXTINF:-1 tvg-id="a" tvg-chno="7" group-title="Sport",Chaîne A\n');
  p.feed('http://h/live/a.ts\r#EXTINF:-1 group-title="Films",Film (2021)\nhttp://h/movie/u/p/1.mp4\n#EXTINF:-1,Orpheline\n');
  const st = p.end();
  assert.equal(got.length, 2);
  assert.equal(got[0].name || got[0].n, 'Chaîne A');
  assert.equal(st.headerEpgUrl, 'http://h/epg.xml');
  assert.equal(st.errors, 1, 'entrée sans lien signalée');
  assert.equal(kindOf({ url: 'http://h/live/a.ts', name: 'A' }), 'live');
  assert.equal(kindOf({ url: 'http://h/movie/u/p/1.mp4', name: 'F' }), 'movie');
  assert.equal(kindOf({ url: 'http://h/x/S01E02.mkv', name: 'Série S01E02' }), 'series');
});

test('Badges de qualité : jamais « 4K Native » pour un flux Full HD agrandi', async () => {
  const { diag, qualityBadges, qualityName } = await load('src/player/diag.js');
  diag.height = 1080; diag.hdr = null;
  assert.deepEqual(qualityBadges({ displayH: 2160 }), ['Full HD', '4K Upscaled']);
  assert.deepEqual(qualityBadges({ displayH: 1080 }), ['Full HD']);
  diag.height = 2160; assert.deepEqual(qualityBadges({ displayH: 2160 }), ['4K Native']);
  diag.height = 720; assert.deepEqual(qualityBadges({ displayH: 2160 }), ['HD', '4K Upscaled']);
  diag.height = 576; assert.deepEqual(qualityBadges({ displayH: 2160 }), []);
  diag.height = 2160; diag.hdr = 'HDR10'; assert.deepEqual(qualityBadges({ displayH: 2160, hdr: [] }), ['4K Native'], 'HDR seulement si l’écran le gère');
  assert.deepEqual(qualityBadges({ displayH: 2160, hdr: ['HDR10'] }), ['4K Native', 'HDR']);
  assert.equal(qualityName(699), 'SD'); assert.equal(qualityName(700), 'HD'); assert.equal(qualityName(1000), 'Full HD'); assert.equal(qualityName(2000), '4K UHD');
});

test('Liens d’expiration : https sur laplateforme.ma uniquement', async () => {
  const { safeUrl } = await load('src/data/license.js', { __LICENSED__: 'true' });
  assert.equal(safeUrl('https://tvplayerone.laplateforme.ma/renouveler'), 'https://tvplayerone.laplateforme.ma/renouveler');
  assert.equal(safeUrl('https://laplateforme.ma'), 'https://laplateforme.ma');
  for (const bad of ['http://laplateforme.ma', 'https://laplateforme.ma.evil.com', 'https://user:pw@laplateforme.ma', 'https://laplateforme.ma:8443/', 'javascript:alert(1)', 'https://evil.com/?laplateforme.ma', '']) assert.equal(safeUrl(bad), null, bad);
});

test('Écran d’expiration : textes du portail tronqués, repli sur le texte par défaut, version la plus récente gardée', async () => {
  const m = await load('src/data/license.js', { __LICENSED__: 'true' });
  storage.clear();
  assert.equal(m.expiryTexts().title, m.DEFAULT_EXPIRY.fr.title);
  m.applyRemote({ expiryScreen: { version: 3, texts: { fr: { title: 'x'.repeat(80), message: '', link: 'Renouveler' } }, showLink: true, url: 'https://evil.com' } });
  let t = m.expiryTexts();
  assert.equal(t.title.length, 60); assert.equal(t.message, m.DEFAULT_EXPIRY.fr.message); assert.equal(t.link, 'Renouveler'); assert.equal(t.url, null);
  m.applyRemote({ expiryScreen: { version: 2, texts: { fr: { title: 'Ancienne' } } } });
  assert.equal(m.expiryTexts().title.length, 60, 'une version plus ancienne ne remplace pas la plus récente');
  m.applyRemote({ license: { status: 'active', expiresAt: '2000-01-01T00:00:00Z' } });
  assert.equal(m.isExpired(), true);
  m.applyRemote({ license: { status: 'active', expiresAt: new Date(Date.now() + 864e5).toISOString() } });
  assert.equal(m.isExpired(), false);
});

test('Version Store : jamais bloquée par une licence', async () => {
  const m = await load('src/data/license.js', { __LICENSED__: 'false' });
  storage.clear(); storage.setItem('tvp1.license', JSON.stringify({ status: 'expired', expiresAt: 1 }));
  assert.equal(m.isExpired(), false);
});

test('CSS : remplacement de « gap » pour les téléviseurs 2020-2021', () => {
  const out = flexGapFallback('.row{display:flex;gap:8px}.col{display:flex;flex-direction:column;gap:4px 2px}.g{display:grid;gap:3px}');
  assert.match(out, /\.no-flexgap \.row > \* \+ \* \{ margin-left: 8px; \}/);
  assert.match(out, /\.no-flexgap \.col > \* \+ \* \{ margin-top: 4px; \}/);
  assert.doesNotMatch(out, /\.no-flexgap \.g/);
});
