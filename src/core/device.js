import { prefs } from './storage.js';
import { randomHex } from './hash.js';
// Identifiant unique d'installation : aléatoire, stable, sans lien avec l'adresse MAC ni le numéro
// de série du téléviseur. Affiché sous forme « 1A2B-3C4D-5E6F ». Réinstaller l'application en crée un nouveau.
export function installId() {
  let id = prefs.get('installId', null);
  if (!id) { id = randomHex(16); prefs.set('installId', id); prefs.set('installedAt', Date.now()); }
  return id;
}
export function displayId() { const h = installId().slice(0, 12).toUpperCase(); return h.slice(0, 4) + '-' + h.slice(4, 8) + '-' + h.slice(8, 12); }
