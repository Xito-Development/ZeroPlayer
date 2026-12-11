/* ZeroPlayer Studio · paneles: barra superior, transporte, herramientas, biblioteca, texto, transiciones, efectos, ritmo, mezcla e inspector */
import {$, $$, el, clamp, fmtTime, fmtBytes, gainToDb, dbToGain, isMobile, debounce, downloadBlob, safeName, uid, reportError} from './util.js';
import * as P from './project.js';
import * as media from './media.js';
import * as analysis from './analysis.js';
import {TRANSITIONS, PRESETS, TEXT_ANIMS} from './render.js';
import {t} from './i18n.js';
import {ICONS, icon, iconBtn, slider, select, toggle, color, segmented, section, toast, menu, confirm} from './ui.js';
import * as dialogs from './dialogs.js';
import * as exporter from './export.js';
import * as tel from './telemetry.js';
import * as yt from './yt.js';
import {STATUS_TEXT} from './sync.js';

const TRANS_NAMES = () => ({none: t('Ninguna'), fade: t('Fundido'), cross: t('Fundido cruzado'), black: t('A negro'), white: t('A blanco'), slideL: t('Deslizar ←'), slideR: t('Deslizar →'), slideU: t('Deslizar ↑'), slideD: t('Deslizar ↓'), zoom: t('Zoom'), zoomOut: t('Rebote'), wipe: t('Barrido'), circle: t('Círculo'), blur: t('Desenfoque'), spin: t('Giro'), glitch: t('Glitch'), flash: t('Destello')});
const PRESET_NAMES = () => ({none: t('Original'), cinema: t('Cine'), vintage: t('Vintage'), bw: t('Blanco y negro'), cool: t('Frío'), warm: t('Cálido'), vivid: t('Vivo'), fade: t('Suave'), noir: t('Noir'), fire: t('Fuego'), dream: t('Sueño')});
const ANIM_NAMES = () => ({none: t('Sin animación'), fade: t('Aparecer'), pop: t('Pop'), slide: t('Deslizar'), type: t('Máquina de escribir'), zoom: t('Zoom'), blur: t('Enfocar'), bounce: t('Rebote'), glow: t('Brillo')});

const pct = v => Math.round(v * 100) + '%';
const sgn = v => (v > 0 ? '+' : '') + Math.round(v * 100) + '%';
const dB = v => (v > 0 ? '+' : '') + (Math.round(v * 10) / 10) + ' dB';
const sec = v => (Math.round(v * 100) / 100) + ' s';
const hz = v => v <= 0 ? t('Apagado') : v >= 1000 ? (v / 1000).toFixed(1) + ' kHz' : Math.round(v) + ' Hz';

/* ================= estructura fija ================= */
export function buildChrome(app) {
  const setIcon = (id, name) => { const n = $(id); if (n) n.innerHTML = ICONS[name]; };
  setIcon('#btnUndo', 'undo'); setIcon('#btnRedo', 'redo'); setIcon('#btnSettings', 'gear'); setIcon('#btnHelp', 'keyboard');
  setIcon('#metroIc', 'metro'); setIcon('#shareIc', 'cloud'); setIcon('#exportIc', 'export');
  setIcon('#btnStart', 'start'); setIcon('#btnPrevBeat', 'prev'); setIcon('#btnNextBeat', 'next'); setIcon('#btnLoop', 'loop');
  setIcon('#btnPlay', 'play'); setIcon('#btnSnap', 'camera'); setIcon('#btnFull', 'full');

  $('#btnHome').onclick = () => app.goHome();
  $('#projName').addEventListener('change', e => { const v = e.target.value.trim(); if (v && app.project) { app.project.name = v; app.commit(t('Renombrar')); } });
  $('#projName').addEventListener('keydown', e => { if (e.key === 'Enter') e.target.blur(); });
  $('#btnUndo').onclick = () => app.undo(); $('#btnRedo').onclick = () => app.redo();
  $('#btnSettings').onclick = () => dialogs.settings(app);
  $('#btnHelp').onclick = () => dialogs.shortcuts(app);
  $('#btnShare').onclick = () => dialogs.share(app);
  $('#btnExport').onclick = () => dialogs.exportDialog(app);
  const metro = $('#btnMetro');
  metro.onclick = () => { const m = app.project.settings.metronome; m.on = !m.on; app.commit(t('Metrónomo')); tel.crumb('metronomo'); };
  metro.oncontextmenu = e => { e.preventDefault(); app.setSide('beat'); openSide(app, true); };
  let lp; metro.addEventListener('pointerdown', () => { lp = setTimeout(() => { app.setSide('beat'); openSide(app, true); }, 550); });
  metro.addEventListener('pointerup', () => clearTimeout(lp)); metro.addEventListener('pointerleave', () => clearTimeout(lp));

  $('#btnPlay').onclick = () => app.toggle();
  $('#btnStart').onclick = () => app.seek(app.project.loop.on ? app.project.loop.a : 0);
  $('#btnPrevBeat').onclick = () => app.seek(app.prevBeat());
  $('#btnNextBeat').onclick = () => app.seek(app.nextBeat());
  $('#btnLoop').onclick = () => app.toggleLoop();
  setIcon('#btnHistory', 'history');
  $('#btnHistory').onclick = () => dialogs.versions(app);
  setIcon('#btnBig', 'grid');
  $('#btnBig').onclick = () => app.toggleBigPreview();
  $('#btnYtHide').onclick = () => { app.prefs.ytHidden = !app.prefs.ytHidden; app.savePrefs(); refresh(app); app.previewDirty = true; toast(app.prefs.ytHidden ? t('Vídeos de YouTube ocultos (se sigue oyendo el sonido)') : t('Vídeos de YouTube visibles'), 'info', 1600); };
  $('#btnA').onclick = () => app.setLoopA();
  $('#btnB').onclick = () => app.setLoopB();
  $('#abInfo').onclick = () => { app.project.loop.on = false; app.commit(t('Quitar tramo A-B')); };
  $('#btnSnap').onclick = async () => { try { const r = await exporter.snapshot(app.project, app.comp, app.playhead, 1080); downloadBlob(r.blob, safeName(app.project.name) + ' ' + fmtTime(app.playhead, 0).replace(':', '-') + '.png'); } catch (e) { reportError(e, 'snapshot'); toast(e.message, 'error'); } };
  $('#btnFull').onclick = () => { const w = $('#previewWrap'); if (document.fullscreenElement) document.exitFullscreen(); else (w.requestFullscreen || w.webkitRequestFullscreen)?.call(w); };
  $('#previewWrap').addEventListener('click', e => { if (e.target.id === 'preview') app.toggle(); });
  $('#emptyAdd').onclick = () => app.pickFiles({atPlayhead: true});

  // Herramientas de la línea de tiempo
  const tools = $('#tlTools');
  const zoomOut = iconBtn('zoomOut', t('Alejar (-)'), () => app.timeline.zoom(0.75));
  const zoomIn = iconBtn('zoomIn', t('Acercar (+)'), () => app.timeline.zoom(1.33));
  const zr = el('input.zoom-range', {type: 'range', min: 0, max: 100, step: 1, 'aria-label': t('Zoom'), oninput: () => { const v = +zr.value; const pps = 2 * Math.pow(600, v / 100); app.timeline.zoom(pps / app.timeline.pps); }});
  app.on('zoom', pps => { zr.value = Math.round(100 * Math.log(pps / 2) / Math.log(600)); });
  const snapB = iconBtn('magnet', t('Imán (N)'), () => { app.project.settings.snap = !app.project.settings.snap; app.commit(t('Imán')); });
  snapB.id = 'btnMagnet';
  const ripB = iconBtn('link', t('Pista magnética: al recortar o borrar, lo de detrás se acerca y no quedan huecos'), () => { const s0 = app.project.settings; s0.ripple = !s0.ripple; app.commit(t('Pista magnética')); toast(s0.ripple ? t('Pista magnética activada') : t('Pista magnética desactivada'), 'info', 1300); });
  ripB.id = 'btnRipple';
  tools.append(
    el('div.tl-group', {}, iconBtn('split', t('Dividir (S)'), () => app.splitAtPlayhead()), iconBtn('copy', t('Duplicar (Ctrl+D)'), () => app.duplicateSel()), iconBtn('trash', t('Eliminar (Supr)'), () => app.deleteSel())),
    el('div.tl-group', {}, snapB, ripB, iconBtn('marker', t('Marcador (M)'), () => app.addMarker()), iconBtn('text', t('Añadir texto'), () => app.addText()), iconBtn('mic', t('Grabar voz'), () => dialogs.record(app))),
    el('div.tl-spacer'),
    el('div.tl-group.zoom', {}, zoomOut, zr, zoomIn, iconBtn('fit', t('Ajustar (Z)'), () => app.timeline.fit())),
    el('div.tl-group', {}, el('button.btn.small.ghost', {type: 'button', onclick: () => app.pickFiles({atPlayhead: true}), html: ICONS.plus + '<span>' + t('Importar') + '</span>'})),
  );

  // Pestañas del panel lateral y las de móvil
  const tabs = [['media', t('Medios'), 'media'], ['yt', 'YouTube', 'youtube'], ['text', t('Texto'), 'text'], ['trans', t('Transiciones'), 'trans'], ['fx', t('Efectos'), 'fx'], ['beat', t('Ritmo'), 'beat'], ['mix', t('Mezcla'), 'mixer']];
  const st = $('#sideTabs'); st.innerHTML = '';
  for (const [id, name, ic] of tabs) st.append(el('button.side-tab', {type: 'button', role: 'tab', dataset: {tab: id}, title: name, onclick: () => app.setSide(id)}, icon(ic), el('span', {}, name)));
  const mt = $('#mobileTabs'); mt.innerHTML = '';
  for (const [id, name, ic] of [...tabs.filter(x => x[0] !== 'trans' && x[0] !== 'mix'), ['clip', t('Editar'), 'gear']]) {
    mt.append(el('button', {type: 'button', dataset: {tab: id}, onclick: () => {
      if (id === 'clip') { const open = $('#inspector').classList.contains('open'); closeSheets(); if (!open) openInspector(app, true); return; }
      const same = app.sideTab === id && $('#side').classList.contains('open');
      closeSheets(); if (!same) { app.setSide(id); openSide(app, true); }
    }}, icon(ic), el('span', {}, name)));
  }

  // Arrastrar archivos encima del editor
  let dragN = 0; const app$ = $('#app');
  app$.addEventListener('dragenter', e => { if ([...e.dataTransfer.types].includes('Files')) { dragN++; app$.classList.add('dragging'); } });
  app$.addEventListener('dragleave', () => { dragN = Math.max(0, dragN - 1); if (!dragN) app$.classList.remove('dragging'); });
  app$.addEventListener('dragover', e => { if ([...e.dataTransfer.types].includes('Files')) e.preventDefault(); });
  app$.addEventListener('drop', e => {
    dragN = 0; app$.classList.remove('dragging');
    if (e.defaultPrevented) return;
    if (e.dataTransfer.files?.length) { e.preventDefault(); app.importFiles([...e.dataTransfer.files], {atPlayhead: true}); }
  });
  // Pegar archivos (Ctrl+V con una imagen copiada)
  addEventListener('paste', e => { if (!app.project || $('#app').hidden) return; const f = [...(e.clipboardData?.files || [])]; if (f.length) { e.preventDefault(); app.importFiles(f, {atPlayhead: true}); } });

  app.on('select', () => { if (isMobile() && app.sel.size && $('#inspector').classList.contains('open')) refreshInspector(app); });
  app.on('analysis-progress', (id, u) => { const n = $(`[data-prog="${id}"]`); if (n) n.style.width = Math.round(u * 100) + '%'; });
}

export function syncBadge(app, st) {
  const b = $('#btnShare'); if (!b) return;
  b.dataset.s = st; b.title = STATUS_TEXT()[st] || '';
  const l = $('#cloudLbl'); if (l) l.textContent = st === 'off' ? t('Nube') : st === 'uploading' || st === 'downloading' ? Math.round(app.sync.progress * 100) + '%' : app.sync.code ? app.sync.code.replace(/^(.{3})/, '$1-') : t('Nube');
}

export function closeSheets() { $('#side').classList.remove('open'); $('#inspector').classList.remove('open'); $$('#mobileTabs button').forEach(b => b.classList.remove('on')); document.body.classList.remove('sheet-open'); }
export function openSide(app, force) {
  if (!isMobile()) return;
  $('#inspector').classList.remove('open');
  $('#side').classList.add('open'); document.body.classList.add('sheet-open');
  $$('#mobileTabs button').forEach(b => b.classList.toggle('on', b.dataset.tab === app.sideTab));
}
export function openInspector(app, force) {
  refreshInspector(app);
  if (!isMobile()) { $('#inspector').scrollTop = 0; return; }
  $('#side').classList.remove('open');
  $('#inspector').classList.add('open'); document.body.classList.add('sheet-open');
  $$('#mobileTabs button').forEach(b => b.classList.toggle('on', b.dataset.tab === 'clip'));
}

/* ================= refresco ================= */
export function refresh(app) {
  if (!app.project) return;
  const s = app.project.settings;
  $('#bpmLbl').textContent = Math.round(s.bpm * 10) / 10;
  $('#btnMetro').classList.toggle('on', !!s.metronome.on);
  $('#btnBig')?.classList.toggle('on', document.body.classList.contains('big-preview'));
  const lp = app.project.loop;
  $('#btnLoop').classList.toggle('on', !!lp.on);
  $('#btnA').classList.toggle('on', !!lp.on); $('#btnB').classList.toggle('on', !!lp.on);
  const yb = $('#btnYtHide'); const hasYT = app.yt?.any(app.project);
  yb.hidden = !hasYT; yb.innerHTML = app.prefs.ytHidden ? ICONS.eyeOff : ICONS.eye; yb.classList.toggle('on', !!app.prefs.ytHidden);
  const ab = $('#abInfo'); ab.hidden = !lp.on;
  if (lp.on) ab.textContent = 'A ' + fmtTime(lp.a, 1) + ' → B ' + fmtTime(lp.b, 1) + '  ✕';
  $('#btnMagnet')?.classList.toggle('on', !!s.snap);
  $('#btnRipple')?.classList.toggle('on', !!s.ripple);
  renderSide(app); refreshInspector(app);
}
const refreshSideSoon = debounce(app => renderSide(app), 60);

export function renderSide(app) {
  if (!app.project) return;
  $$('#sideTabs .side-tab').forEach(b => b.classList.toggle('on', b.dataset.tab === app.sideTab));
  const body = $('#sideBody'); const keep = body.scrollTop;
  body.innerHTML = '';
  const fn = {media: sideMedia, yt: sideYouTube, text: sideText, trans: sideTrans, fx: sideFx, beat: sideBeat, mix: sideMix}[app.sideTab] || sideMedia;
  try { body.append(fn(app)); } catch (e) { reportError(e, 'side:' + app.sideTab); }
  body.scrollTop = keep;
  if (isMobile()) body.prepend(el('div.sheet-grip', {onclick: closeSheets}));
}

/* ================= Medios ================= */
function sideMedia(app) {
  const p = app.project; const wrap = el('div.panel');
  wrap.append(el('div.panel-head', {}, el('h3', {}, t('Medios')),
    el('div.row', {}, el('button.btn.small.primary', {type: 'button', onclick: () => app.pickFiles({atPlayhead: false}), html: ICONS.upload + '<span>' + t('Importar') + '</span>'}),
      el('button.btn.small.ghost', {type: 'button', onclick: () => app.setSide('yt'), html: ICONS.youtube + '<span>YouTube</span>'}),
      el('button.btn.small.ghost', {type: 'button', onclick: () => dialogs.record(app), html: ICONS.mic + '<span>' + t('Grabar') + '</span>'}))));
  const list = Object.values(p.media).sort((a, b) => (b.added || 0) - (a.added || 0));
  if (!list.length) {
    wrap.append(el('button.dropzone', {type: 'button', onclick: () => app.pickFiles({})},
      el('span.big', {html: ICONS.upload}), el('b', {}, t('Añade tus archivos')),
      el('span', {}, t('Vídeo (MP4, MOV, WebM), música (MP3, WAV, M4A, FLAC, OGG) o imágenes. También puedes arrastrarlos aquí.'))));
    return wrap;
  }
  const grid = el('div.media-list');
  for (const m of list) grid.append(mediaCard(app, m));
  wrap.append(grid);
  const used = new Set(p.clips.map(c => c.mediaId));
  wrap.append(el('p.hint', {}, t('{n} archivos · {s}', {n: list.length, s: fmtBytes(list.reduce((a, m) => a + (m.size || 0), 0))}) + (list.some(m => !used.has(m.id)) ? ' · ' + t('Arrastra un archivo a la línea de tiempo o pulsa +') : '')));
  const music = list.filter(m => m.type !== 'image' && m.hasAudio && app.analysisFor(m.id));
  const visual = list.filter(m => m.type !== 'audio');
  if (music.length && visual.length) wrap.append(el('button.btn.fire-outline.block', {type: 'button', onclick: () => dialogs.beatMontage(app), html: ICONS.sparkle + '<span>' + t('Montaje automático al ritmo') + '</span>'}));
  return wrap;
}

/* ================= YouTube y YouTube Music ================= */
function sideYouTube(app) {
  const wrap = el('div.panel');
  wrap.append(el('div.panel-head', {}, el('h3', {}, 'YouTube'), el('span.hint', {}, t('Busca o pega un enlace'))));
  const q = el('input.input.yt-q', {type: 'search', value: app._ytQ || '', placeholder: t('Canción, artista o vídeo… o pega un enlace'), enterkeyhint: 'search', autocomplete: 'off'});
  const sugg = el('div.chips.yt-sugg');
  const results = el('div.yt-results');
  const doSearch = async (text) => {
    text = (text ?? q.value).trim(); if (!text) return;
    if (yt.isLink(text)) { q.value = ''; app._ytQ = ''; await app.addYouTube(yt.parseLinks(text)); if (isMobile()) closeSheets(); return; }
    const pl = yt.playlistId(text);
    if (pl) { q.value = ''; return openList({id: pl, title: t('Lista de reproducción'), kind: 'PLAYLIST'}); }
    app._ytQ = text; q.value = text; sugg.innerHTML = '';
    // historial de búsquedas (las 10 últimas)
    const h = (app.prefs.ytHist || []).filter(x => x.toLowerCase() !== text.toLowerCase()); h.unshift(text); app.prefs.ytHist = h.slice(0, 10); app.savePrefs();
    results.innerHTML = ''; results.append(el('div.yt-loading', {}, el('i.spin'), t('Buscando…')));
    try { app._ytRes = await yt.search(text); tel.crumb('buscar youtube'); }
    catch (e) { app._ytRes = null; results.innerHTML = ''; results.append(el('p.warn', {}, e.message)); return; }
    paint();
  };
  let st;
  q.addEventListener('input', () => {
    clearTimeout(st); const v = q.value.trim();
    if (!v || yt.isLink(v)) { sugg.innerHTML = ''; return; }
    st = setTimeout(async () => { const items = await yt.suggest(v); if (q.value.trim() !== v) return; sugg.innerHTML = ''; for (const s2 of items.slice(0, 6)) sugg.append(el('button.fx-chip', {type: 'button', onclick: () => doSearch(s2)}, s2)); }, 250);
  });
  q.addEventListener('keydown', e => { if (e.key === 'Enter') { e.preventDefault(); doSearch(); } });
  q.addEventListener('paste', e => { const txt = e.clipboardData?.getData('text') || ''; if (yt.isLink(txt)) { e.preventDefault(); doSearch(txt); } });
  wrap.append(el('div.yt-searchbar', {}, el('span.ic', {html: ICONS.search}), q, el('button.btn.small.primary', {type: 'button', onclick: () => doSearch()}, t('Buscar'))), sugg);
  // Transición automática: cada vídeo que añadas entra con esta transición respecto al anterior
  const au = app.prefs.autoTrans ||= {on: false, type: 'cross', dur: 1};
  const saveAu = () => app.savePrefs();
  const auRow = el('div.auto-trans' + (au.on ? '.on' : ''), {},
    toggle(t('Transición automática al añadir'), au.on, v => { au.on = v; auRow.classList.toggle('on', v); saveAu(); }),
    el('div.row', {},
      select('', au.type, [['cross', t('Fundido cruzado')], ['black', t('A negro')], ['white', t('A blanco')], ['slideL', t('Deslizar ←')], ['zoom', t('Zoom')], ['blur', t('Desenfoque')], ['wipe', t('Barrido')]], v => { au.type = v; saveAu(); }),
      select('', String(au.dur), [['0.5', '0,5 s'], ['1', '1 s'], ['1.5', '1,5 s'], ['2', '2 s'], ['3', '3 s'], ['5', '5 s']], v => { au.dur = +v; saveAu(); })));
  wrap.append(auRow);
  const tabs = segmented([['songs', t('Canciones')], ['videos', t('Vídeos')], ['lists', t('Álbumes')]], app._ytTab || 'songs', v => { app._ytTab = v; app._ytCol = null; paint(); });
  wrap.append(tabs);
  if (app._ytPrev) {
    // Vista previa SIN reproducción automática: se ve la portada y solo suena si le das al botón
    const pv = app._ytPrev;
    const screen = el('div.yt-prev-screen');
    const poster = el('button.yt-prev-poster', {type: 'button', title: t('Reproducir la vista previa'), onclick: () => {
      if (app.playing) app.pause();
      screen.innerHTML = '';
      screen.append(el('iframe', {src: `https://www.youtube-nocookie.com/embed/${encodeURIComponent(pv.id)}?autoplay=1&playsinline=1&rel=0&modestbranding=1`, allow: 'autoplay; encrypted-media; picture-in-picture; fullscreen', allowfullscreen: true, referrerpolicy: 'strict-origin-when-cross-origin', title: pv.title || 'YouTube'}));
    }}, el('img', {src: pv.thumb || yt.thumbUrl(pv.id), alt: ''}), el('span.yt-prev-play', {html: ICONS.play}));
    screen.append(poster);
    wrap.append(el('div.yt-prev', {}, screen,
      el('div.row', {}, el('b.grow.ellipsis', {}, pv.title), iconBtn('close', t('Ocultar la vista previa'), () => { app._ytPrev = null; renderSide(app); }))));
  }
  wrap.append(results);
  function row(v, asMusic) {
    const add = (mode) => { app.addYouTube([{...v, music: asMusic}], {mode}); if (isMobile()) closeSheets(); };
    return el('div.yt-row', {draggable: !isMobile(), title: t('Arrástralo a la línea de tiempo o pulsa +'), ondragstart: e => { e.dataTransfer.setData('text/x-zp-yt', JSON.stringify({...v, music: asMusic})); e.dataTransfer.effectAllowed = 'copy'; }},
      el('button.yt-th', {type: 'button', title: t('Vista previa'), onclick: () => { app._ytPrev = v; renderSide(app); }}, el('img', {src: v.thumb, alt: '', loading: 'lazy'}), v.duration ? el('span.yt-d', {}, fmtTime(v.duration, 0)) : null),
      el('div.yt-tx', {}, el('b', {}, v.title), el('small', {}, v.channel)),
      el('div.yt-acts', {},
        el('button.icon-btn.mc-add', {type: 'button', title: asMusic ? t('Añadir la canción') : t('Añadir el vídeo'), html: ICONS.plus, onclick: () => add(asMusic ? 'audio' : 'both')}),
        iconBtn('more', t('Más'), e => { const r = e.currentTarget.getBoundingClientRect(); menu(r.left, r.bottom, [
          {label: t('Añadir como vídeo (con sonido)'), icon: 'media', onClick: () => add('both')},
          {label: t('Añadir solo el vídeo (sin sonido)'), icon: 'eye', onClick: () => add('video')},
          {label: t('Añadir solo la música / el audio'), icon: 'wave', onClick: () => add('audio')},
          {label: t('Vista previa'), icon: 'play', onClick: () => { app._ytPrev = v; renderSide(app); }},
          {label: t('Canciones parecidas'), icon: 'sparkle', onClick: () => similar(v)},
          {label: t('Abrir en YouTube'), icon: 'link', onClick: () => window.open(yt.watchUrl(v.id, asMusic), '_blank', 'noopener')},
        ]); })));
  }
  async function openList(c) {
    results.innerHTML = ''; results.append(el('div.yt-loading', {}, el('i.spin'), t('Cargando…')));
    try { const pg = await yt.page(c.id, c.kind); app._ytCol = {...c, ...pg, title: pg.title || c.title, sub: pg.sub || c.sub}; app._ytTab = 'lists'; tel.crumb('youtube lista'); }
    catch (e) { results.innerHTML = ''; results.append(el('p.warn', {}, e.message)); return; }
    paint();
  }
  async function similar(v) {
    results.innerHTML = ''; results.append(el('div.yt-loading', {}, el('i.spin'), t('Buscando parecidas…')));
    try { const list = await yt.radio(v.id); app._ytCol = {id: 'radio:' + v.id, title: t('Parecidas a «{n}»', {n: v.title}), sub: 'YouTube Music', thumb: v.thumb, tracks: list}; app._ytTab = 'lists'; tel.crumb('youtube parecidas'); }
    catch (e) { results.innerHTML = ''; results.append(el('p.warn', {}, e.message)); return; }
    paint();
  }
  app._ytSimilar = similar;
  function paintCollection(c) {
    const addAll = async (mode) => {
      const list = c.tracks.slice(0, 50);
      if (c.tracks.length > 50) toast(t('Se añaden las 50 primeras'), 'info', 2500);
      await app.addYouTube(list.map(x => ({...x, music: !x.video})), {mode}); if (isMobile()) closeSheets();
    };
    results.append(el('div.yt-col', {},
      el('button.link-btn', {type: 'button', onclick: () => { app._ytCol = null; paint(); }}, '← ' + t('Volver')),
      el('div.yt-col-head', {}, c.thumb ? el('img', {src: c.thumb, alt: ''}) : null, el('div', {}, el('b', {}, c.title), el('small', {}, [c.sub, t('{n} canciones', {n: c.tracks.length})].filter(Boolean).join(' · ')))),
      c.tracks.length ? el('div.row.wrap', {},
        el('button.btn.small.primary', {type: 'button', onclick: () => addAll('audio')}, t('Añadir todas (música)')),
        el('button.btn.small.ghost', {type: 'button', onclick: () => addAll('both')}, t('Añadir todas (vídeo)'))) : null));
    if (!c.tracks.length) results.append(el('p.hint.center', {}, t('Sin resultados')));
    for (const v of c.tracks) results.append(row(v, !v.video));
  }
  function paint() {
    results.innerHTML = '';
    if (app._ytCol) { paintCollection(app._ytCol); return; }
    const r = app._ytRes;
    if (!r) {
      const hist = app.prefs.ytHist || [];
      if (hist.length) results.append(el('div.yt-hist', {}, el('div.row', {}, el('small.grow', {}, t('Búsquedas recientes')), el('button.link-btn', {type: 'button', onclick: () => { app.prefs.ytHist = []; app.savePrefs(); paint(); }}, t('Borrar'))),
        el('div.chips', {}, ...hist.map(hq => el('button.fx-chip', {type: 'button', onclick: () => doSearch(hq)}, hq)))));
      // vídeos de YouTube que ya están en el proyecto: para volver a añadirlos rápido
      const used = Object.values(app.project.media).filter(m => m.type === 'youtube');
      if (used.length) { results.append(el('small.yt-sub', {}, t('En este proyecto'))); for (const m of used.slice(-6).reverse()) results.append(row({id: m.yt, title: m.name, channel: m.channel, thumb: m.thumb, duration: m.duration}, !!m.music && !app.project.clips.some(c => c.mediaId === m.id && c.kind === 'video'))); }
      results.append(el('div.yt-empty', {}, el('span', {html: ICONS.youtube}),
        el('p', {}, t('Busca en YouTube y YouTube Music, o pega un enlace (también funciona pegándolo en cualquier parte del editor).')),
        el('p.hint', {}, t('Los clips de YouTube se reproducen con su reproductor oficial y se pueden recortar, encadenar con transiciones y sincronizar entre PCs. No se pueden exportar a un archivo.'))));
      return;
    }
    const tab = app._ytTab || 'songs';
    if (tab === 'lists') {
      if (!r.lists?.length) { results.append(el('p.hint.center', {}, t('Sin resultados'))); return; }
      const kindName = k => ({ALBUM: t('Álbum'), SINGLE: t('Sencillo'), EP: 'EP', PLAYLIST: t('Lista'), ARTIST: t('Artista')})[k] || k;
      for (const c of r.lists) results.append(el('button.yt-row.yt-list', {type: 'button', onclick: () => openList(c)},
        el('span.yt-th', {}, c.thumb ? el('img', {src: c.thumb, alt: '', loading: 'lazy'}) : null),
        el('div.yt-tx', {}, el('b', {}, c.title), el('small', {}, kindName(c.kind) + (c.sub ? ' · ' + c.sub.split(' • ').slice(1).join(' · ') : '')))));
      return;
    }
    const list = tab === 'songs' ? r.songs : r.videos;
    if (!list.length) { results.append(el('p.hint.center', {}, t('Sin resultados'))); return; }
    for (const v of list) results.append(row(v, tab === 'songs'));
  }
  paint();
  if (!app._ytRes && !app._ytQ) setTimeout(() => q.focus(), 50);
  return wrap;
}

function mediaCard(app, m) {
  const an = app.analysisFor(m.id); const busy = app.analysing.has(m.id);
  const thumb = el('div.mc-thumb');
  if (m.type === 'youtube') thumb.append(el('img', {src: m.thumb || yt.thumbUrl(m.yt), alt: '', loading: 'lazy'}));
  else if (m.type === 'image') { const im = media.imageOf(m.id); if (im) thumb.append(el('img', {src: im.src, alt: ''})); }
  else if (m.type === 'video') {
    const th = media.thumbsOf(m.id);
    if (th?.length) { const c = el('canvas', {width: th[0].bmp.width, height: th[0].bmp.height}); c.getContext('2d').drawImage(th[Math.min(1, th.length - 1)].bmp, 0, 0); thumb.append(c); }
    else thumb.append(el('span.mc-ic', {html: ICONS.media}));
  } else {
    const c = el('canvas', {width: 120, height: 60}); const pk = media.peaksOf(m.id);
    if (pk) { const g = c.getContext('2d'); g.fillStyle = '#19c37d'; const n = pk.length / 2; for (let x = 0; x < 120; x++) { const i = Math.floor(x * n / 120); const a = Math.max(-pk[i * 2], pk[i * 2 + 1]); g.fillRect(x, 30 - a * 28, 1, Math.max(1, a * 56)); } }
    thumb.append(c);
  }
  const kindLbl = {video: t('Vídeo'), audio: t('Audio'), image: t('Imagen'), youtube: m.music ? 'YT Music' : 'YouTube'}[m.type];
  const missing = media.isMissing(m.id, m);
  const add = el('button.icon-btn.mc-add', {type: 'button', title: t('Añadir en el cabezal'), 'aria-label': t('Añadir'), html: ICONS.plus, onclick: e => {
    e.stopPropagation();
    if ((m.type === 'video' && m.hasAudio) || m.type === 'youtube') {
      const r = e.currentTarget.getBoundingClientRect();
      menu(r.left, r.bottom, [
        {label: t('Vídeo con su audio'), icon: 'media', onClick: () => app.addMediaToTimeline(m.id, {at: app.playhead, mode: 'both'})},
        {label: t('Solo el vídeo'), icon: 'eye', onClick: () => app.addMediaToTimeline(m.id, {at: app.playhead, mode: 'video'})},
        {label: t('Solo la música / el audio'), icon: 'wave', onClick: () => app.addMediaToTimeline(m.id, {at: app.playhead, mode: 'audio'})},
      ]);
    } else app.addMediaToTimeline(m.id, {at: app.playhead});
    if (isMobile()) closeSheets();
  }});
  const card = el('div.media-card', {draggable: 'true', title: m.name,
    ondragstart: e => { e.dataTransfer.setData('text/x-fw-media', m.id); e.dataTransfer.effectAllowed = 'copy'; },
    oncontextmenu: e => { e.preventDefault(); mediaMenu(app, m, e.clientX, e.clientY); }},
    thumb,
    el('div.mc-info', {},
      el('div.mc-name', {}, m.name),
      el('div.mc-meta', {}, el('span.badge.' + m.type, {}, kindLbl), m.duration ? fmtTime(m.duration, 0) : '', m.type === 'youtube' ? (m.channel ? ' · ' + m.channel : '') : m.width ? ` · ${m.width}×${m.height}` : '', missing ? ' · ⚠ ' + t('falta') : ''),
      an ? el('div.mc-meta.beat', {}, `♩ ${Math.round(an.bpm)} BPM · ${an.key} (${an.camelot})`) : null,
      busy ? el('div.mini-prog', {}, el('i', {dataset: {prog: m.id}})) : null),
    el('div.mc-actions', {}, add, iconBtn('more', t('Más'), e => { const r = e.currentTarget.getBoundingClientRect(); mediaMenu(app, m, r.left, r.bottom); })));
  return card;
}

function mediaMenu(app, m, x, y) {
  menu(x, y, [
    {label: t('Añadir en el cabezal'), icon: 'plus', onClick: () => app.addMediaToTimeline(m.id, {at: app.playhead})},
    m.type === 'youtube' ? {label: t('Añadir solo la música / el audio'), icon: 'wave', onClick: () => app.addMediaToTimeline(m.id, {at: app.playhead, mode: 'audio'})} : null,
    m.type === 'youtube' ? {label: t('Sustituir por un archivo mío…'), icon: 'upload', onClick: () => app.pickReplace(m.id)} : null,
    m.type === 'youtube' ? {label: t('Abrir en YouTube'), icon: 'link', onClick: () => window.open(yt.watchUrl(m.yt, m.music), '_blank', 'noopener')} : null,
    m.type === 'video' && m.hasAudio ? {label: t('Añadir solo la música / el audio'), icon: 'wave', onClick: () => app.addMediaToTimeline(m.id, {at: app.playhead, mode: 'audio'})} : null,
    m.type === 'video' && m.hasAudio ? {label: t('Añadir solo el vídeo'), icon: 'media', onClick: () => app.addMediaToTimeline(m.id, {at: app.playhead, mode: 'video'})} : null,
    m.hasAudio && m.type !== 'youtube' ? {label: app.analysisFor(m.id) ? t('Volver a analizar el ritmo') : t('Detectar ritmo (BPM)'), icon: 'beat', onClick: () => { app.setSide('beat'); app.analyse(m.id); }} : null,
    m.type !== 'youtube' ? {label: t('Descargar original'), icon: 'export', onClick: () => { const b = media.blobOf(m.id); if (b) downloadBlob(b, m.name); }} : null,
    '-',
    {label: t('Quitar del proyecto'), icon: 'trash', danger: true, onClick: () => app.removeMedia(m.id)},
  ]);
}

/* ================= Texto ================= */
export const TEXT_PRESETS = () => [
  {name: t('Título'), text: {content: t('Tu título'), size: 11, weight: 700, anim: 'pop', animOut: 'fade', y: 0.5, shadow: 0.6}},
  {name: t('Subtítulo'), text: {content: t('Escribe aquí'), size: 5.5, weight: 400, anim: 'fade', animOut: 'fade', y: 0.86, bg: 'rgba(0,0,0,0.55)', shadow: 0}},
  {name: t('Rótulo inferior'), text: {content: t('Nombre\nCargo o descripción'), size: 5, weight: 700, align: 'left', x: 0.28, y: 0.8, anim: 'slide', animOut: 'fade', bg: 'rgba(12,14,24,0.78)', shadow: 0}},
  {name: t('Fuego'), text: {content: 'firework', font: 'Outfit', size: 14, weight: 700, color: '#FFE066', color2: '#FF2E7E', anim: 'zoom', animOut: 'fade', y: 0.5, shadow: 0.4, glow: 1}},
  {name: t('Impacto'), text: {content: t('¡BOOM!'), font: 'Unbounded', size: 13, weight: 500, upper: true, color: '#FFFFFF', stroke: 1, strokeColor: '#FF2E7E', anim: 'bounce', animOut: 'zoom', y: 0.5}},
  {name: t('Cita'), text: {content: t('«Una frase que inspire»'), font: 'Serif', size: 7, weight: 400, anim: 'type', animOut: 'fade', y: 0.5, shadow: 0.5}},
  {name: t('Neón'), text: {content: t('NEÓN'), font: 'Unbounded', size: 12, weight: 500, color: '#FF8A1F', anim: 'glow', animOut: 'glow', y: 0.5, shadow: 0, spacing: 2}},
  {name: t('Créditos'), dur: 6, text: {content: t('Hecho con ZeroPlayer Studio\nby firework Studios'), size: 4.5, weight: 400, anim: 'slide', animOut: 'fade', y: 0.5, shadow: 0.5}},
];

function sideText(app) {
  const wrap = el('div.panel');
  wrap.append(el('div.panel-head', {}, el('h3', {}, t('Texto')), el('span.hint', {}, t('Se añade en el cabezal'))));
  const grid = el('div.preset-grid');
  for (const pr of TEXT_PRESETS()) {
    const T = {...P.defaultText(), ...pr.text};
    const fam = T.font === 'Unbounded' ? 'Unbounded' : T.font === 'Serif' ? 'Georgia, serif' : 'Outfit';
    const sample = el('span.tp-sample', {style: {fontFamily: fam, fontWeight: T.weight, color: T.color, background: T.color2 ? `linear-gradient(90deg, ${T.color}, ${T.color2})` : 'none', WebkitBackgroundClip: T.color2 ? 'text' : 'border-box', WebkitTextFillColor: T.color2 ? 'transparent' : T.color, textTransform: T.upper ? 'uppercase' : 'none', WebkitTextStroke: T.stroke ? `1px ${T.strokeColor}` : '0'}}, pr.name === t('Fuego') ? 'firework' : 'Aa');
    grid.append(el('button.preset', {type: 'button', onclick: () => { app.addText(pr); if (isMobile()) closeSheets(); }}, sample, el('span', {}, pr.name)));
  }
  wrap.append(grid);
  wrap.append(section(t('Subtítulos'),
    el('div.row.wrap', {},
      el('button.btn.small.ghost', {type: 'button', onclick: () => importSrt(app), html: ICONS.upload + '<span>' + t('Importar .srt') + '</span>'}),
      el('button.btn.small.ghost', {type: 'button', onclick: () => { try { downloadBlob(exporter.toSrt(app.project), safeName(app.project.name) + '.srt'); } catch (e) { toast(e.message, 'error'); } }, html: ICONS.export + '<span>' + t('Exportar .srt') + '</span>'})),
    el('p.hint', {}, t('Los subtítulos se convierten en textos que puedes editar y animar.'))));
  return wrap;
}

function importSrt(app) {
  const inp = el('input', {type: 'file', accept: '.srt,.vtt,text/plain'});
  inp.onchange = async () => {
    const f = inp.files[0]; if (!f) return;
    const p = app.project; const tr = P.addTrack(p, 'text'); tr.name = t('Subtítulos');
    const list = exporter.fromSrt(await f.text(), tr.id);
    if (!list.length) { p.tracks.splice(p.tracks.indexOf(tr), 1); toast(t('No se encontraron subtítulos en el archivo'), 'error'); return; }
    p.clips.push(...list); app.commit(t('Importar subtítulos')); toast(t('{n} subtítulos añadidos', {n: list.length}), 'ok');
  };
  inp.click();
}

/* ================= Transiciones ================= */
function sideTrans(app) {
  const wrap = el('div.panel'); const names = TRANS_NAMES();
  const vis = app.selected().filter(c => c.kind !== 'audio');
  wrap.append(el('div.panel-head', {}, el('h3', {}, t('Transiciones')), el('span.hint', {}, vis.length ? t('{n} clips seleccionados', {n: vis.length}) : t('Selecciona un clip de vídeo, imagen o texto'))));
  let where = app._transWhere || 'in'; let dur = app._transDur || 0.6;
  wrap.append(segmented([['in', t('Entrada')], ['out', t('Salida')], ['both', t('Ambas')]], where, v => { app._transWhere = v; }));
  wrap.append(slider(t('Duración'), dur, {min: 0.1, max: 3, step: 0.05, fmt: sec, onInput: v => { app._transDur = v; }}));
  const grid = el('div.trans-grid');
  for (const tp of TRANSITIONS) {
    grid.append(el('button.trans', {type: 'button', dataset: {t: tp}, onclick: () => {
      const list = app.selected().filter(c => c.kind !== 'audio');
      if (!list.length) { toast(t('Primero selecciona un clip de vídeo, imagen o texto')); return; }
      const w = app._transWhere || 'in', d = app._transDur || 0.6;
      for (const c of list) {
        if (w !== 'out') c.transIn = {type: tp, dur: Math.min(d, c.dur)};
        if (w !== 'in') c.transOut = {type: tp === 'cross' ? 'fade' : tp, dur: Math.min(d, c.dur)};
      }
      tel.crumb('transicion ' + tp); app.commit(t('Transición'));
    }}, el('span.tv', {}, el('i')), el('span', {}, names[tp])));
  }
  wrap.append(grid);
  wrap.append(section(t('Rápido'),
    el('button.btn.small.ghost.block', {type: 'button', onclick: () => allCuts(app)}, t('Fundido cruzado en todos los cortes de vídeo')),
    el('button.btn.small.ghost.block', {type: 'button', onclick: () => endingFx(app, 'black')}, t('Final: fundido a negro + bajar la música')),
    el('button.btn.small.ghost.block', {type: 'button', onclick: () => endingFx(app, 'white')}, t('Final: destello a blanco')),
    el('button.btn.small.ghost.block', {type: 'button', onclick: () => { for (const c of app.project.clips) if (c.kind !== 'audio') { c.transIn = {type: 'none', dur: 0.5}; c.transOut = {type: 'none', dur: 0.5}; } app.commit(t('Quitar transiciones')); }}, t('Quitar todas las transiciones'))));
  wrap.append(el('p.hint', {}, t('«Fundido cruzado» mezcla el clip con el anterior de la misma pista. Las transiciones de entrada y salida también se pueden arrastrar con los puntos blancos del clip.')));
  return wrap;
}

function allCuts(app) {
  const p = app.project; let n = 0;
  for (const tr of p.tracks.filter(x => x.kind === 'video')) {
    const l = P.clipsOn(p, tr.id);
    for (let i = 1; i < l.length; i++) if (Math.abs(l[i].start - P.clipEnd(l[i - 1])) < 0.08) { l[i].transIn = {type: 'cross', dur: Math.min(0.6, l[i].dur / 2)}; n++; }
  }
  app.commit(t('Fundidos cruzados')); toast(n ? t('{n} cortes con fundido cruzado', {n}) : t('No hay cortes seguidos en las pistas de vídeo'), n ? 'ok' : 'info');
}

function endingFx(app, kind) {
  const p = app.project; const end = app.duration(); if (!end) return;
  const last = p.clips.filter(c => c.kind !== 'audio' && Math.abs(P.clipEnd(c) - end) < 0.1);
  for (const c of last) c.transOut = {type: kind === 'white' ? 'white' : 'black', dur: Math.min(kind === 'white' ? 0.8 : 1.5, c.dur)};
  if (kind === 'black') for (const c of p.clips.filter(c => c.kind === 'audio' && Math.abs(P.clipEnd(c) - end) < 0.1)) c.fadeOut = Math.min(2.5, c.dur);
  app.commit(t('Final')); toast(t('Final aplicado'), 'ok');
}

/* ================= Efectos ================= */
function sideFx(app) {
  const wrap = el('div.panel'); const names = PRESET_NAMES();
  const vis = () => app.selected().filter(c => c.kind === 'video' || c.kind === 'image' || c.kind === 'text');
  const need = () => { const l = vis(); if (!l.length) toast(t('Primero selecciona un clip de vídeo o imagen')); return l; };
  wrap.append(el('div.panel-head', {}, el('h3', {}, t('Efectos')), el('span.hint', {}, vis().length ? t('{n} clips seleccionados', {n: vis().length}) : t('Selecciona clips para aplicar'))));
  const grid = el('div.look-grid');
  for (const k of Object.keys(PRESETS)) grid.append(el('button.look', {type: 'button', onclick: () => { const l = need(); if (!l.length) return; for (const c of l) c.fx.preset = k; app.commit(t('Filtro')); }},
    el('span.lk', {style: {filter: PRESETS[k] || 'none'}}), el('span', {}, names[k])));
  wrap.append(section(t('Filtros de color'), grid));
  const fxBtn = (key, name, val, desc) => el('button.fx-chip', {type: 'button', title: desc, onclick: () => { const l = need(); if (!l.length) return; const on = !l.every(c => c.fx[key]); for (const c of l) c.fx[key] = on ? val : 0; app.commit(name); }}, name);
  wrap.append(section(t('Al ritmo de la música'),
    el('div.chips', {}, fxBtn('beatZoom', t('Zoom al pulso'), 0.6, t('Un pequeño zoom en cada pulso')), fxBtn('beatFlash', t('Destello al pulso'), 0.5, t('Un flash en cada pulso'))),
    el('p.hint', {}, t('Usan el tempo del proyecto o la canción que sigue el metrónomo (pestaña Ritmo).'))));
  wrap.append(section(t('Estilo'),
    el('div.chips', {}, fxBtn('glitch', 'Glitch', 0.5), fxBtn('shake', t('Temblor'), 0.5), fxBtn('vignette', t('Viñeta'), 0.6), fxBtn('letterbox', t('Bandas de cine'), 1), fxBtn('blur', t('Desenfoque'), 0.5))));
  wrap.append(section(t('Movimiento (Ken Burns)'),
    el('div.chips', {}, ...[['in', t('Acercar')], ['out', t('Alejar')], ['left', t('Izquierda')], ['right', t('Derecha')], ['up', t('Arriba')], ['none', t('Quieto')]].map(([k, n]) =>
      el('button.fx-chip', {type: 'button', onclick: () => { const l = need().filter(c => c.kind !== 'text'); for (const c of l) c.tf.kenburns = k; app.commit(t('Movimiento')); }}, n)))));
  wrap.append(section(t('Fondo del vídeo'),
    segmented([['color', t('Color')], ['blur', t('Desenfocado')]], app.project.settings.bgMode, v => { app.project.settings.bgMode = v; app.commit(t('Fondo')); }),
    color(t('Color de fondo'), app.project.settings.bg, (v, fin) => { app.project.settings.bg = v; fin ? app.commit(t('Fondo')) : app.live(); }),
    el('p.hint', {}, t('«Desenfocado» rellena los huecos con el propio vídeo borroso (ideal para pasar de horizontal a vertical).'))));
  return wrap;
}

/* ================= Ritmo y metrónomo ================= */
function sideBeat(app) {
  const p = app.project, s = p.settings, m = s.metronome;
  const wrap = el('div.panel');
  wrap.append(el('div.panel-head', {}, el('h3', {}, t('Ritmo')), el('span.hint', {}, t('Metrónomo, BPM y partes de la canción'))));

  // Metrónomo
  const bpmIn = el('input.input.bpm-in', {type: 'number', min: 20, max: 300, step: 0.1, value: Math.round(s.bpm * 10) / 10, onchange: () => { s.bpm = clamp(+bpmIn.value || 120, 20, 300); app.commit(t('Tempo')); }});
  const tapB = el('button.btn.small.ghost', {type: 'button', onclick: () => { const b = app.tap.tap(); tapB.classList.add('tapped'); setTimeout(() => tapB.classList.remove('tapped'), 90); if (b) { s.bpm = b; bpmIn.value = b; app.commit(t('Tempo')); } }}, t('Marcar (T)'));
  const songs = p.clips.filter(c => c.kind === 'audio' && app.analysisFor(c.mediaId));
  wrap.append(section(t('Metrónomo'),
    el('div.row', {}, toggle(t('Activado (B)'), m.on, v => { m.on = v; app.commit(t('Metrónomo')); })),
    el('div.row.bpm-row', {}, el('label.ctl.grow', {}, el('div.ctl-top', {}, el('span', {}, 'BPM')), bpmIn),
      el('div.seg.small', {}, el('button', {type: 'button', onclick: () => { s.bpm = clamp(s.bpm / 2, 20, 300); app.commit(t('Tempo')); }}, '½'), el('button', {type: 'button', onclick: () => { s.bpm = clamp(s.bpm * 2, 20, 300); app.commit(t('Tempo')); }}, '×2')), tapB),
    select(t('Compás'), s.timeSig, [[2, '2/4'], [3, '3/4'], [4, '4/4'], [5, '5/4'], [6, '6/8'], [7, '7/8']], v => { s.timeSig = +v; app.commit(t('Compás')); }),
    select(t('Seguir'), m.follow || '', [['', t('El tempo de arriba (cuadrícula)')], ...songs.map(c => [c.id, '♪ ' + (p.media[c.mediaId]?.name || 'audio') + ' @' + fmtTime(c.start, 0)])], v => { m.follow = v; app.commit(t('Metrónomo')); }),
    select(t('Sonido'), m.sound, [['click', t('Clic')], ['wood', t('Madera')], ['beep', t('Pitido')]], v => { m.sound = v; app.commit(t('Metrónomo')); }),
    slider(t('Volumen'), m.volume, {min: 0, max: 1, step: 0.01, fmt: pct, onChange: v => { m.volume = v; app.commit(t('Metrónomo')); }}),
    toggle(t('Acentuar el primer tiempo'), m.accent, v => { m.accent = v; app.commit(t('Metrónomo')); }),
    toggle(t('Incluir el clic al exportar'), m.export, v => { m.export = v; app.commit(t('Metrónomo')); }),
    slider(t('Desplazar la cuadrícula'), s.gridOffset, {min: 0, max: 60 / s.bpm, step: 0.005, fmt: sec, onInput: v => { s.gridOffset = v; app.live(); }, onChange: () => app.commit(t('Cuadrícula'))}),
    select(t('Cuenta atrás al grabar'), m.countIn, [[0, t('Sin cuenta')], [1, t('1 compás')], [2, t('2 compases')]], v => { m.countIn = +v; app.commit(t('Metrónomo')); })));

  // Análisis de canciones
  const candidates = Object.values(p.media).filter(mm => mm.hasAudio);
  const an = section(t('Detectar ritmo'));
  const body = an.querySelector('.sec-body');
  if (!candidates.length) body.append(el('p.hint', {}, t('Importa una canción o un vídeo con música para detectar su BPM, compases, cambios de tempo, partes (subidas, drops) y tonalidad.')));
  const selId = app._beatMedia && p.media[app._beatMedia] ? app._beatMedia : (app.selected().find(c => c.kind === 'audio')?.mediaId || candidates.find(c => app.analysisFor(c.id))?.id || candidates[0]?.id);
  if (candidates.length) {
    body.append(select(t('Archivo'), selId, candidates.map(c => [c.id, (app.analysisFor(c.id) ? '✓ ' : '') + c.name]), v => { app._beatMedia = v; renderSide(app); }));
    const r = app.analysisFor(selId); const busy = app.analysing.has(selId);
    if (busy) body.append(el('div.mini-prog.big', {}, el('i', {dataset: {prog: selId}})), el('p.hint', {}, t('Analizando… (puede tardar unos segundos)')));
    else body.append(el('button.btn.primary.block', {type: 'button', onclick: () => app.analyse(selId), html: ICONS.beat + '<span>' + (r ? t('Volver a analizar') : t('Analizar ritmo')) + '</span>'}));
    if (r) body.append(analysisView(app, selId, r));
  }
  wrap.append(an);
  return wrap;
}

function analysisView(app, mediaId, r) {
  const p = app.project;
  const clipsOf = p.clips.filter(c => c.mediaId === mediaId && c.kind === 'audio');
  const toProj = (x) => { const c = clipsOf[0]; return c ? c.start + (x - c.in) / c.speed : x; };
  const box = el('div.analysis');
  box.append(el('div.stats', {},
    el('div.stat', {}, el('b', {}, Math.round(r.bpm * 10) / 10), el('span', {}, 'BPM')),
    el('div.stat', {}, el('b', {}, r.key), el('span', {}, (r.keyName ? t(r.keyName.split(' ')[1] === 'menor' ? 'Menor' : 'Mayor') : '') + ' · ' + r.camelot)),
    el('div.stat', {}, el('b', {}, r.downbeats.length), el('span', {}, t('compases'))),
    el('div.stat', {}, el('b', {}, pct(r.confidence)), el('span', {}, t('seguridad')))));
  const eg = el('canvas.energy', {width: 600, height: 70}); box.append(eg);
  requestAnimationFrame(() => {
    const g = eg.getContext('2d'); const e = r.energy; if (!e?.length) return;
    const mn = Math.min(...e), mx = Math.max(...e); const gr = g.createLinearGradient(0, 0, 600, 0); gr.addColorStop(0, '#5df2b0'); gr.addColorStop(0.5, '#19c37d'); gr.addColorStop(1, '#08835e');
    g.fillStyle = gr; g.beginPath(); g.moveTo(0, 70);
    e.forEach((v, i) => g.lineTo(i * 600 / e.length, 70 - (v - mn) / Math.max(1, mx - mn) * 64)); g.lineTo(600, 70); g.fill();
    for (const s of r.sections) { const x = s.t / r.duration * 600; g.fillStyle = s.type === 'drop' ? '#fff' : 'rgba(255,255,255,.5)'; g.fillRect(x, 0, 1.5, 70); }
  });
  eg.onclick = e => { const rc = eg.getBoundingClientRect(); app.seek(toProj((e.clientX - rc.left) / rc.width * r.duration)); };
  const half = () => { r.bpm /= 2; r.beats = r.beats.filter((_, i) => i % 2 === 0); r.downbeats = r.downbeats.filter((_, i) => i % 2 === 0); r.tempoMap.forEach(x => x.bpm /= 2); app.saveSoon(); app.timeline.invalidate(); renderSide(app); };
  const dbl = () => { const nb = []; for (let i = 0; i < r.beats.length; i++) { nb.push(r.beats[i]); if (r.beats[i + 1]) nb.push((r.beats[i] + r.beats[i + 1]) / 2); } r.beats = nb.map(x => +x.toFixed(4)); r.bpm *= 2; r.tempoMap.forEach(x => x.bpm *= 2); app.saveSoon(); app.timeline.invalidate(); renderSide(app); };
  box.append(el('div.row.wrap', {}, el('span.hint', {}, t('¿El tempo sale a la mitad o al doble?')), el('div.seg.small', {}, el('button', {type: 'button', onclick: half}, '½'), el('button', {type: 'button', onclick: dbl}, '×2'))));
  if (r.tempoChanges.length) box.append(el('div.list', {}, el('h4', {}, t('Cambios de tempo')), ...r.tempoChanges.map(ch => el('button.li', {type: 'button', onclick: () => app.seek(toProj(ch.t))}, el('span', {}, fmtTime(toProj(ch.t), 1)), el('b', {}, `${Math.round(ch.from)} → ${Math.round(ch.to)} BPM`)))));
  else box.append(el('p.hint', {}, t('Tempo estable en toda la canción.')));
  if (r.sections.length) box.append(el('div.list', {}, el('h4', {}, t('Partes de la canción')), ...r.sections.map(s => el('button.li', {type: 'button', onclick: () => app.seek(toProj(s.t))},
    el('span', {}, fmtTime(toProj(s.t), 1)), el('b.sec-' + s.type, {}, s.type === 'drop' ? t('Drop (subidón)') : s.type === 'up' ? t('Sube la energía') : t('Baja la energía')), el('small', {}, (s.db > 0 ? '+' : '') + s.db + ' dB')))));
  if (r.start > 0.3) box.append(el('p.hint', {}, t('La música empieza en {t}', {t: fmtTime(r.start, 2)})));
  box.append(el('div.actions-col', {},
    el('button.btn.small.ghost.block', {type: 'button', onclick: () => { p.settings.bpm = Math.round(r.bpm * 100) / 100; const c = clipsOf[0]; const db = r.downbeats[0] ?? r.beats[0] ?? 0; p.settings.gridOffset = c ? ((toProj(db) % (60 / p.settings.bpm)) + 60 / p.settings.bpm) % (60 / p.settings.bpm) : 0; app.commit(t('Tempo')); toast(t('Cuadrícula del proyecto a {b} BPM', {b: Math.round(r.bpm)}), 'ok'); }}, t('Usar este tempo en el proyecto')),
    clipsOf.length ? el('button.btn.small.ghost.block', {type: 'button', onclick: () => { p.settings.metronome.follow = clipsOf[0].id; p.settings.metronome.on = true; app.commit(t('Metrónomo')); toast(t('El metrónomo sigue la canción (también los cambios de tempo)'), 'ok'); }}, t('Metrónomo siguiendo esta canción')) : null,
    clipsOf.length && r.sections.length ? el('button.btn.small.ghost.block', {type: 'button', onclick: () => { for (const s of r.sections) p.markers.push({id: uid('k'), t: toProj(s.t), label: s.type === 'drop' ? 'DROP' : s.type === 'up' ? '▲' : '▼', color: s.type === 'drop' ? '#FF2E7E' : '#7C8CFF'}); app.commit(t('Marcadores')); }}, t('Poner marcadores en cada parte')) : null,
    el('button.btn.small.fire-outline.block', {type: 'button', onclick: () => dialogs.beatMontage(app, mediaId)}, t('Montaje automático al ritmo…')),
    !clipsOf.length ? el('button.btn.small.ghost.block', {type: 'button', onclick: () => app.addMediaToTimeline(mediaId, {at: 0, mode: 'audio'})}, t('Añadir la canción a la línea de tiempo')) : null));
  return box;
}

/* ================= Mezcla ================= */
function sideMix(app) {
  const p = app.project, s = p.settings; const wrap = el('div.panel');
  wrap.append(el('div.panel-head', {}, el('h3', {}, t('Mezcla')), el('span.hint', {}, t('Volumen, panorama y efectos de cada pista'))));
  const spec = el('canvas.spectrum', {width: 600, height: 110}); wrap.append(spec); app._spectrum = spec;
  for (const tr of p.tracks.filter(x => x.kind === 'audio')) {
    const strip = el('div.strip', {style: {'--tc': tr.color}},
      el('div.strip-head', {}, el('b', {}, tr.name),
        el('div.seg.small', {}, el('button', {type: 'button', class: tr.mute ? 'on' : null, onclick: () => app.trackSet(tr, {mute: !tr.mute})}, 'M'), el('button', {type: 'button', class: tr.solo ? 'on' : null, onclick: () => app.trackSet(tr, {solo: !tr.solo})}, 'S'))),
      slider(t('Volumen'), gainToDb(tr.volume), {min: -40, max: 12, step: 0.5, fmt: dB, reset: 0, onInput: v => { tr.volume = dbToGain(v); }, onChange: () => app.commit(t('Volumen de pista'))}),
      slider(t('Panorama'), tr.pan, {min: -1, max: 1, step: 0.05, reset: 0, fmt: v => v === 0 ? 'C' : (v < 0 ? 'L ' : 'R ') + Math.round(Math.abs(v) * 100), onChange: v => { tr.pan = v; app.commit(t('Panorama')); }}),
      el('div.row.wrap', {}, toggle(t('Es voz'), tr.voice, v => app.trackSet(tr, {voice: v}), t('Las pistas marcadas como voz bajan la música al hablar')), toggle(t('Bajar con la voz'), tr.duck, v => app.trackSet(tr, {duck: v}), t('Esta pista baja de volumen cuando suena una pista de voz'))));
    wrap.append(strip);
  }
  wrap.append(section(t('Salida general (máster)'),
    slider(t('Volumen'), gainToDb(s.master), {min: -24, max: 6, step: 0.5, fmt: dB, reset: 0, onInput: v => { s.master = dbToGain(v); app.audio.updateMaster(s); }, onChange: () => app.commit(t('Máster'))}),
    slider(t('Graves'), s.masterEq.low, {min: -12, max: 12, step: 0.5, fmt: dB, reset: 0, onInput: v => { s.masterEq.low = v; app.audio.updateMaster(s); }, onChange: () => app.commit(t('Ecualizador'))}),
    slider(t('Medios'), s.masterEq.mid, {min: -12, max: 12, step: 0.5, fmt: dB, reset: 0, onInput: v => { s.masterEq.mid = v; app.audio.updateMaster(s); }, onChange: () => app.commit(t('Ecualizador'))}),
    slider(t('Agudos'), s.masterEq.high, {min: -12, max: 12, step: 0.5, fmt: dB, reset: 0, onInput: v => { s.masterEq.high = v; app.audio.updateMaster(s); }, onChange: () => app.commit(t('Ecualizador'))}),
    toggle(t('Limitador (evita que sature)'), s.limiter !== false, v => { s.limiter = v; app.audio.updateMaster(s); app.commit(t('Limitador')); })));
  return wrap;
}

/** Medidores y analizador de espectro mientras suena */
export function meters(app) {
  const [l, r] = app.audio.levels();
  const ms = $$('#meters i');
  if (ms.length === 2) { ms[0].style.setProperty('--v', Math.min(1, l)); ms[1].style.setProperty('--v', Math.min(1, r)); ms[0].classList.toggle('clip', l >= 0.99); ms[1].classList.toggle('clip', r >= 0.99); }
  const cv = app._spectrum;
  if (cv && cv.isConnected && app.audio.analyser) {
    const a = app.audio.analyser; const d = new Uint8Array(a.frequencyBinCount); a.getByteFrequencyData(d);
    const g = cv.getContext('2d'); const W = cv.width, H = cv.height; g.clearRect(0, 0, W, H);
    const gr = g.createLinearGradient(0, H, 0, 0); gr.addColorStop(0, '#08835e'); gr.addColorStop(0.5, '#19c37d'); gr.addColorStop(1, '#5df2b0'); g.fillStyle = gr;
    const bars = 64; const sr = app.audio.ctx.sampleRate;
    for (let i = 0; i < bars; i++) {
      const f0 = 30 * Math.pow(18000 / 30, i / bars), f1 = 30 * Math.pow(18000 / 30, (i + 1) / bars);
      const a0 = Math.floor(f0 / (sr / 2) * d.length), a1 = Math.max(a0 + 1, Math.floor(f1 / (sr / 2) * d.length));
      let m = 0; for (let j = a0; j < a1; j++) m = Math.max(m, d[j]);
      const h = m / 255 * H; g.fillRect(i * W / bars + 1, H - h, W / bars - 2, h);
    }
  }
}

/* ================= Inspector ================= */
export function refreshInspector(app) {
  const box = $('#inspector'); if (!box || !app.project) return;
  const keep = box.scrollTop; box.innerHTML = '';
  if (isMobile()) box.append(el('div.sheet-grip', {onclick: closeSheets}));
  const list = app.selected();
  try {
    if (!list.length) box.append(projectInspector(app));
    else box.append(clipInspector(app, list));
  } catch (e) { reportError(e, 'inspector'); }
  box.scrollTop = keep;
}

function projectInspector(app) {
  const p = app.project, s = p.settings; const w = el('div.panel');
  w.append(el('div.panel-head', {}, el('h3', {}, t('Proyecto')), el('span.hint', {}, t('Nada seleccionado'))));
  w.append(section(t('Formato'),
    el('div.aspect-grid', {}, ...Object.keys(P.ASPECTS).map(a => el('button.aspect' + (s.aspect === a ? '.on' : ''), {type: 'button', onclick: () => { const [W, H] = P.ASPECTS[a]; s.aspect = a; s.width = W; s.height = H; app.commit(t('Formato')); app.layoutPreview(); }},
      el('i', {style: {aspectRatio: a.replace(':', '/')}}), el('span', {}, a), el('small', {}, {'16:9': 'YouTube', '9:16': 'TikTok / Reels', '1:1': 'Instagram', '4:5': 'Feed', '21:9': t('Cine'), '4:3': t('Clásico')}[a])))),
    select(t('Fotogramas por segundo'), s.fps, [24, 25, 30, 50, 60].map(v => [v, v + ' fps']), v => { s.fps = +v; app.commit('FPS'); })));
  const d = app.duration();
  w.append(section(t('Resumen'),
    el('div.kv', {}, el('span', {}, t('Duración')), el('b', {}, fmtTime(d))),
    el('div.kv', {}, el('span', {}, t('Clips')), el('b', {}, p.clips.length)),
    el('div.kv', {}, el('span', {}, t('Archivos')), el('b', {}, Object.keys(p.media).length)),
    el('div.kv', {}, el('span', {}, t('Tempo')), el('b', {}, Math.round(s.bpm * 10) / 10 + ' BPM · ' + s.timeSig + '/4')),
    p.markers.length ? el('div.list', {}, el('h4', {}, t('Marcadores')), ...p.markers.map(m => el('div.li', {},
      el('button.link', {type: 'button', onclick: () => app.seek(m.t)}, fmtTime(m.t, 1)),
      el('input.input.small', {value: m.label || '', placeholder: t('Nombre'), onchange: e => { m.label = e.target.value.slice(0, 30); app.commit(t('Marcador')); }}),
      iconBtn('trash', t('Quitar'), () => { p.markers = p.markers.filter(x => x !== m); app.commit(t('Quitar marcador')); })))) : null));
  w.append(el('div.row.wrap.center', {}, el('button.btn.small.ghost', {type: 'button', onclick: () => dialogs.settings(app), html: ICONS.gear + '<span>' + t('Ajustes de la app') + '</span>'}), el('button.btn.small.ghost', {type: 'button', onclick: () => dialogs.shortcuts(app), html: ICONS.keyboard + '<span>' + t('Atajos') + '</span>'})));
  w.append(el('p.hint.center', {}, t('Consejo: pulsa un clip para editarlo. Doble clic en la regla añade un marcador.')));
  return w;
}

function clipInspector(app, list) {
  const c = list[0]; const p = app.project;
  const same = list.filter(x => x.kind === c.kind);
  const w = el('div.panel');
  const kindLbl = {video: t('Vídeo'), audio: t('Audio'), image: t('Imagen'), text: t('Texto')}[c.kind];
  const m = p.media[c.mediaId];
  w.append(el('div.panel-head', {}, el('h3', {}, list.length > 1 ? t('{n} clips', {n: list.length}) : kindLbl), el('span.hint.ellipsis', {}, m?.name || '')));
  // Aplica a todos los seleccionados del mismo tipo
  const set = (fnOrPatch, label, live) => {
    for (const x of same) { if (typeof fnOrPatch === 'function') fnOrPatch(x); else app.setClip(x, fnOrPatch, label, true); P.clampClip(p, x); }
    live ? app.live() : app.commit(label);
  };
  const sl = (label, get, setv, o) => slider(label, get(c), {...o, onInput: v => set(x => setv(x, v), label, true), onChange: () => app.commit(label)});

  w.append(el('div.row.wrap.quick', {},
    el('button.btn.small.ghost', {type: 'button', onclick: () => app.splitAtPlayhead(), html: ICONS.split + '<span>' + t('Dividir') + '</span>'}),
    el('button.btn.small.ghost', {type: 'button', onclick: () => app.duplicateSel(), html: ICONS.copy + '<span>' + t('Duplicar') + '</span>'}),
    el('button.btn.small.ghost.danger', {type: 'button', onclick: () => app.deleteSel(), html: ICONS.trash + '<span>' + t('Eliminar') + '</span>'})));

  if (c.kind === 'text') w.append(textControls(app, c, same, set));

  const isYT = m?.type === 'youtube';
  if (isYT) w.append(section('YouTube',
    el('div.yt-info', {}, el('img', {src: m.thumb || yt.thumbUrl(m.yt), alt: ''}), el('div', {}, el('b', {}, m.name), el('small', {}, m.channel || ''))),
    c.kind === 'video' ? toggle(t('Silenciar el sonido de este vídeo'), !!c.ytMute, v => set(x => { x.ytMute = v || undefined; }, t('Sonido'))) : null,
    c.kind === 'video' ? sl(t('Volumen'), x => x.volume, (x, v) => { x.volume = v; }, {min: 0, max: 1, step: 0.01, fmt: pct, reset: 1}) : null,
    sl(t('Fundido de entrada del sonido'), x => x.fadeIn || 0, (x, v) => { x.fadeIn = Math.min(v, x.dur); }, {min: 0, max: Math.min(10, c.dur), step: 0.1, fmt: v => v.toFixed(1) + ' s', reset: 0}),
    sl(t('Fundido de salida del sonido'), x => x.fadeOut || 0, (x, v) => { x.fadeOut = Math.min(v, x.dur); }, {min: 0, max: Math.min(10, c.dur), step: 0.1, fmt: v => v.toFixed(1) + ' s', reset: 0}),
    m.ytAlt ? el('p.hint', {}, t('Se usa otra versión: «{n}» (la original no se deja ver fuera de YouTube).', {n: m.ytAlt})) : null,
    el('div.row.wrap', {},
      el('button.btn.small.ghost', {type: 'button', title: t('Canciones parecidas para seguir la mezcla'), onclick: () => { app._ytCol = null; app.setSide('yt'); openSide(app, true); setTimeout(() => app._ytSimilar?.({id: m.yt, title: m.name, thumb: m.thumb}), 60); }}, t('Canciones parecidas')),
      el('button.btn.small.ghost', {type: 'button', title: t('Busca otra subida de la misma canción o vídeo (con letra, audio oficial, directo…)'), onclick: async () => { const ok = await app.ytFallback(m, 150); if (!ok) toast(t('No he encontrado otra versión'), 'info'); }}, t('Probar otra versión')),
      m.ytOrig && m.ytOrig !== m.yt ? el('button.btn.small.ghost', {type: 'button', onclick: () => { m.yt = m.ytOrig; m.thumb = yt.thumbUrl(m.yt); delete m.ytAlt; app.yt.failed.delete(m.yt); app.commit(t('Versión original')); }}, t('Volver a la original')) : null,
      el('button.btn.small.ghost', {type: 'button', onclick: () => app.pickReplace(m.id)}, t('Sustituir por un archivo mío…')),
      el('button.btn.small.ghost', {type: 'button', onclick: () => window.open(yt.watchUrl(m.yt, m.music), '_blank', 'noopener')}, t('Abrir en YouTube'))),
    el('p.hint', {}, t('Se reproduce con el reproductor oficial de YouTube. No se puede exportar a archivo: cámbialo por tu propio archivo para exportarlo.'))));
  // Tiempo exacto (segundos)
  const numIn = (label, val, onSet, min = 0) => { const i = el('input.input.small', {type: 'number', step: 0.01, min, value: (Math.round(val * 100) / 100).toString(), onchange: () => { const v = Math.max(min, +i.value || 0); onSet(v); }}); return el('label.ctl.num', {}, el('div.ctl-top', {}, el('span', {}, label)), i); };
  const md = m?.duration || 0;
  w.append(section(t('Tiempo'),
    el('div.row', {},
      numIn(t('Empieza (s)'), c.start, v => { for (const x of same) x.start = v + (x.start - c.start); app.commit(t('Mover')); }),
      numIn(t('Duración (s)'), c.dur, v => { for (const x of same) { x.dur = Math.max(0.05, v); P.clampClip(app.project, x); } app.commit(t('Recortar')); }, 0.05)),
    c.kind !== 'text' && c.kind !== 'image' ? el('div.row', {},
      numIn(t('Desde el segundo del original'), c.in, v => { for (const x of same) { const lim = md ? md - 0.05 : Infinity; x.in = Math.min(v, lim); P.clampClip(app.project, x); } app.commit(t('Recortar')); }),
      md ? el('div.kv.grow', {}, el('span', {}, t('Original')), el('b', {}, fmtTime(md))) : null) : null,
    el('p.hint', {}, t('Atajos: Q recorta el principio hasta el cabezal y W el final.')),
    (c.kind === 'text' || c.kind === 'image') ? sl(t('Duración'), x => x.dur, (x, v) => { x.dur = v; }, {min: 0.2, max: 30, step: 0.1, fmt: sec}) : null,
    c.kind !== 'text' && c.kind !== 'image' ? el('div', {}, el('div.ctl-top', {}, el('span', {}, t('Velocidad')), el('output', {}, c.speed + '×')),
      el('div.seg.speeds', {}, ...(isYT ? [0.25, 0.5, 0.75, 1, 1.25, 1.5, 2] : [0.25, 0.5, 0.75, 1, 1.25, 1.5, 2, 3, 4]).map(v => el('button', {type: 'button', class: c.speed === v ? 'on' : null, onclick: () => { for (const x of same) app.setSpeed(x, v); }}, v + '×')))) : null,
    c.kind === 'audio' && c.speed !== 1 ? el('p.hint', {}, t('Al cambiar la velocidad del audio también cambia el tono.')) : null));

  if (c.kind === 'video' || c.kind === 'image' || c.kind === 'text') {
    const names = TRANS_NAMES();
    const topts = TRANSITIONS.map(k => [k, names[k]]);
    w.append(section(t('Transiciones'),
      select(t('Entrada'), c.transIn.type, topts, v => set(x => { x.transIn = {...x.transIn, type: v}; }, t('Transición'))),
      sl(t('Duración de entrada'), x => x.transIn.dur, (x, v) => { x.transIn.dur = v; }, {min: 0.05, max: Math.min(4, c.dur), step: 0.05, fmt: sec}),
      select(t('Salida'), c.transOut.type, topts.filter(o => o[0] !== 'cross'), v => set(x => { x.transOut = {...x.transOut, type: v}; }, t('Transición'))),
      sl(t('Duración de salida'), x => x.transOut.dur, (x, v) => { x.transOut.dur = v; }, {min: 0.05, max: Math.min(4, c.dur), step: 0.05, fmt: sec})));
  }

  if (c.kind === 'video' || c.kind === 'image') {
    const tf = c.tf;
    w.append(section(t('Posición y tamaño'),
      segmented([['contain', t('Encajar')], ['cover', t('Rellenar')], ['fill', t('Estirar')]], tf.fit, v => set(x => { x.tf.fit = v; }, t('Encaje'))),
      sl(t('Escala'), x => x.tf.scale, (x, v) => { x.tf.scale = v; }, {min: 0.1, max: 4, step: 0.01, fmt: pct, reset: 1}),
      sl(t('Posición X'), x => x.tf.x, (x, v) => { x.tf.x = v; }, {min: -1, max: 1, step: 0.005, fmt: sgn, reset: 0}),
      sl(t('Posición Y'), x => x.tf.y, (x, v) => { x.tf.y = v; }, {min: -1, max: 1, step: 0.005, fmt: sgn, reset: 0}),
      sl(t('Rotación'), x => x.tf.rot, (x, v) => { x.tf.rot = v; }, {min: -180, max: 180, step: 1, fmt: v => Math.round(v) + '°', reset: 0}),
      sl(t('Opacidad'), x => x.tf.opacity, (x, v) => { x.tf.opacity = v; }, {min: 0, max: 1, step: 0.01, fmt: pct, reset: 1}),
      toggle(t('Espejo'), tf.flipX, v => set(x => { x.tf.flipX = v; }, t('Espejo'))),
      select(t('Movimiento'), tf.kenburns, [['none', t('Quieto')], ['in', t('Acercar')], ['out', t('Alejar')], ['left', t('Izquierda')], ['right', t('Derecha')], ['up', t('Arriba')]], v => set(x => { x.tf.kenburns = v; }, t('Movimiento')))));
    const fx = c.fx; const pn = PRESET_NAMES();
    w.append(section(t('Color'),
      select(t('Filtro'), fx.preset, Object.keys(PRESETS).map(k => [k, pn[k]]), v => set(x => { x.fx.preset = v; }, t('Filtro'))),
      sl(t('Brillo'), x => x.fx.brightness, (x, v) => { x.fx.brightness = v; }, {min: -1, max: 1, step: 0.01, fmt: sgn, reset: 0}),
      sl(t('Contraste'), x => x.fx.contrast, (x, v) => { x.fx.contrast = v; }, {min: -1, max: 1, step: 0.01, fmt: sgn, reset: 0}),
      sl(t('Saturación'), x => x.fx.saturate, (x, v) => { x.fx.saturate = v; }, {min: -1, max: 2, step: 0.01, fmt: sgn, reset: 0}),
      sl(t('Tono'), x => x.fx.hue, (x, v) => { x.fx.hue = v; }, {min: -180, max: 180, step: 1, fmt: v => Math.round(v) + '°', reset: 0}),
      sl(t('Blanco y negro'), x => x.fx.grayscale, (x, v) => { x.fx.grayscale = v; }, {min: 0, max: 1, step: 0.01, fmt: pct, reset: 0}),
      sl(t('Sepia'), x => x.fx.sepia, (x, v) => { x.fx.sepia = v; }, {min: 0, max: 1, step: 0.01, fmt: pct, reset: 0}),
      sl(t('Negativo'), x => x.fx.invert, (x, v) => { x.fx.invert = v; }, {min: 0, max: 1, step: 0.01, fmt: pct, reset: 0})));
    w.append(section(t('Efectos'),
      sl(t('Desenfoque'), x => x.fx.blur, (x, v) => { x.fx.blur = v; }, {min: 0, max: 1, step: 0.01, fmt: pct, reset: 0}),
      sl(t('Viñeta'), x => x.fx.vignette, (x, v) => { x.fx.vignette = v; }, {min: 0, max: 1, step: 0.01, fmt: pct, reset: 0}),
      sl(t('Bandas de cine'), x => x.fx.letterbox, (x, v) => { x.fx.letterbox = v; }, {min: 0, max: 1, step: 0.01, fmt: pct, reset: 0}),
      sl('Glitch', x => x.fx.glitch, (x, v) => { x.fx.glitch = v; }, {min: 0, max: 1, step: 0.01, fmt: pct, reset: 0}),
      sl(t('Temblor'), x => x.fx.shake, (x, v) => { x.fx.shake = v; }, {min: 0, max: 1, step: 0.01, fmt: pct, reset: 0}),
      sl(t('Zoom al pulso'), x => x.fx.beatZoom, (x, v) => { x.fx.beatZoom = v; }, {min: 0, max: 1, step: 0.01, fmt: pct, reset: 0}),
      sl(t('Destello al pulso'), x => x.fx.beatFlash, (x, v) => { x.fx.beatFlash = v; }, {min: 0, max: 1, step: 0.01, fmt: pct, reset: 0})));
    if (c.kind === 'video') w.append(el('div.row.wrap', {},
      m?.hasAudio && !c.link && m.type !== 'youtube' ? el('button.btn.small.ghost', {type: 'button', onclick: () => extractAudio(app, c)}, t('Extraer el audio')) : null,
      c.link ? el('button.btn.small.ghost', {type: 'button', onclick: () => app.unlinkSel()}, t('Separar audio y vídeo')) : null,
      el('button.btn.small.ghost', {type: 'button', onclick: () => dialogs.cutToBeat(app, c)}, t('Cortar al ritmo…'))));
  }

  if (c.kind === 'audio' && isYT) {
    w.append(section(t('Volumen'),
      sl(t('Volumen'), x => x.volume, (x, v) => { x.volume = v; }, {min: 0, max: 1, step: 0.01, fmt: pct, reset: 1}),
      sl(t('Fundido de entrada'), x => x.fadeIn, (x, v) => { x.fadeIn = v; }, {min: 0, max: Math.min(10, c.dur), step: 0.05, fmt: sec, reset: 0}),
      sl(t('Fundido de salida'), x => x.fadeOut, (x, v) => { x.fadeOut = v; }, {min: 0, max: Math.min(10, c.dur), step: 0.05, fmt: sec, reset: 0}),
      el('p.hint', {}, t('Los efectos de sonido, el BPM y la forma de onda no están disponibles con YouTube (su audio no se puede leer).'))));
  }
  if (c.kind === 'audio' && !isYT) {
    const a = c.afx;
    w.append(section(t('Volumen'),
      sl(t('Volumen'), x => gainToDb(x.volume), (x, v) => { x.volume = dbToGain(v); }, {min: -40, max: 12, step: 0.5, fmt: dB, reset: 0}),
      sl(t('Fundido de entrada'), x => x.fadeIn, (x, v) => { x.fadeIn = v; }, {min: 0, max: Math.min(10, c.dur), step: 0.05, fmt: sec, reset: 0}),
      sl(t('Fundido de salida'), x => x.fadeOut, (x, v) => { x.fadeOut = v; }, {min: 0, max: Math.min(10, c.dur), step: 0.05, fmt: sec, reset: 0}),
      sl(t('Panorama'), x => x.afx.pan, (x, v) => { x.afx.pan = v; }, {min: -1, max: 1, step: 0.05, fmt: v => v === 0 ? 'C' : (v < 0 ? 'L ' : 'R ') + Math.round(Math.abs(v) * 100), reset: 0}),
      el('div.row.wrap', {}, el('button.btn.small.ghost', {type: 'button', onclick: () => normalize(app, same)}, t('Normalizar')),
        el('button.btn.small.ghost', {type: 'button', onclick: () => removeSilences(app, c)}, t('Quitar silencios')),
        el('button.btn.small.ghost', {type: 'button', onclick: () => { app.setSide('beat'); app._beatMedia = c.mediaId; renderSide(app); openSide(app, true); if (!app.analysisFor(c.mediaId)) app.analyse(c.mediaId); }}, t('Ritmo / BPM')))));
    w.append(section(t('Ecualizador y filtros'),
      sl(t('Graves'), x => x.afx.eqLow, (x, v) => { x.afx.eqLow = v; }, {min: -15, max: 15, step: 0.5, fmt: dB, reset: 0}),
      sl(t('Medios'), x => x.afx.eqMid, (x, v) => { x.afx.eqMid = v; }, {min: -15, max: 15, step: 0.5, fmt: dB, reset: 0}),
      sl(t('Agudos'), x => x.afx.eqHigh, (x, v) => { x.afx.eqHigh = v; }, {min: -15, max: 15, step: 0.5, fmt: dB, reset: 0}),
      sl(t('Quitar graves (paso alto)'), x => x.afx.highpass, (x, v) => { x.afx.highpass = v < 25 ? 0 : v; }, {min: 0, max: 2000, step: 5, fmt: hz, reset: 0}),
      sl(t('Quitar agudos (paso bajo)'), x => x.afx.lowpass, (x, v) => { x.afx.lowpass = v > 19500 ? 0 : v; }, {min: 200, max: 20000, step: 50, fmt: v => v > 19500 ? t('Apagado') : hz(v), reset: 20000})));
    w.append(section(t('Efectos de audio'),
      sl(t('Reverberación'), x => x.afx.reverb, (x, v) => { x.afx.reverb = v; }, {min: 0, max: 1, step: 0.01, fmt: pct, reset: 0}),
      sl(t('Eco'), x => x.afx.echo, (x, v) => { x.afx.echo = v; }, {min: 0, max: 1, step: 0.01, fmt: pct, reset: 0}),
      sl(t('Tiempo del eco'), x => x.afx.echoTime, (x, v) => { x.afx.echoTime = v; }, {min: 0.05, max: 1.5, step: 0.01, fmt: sec, reset: 0.25}),
      el('button.btn.small.ghost', {type: 'button', onclick: () => { const b = 60 / p.settings.bpm; set(x => { x.afx.echoTime = Math.round(b / 2 * 1000) / 1000; if (!x.afx.echo) x.afx.echo = 0.35; }, t('Eco al ritmo')); }}, t('Eco al ritmo (½ pulso)')),
      sl(t('Distorsión'), x => x.afx.drive, (x, v) => { x.afx.drive = v; }, {min: 0, max: 1, step: 0.01, fmt: pct, reset: 0}),
      toggle(t('Compresor (voz más uniforme)'), a.comp, v => set(x => { x.afx.comp = v; }, t('Compresor'))),
      toggle(t('Efecto teléfono / radio'), a.telephone, v => set(x => { x.afx.telephone = v; }, t('Teléfono'))),
      toggle(t('Reproducir al revés'), a.reverse, v => set(x => { x.afx.reverse = v; }, t('Al revés')))));
  }
  return w;
}

function textControls(app, c, same, set) {
  const T = c.text; const box = el('div');
  const ta = el('textarea.input', {rows: 3, value: T.content, oninput: () => { for (const x of same) x.text.content = ta.value; app.live(); }, onchange: () => app.commit(t('Texto'))});
  const an = ANIM_NAMES();
  const sl = (label, key, o) => slider(label, T[key], {...o, onInput: v => { for (const x of same) x.text[key] = v; app.live(); }, onChange: () => app.commit(label)});
  box.append(section(t('Texto'), ta,
    el('div.row', {}, select(t('Letra'), T.font, [['Outfit', 'Outfit'], ['Unbounded', 'Unbounded'], ['Serif', t('Clásica')], ['Mono', t('Monoespaciada')]], v => set(x => { x.text.font = v; }, t('Letra'))),
      select(t('Grosor'), T.weight, [[400, t('Normal')], [500, t('Media')], [700, t('Negrita')]], v => set(x => { x.text.weight = +v; }, t('Grosor')))),
    sl(t('Tamaño'), 'size', {min: 1.5, max: 30, step: 0.1, fmt: v => v.toFixed(1)}),
    segmented([['left', t('Izq.')], ['center', t('Centro')], ['right', t('Der.')]], T.align, v => set(x => { x.text.align = v; }, t('Alineación'))),
    toggle(t('Mayúsculas'), T.upper, v => set(x => { x.text.upper = v; }, t('Mayúsculas'))),
    sl(t('Espaciado'), 'spacing', {min: -1, max: 6, step: 0.1, fmt: v => v.toFixed(1), reset: 0})));
  box.append(section(t('Color y estilo'),
    el('div.row', {}, color(t('Color'), T.color, (v, fin) => { for (const x of same) x.text.color = v; fin ? app.commit(t('Color')) : app.live(); }),
      color(t('Degradado'), T.color2 || T.color, (v, fin) => { for (const x of same) x.text.color2 = v; fin ? app.commit(t('Color')) : app.live(); })),
    el('div.row.wrap', {}, el('button.btn.small.ghost', {type: 'button', onclick: () => set(x => { x.text.color = '#FFE066'; x.text.color2 = '#FF2E7E'; }, t('Degradado fuego'))}, t('Degradado fuego')),
      el('button.btn.small.ghost', {type: 'button', onclick: () => set(x => { x.text.color2 = ''; }, t('Sin degradado'))}, t('Sin degradado'))),
    sl(t('Contorno'), 'stroke', {min: 0, max: 2, step: 0.05, fmt: v => v.toFixed(2), reset: 0}),
    color(t('Color del contorno'), T.strokeColor, (v, fin) => { for (const x of same) x.text.strokeColor = v; fin ? app.commit(t('Color')) : app.live(); }),
    sl(t('Sombra'), 'shadow', {min: 0, max: 1, step: 0.05, fmt: pct, reset: 0.5}),
    el('div.row', {}, toggle(t('Fondo'), !!T.bg, v => set(x => { x.text.bg = v ? 'rgba(0,0,0,0.55)' : ''; }, t('Fondo'))),
      T.bg ? color(t('Color de fondo'), T.bg.startsWith('#') ? T.bg : '#000000', (v, fin) => { for (const x of same) x.text.bg = v + 'CC'; fin ? app.commit(t('Fondo')) : app.live(); }) : null)));
  box.append(section(t('Posición y animación'),
    sl(t('Horizontal'), 'x', {min: 0, max: 1, step: 0.005, fmt: pct, reset: 0.5}),
    sl(t('Vertical'), 'y', {min: 0, max: 1, step: 0.005, fmt: pct, reset: 0.8}),
    el('div.row.wrap', {}, ...[[t('Arriba'), 0.15], [t('Centro'), 0.5], [t('Abajo'), 0.85]].map(([n, y]) => el('button.btn.small.ghost', {type: 'button', onclick: () => set(x => { x.text.y = y; x.text.x = 0.5; }, t('Posición'))}, n))),
    select(t('Animación de entrada'), T.anim, TEXT_ANIMS.map(k => [k, an[k]]), v => set(x => { x.text.anim = v; }, t('Animación'))),
    select(t('Animación de salida'), T.animOut, TEXT_ANIMS.filter(k => k !== 'type').map(k => [k, an[k]]), v => set(x => { x.text.animOut = v; }, t('Animación')))));
  return box;
}

/* ================= acciones de audio ================= */
export function extractAudio(app, c) {
  const p = app.project; const m = p.media[c.mediaId];
  if (!m?.hasAudio) { toast(t('Este vídeo no tiene sonido')); return; }
  const tr = p.tracks.find(x => x.kind === 'audio' && !x.lock && P.fits(p, x.id, c.start, c.dur)) || P.addTrack(p, 'audio');
  const a = P.makeClip('audio', tr.id, {mediaId: c.mediaId, start: c.start, in: c.in, dur: c.dur, speed: c.speed});
  p.clips.push(a); app.commit(t('Extraer audio')); toast(t('Audio extraído a «{n}»', {n: tr.name}), 'ok');
}

export function normalize(app, list) {
  let n = 0;
  for (const c of list) { const pk = analysis.clipPeak(c); if (pk > 0.001) { c.volume = clamp(0.95 / pk, 0.05, 8); c.afx.gain = 0; n++; } }
  app.commit(t('Normalizar')); toast(n ? t('Volumen normalizado') : t('No hay sonido que normalizar'), n ? 'ok' : 'info');
}

export async function removeSilences(app, c) {
  const regs = analysis.silences(c, {threshold: 0.025, minLen: 0.6});
  if (!regs.length) { toast(t('No se encontraron silencios largos')); return; }
  const ok = await confirm(t('Se encontraron {n} silencios ({s} s en total). ¿Quitarlos y juntar el resto?', {n: regs.length, s: Math.round(regs.reduce((a, r) => a + r[1] - r[0], 0) * 10) / 10}), {ok: t('Quitar silencios')});
  if (!ok) return;
  const p = app.project;
  // corta de atrás hacia delante dejando un margen de 0,12 s
  let pieces = [c];
  for (const [a0, b0] of regs.slice().reverse()) {
    const a = a0 + 0.12, b = b0 - 0.12; if (b - a < 0.2) continue;
    const target = pieces.find(x => a > x.start && b < P.clipEnd(x)); if (!target) continue;
    const right = P.splitClip(p, target, b); P.splitClip(p, target, a);
    const mid = p.clips.find(x => x.trackId === target.trackId && Math.abs(x.start - a) < 1e-6 && x.id !== target.id);
    if (mid) p.clips = p.clips.filter(x => x !== mid);
    if (right) pieces.push(right);
  }
  // juntar
  const list = pieces.filter(x => p.clips.includes(x)).sort((a, b) => a.start - b.start);
  let cur = c.start; for (const x of list) { x.start = cur; cur += x.dur; }
  app.commit(t('Quitar silencios')); toast(t('Silencios quitados'), 'ok');
}
