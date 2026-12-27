import { prefs } from '../core/storage.js';
// TVPlayer One Ultra Quality, côté Samsung / LG : mêmes principes que la version Android 4.0.1.
// Toujours actif, sans réglage. Le téléviseur fait lui-même l'agrandissement, le désentrelacement
// et le HDR par son circuit vidéo : l'application n'ajoute aucun traitement d'image coûteux.

let CAPS = null;
export function computeCaps(info) {
  const displayH = info.panelHeight || 1080, displayW = info.panelWidth || 1920;
  // Appareil modeste : moins de 1,5 Go déclarés ou téléviseur antérieur à 2018 → plafond Full HD.
  const lowMemory = (info.memoryMb > 0 && info.memoryMb < 1500) || (info.year > 0 && info.year < 2018);
  let maxH = displayH >= 2000 ? 2160 : 1080; if (lowMemory) maxH = 1080; if (maxH < 1080) maxH = 1080;
  const hw = [];
  if (info.platform !== 'browser') hw.push('H.264');
  if (info.codecs.hevc || info.platform === 'tizen' || (info.platform === 'webos' && info.uhd)) hw.push('HEVC (H.265)');
  if (info.codecs.vp9) hw.push('VP9');
  if (info.codecs.av1 || (info.platform === 'tizen' && info.year >= 2020 && info.uhd) || (info.platform === 'webos' && info.year >= 2020)) hw.push('AV1');
  CAPS = { displayW, displayH, refreshHz: info.platform === 'browser' ? 0 : 60, maxW: maxH === 2160 ? 3840 : 1920, maxH, lowMemory, hdr: info.hdr ? (info.hdrTypes.length ? info.hdrTypes : ['HDR10']) : [], hardwareCodecs: hw, info };
  return CAPS;
}
export const caps = () => CAPS;

// Débit de départ : 80 % du dernier débit mesuré, borné entre 1 et 40 Mb/s.
export function startBitrate() { const b = prefs.get('uqLastBps', 0); return b > 0 ? Math.max(1e6, Math.min(40e6, b * 0.8)) : 0; }
export function rememberBitrate(bps) { if (bps > 0) prefs.set('uqLastBps', Math.round(bps)); }

// Marge de reprise : 2 s, puis 4, 6, 8 s selon les coupures des 60 dernières secondes.
const stallTimes = [];
export function noteStall() { stallTimes.push(Date.now()); while (stallTimes.length && Date.now() - stallTimes[0] > 60e3) stallTimes.shift(); }
export function bufferSeconds() { while (stallTimes.length && Date.now() - stallTimes[0] > 60e3) stallTimes.shift(); return Math.min(8, 2 + 2 * stallTimes.length); }

// Reconnexion automatique du direct : 4 essais à 0,8 / 1,6 / 2,4 / 3,2 s.
export const RETRY_DELAYS = [800, 1600, 2400, 3200];
// La qualité ne monte qu'après 5 s de lecture stable.
export const UPSWITCH_AFTER_MS = 5000;
