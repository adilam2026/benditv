// Fabrique platform/webos/splash.png (1920×1080) à partir de l'écran de démarrage de l'application, sans le script.
import { launch } from '../tests/e2e/browser.mjs';
import { readFileSync, writeFileSync } from 'node:fs';
const dir = process.argv[2], out = process.argv[3];
const html = readFileSync(dir + '/index.html', 'utf8').replace(/<script[^>]*><\/script>/, '').replace(/<div class="bar">.*?<\/div><\/div>/, '').replace(/<div class="m">[^<]*<\/div>/, '');
writeFileSync(dir + '/splash-only.html', html);
const b = await launch();
const p = await b.newPage({ viewport: { width: 1920, height: 1080 } });
await p.goto('file://' + dir + '/splash-only.html'); await p.waitForTimeout(800);
await p.screenshot({ path: out }); await b.close();
