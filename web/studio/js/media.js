/* ZeroPlayer Studio · archivos de medios: importar, decodificar audio, formas de onda y miniaturas */
import {t} from './i18n.js';
import {uid, reportError} from './util.js';
import * as store from './store.js';

export const SR = 48000;            // frecuencia de trabajo de todo el audio
const PEAKS_PER_SEC = 100;

const urls = new Map();          // mediaId → objectURL
const blobs = new Map();         // mediaId → Blob
const buffers = new Map();       // mediaId → AudioBuffer (o null si no tiene audio)
const reversed = new Map();      // mediaId → AudioBuffer al revés
const peaks = new Map();         // mediaId → Float32Array [min,max,...]
const images = new Map();        // mediaId → HTMLImageElement
const thumbs = new Map();        // mediaId → [{t, bmp}]
const pending = new Map();       // mediaId → Promise de carga

let onChange = () => {};
export function setOnChange(fn) { onChange = fn; }

export function kindOf(file) {
  const t = (file.type || '').toLowerCase(); const n = (file.name || '').toLowerCase();
  if (t.startsWith('video/') || /\.(mp4|webm|mov|mkv|m4v|ogv|3gp|avi)$/.test(n)) return 'video';
  if (t.startsWith('audio/') || /\.(mp3|wav|ogg|oga|m4a|aac|flac|opus|weba|aif|aiff|wma)$/.test(n)) return 'audio';
  if (t.startsWith('image/') || /\.(png|jpe?g|gif|webp|avif|bmp|svg)$/.test(n)) return 'image';
  return null;
}

export const urlOf = id => urls.get(id);
export const bufferOf = id => buffers.get(id) || null;
export const peaksOf = id => peaks.get(id);
export const imageOf = id => images.get(id);
export const thumbsOf = id => thumbs.get(id);
export const blobOf = id => blobs.get(id);

export function reversedOf(id) {
  if (reversed.has(id)) return reversed.get(id);
  const b = buffers.get(id); if (!b) return null;
  const r = new AudioBuffer({length: b.length, numberOfChannels: b.numberOfChannels, sampleRate: b.sampleRate});
  for (let ch = 0; ch < b.numberOfChannels; ch++) { const d = b.getChannelData(ch).slice(); d.reverse(); r.copyToChannel(d, ch); }
  reversed.set(id, r); return r;
}

function waitMeta(v) {
  return new Promise((res, rej) => {
    if (v.readyState >= 1) return res();
    const ok = () => { clean(); res(); }, ko = () => { clean(); rej(new Error(t('No se pudo leer el vídeo'))); };
    const clean = () => { v.removeEventListener('loadedmetadata', ok); v.removeEventListener('error', ko); };
    v.addEventListener('loadedmetadata', ok); v.addEventListener('error', ko);
  });
}

async function decodeAudio(blob) {
  const ab = await blob.arrayBuffer();
  const ctx = new OfflineAudioContext(2, SR, SR);
  try { return await ctx.decodeAudioData(ab); } catch { return null; }
}

function computePeaks(buf) {
  const n = Math.ceil(buf.duration * PEAKS_PER_SEC);
  const out = new Float32Array(n * 2);
  const step = buf.sampleRate / PEAKS_PER_SEC;
  const chs = []; for (let c = 0; c < buf.numberOfChannels; c++) chs.push(buf.getChannelData(c));
  for (let i = 0; i < n; i++) {
    let mn = 0, mx = 0;
    const a = Math.floor(i * step), b = Math.min(buf.length, Math.floor((i + 1) * step));
    for (let j = a; j < b; j += 2) {
      let v = 0; for (const d of chs) v += d[j]; v /= chs.length;
      if (v < mn) mn = v; if (v > mx) mx = v;
    }
    out[i * 2] = mn; out[i * 2 + 1] = mx;
  }
  return out;
}
export const PEAK_RATE = PEAKS_PER_SEC;

/** Información básica de un archivo nuevo */
async function probe(id, file, kind) {
  const info = {id, name: file.name || 'archivo', type: kind, mime: file.type || '', size: file.size, duration: 0, width: 0, height: 0, hasAudio: false, added: Date.now()};
  const url = URL.createObjectURL(file); urls.set(id, url); blobs.set(id, file);
  if (kind === 'video') {
    const v = document.createElement('video'); v.preload = 'metadata'; v.muted = true; v.src = url;
    await waitMeta(v);
    info.duration = isFinite(v.duration) ? v.duration : 0; info.width = v.videoWidth; info.height = v.videoHeight;
    v.removeAttribute('src'); v.load();
  } else if (kind === 'image') {
    const img = new Image(); img.src = url; await img.decode();
    info.width = img.naturalWidth || 1920; info.height = img.naturalHeight || 1080; info.duration = 0;
    images.set(id, img);
  }
  if (kind !== 'image') {
    const b = await decodeAudio(file);
    if (b) { buffers.set(id, b); peaks.set(id, computePeaks(b)); info.hasAudio = true; if (!info.duration) info.duration = b.duration; }
    else buffers.set(id, null);
    if (kind === 'audio' && !b) throw new Error(t('Formato de audio no compatible con este navegador'));
  }
  return info;
}

/** Importa un archivo: lo guarda en el dispositivo y devuelve su información */
export async function importFile(file) {
  const kind = kindOf(file);
  if (!kind) throw new Error(t('Tipo de archivo no compatible: ') + (file.name || ''));
  const id = uid('m');
  const info = await probe(id, file, kind);
  await store.putBlob(id, file);
  if (kind === 'video') makeThumbs(id, info).catch(reportError);
  return info;
}

/** Carga en memoria los archivos de un proyecto abierto */
export function ensureLoaded(info) {
  const id = info.id;
  if (info.type === 'youtube') return Promise.resolve(true);   // se reproduce con el reproductor de YouTube
  if (urls.has(id) && (info.type === 'image' ? images.has(id) : buffers.has(id))) return Promise.resolve(true);
  if (pending.has(id)) return pending.get(id);
  const p = (async () => {
    const blob = blobs.get(id) || await store.getBlob(id);
    if (!blob) return false;
    blobs.set(id, blob);
    if (!urls.has(id)) urls.set(id, URL.createObjectURL(blob));
    if (info.type === 'image') { const img = new Image(); img.src = urls.get(id); await img.decode().catch(() => {}); images.set(id, img); }
    else {
      const b = await decodeAudio(blob);
      buffers.set(id, b); if (b) peaks.set(id, computePeaks(b));
      if (info.type === 'video') makeThumbs(id, info).catch(reportError);
    }
    onChange(id);
    return true;
  })().finally(() => pending.delete(id));
  pending.set(id, p);
  return p;
}

export const isMissing = (id, info) => info?.type !== 'youtube' && !urls.has(id) && !pending.has(id);

/** Miniaturas de un vídeo para la línea de tiempo */
async function makeThumbs(id, info) {
  if (thumbs.has(id) || !info.duration) return;
  const v = document.createElement('video'); v.muted = true; v.preload = 'auto'; v.playsInline = true; v.src = urls.get(id);
  await waitMeta(v);
  const n = Math.min(60, Math.max(4, Math.ceil(info.duration / 2)));
  const h = 54, w = Math.max(32, Math.round(h * (info.width || 16) / (info.height || 9)));
  const cv = new OffscreenCanvas(w, h); const g = cv.getContext('2d');
  const list = []; thumbs.set(id, list);
  for (let i = 0; i < n; i++) {
    const t = Math.min(info.duration - 0.05, (i + 0.5) * info.duration / n);
    await seekTo(v, t);
    g.drawImage(v, 0, 0, w, h);
    list.push({t, bmp: await createImageBitmap(cv)});
    if (i % 4 === 3) onChange(id);
  }
  v.removeAttribute('src'); v.load();
  onChange(id);
}

export function seekTo(v, t) {
  return new Promise(res => {
    if (Math.abs(v.currentTime - t) < 0.001 && v.readyState >= 2) return res();
    let done = false;
    const fin = () => { if (done) return; done = true; v.removeEventListener('seeked', fin); clearTimeout(to); res(); };
    const to = setTimeout(fin, 2500);
    v.addEventListener('seeked', fin);
    try { v.currentTime = t; } catch { fin(); }
  });
}

/** Datos mono a 22050 Hz para el análisis de ritmo */
export async function monoFor(id, sr = 22050) {
  const b = buffers.get(id); if (!b) return null;
  const off = new OfflineAudioContext(1, Math.ceil(b.duration * sr), sr);
  const s = off.createBufferSource(); s.buffer = b; s.connect(off.destination); s.start();
  const r = await off.startRendering();
  return r.getChannelData(0);
}

/** Libera memoria de archivos que ya no usa ningún proyecto abierto */
export function forgetAll() {
  for (const u of urls.values()) URL.revokeObjectURL(u);
  urls.clear(); blobs.clear(); buffers.clear(); reversed.clear(); peaks.clear(); images.clear(); thumbs.clear();
}

/** Añade un medio que llega de fuera (proyecto compartido o archivo .zpstudio) */
export async function adopt(info, blob) {
  await store.putBlob(info.id, blob);
  blobs.set(info.id, blob);
}
