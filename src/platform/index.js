// Couche propre à chaque constructeur : détection, touches de la télécommande, informations sur le téléviseur.
// Samsung Tizen (window.tizen / webapis), LG webOS (PalmSystem / webOS), navigateur (tests et captures).

const w = typeof window !== 'undefined' ? window : {};
export const PLATFORM = w.tizen ? 'tizen' : (w.PalmSystem || w.webOS || /Web0S|webOS/i.test(navigator.userAgent)) ? 'webos' : 'browser';
export const PLATFORM_LABEL = { tizen: 'Samsung (Tizen)', webos: 'LG (webOS)', browser: 'Navigateur (essai)' }[PLATFORM];

// Codes de touches normalisés en actions.
const COMMON = { 37: 'LEFT', 38: 'UP', 39: 'RIGHT', 40: 'DOWN', 13: 'OK', 415: 'PLAY', 19: 'PAUSE', 413: 'STOP', 417: 'FF', 412: 'RW', 403: 'RED', 404: 'GREEN', 405: 'YELLOW', 406: 'BLUE', 457: 'INFO', 458: 'GUIDE' };
const PER = {
  tizen: { 10009: 'BACK', 10252: 'PLAYPAUSE', 427: 'CH_UP', 428: 'CH_DOWN', 10182: 'EXIT', 10073: 'CH_LIST', 10221: 'CAPTION', 10225: 'SEARCH' },
  webos: { 461: 'BACK', 33: 'CH_UP', 34: 'CH_DOWN', 1536: 'BACK' },
  browser: { 8: 'BACK', 27: 'BACK', 33: 'CH_UP', 34: 'CH_DOWN', 32: 'PLAYPAUSE', 112: 'RED', 113: 'GREEN', 114: 'YELLOW', 115: 'BLUE', 73: 'INFO', 71: 'GUIDE' },
};
export function keyAction(e) {
  const c = e.keyCode || e.which;
  if (c >= 48 && c <= 57) return { action: 'DIGIT', digit: c - 48 };
  if (c >= 96 && c <= 105) return { action: 'DIGIT', digit: c - 96 };
  const a = PER[PLATFORM][c] || COMMON[c];
  if (!a && e.key === 'Escape') return { action: 'BACK' };
  return a ? { action: a } : null;
}

/** Inscrit les touches facultatives (Samsung : seules les flèches, OK et Retour sont reçues sans inscription). */
export function registerKeys() {
  if (PLATFORM !== 'tizen') return;
  const keys = ['MediaPlayPause', 'MediaPlay', 'MediaPause', 'MediaStop', 'MediaFastForward', 'MediaRewind', 'ChannelUp', 'ChannelDown', 'ColorF0Red', 'ColorF1Green', 'ColorF2Yellow', 'ColorF3Blue', 'Info', 'Guide', 'ChannelList', '0', '1', '2', '3', '4', '5', '6', '7', '8', '9'];
  try {
    const supported = w.tizen.tvinputdevice.getSupportedKeys().map((k) => k.name);
    const list = keys.filter((k) => supported.indexOf(k) >= 0);
    if (w.tizen.tvinputdevice.registerKeyBatch) w.tizen.tvinputdevice.registerKeyBatch(list); else list.forEach((k) => w.tizen.tvinputdevice.registerKey(k));
  } catch (e) { /* touches facultatives indisponibles */ }
}

/** Quitte l'application (Samsung : obligatoire depuis l'accueil après confirmation ; LG : retour au lanceur). */
export function exitApp() {
  try {
    if (PLATFORM === 'tizen') return w.tizen.application.getCurrentApplication().exit();
    if (PLATFORM === 'webos') { if (w.webOS && w.webOS.platformBack) return w.webOS.platformBack(); if (w.PalmSystem && w.PalmSystem.platformBack) return w.PalmSystem.platformBack(); return w.close(); }
  } catch (e) { /* sortie impossible */ }
  if (w.__onExit) w.__onExit();
}

/** Informations sur le téléviseur, pour le diagnostic, le portail et l'adaptation Ultra Quality. */
export function deviceInfo() {
  const info = { platform: PLATFORM, model: '', osVersion: '', firmware: '', year: 0, panelWidth: 0, panelHeight: 0, uhd: false, hdr: false, hdrTypes: [], memoryMb: 0, codecs: {} };
  try {
    if (PLATFORM === 'tizen') {
      const pi = w.webapis && w.webapis.productinfo;
      if (pi) {
        info.model = (pi.getRealModel && pi.getRealModel()) || pi.getModel();
        info.firmware = pi.getFirmware ? pi.getFirmware() : '';
        info.uhd = !!(pi.isUdPanelSupported && pi.isUdPanelSupported());
        info.year = parseInt(pi.getSmartTVServerVersion ? 0 : 0, 10) || modelYearSamsung(pi.getModelCode ? pi.getModelCode() : '');
      }
      try { info.osVersion = 'Tizen ' + w.tizen.systeminfo.getCapability('http://tizen.org/feature/platform.version'); } catch (e) { /* inconnu */ }
      try { info.hdr = !!(w.webapis.avinfo && w.webapis.avinfo.isHdrTvSupport()); if (info.hdr) info.hdrTypes = ['HDR10', 'HLG']; } catch (e) { /* inconnu */ }
      try { info.memoryMb = Math.round(w.tizen.systeminfo.getTotalMemory() / 1048576); } catch (e) { /* inconnu */ }
      info.panelWidth = info.uhd ? 3840 : 1920; info.panelHeight = info.uhd ? 2160 : 1080;
    } else if (PLATFORM === 'webos') {
      let d = {};
      try { d = JSON.parse(w.PalmSystem.deviceInfo || '{}'); } catch (e) { /* inconnu */ }
      info.model = d.modelName || d.modelNameAscii || '';
      info.osVersion = 'webOS ' + (d.platformVersion || d.platformVersionMajor || '');
      info.firmware = d.version || '';
      info.panelWidth = d.screenWidth || 1920; info.panelHeight = d.screenHeight || 1080;
      info.uhd = !!(d.uhd || info.panelWidth >= 3840);
      if (!info.panelWidth || info.panelWidth < 3840) { if (info.uhd) { info.panelWidth = 3840; info.panelHeight = 2160; } }
      info.year = webosYear(parseInt(d.platformVersionMajor || String(d.platformVersion || '').split('.')[0], 10));
    } else {
      info.model = 'Navigateur'; info.osVersion = navigator.userAgent.replace(/^.*(Chrome\/[\d.]+).*$/, '$1');
      info.panelWidth = Math.round(screen.width * (w.devicePixelRatio || 1)); info.panelHeight = Math.round(screen.height * (w.devicePixelRatio || 1));
      info.uhd = info.panelHeight >= 2000;
      info.memoryMb = (navigator.deviceMemory || 0) * 1024;
    }
  } catch (e) { /* informations partielles */ }
  info.codecs = probeCodecs();
  return info;
}
function modelYearSamsung(code) { const m = /^(\d{2})_/.exec(code || ''); return m ? 2000 + parseInt(m[1], 10) : 0; }
function webosYear(major) {
  // Correspondance publique des versions webOS TV : 4 → 2018-2019, 5 → 2020, 6 → 2021, 22 → 2022, 23 → 2023, 24 → 2024, 25 → 2025.
  if (!major) return 0; if (major >= 22) return 2000 + major; return { 4: 2018, 5: 2020, 6: 2021, 3: 2016 }[major] || 0;
}
/** Codecs annoncés par le moteur (indicatif : seule la lecture réelle fait foi). */
export function probeCodecs() {
  const MS = w.MediaSource || w.WebKitMediaSource;
  const v = document.createElement('video');
  const t = (mime) => { try { return !!((MS && MS.isTypeSupported && MS.isTypeSupported(mime)) || v.canPlayType(mime)); } catch (e) { return false; } };
  return {
    h264: t('video/mp4; codecs="avc1.640028"'),
    hevc: t('video/mp4; codecs="hvc1.1.6.L150.B0"') || t('video/mp4; codecs="hev1.1.6.L150.B0"'),
    vp9: t('video/webm; codecs="vp9"') || t('video/mp4; codecs="vp09.00.10.08"'),
    av1: t('video/mp4; codecs="av01.0.08M.08"'),
    hls: !!v.canPlayType('application/vnd.apple.mpegurl') || !!v.canPlayType('application/x-mpegURL'),
    mse: !!MS,
  };
}
/** Pause/reprise quand l'application passe en arrière-plan (veille, touche Accueil, autre source HDMI). */
export function onVisibility(fn) {
  document.addEventListener('visibilitychange', () => fn(!document.hidden));
  if (PLATFORM === 'webos') document.addEventListener('webOSRelaunch', () => fn(true));
}
/** Samsung : pas d'économiseur d'écran pendant la vidéo (exigence de certification). */
export function screenSaver(on) {
  if (PLATFORM !== 'tizen') return;
  try { const ac = w.webapis && w.webapis.appcommon; if (ac) ac.setScreenSaver(on ? ac.AppCommonScreenSaverState.SCREEN_SAVER_ON : ac.AppCommonScreenSaverState.SCREEN_SAVER_OFF); } catch (e) { /* ancien modèle */ }
}
/** Curseur de la Magic Remote LG : visible ou non. */
export function onPointer(fn) { document.addEventListener('cursorStateChange', (e) => fn(!!(e.detail && e.detail.visibility))); }
