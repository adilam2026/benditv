import { diag, codecLabel } from './diag.js';
import { caps, startBitrate, rememberBitrate, bufferSeconds } from './uq.js';
// Moteur Samsung : AVPlay (lecteur natif Tizen, décodage matériel). La vidéo est rendue sur un plan
// situé derrière la page ; un élément <object type="application/avplayer"> réserve sa place.

const AV = () => window.webapis.avplay;
const STAGE_W = 1920, STAGE_H = 1080;

export class AvplayEngine {
  constructor(host) {
    this.name = 'Samsung : AVPlay';
    this.obj = document.createElement('object'); this.obj.type = 'application/avplayer'; this.obj.className = 'avplayer';
    host.appendChild(this.obj);
    this.ev = {}; this.rect = null; this.subtitlesOn = false; this.opened = false;
  }
  on(n, f) { this.ev[n] = f; }
  emit(n, a) { if (this.ev[n]) this.ev[n](a); }
  setRect(r) { // r en pixels de la page (scène 960×540 agrandie) → coordonnées 1920×1080 de l'AVPlay
    this.rect = r;
    if (this.opened) this.applyRect();
  }
  applyRect() {
    const r = this.rect || { x: 0, y: 0, w: window.innerWidth, h: window.innerHeight };
    const sx = STAGE_W / window.innerWidth, sy = STAGE_H / window.innerHeight;
    try { AV().setDisplayRect(Math.round(r.x * sx), Math.round(r.y * sy), Math.round(r.w * sx), Math.round(r.h * sy)); } catch (e) { /* état non prêt */ }
  }
  async open(src) {
    this.close();
    const av = AV();
    av.open(src.url); this.opened = true;
    av.setListener({
      onbufferingstart: () => this.emit('buffering', true),
      onbufferingcomplete: () => this.emit('buffering', false),
      onstreamcompleted: () => this.emit('ended'),
      oncurrentplaytime: (ms) => { if (!this.first) { this.first = true; this.emit('firstframe'); this.readInfo(); } this.emit('time', ms / 1000); },
      onerror: (e) => this.emit('error', new Error('Lecture impossible (' + e + ').')),
      onevent: (type, data) => { if (type === 'PLAYER_MSG_RESOLUTION_CHANGED' || type === 'PLAYER_MSG_BITRATE_CHANGE') this.readInfo(); },
      onsubtitlechange: (dur, text) => { if (this.subtitlesOn) this.emit('subtitle', { text, dur }); },
    });
    try { av.setDisplayMethod('PLAYER_DISPLAY_MODE_LETTER_BOX'); } catch (e) { /* ancien modèle */ }
    this.applyRect();
    if (src.ua) { try { av.setStreamingProperty('USER_AGENT', src.ua); } catch (e) { /* propriété refusée */ } }
    const c = caps();
    // Ultra Quality : départ au débit le plus haut possible, 4K natif seulement sur un écran UHD.
    const sb = startBitrate();
    try { av.setStreamingProperty('ADAPTIVE_INFO', sb ? 'STARTBITRATE=' + Math.round(sb) : 'STARTBITRATE=HIGHEST'); } catch (e) { /* flux non adaptatif */ }
    if (c && c.maxH >= 2160) { try { av.setStreamingProperty('SET_MODE_4K', 'TRUE'); } catch (e) { /* modèle FHD */ } }
    const buf = bufferSeconds();
    try { av.setBufferingParam('PLAYER_BUFFER_FOR_PLAY', 'PLAYER_BUFFER_SIZE_IN_SECOND', src.live ? Math.min(buf, 3) : 3); av.setBufferingParam('PLAYER_BUFFER_FOR_RESUME', 'PLAYER_BUFFER_SIZE_IN_SECOND', buf + 1); } catch (e) { /* valeurs par défaut */ }
    this.first = false;
    await new Promise((ok, ko) => av.prepareAsync(ok, (e) => ko(new Error('Flux refusé par le téléviseur (' + e + ').'))));
    if (src.startAt) { try { av.seekTo(src.startAt * 1000); } catch (e) { /* reprise impossible */ } }
    av.play();
  }
  readInfo() {
    try {
      const info = AV().getCurrentStreamInfo();
      for (const t of info) {
        const x = parse(t.extra_info);
        if (t.type === 'VIDEO') {
          diag.width = parseInt(x.Width, 10) || diag.width; diag.height = parseInt(x.Height, 10) || diag.height;
          diag.codec = codecLabel(x.fourCC) || diag.codec; diag.bitrate = parseInt(x.Bit_rate, 10) || diag.bitrate;
          const fr = parseFloat(x.framerate || x.Framerate || x.fps); if (fr > 0) diag.fps = fr > 1000 ? fr / 1000 : fr;
        }
      }
      const bw = parseInt(AV().getStreamingProperty('CURRENT_BANDWIDTH'), 10); if (bw > 0) { diag.measured = bw; rememberBitrate(bw); }
    } catch (e) { /* informations partielles */ }
    diag.hardware = true; diag.decoder = 'AVPlay';
  }
  play() { try { AV().play(); } catch (e) { /* état */ } }
  pause() { try { AV().pause(); } catch (e) { /* état */ } }
  get paused() { try { return AV().getState() === 'PAUSED'; } catch (e) { return false; } }
  get position() { try { return AV().getCurrentTime() / 1000; } catch (e) { return 0; } }
  get duration() { try { const d = AV().getDuration(); return d > 0 ? d / 1000 : 0; } catch (e) { return 0; } }
  seek(sec) { return new Promise((ok) => { try { AV().seekTo(Math.max(0, sec) * 1000, ok, ok); } catch (e) { ok(); } }); }
  tracks() {
    const out = { audio: [], text: [] };
    try {
      const cur = {}; AV().getCurrentStreamInfo().forEach((t) => { cur[t.type] = t.index; });
      AV().getTotalTrackInfo().forEach((t) => {
        const x = parse(t.extra_info);
        if (t.type === 'AUDIO') out.audio.push({ id: t.index, label: langName(x.language) + (x.channels ? ' · ' + chLabel(x.channels) : '') + (x.fourCC ? ' · ' + x.fourCC : ''), active: cur.AUDIO === t.index });
        if (t.type === 'TEXT') out.text.push({ id: t.index, label: langName(x.track_lang || x.language), active: this.subtitlesOn && cur.TEXT === t.index });
      });
    } catch (e) { /* pas de pistes */ }
    return out;
  }
  setAudio(id) { try { AV().setSelectTrack('AUDIO', id); } catch (e) { /* refusé */ } }
  setText(id) {
    try { if (id == null) { this.subtitlesOn = false; AV().setSilentSubtitle(true); this.emit('subtitle', { text: '' }); } else { AV().setSelectTrack('TEXT', id); AV().setSilentSubtitle(false); this.subtitlesOn = true; } } catch (e) { /* refusé */ }
  }
  suspend() { try { AV().suspend(); } catch (e) { /* état */ } }
  restore() { try { AV().restore(); } catch (e) { /* état */ } }
  close() { if (!this.opened) return; try { AV().stop(); } catch (e) { /* déjà arrêté */ } try { AV().close(); } catch (e) { /* déjà fermé */ } this.opened = false; }
  destroy() { this.close(); this.obj.remove(); }
}
function parse(s) { try { return typeof s === 'string' ? JSON.parse(s) : (s || {}); } catch (e) { return {}; } }
const LANG = { fra: 'Français', fre: 'Français', fr: 'Français', eng: 'Anglais', en: 'Anglais', ara: 'Arabe', ar: 'Arabe', spa: 'Espagnol', es: 'Espagnol', deu: 'Allemand', ger: 'Allemand', de: 'Allemand', ita: 'Italien', it: 'Italien', por: 'Portugais', pt: 'Portugais', tur: 'Turc', tr: 'Turc', ber: 'Amazigh', zgh: 'Amazigh', und: 'Langue non précisée' };
export function langName(code) { const c = String(code || '').toLowerCase(); return LANG[c] || (c ? c.toUpperCase() : 'Langue non précisée'); }
function chLabel(n) { n = parseInt(n, 10); return n === 1 ? 'mono' : n === 2 ? 'stéréo' : n === 6 ? '5.1' : n === 8 ? '7.1' : n + ' canaux'; }
