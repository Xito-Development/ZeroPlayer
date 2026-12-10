/* ZeroPlayer Studio · modelo de datos del proyecto, deshacer/rehacer y utilidades de tiempo */
import {uid, clamp} from './util.js';

export const APP_VERSION = '1.6.0';
export const FORMAT = 1;

export const ASPECTS = {
  '16:9': [1920, 1080], '9:16': [1080, 1920], '1:1': [1080, 1080], '4:5': [1080, 1350], '21:9': [2560, 1080], '4:3': [1440, 1080],
};

export const TRACK_COLORS = ['#19c37d', '#4CC9F0', '#5df2b0', '#7C8CFF', '#F4A261', '#ff4d8d', '#C77DFF', '#FFD166'];

export function defaultFx() { return {brightness: 0, contrast: 0, saturate: 0, hue: 0, blur: 0, grayscale: 0, sepia: 0, invert: 0, vignette: 0, preset: 'none', letterbox: 0, glitch: 0, shake: 0, beatZoom: 0, beatFlash: 0}; }
export function defaultTf() { return {x: 0, y: 0, scale: 1, rot: 0, opacity: 1, fit: 'contain', kenburns: 'none', flipX: false}; }
export function defaultAfx() { return {gain: 0, eqLow: 0, eqMid: 0, eqHigh: 0, highpass: 0, lowpass: 0, reverb: 0, echo: 0, echoTime: 0.25, drive: 0, comp: false, pan: 0, reverse: false, telephone: false}; }
export function defaultText() { return {content: 'Texto', font: 'Outfit', weight: 700, size: 8, color: '#FFFFFF', color2: '', stroke: 0, strokeColor: '#000000', shadow: 0.5, bg: '', align: 'center', anim: 'pop', animOut: 'fade', y: 0.8, x: 0.5, upper: false, spacing: 0}; }

export function newProject(opts = {}) {
  const [w, h] = ASPECTS[opts.aspect || '16:9'];
  const p = {
    format: FORMAT,
    id: uid('p'),
    name: opts.name || 'Proyecto sin título',
    created: Date.now(), updated: Date.now(),
    settings: {
      aspect: opts.aspect || '16:9', width: w, height: h, fps: 30, bg: '#000000', bgMode: 'color',
      bpm: 120, timeSig: 4, gridOffset: 0, snap: true, ripple: true, master: 1, limiter: true,
      masterEq: {low: 0, mid: 0, high: 0}, metronome: {on: false, volume: 0.6, accent: true, sound: 'click', countIn: 1, export: false, follow: ''},
      latencyMs: 0,
    },
    media: {},       // id → info del archivo (el archivo en sí va en IndexedDB)
    analysis: {},    // id del medio → análisis de ritmo
    tracks: [], clips: [], markers: [], loop: {on: false, a: 0, b: 8},
  };
  const kinds = opts.tracks || ['text', 'video', 'audio', 'audio'];
  for (const k of kinds) addTrack(p, k);
  return p;
}

export function addTrack(p, kind, at = null) {
  const n = p.tracks.filter(t => t.kind === kind).length + 1;
  const label = {video: 'Vídeo', audio: 'Audio', text: 'Texto'}[kind];
  const tr = {id: uid('t'), kind, name: `${label} ${n}`, mute: false, solo: false, lock: false, hidden: false, volume: 1, pan: 0,
    color: TRACK_COLORS[p.tracks.length % TRACK_COLORS.length], duck: false, voice: false};
  if (at == null) {
    // Orden: textos arriba, luego vídeos, luego audios
    const order = {text: 0, video: 1, audio: 2};
    let i = p.tracks.length;
    for (let j = p.tracks.length - 1; j >= 0; j--) { if (order[p.tracks[j].kind] <= order[kind]) { i = j + 1; break; } if (j === 0) i = 0; }
    p.tracks.splice(i, 0, tr);
  } else p.tracks.splice(at, 0, tr);
  return tr;
}

export function makeClip(kind, trackId, props = {}) {
  const c = {id: uid('c'), kind, trackId, start: 0, in: 0, dur: 5, speed: 1, volume: 1, fadeIn: 0, fadeOut: 0, label: '',
    transIn: {type: 'none', dur: 0.5}, transOut: {type: 'none', dur: 0.5}, link: null, ...props};
  if (kind === 'video' || kind === 'image') { c.fx = {...defaultFx(), ...(props.fx || {})}; c.tf = {...defaultTf(), ...(props.tf || {})}; }
  if (kind === 'audio') c.afx = {...defaultAfx(), ...(props.afx || {})};
  if (kind === 'text') { c.text = {...defaultText(), ...(props.text || {})}; c.fx = {...defaultFx()}; c.tf = {...defaultTf()}; }
  return c;
}

/** Normaliza un proyecto cargado (versiones antiguas, campos que faltan) */
export function normalize(p) {
  const base = newProject({aspect: p.settings?.aspect || '16:9', tracks: []});
  p.settings = {...base.settings, ...(p.settings || {})};
  p.settings.metronome = {...base.settings.metronome, ...(p.settings.metronome || {})};
  p.settings.masterEq = {...base.settings.masterEq, ...(p.settings.masterEq || {})};
  p.media ||= {}; p.analysis ||= {}; p.tracks ||= []; p.clips ||= []; p.markers ||= []; p.loop ||= {on: false, a: 0, b: 8};
  for (const c of p.clips) {
    c.transIn ||= {type: 'none', dur: 0.5}; c.transOut ||= {type: 'none', dur: 0.5};
    if (c.kind !== 'audio') { c.fx = {...defaultFx(), ...(c.fx || {})}; c.tf = {...defaultTf(), ...(c.tf || {})}; }
    if (c.kind === 'audio') c.afx = {...defaultAfx(), ...(c.afx || {})};
    if (c.kind === 'text') c.text = {...defaultText(), ...(c.text || {})};
  }
  if (!p.tracks.length) for (const k of ['text', 'video', 'audio']) addTrack(p, k);
  return p;
}

/* ---------- tiempo ---------- */
export const clipEnd = c => c.start + c.dur;
/** Tiempo dentro del archivo para un instante del proyecto */
export const srcTime = (c, t) => c.in + (t - c.start) * c.speed;
/** Fundido cruzado de sonido: si el clip siguiente de la misma pista entra con transición y «fundir también el audio»,
 *  este clip sigue sonando (bajando) durante esa transición. Devuelve los segundos de cola (0 si no hay). */
export function crossTail(p, c, srcDur = Infinity) {
  const end = clipEnd(c);
  const n = p.clips.find(x => x !== c && x.trackId === c.trackId && Math.abs(x.start - end) < 0.08 && x.transIn?.audio && x.transIn.type !== 'none' && x.transIn.dur > 0);
  if (!n) return 0;
  const left = (srcDur - (c.in + c.dur * c.speed)) / (c.speed || 1);   // material que queda después del final
  return Math.max(0, Math.min(n.transIn.dur, n.dur, left));
}
/** Curva de potencia constante para fundidos (suena más natural que una recta) */
export const eqPow = u => Math.sin(Math.max(0, Math.min(1, u)) * Math.PI / 2);
export function projectDuration(p) {
  let d = 0;
  for (const c of p.clips) d = Math.max(d, clipEnd(c));
  return d;
}
export const trackOf = (p, c) => p.tracks.find(t => t.id === c.trackId);
export const clipsOn = (p, trackId) => p.clips.filter(c => c.trackId === trackId).sort((a, b) => a.start - b.start);

/** Pistas que suenan (aplica silencio y solo) */
export function audibleTracks(p) {
  const solo = p.tracks.some(t => t.solo);
  return new Set(p.tracks.filter(t => !t.mute && (!solo || t.solo)).map(t => t.id));
}

/** Duración máxima de un clip según su archivo */
export function maxDur(p, c) {
  const m = p.media[c.mediaId];
  if (!m || c.kind === 'image' || c.kind === 'text' || !m.duration) return Infinity;
  return (m.duration - c.in) / c.speed;
}

/** Busca si hay hueco en una pista para [start, start+dur] (ignorando ids) */
export function fits(p, trackId, start, dur, ignore = new Set()) {
  for (const c of p.clips) {
    if (c.trackId !== trackId || ignore.has(c.id)) continue;
    if (start < clipEnd(c) - 1e-4 && start + dur > c.start + 1e-4) return false;
  }
  return true;
}

/** Primer hueco libre en la pista a partir de t */
export function freeSpot(p, trackId, t, dur) {
  const list = clipsOn(p, trackId);
  let s = t;
  for (const c of list) if (s < clipEnd(c) && s + dur > c.start) s = clipEnd(c);
  return s;
}

/* ---------- deshacer / rehacer ---------- */
const SNAP_KEYS = ['name', 'settings', 'tracks', 'clips', 'markers', 'loop'];
export class History {
  constructor(limit = 120) { this.limit = limit; this.undoStack = []; this.redoStack = []; this.last = null; }
  snap(p) { const o = {}; for (const k of SNAP_KEYS) o[k] = p[k]; return JSON.stringify(o); }
  reset(p) { this.undoStack = []; this.redoStack = []; this.last = this.snap(p); }
  /** Llamar DESPUÉS de cada cambio: guarda el estado anterior */
  commit(p, label = '') {
    const now = this.snap(p);
    if (now === this.last) return false;
    this.undoStack.push({s: this.last, label});
    if (this.undoStack.length > this.limit) this.undoStack.shift();
    this.redoStack = []; this.last = now; return true;
  }
  apply(p, s) { const o = JSON.parse(s); for (const k of SNAP_KEYS) p[k] = o[k]; this.last = s; }
  undo(p) { const e = this.undoStack.pop(); if (!e) return null; this.redoStack.push({s: this.last, label: e.label}); this.apply(p, e.s); return e.label || ' '; }
  redo(p) { const e = this.redoStack.pop(); if (!e) return null; this.undoStack.push({s: this.last, label: e.label}); this.apply(p, e.s); return e.label || ' '; }
  get canUndo() { return this.undoStack.length > 0; }
  get canRedo() { return this.redoStack.length > 0; }
}

/* ---------- operaciones de edición ---------- */
export function splitClip(p, c, t) {
  if (t <= c.start + 0.02 || t >= clipEnd(c) - 0.02) return null;
  const left = t - c.start;
  const b = JSON.parse(JSON.stringify(c));
  b.id = uid('c');
  b.start = t; b.in = c.in + left * c.speed; b.dur = c.dur - left;
  b.fadeIn = 0; b.transIn = {type: 'none', dur: c.transIn?.dur || 0.5};
  c.dur = left; c.fadeOut = 0; c.transOut = {type: 'none', dur: c.transOut?.dur || 0.5};
  if (c.kind === 'audio' && c.afx?.reverse) { // al revés, el trozo de la izquierda usa el final del archivo
    const total = c.in + (left + b.dur) * c.speed;
    b.in = c.in; c.in = total - left * c.speed;
  }
  p.clips.push(b);
  return b;
}

/** Junta grupos enlazados (vídeo + su audio) */
export function linkedOf(p, c) {
  if (!c.link) return [c];
  return p.clips.filter(x => x.link === c.link);
}

/** Pista magnética: corre `delta` segundos todo lo que empieza en `from` o después en esa pista (y sus parejas enlazadas) */
export function rippleShift(p, trackId, from, delta, skip = null) {
  if (Math.abs(delta) < 1e-4) return;
  const moved = new Set(skip ? [skip.id] : []);
  for (const c of p.clips) {
    if (c.trackId !== trackId || c.start < from - 0.02 || moved.has(c.id)) continue;
    c.start = Math.max(0, c.start + delta); moved.add(c.id);
    if (c.link) for (const l of p.clips) if (l.link === c.link && !moved.has(l.id) && l.trackId !== trackId) { l.start = Math.max(0, l.start + delta); moved.add(l.id); }
  }
}
/** Quita todos los huecos de una pista (los clips quedan seguidos desde el primero) */
export function closeGaps(p, trackId) {
  const list = p.clips.filter(c => c.trackId === trackId).sort((a, b) => a.start - b.start);
  let n = 0;
  for (let i = 1; i < list.length; i++) {
    const gap = list[i].start - clipEnd(list[i - 1]);
    if (gap > 0.01) { rippleShift(p, trackId, list[i].start, -gap); n++; }
  }
  return n;
}
export function rippleDelete(p, ids) {
  const set = new Set(ids);
  const removed = p.clips.filter(c => set.has(c.id));
  p.clips = p.clips.filter(c => !set.has(c.id));
  for (const r of removed) {
    for (const c of p.clips) if (c.trackId === r.trackId && c.start >= clipEnd(r) - 1e-4) c.start = Math.max(0, c.start - r.dur);
  }
}

export function snapTimes(p, beatTimes, extra = []) {
  const out = [0];
  for (const c of p.clips) out.push(c.start, clipEnd(c));
  for (const m of p.markers) out.push(m.t);
  if (beatTimes) out.push(...beatTimes);
  out.push(...extra);
  return out;
}

export function clampClip(p, c) {
  c.start = Math.max(0, c.start);
  c.dur = Math.max(0.05, Math.min(c.dur, maxDur(p, c)));
  c.fadeIn = clamp(c.fadeIn, 0, c.dur); c.fadeOut = clamp(c.fadeOut, 0, c.dur - c.fadeIn);
}
