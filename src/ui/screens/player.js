import { el, clear, fmtDuration } from '../../core/util.js';
import { app, registerScreen } from '../app.js';
import { nav } from '../nav.js';
import { icon } from '../icons.js';
import { player } from '../../player/index.js';
import { diagLines } from '../../player/diag.js';
import { caps } from '../../player/uq.js';
import { prefs } from '../../core/storage.js';
import { toggleFav, isFav, saveResume } from '../../data/library.js';
import { LiveView, ChannelPanel, qualityPills } from '../live-overlay.js';
import { playVod, now, epLabel, stopPlayback } from '../playback.js';
// Lecture plein écran. Direct : bandeau, zapping, numéros, favoris, pistes. Films et séries :
// barre de lecture, avance/retour, reprise enregistrée, épisode suivant automatique.

function ctlButton(ic, label, onOk, big) {
  const b = el('div', { class: 'ctlb f' + (big ? ' big' : ''), html: icon(ic), title: label }); b.__ok = onOk; return b;
}
function txtButton(ic, label, onOk) {
  const b = el('div', { class: 'btn sm f', html: icon(ic) }); const t = el('span', { text: label }); b.appendChild(t); b.__t = t; b.__ok = onOk; return b;
}
function trackLabels() {
  const t = player.tracks(); const a = t.audio.find((x) => x.on) || t.audio[0]; const s = t.text.find((x) => x.on);
  return { audio: a ? a.label : 'Audio', subs: 'Sous-titres : ' + (s ? s.label : 'non') };
}
async function chooseTracks(kind) {
  const t = player.tracks(); const list = kind === 'audio' ? t.audio : t.text;
  if (!list.length) { app.toast(kind === 'audio' ? 'Une seule piste audio est disponible.' : 'Aucun sous-titre disponible pour ce contenu.'); return; }
  const opts = list.map((x) => ({ id: x.id, label: x.label, on: x.on }));
  if (kind === 'text') opts.unshift({ id: -1, label: 'Désactivés', on: !list.some((x) => x.on) });
  const v = await app.choose(kind === 'audio' ? 'Piste audio' : 'Sous-titres', opts);
  if (v == null) return;
  if (kind === 'audio') player.setAudio(v); else player.setText(v);
}

registerScreen('player', (p) => {
  const root = el('div', { class: 'screen see-through playing' });
  document.body.classList.add('transparent');
  player.setRect(null);
  const subs = el('div', { class: 'subs' }); root.appendChild(subs);
  const offs = [player.on('subtitle', (s) => { subs.textContent = s || ''; })];
  return p.kind === 'live' ? liveScreen(root, p, offs) : vodScreen(root, p, offs);
});

function liveScreen(root, p, offs) {
  const lv = new LiveView(root, p.src, p.list, p.index, { hints: [['▲ ▼', 'Changer de chaîne'], ['OK', 'Liste des chaînes'], ['◀', 'Menu']] });
  // Menu (Gauche) : favori, pistes, guide, diagnostic, au-dessus du bandeau.
  const ctl = el('div', { class: 'lvmenu glass off', 'data-zone': 'ctl' });
  const favB = txtButton('heart', 'Favori', () => { const on = toggleFav(p.src.id, lv.ch); app.toast(on ? 'Ajoutée aux favoris.' : 'Retirée des favoris.', 1500); drawMenu(); });
  const audB = txtButton('audio', 'Audio', () => chooseTracks('audio').then(drawMenu));
  const subB = txtButton('subs', 'Sous-titres', () => chooseTracks('text').then(drawMenu));
  [favB, audB, subB, txtButton('guide', 'Guide TV', () => app.go('guide', { src: p.src, channels: lv.list, index: lv.index })), txtButton('chart', 'Diagnostic', () => app.go('diag'))].forEach((b) => ctl.appendChild(b));
  root.appendChild(ctl);
  const drawMenu = () => { const f = isFav(p.src.id, lv.ch && lv.ch.k); favB.classList.toggle('on', f); favB.__t.textContent = f ? 'Retirer des favoris' : 'Ajouter aux favoris'; const t = trackLabels(); audB.__t.textContent = t.audio; subB.__t.textContent = t.subs; };
  let ctlOn = false, ctlT = 0;
  const showCtl = () => { ctlOn = true; ctl.classList.remove('off'); lv.drawBanner(true); drawMenu(); if (!ctl.contains(nav.cur)) nav.focus(favB); armCtl(); };
  const armCtl = () => { clearTimeout(ctlT); ctlT = setTimeout(hideCtl, 8000); };
  const hideCtl = () => { ctlOn = false; ctl.classList.add('off'); lv.hideBanner(); if (nav.cur) nav.cur.classList.remove('focused'); nav.cur = null; };
  const all = () => app.catalog(p.src).channelsOf('*');
  const openList = () => { if (ctlOn) hideCtl(); new ChannelPanel(lv, { title: p.title || 'Chaînes', sub: lv.list.length + ' chaînes' }); };
  lv.onChange = () => { if (ctlOn) drawMenu(); };
  return {
    el: root,
    enter() { player.setRect(null); document.body.classList.add('transparent'); lv.drawBanner(); },
    leave() { clearTimeout(ctlT); },
    destroy() { clearTimeout(ctlT); lv.destroy(); offs.forEach((f) => f()); document.body.classList.remove('transparent'); },
    key(a, k) {
      if (lv.panel) return lv.panel.key(a, k, all());
      if (ctlOn) {
        armCtl();
        if (a === 'BACK') { hideCtl(); return true; }
        if (a === 'UP' || a === 'DOWN') { hideCtl(); lv.zap(a === 'UP' ? 1 : -1); return true; }
        if (a === 'LEFT' && nav.cur === favB) { hideCtl(); return true; }
        return a === 'LEFT' || a === 'RIGHT' ? (nav.move(a), true) : a === 'OK' ? (nav.ok(), true) : false;
      }
      if (a === 'UP' || a === 'CH_UP') { lv.zap(1); return true; }
      if (a === 'DOWN' || a === 'CH_DOWN') { lv.zap(-1); return true; }
      if (a === 'OK') { if (!player.cur || !lv.msg.classList.contains('hidden')) { lv.retry(); lv.drawBanner(); return true; } openList(); return true; }
      if (a === 'LEFT' || a === 'MENU') { showCtl(); return true; }
      if (a === 'INFO' || a === 'RIGHT') { lv.drawBanner(); return true; }
      if (a === 'DIGIT') { lv.digit(k.digit, all()); return true; }
      if (a === 'GUIDE') { app.go('guide', { src: p.src, channels: lv.list, index: lv.index }); return true; }
      if (a === 'YELLOW') { favB.__ok(); return true; }
      if (a === 'STOP') { app.back(); return true; }
      return false;
    },
  };
}

function vodScreen(root, p, offs) {
  const { src, item } = p; let ep = p.episode || null;
  const spin = el('div', { class: 'spinner' }); root.appendChild(spin);
  const msg = el('div', { class: 'state hidden' }); root.appendChild(msg);
  const osd = el('div', { class: 'osd', 'data-zone': 'osd' }); root.appendChild(osd);
  osd.appendChild(el('div', { class: 'shade' })); osd.appendChild(el('div', { class: 'shade t' }));
  // Maquette validée « Film » : retour et titre en haut à gauche, qualité mesurée en haut à droite,
  // barre rouge avec curseur, boutons ronds à gauche, audio, sous-titres et épisodes à droite.
  const tl = el('div', { class: 'tl', html: icon('back') }); const ttl = el('div', { class: 'ttl' }); tl.appendChild(ttl); osd.appendChild(tl);
  const tr = el('div', { class: 'tr' }); osd.appendChild(tr);
  const bot = el('div', { class: 'bot' }); osd.appendChild(bot);
  const sub = el('div', { class: 'sub' }); bot.appendChild(sub);
  const prog = el('div', { class: 'prog' }); const tPos = el('span', { text: '0:00' }); const bar = el('div', { class: 'bar r' }); const fill = el('i'); const knob = el('span', { class: 'knob' }); bar.appendChild(fill); bar.appendChild(knob); const tDur = el('span', { text: '' });
  prog.appendChild(tPos); prog.appendChild(bar); prog.appendChild(tDur); bot.appendChild(prog);
  const row = el('div', { class: 'ctl' }); bot.appendChild(row);
  const playB = ctlButton('pause', 'Lecture / pause', () => { player.toggle(); drawPlay(); }, true);
  row.appendChild(ctlButton('rw', 'Reculer de 10 s', () => seekBy(-10)));
  row.appendChild(playB);
  row.appendChild(ctlButton('ff', 'Avancer de 30 s', () => seekBy(30)));
  row.appendChild(el('div', { class: 'sp' }));
  const audB = txtButton('audio', 'Audio', () => chooseTracks('audio').then(drawTracks));
  const subB = txtButton('subs', 'Sous-titres : non', () => chooseTracks('text').then(drawTracks));
  row.appendChild(audB); row.appendChild(subB);
  if (p.episodes) row.appendChild(txtButton('list', 'Épisodes', () => pickEpisode()));
  const drawTracks = () => { const t = trackLabels(); audB.__t.textContent = t.audio; subB.__t.textContent = t.subs; };
  const setPos = (t) => { const d = player.duration; tPos.textContent = fmtDuration(t); tDur.textContent = d ? fmtDuration(d) : ''; const w = d ? Math.max(0, Math.min(100, 100 * t / d)) + '%' : '0%'; fill.style.width = w; knob.style.left = w; };
  const diagBox = el('div', { class: 'diagbox hidden' }); root.appendChild(diagBox);
  const drawTitle = () => { ttl.textContent = item.name; sub.textContent = ep ? epLabel(ep) : ''; sub.classList.toggle('hidden', !ep); };
  const drawPlay = () => { playB.innerHTML = icon(player.paused ? 'play' : 'pause'); };
  async function pickEpisode() {
    const v = await app.choose('Épisodes', p.episodes.map((e) => ({ id: e.id, label: epLabel(e), on: ep && e.id === ep.id })));
    if (v == null || (ep && v === ep.id)) return;
    const nx = p.episodes.find((e) => e.id === v); if (!nx) return;
    save(); ep = nx; drawTitle(); playVod(src, item, { episode: ep }); spin.classList.remove('hidden');
  }
  drawTitle();
  let osdT = 0, saveT = 0, pending = 0, pendT = 0, lastSeek = 0;
  const showOsd = (focus) => { osd.classList.remove('off'); qualityPills(tr, false); drawTracks(); clearTimeout(osdT); osdT = setTimeout(() => { if (!player.paused) { osd.classList.add('off'); } }, 5000); if (focus && !osd.contains(nav.cur)) nav.focus(playB); };
  const k = () => now.item && now.item.k;
  // Avance et retour cumulés : plusieurs appuis rapides font un seul saut.
  function seekBy(sec) {
    pending += sec; lastSeek = Date.now(); clearTimeout(pendT); showOsd();
    const target = Math.max(0, Math.min((player.duration || 0) - 2, player.position + pending));
    setPos(target);
    pendT = setTimeout(() => { player.seek(target); pending = 0; }, 450);
  }
  function save() { if (k() && player.duration > 0) saveResume(src.id, k(), player.position, player.duration, { title: ttl.textContent + (ep ? ' · ' + epLabel(ep) : ''), poster: item.poster, ref: { item: { id: item.id, name: item.name, poster: item.poster, ext: item.ext, url: item.url }, ep, kind: ep ? 'series' : 'movie' } }); }
  function nextEpisode() {
    if (!p.episodes || !ep) return false;
    const i = p.episodes.findIndex((e) => e.id === ep.id); const nx = p.episodes[i + 1]; if (!nx) { app.toast('Dernier épisode disponible.'); return false; }
    save(); ep = nx; drawTitle(); playVod(src, item, { episode: ep }); spin.classList.remove('hidden'); return true;
  }
  offs.push(
    player.on('firstframe', () => { spin.classList.add('hidden'); msg.classList.add('hidden'); drawPlay(); qualityPills(tr, false); drawTracks(); }),
    player.on('buffering', (b) => spin.classList.toggle('hidden', !b)),
    player.on('time', (t) => { if (!pending) setPos(t); }),
    player.on('ended', () => { saveResume(src.id, k(), 0, 0); if (!nextEpisode()) app.back(); }),
    player.on('error', (e) => { spin.classList.add('hidden'); msg.textContent = ((e && e.message) || 'Lecture impossible.') + '\nAppuyez sur Retour pour revenir à la fiche.'; msg.style.whiteSpace = 'pre-line'; msg.classList.remove('hidden'); }),
    player.on('state', drawPlay),
  );
  const diagT = setInterval(() => {
    const on = prefs.get('diagOverlay', false);
    diagBox.classList.toggle('hidden', !on); if (!on) return;
    clear(diagBox); diagLines(caps()).forEach(([a, b]) => { const r = el('div'); r.appendChild(el('b', { text: a + ' : ' })); r.appendChild(document.createTextNode(b)); diagBox.appendChild(r); });
  }, 1000);
  saveT = setInterval(save, 10000);
  return {
    el: root,
    enter() { player.setRect(null); document.body.classList.add('transparent'); showOsd(true); },
    leave() { save(); },
    destroy() { save(); clearInterval(saveT); clearInterval(diagT); clearTimeout(osdT); clearTimeout(pendT); offs.forEach((f) => f()); document.body.classList.remove('transparent'); stopPlayback(); },
    key(a) {
      const vis = !osd.classList.contains('off');
      if (a === 'PLAYPAUSE' || a === 'PLAY' || a === 'PAUSE') { if (a === 'PLAY' && !player.paused) return true; if (a === 'PAUSE' && player.paused) return true; player.toggle(); drawPlay(); showOsd(); return true; }
      if (a === 'FF') { seekBy(30); return true; }
      if (a === 'RW') { seekBy(-10); return true; }
      if (a === 'STOP') { app.back(); return true; }
      if (!vis) { if (a === 'LEFT') { seekBy(-10); return true; } if (a === 'RIGHT') { seekBy(30); return true; } if (a === 'BACK') return false; showOsd(true); return true; }
      // Appuis rapprochés sur gauche/droite : on continue d'avancer ou de reculer au lieu de changer de bouton.
      if ((a === 'LEFT' || a === 'RIGHT') && Date.now() - lastSeek < 1500) { seekBy(a === 'LEFT' ? -10 : 30); return true; }
      showOsd();
      if (a === 'BACK') { osd.classList.add('off'); return true; }
      return false;
    },
  };
}
