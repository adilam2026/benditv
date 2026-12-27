import { PLATFORM, screenSaver } from '../platform/index.js';
import { AvplayEngine } from './avplay.js';
import { Html5Engine } from './html5.js';
import { diag } from './diag.js';
import { noteStall, RETRY_DELAYS } from './uq.js';
import { perfNow } from '../core/util.js';
// Lecteur unique de l'application : une seule connexion au fournisseur à la fois (l'aperçu de la liste
// et le plein écran partagent le même flux), reconnexion automatique du direct, mesures de zapping.

class Player {
  constructor() { this.engine = null; this.cur = null; this.listeners = {}; this.seq = 0; this.retries = 0; this.metrics = []; }
  init(host) {
    if (this.engine) return;
    this.host = host;
    this.engine = PLATFORM === 'tizen' && window.webapis && window.webapis.avplay ? new AvplayEngine(host) : new Html5Engine(host, PLATFORM);
    const e = this.engine;
    e.on('firstframe', () => {
      diag.firstFrame = true; this.retries = 0;
      if (this.t0) { diag.zapMs = Math.round(perfNow() - this.t0); this.metrics.push({ kind: this.cur && this.cur.live ? 'zap' : 'vod', ms: diag.zapMs }); this.t0 = 0; }
      screenSaver(false);
      this.emit('firstframe');
    });
    e.on('buffering', (b) => { if (b) { if (diag.firstFrame) { diag.stallBegin(); noteStall(); } } else diag.stallEnd(); this.emit('buffering', b); });
    e.on('time', (t) => this.emit('time', t));
    e.on('ended', () => { screenSaver(true); this.emit('ended'); });
    e.on('tracks', () => this.emit('tracks'));
    e.on('subtitle', (s) => this.emit('subtitle', s));
    e.on('error', (err) => this.fail(err));
  }
  on(n, f) { (this.listeners[n] = this.listeners[n] || []).push(f); return () => { this.listeners[n] = this.listeners[n].filter((x) => x !== f); }; }
  emit(n, a) { (this.listeners[n] || []).forEach((f) => { try { f(a); } catch (e) { /* écouteur fautif */ } }); }
  /** src : { key, title, url, live, ua, ref, startAt, resolve: async () => url } */
  async play(src) {
    const id = ++this.seq; this.cur = src; this.retries = 0; this.t0 = perfNow();
    diag.reset(this.engine.name, src.title);
    this.emit('opening', src);
    try {
      const url = src.resolve ? await src.resolve() : src.url;
      src._url = url;
      if (id !== this.seq) return; // un autre zapping est passé entre-temps
      if (/^(udp|rtp|rtsp|rtmp):/i.test(url || '')) { this.emit('error', new Error('Ce type de lien (' + url.split(':')[0].toUpperCase() + ') n’est pas lisible sur ce téléviseur.')); return; }
      await this.engine.open(Object.assign({}, src, { url }));
    } catch (e) { if (id === this.seq) this.fail(e); }
  }
  fail(err) {
    const src = this.cur; if (!src) return;
    // Direct : reconnexion progressive (0,8 / 1,6 / 2,4 / 3,2 s) avant d'afficher une erreur.
    if (src.live && this.retries < RETRY_DELAYS.length) {
      const id = this.seq; const delay = RETRY_DELAYS[this.retries++];
      if (diag.firstFrame) diag.stallBegin();
      this.emit('reconnecting', { attempt: this.retries, delay });
      setTimeout(() => { if (id !== this.seq) return; const keep = this.retries; this.engine.open(Object.assign({}, src, { url: src._url || src.url })).then(() => { this.retries = keep; }, (e) => { this.retries = keep; this.fail(e); }); }, delay);
      return;
    }
    screenSaver(true);
    this.emit('error', err);
  }
  stop() { screenSaver(true); this.seq++; this.cur = null; if (this.engine) this.engine.close(); this.emit('stopped'); }
  setRect(r) { if (this.engine) this.engine.setRect(r); }
  get position() { return this.engine ? this.engine.position : 0; }
  get duration() { return this.engine ? this.engine.duration : 0; }
  get paused() { return this.engine ? this.engine.paused : true; }
  toggle() { if (!this.engine) return; if (this.engine.paused) this.engine.play(); else this.engine.pause(); this.emit('state'); }
  seek(s) { return this.engine.seek(s); }
  tracks() { return this.engine ? this.engine.tracks() : { audio: [], text: [] }; }
  setAudio(i) { this.engine.setAudio(i); }
  setText(i) { this.engine.setText(i); }
  suspend() { if (this.engine) this.engine.suspend(); }
  restore() { if (this.engine) this.engine.restore(); }
}
export const player = new Player();
