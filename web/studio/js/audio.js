/* ZeroPlayer Studio · motor de audio (Web Audio): mezcla, efectos, ducking, metrónomo y render sin conexión */
import {dbToGain, clamp} from './util.js';
import {clipEnd, audibleTracks, crossTail, eqPow} from './project.js';
import * as media from './media.js';

/* ---------- utilidades de nodos ---------- */
const irCache = new WeakMap();
function impulse(ctx, seconds = 2.4, decay = 3) {
  let m = irCache.get(ctx); if (!m) { m = new Map(); irCache.set(ctx, m); }
  const k = seconds + ':' + decay; if (m.has(k)) return m.get(k);
  const len = Math.floor(ctx.sampleRate * seconds);
  const b = ctx.createBuffer(2, len, ctx.sampleRate);
  for (let ch = 0; ch < 2; ch++) {
    const d = b.getChannelData(ch);
    for (let i = 0; i < len; i++) d[i] = (Math.random() * 2 - 1) * Math.pow(1 - i / len, decay);
  }
  m.set(k, b); return b;
}
function driveCurve(amount) {
  const n = 2048, c = new Float32Array(n), k = amount * 60;
  for (let i = 0; i < n; i++) { const x = i * 2 / n - 1; c[i] = (1 + k) * x / (1 + k * Math.abs(x)); }
  return c;
}

export function buildMaster(ctx, s) {
  const input = ctx.createGain();
  const low = ctx.createBiquadFilter(); low.type = 'lowshelf'; low.frequency.value = 120; low.gain.value = s.masterEq?.low || 0;
  const mid = ctx.createBiquadFilter(); mid.type = 'peaking'; mid.frequency.value = 1000; mid.Q.value = 0.8; mid.gain.value = s.masterEq?.mid || 0;
  const high = ctx.createBiquadFilter(); high.type = 'highshelf'; high.frequency.value = 8000; high.gain.value = s.masterEq?.high || 0;
  const lim = ctx.createDynamicsCompressor();
  const setLim = on => { lim.threshold.value = on ? -1.5 : 0; lim.ratio.value = on ? 20 : 1; lim.knee.value = on ? 0 : 40; lim.attack.value = 0.002; lim.release.value = 0.12; };
  setLim(s.limiter !== false);
  const out = ctx.createGain(); out.gain.value = s.master ?? 1;
  input.connect(low).connect(mid).connect(high).connect(lim).connect(out);
  return {input, low, mid, high, lim, out, setLim};
}

/** Tiempos de pulso del proyecto (cuadrícula o canción seguida) entre t0 y t1 */
export function beatGrid(p, t0, t1, analysisFor) {
  const s = p.settings; const out = [];
  const follow = s.metronome.follow && p.clips.find(c => c.id === s.metronome.follow);
  const an = follow && analysisFor(follow.mediaId);
  if (an && an.beats?.length) {
    const down = new Set(an.downbeats.map(x => x.toFixed(3)));
    for (const b of an.beats) {
      const t = follow.start + (b - follow.in) / follow.speed;
      if (t >= t0 - 1e-6 && t <= t1 && t >= follow.start && t <= clipEnd(follow)) out.push({t, down: down.has(b.toFixed(3))});
    }
    return out;
  }
  const step = 60 / s.bpm; const ts = s.timeSig || 4;
  let i = Math.ceil((t0 - s.gridOffset) / step - 1e-6);
  for (; ; i++) { const t = s.gridOffset + i * step; if (t > t1) break; if (t >= 0) out.push({t, down: ((i % ts) + ts) % ts === 0}); }
  return out;
}

function click(ctx, dest, when, down, sound, vol) {
  const g = ctx.createGain(); g.connect(dest);
  const v = vol * (down ? 1 : 0.6);
  g.gain.setValueAtTime(0.0001, when); g.gain.exponentialRampToValueAtTime(v, when + 0.001); g.gain.exponentialRampToValueAtTime(0.0001, when + (sound === 'wood' ? 0.06 : 0.045));
  if (sound === 'wood') {
    const n = ctx.createBuffer(1, Math.floor(ctx.sampleRate * 0.06), ctx.sampleRate); const d = n.getChannelData(0);
    for (let i = 0; i < d.length; i++) d[i] = Math.random() * 2 - 1;
    const s = ctx.createBufferSource(); s.buffer = n;
    const f = ctx.createBiquadFilter(); f.type = 'bandpass'; f.frequency.value = down ? 2400 : 1700; f.Q.value = 6;
    s.connect(f).connect(g); s.start(when); s.stop(when + 0.07);
  } else {
    const o = ctx.createOscillator(); o.type = sound === 'beep' ? 'sine' : 'square';
    o.frequency.value = down ? 1760 : 1175; o.connect(g); o.start(when); o.stop(when + 0.06);
  }
}

/** Zonas donde hablan las pistas de voz (para bajar la música) */
function voiceRegions(p, tracksOn) {
  const regs = [];
  const voice = new Set(p.tracks.filter(t => t.voice && tracksOn.has(t.id)).map(t => t.id));
  for (const c of p.clips) {
    if (c.kind !== 'audio' || !voice.has(c.trackId)) continue;
    const pk = media.peaksOf(c.mediaId); if (!pk) continue;
    const R = media.PEAK_RATE; let open = -1;
    const steps = Math.ceil(c.dur * 20);
    for (let i = 0; i <= steps; i++) {
      const t = c.start + i / 20; const st = c.in + (t - c.start) * c.speed;
      const j = Math.floor(st * R) * 2; let a = 0;
      for (let k = 0; k < 10; k++) a = Math.max(a, Math.abs(pk[j + k * 2] || 0), Math.abs(pk[j + k * 2 + 1] || 0));
      const on = a * c.volume > 0.06 && i < steps;
      if (on && open < 0) open = t; else if (!on && open >= 0) { regs.push([open, t]); open = -1; }
    }
  }
  regs.sort((a, b) => a[0] - b[0]);
  const merged = [];
  for (const r of regs) { const l = merged[merged.length - 1]; if (l && r[0] - l[1] < 0.6) l[1] = Math.max(l[1], r[1]); else merged.push([...r]); }
  return merged;
}

/**
 * Crea toda la mezcla en un contexto (en vivo o sin conexión).
 * from = segundo del proyecto donde empieza a sonar, when = instante del contexto.
 */
export function buildGraph(ctx, p, from, when, dest, opts = {}) {
  const nodes = []; const sources = [];
  const tracksOn = opts.onlyTrack ? new Set([opts.onlyTrack]) : audibleTracks(p);
  const until = opts.to ?? Infinity;
  const at = t => when + (t - from);
  const duckRegs = p.tracks.some(t => t.duck && tracksOn.has(t.id)) ? voiceRegions(p, tracksOn) : [];

  const trackOut = new Map();
  for (const tr of p.tracks) {
    if (tr.kind !== 'audio' || !tracksOn.has(tr.id)) continue;
    const g = ctx.createGain(); g.gain.value = tr.volume;
    const pan = ctx.createStereoPanner(); pan.pan.value = tr.pan || 0;
    const duck = ctx.createGain(); duck.gain.value = 1;
    g.connect(pan).connect(duck).connect(dest);
    if (tr.duck && duckRegs.length) {
      const DG = 0.25;   // -12 dB mientras hay voz
      let init = 1;
      for (const [a, b] of duckRegs) if (from >= a - 0.15 && from < b + 0.4) init = DG;
      duck.gain.setValueAtTime(init, when);
      for (const [a, b] of duckRegs) {
        if (b + 0.4 <= from) continue;
        if (a - 0.15 > from) { duck.gain.setValueAtTime(1, at(a - 0.15)); duck.gain.linearRampToValueAtTime(DG, at(a)); }
        if (b > from) { duck.gain.setValueAtTime(DG, at(b)); duck.gain.linearRampToValueAtTime(1, at(b + 0.4)); }
      }
    }
    nodes.push(g, pan, duck);
    trackOut.set(tr.id, g);
  }

  for (const c of p.clips) {
    if (c.kind !== 'audio') continue;
    const out = trackOut.get(c.trackId); if (!out) continue;
    const a = c.afx || {};
    const buf = a.reverse ? media.reversedOf(c.mediaId) : media.bufferOf(c.mediaId);
    if (!buf) continue;
    const xt = a.reverse ? 0 : crossTail(p, c, buf.duration);   // sigue sonando bajo el clip siguiente
    const cEnd = clipEnd(c), end = Math.min(cEnd + xt, until);
    if (end <= from + 0.001 || c.start >= until) continue;
    const t0 = Math.max(from, c.start);
    let off = c.in + (t0 - c.start) * c.speed;
    if (a.reverse) off = buf.duration - (c.in + c.dur * c.speed) + (t0 - c.start) * c.speed;
    if (off >= buf.duration) continue;
    const src = ctx.createBufferSource(); src.buffer = buf; src.playbackRate.value = c.speed;

    // Volumen del clip con fundidos
    const g = ctx.createGain();
    const base = c.volume * dbToGain(a.gain || 0);
    const env = t => {
      let v = 1;
      if (c.fadeIn > 0 && t < c.start + c.fadeIn) v = eqPow((t - c.start) / c.fadeIn);
      if (!xt && c.fadeOut > 0 && t > cEnd - c.fadeOut) v = Math.min(v, eqPow((cEnd - t) / c.fadeOut));
      if (t > cEnd) v = xt > 0 ? Math.min(v, eqPow(1 - (t - cEnd) / xt)) : 0;
      return clamp(v, 0, 1) * base;
    };
    // curva por tramos cortos (potencia constante) en los fundidos
    const pts = new Set([t0, end]);
    const seg = (s0, s1) => { for (let k = 1; k <= 12; k++) pts.add(s0 + (s1 - s0) * k / 12); };
    if (c.fadeIn > 0) seg(c.start, c.start + c.fadeIn);
    if (!xt && c.fadeOut > 0) seg(cEnd - c.fadeOut, cEnd);
    if (xt > 0) seg(cEnd, cEnd + xt);
    g.gain.setValueAtTime(env(t0), at(t0));
    for (const pt of [...pts].sort((x, y) => x - y)) if (pt > t0 + 1e-4 && pt <= end + 1e-6) g.gain.linearRampToValueAtTime(env(pt), at(pt));

    let chain = src; const link = n => { chain.connect(n); chain = n; nodes.push(n); };
    link(g);
    if (a.telephone) { const hp = ctx.createBiquadFilter(); hp.type = 'highpass'; hp.frequency.value = 400; link(hp); const lp = ctx.createBiquadFilter(); lp.type = 'lowpass'; lp.frequency.value = 3200; link(lp); }
    if (a.highpass > 0) { const f = ctx.createBiquadFilter(); f.type = 'highpass'; f.frequency.value = a.highpass; link(f); }
    if (a.lowpass > 0) { const f = ctx.createBiquadFilter(); f.type = 'lowpass'; f.frequency.value = a.lowpass; link(f); }
    if (a.eqLow) { const f = ctx.createBiquadFilter(); f.type = 'lowshelf'; f.frequency.value = 150; f.gain.value = a.eqLow; link(f); }
    if (a.eqMid) { const f = ctx.createBiquadFilter(); f.type = 'peaking'; f.frequency.value = 1200; f.Q.value = 0.9; f.gain.value = a.eqMid; link(f); }
    if (a.eqHigh) { const f = ctx.createBiquadFilter(); f.type = 'highshelf'; f.frequency.value = 6000; f.gain.value = a.eqHigh; link(f); }
    if (a.drive > 0 || a.telephone) { const w = ctx.createWaveShaper(); w.curve = driveCurve(a.telephone ? Math.max(0.15, a.drive) : a.drive); w.oversample = '2x'; link(w); }
    if (a.comp) { const k = ctx.createDynamicsCompressor(); k.threshold.value = -24; k.ratio.value = 4; k.attack.value = 0.005; k.release.value = 0.15; link(k); const mk = ctx.createGain(); mk.gain.value = 1.6; link(mk); }
    if (a.pan) { const pn = ctx.createStereoPanner(); pn.pan.value = a.pan; link(pn); }
    const dry = chain;
    dry.connect(out);
    if (a.echo > 0) {
      const d = ctx.createDelay(2); d.delayTime.value = a.echoTime || 0.25;
      const fb = ctx.createGain(); fb.gain.value = 0.38; const wet = ctx.createGain(); wet.gain.value = a.echo;
      dry.connect(d); d.connect(fb).connect(d); d.connect(wet).connect(out); nodes.push(d, fb, wet);
    }
    if (a.reverb > 0) {
      const cv = ctx.createConvolver(); cv.buffer = impulse(ctx); const wet = ctx.createGain(); wet.gain.value = a.reverb * 0.9;
      dry.connect(cv).connect(wet).connect(out); nodes.push(cv, wet);
    }
    const play = (end - t0) * c.speed;
    try { src.start(at(t0), off, Math.max(0.001, play)); } catch { continue; }
    sources.push(src);
  }

  // Metrónomo
  const m = p.settings.metronome;
  let metroTimer = null;
  if (!opts.noMetro && ((opts.live && m.on) || (!opts.live && m.export && opts.withMetronome !== false))) {
    const mg = ctx.createGain(); mg.connect(opts.metroDest || dest); nodes.push(mg);
    const sched = (a, b) => { for (const bt of beatGrid(p, a, b, opts.analysisFor || (() => null))) if (bt.t >= from) click(ctx, mg, at(bt.t), bt.down && m.accent, m.sound, m.volume); };
    if (opts.live) {
      let next = from;
      const tick = () => { const now = from + (ctx.currentTime - when); const ahead = now + 0.6; if (ahead > next) { sched(next, ahead); next = ahead + 1e-6; } };
      tick(); metroTimer = setInterval(tick, 150);
    } else sched(from, until === Infinity ? from + 3600 : until);
  }

  return {
    stop() {
      clearInterval(metroTimer);
      for (const s of sources) { try { s.stop(); } catch {} try { s.disconnect(); } catch {} }
      for (const n of nodes) { try { n.disconnect(); } catch {} }
    },
  };
}

/** Clics de cuenta atrás antes de grabar */
export function countIn(ctx, dest, p, beats, when) {
  const step = 60 / p.settings.bpm; const m = p.settings.metronome;
  for (let i = 0; i < beats; i++) click(ctx, dest, when + i * step, i % (p.settings.timeSig || 4) === 0, m.sound, Math.max(0.4, m.volume));
  return beats * step;
}

/* ---------- motor en vivo ---------- */
export class LiveAudio {
  constructor() {
    this.ctx = null; this.graph = null; this.master = null; this.startCtx = 0; this.from = 0; this.playing = false;
  }
  init(p) {
    if (this.ctx) return this.ctx;
    const AC = window.AudioContext || window.webkitAudioContext;
    this.ctx = new AC({latencyHint: 'interactive'});
    this.master = buildMaster(this.ctx, p.settings);
    this.analyser = this.ctx.createAnalyser(); this.analyser.fftSize = 2048; this.analyser.smoothingTimeConstant = 0.75;
    this.splitter = this.ctx.createChannelSplitter(2);
    this.aL = this.ctx.createAnalyser(); this.aR = this.ctx.createAnalyser(); this.aL.fftSize = this.aR.fftSize = 1024;
    this.master.out.connect(this.analyser); this.master.out.connect(this.splitter);
    this.splitter.connect(this.aL, 0); this.splitter.connect(this.aR, 1);
    this.master.out.connect(this.ctx.destination);
    this.metroBus = this.ctx.createGain(); this.metroBus.connect(this.ctx.destination);   // el clic no pasa por el limitador
    return this.ctx;
  }
  updateMaster(s) {
    if (!this.master) return;
    const t = this.ctx.currentTime;
    this.master.out.gain.setTargetAtTime(s.master ?? 1, t, 0.02);
    this.master.low.gain.setTargetAtTime(s.masterEq.low, t, 0.02);
    this.master.mid.gain.setTargetAtTime(s.masterEq.mid, t, 0.02);
    this.master.high.gain.setTargetAtTime(s.masterEq.high, t, 0.02);
    this.master.setLim(s.limiter !== false);
  }
  async play(p, from, analysisFor, extra = {}) {
    this.init(p);
    if (this.ctx.state !== 'running') await this.ctx.resume();
    this.stop();
    this.from = from; this.startCtx = this.ctx.currentTime + (extra.scrub ? 0.01 : 0.06);
    this.graph = buildGraph(this.ctx, p, from, this.startCtx, this.master.input, {live: true, analysisFor, metroDest: this.metroBus, noMetro: !!extra.scrub, ...(extra.to != null ? {to: extra.to} : {})});
    this.playing = true;
  }
  /** Vuelve a montar la mezcla sin parar (cuando cambia algo mientras suena) */
  async refresh(p, analysisFor) { if (this.playing) await this.play(p, this.position(), analysisFor); }
  stop() { if (this.graph) { this.graph.stop(); this.graph = null; } this.playing = false; }
  position() { return this.playing ? this.from + Math.max(0, this.ctx.currentTime - this.startCtx) : this.from; }
  /** Nivel de pico (0..1) de cada canal para los medidores */
  levels() {
    if (!this.aL) return [0, 0];
    const b = new Float32Array(this.aL.fftSize);
    const pk = a => { a.getFloatTimeDomainData(b); let m = 0; for (const v of b) { const x = Math.abs(v); if (x > m) m = x; } return m; };
    return [pk(this.aL), pk(this.aR)];
  }
}

/** Mezcla completa sin conexión → AudioBuffer (para exportar) */
export async function renderMix(p, {from = 0, to, sampleRate = 48000, onlyTrack = null, withMetronome = true, analysisFor} = {}) {
  const len = Math.max(1, Math.ceil((to - from) * sampleRate));
  const ctx = new OfflineAudioContext(2, len, sampleRate);
  const master = buildMaster(ctx, p.settings);
  master.out.connect(ctx.destination);
  buildGraph(ctx, p, from, 0, master.input, {to, onlyTrack, withMetronome: withMetronome && !onlyTrack, analysisFor});
  return ctx.startRendering();
}

/* ---------- codificadores de audio ---------- */
export function toWav(buf, bits = 16) {
  const ch = buf.numberOfChannels, n = buf.length, bps = bits / 8;
  const dv = new DataView(new ArrayBuffer(44 + n * ch * bps));
  const w = (o, s) => { for (let i = 0; i < s.length; i++) dv.setUint8(o + i, s.charCodeAt(i)); };
  w(0, 'RIFF'); dv.setUint32(4, 36 + n * ch * bps, true); w(8, 'WAVE'); w(12, 'fmt ');
  dv.setUint32(16, 16, true); dv.setUint16(20, 1, true); dv.setUint16(22, ch, true); dv.setUint32(24, buf.sampleRate, true);
  dv.setUint32(28, buf.sampleRate * ch * bps, true); dv.setUint16(32, ch * bps, true); dv.setUint16(34, bits, true);
  w(36, 'data'); dv.setUint32(40, n * ch * bps, true);
  const data = []; for (let c = 0; c < ch; c++) data.push(buf.getChannelData(c));
  let o = 44;
  for (let i = 0; i < n; i++) for (let c = 0; c < ch; c++) {
    const s = clamp(data[c][i], -1, 1);
    if (bits === 16) { dv.setInt16(o, s < 0 ? s * 0x8000 : s * 0x7FFF, true); o += 2; }
    else { const v = Math.round(s < 0 ? s * 0x800000 : s * 0x7FFFFF); dv.setUint8(o, v & 255); dv.setUint8(o + 1, (v >> 8) & 255); dv.setUint8(o + 2, (v >> 16) & 255); o += 3; }
  }
  return new Blob([dv.buffer], {type: 'audio/wav'});
}

export async function toMp3(buf, kbps = 192, onProgress = () => {}, signal) {
  const {Mp3Encoder} = await import('../vendor/lamejs.mjs');
  const ch = Math.min(2, buf.numberOfChannels);
  const enc = new Mp3Encoder(ch, buf.sampleRate, kbps);
  const conv = d => { const o = new Int16Array(d.length); for (let i = 0; i < d.length; i++) { const s = clamp(d[i], -1, 1); o[i] = s < 0 ? s * 0x8000 : s * 0x7FFF; } return o; };
  const L = conv(buf.getChannelData(0)), R = ch > 1 ? conv(buf.getChannelData(1)) : null;
  const out = []; const block = 1152 * 20;
  for (let i = 0; i < L.length; i += block) {
    if (signal?.aborted) throw new DOMException('Cancelado', 'AbortError');
    const m = R ? enc.encodeBuffer(L.subarray(i, i + block), R.subarray(i, i + block)) : enc.encodeBuffer(L.subarray(i, i + block));
    if (m.length) out.push(new Uint8Array(m));
    if ((i / block) % 20 === 0) { onProgress(i / L.length); await new Promise(r => setTimeout(r, 0)); }
  }
  const f = enc.flush(); if (f.length) out.push(new Uint8Array(f));
  return new Blob(out, {type: 'audio/mpeg'});
}
