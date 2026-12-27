// Construction du socle commun : un seul code, trois dossiers prêts à empaqueter.
//   dist/tizen  → .wgt (Tizen CLI : tizen package -t wgt)
//   dist/webos  → .ipk (ares-package)
//   dist/web    → essai dans un navigateur (tests automatisés, captures)
// Variables : PORTAL=1 (portail ouvert), DEMO=1 (playlist de démonstration), LICENSED=1 (variante hors store,
// jamais pour Samsung Apps / LG Content Store). Aucune clé ni aucun mot de passe n'est lu ici.
import { flexGapFallback } from './css.mjs';
import { build, transform } from 'esbuild';
import { readFileSync, writeFileSync, mkdirSync, rmSync, cpSync, existsSync } from 'node:fs';
import { join, dirname } from 'node:path';
import { fileURLToPath } from 'node:url';

const root = join(dirname(fileURLToPath(import.meta.url)), '..');
const pkg = JSON.parse(readFileSync(join(root, 'package.json'), 'utf8'));
const env = process.env;
const LICENSED = env.LICENSED === '1';
const stamp = new Date().toISOString().replace(/[-:T]/g, '').slice(0, 12);
const BUILD = (env.BUILD_ID || stamp) + (LICENSED ? '-direct' : '-store');
const out = join(root, env.OUT || 'dist');

async function main() {
  rmSync(out, { recursive: true, force: true });
  const web = join(out, 'web'); mkdirSync(join(web, 'assets'), { recursive: true });
  const js = await build({
    entryPoints: [join(root, 'src/main.js')], bundle: true, format: 'iife', target: ['chrome53'], minify: true, write: false,
    legalComments: 'eof', logLevel: 'warning',
    define: {
      __APP_VERSION__: JSON.stringify(pkg.version), __BUILD__: JSON.stringify(BUILD),
      __PORTAL__: String(env.PORTAL === '1'), __DEMO__: String(env.DEMO === '1'), __LICENSED__: String(LICENSED),
    },
  });
  writeFileSync(join(web, 'app.js'), js.outputFiles[0].text);
  const css = await transform(flexGapFallback(readFileSync(join(root, 'styles/app.css'), 'utf8')), { loader: 'css', target: ['chrome53'], minify: true });
  writeFileSync(join(web, 'app.css'), css.code);
  cpSync(join(root, 'assets/fonts'), join(web, 'fonts'), { recursive: true });
  cpSync(join(root, 'assets/icon.jpg'), join(web, 'assets/icon.jpg'));
  writeFileSync(join(web, 'index.html'), readFileSync(join(root, 'index.html'), 'utf8'));

  // Samsung
  const tz = join(out, 'tizen'); cpSync(web, tz, { recursive: true });
  // Variante hors store : identifiants distincts, pour que les deux versions ne se remplacent pas l'une l'autre.
  let cfgXml = readFileSync(join(root, 'platform/tizen/config.xml'), 'utf8').replace('@VERSION@', pkg.version);
  if (LICENSED) cfgXml = cfgXml.replace(/TVPOneLpMa/g, 'TVPOneLpDr').replace('https://laplateforme.ma/tvplayerone', 'https://laplateforme.ma/tvplayerone-direct');
  writeFileSync(join(tz, 'config.xml'), cfgXml);
  // Samsung : les API produit (AVPlay, productinfo, appcommon) ne sont chargées que par ce script du téléviseur.
  writeFileSync(join(tz, 'index.html'), readFileSync(join(web, 'index.html'), 'utf8').replace('<script src="app.js"></script>', '<script src="$WEBAPIS/webapis/webapis.js"></script>\n<script src="app.js"></script>'));
  cpSync(join(root, 'platform/tizen/icon.png'), join(tz, 'icon.png'));
  // LG
  const wo = join(out, 'webos'); cpSync(web, wo, { recursive: true });
  const ai = JSON.parse(readFileSync(join(root, 'platform/webos/appinfo.json'), 'utf8').replace('@VERSION@', pkg.version));
  if (LICENSED) ai.id = 'ma.laplateforme.tvplayerone.direct';
  writeFileSync(join(wo, 'appinfo.json'), JSON.stringify(ai, null, 2));
  for (const f of ['icon.png', 'largeIcon.png', 'splash.png']) cpSync(join(root, 'platform/webos', f), join(wo, f));

  const kb = (n) => Math.round(n / 1024) + ' Ko';
  console.log('TVPlayer One ' + pkg.version + ' (' + BUILD + ') : app.js ' + kb(js.outputFiles[0].contents.length) + ', app.css ' + kb(css.code.length) + ' → ' + out);
  if (!existsSync(join(tz, 'config.xml'))) process.exit(1);
}
main().catch((e) => { console.error(e); process.exit(1); });
