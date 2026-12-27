// Lancement de Chromium pour les tests : PLAYWRIGHT_CHROMIUM (chemin d'un Chromium déjà présent) ou celui de Playwright.
import { chromium } from 'playwright-core';
export async function launch() {
  const exe = process.env.PLAYWRIGHT_CHROMIUM || undefined;
  const env = Object.assign({}, process.env); if (process.env.CHROMIUM_LIBS) env.LD_LIBRARY_PATH = process.env.CHROMIUM_LIBS;
  return chromium.launch({ executablePath: exe, env, args: ['--no-sandbox', '--disable-dev-shm-usage', '--use-gl=angle', '--use-angle=swiftshader', '--enable-unsafe-swiftshader', '--autoplay-policy=no-user-gesture-required', '--enable-precise-memory-info'] });
}
/** Contexte persistant (le stockage local survit entre deux lancements, comme sur un téléviseur). */
export async function launchPersistent(dir, viewport) {
  const exe = process.env.PLAYWRIGHT_CHROMIUM || undefined;
  const env = Object.assign({}, process.env); if (process.env.CHROMIUM_LIBS) env.LD_LIBRARY_PATH = process.env.CHROMIUM_LIBS;
  return chromium.launchPersistentContext(dir, { executablePath: exe, env, viewport: viewport || { width: 1920, height: 1080 }, locale: 'fr-FR', timezoneId: 'Africa/Casablanca', args: ['--no-sandbox', '--disable-dev-shm-usage', '--use-gl=angle', '--use-angle=swiftshader', '--enable-unsafe-swiftshader', '--autoplay-policy=no-user-gesture-required', '--enable-precise-memory-info'] });
}
