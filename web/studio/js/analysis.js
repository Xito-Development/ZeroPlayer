/* ZeroPlayer Studio · pide el análisis de ritmo al trabajador en segundo plano */
import {t} from './i18n.js';
import * as media from './media.js';

let worker = null; const waiting = new Map();
function getWorker() {
  if (worker) return worker;
  worker = new Worker(new URL('./analysis-worker.js', import.meta.url));
  worker.onmessage = e => {
    const {id, progress, result, error, stack} = e.data;
    const w = waiting.get(id); if (!w) return;
    if (progress != null) { w.onProgress(progress); return; }
    waiting.delete(id);
    if (error) { const err = new Error(error); err.stack = stack; w.reject(err); } else w.resolve(result);
  };
  worker.onerror = e => { for (const w of waiting.values()) w.reject(new Error(e.message || 'Fallo del analizador')); waiting.clear(); worker = null; };
  return worker;
}

/** Analiza el audio de un medio. Devuelve bpm, pulsos, compases, cambios de tempo, partes y tonalidad */
export async function analyse(mediaId, {timeSig = 4, onProgress = () => {}} = {}) {
  const data = await media.monoFor(mediaId, 22050);
  if (!data) throw new Error(t('Este archivo no tiene audio'));
  onProgress(0.03);
  const job = Math.random().toString(36).slice(2);
  return new Promise((resolve, reject) => {
    waiting.set(job, {resolve, reject, onProgress});
    getWorker().postMessage({id: job, data, sr: 22050, timeSig}, [data.buffer]);
  });
}

/** Tempo a partir de toques (tap tempo) */
export class TapTempo {
  constructor() { this.taps = []; }
  tap() {
    const now = performance.now();
    if (this.taps.length && now - this.taps[this.taps.length - 1] > 2000) this.taps = [];
    this.taps.push(now); if (this.taps.length > 8) this.taps.shift();
    if (this.taps.length < 2) return null;
    const d = []; for (let i = 1; i < this.taps.length; i++) d.push(this.taps[i] - this.taps[i - 1]);
    d.sort((a, b) => a - b);
    return Math.round(60000 / d[d.length >> 1] * 10) / 10;
  }
}

/** Busca silencios en un clip de audio (para cortarlos). Devuelve tramos [a, b] en segundos del proyecto */
export function silences(c, {threshold = 0.02, minLen = 0.5} = {}) {
  const pk = media.peaksOf(c.mediaId); if (!pk) return [];
  const R = media.PEAK_RATE; const out = []; let open = -1;
  const n = Math.ceil(c.dur * R);
  for (let i = 0; i <= n; i++) {
    const t = c.start + i / R; const j = Math.floor((c.in + (i / R) * c.speed) * R) * 2;
    const a = Math.max(Math.abs(pk[j] || 0), Math.abs(pk[j + 1] || 0)) * c.volume;
    const quiet = a < threshold && i < n;
    if (quiet && open < 0) open = t;
    else if (!quiet && open >= 0) { if (t - open >= minLen) out.push([open, t]); open = -1; }
  }
  return out;
}

/** Pico del audio de un clip (para normalizar) */
export function clipPeak(c) {
  const pk = media.peaksOf(c.mediaId); if (!pk) return 0;
  const R = media.PEAK_RATE; let m = 0;
  const a = Math.floor(c.in * R), b = Math.ceil((c.in + c.dur * c.speed) * R);
  for (let i = a; i < b; i++) m = Math.max(m, Math.abs(pk[i * 2] || 0), Math.abs(pk[i * 2 + 1] || 0));
  return m;
}
