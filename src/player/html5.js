import Hls from 'hls.js/dist/hls.min.js';
import mpegts from 'mpegts.js/dist/mpegts.js';
import { diag, codecLabel } from './diag.js';
import { startBitrate, rememberBitrate, bufferSeconds, UPSWITCH_AFTER_MS, caps } from './uq.js';
import { langName } from './avplay.js';
// Moteur LG webOS (et navigateur pour les essais) : élément <video> HTML5.
// HLS : lecteur natif du téléviseur s'il le gère, sinon hls.js. Flux MPEG-TS bruts (direct Xtream) : mpegts.js.
// Un seul élément vidéo pour toute l'application (contrainte webOS).

export class Html5Engine {
  constructor(host, platform) {
    this.platform = platform;
    this.name = platform === 'webos' ? 'LG : webOS/HTML5' : 'Navigateur : HTML5';
    this.v = document.createElement('video'); this.v.className = 'video'; this.v.setAttribute('playsinline', ''); this.v.preload = 'auto';
    host.appendChild(this.v);
    this.ev = {}; this.hls = null; this.ts = null; this.native = false; this.sub = null; this.lastDecoded = 0;
    const v = this.v;
    v.addEventListener('waiting', () => this.emit('buffering', true));
    v.addEventListener('playing', () => { this.emit('buffering', false); if (!this.first) { this.first = true; this.emit('firstframe'); } });
    v.addEventListener('timeupdate', () => { this.emit('time', v.currentTime); this.readInfo(); });
    v.addEventListener('ended', () => this.emit('ended'));
    v.addEventListener('error', () => { if (!this.hls && !this.ts) this.emit('error', new Error(mediaErr(v.error))); });
    v.addEventListener('loadedmetadata', () => this.readInfo());
  }
  on(n, f) { this.ev[n] = f; }
  emit(n, a) { if (this.ev[n]) this.ev[n](a); }
  setRect(r) {
    const s = this.v.style;
    if (!r) { s.left = '0'; s.top = '0'; s.width = '100%'; s.height = '100%'; return; }
    const z = parseFloat(document.documentElement.style.zoom || 1) || 1; // la page est agrandie par zoom
    s.left = r.x / z + 'px'; s.top = r.y / z + 'px'; s.width = r.w / z + 'px'; s.height = r.h / z + 'px';
  }
  async open(src) {
    this.close(); this.first = false;
    const url = src.url, v = this.v, low = url.toLowerCase().split('?')[0];
    const isHls = /\.m3u8$/.test(low) || /\/hls\//.test(low) || src.hls;
    const isTs = /\.ts$/.test(low) || (src.live && !isHls && !/\.(mp4|mkv|webm|mov|m4v|avi)$/.test(low));
    const canNativeHls = !!(v.canPlayType('application/vnd.apple.mpegurl') || v.canPlayType('application/x-mpegURL'));
    if (isHls && (canNativeHls || !Hls.isSupported())) { this.native = true; v.src = url; }
    else if (isHls) this.openHls(url, src);
    else if (isTs && mpegts.getFeatureList().mseLivePlayback && !src.forceNative) this.openTs(url, src);
    else { this.native = true; v.src = url; }
    if (src.startAt && !src.live) { const go = () => { v.currentTime = src.startAt; v.removeEventListener('loadedmetadata', go); }; v.addEventListener('loadedmetadata', go); }
    try { await v.play(); } catch (e) { if (e && e.name === 'NotAllowedError') { v.muted = true; await v.play().catch(() => {}); } }
  }
  openHls(url, src) {
    const c = caps(); const sb = startBitrate();
    const hls = new Hls({
      maxBufferLength: src.live ? 10 : 30, backBufferLength: 10, liveSyncDurationCount: 3,
      capLevelToPlayerSize: false, startLevel: -1, abrEwmaDefaultEstimate: sb || 5e6,
      abrBandWidthUpFactor: 0.7, abrEwmaFastLive: 3, enableWorker: true, lowLatencyMode: false,
      fragLoadingMaxRetry: 4, manifestLoadingMaxRetry: 2, levelLoadingMaxRetry: 4,
    });
    this.hls = hls; this.upAllowedAt = Date.now() + UPSWITCH_AFTER_MS;
    hls.on(Hls.Events.MANIFEST_PARSED, (e, data) => {
      // Ultra Quality : la meilleure qualité que l'écran affiche vraiment (jamais au-delà, jamais sous le Full HD).
      const maxH = c ? c.maxH : 1080; let cap = -1;
      data.levels.forEach((l, i) => { if (!l.height || l.height <= maxH + 8) cap = i; });
      if (cap >= 0) hls.autoLevelCapping = cap;
    });
    hls.on(Hls.Events.FRAG_LOADED, () => { const bw = hls.bandwidthEstimate; if (bw > 0) { diag.measured = Math.round(bw); rememberBitrate(bw); } });
    hls.on(Hls.Events.LEVEL_SWITCHED, () => this.readInfo());
    hls.on(Hls.Events.SUBTITLE_TRACKS_UPDATED, () => this.emit('tracks'));
    hls.on(Hls.Events.AUDIO_TRACKS_UPDATED, () => this.emit('tracks'));
    hls.on(Hls.Events.ERROR, (e, d) => {
      if (!d.fatal) return;
      if (d.type === Hls.ErrorTypes.MEDIA_ERROR && !this.recovered) { this.recovered = true; hls.recoverMediaError(); return; }
      this.emit('error', new Error(d.type === Hls.ErrorTypes.NETWORK_ERROR ? 'Le flux ne répond pas.' : 'Format de flux non lu par ce téléviseur.'));
    });
    hls.loadSource(url); hls.attachMedia(this.v);
  }
  openTs(url, src) {
    const p = mpegts.createPlayer({ type: 'mpegts', isLive: true, url }, {
      enableWorker: true, lazyLoad: false, liveBufferLatencyChasing: true, liveBufferLatencyMaxLatency: bufferSeconds() + 4, liveBufferLatencyMinRemain: Math.max(1, bufferSeconds() - 1),
      enableStashBuffer: true, stashInitialSize: 384 * 1024, autoCleanupSourceBuffer: true,
      headers: src.ref ? { Referer: src.ref } : undefined,
    });
    this.ts = p;
    p.on(mpegts.Events.MEDIA_INFO, (mi) => {
      if (mi.width) diag.width = mi.width; if (mi.height) diag.height = mi.height;
      if (mi.fps) diag.fps = mi.fps; if (mi.videoCodec) diag.codec = codecLabel(mi.videoCodec);
      if (mi.videoDataRate) diag.bitrate = mi.videoDataRate * 1000;
    });
    p.on(mpegts.Events.STATISTICS_INFO, (s) => { if (s.speed > 0) { const bps = s.speed * 8 * 1024; diag.measured = Math.round(bps); rememberBitrate(bps); } if (s.droppedFrames != null) diag.dropped = s.droppedFrames; });
    p.on(mpegts.Events.ERROR, (type, detail) => {
      // Format non transmuxable (HEVC dans du TS, par exemple) : on confie le flux au lecteur natif du téléviseur.
      if (type === mpegts.ErrorTypes.MEDIA_ERROR && !src.forceNative) { this.close(); this.open(Object.assign({}, src, { forceNative: true })).catch((e) => this.emit('error', e)); return; }
      this.emit('error', new Error(type === mpegts.ErrorTypes.NETWORK_ERROR ? 'Le flux ne répond pas.' : 'Format de flux non lu par ce téléviseur (' + detail + ').'));
    });
    p.attachMediaElement(this.v); p.load();
  }
  readInfo() {
    const v = this.v;
    if (v.videoHeight) { diag.width = v.videoWidth; diag.height = v.videoHeight; }
    if (this.hls) {
      const l = this.hls.levels && this.hls.levels[this.hls.currentLevel];
      if (l) { if (l.bitrate) diag.bitrate = l.bitrate; if (l.videoCodec) diag.codec = codecLabel(l.videoCodec); if (l.frameRate) diag.fps = l.frameRate; diag.hdr = l.videoRange === 'PQ' ? 'HDR10' : l.videoRange === 'HLG' ? 'HLG' : null; }
    }
    let dropped = null;
    if (typeof v.getVideoPlaybackQuality === 'function') { const q = v.getVideoPlaybackQuality(); dropped = q.droppedVideoFrames; } else if (typeof v.webkitDroppedFrameCount === 'number') dropped = v.webkitDroppedFrameCount;
    if (dropped != null && !this.ts) diag.dropped = dropped;
    if (this.platform === 'webos') { diag.hardware = null; diag.decoder = diag.decoder || 'Non communiqué par webOS'; }
    else { diag.hardware = null; diag.decoder = 'Non communiqué par le navigateur'; }
  }
  play() { this.v.play().catch(() => {}); }
  pause() { this.v.pause(); }
  get paused() { return this.v.paused; }
  get position() { return this.v.currentTime || 0; }
  get duration() { const d = this.v.duration; return isFinite(d) ? d : 0; }
  seek(sec) { this.v.currentTime = Math.max(0, sec); return Promise.resolve(); }
  tracks() {
    const out = { audio: [], text: [] };
    if (this.hls) {
      this.hls.audioTracks.forEach((t, i) => out.audio.push({ id: i, label: t.name || langName(t.lang), active: this.hls.audioTrack === i }));
      this.hls.subtitleTracks.forEach((t, i) => out.text.push({ id: i, label: t.name || langName(t.lang), active: this.hls.subtitleTrack === i }));
      return out;
    }
    const at = this.v.audioTracks; if (at) for (let i = 0; i < at.length; i++) out.audio.push({ id: i, label: at[i].label || langName(at[i].language), active: at[i].enabled });
    const tt = this.v.textTracks; if (tt) for (let i = 0; i < tt.length; i++) if (tt[i].kind === 'subtitles' || tt[i].kind === 'captions') out.text.push({ id: i, label: tt[i].label || langName(tt[i].language), active: tt[i].mode === 'showing' });
    return out;
  }
  setAudio(id) { if (this.hls) this.hls.audioTrack = id; else if (this.v.audioTracks) for (let i = 0; i < this.v.audioTracks.length; i++) this.v.audioTracks[i].enabled = i === id; }
  setText(id) {
    if (this.hls) { this.hls.subtitleTrack = id == null ? -1 : id; this.hls.subtitleDisplay = id != null; return; }
    const tt = this.v.textTracks; if (tt) for (let i = 0; i < tt.length; i++) tt[i].mode = i === id ? 'showing' : 'disabled';
  }
  suspend() { this.v.pause(); }
  restore() { this.v.play().catch(() => {}); }
  close() {
    if (this.hls) { try { this.hls.destroy(); } catch (e) { /* déjà détruit */ } this.hls = null; }
    if (this.ts) { try { this.ts.pause(); this.ts.unload(); this.ts.detachMediaElement(); this.ts.destroy(); } catch (e) { /* déjà détruit */ } this.ts = null; }
    this.recovered = false; this.native = false;
    try { this.v.pause(); this.v.removeAttribute('src'); this.v.load(); } catch (e) { /* rien */ }
  }
  destroy() { this.close(); this.v.remove(); }
}
function mediaErr(e) {
  const c = e && e.code;
  return c === 2 ? 'Le flux ne répond pas.' : c === 3 ? 'Le téléviseur n’a pas pu décoder ce flux.' : c === 4 ? 'Format de flux non lu par ce téléviseur.' : 'Lecture impossible.';
}
