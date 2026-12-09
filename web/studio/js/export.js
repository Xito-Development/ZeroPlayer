/* ZeroPlayer Studio · exportar: vídeo (MP4/WebM), audio (WAV/MP3), pistas sueltas, fotograma, subtítulos */
import {t} from './i18n.js';
import {renderMix, buildGraph, buildMaster, toWav, toMp3} from './audio.js';
import {projectDuration, clipEnd, makeClip} from './project.js';
import {makeZip, sleep, safeName} from './util.js';
import {Compositor} from './render.js';

/** Compositor propio para exportar: así la vista previa no mueve los vídeos mientras tanto */
function ownComp(comp) { const c = new Compositor(); c.beats = comp.beats; return c; }

export const hasWebCodecs = () => typeof VideoEncoder !== 'undefined' && typeof AudioEncoder !== 'undefined' && typeof VideoFrame !== 'undefined';

export function outputSize(p, res) {
  const {width, height} = p.settings;
  const k = res / Math.min(width, height);
  return [Math.round(width * k / 2) * 2, Math.round(height * k / 2) * 2];
}

async function pickVideoCodec(fmt, W, H, fps, bitrate) {
  const tries = fmt === 'mp4'
    ? [['avc1.640033', 'avc'], ['avc1.640028', 'avc'], ['avc1.4d0033', 'avc'], ['avc1.42003e', 'avc'], ['avc1.42001f', 'avc']]
    : [['vp09.00.41.08', 'V_VP9'], ['vp09.00.10.08', 'V_VP9'], ['vp8', 'V_VP8']];
  for (const [codec, mux] of tries) {
    for (const hw of ['prefer-hardware', 'no-preference', 'prefer-software']) {
      const cfg = {codec, width: W, height: H, bitrate, framerate: fps, hardwareAcceleration: hw, latencyMode: 'quality'};
      if (codec.startsWith('avc')) cfg.avc = {format: 'avc'};
      try { const r = await VideoEncoder.isConfigSupported(cfg); if (r.supported) return {cfg: r.config, mux}; } catch {}
    }
  }
  return null;
}

async function pickAudioCodec(fmt) {
  const tries = fmt === 'mp4' ? [['mp4a.40.2', 'aac'], ['opus', 'opus']] : [['opus', 'A_OPUS']];
  for (const [codec, mux] of tries) {
    const cfg = {codec, sampleRate: 48000, numberOfChannels: 2, bitrate: 192000};
    try { const r = await AudioEncoder.isConfigSupported(cfg); if (r.supported) return {cfg: r.config, mux}; } catch {}
  }
  return null;
}

/**
 * Exporta el vídeo final. Usa WebCodecs (más rápido que tiempo real) y si no hay, graba en tiempo real.
 * opts: {res, fps, quality, format, from, to, onProgress(u, etaSeg), signal, analysisFor}
 */
export async function exportVideo(p, comp0, opts) {
  const comp = ownComp(comp0);
  try { return await exportVideoWith(p, comp, opts); } finally { comp.dispose(); }
}
async function exportVideoWith(p, comp, opts) {
  const from = opts.from ?? 0, to = opts.to ?? projectDuration(p);
  if (to - from < 0.05) throw new Error(t('El proyecto está vacío'));
  if (!hasWebCodecs()) return exportRealtime(p, comp, opts);
  const fps = opts.fps || p.settings.fps || 30;
  const [W, H] = outputSize(p, opts.res || 1080);
  const q = {high: 0.16, medium: 0.09, low: 0.05}[opts.quality || 'high'];
  const vbr = Math.round(Math.min(60e6, Math.max(1.5e6, W * H * fps * q)));
  let fmt = opts.format || 'mp4';
  let vc = await pickVideoCodec(fmt, W, H, fps, vbr);
  if (!vc && fmt === 'mp4') { fmt = 'webm'; vc = await pickVideoCodec(fmt, W, H, fps, vbr); }
  if (!vc) return exportRealtime(p, comp, opts);
  const ac = await pickAudioCodec(fmt);

  const Mod = fmt === 'mp4' ? await import('../vendor/mp4-muxer.mjs') : await import('../vendor/webm-muxer.mjs');
  const target = new Mod.ArrayBufferTarget();
  const muxer = fmt === 'mp4'
    ? new Mod.Muxer({target, video: {codec: vc.mux, width: W, height: H, frameRate: fps}, audio: ac ? {codec: ac.mux, numberOfChannels: 2, sampleRate: 48000} : undefined, fastStart: 'in-memory', firstTimestampBehavior: 'offset'})
    : new Mod.Muxer({target, video: {codec: vc.mux, width: W, height: H, frameRate: fps}, audio: ac ? {codec: ac.mux, numberOfChannels: 2, sampleRate: 48000} : undefined, firstTimestampBehavior: 'offset'});

  let fail = null;
  const venc = new VideoEncoder({output: (chunk, meta) => muxer.addVideoChunk(chunk, meta), error: e => { fail = e; }});
  venc.configure(vc.cfg);

  // 1) Audio (rápido, sin conexión)
  opts.onProgress?.(0, null, 'audio');
  if (ac) {
    const mix = await renderMix(p, {from, to, analysisFor: opts.analysisFor});
    if (opts.signal?.aborted) throw new DOMException('Cancelado', 'AbortError');
    const aenc = new AudioEncoder({output: (chunk, meta) => muxer.addAudioChunk(chunk, meta), error: e => { fail = e; }});
    aenc.configure(ac.cfg);
    const L = mix.getChannelData(0), R = mix.getChannelData(1); const block = 4800;
    for (let i = 0; i < mix.length; i += block) {
      const n = Math.min(block, mix.length - i);
      const data = new Float32Array(n * 2); data.set(L.subarray(i, i + n), 0); data.set(R.subarray(i, i + n), n);
      const ad = new AudioData({format: 'f32-planar', sampleRate: 48000, numberOfFrames: n, numberOfChannels: 2, timestamp: Math.round(i / 48000 * 1e6), data});
      aenc.encode(ad); ad.close();
      if (aenc.encodeQueueSize > 50) await sleep(1);
    }
    await aenc.flush(); aenc.close();
  }

  // 2) Imagen fotograma a fotograma
  const canvas = typeof OffscreenCanvas !== 'undefined' ? new OffscreenCanvas(W, H) : Object.assign(document.createElement('canvas'), {width: W, height: H});
  const g = canvas.getContext('2d', {alpha: false});
  const frames = Math.max(1, Math.round((to - from) * fps));
  const t0 = performance.now(); const kf = Math.round(fps * 2);
  try { await document.fonts.ready; } catch {}
  for (let i = 0; i < frames; i++) {
    if (opts.signal?.aborted) { try { venc.close(); } catch {} throw new DOMException('Cancelado', 'AbortError'); }
    if (fail) throw fail;
    const t = from + i / fps;
    await comp.syncExact(p, t);
    comp.draw(g, p, t, W, H);
    const fr = new VideoFrame(canvas, {timestamp: Math.round(i * 1e6 / fps), duration: Math.round(1e6 / fps)});
    venc.encode(fr, {keyFrame: i % kf === 0}); fr.close();
    while (venc.encodeQueueSize > 4) await sleep(2);
    if (i % 5 === 0) {
      const el = (performance.now() - t0) / 1000, u = (i + 1) / frames;
      opts.onProgress?.(u, el / u - el, 'video');
    }
  }
  await venc.flush(); venc.close();
  if (fail) throw fail;
  muxer.finalize();
  const type = fmt === 'mp4' ? 'video/mp4' : 'video/webm';
  return {blob: new Blob([target.buffer], {type}), ext: fmt, width: W, height: H};
}

/** Plan B: graba la reproducción en tiempo real (navegadores sin WebCodecs) */
async function exportRealtime(p, comp, opts) {
  const from = opts.from ?? 0, to = opts.to ?? projectDuration(p);
  const fps = opts.fps || 30;
  const [W, H] = outputSize(p, Math.min(opts.res || 1080, 1080));
  const canvas = Object.assign(document.createElement('canvas'), {width: W, height: H});
  const g = canvas.getContext('2d');
  const AC = window.AudioContext || window.webkitAudioContext; const ctx = new AC();
  const dest = ctx.createMediaStreamDestination();
  const master = buildMaster(ctx, p.settings); master.out.connect(dest);
  const stream = new MediaStream([...canvas.captureStream(fps).getVideoTracks(), ...dest.stream.getAudioTracks()]);
  const types = ['video/mp4;codecs=avc1.42E01E,mp4a.40.2', 'video/mp4', 'video/webm;codecs=vp9,opus', 'video/webm;codecs=vp8,opus', 'video/webm'];
  const mime = types.find(t => window.MediaRecorder && MediaRecorder.isTypeSupported(t));
  if (!mime) throw new Error(t('Este navegador no puede exportar vídeo. Prueba con Chrome, Edge o Safari actualizados.'));
  const rec = new MediaRecorder(stream, {mimeType: mime, videoBitsPerSecond: Math.round(W * H * fps * 0.12)});
  const parts = []; rec.ondataavailable = e => e.data.size && parts.push(e.data);
  await ctx.resume();
  comp.sync(p, from, false); await comp.syncExact(p, from);
  const when = ctx.currentTime + 0.15;
  const graph = buildGraph(ctx, p, from, when, master.input, {to, analysisFor: opts.analysisFor});
  rec.start(500);
  await new Promise((res, rej) => {
    const loop = () => {
      if (opts.signal?.aborted) { rej(new DOMException('Cancelado', 'AbortError')); return; }
      const t = from + Math.max(0, ctx.currentTime - when);
      comp.sync(p, t, true); comp.draw(g, p, t, W, H);
      opts.onProgress?.((t - from) / (to - from), to - t, 'realtime');
      if (t >= to) res(); else requestAnimationFrame(loop);
    };
    loop();
  }).finally(() => { graph.stop(); });
  await new Promise(r => { rec.onstop = r; rec.stop(); });
  ctx.close();
  const blob = new Blob(parts, {type: mime.split(';')[0]});
  return {blob, ext: mime.includes('mp4') ? 'mp4' : 'webm', width: W, height: H};
}

export async function exportAudio(p, {format = 'wav', kbps = 192, from = 0, to, onProgress, signal, analysisFor} = {}) {
  to ??= projectDuration(p);
  if (to - from < 0.05) throw new Error(t('El proyecto está vacío'));
  onProgress?.(0.05);
  const mix = await renderMix(p, {from, to, analysisFor});
  onProgress?.(0.4);
  if (format === 'mp3') return {blob: await toMp3(mix, kbps, u => onProgress?.(0.4 + u * 0.6), signal), ext: 'mp3'};
  return {blob: toWav(mix, format === 'wav24' ? 24 : 16), ext: 'wav'};
}

/** Cada pista de audio en su propio WAV, todo en un ZIP */
export async function exportStems(p, {from = 0, to, onProgress, analysisFor} = {}) {
  to ??= projectDuration(p);
  const tracks = p.tracks.filter(t => t.kind === 'audio' && p.clips.some(c => c.trackId === t.id));
  if (!tracks.length) throw new Error(t('No hay pistas de audio'));
  const files = [];
  for (let i = 0; i < tracks.length; i++) {
    const tr = tracks[i];
    const mix = await renderMix(p, {from, to, onlyTrack: tr.id, analysisFor});
    files.push({name: `${String(i + 1).padStart(2, '0')} ${safeName(tr.name, 'pista')}.wav`, blob: toWav(mix, 24)});
    onProgress?.((i + 1) / tracks.length);
  }
  return {blob: await makeZip(files), ext: 'zip'};
}

export async function snapshot(p, comp0, t, res = 1080) {
  const comp = ownComp(comp0);
  const [W, H] = outputSize(p, res);
  const c = Object.assign(document.createElement('canvas'), {width: W, height: H});
  await comp.syncExact(p, t);
  comp.draw(c.getContext('2d'), p, t, W, H);
  comp.dispose();
  return new Promise(r => c.toBlob(b => r({blob: b, ext: 'png'}), 'image/png'));
}

/* ---------- subtítulos SRT ---------- */
const srtTime = t => { const ms = Math.round(t * 1000); const h = Math.floor(ms / 3600000), m = Math.floor(ms / 60000) % 60, s = Math.floor(ms / 1000) % 60; return `${String(h).padStart(2, '0')}:${String(m).padStart(2, '0')}:${String(s).padStart(2, '0')},${String(ms % 1000).padStart(3, '0')}`; };
export function toSrt(p) {
  const list = p.clips.filter(c => c.kind === 'text').sort((a, b) => a.start - b.start);
  if (!list.length) throw new Error(t('No hay textos en el proyecto'));
  return new Blob([list.map((c, i) => `${i + 1}\n${srtTime(c.start)} --> ${srtTime(clipEnd(c))}\n${c.text.content}\n`).join('\n')], {type: 'application/x-subrip'});
}
export function fromSrt(text, trackId) {
  const out = [];
  const parse = s => { const m = s.trim().match(/(\d+):(\d+):(\d+)[,.](\d+)/); return m ? +m[1] * 3600 + +m[2] * 60 + +m[3] + +m[4] / 1000 : null; };
  for (const block of text.replace(/\r/g, '').split(/\n\s*\n/)) {
    const lines = block.trim().split('\n'); const i = lines.findIndex(l => l.includes('-->'));
    if (i < 0) continue;
    const [a, b] = lines[i].split('-->').map(parse);
    const content = lines.slice(i + 1).join('\n').replace(/<[^>]+>/g, '').trim();
    if (a == null || b == null || b <= a || !content) continue;
    out.push(makeClip('text', trackId, {start: a, dur: b - a, text: {content, size: 5.5, y: 0.86, anim: 'fade', animOut: 'fade', bg: 'rgba(0,0,0,0.55)', shadow: 0}}));
  }
  return out;
}
