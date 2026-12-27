// Charge un module de l'application pour les tests unitaires : esbuild résout les constantes de construction,
// et un faux stockage local remplace celui du téléviseur.
import { build } from 'esbuild';
import { mkdtempSync } from 'node:fs';
import { join } from 'node:path';
import { tmpdir } from 'node:os';
import { pathToFileURL } from 'node:url';

const mem = new Map();
globalThis.window = globalThis;
globalThis.localStorage = { getItem: (k) => (mem.has(k) ? mem.get(k) : null), setItem: (k, v) => mem.set(k, String(v)), removeItem: (k) => mem.delete(k), clear: () => mem.clear() };
Object.defineProperty(globalThis, 'navigator', { value: { language: 'fr-FR', userAgent: 'node' }, configurable: true, writable: true });
export const storage = globalThis.localStorage;

export async function load(entry, defines) {
  const d = Object.assign({ __APP_VERSION__: '"test"', __BUILD__: '"test"', __PORTAL__: 'false', __DEMO__: 'false', __LICENSED__: 'false' }, defines || {});
  const out = join(mkdtempSync(join(tmpdir(), 'tvp1-unit-')), 'm.mjs');
  await build({ entryPoints: [entry], bundle: true, format: 'esm', platform: 'neutral', outfile: out, define: d, logLevel: 'silent', mainFields: ['module', 'main'] });
  return import(pathToFileURL(out).href);
}
