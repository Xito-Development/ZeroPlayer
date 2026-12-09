/* ZeroPlayer Studio · compositor de imagen: dibuja cada fotograma (vídeos, imágenes, textos, efectos y transiciones) */
import {clamp} from './util.js';
import {clipEnd, srcTime} from './project.js';
import * as media from './media.js';

const ease = {
  out: u => 1 - Math.pow(1 - u, 3),
  inOut: u => u < 0.5 ? 4 * u * u * u : 1 - Math.pow(-2 * u + 2, 3) / 2,
  back: u => { const c1 = 1.70158, c3 = c1 + 1; return 1 + c3 * Math.pow(u - 1, 3) + c1 * Math.pow(u - 1, 2); },
};

export const TRANSITIONS = ['none', 'fade', 'cross', 'black', 'white', 'slideL', 'slideR', 'slideU', 'slideD', 'zoom', 'zoomOut', 'wipe', 'circle', 'blur', 'spin', 'glitch', 'flash'];
export const PRESETS = {
  none: '', cinema: 'contrast(1.12) saturate(0.88)', vintage: 'sepia(0.35) contrast(1.05) saturate(0.85) brightness(1.03)',
  bw: 'grayscale(1) contrast(1.15)', cool: 'saturate(1.05) hue-rotate(-12deg) brightness(1.02)', warm: 'sepia(0.18) saturate(1.25) hue-rotate(-6deg)',
  vivid: 'saturate(1.55) contrast(1.08)', fade: 'contrast(0.85) brightness(1.08) saturate(0.8)', noir: 'grayscale(1) contrast(1.5) brightness(0.9)',
  fire: 'sepia(0.3) saturate(1.8) hue-rotate(-18deg) contrast(1.1)', dream: 'saturate(1.2) brightness(1.08) blur(0.6px)',
};
export const TEXT_ANIMS = ['none', 'fade', 'pop', 'slide', 'type', 'zoom', 'blur', 'bounce', 'glow'];

// Ruido determinista para glitch y temblor
const hash = n => { const x = Math.sin(n * 127.1 + 311.7) * 43758.5453; return x - Math.floor(x); };

export class Compositor {
  constructor() {
    this.videos = new Map();         // clipId → <video>
    this.beats = [];                 // pulsos para efectos rítmicos
    this.onNeedsDraw = () => {};
    this.fontsReady = false;
  }

  videoFor(c) {
    let v = this.videos.get(c.id);
    const url = media.urlOf(c.mediaId);
    if (!url) return null;
    if (!v) {
      v = document.createElement('video');
      v.muted = true; v.playsInline = true; v.preload = 'auto'; v.crossOrigin = 'anonymous'; v.disablePictureInPicture = true;
      v.addEventListener('seeked', () => this.onNeedsDraw());
      v.addEventListener('loadeddata', () => this.onNeedsDraw());
      this.videos.set(c.id, v);
    }
    if (v.dataset.url !== url) { v.src = url; v.dataset.url = url; }
    return v;
  }

  dispose(keepIds) {
    for (const [id, v] of this.videos) if (!keepIds || !keepIds.has(id)) { v.pause(); v.removeAttribute('src'); v.load(); this.videos.delete(id); }
  }

  /** Clips visibles en el instante t (de abajo a arriba), con la "cola" del clip anterior en fundidos cruzados */
  visible(p, t) {
    const out = [];
    for (let i = p.tracks.length - 1; i >= 0; i--) {
      const tr = p.tracks[i];
      if (tr.hidden || tr.kind === 'audio') continue;
      const list = p.clips.filter(c => c.trackId === tr.id);
      for (const c of list) {
        if (t >= c.start && t < clipEnd(c)) {
          if (c.transIn?.type === 'cross' && t < c.start + c.transIn.dur) {
            const prev = list.find(x => x !== c && Math.abs(clipEnd(x) - c.start) < 0.08);
            if (prev) out.push({c: prev, tail: true});
          }
          out.push({c});
        }
      }
    }
    return out;
  }

  /** Coloca los vídeos en su sitio. playing = reproducción en marcha */
  sync(p, t, playing) {
    const used = new Set();
    for (const {c} of this.visible(p, t)) {
      if (c.kind !== 'video') continue;
      const v = this.videoFor(c); if (!v) continue;
      used.add(c.id);
      const m = p.media[c.mediaId];
      const target = clamp(srcTime(c, t), 0, Math.max(0, (m?.duration || 0) - 0.04));
      if (playing) {
        if (v.playbackRate !== c.speed) v.playbackRate = c.speed;
        if (Math.abs(v.currentTime - target) > 0.18) { try { v.currentTime = target; } catch {} }
        if (v.paused) v.play().catch(() => {});
      } else {
        if (!v.paused) v.pause();
        if (Math.abs(v.currentTime - target) > 0.015) { try { v.currentTime = target; } catch {} }
      }
    }
    // Precarga el siguiente clip de cada pista para que entre sin saltos
    for (const c of p.clips) if (c.kind === 'video' && c.start > t && c.start - t < 1.5 && !used.has(c.id)) {
      const v = this.videoFor(c); if (!v) continue; used.add(c.id);
      if (!v.paused) v.pause();
      if (Math.abs(v.currentTime - c.in) > 0.05) { try { v.currentTime = c.in; } catch {} }
    }
    for (const [id, v] of this.videos) if (!used.has(id) && !v.paused) v.pause();
  }

  /** Para exportar: espera a que cada vídeo esté justo en su fotograma */
  async syncExact(p, t) {
    const jobs = [];
    for (const {c} of this.visible(p, t)) {
      if (c.kind !== 'video') continue;
      const v = this.videoFor(c); if (!v) continue;
      const m = p.media[c.mediaId];
      const target = clamp(srcTime(c, t), 0, Math.max(0, (m?.duration || 0) - 0.04));
      if (!v.paused) v.pause();
      if (v.readyState < 2 || Math.abs(v.currentTime - target) > 0.0005) jobs.push(media.seekTo(v, target).then(() => v.readyState < 2 ? new Promise(r => { v.addEventListener('loadeddata', r, {once: true}); setTimeout(r, 1500); }) : null));
    }
    await Promise.all(jobs);
  }

  /** Dibuja el fotograma del instante t en el contexto g (W×H) */
  draw(g, p, t, W, H, opts = {}) {
    const s = p.settings; const layer = opts.layer || 'all';
    g.save();
    g.setTransform(1, 0, 0, 1, 0, 0);
    g.globalAlpha = 1; g.filter = 'none'; g.globalCompositeOperation = 'source-over';
    let vis = this.visible(p, t);
    if (layer === 'top') {        // solo los textos (van encima de los vídeos de YouTube)
      g.clearRect(0, 0, W, H);
      for (const v of vis) if (v.c.kind === 'text') { try { this.drawClip(g, p, v.c, t, W, H, v.tail); } catch (e) { opts.onError?.(e); } }
      g.restore(); return;
    }
    if (layer === 'base') vis = vis.filter(v => v.c.kind !== 'text');
    g.fillStyle = s.bg || '#000'; g.fillRect(0, 0, W, H);
    if (s.bgMode === 'blur') {
      const first = vis.find(v => v.c.kind === 'video' || v.c.kind === 'image');
      if (first) { const src = this.source(first.c, p); if (src) { g.save(); g.filter = 'blur(' + Math.round(W / 40) + 'px) brightness(0.6)'; this.drawCover(g, src.img, src.w, src.h, W, H, 1.15); g.restore(); } }
    }
    for (const v of vis) {
      try { this.drawClip(g, p, v.c, t, W, H, v.tail); } catch (e) { if (opts.onError) opts.onError(e); }
    }
    // Flash de transición sobre todo el fotograma
    for (const v of vis) {
      const c = v.c; if (v.tail) continue;
      const fl = (tr, u) => { if (tr?.type === 'flash' && u < 1) { g.save(); g.globalAlpha = (1 - u) * 0.9; g.fillStyle = '#fff'; g.fillRect(0, 0, W, H); g.restore(); } };
      if (c.transIn) fl(c.transIn, this.prog(c, t).inU);
      if (c.transOut) fl(c.transOut, this.prog(c, t).outU);
    }
    g.restore();
  }

  drawCover(g, img, iw, ih, W, H, k = 1) {
    const sc = Math.max(W / iw, H / ih) * k; const w = iw * sc, h = ih * sc;
    g.drawImage(img, (W - w) / 2, (H - h) / 2, w, h);
  }

  source(c, p) {
    if (c.kind === 'video') {
      const v = this.videos.get(c.id) || this.videoFor(c);
      if (!v || v.readyState < 2) return null;
      return {img: v, w: v.videoWidth || p.media[c.mediaId]?.width || 16, h: v.videoHeight || p.media[c.mediaId]?.height || 9};
    }
    if (c.kind === 'image') {
      const im = media.imageOf(c.mediaId); if (!im || !im.complete) return null;
      return {img: im, w: im.naturalWidth || 1, h: im.naturalHeight || 1};
    }
    return null;
  }

  prog(c, t) {
    const di = Math.min(c.transIn?.dur || 0, c.dur), dout = Math.min(c.transOut?.dur || 0, c.dur);
    const inU = c.transIn?.type && c.transIn.type !== 'none' && di > 0 ? clamp((t - c.start) / di, 0, 1) : 1;
    const outU = c.transOut?.type && c.transOut.type !== 'none' && dout > 0 ? clamp((clipEnd(c) - t) / dout, 0, 1) : 1;
    return {inU, outU};
  }

  /** Último pulso antes de t (para efectos rítmicos): devuelve segundos desde ese pulso */
  sinceBeat(t) {
    const b = this.beats; if (!b.length) return Infinity;
    let lo = 0, hi = b.length - 1, r = -1;
    while (lo <= hi) { const m = (lo + hi) >> 1; if (b[m] <= t) { r = m; lo = m + 1; } else hi = m - 1; }
    return r < 0 ? Infinity : t - b[r];
  }

  drawClip(g, p, c, t, W, H, tail) {
    const fx = c.fx || {}, tf = c.tf || {};
    const {inU, outU} = tail ? {inU: 1, outU: 1} : this.prog(c, t);
    let alpha = tf.opacity ?? 1;
    let dx = 0, dy = 0, sc = 1, rot = 0, blur = 0, clipFn = null, overlay = null, glitch = fx.glitch || 0;
    const apply = (type, u, dir) => {        // u: 0 = fuera, 1 = dentro del todo
      if (!type || type === 'none' || u >= 1) return;
      const e = ease.out(u);
      switch (type) {
        case 'fade': case 'cross': alpha *= e; break;
        case 'black': overlay = {color: '#000', a: 1 - e}; break;
        case 'white': overlay = {color: '#fff', a: 1 - e}; break;
        case 'slideL': dx += (1 - e) * W * dir; break;
        case 'slideR': dx -= (1 - e) * W * dir; break;
        case 'slideU': dy += (1 - e) * H * dir; break;
        case 'slideD': dy -= (1 - e) * H * dir; break;
        case 'zoom': sc *= 1 + (1 - e) * 0.35; alpha *= e; break;
        case 'zoomOut': sc *= 0.55 + 0.45 * ease.back(u); alpha *= Math.min(1, u * 2); break;
        case 'wipe': { const k = e; clipFn = gg => { gg.beginPath(); dir > 0 ? gg.rect(0, 0, W * k, H) : gg.rect(W * (1 - k), 0, W * k, H); gg.clip(); }; break; }
        case 'circle': { const r = Math.hypot(W, H) / 2 * e; clipFn = gg => { gg.beginPath(); gg.arc(W / 2, H / 2, Math.max(0.1, r), 0, Math.PI * 2); gg.clip(); }; break; }
        case 'blur': blur += (1 - e) * 24; alpha *= Math.min(1, e * 1.5); break;
        case 'spin': rot += (1 - e) * Math.PI * 0.5 * dir; sc *= 0.6 + 0.4 * e; alpha *= e; break;
        case 'glitch': glitch = Math.max(glitch, 1 - u); alpha *= u < 0.15 ? u / 0.15 : 1; break;
        case 'flash': break;
      }
    };
    apply(c.transIn?.type, inU, 1);
    apply(c.transOut?.type, outU, -1);
    if (alpha <= 0.001) return;

    // Efectos rítmicos
    const sb = (fx.beatZoom || fx.beatFlash) ? this.sinceBeat(t) : Infinity;
    if (fx.beatZoom && sb < 0.5) sc *= 1 + fx.beatZoom * 0.12 * Math.exp(-sb * 9);
    if (fx.shake) { const k = fx.shake * W * 0.012; dx += (hash(Math.floor(t * 30)) - 0.5) * k * 2; dy += (hash(Math.floor(t * 30) + 7) - 0.5) * k * 2; }

    g.save();
    if (clipFn) clipFn(g);
    g.globalAlpha = clamp(alpha, 0, 1);
    const filters = [];
    if (fx.preset && PRESETS[fx.preset]) filters.push(PRESETS[fx.preset]);
    if (fx.brightness) filters.push(`brightness(${1 + fx.brightness})`);
    if (fx.contrast) filters.push(`contrast(${1 + fx.contrast})`);
    if (fx.saturate) filters.push(`saturate(${1 + fx.saturate})`);
    if (fx.hue) filters.push(`hue-rotate(${fx.hue}deg)`);
    if (fx.grayscale) filters.push(`grayscale(${fx.grayscale})`);
    if (fx.sepia) filters.push(`sepia(${fx.sepia})`);
    if (fx.invert) filters.push(`invert(${fx.invert})`);
    const bl = (fx.blur || 0) * W / 200 + blur * W / 1920;
    if (bl > 0.2) filters.push(`blur(${bl.toFixed(1)}px)`);
    g.filter = filters.length ? filters.join(' ') : 'none';

    if (c.kind === 'text') this.drawText(g, c, t, W, H, {dx, dy, sc, rot});
    else {
      const src = this.source(c, p);
      if (src) {
        // Encaje en el lienzo
        let w, h;
        const fit = tf.fit || 'contain';
        if (fit === 'fill') { w = W; h = H; }
        else { const k = fit === 'cover' ? Math.max(W / src.w, H / src.h) : Math.min(W / src.w, H / src.h); w = src.w * k; h = src.h * k; }
        // Ken Burns
        const life = clamp((t - c.start) / Math.max(0.01, c.dur), 0, 1);
        let kx = 0, ky = 0, ks = 1;
        switch (tf.kenburns) {
          case 'in': ks = 1 + 0.18 * life; break;
          case 'out': ks = 1.18 - 0.18 * life; break;
          case 'left': ks = 1.15; kx = (0.5 - life) * W * 0.12; break;
          case 'right': ks = 1.15; kx = (life - 0.5) * W * 0.12; break;
          case 'up': ks = 1.15; ky = (0.5 - life) * H * 0.12; break;
        }
        const S = (tf.scale ?? 1) * sc * ks;
        g.translate(W / 2 + (tf.x || 0) * W + dx + kx, H / 2 + (tf.y || 0) * H + dy + ky);
        if (tf.rot || rot) g.rotate((tf.rot || 0) * Math.PI / 180 + rot);
        g.scale(S * (tf.flipX ? -1 : 1), S);
        if (glitch > 0.01) this.drawGlitch(g, src, w, h, t, glitch);
        else g.drawImage(src.img, -w / 2, -h / 2, w, h);
        g.setTransform(1, 0, 0, 1, 0, 0);
      }
    }
    g.filter = 'none';

    // Capas encima del clip
    if (fx.vignette) {
      const gr = g.createRadialGradient(W / 2, H / 2, Math.min(W, H) * 0.3, W / 2, H / 2, Math.hypot(W, H) / 2);
      gr.addColorStop(0, 'rgba(0,0,0,0)'); gr.addColorStop(1, `rgba(0,0,0,${0.85 * fx.vignette})`);
      g.fillStyle = gr; g.fillRect(0, 0, W, H);
    }
    if (fx.letterbox) { const bh = H * 0.12 * fx.letterbox; g.fillStyle = '#000'; g.fillRect(0, 0, W, bh); g.fillRect(0, H - bh, W, bh); }
    if (fx.beatFlash && sb < 0.25) { g.globalAlpha = fx.beatFlash * 0.55 * Math.exp(-sb * 14); g.fillStyle = '#fff'; g.fillRect(0, 0, W, H); }
    if (overlay) { g.globalAlpha = clamp(overlay.a, 0, 1); g.fillStyle = overlay.color; g.fillRect(0, 0, W, H); }
    g.restore();
  }

  drawGlitch(g, src, w, h, t, k) {
    const slices = 12; const f = Math.floor(t * 24);
    for (let i = 0; i < slices; i++) {
      const sy = src.h * i / slices, sh = src.h / slices;
      const off = (hash(f * 13 + i) - 0.5) * w * 0.12 * k * (hash(f + i * 3) > 0.55 ? 1 : 0.15);
      g.drawImage(src.img, 0, sy, src.w, sh, -w / 2 + off, -h / 2 + h * i / slices, w, h / slices + 1);
    }
    if (k > 0.3) {
      g.globalCompositeOperation = 'lighter'; g.globalAlpha *= 0.35 * k;
      g.drawImage(src.img, -w / 2 + w * 0.012 * k, -h / 2, w, h);
      g.globalCompositeOperation = 'source-over';
    }
  }

  drawText(g, c, t, W, H, {dx, dy, sc, rot}) {
    const T = c.text; if (!T || !T.content) return;
    let content = T.upper ? T.content.toUpperCase() : T.content;
    const size = Math.max(4, (T.size / 100) * H);
    const local = t - c.start, rem = clipEnd(c) - t;
    const AIN = Math.min(0.6, c.dur / 3), AOUT = Math.min(0.45, c.dur / 3);
    const ui = clamp(local / AIN, 0, 1), uo = clamp(rem / AOUT, 0, 1);
    let a = 1, s = 1, ox = 0, oy = 0, bl = 0, chars = Infinity, glow = 0;
    const anim = (type, u, out) => {
      if (u >= 1) return; const e = ease.out(u);
      switch (type) {
        case 'fade': a *= e; break;
        case 'pop': s *= out ? 0.7 + 0.3 * e : 0.4 + 0.6 * ease.back(u); a *= Math.min(1, u * 3); break;
        case 'slide': oy += (1 - e) * size * 1.2 * (out ? -1 : 1); a *= e; break;
        case 'zoom': s *= 1 + (1 - e) * 0.8; a *= e; break;
        case 'blur': bl = Math.max(bl, (1 - e) * size * 0.4); a *= e; break;
        case 'bounce': oy -= Math.abs(Math.sin(u * Math.PI * 2.5)) * (1 - u) * size; a *= Math.min(1, u * 4); break;
        case 'type': if (!out) chars = Math.floor(content.length * u); else a *= e; break;
        case 'glow': glow = Math.max(glow, 1 - u); a *= e; break;
      }
    };
    anim(T.anim, ui, false); anim(T.animOut || 'fade', uo, true);
    if (T.anim === 'glow' || T.animOut === 'glow') glow = Math.max(glow, 0.4 + 0.3 * Math.sin(t * 4));
    if (chars < content.length) content = content.slice(0, Math.max(0, chars));
    if (a <= 0.001 || !content) return;
    const lines = content.split('\n');
    const fam = T.font === 'Unbounded' ? '"Unbounded", sans-serif' : T.font === 'Serif' ? 'Georgia, serif' : T.font === 'Mono' ? 'ui-monospace, Menlo, monospace' : '"Outfit", system-ui, sans-serif';
    g.font = `${T.weight || 700} ${size}px ${fam}`;
    if ('letterSpacing' in g) g.letterSpacing = (T.spacing || 0) * size / 10 + 'px';
    g.textAlign = T.align || 'center'; g.textBaseline = 'middle';
    const lh = size * 1.18;
    const widths = lines.map(l => g.measureText(l).width); const maxW = Math.max(...widths, 1);
    const cx = (T.x ?? 0.5) * W + dx + ox, cy = (T.y ?? 0.8) * H + dy + oy;
    g.translate(cx, cy); if (rot) g.rotate(rot); g.scale(s * sc, s * sc);
    g.globalAlpha *= clamp(a, 0, 1);
    if (bl > 0.3) g.filter = `blur(${bl.toFixed(1)}px)`;
    const x0 = T.align === 'left' ? -maxW / 2 : T.align === 'right' ? maxW / 2 : 0;
    const top = -((lines.length - 1) * lh) / 2;
    if (T.bg) {
      const pad = size * 0.35; const bx = -maxW / 2 - pad, by = top - lh / 2 - pad * 0.4, bw = maxW + pad * 2, bh = lines.length * lh + pad * 0.8;
      g.save(); g.fillStyle = T.bg; g.beginPath(); (g.roundRect ? g.roundRect(bx, by, bw, bh, size * 0.25) : g.rect(bx, by, bw, bh)); g.fill(); g.restore();
    }
    let fill = T.color || '#fff';
    if (T.color2) { const gr = g.createLinearGradient(-maxW / 2, 0, maxW / 2, 0); gr.addColorStop(0, T.color); gr.addColorStop(1, T.color2); fill = gr; }
    lines.forEach((l, i) => {
      const y = top + i * lh;
      if (T.shadow) { g.shadowColor = 'rgba(0,0,0,' + (0.6 * T.shadow) + ')'; g.shadowBlur = size * 0.25 * T.shadow; g.shadowOffsetY = size * 0.05 * T.shadow; }
      if (glow > 0) { g.shadowColor = T.color2 || T.color || '#FF8A1F'; g.shadowBlur = size * 0.8 * glow; g.shadowOffsetY = 0; }
      if (T.stroke) { g.lineJoin = 'round'; g.lineWidth = size * 0.08 * T.stroke; g.strokeStyle = T.strokeColor || '#000'; g.strokeText(l, x0, y); }
      g.fillStyle = fill; g.fillText(l, x0, y);
      g.shadowColor = 'transparent'; g.shadowBlur = 0; g.shadowOffsetY = 0;
    });
    g.setTransform(1, 0, 0, 1, 0, 0);
  }
}
