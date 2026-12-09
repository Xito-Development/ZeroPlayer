/* ZeroPlayer Studio · análisis de ritmo (se ejecuta en segundo plano)
 * Entrada: {id, data: Float32Array mono, sr, timeSig}
 * Salida : {bpm, confidence, beats[], downbeats[], tempoMap[], tempoChanges[], sections[], key, camelot, start, energy[]}
 */
'use strict';

const N = 1024, HOP = 256;

function fft(re, im) {                                   // FFT radix-2 en el sitio
  const n = re.length;
  for (let i = 1, j = 0; i < n; i++) {
    let bit = n >> 1;
    for (; j & bit; bit >>= 1) j ^= bit;
    j ^= bit;
    if (i < j) { let t = re[i]; re[i] = re[j]; re[j] = t; t = im[i]; im[i] = im[j]; im[j] = t; }
  }
  for (let len = 2; len <= n; len <<= 1) {
    const ang = -2 * Math.PI / len, wr = Math.cos(ang), wi = Math.sin(ang);
    for (let i = 0; i < n; i += len) {
      let cr = 1, ci = 0;
      for (let j = 0; j < len / 2; j++) {
        const a = i + j, b = a + len / 2;
        const xr = re[b] * cr - im[b] * ci, xi = re[b] * ci + im[b] * cr;
        re[b] = re[a] - xr; im[b] = im[a] - xi; re[a] += xr; im[a] += xi;
        const ncr = cr * wr - ci * wi; ci = cr * wi + ci * wr; cr = ncr;
      }
    }
  }
}

function median(a) { const s = [...a].sort((x, y) => x - y); return s.length ? s[s.length >> 1] : 0; }

function analyse(x, sr, timeSig, report) {
  const frames = Math.max(1, Math.floor((x.length - N) / HOP) + 1);
  const fps = sr / HOP;
  const win = new Float32Array(N); for (let i = 0; i < N; i++) win[i] = 0.5 - 0.5 * Math.cos(2 * Math.PI * i / N);
  const bins = N / 2;
  const prev = new Float32Array(bins);
  const onset = new Float32Array(frames), low = new Float32Array(frames), rms = new Float32Array(frames), lowE = new Float32Array(frames);
  const chroma = new Float64Array(12);
  const re = new Float64Array(N), im = new Float64Array(N);
  const lowBin = Math.round(200 * N / sr), kickBin = Math.round(150 * N / sr);
  // tabla de clase de nota por bin
  const pc = new Int8Array(bins).fill(-1);
  for (let k = 2; k < bins; k++) { const f = k * sr / N; if (f < 55 || f > 4200) continue; pc[k] = ((Math.round(12 * Math.log2(f / 440)) % 12) + 12 + 9) % 12; }

  for (let f = 0; f < frames; f++) {
    const o = f * HOP; let e = 0;
    for (let i = 0; i < N; i++) { const v = x[o + i] || 0; re[i] = v * win[i]; im[i] = 0; e += v * v; }
    rms[f] = Math.sqrt(e / N);
    fft(re, im);
    let flux = 0, lf = 0, le = 0;
    for (let k = 1; k < bins; k++) {
      const mag = Math.sqrt(re[k] * re[k] + im[k] * im[k]);
      const lm = Math.log1p(100 * mag);
      const d = lm - prev[k]; if (d > 0) { flux += d; if (k <= lowBin) lf += d; }
      if (k <= kickBin) le += mag;
      prev[k] = lm;
      if (pc[k] >= 0) chroma[pc[k]] += mag * mag;
    }
    onset[f] = flux; low[f] = lf; lowE[f] = le;
    if (f % 2000 === 0) report(0.05 + 0.45 * f / frames);
  }

  // Envolvente de ataques: quitar media local y normalizar
  const env = new Float32Array(frames);
  const W = Math.round(fps * 0.5);
  let acc = 0; const q = [];
  for (let i = 0; i < frames; i++) {
    q.push(onset[i]); acc += onset[i]; if (q.length > W) acc -= q.shift();
    env[i] = Math.max(0, onset[i] - acc / q.length);
  }
  let mx = 0; for (const v of env) if (v > mx) mx = v;
  if (mx > 0) for (let i = 0; i < frames; i++) env[i] /= mx;

  // Comienzo de la música (primer momento con sonido real)
  let peakR = 0; for (const v of rms) if (v > peakR) peakR = v;
  let start = 0; for (let i = 0; i < frames; i++) if (rms[i] > peakR * 0.03) { start = i / fps; break; }

  // --- Tempo por autocorrelación ---
  const minB = 60, maxB = 200;
  const lagMin = Math.floor(60 * fps / maxB), lagMax = Math.ceil(60 * fps / minB);
  const prior = bpm => Math.exp(-0.5 * Math.pow(Math.log2(bpm / 120) / 0.9, 2));
  function tempoOf(a, b) {
    const ac = new Float64Array(lagMax * 2 + 2);
    for (let lag = lagMin; lag <= Math.min(lagMax * 2, b - a - 1); lag++) {
      let s = 0; for (let i = a; i + lag < b; i++) s += env[i] * env[i + lag];
      ac[lag] = s / (b - a - lag);
    }
    let best = 0, bestL = 0;
    for (let lag = lagMin; lag <= lagMax; lag++) {
      const sc = (ac[lag] + 0.5 * (ac[lag * 2] || 0)) * prior(60 * fps / lag);
      if (sc > best) { best = sc; bestL = lag; }
    }
    if (!bestL) return {bpm: 120, conf: 0};
    // interpolación parabólica para afinar
    const y0 = ac[bestL - 1] || 0, y1 = ac[bestL], y2 = ac[bestL + 1] || 0;
    const den = y0 - 2 * y1 + y2; const d = den ? 0.5 * (y0 - y2) / den : 0;
    const lag = bestL + Math.max(-0.5, Math.min(0.5, d));
    let mean = 0; for (let l = lagMin; l <= lagMax; l++) mean += ac[l]; mean /= (lagMax - lagMin + 1);
    return {bpm: 60 * fps / lag, conf: mean > 0 ? Math.min(1, (y1 / mean - 1) / 3) : 0};
  }
  const global = tempoOf(0, frames);
  report(0.6);

  // Tempo por ventanas de 8 s → mapa de tempo y cambios
  const wl = Math.round(8 * fps), wh = Math.round(2 * fps);
  const local = [];
  for (let a = 0; a + wl <= frames; a += wh) {
    let t = tempoOf(a, a + wl).bpm;
    // pliega mitades / dobles al tempo global
    for (const k of [2, 0.5, 1.5, 2 / 3]) if (Math.abs(t * k / global.bpm - 1) < 0.04) t = t * k;
    local.push({t: (a + wl / 2) / fps, bpm: t});
  }
  if (!local.length) local.push({t: 0, bpm: global.bpm});
  const smooth = local.map((w, i) => ({t: w.t, bpm: median(local.slice(Math.max(0, i - 2), i + 3).map(z => z.bpm))}));
  const segs = [{t: 0, bpm: smooth[0].bpm, n: 0, sum: 0}];
  for (let i = 0; i < smooth.length; i++) {
    const cur = segs[segs.length - 1]; const ref = cur.n ? cur.sum / cur.n : cur.bpm;
    if (Math.abs(smooth[i].bpm / ref - 1) > 0.035) {
      // ¿se mantiene al menos 3 ventanas?
      const nx = smooth.slice(i, i + 3);
      if (nx.length === 3 && nx.every(z => Math.abs(z.bpm / smooth[i].bpm - 1) < 0.03)) { segs.push({t: Math.max(0, smooth[i].t - 4), bpm: smooth[i].bpm, n: 0, sum: 0}); continue; }
    }
    cur.n++; cur.sum += smooth[i].bpm;
  }
  const tempoMap = segs.map(s => ({t: +s.t.toFixed(3), bpm: +(s.n ? s.sum / s.n : s.bpm).toFixed(2)}));
  if (tempoMap.length === 1) tempoMap[0].bpm = +global.bpm.toFixed(2);
  const tempoChanges = [];
  for (let i = 1; i < tempoMap.length; i++) tempoChanges.push({t: tempoMap[i].t, from: tempoMap[i - 1].bpm, to: tempoMap[i].bpm});
  report(0.7);

  // --- Seguimiento de pulsos (programación dinámica) ---
  const OFF = (N / 2) / sr;   // el fotograma se refiere al centro de la ventana
  const lowAt = f => { let s = 0; for (let k = -2; k <= 2; k++) s += (low[Math.round(f) + k] || 0); return s; };
  function track() {
    const periodAt = f => { const t = f / fps; let b = tempoMap[0].bpm; for (const s of tempoMap) if (s.t <= t) b = s.bpm; return 60 * fps / b; };
    const score = new Float64Array(frames), back = new Int32Array(frames).fill(-1);
    const tight = 100;
    for (let i = 0; i < frames; i++) {
      const P = periodAt(i);
      let best = 0, bi = -1;
      const a = Math.max(0, Math.round(i - 2 * P)), b = Math.round(i - P / 2);
      for (let p = a; p <= b; p++) {
        const s = score[p] - tight * Math.pow(Math.log((i - p) / P), 2);
        if (s > best || bi < 0) { best = s; bi = p; }
      }
      score[i] = env[i] + (bi >= 0 ? Math.max(0, best) : 0); back[i] = bi >= 0 && best > 0 ? bi : -1;
    }
    let end = frames - 1, bestS = -1;
    for (let i = Math.max(0, Math.round(frames - periodAt(frames - 1))); i < frames; i++) if (score[i] > bestS) { bestS = score[i]; end = i; }
    let bf = [];
    for (let i = end; i >= 0; i = back[i]) { bf.push(i); if (back[i] < 0) break; }
    bf.reverse();
    // ¿Ha seguido los contratiempos (platillos) en vez de los golpes graves?
    let sOn = 0, sOff = 0;
    for (let i = 0; i + 1 < bf.length; i++) { sOn += lowAt(bf[i]); sOff += lowAt((bf[i] + bf[i + 1]) / 2); }
    if (sOff > sOn * 1.25 && bf.length > 4) {
      const sh = [];
      for (let i = 0; i + 1 < bf.length; i++) sh.push(Math.round((bf[i] + bf[i + 1]) / 2));
      const lastP = bf[bf.length - 1] - bf[bf.length - 2];
      if (bf[bf.length - 1] + lastP / 2 < frames) sh.push(Math.round(bf[bf.length - 1] + lastP / 2));
      const firstP = bf[1] - bf[0];
      if (bf[0] - firstP / 2 >= 0) sh.unshift(Math.round(bf[0] - firstP / 2));
      bf = sh;
    }
    // afina cada pulso al ataque más fuerte cercano (±2 fotogramas)
    return bf.map(f => { let best = f, bv = -1; for (let k = -2; k <= 2; k++) { const v = (env[f + k] || 0) + 0.5 * (low[f + k] || 0) / (mx || 1); if (v > bv) { bv = v; best = f + k; } } return Math.max(0, best); });
  }
  let beatsF = track();
  if (tempoChanges.length) {
    // afina el instante de cada cambio de tempo con los pulsos reales y vuelve a seguir el ritmo
    const bt = beatsF.map(f => f / fps + OFF);
    for (let ci = 0; ci < tempoChanges.length; ci++) {
      const ch = tempoChanges[ci]; const P2 = 60 / ch.to;
      for (let i = 0; i + 3 < bt.length; i++) {
        if (bt[i] < ch.t - 6) continue; if (bt[i] > ch.t + 7) break;
        const ok = [0, 1, 2].every(k => Math.abs((bt[i + k + 1] - bt[i + k]) / P2 - 1) < 0.05);
        if (ok) { ch.t = +bt[i].toFixed(3); tempoMap[ci + 1].t = +(bt[i] - P2 * 0.5).toFixed(3); break; }
      }
    }
    beatsF = track();
    for (let ci = 0; ci < tempoChanges.length; ci++) tempoMap[ci + 1].t = tempoChanges[ci].t;
  }
  const beats = beatsF.map(f => +(f / fps + OFF).toFixed(4)).filter(t => t >= start - 0.05);
  report(0.82);

  // --- Primer tiempo de cada compás ---
  const ts = Math.max(2, timeSig || 4);
  const ph = new Float64Array(ts);
  beatsF.forEach((f, i) => { let s = 0; for (let k = 0; k <= 4; k++) s = Math.max(s, lowE[f + k] || 0); ph[i % ts] += s; });
  let phase = 0; for (let k = 1; k < ts; k++) if (ph[k] > ph[phase]) phase = k;
  const offset = beatsF.length - beats.length;   // pulsos quitados al principio
  const downbeats = beats.filter((_, i) => (i + offset) % ts === phase);

  // --- Partes de la canción (cambios de energía por compases) ---
  const sections = [];
  const energy = [];
  const hopE = Math.round(fps / 2);
  for (let i = 0; i < frames; i += hopE) { let s = 0, n = 0; for (let j = i; j < Math.min(frames, i + hopE); j++) { s += rms[j] * rms[j]; n++; } energy.push(+(10 * Math.log10(s / Math.max(1, n) + 1e-10)).toFixed(1)); }
  if (downbeats.length > 8) {
    const barE = downbeats.map((t, i) => {
      const a = Math.round(t * fps), b = Math.round((downbeats[i + 1] || t + 4 * 60 / global.bpm) * fps);
      let s = 0, n = 0; for (let j = a; j < Math.min(frames, b); j++) { s += rms[j] * rms[j]; n++; }
      return 10 * Math.log10(s / Math.max(1, n) + 1e-10);
    });
    const K = 4; let lastIdx = -99;
    const nov = barE.map((_, i) => {
      if (i < K || i + K > barE.length) return 0;
      let a = 0, b = 0; for (let k = 1; k <= K; k++) { a += barE[i - k]; b += barE[i + k - 1]; }
      return (b - a) / K;
    });
    for (let i = K; i < nov.length - K; i++) {
      const v = nov[i];
      if (Math.abs(v) < 3) continue;
      if (Math.abs(v) < Math.abs(nov[i - 1]) || Math.abs(v) < Math.abs(nov[i + 1])) continue;
      if (i - lastIdx < 4) continue;
      lastIdx = i;
      sections.push({t: downbeats[i], type: v > 0 ? 'up' : 'down', db: +v.toFixed(1)});
    }
    // el mayor subidón = "drop"
    let bi = -1; for (let i = 0; i < sections.length; i++) if (sections[i].type === 'up' && (bi < 0 || sections[i].db > sections[bi].db)) bi = i;
    if (bi >= 0 && sections[bi].db > 5) sections[bi].type = 'drop';
  }

  // --- Tonalidad (Krumhansl) ---
  const maj = [6.35, 2.23, 3.48, 2.33, 4.38, 4.09, 2.52, 5.19, 2.39, 3.66, 2.29, 2.88];
  const min = [6.33, 2.68, 3.52, 5.38, 2.60, 3.53, 2.54, 4.75, 3.98, 2.69, 3.34, 3.17];
  const names = ['C', 'C#', 'D', 'D#', 'E', 'F', 'F#', 'G', 'G#', 'A', 'A#', 'B'];
  const corr = (prof, r) => {
    const a = [...chroma], b = prof.map((_, i) => prof[(i - r + 12) % 12]);
    const ma = a.reduce((s, v) => s + v, 0) / 12, mb = b.reduce((s, v) => s + v, 0) / 12;
    let num = 0, da = 0, db = 0; for (let i = 0; i < 12; i++) { num += (a[i] - ma) * (b[i] - mb); da += (a[i] - ma) ** 2; db += (b[i] - mb) ** 2; }
    return num / Math.sqrt(da * db || 1);
  };
  let key = 'C', mode = 'major', bc = -2;
  for (let r = 0; r < 12; r++) { const a = corr(maj, r), b = corr(min, r); if (a > bc) { bc = a; key = names[r]; mode = 'major'; } if (b > bc) { bc = b; key = names[r]; mode = 'minor'; } }
  const camMaj = {C: '8B', 'C#': '3B', D: '10B', 'D#': '5B', E: '12B', F: '7B', 'F#': '2B', G: '9B', 'G#': '4B', A: '11B', 'A#': '6B', B: '1B'};
  const camMin = {C: '5A', 'C#': '12A', D: '7A', 'D#': '2A', E: '9A', F: '4A', 'F#': '11A', G: '6A', 'G#': '1A', A: '8A', 'A#': '3A', B: '10A'};
  report(1);

  let peak = 0; for (let i = 0; i < x.length; i++) { const v = Math.abs(x[i]); if (v > peak) peak = v; }
  let sum = 0; for (let i = 0; i < x.length; i++) sum += x[i] * x[i];
  return {
    bpm: +global.bpm.toFixed(2), confidence: +Math.max(0, global.conf).toFixed(2), beats, downbeats, tempoMap, tempoChanges, sections,
    key: key + (mode === 'minor' ? 'm' : ''), keyName: key + ' ' + (mode === 'minor' ? 'menor' : 'mayor'), camelot: (mode === 'minor' ? camMin : camMaj)[key],
    start: +start.toFixed(3), energy, energyRate: 2, peakDb: +(20 * Math.log10(peak + 1e-9)).toFixed(1), rmsDb: +(10 * Math.log10(sum / Math.max(1, x.length) + 1e-12)).toFixed(1),
    duration: x.length / sr, timeSig: ts, version: 1,
  };
}

self.onmessage = e => {
  const {id, data, sr, timeSig} = e.data;
  try {
    const res = analyse(data, sr, timeSig, p => self.postMessage({id, progress: p}));
    self.postMessage({id, result: res});
  } catch (err) {
    self.postMessage({id, error: String(err && err.message || err), stack: String(err && err.stack || '')});
  }
};
