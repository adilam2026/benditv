import { prefs } from '../core/storage.js';
import { APP_VERSION, BUILD, PORTAL_ENABLED } from '../core/config.js';
import { PLATFORM } from '../platform/index.js';
import { pullConfig, ack } from './portal.js';
import { listSources, addSource, updateSource, removeSource, getSource } from './sources.js';
import { clearPin } from '../core/security.js';
import { applyRemote } from './license.js';
import { setReceiverFavs } from './library.js';
// Configuration à distance (portail tvplayerone.laplateforme.ma) : lue au démarrage puis toutes les
// 15 minutes. Seuls des éléments prédéfinis sont appliqués (playlists, réglages connus, remise à zéro
// du PIN, licence) : aucun code n'est jamais téléchargé.

const KNOWN_SETTINGS = { mode: ['simple', 'advanced', 'receiver'], diagOverlay: [true, false], autoResume: [true, false], clock24: [true, false] };

/** Description de l'appareil envoyée au portail (aucune adresse de flux, aucun identifiant de playlist). */
export function platformInfo(info, caps) {
  info = info || {}; caps = caps || {};
  return {
    platform: PLATFORM === 'tizen' ? 'samsung' : PLATFORM === 'webos' ? 'lg' : 'web',
    variant: __LICENSED__ ? 'direct' : 'store',
    model: info.model || '', osVersion: info.osVersion || '', build: BUILD, appVersion: APP_VERSION,
    video: {
      display: info.uhd ? '4K UHD' : 'Full HD',
      maxQuality: caps.maxH >= 2160 ? '4K' : 'Full HD',
      hdr: info.hdr ? (info.hdrTypes || []).join(', ') || 'oui' : 'non',
      hwDecoders: Object.keys(info.codecs || {}).filter((c) => info.codecs[c]).join(', '),
    },
  };
}

/** Applique une configuration reçue. Renvoie { changed, message }. */
export async function applyConfig(cfg) {
  let changed = false; const notes = [];
  if (Array.isArray(cfg.sources)) {
    for (const s of cfg.sources) {
      try {
        const id = s.id ? 'p' + String(s.id).replace(/[^\w-]/g, '').slice(0, 24) : null;
        if (s.op === 'remove' && id && getSource(id)) { removeSource(id); changed = true; notes.push('playlist retirée'); }
        else if (s.op === 'update' && id && getSource(id)) { const patch = {}; if (typeof s.name === 'string') patch.name = s.name.slice(0, 60); updateSource(id, patch); changed = true; }
        else if ((s.op === 'add' || !s.op) && s.type && id) { if (!getSource(id)) { await addSource(s, { id, origin: 'portal', activate: !listSources().length }); changed = true; notes.push('playlist ajoutée'); } }
      } catch (e) { notes.push('playlist refusée : ' + (e.message || 'erreur')); }
    }
  }
  if (cfg.settings && typeof cfg.settings === 'object') {
    Object.keys(cfg.settings).forEach((k) => { const allowed = KNOWN_SETTINGS[k]; if (allowed && allowed.indexOf(cfg.settings[k]) >= 0) { prefs.set(k, cfg.settings[k]); changed = true; } });
    const r = cfg.settings.receiver;
    if (r && typeof r === 'object') {
      if (typeof r.protect === 'boolean') { prefs.set('recvProtect', r.protect); changed = true; }
      const act = prefs.get('activeSource', null);
      if (Array.isArray(r.favorites) && act) { setReceiverFavs(act, r.favorites.filter((k) => typeof k === 'string').slice(0, 500)); changed = true; }
    }
  }
  if (cfg.pinReset === true) { clearPin(); changed = true; notes.push('PIN réinitialisé'); }
  if (__LICENSED__) applyRemote(cfg);
  return { changed, message: notes.join(', ') };
}

let timer = 0;
/** Lecture au démarrage puis toutes les 15 minutes ; onChange() est appelé si l'appareil a changé. */
export function startRemoteSync(getInfo, onChange) {
  if (!PORTAL_ENABLED) return;
  const run = async (force) => {
    try {
      const cfg = await pullConfig(getInfo(), { force }); if (!cfg) return;
      const r = await applyConfig(cfg);
      if (cfg.version != null) await ack(getInfo(), cfg.version, 'applied', r.message);
      prefs.set('remoteAt', Date.now());
      if (r.changed && onChange) onChange(r);
    } catch (e) { /* portail injoignable : nouvel essai au prochain passage */ }
  };
  run(false); clearInterval(timer); timer = setInterval(() => run(false), 15 * 60e3);
  return run;
}
