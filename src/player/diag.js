import { perfNow, fr1 } from '../core/util.js';
// Diagnostic vidéo Ultra Quality, format commun Android / Samsung / LG (mêmes libellés, même ordre).
// En mémoire uniquement : rien n'est envoyé, aucune adresse de flux n'est conservée ni affichée.

export const diag = {
  engine: '—', title: null, width: 0, height: 0, fps: 0, codec: null, bitrate: 0, measured: 0, hdr: null,
  decoder: null, hardware: null, dropped: null, stalls: 0, stallMs: 0, stallStart: 0, firstFrame: false, zapMs: 0,
  reset(engine, title) {
    Object.assign(this, { engine, title, width: 0, height: 0, fps: 0, codec: null, bitrate: 0, measured: 0, hdr: null, decoder: null, hardware: null, dropped: null, stalls: 0, stallMs: 0, stallStart: 0, firstFrame: false, zapMs: 0 });
  },
  stallBegin() { if (!this.firstFrame || this.stallStart) return; this.stalls++; this.stallStart = perfNow(); },
  stallEnd() { if (!this.stallStart) return; this.stallMs += perfNow() - this.stallStart; this.stallStart = 0; },
  totalStallMs() { return this.stallMs + (this.stallStart ? perfNow() - this.stallStart : 0); },
};
export function codecLabel(s) {
  const m = String(s || '').toLowerCase(); if (!m) return null;
  if (/^avc|h\.?264|video\/avc/.test(m)) return 'H.264';
  if (/^hvc|^hev|hevc|h\.?265/.test(m)) return 'HEVC (H.265)';
  if (/^vp09|vp9/.test(m)) return 'VP9';
  if (/^av01|av1/.test(m)) return 'AV1';
  if (/^dvh|dolby/.test(m)) return 'Dolby Vision';
  if (/mpeg-?2|mp2v|mpgv/.test(m)) return 'MPEG-2';
  if (/mp4v|mpeg-?4/.test(m)) return 'MPEG-4';
  return s;
}
export function qualityName(h) { return h >= 2000 ? '4K UHD' : h >= 1000 ? 'Full HD' : h >= 700 ? 'HD' : h > 0 ? 'SD' : '—'; }
const mbps = (bps) => fr1(bps / 1e6) + ' Mb/s';
function fpsLabel(f) { if (!(f > 0)) return '—'; const s = (Math.round(f * 100) / 100).toFixed(2).replace('.', ',').replace(/,00$/, '').replace(/(,\d)0$/, '$1'); return s + ' i/s'; }

/** Lignes du diagnostic, dans l'ordre du format commun. caps : capacités de l'appareil (uq.js). */
export function diagLines(caps) {
  const d = diag; const out = [];
  out.push(['Moteur', d.engine]);
  out.push(['Résolution du flux', d.height > 0 ? d.width + '×' + d.height + ' (' + qualityName(d.height) + ')' : '—']);
  out.push(["Résolution d'affichage", caps.displayW + '×' + caps.displayH + (caps.refreshHz ? ' · ' + caps.refreshHz + ' Hz' : '')]);
  out.push(["Mise à l'échelle", d.height <= 0 ? '—' : d.height >= caps.displayH * 0.95 ? "Aucune : le flux a la résolution de l'écran" : qualityName(d.height) + " agrandi par l'appareil (ce n'est pas du " + qualityName(caps.displayH) + ' natif)']);
  out.push(['Débit vidéo', d.bitrate > 0 && d.measured > 0 ? mbps(d.bitrate) + ' annoncé · ' + mbps(d.measured) + ' mesuré' : d.bitrate > 0 ? mbps(d.bitrate) + ' annoncé' : d.measured > 0 ? mbps(d.measured) + ' mesuré' : '—']);
  out.push(["Fréquence d'images", fpsLabel(d.fps)]);
  out.push(['Codec', (d.codec || '—') + (d.hdr ? ' · ' + d.hdr : '')]);
  out.push(['Décodage', d.hardware === true ? 'Matériel' + (d.decoder ? ' (' + d.decoder + ')' : '') : d.hardware === false ? 'Logiciel' + (d.decoder ? ' (' + d.decoder + ')' : '') : (d.decoder || '—')]);
  out.push(['Images perdues', d.dropped == null ? 'Non communiqué par le téléviseur' : String(d.dropped)]);
  out.push(['Interruptions', d.stalls === 0 ? 'Aucune' : d.stalls + ' · ' + fr1(d.totalStallMs() / 1000) + ' s au total']);
  return out;
}

/* Badges de qualité réelle (demande du 27/12 13:24) : calculés sur la résolution décodée et le transfert
   colorimétrique du flux, jamais sur le nom de la chaîne ou de la catégorie (« FHD », « 4K »…).
   - « 4K Native » : flux d'au moins 2000 lignes.
   - « 4K Upscaled » : flux HD ou Full HD affiché sur un écran 4K et agrandi par le téléviseur ; toujours à côté
     de la vraie résolution (« Full HD » + « 4K Upscaled »), jamais seul, pour ne pas le faire passer pour du 4K natif.
   - « HDR » : uniquement si le flux annonce un transfert PQ (HDR10) ou HLG et que l'écran le prend en charge.
   - Rien en SD, ni tant que la première image n'est pas décodée. */
export function qualityBadges(caps) {
  const d = diag, h = d.height, out = [];
  if (!(h > 0)) return out;
  if (h >= 2000) out.push('4K Native');
  else if (h >= 700) {
    out.push(h >= 1000 ? 'Full HD' : 'HD');
    if (caps && caps.displayH >= 2000) out.push('4K Upscaled');
  }
  if (d.hdr && caps && caps.hdr && caps.hdr.length) out.push('HDR');
  return out;
}
