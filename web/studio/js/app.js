/* ZeroPlayer Studio · controlador principal */
import {$, el, clamp, Emitter, debounce, fmtTime, reportError, uid, isMobile, askPersistentStorage} from './util.js';
import * as P from './project.js';
import * as store from './store.js';
import * as media from './media.js';
import {LiveAudio, beatGrid} from './audio.js';
import {Compositor} from './render.js';
import {Timeline} from './timeline.js';
import * as analysis from './analysis.js';
import * as tel from './telemetry.js';
import {t, applyI18n} from './i18n.js';
import {toast, menu, prompt, confirm, ICONS} from './ui.js';
import * as panels from './panels.js';
import * as dialogs from './dialogs.js';
import * as home from './home.js';
import * as yt from './yt.js';
import {YTLayer, ytErrorText} from './ytlayer.js';
import {Sync} from './sync.js';

export class App extends Emitter {
  constructor() {
    super();
    this.project = null; this.history = new P.History(); this.sel = new Set();
    this.playhead = 0; this.playing = false; this.clipboard = null;
    this.audio = new LiveAudio(); this.comp = new Compositor(); this.sync = new Sync(this);
    this.tap = new analysis.TapTempo();
    this.previewDirty = true; this.sideTab = 'media';
    this.prefs = (() => { try { return JSON.parse(localStorage.getItem('zps.prefs') || '{}'); } catch { return {}; } })();
    this.prefs = {theme: 'dark', previewQ: 1, ...this.prefs};
    this.analysing = new Map();
    this.saveSoon = debounce(() => this.save(), 700);
    this.refreshAudio = debounce(() => { if (this.playing) this.audio.refresh(this.project, id => this.analysisFor(id)); }, 120);
  }

  savePrefs() { try { localStorage.setItem('zps.prefs', JSON.stringify(this.prefs)); } catch {} }
  applyTheme() { document.body.classList.toggle('light', this.prefs.theme === 'light'); document.querySelector('meta[name=theme-color]')?.setAttribute('content', this.prefs.theme === 'light' ? '#F4F5FA' : '#0C0E18'); }

  /* ================= arranque ================= */
  async boot(progress) {
    this.applyTheme();
    document.body.classList.toggle('big-preview', !!this.prefs.bigPreview && !isMobile());
    media.setOnChange(() => { this.timeline?.invalidate(); this.previewDirty = true; this.emit('media'); });
    this.comp.onNeedsDraw = () => { this.previewDirty = true; };
    progress(0.3);
    try { await document.fonts.load('700 20px Outfit'); await document.fonts.load('500 20px Unbounded'); } catch {}
    progress(0.6);
    this.buildShell();
    applyI18n();
    progress(0.85);
    askPersistentStorage();
    this.bindKeys();
    this.loop();
    document.addEventListener('visibilitychange', () => this.bgTick());
    // ¿Viene un código en el enlace? (/studio/#c=ABC234)
    // También /s/CODIGO → ?c=, /v/CODIGO → ?v= (solo ver) y /k/CODIGO → ?k= (copia propia)
    const m = (location.hash + '&' + location.search).match(/[#?&]([cvk])=([A-Za-z0-9-]{6,7})/);
    await home.show(this);
    progress(1);
    if (m) { history.replaceState(null, '', location.pathname); dialogs.openCode(this, m[2], m[1] === 'v' ? 'view' : m[1] === 'k' ? 'copy' : 'edit'); }
    // Pegar enlaces de YouTube en cualquier sitio (fuera de los campos de texto)
    addEventListener('paste', e => {
      const tag = (e.target.tagName || '').toLowerCase(); if (tag === 'input' || tag === 'textarea') return;
      const txt = e.clipboardData?.getData('text') || '';
      if (this.project && !$('#app').hidden && yt.isLink(txt)) { e.preventDefault(); this.addYouTube(yt.parseLinks(txt)); }
    });
  }

  buildShell() {
    this.preview = $('#preview'); this.pg = this.preview.getContext('2d', {alpha: false});
    this.previewTop = $('#previewTop'); this.pgTop = this.previewTop.getContext('2d');
    this.yt = new YTLayer(this, $('#ytLayer'));
    this.yt.onError = async (m, code) => {
      if (await this.ytFallback(m, code)) return;
      toast('YouTube · ' + (m.name || '') + ': ' + ytErrorText(code) + ' — ' + t('Puedes cambiarlo por tu propio archivo (clic derecho en el clip → «Sustituir por un archivo mío…»).'), 'error', 9000);
    };
    this.on('sync', st => panels.syncBadge(this, st));
    this.timeline = new Timeline(this, $('#tlBody'));
    new ResizeObserver(() => this.layoutPreview()).observe($('#previewWrap'));
    panels.buildChrome(this);
  }

  /* ================= proyecto ================= */
  /** Vuelve a una versión guardada (la actual se guarda antes como versión, por si acaso) */
  async restoreSnap(at) {
    const sn = await store.getSnap(this.project.id, at); if (!sn) return;
    await this.snapMaybe(t('Antes de volver a una versión'), true);
    const data = P.normalize(JSON.parse(sn.json));
    data.id = this.project.id; data.cloud = this.project.cloud;
    await this.replaceProject(data);
    this.history.reset(this.project); this.commit(t('Volver a una versión'));
    toast(t('Proyecto devuelto a la versión de {d}', {d: new Date(at).toLocaleString()}), 'ok', 3500);
  }

  async openProject(rec) {
    this._snapAt = 0; this._snapJson = null; this._snapOpen = null;
    this.closeProjectState();
    const p = P.normalize(rec.data || rec);
    this.project = p; this.history.reset(p); this.sel.clear(); this.playhead = 0;
    $('#home').hidden = true; $('#app').hidden = false; document.body.classList.add('editing');
    tel.crumb('abrir proyecto');
    await Promise.all(Object.values(p.media).map(m => media.ensureLoaded(m).catch(reportError)));
    this.layoutPreview(); this.timeline.resize(); this.timeline.renderHeads();
    if (P.projectDuration(p) > 0) this.timeline.fit();
    this.refreshAll();
    this.setSide(this.sideTab);
    this.sync.attach();
    this.checkYouTubeDurations();
    if (!localStorage.getItem('zps.onboarded')) dialogs.onboarding(this);
  }

  async newProject(opts) {
    const p = P.newProject(opts);
    p.name = opts.name || t('Proyecto sin título');
    await this.persist(p);
    await this.openProject({data: p});
    this.timeline.pps = isMobile() ? 30 : 60; this.timeline.invalidate();
  }

  closeProjectState() {
    this.pause();
    if (this.project) { this.save(); if (this.sync.dirty) this.sync.push(); }
    this.comp.dispose(); this.yt.clear(); this.project = null; this.sel.clear();
  }

  /** Sustituye el contenido del proyecto abierto (al traer cambios de la nube) */
  async replaceProject(p) {
    if (this.project) await this.snapMaybe(p.lastBy ? t('Antes de los cambios de {d}', {d: p.lastBy}) : t('Antes de traer cambios'), true);
    const keepT = this.playhead, wasPlaying = this.playing; this.pause();
    this.comp.dispose(); this.yt.clear();
    this.project = p; this.history.reset(p); this.cleanSel();
    await Promise.all(Object.values(p.media).map(m => media.ensureLoaded(m).catch(reportError)));
    await this.save();
    this.playhead = Math.min(keepT, this.duration()); this.layoutPreview(); this.timeline.renderHeads(); this.refreshAll();
    if (wasPlaying) this.play();   // si estaba sonando, sigue (p. ej. al llegar cambios de otro dispositivo)
  }

  /** Guarda una copia del proyecto abierto como proyecto aparte (sin enlace a la nube) */
  async saveCopy() {
    const c = JSON.parse(JSON.stringify(this.project)); c.id = uid('p'); c.name = c.name + ' (' + t('copia') + ')'; delete c.cloud; c.created = Date.now();
    await this.persist(c); toast(t('Copia guardada: {n}', {n: c.name}), 'ok');
  }

  async goHome() {
    this.closeProjectState();
    media.forgetAll();
    $('#app').hidden = true; document.body.classList.remove('editing');
    await home.show(this);
  }

  async persist(p) {
    p.updated = Date.now();
    let size = 0; for (const m of Object.values(p.media)) size += m.size || 0;
    const rec = {id: p.id, name: p.name, created: p.created, updated: p.updated, duration: P.projectDuration(p), size, aspect: p.settings.aspect, thumb: this.thumbFor(p), data: p};
    await store.putProject(rec);
  }

  async save() {
    if (!this.project) return;
    try { await this.persist(this.project); this.setSaveState('saved'); this.snapMaybe(); }
    catch (e) { reportError(e, 'save'); this.setSaveState('error'); toast(t('No se pudo guardar: falta espacio en el dispositivo'), 'error', 6000); }
  }

  /** Versión automática cada 5 minutos de trabajo (si algo ha cambiado) */
  async snapMaybe(label = '', force = false) {
    const p = this.project; if (!p) return;
    try {
      const c = {...p}; delete c.cloud; const json = JSON.stringify(c);
      const now = Date.now();
      if (json === this._snapJson) return;                                   // nada nuevo desde la última versión
      if (!this._snapAt) { this._snapAt = now; this._snapJson = json; this._snapOpen = json; if (!force) return; }   // al abrir: solo se apunta
      // al primer cambio de verdad se guarda cómo estaba al abrirlo
      if (this._snapOpen && json !== this._snapOpen) { const o = this._snapOpen; this._snapOpen = null; await store.addSnap(p.id, o, t('Al abrir el proyecto')); }
      if (!force && now - this._snapAt < 300000) return;                     // como mucho una cada 5 minutos
      this._snapAt = now; this._snapJson = json;
      await store.addSnap(p.id, json, label);
    } catch {}
  }

  setSaveState(s) { const n = $('#saveState'); if (!n) return; n.dataset.s = s; n.textContent = {saving: t('Guardando…'), saved: t('Guardado'), error: t('Sin guardar')}[s] || ''; }

  thumbFor(p) {
    try {
      // proyecto solo con YouTube: el lienzo sale negro, así que se usa la portada del primer vídeo
      const vis = p.clips.filter(c => c.kind === 'video' || c.kind === 'image');
      if (vis.length && vis.every(c => p.media[c.mediaId]?.type === 'youtube')) {
        const first = vis.sort((a, b) => a.start - b.start)[0]; const m = p.media[first.mediaId];
        if (m?.thumb) return m.thumb;
      }
      if (!this.preview || this.project !== p || !this.preview.width) return this._lastThumb || null;
      const c = document.createElement('canvas'); const w = 240; const h = Math.round(w * p.settings.height / p.settings.width);
      c.width = w; c.height = Math.min(h, 427); c.getContext('2d').drawImage(this.preview, 0, 0, c.width, c.height);
      return (this._lastThumb = c.toDataURL('image/jpeg', 0.7));
    } catch { return null; }
  }

  /** Llamar tras cada cambio "definitivo" (entra en deshacer y se guarda) */
  commit(label) {
    if (!this.project) return;
    if (this.history.commit(this.project, label)) { this.setSaveState('saving'); this.saveSoon(); this.sync.changed(); }
    this.refreshAll();
    this.refreshAudio();
  }
  /** Cambio en curso (arrastrando): solo redibuja */
  live() { this.previewDirty = true; this.timeline.invalidate(); this.emit('live'); }

  refreshAll() {
    this.previewDirty = true; this.timeline.invalidate(); this.timeline.renderHeads();
    this.updateBeatsForEffects();
    panels.refresh(this);
    $('#projName').value = this.project?.name || '';
    $('#emptyAdd').hidden = !!this.project?.clips.length;
    $('#btnUndo').disabled = !this.history.canUndo; $('#btnRedo').disabled = !this.history.canRedo;
  }

  undo() { const l = this.history.undo(this.project); if (l) { this.cleanSel(); this.refreshAll(); this.saveSoon(); this.sync.changed(); toast(t('Deshecho') + (l.trim() ? ': ' + l : ''), 'info', 1400); this.refreshAudio(); } }
  redo() { const l = this.history.redo(this.project); if (l) { this.cleanSel(); this.refreshAll(); this.saveSoon(); this.sync.changed(); toast(t('Rehecho') + (l.trim() ? ': ' + l : ''), 'info', 1400); this.refreshAudio(); } }
  cleanSel() { for (const id of [...this.sel]) if (!this.project.clips.find(c => c.id === id)) this.sel.delete(id); }

  duration() { return this.project ? P.projectDuration(this.project) : 0; }
  clip(id) { return this.project.clips.find(c => c.id === id); }
  selected() { return [...this.sel].map(id => this.clip(id)).filter(Boolean); }
  trackOfClip(c) { return this.project.tracks.find(t => t.id === c.trackId); }

  select(ids) { this.sel = new Set(ids); this.timeline.invalidate(); panels.refreshInspector(this); this.emit('select'); }
  toggleSel(id) { this.sel.has(id) ? this.sel.delete(id) : this.sel.add(id); this.select([...this.sel]); }
  openClip(c) { this.select([c.id]); panels.openInspector(this, true); }
  openClipIfMobile(c) { if (isMobile()) { this.select(P.linkedOf(this.project, c).map(z => z.id)); } }
  toast(m) { toast(m); }
  toastLocked() { toast(t('La pista está bloqueada')); }

  /* ================= reproducción ================= */
  async play() {
    if (!this.project || this.playing) return;
    const d = this.duration();
    if (this.project.loop.on && (this.playhead < this.project.loop.a || this.playhead >= this.project.loop.b)) this.playhead = this.project.loop.a;
    else if (this.playhead >= d - 0.02 && d > 0) this.playhead = 0;
    this.playing = true; this.updatePlayBtn();
    // Dentro del mismo toque/clic: los navegadores (sobre todo en móvil) solo dejan sonar a YouTube si arranca aquí
    try { this.yt.kick(this.project, this.playhead); } catch {}
    tel.crumb('play');
    try { await this.audio.play(this.project, this.playhead, id => this.analysisFor(id)); }
    catch (e) { reportError(e, 'play'); this.playing = false; this.updatePlayBtn(); toast(t('No se pudo reproducir el audio'), 'error'); }
  }
  pause() {
    if (!this.playing) return;
    this.playhead = this.audio.position(); this.audio.stop(); this.playing = false;
    this.comp.sync(this.project, this.playhead, false);
    this.updatePlayBtn(); this.previewDirty = true; this.timeline.invalidate();
  }
  toggle() { this.playing ? this.pause() : this.play(); }
  seek(tm, scrub = false) {
    tm = Math.max(0, tm || 0);
    this.playhead = tm; this.previewDirty = true; this.timeline.invalidate();
    if (this.playing && !scrub) this.audio.play(this.project, tm, id => this.analysisFor(id));
    else if (this.playing && scrub) { this.audio.stop(); this.playing = false; this.updatePlayBtn(); }
    // En pausa: YouTube enseña el fotograma de ese momento; al arrastrar el cabezal, además suena (como en un editor)
    if (!this.playing) { this.yt?.scrub(scrub); if (scrub) this.scrubSound(tm); }
    this.updateTime();
  }
  /** Trocito de sonido de tus archivos en el punto donde arrastras el cabezal */
  scrubSound(tm) {
    const now = performance.now(); if (now - (this._scrubAt || 0) < 70) return; this._scrubAt = now;
    if (!this.project.clips.some(c => c.kind === 'audio' && this.project.media[c.mediaId]?.type !== 'youtube' && tm >= c.start && tm < P.clipEnd(c))) return;
    this.audio.play(this.project, tm, id => this.analysisFor(id), {scrub: true, to: tm + 0.16}).then(() => {
      clearTimeout(this._scrubStop); this._scrubStop = setTimeout(() => { if (!this.playing) this.audio.stop(); }, 200);
    }).catch(() => {});
  }
  updatePlayBtn() { const b = $('#btnPlay'); if (b) { b.innerHTML = this.playing ? ICONS.pause : ICONS.play; b.setAttribute('aria-label', this.playing ? t('Pausa') : t('Reproducir')); } document.body.classList.toggle('is-playing', this.playing); }
  updateTime() { const n = $('#timeNow'); if (n) n.textContent = fmtTime(this.playhead); const d = $('#timeDur'); if (d) d.textContent = fmtTime(this.duration()); this.updateBeatReadout(); }

  updateBeatReadout() {
    const n = $('#beatNow'); if (!n || !this.project) return;
    const bs = beatGrid(this.project, 0, this.playhead + 0.001, id => this.analysisFor(id));
    const ts = this.project.settings.timeSig || 4;
    if (!bs.length) { n.textContent = '1.1'; return; }
    let bar = 0, beat = 0;
    for (const b of bs) { if (b.down) { bar++; beat = 1; } else beat++; }
    n.textContent = Math.max(1, bar) + '.' + clamp(beat, 1, ts);
    const last = bs[bs.length - 1];
    const dot = $('#beatDot'); if (dot) dot.classList.toggle('on', this.playing && this.playhead - last.t < 0.09), dot.classList.toggle('down', !!last.down);
  }

  loop() {
    requestAnimationFrame(() => this.loop());
    this.tick();
  }
  /** Con la pestaña en segundo plano el navegador para requestAnimationFrame: se sigue a un ritmo lento
   *  para que el bucle A-B, el final de los clips y YouTube vayan a la par */
  bgTick() {
    clearInterval(this._bg);
    if (document.visibilityState === 'hidden') this._bg = setInterval(() => { if (this.playing) this.tick(); }, 250);
  }
  tick() {
    const p = this.project; if (!p) return;
    try {
      if (this.playing) {
        let tm = this.audio.position();
        const d = this.duration();
        if (p.loop.on && tm >= p.loop.b) { tm = p.loop.a; this.audio.play(p, tm, id => this.analysisFor(id)); }
        else if (!p.loop.on && tm >= d && !this.recording) { this.pause(); this.playhead = d; this.updateTime(); return; }
        this.playhead = tm;
        this.comp.sync(p, tm, true);
        this.drawPreview(tm);
        this.timeline.follow(tm);
        this.updateTime();
        panels.meters(this);
      } else if (this.previewDirty) {
        this.previewDirty = false;
        this.comp.sync(p, this.playhead, false);
        this.drawPreview(this.playhead);
        this.updateTime();
      }
    } catch (e) { reportError(e, 'loop'); }
  }

  layoutPreview() {
    const wrap = $('#previewWrap'); if (!wrap || !this.project) return;
    const r = wrap.getBoundingClientRect(); const {width, height} = this.project.settings;
    const k = Math.min(r.width / width, r.height / height);
    const w = Math.max(10, Math.floor(width * k)), h = Math.max(10, Math.floor(height * k));
    this.preview.style.width = w + 'px'; this.preview.style.height = h + 'px';
    const q = this.prefs.previewQ || 1; const d = Math.min(2, devicePixelRatio || 1);
    const cw = Math.min(width, Math.round(w * d * q)), ch = Math.round(cw * height / width);
    if (this.preview.width !== cw || this.preview.height !== ch) { this.preview.width = cw; this.preview.height = ch; this.previewTop.width = cw; this.previewTop.height = ch; }
    requestAnimationFrame(() => {
      const r = this.preview.getBoundingClientRect(), pr = wrap.getBoundingClientRect();
      Object.assign(this.previewTop.style, {left: (r.left - pr.left) + 'px', top: (r.top - pr.top) + 'px', width: r.width + 'px', height: r.height + 'px'});
      this.yt.place(this.preview); this.previewDirty = true;
    });
    this.previewDirty = true;
  }

  drawPreview(tm) {
    const W = this.preview.width, H = this.preview.height, onError = e => reportError(e, 'render');
    this.comp.draw(this.pg, this.project, tm, W, H, {layer: 'base', onError});
    this.comp.draw(this.pgTop, this.project, tm, W, H, {layer: 'top', onError});
    this.yt.sync(this.project, tm, this.playing);
  }

  updateBeatsForEffects() {
    const p = this.project; if (!p) return;
    const need = p.clips.some(c => c.fx && (c.fx.beatZoom || c.fx.beatFlash));
    this.comp.beats = need ? beatGrid(p, 0, this.duration() + 1, id => this.analysisFor(id)).map(b => b.t) : [];
  }

  /* ================= ritmo ================= */
  analysisFor(mediaId) { return this.project?.analysis?.[mediaId] || null; }

  async analyse(mediaId, {quiet = false} = {}) {
    if (this.analysing.has(mediaId)) return this.analysing.get(mediaId);
    const m = this.project.media[mediaId]; if (!m) return null;
    tel.crumb('analizar ritmo');
    const job = (async () => {
      try {
        const r = await analysis.analyse(mediaId, {timeSig: this.project.settings.timeSig, onProgress: u => this.emit('analysis-progress', mediaId, u)});
        this.project.analysis[mediaId] = r;
        this.saveSoon(); this.timeline.invalidate(); this.updateBeatsForEffects();
        if (!quiet) toast(t('Ritmo detectado: {bpm} BPM · {key}', {bpm: Math.round(r.bpm * 10) / 10, key: r.key}), 'ok');
        this.emit('analysis', mediaId);
        return r;
      } catch (e) { reportError(e, 'analysis'); toast(t('No se pudo analizar el ritmo') + ': ' + e.message, 'error'); return null; }
      finally { this.analysing.delete(mediaId); panels.refresh(this); }
    })();
    this.analysing.set(mediaId, job); panels.refresh(this);
    return job;
  }

  gridBeats(t0, t1) { return this.project ? beatGrid(this.project, t0, t1, id => this.analysisFor(id)) : []; }

  /** Banderitas en la regla: partes de canción y cambios de tempo de los audios analizados */
  songFlags(t0, t1) {
    const out = [];
    for (const c of this.project.clips) {
      if (c.kind !== 'audio') continue; const an = this.analysisFor(c.mediaId); if (!an) continue;
      const map = x => c.start + (x - c.in) / c.speed;
      for (const s of an.sections) { const tm = map(s.t); if (tm >= c.start && tm <= P.clipEnd(c) && tm >= t0 - 1 && tm <= t1) out.push({t: tm, color: s.type === 'drop' ? '#ff4d8d' : s.type === 'up' ? '#5df2b0' : '#7C8CFF', label: s.type === 'drop' ? 'DROP' : s.type === 'up' ? '▲' : '▼'}); }
      for (const ch of an.tempoChanges) { const tm = map(ch.t); if (tm >= c.start && tm <= P.clipEnd(c) && tm >= t0 - 1 && tm <= t1) out.push({t: tm, color: '#4CC9F0', label: Math.round(ch.to) + ' BPM'}); }
    }
    const seen = new Set();   // la misma canción en dos pistas no repite banderas
    return out.filter(f => { const k = f.label + '@' + f.t.toFixed(1); if (seen.has(k)) return false; seen.add(k); return true; });
  }

  snapPoints(exclude) {
    const pts = [0];
    for (const c of this.project.clips) if (!exclude.has(c.id)) pts.push(c.start, P.clipEnd(c));
    for (const m of this.project.markers) pts.push(m.t);
    const tl = this.timeline; const beats = this.gridBeats(Math.max(0, tl.time(0)), tl.time(tl.W));
    const beatPx = beats.length > 1 ? (beats[1].t - beats[0].t) * tl.pps : 0;
    for (const b of beats) if (b.down || beatPx > 14) pts.push(b.t);
    // pulsos de los audios analizados
    for (const c of this.project.clips) {
      if (c.kind !== 'audio' || exclude.has(c.id)) continue; const an = this.analysisFor(c.mediaId); if (!an) continue;
      for (const b of an.beats) { const tm = c.start + (b - c.in) / c.speed; if (tm >= c.start && tm <= P.clipEnd(c)) pts.push(tm); }
    }
    return pts;
  }

  /* ================= medios ================= */
  async importFiles(files, opts = {}) {
    if (!this.project) return;
    if (typeof files === 'string') { const l = yt.parseLinks(files); if (l.length) return this.addYouTube(l, {at: opts.at}); toast(t('No hay enlaces de YouTube en el texto'), 'error'); return; }
    const list = [...files].filter(f => media.kindOf(f));
    if (!list.length) { toast(t('Formato no compatible'), 'error'); return; }
    store.persist();
    let at = opts.at ?? null;
    const added = [];
    for (const f of list) {
      if (!(await store.hasRoom(f.size))) { toast(t('No queda espacio en este dispositivo para «{n}». Borra proyectos que ya no uses (o expórtalos a .zpstudio y bórralos) y vuelve a probar.', {n: f.name}), 'error', 9000); continue; }
      const tt = toast(t('Importando {n}…', {n: f.name}), 'info', 60000);
      try {
        tel.crumb('importar ' + media.kindOf(f));
        const info = await media.importFile(f);
        this.project.media[info.id] = info;
        added.push(info);
        if (opts.addToTimeline !== false) {
          const cs = this.addMediaToTimeline(info.id, {at: at ?? (opts.atPlayhead ? this.playhead : null), trackIndex: opts.trackIndex, commit: false, mode: opts.mode});
          if (cs?.length && at != null) at = Math.max(...cs.map(P.clipEnd));
        }
        if (info.type === 'audio' && info.duration > 8) this.analyse(info.id, {quiet: true});
      } catch (e) {
        if (e?.name === 'QuotaExceededError' || /quota/i.test(e?.message || '')) toast(t('No queda espacio en este dispositivo para «{n}». Borra proyectos que ya no uses (o expórtalos a .zpstudio y bórralos) y vuelve a probar.', {n: f.name}), 'error', 9000);
        else { reportError(e, 'import'); toast(e.message || t('No se pudo importar'), 'error', 5000); }
      }
      finally { tt.remove(); }
    }
    if (added.length) { this.commit(t('Importar')); this.save(); toast(added.length === 1 ? t('Añadido: {n}', {n: added[0].name}) : t('{n} archivos añadidos', {n: added.length}), 'ok'); }
    if (P.projectDuration(this.project) > 0 && this.timeline.pps * P.projectDuration(this.project) < 100) this.timeline.fit();
    return added;
  }

  /** Coloca un medio en la línea de tiempo. mode: 'both' | 'video' | 'audio' */
  addMediaToTimeline(mediaId, {at = null, trackIndex = -1, commit = true, mode = 'both'} = {}) {
    const p = this.project; const m = p.media[mediaId]; if (!m) return;
    const tracks = p.tracks;
    const pick = (kind) => {
      const hinted = trackIndex >= 0 && tracks[trackIndex]?.kind === kind && !tracks[trackIndex].lock ? tracks[trackIndex] : null;
      return hinted || tracks.find(tr => tr.kind === kind && !tr.lock) || P.addTrack(p, kind);
    };
    const isYT = m.type === 'youtube';
    const out = []; const link = m.type === 'video' && m.hasAudio && mode === 'both' ? uid('l') : null;
    const dur = m.type === 'image' ? 4 : m.duration || (isYT ? 10 : 4);
    const wantV = (m.type === 'video' && mode !== 'audio') || m.type === 'image' || (isYT && mode !== 'audio');
    const wantA = m.type === 'audio' || (m.type === 'video' && m.hasAudio && mode !== 'video') || (isYT && mode === 'audio');
    let vt = wantV ? pick('video') : null, atr = wantA ? pick('audio') : null;
    let start = at ?? 0;
    if (at == null) { start = Math.max(vt ? P.freeSpot(p, vt.id, 0, 0.001) : 0, atr && !vt ? P.freeSpot(p, atr.id, 0, 0.001) : 0); if (vt) start = Math.max(start, ...p.clips.filter(c => c.trackId === vt.id).map(P.clipEnd), 0); }
    const findTrack = (tr, kind) => {   // si choca, busca otra pista de ese tipo o crea una
      if (P.fits(p, tr.id, start, dur)) return tr;
      const other = tracks.find(x => x.kind === kind && !x.lock && P.fits(p, x.id, start, dur));
      return other || P.addTrack(p, kind);
    };
    const extra = isYT ? {ytGuess: !m.duration || undefined, ...(mode === 'video' ? {ytMute: true} : {})} : {};
    if (vt) { vt = findTrack(vt, 'video'); out.push(P.makeClip(m.type === 'image' ? 'image' : 'video', vt.id, {mediaId, start, dur, link, ...extra})); }
    if (atr) { atr = findTrack(atr, 'audio'); out.push(P.makeClip('audio', atr.id, {mediaId, start, dur, link, ...extra})); }
    p.clips.push(...out);
    if (commit) { this.commit(t('Añadir')); }
    this.timeline.renderHeads(); this.live();
    this.select(out.map(c => c.id));
    return out;
  }

  removeMedia(id) {
    const p = this.project; const used = p.clips.filter(c => c.mediaId === id);
    const go = () => { p.clips = p.clips.filter(c => c.mediaId !== id); delete p.media[id]; delete p.analysis[id]; this.cleanSel(); this.commit(t('Quitar archivo')); this.save(); };
    if (used.length) return confirm(t('Este archivo se usa en {n} clips. ¿Quitarlo del proyecto?', {n: used.length}), {danger: true, ok: t('Quitar')}).then(ok => ok && go());
    go();
  }

  /* ================= YouTube ================= */
  /** Añade vídeos de YouTube / YouTube Music. v: {id, title, channel, thumb, duration, music}. mode: 'both' | 'video' | 'audio' */
  async addYouTube(list, {at = null, mode = null, toTimeline = true} = {}) {
    const p = this.project; if (!p) return [];
    const out = []; let first = null;
    for (const v0 of list) {
      let v = {...v0};
      if (!v.title || !v.duration) { const i = await yt.info(v.id); v = {...i, ...Object.fromEntries(Object.entries(v).filter(([, x]) => x))}; }
      if (v.embeddable === false) { toast(t('«{n}»: su dueño no permite verlo fuera de YouTube', {n: v.title || v.id}), 'error', 6000); continue; }
      let m = Object.values(p.media).find(x => x.type === 'youtube' && x.yt === v.id);
      if (!m) { m = yt.makeMedia(v); p.media[m.id] = m; }
      out.push(m);
      tel.crumb('youtube ' + (v.music ? 'music' : 'video'));
      if (toTimeline) {
        const md = mode || (v.music ? 'audio' : 'both');
        // sin posición: se pone a continuación del último clip de la pista (como en CapCut)
        const cs = this.addMediaToTimeline(m.id, {at, mode: md, commit: false});
        // enlace con minuto (…&t=90): el clip empieza en ese segundo del vídeo
        if (v.start > 0 && cs?.length) for (const c of cs) { c.in = v.start; if (m.duration > v.start) c.dur = Math.max(0.5, m.duration - v.start); }
        if (cs?.length) { at = Math.max(...cs.map(P.clipEnd)); first ??= Math.min(...cs.map(c => c.start)); }
        // transición automática con el clip anterior (si está activada en el panel de YouTube)
        const au = this.prefs.autoTrans;
        if (au?.on && cs?.length) for (const c of cs) {
          const prev = p.clips.find(x => x !== c && x.trackId === c.trackId && Math.abs(P.clipEnd(x) - c.start) < 0.06);
          if (prev) dialogs.applyCutTransition(p, prev, c, au.type || 'cross', au.dur || 1, true);
        }
      }
    }
    if (out.length) {
      this.commit(t('Añadir de YouTube')); this.save(); this.checkYouTubeDurations();
      // lleva el cabezal al principio de lo añadido para poder recortarlo enseguida (Q / W)
      if (first != null && !this.playing) { this.seek(first); this.timeline.follow(first); }
    }
    return out;
  }

  /** Un vídeo de YouTube que no se deja insertar (error 101/150/153): busca otra versión de la misma canción
   *  (vídeo con letra, audio oficial «Topic», directo…) y la pone en su lugar, manteniendo los recortes. */
  async ytFallback(m, code) {
    m = this.project?.media[m?.id];
    if (![101, 150, 153].includes(code) || !m || m.type !== 'youtube') return false;
    m.ytTried ||= [m.ytOrig || m.yt]; m.ytOrig ||= m.yt;
    if (m.ytTried.length >= 4 || this._ytFb?.has(m.id)) return false;
    (this._ytFb ||= new Set()).add(m.id);
    try {
      const q = (m.name || '').replace(/\((official|oficial)[^)]*\)|\[(official|oficial)[^\]]*\]/ig, '').trim() + ' ' + (m.channel || '').split(' · ')[0];
      const r = await yt.search(q.trim());
      const all = [...r.songs, ...r.videos].filter(x => !m.ytTried.includes(x.id));
      const norm = x => (x || '').toLowerCase().normalize('NFD').replace(/[^a-z0-9 ]/g, ' ').split(/\s+/).filter(w => w.length > 2);
      const want = new Set(norm(m.name));
      const score = x => { const w = norm(x.title); let hit = 0; for (const k of w) if (want.has(k)) hit++; const dd = m.duration && x.duration ? Math.abs(m.duration - x.duration) : 5; return hit * 3 - Math.min(dd, 30) / 3 + (x.video ? 0 : 1); };
      const best = all.filter(x => !m.duration || !x.duration || Math.abs(m.duration - x.duration) < 25).sort((a, b) => score(b) - score(a))[0];
      if (!best) return false;
      const oldName = m.name;
      m.ytTried.push(best.id); m.yt = best.id; m.thumb = best.thumb || yt.thumbUrl(best.id); m.ytAlt = best.title;
      this.yt.failed.delete(best.id);
      this.commit(t('Otra versión de YouTube')); this.save();
      toast(t('«{a}» no se deja ver fuera de YouTube. Lo he cambiado por otra versión: «{b}».', {a: oldName, b: best.title}), 'info', 7000);
      tel.crumb('youtube alternativa');
      return true;
    } catch { return false; }
    finally { this._ytFb.delete(m.id); }
  }

  /** Cuando el reproductor conoce la duración real de un vídeo de YouTube */
  ytDuration(mediaId, d) {
    const m = this.project?.media[mediaId]; if (!m || !(d > 0)) return;
    if (Math.abs((m.duration || 0) - d) < 0.5) return;
    const had = m.duration; m.duration = d;
    const p = this.project; let changedClips = false;
    for (const c of [...p.clips].sort((a, b) => a.start - b.start)) {
      if (c.mediaId !== mediaId || !(c.ytGuess || !had)) continue;
      changedClips = true;
      const oldEnd = P.clipEnd(c);
      c.dur = Math.max(0.5, (d - c.in) / c.speed); delete c.ytGuess;
      const delta = P.clipEnd(c) - oldEnd;
      // lo que se puso detrás contando con la duración provisional se corre para que no se monte encima
      if (Math.abs(delta) > 0.01) for (const x of p.clips) if (x !== c && x.trackId === c.trackId && x.start >= oldEnd - 0.02) x.start = Math.max(0, x.start + delta);
      if (Math.abs(delta) > 0.01 && c.link) for (const l of p.clips) if (l !== c && l.link === c.link) { const le = P.clipEnd(l); l.dur = c.dur; delete l.ytGuess; for (const x of p.clips) if (x !== l && x.trackId === l.trackId && x.start >= le - 0.02) x.start = Math.max(0, x.start + delta); }
    }
    this.history.reset(this.project); this.refreshAll(); this.saveSoon();
    if (changedClips) this.sync.changed();   // si solo se ha sabido la duración, no hace falta subir nada
  }

  /** Vídeos de YouTube sin duración conocida: la pregunta al reproductor oficial */
  async checkYouTubeDurations() {
    for (const m of Object.values(this.project?.media || {})) {
      if (m.type !== 'youtube' || m.duration > 0 || m._probing) continue;
      m._probing = true;
      yt.probeDuration(m.yt).then(d => { delete m._probing; if (d > 0) this.ytDuration(m.id, d); else if (d < 0) toast(t('«{n}» no se puede reproducir fuera de YouTube', {n: m.name}), 'error', 6000); });
    }
  }

  /** Cambia un medio (p. ej. de YouTube) por un archivo propio, manteniendo recortes y efectos */
  async replaceMedia(oldId, file) {
    const p = this.project; const old = p.media[oldId]; if (!old) return;
    const tt = toast(t('Importando {n}…', {n: file.name}), 'info', 60000);
    try {
      const info = await media.importFile(file);
      p.media[info.id] = info;
      for (const c of p.clips) if (c.mediaId === oldId) {
        c.mediaId = info.id; delete c.ytMute;
        if (c.kind === 'video' && info.type === 'audio') c.kind = 'audio';
        if (c.kind === 'video' && info.type === 'image') c.kind = 'image';
        if (c.kind === 'audio' && !c.afx) c.afx = P.defaultAfx();
        if (c.kind !== 'audio' && !c.fx) { c.fx = P.defaultFx(); c.tf = P.defaultTf(); }
        if (info.duration && c.kind !== 'image') c.dur = Math.min(c.dur, Math.max(0.1, (info.duration - c.in) / c.speed));
      }
      delete p.media[oldId]; delete p.analysis[oldId];
      this.commit(t('Sustituir por archivo')); this.save();
      if (info.type !== 'image' && info.hasAudio && info.duration > 8) this.analyse(info.id, {quiet: true});
      toast(t('Sustituido por «{n}»', {n: info.name}), 'ok');
    } catch (e) { reportError(e, 'replaceMedia'); toast(e.message, 'error', 6000); }
    finally { tt.remove(); }
  }

  pickReplace(oldId) {
    const inp = $('#fileInput'); inp.value = '';
    inp.onchange = () => { if (inp.files[0]) this.replaceMedia(oldId, inp.files[0]); };
    inp.click();
  }

  hasYouTube(from = 0, to = Infinity) {
    const p = this.project;
    return p.clips.some(c => p.media[c.mediaId]?.type === 'youtube' && P.clipEnd(c) > from && c.start < to);
  }

  /* ================= edición ================= */
  splitAtPlayhead() {
    const tm = this.playhead; const p = this.project;
    let targets = this.selected().filter(c => tm > c.start && tm < P.clipEnd(c));
    if (!targets.length) targets = p.clips.filter(c => tm > c.start && tm < P.clipEnd(c) && !this.trackOfClip(c)?.lock);
    if (!targets.length) { toast(t('Coloca el cabezal sobre un clip para cortarlo')); return; }
    const links = new Map(); const newIds = [];
    for (const c of targets) {
      const b = P.splitClip(p, c, tm);
      if (b) { newIds.push(b.id); if (c.link) { if (!links.has(c.link)) links.set(c.link, uid('l')); b.link = links.get(c.link); } }
    }
    tel.crumb('dividir');
    this.commit(t('Dividir'));
    if (newIds.length) this.select(newIds);
  }

  deleteSel(ripple = false) {
    ripple = ripple || !!this.project.settings.ripple;
    const ids = [...this.sel]; if (!ids.length) return;
    const locked = ids.some(id => this.trackOfClip(this.clip(id))?.lock); if (locked) { this.toastLocked(); return; }
    if (ripple) P.rippleDelete(this.project, ids); else this.project.clips = this.project.clips.filter(c => !this.sel.has(c.id));
    this.sel.clear(); this.commit(ripple ? t('Eliminar y cerrar hueco') : t('Eliminar'));
  }

  duplicateSel() {
    const list = this.selected(); if (!list.length) return;
    const end = Math.max(...list.map(P.clipEnd)), start = Math.min(...list.map(c => c.start));
    const links = new Map(); const out = [];
    for (const c of list) {
      const d = JSON.parse(JSON.stringify(c)); d.id = uid('c'); d.start = c.start + (end - start);
      if (c.link) { if (!links.has(c.link)) links.set(c.link, uid('l')); d.link = links.get(c.link); }
      if (!P.fits(this.project, d.trackId, d.start, d.dur)) { const kind = this.trackOfClip(c).kind; const tr = this.project.tracks.find(x => x.kind === kind && P.fits(this.project, x.id, d.start, d.dur)) || P.addTrack(this.project, kind); d.trackId = tr.id; }
      out.push(d);
    }
    this.project.clips.push(...out); this.commit(t('Duplicar')); this.select(out.map(c => c.id));
  }

  copySel() { const l = this.selected(); if (!l.length) return; this.clipboard = JSON.parse(JSON.stringify(l)); toast(t('Copiado'), 'info', 1200); }
  paste() {
    if (!this.clipboard?.length) return;
    const start = Math.min(...this.clipboard.map(c => c.start)); const links = new Map(); const out = [];
    for (const c0 of this.clipboard) {
      const c = JSON.parse(JSON.stringify(c0)); c.id = uid('c'); c.start = this.playhead + (c0.start - start);
      if (!this.project.media[c.mediaId] && c.kind !== 'text') continue;
      if (c.link) { if (!links.has(c.link)) links.set(c.link, uid('l')); c.link = links.get(c.link); }
      let tr = this.project.tracks.find(x => x.id === c.trackId);
      const kind = c.kind === 'image' ? 'video' : c.kind;
      if (!tr || !P.fits(this.project, tr.id, c.start, c.dur)) tr = this.project.tracks.find(x => x.kind === kind && P.fits(this.project, x.id, c.start, c.dur)) || P.addTrack(this.project, kind);
      c.trackId = tr.id; out.push(c);
    }
    this.project.clips.push(...out); this.commit(t('Pegar')); this.select(out.map(c => c.id));
  }

  unlinkSel() { for (const c of this.selected()) c.link = null; this.commit(t('Separar audio')); }
  linkSel() { const l = this.selected(); if (l.length < 2) return; const id = uid('l'); for (const c of l) c.link = id; this.commit(t('Enlazar')); }

  /** Cambia propiedades de los clips seleccionados (o de uno) */
  setClip(c, patch, label, isLive = false) {
    const apply = (o, pt) => { for (const [k, v] of Object.entries(pt)) { if (v && typeof v === 'object' && !Array.isArray(v) && o[k] && typeof o[k] === 'object') apply(o[k], v); else o[k] = v; } };
    apply(c, patch); P.clampClip(this.project, c);
    if (isLive) this.live(); else this.commit(label || t('Cambiar clip'));
  }

  setSpeed(c, sp) {
    const oldEnd = P.clipEnd(c); const srcLen = c.dur * c.speed;
    c.speed = sp; c.dur = srcLen / sp;
    for (const l of P.linkedOf(this.project, c)) if (l !== c) { const s2 = l.dur * l.speed; l.speed = sp; l.dur = s2 / sp; }
    // que no pise el siguiente clip
    const next = this.project.clips.filter(z => z.trackId === c.trackId && z.id !== c.id && z.start >= oldEnd - 1e-3).sort((a, b) => a.start - b.start)[0];
    if (next && P.clipEnd(c) > next.start) { const sh = P.clipEnd(c) - next.start; for (const z of this.project.clips) if (z.trackId === c.trackId && z.start >= next.start - 1e-3) z.start += sh; }
    this.commit(t('Velocidad'));
  }

  /** Transición en el corte entre dos clips (CapCut): tipo y duración en segundos */
  transitionAt(a, b, x, y) { dialogs.cutTransition(this, a, b); }

  /** Q / W: recorta el principio o el final del clip que está bajo el cabezal */
  trimToPlayhead(side) {
    const tm = this.playhead; const p = this.project;
    let list = this.selected().filter(c => tm > c.start && tm < P.clipEnd(c));
    if (!list.length) list = p.clips.filter(c => tm > c.start && tm < P.clipEnd(c) && !this.trackOfClip(c)?.lock);
    if (!list.length) { toast(t('Coloca el cabezal sobre un clip')); return; }
    const mag = !!p.settings.ripple, done = new Set();
    for (const c of list) {
      if (done.has(c.id)) continue; done.add(c.id);
      const oldEnd = P.clipEnd(c);
      if (side === 'start') {
        const d = tm - c.start; if (!c.afx?.reverse) c.in += d * c.speed; c.dur -= d;
        if (mag) { rippleAfterTrim(c, oldEnd, -d); } else c.start = tm;
      } else { c.dur = tm - c.start; if (mag) rippleAfterTrim(c, oldEnd, -(oldEnd - tm)); }
      delete c.ytGuess;
      c.fadeIn = Math.min(c.fadeIn, c.dur); c.fadeOut = Math.min(c.fadeOut, c.dur - c.fadeIn);
    }
    // con pista magnética, lo de detrás se acerca para no dejar hueco
    function rippleAfterTrim(c, oldEnd, delta) { P.rippleShift(p, c.trackId, oldEnd, delta, c); }
    this.commit(side === 'start' ? t('Recortar el principio') : t('Recortar el final'));
  }

  addMarker(tm = this.playhead, label = '') {
    this.project.markers.push({id: uid('k'), t: tm, label, color: '#7C8CFF'});
    this.project.markers.sort((a, b) => a.t - b.t); this.commit(t('Marcador'));
  }

  addText(preset = {}) {
    const p = this.project;
    const tr = p.tracks.find(x => x.kind === 'text' && !x.lock && P.fits(p, x.id, this.playhead, preset.dur || 3)) || P.addTrack(p, 'text');
    const c = P.makeClip('text', tr.id, {start: this.playhead, dur: preset.dur || 3, text: preset.text || {}, transIn: {type: 'none', dur: 0.5}, transOut: {type: 'none', dur: 0.5}});
    p.clips.push(c); this.commit(t('Añadir texto')); this.select([c.id]); panels.openInspector(this, true);
    return c;
  }

  trackSet(tr, patch) { Object.assign(tr, patch); this.commit(t('Pista')); }
  async renameTrack(tr) { const n = await prompt(t('Nombre de la pista'), tr.name); if (n) { tr.name = n.slice(0, 40); this.commit(t('Renombrar pista')); } }

  addTrackMenu(x, y) {
    menu(x, y, [
      {label: t('Pista de vídeo'), icon: 'media', onClick: () => { P.addTrack(this.project, 'video'); this.commit(t('Añadir pista')); }},
      {label: t('Pista de audio'), icon: 'wave', onClick: () => { P.addTrack(this.project, 'audio'); this.commit(t('Añadir pista')); }},
      {label: t('Pista de texto'), icon: 'text', onClick: () => { P.addTrack(this.project, 'text'); this.commit(t('Añadir pista')); }},
    ]);
  }

  trackMenu(tr, x, y) {
    const p = this.project; const i = p.tracks.indexOf(tr);
    menu(x, y, [
      {label: t('Renombrar'), icon: 'text', onClick: () => this.renameTrack(tr)},
      {label: tr.big ? t('Pista normal') : t('Pista grande'), icon: 'fit', onClick: () => { tr.big = !tr.big; this.commit(t('Pista')); }},
      tr.kind === 'audio' ? {label: (tr.voice ? '✓ ' : '') + t('Es voz (baja la música al hablar)'), icon: 'mic', onClick: () => this.trackSet(tr, {voice: !tr.voice})} : null,
      tr.kind === 'audio' ? {label: (tr.duck ? '✓ ' : '') + t('Bajar cuando hay voz (ducking)'), icon: 'vol', onClick: () => this.trackSet(tr, {duck: !tr.duck})} : null,
      tr.kind === 'audio' ? {label: t('Mezclador…'), icon: 'mixer', onClick: () => this.setSide('mix')} : null,
      {label: t('Color'), icon: 'sparkle', onClick: () => { const cols = P.TRACK_COLORS; tr.color = cols[(cols.indexOf(tr.color) + 1) % cols.length]; this.commit(t('Pista')); }},
      '-',
      {label: t('Subir'), icon: 'prev', disabled: i === 0, onClick: () => { p.tracks.splice(i, 1); p.tracks.splice(i - 1, 0, tr); this.commit(t('Mover pista')); }},
      {label: t('Bajar'), icon: 'next', disabled: i === p.tracks.length - 1, onClick: () => { p.tracks.splice(i, 1); p.tracks.splice(i + 1, 0, tr); this.commit(t('Mover pista')); }},
      {label: t('Seleccionar todo en la pista'), icon: 'grid', onClick: () => this.select(p.clips.filter(c => c.trackId === tr.id).map(c => c.id))},
      '-',
      {label: t('Eliminar pista'), icon: 'trash', danger: true, onClick: async () => {
        const n = p.clips.filter(c => c.trackId === tr.id).length;
        if (n && !(await confirm(t('La pista tiene {n} clips. ¿Eliminarla?', {n}), {danger: true, ok: t('Eliminar')}))) return;
        p.clips = p.clips.filter(c => c.trackId !== tr.id); p.tracks.splice(p.tracks.indexOf(tr), 1); this.cleanSel(); this.commit(t('Eliminar pista'));
      }},
    ]);
  }

  toggleBigPreview(on = !document.body.classList.contains('big-preview')) {
    document.body.classList.toggle('big-preview', on); $('#btnBig')?.classList.toggle('on', on);
    this.prefs.bigPreview = on; this.savePrefs();
    setTimeout(() => { this.layoutPreview(); this.timeline.resize(); }, 30);
  }

  /* ---------- tramo A-B (repetir) ---------- */
  toggleLoop() {
    const p = this.project, d = Math.max(1, this.duration());
    if (!p.loop.on && (p.loop.b - p.loop.a < 0.1 || p.loop.a >= d)) { p.loop.a = this.playhead; p.loop.b = Math.min(this.playhead + 4, Math.max(this.playhead + 0.5, d)); }
    p.loop.on = !p.loop.on;
    if (p.loop.on && (this.playhead < p.loop.a || this.playhead >= p.loop.b)) this.seek(p.loop.a);
    this.commit(p.loop.on ? t('Repetir tramo A-B') : t('Quitar tramo A-B'));
  }
  setLoopA(tm = this.playhead) {
    const p = this.project; p.loop.a = Math.max(0, tm);
    if (!p.loop.on || p.loop.b <= p.loop.a + 0.05) p.loop.b = Math.max(p.loop.a + 0.5, Math.min(p.loop.a + 4, this.duration() || p.loop.a + 4));
    p.loop.on = true; this.commit(t('Inicio del tramo (A)'));
    toast(t('A en {t}', {t: fmtTime(p.loop.a, 2)}), 'info', 900);
  }
  setLoopB(tm = this.playhead) {
    const p = this.project; p.loop.b = Math.max(0.05, tm);
    if (!p.loop.on || p.loop.a >= p.loop.b - 0.05) p.loop.a = Math.max(0, p.loop.b - 4);
    p.loop.on = true; this.commit(t('Final del tramo (B)'));
    toast(t('B en {t}', {t: fmtTime(p.loop.b, 2)}), 'info', 900);
    if (this.playhead >= p.loop.b || this.playhead < p.loop.a) this.seek(p.loop.a);
  }
  /** Deja el clip (y su pareja enlazada) solo con la parte que cae dentro del tramo A-B */
  trimToLoop(c) {
    const p = this.project, {a, b} = p.loop;
    const group = c.link ? p.clips.filter(x => x.link === c.link) : [c];
    for (const x of group) {
      const s0 = Math.max(x.start, a), e0 = Math.min(P.clipEnd(x), b);
      if (e0 - s0 < 0.05) continue;
      const oldStart = x.start, oldEnd = P.clipEnd(x);
      x.in += (s0 - x.start) * x.speed; x.dur = e0 - s0; delete x.ytGuess;
      if (p.settings.ripple) P.rippleShift(p, x.trackId, oldEnd, -((s0 - oldStart) + (oldEnd - e0)), x); else x.start = s0;
    }
    this.commit(t('Recortar al tramo A-B'));
  }
  loopRange(a, b, play = true) {
    const p = this.project; p.loop = {on: true, a: Math.max(0, a), b: Math.max(a + 0.05, b)};
    this.commit(t('Repetir tramo A-B')); this.seek(p.loop.a); if (play && !this.playing) this.play();
  }

  clipMenu(c, x, y) {
    const many = this.sel.size > 1; const m = this.project.media[c.mediaId];
    menu(x, y, [
      {label: t('Dividir en el cabezal'), icon: 'split', key: 'S', onClick: () => this.splitAtPlayhead()},
      {label: t('Duplicar'), icon: 'copy', key: 'Ctrl+D', onClick: () => this.duplicateSel()},
      {label: t('Copiar'), icon: 'copy', key: 'Ctrl+C', onClick: () => this.copySel()},
      this.clipboard ? {label: t('Pegar en el cabezal'), icon: 'copy', key: 'Ctrl+V', onClick: () => this.paste()} : null,
      '-',
      c.link ? {label: t('Separar audio y vídeo'), icon: 'unlink', onClick: () => this.unlinkSel()} : (many ? {label: t('Enlazar clips'), icon: 'link', onClick: () => this.linkSel()} : null),
      c.kind === 'video' && m?.hasAudio && !c.link && m.type !== 'youtube' ? {label: t('Extraer el audio a otra pista'), icon: 'wave', onClick: () => panels.extractAudio(this, c)} : null,
      m?.type === 'youtube' ? {label: t('Sustituir por un archivo mío…'), icon: 'upload', onClick: () => this.pickReplace(m.id)} : null,
      m?.type === 'youtube' ? {label: t('Abrir en YouTube'), icon: 'link', onClick: () => window.open(yt.watchUrl(m.yt, m.music), '_blank', 'noopener')} : null,
      this.project.loop.on && this.project.loop.a < P.clipEnd(c) && this.project.loop.b > c.start && (this.project.loop.a > c.start + 0.01 || this.project.loop.b < P.clipEnd(c) - 0.01) ? {label: t('Recortar el clip al tramo A-B'), icon: 'scissors', onClick: () => this.trimToLoop(c)} : null,
      {label: many ? t('Repetir la selección (A-B)') : t('Repetir este clip (A-B)'), icon: 'loop', key: 'L', onClick: () => { const cs = this.project.clips.filter(z => this.sel.has(z.id)); const list = cs.length ? cs : [c]; this.loopRange(Math.min(...list.map(z => z.start)), Math.max(...list.map(z => P.clipEnd(z)))); }},
      {label: t('Transición de entrada…'), icon: 'trans', onClick: () => { const prev = this.project.clips.filter(z => z.trackId === c.trackId && Math.abs(P.clipEnd(z) - c.start) < 0.06)[0]; if (prev) dialogs.cutTransition(this, prev, c); else { this.select([c.id]); this.setSide('trans'); } }},
      c.kind === 'audio' && m?.type !== 'youtube' ? {label: this.analysisFor(c.mediaId) ? t('Ver el ritmo') : t('Detectar ritmo (BPM)'), icon: 'beat', onClick: () => { this.setSide('beat'); if (!this.analysisFor(c.mediaId)) this.analyse(c.mediaId); }} : null,
      c.kind === 'audio' && m?.type !== 'youtube' ? {label: t('Quitar silencios'), icon: 'scissors', onClick: () => panels.removeSilences(this, c)} : null,
      c.kind === 'audio' && m?.type !== 'youtube' ? {label: t('Normalizar volumen'), icon: 'vol', onClick: () => panels.normalize(this, [c])} : null,
      (c.kind === 'video' || c.kind === 'image') ? {label: t('Cortar al ritmo…'), icon: 'beat', onClick: () => dialogs.cutToBeat(this, c)} : null,
      {label: t('Propiedades'), icon: 'gear', onClick: () => panels.openInspector(this, true)},
      '-',
      {label: t('Eliminar'), icon: 'trash', key: 'Supr', danger: true, onClick: () => this.deleteSel()},
      {label: t('Eliminar y cerrar hueco'), icon: 'trash', key: 'Mayús+Supr', danger: true, onClick: () => this.deleteSel(true)},
    ]);
  }

  emptyMenu(tm, tr, x, y) {
    menu(x, y, [
      {label: t('Mover el cabezal aquí'), icon: 'marker', onClick: () => this.seek(tm)},
      this.clipboard ? {label: t('Pegar aquí'), icon: 'copy', onClick: () => { this.seek(tm); this.paste(); }} : null,
      {label: t('Añadir texto aquí'), icon: 'text', onClick: () => { this.seek(tm); this.addText(); }},
      {label: t('Añadir marcador'), icon: 'marker', onClick: () => this.addMarker(tm)},
      {label: t('Importar archivos…'), icon: 'upload', onClick: () => { this.seek(tm); this.pickFiles({atPlayhead: true}); }},
      '-',
      tr ? {label: t('Cerrar los huecos de esta pista'), icon: 'magnet', onClick: () => { const n = P.closeGaps(this.project, tr.id); this.commit(t('Cerrar huecos')); toast(n ? t('{n} huecos cerrados', {n}) : t('No había huecos'), 'info', 1400); }} : null,
      {label: t('Añadir pista…'), icon: 'plus', onClick: () => this.addTrackMenu(x, y)},
    ]);
  }

  pickFiles(opts = {}) {
    const inp = $('#fileInput'); inp.value = '';
    inp.onchange = () => { if (inp.files.length) this.importFiles([...inp.files], opts); };
    inp.click();
  }

  setSide(tab) { this.sideTab = tab; panels.renderSide(this); }

  /** Modo presentación: solo la imagen, a pantalla completa, para enseñar el montaje */
  present(on) {
    document.body.classList.toggle('present', on);
    document.querySelector('.present-bar')?.remove();
    if (on) { $('#previewWrap').append(dialogs.presentBar(this)); this.seek(0); const w = $('#previewWrap'); (w.requestFullscreen || w.webkitRequestFullscreen)?.call(w)?.catch?.(() => {}); }
    else if (document.fullscreenElement) document.exitFullscreen().catch(() => {});
    setTimeout(() => this.layoutPreview(), 50);
  }

  /* ================= teclado ================= */
  bindKeys() {
    addEventListener('keydown', e => {
      if (!this.project || $('#app').hidden) return;
      const tag = (e.target.tagName || '').toLowerCase();
      if (tag === 'input' && !['range', 'checkbox', 'color'].includes(e.target.type) || tag === 'textarea' || tag === 'select' || e.target.isContentEditable) return;
      if (document.querySelector('.modal-wrap')) return;
      const k = e.key, mod = e.ctrlKey || e.metaKey;
      const fps = this.project.settings.fps || 30;
      const act = {
        ' ': () => this.toggle(),
        'k': () => this.toggle(),
        'h': () => !mod && dialogs.versions(this),
        'j': () => this.seek(Math.max(0, this.playhead - 5)),
        'f': () => !mod && $('#btnFull')?.click(),
        's': () => !mod && this.splitAtPlayhead(),
        'q': () => !mod && this.trimToPlayhead('start'),
        'w': () => !mod && this.trimToPlayhead('end'),
        'Delete': () => this.deleteSel(e.shiftKey), 'Backspace': () => this.deleteSel(e.shiftKey),
        'z': () => mod ? (e.shiftKey ? this.redo() : this.undo()) : this.timeline.fit(), 'y': () => mod && this.redo(),
        'd': () => mod && this.duplicateSel(), 'c': () => mod && this.copySel(), 'v': () => mod ? this.paste() : this.toggleBigPreview(),
        'a': () => mod && this.select(this.project.clips.map(c => c.id)),
        'm': () => !mod && this.addMarker(),
        'l': () => this.toggleLoop(),
        '[': () => this.setLoopA(), ']': () => this.setLoopB(),
        'n': () => { this.project.settings.snap = !this.project.settings.snap; this.commit(t('Imán')); toast(this.project.settings.snap ? t('Imán activado') : t('Imán desactivado'), 'info', 1000); },
        'b': () => { const m = this.project.settings.metronome; m.on = !m.on; this.commit(t('Metrónomo')); if (this.playing) this.refreshAudio(); },
        't': () => { const b = this.tap.tap(); if (b) { this.project.settings.bpm = b; this.commit(t('Tempo')); toast(b + ' BPM', 'info', 700); } },
        'Home': () => this.seek(0), 'End': () => this.seek(this.duration()),
        'ArrowLeft': () => this.seek(e.shiftKey ? this.prevBeat() : this.playhead - 1 / fps),
        'ArrowRight': () => this.seek(e.shiftKey ? this.nextBeat() : this.playhead + 1 / fps),
        'ArrowUp': () => this.seek(this.prevCut()), 'ArrowDown': () => this.seek(this.nextCut()),
        '+': () => this.timeline.zoom(1.25), '=': () => this.timeline.zoom(1.25), '-': () => this.timeline.zoom(0.8),
        '0': () => { if (mod) return false; this.seek(0); this.timeline.setScrollX(0); },
        ...Object.fromEntries([1, 2, 3, 4, 5, 6, 7, 8, 9].map(n => [String(n), () => { if (mod) return false; const mk = this.project.markers[n - 1]; if (mk) { this.seek(mk.t); this.timeline.follow(mk.t); } else return false; }])),
        'e': () => mod && dialogs.exportDialog(this),
        '?': () => dialogs.shortcuts(this),
        'Escape': () => this.select([]),
      }[k.length === 1 ? k.toLowerCase() : k];
      if (act) { const r = act(); if (r !== false || k === ' ') e.preventDefault(); }
    });
  }

  prevBeat() { const bs = this.gridBeats(Math.max(0, this.playhead - 8), this.playhead - 0.01); return bs.length ? bs[bs.length - 1].t : 0; }
  nextBeat() { const bs = this.gridBeats(this.playhead + 0.01, this.playhead + 8); return bs.length ? bs[0].t : this.playhead; }
  cuts() { const s = new Set([0]); for (const c of this.project.clips) { s.add(+c.start.toFixed(4)); s.add(+P.clipEnd(c).toFixed(4)); } for (const m of this.project.markers) s.add(m.t); return [...s].sort((a, b) => a - b); }
  prevCut() { const l = this.cuts().filter(x => x < this.playhead - 0.01); return l.length ? l[l.length - 1] : 0; }
  nextCut() { return this.cuts().find(x => x > this.playhead + 0.01) ?? this.duration(); }
}
