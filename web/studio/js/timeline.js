/* ZeroPlayer Studio · línea de tiempo (lienzo): pistas, clips, ondas, miniaturas, pulsos, recorte, fundidos y arrastre */
import {el, clamp, fmtTime, isTouch} from './util.js';
import {clipEnd, maxDur, fits, linkedOf} from './project.js';
import * as media from './media.js';
import {t} from './i18n.js';
import {ICONS} from './ui.js';

const RULER = 30;
const HEAD_W = 156;

export class Timeline {
  constructor(app, wrap) {
    this.app = app;
    this.wrap = wrap;
    this.heads = el('div.tl-heads');
    this.headsInner = el('div.tl-heads-inner');
    this.heads.append(el('div.tl-corner'), this.headsInner);
    this.canvas = el('canvas.tl-canvas');
    // Barra para deslizarse en horizontal (arrastrar, clic para saltar, rueda encima)
    this.hthumb = el('div.tl-hthumb');
    this.hbar = el('div.tl-hbar', {title: t('Desliza para moverte por la línea de tiempo')}, this.hthumb);
    this.area = el('div.tl-area', {}, this.canvas, this.hbar);
    wrap.append(this.heads, this.area);
    this.g = this.canvas.getContext('2d');
    this.pps = 60; this.scrollX = 0; this.scrollY = 0;
    this.dirty = true; this.drag = null; this.hover = null; this.snapLine = null;
    this.pointers = new Map();
    this.ro = new ResizeObserver(() => this.resize()); this.ro.observe(this.area);
    this.bind();
    this.loop();
  }

  get p() { return this.app.project; }
  trackH(tr) { const m = isTouch() ? 0.9 : 1; return Math.round((tr.kind === 'text' ? 40 : tr.kind === 'video' ? 60 : 62) * m * (tr.big ? 1.6 : 1)); }
  trackY(i) { let y = RULER - this.scrollY; for (let j = 0; j < i; j++) y += this.trackH(this.p.tracks[j]); return y; }
  totalH() { return this.p.tracks.reduce((a, tr) => a + this.trackH(tr), 0) + 60; }
  x(tm) { return (tm - this.scrollX) * this.pps; }
  time(x) { return x / this.pps + this.scrollX; }
  trackAt(y) {
    let yy = RULER - this.scrollY;
    for (let i = 0; i < this.p.tracks.length; i++) { const h = this.trackH(this.p.tracks[i]); if (y >= yy && y < yy + h) return i; yy += h; }
    return -1;
  }

  resize() {
    const r = this.area.getBoundingClientRect(); const d = devicePixelRatio || 1;
    this.W = r.width; this.H = r.height;
    this.canvas.width = Math.max(1, Math.round(r.width * d)); this.canvas.height = Math.max(1, Math.round(r.height * d));
    this.canvas.style.width = r.width + 'px'; this.canvas.style.height = r.height + 'px';
    this.dpr = d; this.dirty = true; this.renderHeads();
  }

  invalidate() { this.dirty = true; }
  loop() { requestAnimationFrame(() => this.loop()); if (this.dirty || this.app.playing) { this.dirty = false; this.draw(); } }

  zoom(f, atX = this.W / 2) {
    const tm = this.time(atX);
    this.pps = clamp(this.pps * f, 2, 1200);
    this.scrollX = Math.max(0, tm - atX / this.pps);
    this.dirty = true; this.app.emit('zoom', this.pps);
  }
  fit() {
    const d = Math.max(5, this.app.duration() + 1);
    this.pps = clamp((this.W - 20) / d, 2, 1200); this.scrollX = 0; this.dirty = true; this.app.emit('zoom', this.pps);
  }
  /** Largo total que se puede recorrer (segundos) */
  span() { return Math.max(this.app.duration() + Math.max(8, this.W / this.pps * 0.5), this.scrollX + this.W / this.pps); }
  setScrollX(v) { this.scrollX = clamp(v, 0, Math.max(0, this.span() - this.W / this.pps)); this.dirty = true; }
  updateBar() {
    if (!this.W) return;
    const total = this.span(), vis = this.W / this.pps;
    const w = clamp(vis / total, 0.04, 1) * this.W, x = (this.scrollX / total) * this.W;
    this.hthumb.style.width = w + 'px'; this.hthumb.style.transform = `translateX(${Math.min(x, this.W - w)}px)`;
    this.hbar.classList.toggle('full', vis >= total - 0.01);
  }
  bindBar() {
    let d = null;
    this.hbar.addEventListener('pointerdown', e => {
      e.preventDefault(); e.stopPropagation();
      const r = this.hbar.getBoundingClientRect(); const total = this.span();
      if (e.target !== this.hthumb) {   // clic en la barra: centra esa zona
        this.setScrollX((e.clientX - r.left) / r.width * total - this.W / this.pps / 2);
      }
      d = {x0: e.clientX, s0: this.scrollX, k: total / r.width};
      this.hbar.setPointerCapture(e.pointerId); this.hbar.classList.add('drag');
    });
    this.hbar.addEventListener('pointermove', e => { if (d) this.setScrollX(d.s0 + (e.clientX - d.x0) * d.k); });
    const end = () => { d = null; this.hbar.classList.remove('drag'); };
    this.hbar.addEventListener('pointerup', end); this.hbar.addEventListener('pointercancel', end);
    this.hbar.addEventListener('wheel', e => { e.preventDefault(); this.setScrollX(this.scrollX + (e.deltaX || e.deltaY) / this.pps); }, {passive: false});
  }

  /** Mantiene el cabezal a la vista mientras suena */
  follow(tm) {
    const x = this.x(tm);
    if (x > this.W * 0.85 || x < 0) { this.scrollX = Math.max(0, tm - this.W * 0.15 / this.pps); this.dirty = true; }
  }

  /* ---------------- cabeceras de pista (DOM) ---------------- */
  renderHeads() {
    const p = this.p; if (!p) return;
    this.headsInner.innerHTML = '';
    for (const tr of p.tracks) {
      const ic = {video: 'media', audio: 'wave', text: 'text'}[tr.kind];
      const b = (name, title, on, fn, cls = '') => el('button.th-btn' + (on ? '.on' : '') + cls, {type: 'button', title, 'aria-label': title, 'aria-pressed': on ? 'true' : 'false', onclick: e => { e.stopPropagation(); fn(); }, html: ICONS[name] || name});
      const row = el('div.th', {style: {height: this.trackH(tr) + 'px', '--tc': tr.color}, dataset: {id: tr.id}},
        el('div.th-name', {ondblclick: () => this.app.renameTrack(tr)}, el('span.th-ic', {html: ICONS[ic]}), el('span.th-label', {}, tr.name),
          tr.voice ? el('span.th-tag', {title: t('Voz: baja la música al hablar')}, 'VOZ') : null, tr.duck ? el('span.th-tag', {title: t('Se baja cuando hay voz')}, 'DUCK') : null),
        el('div.th-btns', {},
          tr.kind === 'audio' ? b('M', t('Silenciar'), tr.mute, () => this.app.trackSet(tr, {mute: !tr.mute}), '.txt') : b(tr.hidden ? 'eyeOff' : 'eye', t('Ocultar'), tr.hidden, () => this.app.trackSet(tr, {hidden: !tr.hidden})),
          tr.kind === 'audio' ? b('S', t('Solo'), tr.solo, () => this.app.trackSet(tr, {solo: !tr.solo}), '.txt') : null,
          b(tr.lock ? 'lock' : 'unlock', t('Bloquear'), tr.lock, () => this.app.trackSet(tr, {lock: !tr.lock})),
          b('more', t('Opciones de pista'), false, () => {}, '.more')));
      row.querySelector('.more').onclick = e => { e.stopPropagation(); const r = e.currentTarget.getBoundingClientRect(); this.app.trackMenu(tr, r.left, r.bottom); };
      row.addEventListener('contextmenu', e => { e.preventDefault(); this.app.trackMenu(tr, e.clientX, e.clientY); });
      this.headsInner.append(row);
    }
    this.headsInner.append(el('div.th-add', {}, el('button.btn.small.ghost', {type: 'button', onclick: e => { const r = e.currentTarget.getBoundingClientRect(); this.app.addTrackMenu(r.left, r.bottom); }, html: ICONS.plus + '<span>' + t('Pista') + '</span>'})));
    this.headsInner.style.transform = `translateY(${-this.scrollY}px)`;
  }

  /* ---------------- dibujo ---------------- */
  draw() {
    const g = this.g, p = this.p, W = this.W, H = this.H;
    if (!p || !W) return;
    this.updateBar();
    g.setTransform(this.dpr, 0, 0, this.dpr, 0, 0);
    const css = getComputedStyle(document.body);
    const C = {bg: css.getPropertyValue('--tl-bg').trim() || '#0f111c', row: css.getPropertyValue('--tl-row').trim() || '#141726', line: css.getPropertyValue('--line').trim() || 'rgba(255,255,255,.08)', text: css.getPropertyValue('--fg').trim() || '#e9ecf5', dim: css.getPropertyValue('--muted').trim() || '#8a90a8'};
    g.fillStyle = C.bg; g.fillRect(0, 0, W, H);
    const t0 = this.time(0), t1 = this.time(W);

    // Filas
    p.tracks.forEach((tr, i) => {
      const y = this.trackY(i), h = this.trackH(tr);
      if (y > H || y + h < RULER) return;
      g.fillStyle = i % 2 ? C.row : C.bg; g.fillRect(0, y, W, h);
      g.fillStyle = C.line; g.fillRect(0, y + h - 1, W, 1);
    });

    // Rejilla de pulsos
    const beats = this.app.gridBeats(Math.max(0, t0), t1);
    const beatPx = beats.length > 1 ? (beats[1].t - beats[0].t) * this.pps : 99;
    for (const b of beats) {
      if (!b.down && beatPx < 7) continue;
      const x = Math.round(this.x(b.t)) + 0.5;
      g.fillStyle = b.down ? 'rgba(25,195,125,0.22)' : 'rgba(255,255,255,0.06)';
      g.fillRect(x, RULER, 1, H - RULER);
    }

    // Bucle
    if (p.loop.on || this.drag?.type?.startsWith('loop')) {
      const a = this.x(p.loop.a), b = this.x(p.loop.b);
      g.fillStyle = 'rgba(93,242,176,0.07)'; g.fillRect(a, RULER, b - a, H - RULER);
    }

    // Clips
    const sel = this.app.sel;
    for (let i = 0; i < p.tracks.length; i++) {
      const tr = p.tracks[i]; const y = this.trackY(i), h = this.trackH(tr);
      if (y > H || y + h < RULER) continue;
      for (const c of p.clips) {
        if (c.trackId !== tr.id) continue;
        if (clipEnd(c) < t0 || c.start > t1) continue;
        this.drawClip(g, c, tr, y + 3, h - 7, sel.has(c.id), C);
      }
    }
    // Botones de transición en los cortes (entre dos clips seguidos de la misma pista)
    this._junctions = [];
    for (let i = 0; i < p.tracks.length; i++) {
      const tr = p.tracks[i]; if (tr.kind === 'audio') continue;
      const y = this.trackY(i), h = this.trackH(tr); if (y > H || y + h < RULER) continue;
      const list = p.clips.filter(c => c.trackId === tr.id).sort((a, b) => a.start - b.start);
      for (let k = 1; k < list.length; k++) {
        const a = list[k - 1], b = list[k];
        if (Math.abs(b.start - clipEnd(a)) > 0.06) continue;
        const x = this.x(b.start); if (x < -12 || x > W + 12) continue;
        const cy = y + 3 + (h - 7) / 2 + 6, on = b.transIn && b.transIn.type !== 'none';
        this._junctions.push({x, y: cy, a, b});
        g.save(); g.translate(x, cy); g.rotate(Math.PI / 4);
        g.fillStyle = on ? '#19c37d' : 'rgba(20,20,24,0.92)'; g.strokeStyle = on ? '#5df2b0' : 'rgba(255,255,255,0.7)'; g.lineWidth = 1.5;
        g.beginPath(); (g.roundRect ? g.roundRect(-7, -7, 14, 14, 3) : g.rect(-7, -7, 14, 14)); g.fill(); g.stroke(); g.restore();
        g.fillStyle = on ? '#03140c' : '#fff'; g.font = '700 10px Inter, system-ui'; g.textAlign = 'center'; g.textBaseline = 'middle';
        g.fillText(on ? '⇄' : '+', x, cy + 0.5); g.textAlign = 'left';
        if (on && b.transIn.dur * this.pps > 26) { g.fillStyle = '#5df2b0'; g.font = '600 9px Inter, system-ui'; g.fillText(b.transIn.dur.toFixed(1) + 's', x + 11, cy + 1); }
      }
    }
    // Fantasma del arrastre a otra pista
    if (this.drag?.ghost) { const gh = this.drag.ghost; g.strokeStyle = gh.ok ? '#5df2b0' : '#08835e'; g.setLineDash([5, 4]); g.lineWidth = 1.5; g.strokeRect(gh.x, gh.y, gh.w, gh.h); g.setLineDash([]); }
    if (this.drag?.type === 'marquee') { const m = this.drag; g.fillStyle = 'rgba(25,195,125,0.12)'; g.strokeStyle = 'rgba(25,195,125,0.8)'; g.lineWidth = 1; const x = Math.min(m.x0, m.x1), y = Math.min(m.y0, m.y1); g.fillRect(x, y, Math.abs(m.x1 - m.x0), Math.abs(m.y1 - m.y0)); g.strokeRect(x, y, Math.abs(m.x1 - m.x0), Math.abs(m.y1 - m.y0)); }

    // Regla
    g.fillStyle = C.bg; g.fillRect(0, 0, W, RULER);
    g.fillStyle = C.line; g.fillRect(0, RULER - 1, W, 1);
    const steps = [0.1, 0.25, 0.5, 1, 2, 5, 10, 15, 30, 60, 120, 300, 600];
    const major = steps.find(s => s * this.pps >= 80) || 600;
    const minor = major / (major >= 60 ? 6 : major >= 1 ? 5 : 5);
    g.font = '11px Outfit, system-ui, sans-serif'; g.textBaseline = 'top'; g.fillStyle = C.dim;
    for (let tm = Math.floor(Math.max(0, t0) / minor) * minor; tm <= t1; tm += minor) {
      const x = Math.round(this.x(tm)) + 0.5; const isMaj = Math.abs(tm / major - Math.round(tm / major)) < 1e-6;
      g.fillRect(x, isMaj ? 14 : 22, 1, isMaj ? 15 : 7);
      if (isMaj) g.fillText(fmtTime(tm, major < 1 ? 1 : 0), x + 4, 3);
    }
    // Marcas de compás en la regla
    if (beatPx >= 4) for (const b of beats) if (b.down) { const x = this.x(b.t); g.fillStyle = 'rgba(25,195,125,0.8)'; g.fillRect(x - 1, RULER - 5, 2, 4); }
    // Partes de canción y cambios de tempo (de todos los clips analizados)
    let lastFx = -999, row = 0;
    for (const f of this.app.songFlags(t0, t1).sort((a, b) => a.t - b.t)) {
      const x = this.x(f.t); row = x - lastFx < 70 ? 1 - row : 0; lastFx = x;
      g.fillStyle = f.color; g.beginPath(); g.moveTo(x, RULER - 1); g.lineTo(x, 12); g.lineTo(x + 9, 15); g.lineTo(x, 18); g.fill();
      g.font = '600 10px Outfit, system-ui'; g.fillText(f.label, x + 11, row ? 3 : 14);
      g.fillStyle = f.color + '44'; g.fillRect(x, RULER, 1, H);
    }
    // Marcadores
    for (const m of p.markers) {
      const x = this.x(m.t); if (x < -10 || x > W + 10) continue;
      g.fillStyle = m.color || '#7C8CFF';
      g.beginPath(); g.moveTo(x - 6, 2); g.lineTo(x + 6, 2); g.lineTo(x + 6, 10); g.lineTo(x, 15); g.lineTo(x - 6, 10); g.closePath(); g.fill();
      if (m.label) { g.font = '600 10px Outfit, system-ui'; g.fillText(m.label, x + 9, 3); }
      g.globalAlpha = 0.4; g.fillRect(x, RULER, 1, H); g.globalAlpha = 1;
    }
    // Asas del bucle
    if (p.loop.on) {
      const a = this.x(p.loop.a), b = this.x(p.loop.b);
      g.fillStyle = 'rgba(93,242,176,0.85)'; g.fillRect(a, RULER - 6, b - a, 4);
      g.fillRect(a - 3, RULER - 10, 6, 9); g.fillRect(b - 3, RULER - 10, 6, 9);
    }
    // Línea de imán
    if (this.snapLine != null) { const x = this.x(this.snapLine); g.fillStyle = '#5df2b0'; g.fillRect(x - 0.5, RULER, 1.5, H); }
    // Cabezal
    const ph = this.x(this.app.playhead);
    if (ph >= -2 && ph <= W + 2) {
      const gr = g.createLinearGradient(0, 0, 0, H); gr.addColorStop(0, '#5df2b0'); gr.addColorStop(0.5, '#19c37d'); gr.addColorStop(1, '#08835e');
      g.fillStyle = gr; g.fillRect(Math.round(ph) - 1, 0, 2, H);
      g.beginPath(); g.moveTo(ph - 7, 0); g.lineTo(ph + 7, 0); g.lineTo(ph + 7, 8); g.lineTo(ph, 15); g.lineTo(ph - 7, 8); g.closePath(); g.fillStyle = '#5df2b0'; g.fill();
    }
    this.headsInner.style.transform = `translateY(${-this.scrollY}px)`;
  }

  drawClip(g, c, tr, y, h, selected, C) {
    const x0 = this.x(c.start), x1 = this.x(clipEnd(c)); const w = Math.max(2, x1 - x0);
    const col = c.kind === 'text' ? '#9B5CFF' : tr.color;
    const dim = (tr.kind === 'audio' && (tr.mute || (this.p.tracks.some(z => z.solo) && !tr.solo))) || tr.hidden;
    g.save();
    g.globalAlpha = dim ? 0.4 : 1;
    const r = Math.min(7, w / 2);
    g.beginPath(); (g.roundRect ? g.roundRect(x0, y, w, h, r) : g.rect(x0, y, w, h));
    g.fillStyle = shade(col, c.kind === 'audio' ? -0.62 : -0.5); g.fill();
    g.save(); g.clip();
    // contenido
    const bodyY = y + 15, bodyH = h - 15;
    const vis0 = Math.max(x0, 0), vis1 = Math.min(x1, this.W);
    const mm = this.p.media[c.mediaId];
    if (mm?.type === 'youtube') {
      const im = this.ytThumb(mm);
      if (c.kind === 'video' && im) { const tw = Math.max(20, bodyH * 16 / 9); for (let x = vis0 - ((vis0 - x0) % tw); x < vis1; x += tw) { try { g.drawImage(im, x, bodyY, tw, bodyH); } catch {} } g.fillStyle = 'rgba(0,0,0,0.25)'; g.fillRect(x0, bodyY, w, bodyH); }
      else {
        g.fillStyle = 'rgba(255,255,255,0.10)';
        for (let x = Math.floor(vis0 / 6) * 6; x < vis1; x += 6) { const hh = bodyH * (0.25 + 0.6 * Math.abs(Math.sin(x * 0.37) * Math.cos(x * 0.11))); g.fillRect(x, bodyY + (bodyH - hh) / 2, 3, hh); }
        if (im) { const s2 = bodyH - 6; try { g.drawImage(im, (im.naturalWidth - im.naturalHeight) / 2, 0, im.naturalHeight, im.naturalHeight, Math.max(x0, 0) + 4, bodyY + 3, s2, s2); } catch {} }
      }
      if (w > 40) { const bx0 = Math.min(x1, this.W) - 30; g.fillStyle = '#ff0033'; g.beginPath(); (g.roundRect ? g.roundRect(bx0, bodyY + bodyH - 16, 24, 13, 3) : g.rect(bx0, bodyY + bodyH - 16, 24, 13)); g.fill();
      g.fillStyle = '#fff'; g.beginPath(); const bx = Math.min(x1, this.W) - 21, by = bodyY + bodyH - 13; g.moveTo(bx, by); g.lineTo(bx + 7, by + 3.5); g.lineTo(bx, by + 7); g.fill(); }
    } else if (c.kind === 'video' || c.kind === 'image') {
      const th = c.kind === 'video' ? media.thumbsOf(c.mediaId) : null; const im = c.kind === 'image' ? media.imageOf(c.mediaId) : null;
      const m = this.p.media[c.mediaId]; const ar = m && m.width ? m.width / m.height : 16 / 9;
      const tw = Math.max(20, bodyH * ar);
      for (let x = vis0 - ((vis0 - x0) % tw); x < vis1; x += tw) {
        let src = null;
        if (th && th.length) { const st = c.in + (this.time(x + tw / 2) - c.start) * c.speed; let best = th[0]; for (const z of th) if (Math.abs(z.t - st) < Math.abs(best.t - st)) best = z; src = best.bmp; }
        else if (im && im.complete) src = im;
        if (src) { try { g.drawImage(src, x, bodyY, tw, bodyH); } catch {} }
      }
      g.fillStyle = 'rgba(0,0,0,0.18)'; g.fillRect(x0, bodyY, w, bodyH);
    } else if (c.kind === 'audio') this.drawWave(g, c, x0, bodyY, w, bodyH, col, vis0, vis1);
    else if (c.kind === 'text') {
      g.fillStyle = 'rgba(255,255,255,0.9)'; g.font = '600 12px Outfit, system-ui'; g.textBaseline = 'middle';
      g.fillText((c.text?.content || '').replace(/\n/g, ' ⏎ '), Math.max(x0, 0) + 8, bodyY + bodyH / 2 - 2);
    }
    // cabecera del clip
    g.fillStyle = shade(col, -0.15); g.globalAlpha = (dim ? 0.4 : 1) * 0.92; g.fillRect(x0, y, w, 15); g.globalAlpha = dim ? 0.4 : 1;
    g.fillStyle = '#fff'; g.font = '600 10.5px Outfit, system-ui'; g.textBaseline = 'middle';
    const m = this.p.media[c.mediaId];
    let label = c.label || (c.kind === 'text' ? t('Texto') : m ? m.name : t('(falta el archivo)'));
    if (c.speed !== 1) label = c.speed + '× · ' + label;
    if (c.afx?.reverse) label = '⟲ ' + label;
    if (c.link) label = '🔗 ' + label;
    if (c.ytMute) label = '🔇 ' + label;
    g.fillText(label, Math.max(x0, 0) + 6, y + 8, Math.max(10, w - 12));
    // pulsos de la canción dentro del clip
    const an = c.mediaId && this.app.analysisFor(c.mediaId);
    if (an && c.kind === 'audio') {
      const down = new Set(an.downbeats.map(b => b.toFixed(3)));
      for (const b of an.beats) {
        const tm = c.start + (b - c.in) / c.speed; if (tm < c.start || tm > clipEnd(c)) continue;
        const x = this.x(tm); if (x < vis0 - 2 || x > vis1 + 2) continue;
        const d = down.has(b.toFixed(3)); g.fillStyle = d ? 'rgba(93,242,176,0.95)' : 'rgba(255,255,255,0.45)';
        g.fillRect(x, y + h - (d ? 8 : 5), 1, d ? 8 : 5);
      }
    }
    // fundidos
    const fade = (from, to, left) => {
      if (to <= 0) return; const fx = to * this.pps;
      g.fillStyle = 'rgba(0,0,0,0.35)'; g.beginPath();
      if (left) { g.moveTo(x0, y + 15); g.lineTo(x0 + fx, y + 15); g.lineTo(x0, y + h); }
      else { g.moveTo(x1, y + 15); g.lineTo(x1 - fx, y + 15); g.lineTo(x1, y + h); }
      g.closePath(); g.fill();
      g.strokeStyle = 'rgba(255,255,255,0.7)'; g.lineWidth = 1; g.beginPath();
      if (left) { g.moveTo(x0, y + h); g.lineTo(x0 + fx, y + 15); } else { g.moveTo(x1, y + h); g.lineTo(x1 - fx, y + 15); }
      g.stroke();
    };
    fade(0, c.fadeIn, true); fade(0, c.fadeOut, false);
    // transiciones
    const badge = (tr2, left) => {
      if (!tr2 || tr2.type === 'none') return; const d = Math.min(c.dur, tr2.dur) * this.pps;
      const gx = left ? x0 : x1 - d; const gr = g.createLinearGradient(gx, 0, gx + d, 0);
      gr.addColorStop(left ? 0 : 1, 'rgba(8,131,94,0.55)'); gr.addColorStop(left ? 1 : 0, 'rgba(93,242,176,0.0)');
      g.fillStyle = gr; g.fillRect(gx, y + 15, d, h - 15);
      g.fillStyle = '#fff'; g.font = '700 10px Outfit'; g.fillText('⇄', left ? x0 + 4 : x1 - 13, y + h - 9);
    };
    if (c.kind !== 'audio') { badge(c.transIn, true); badge(c.transOut, false); }
    g.restore();
    // borde
    g.beginPath(); (g.roundRect ? g.roundRect(x0 + 0.5, y + 0.5, w - 1, h - 1, r) : g.rect(x0, y, w, h));
    if (selected) { const gr = g.createLinearGradient(x0, 0, x1, 0); gr.addColorStop(0, '#5df2b0'); gr.addColorStop(0.5, '#19c37d'); gr.addColorStop(1, '#08835e'); g.strokeStyle = gr; g.lineWidth = 2.2; }
    else { g.strokeStyle = shade(col, 0.1); g.lineWidth = 1; }
    g.stroke();
    // asas de fundido y recorte (seleccionado)
    if (selected && w > 30) {
      g.fillStyle = '#fff';
      const fi = x0 + c.fadeIn * this.pps, fo = x1 - c.fadeOut * this.pps;
      g.beginPath(); g.arc(Math.min(fi, x1 - 8) + (c.fadeIn ? 0 : 7), y + 15, 4.5, 0, 7); g.fill();
      g.beginPath(); g.arc(Math.max(fo, x0 + 8) - (c.fadeOut ? 0 : 7), y + 15, 4.5, 0, 7); g.fill();
      g.fillStyle = 'rgba(255,255,255,0.85)';
      g.fillRect(x0 + 2, y + h / 2 - 8, 3, 16); g.fillRect(x1 - 5, y + h / 2 - 8, 3, 16);
    }
    g.restore();
  }

  ytThumb(m) {
    this._yt ||= new Map();
    let im = this._yt.get(m.yt);
    if (!im) { im = new Image(); im.decoding = 'async'; im.onload = () => this.invalidate(); im.src = m.thumb; this._yt.set(m.yt, im); }
    return im.complete && im.naturalWidth ? im : null;
  }

  drawWave(g, c, x0, y, w, h, col, vis0, vis1) {
    const pk = media.peaksOf(c.mediaId);
    const mid = y + h / 2;
    g.fillStyle = shade(col, 0.25);
    if (!pk) { g.fillStyle = 'rgba(255,255,255,0.15)'; g.fillRect(x0, mid, w, 1); return; }
    const R = media.PEAK_RATE; const n = pk.length / 2;
    const gain = c.volume * Math.pow(10, (c.afx?.gain || 0) / 20);
    const rev = c.afx?.reverse; const D = n / R;
    for (let x = Math.floor(vis0); x < vis1; x++) {
      const ta = this.time(x), tb = this.time(x + 1);
      let sa = c.in + (ta - c.start) * c.speed, sb = c.in + (tb - c.start) * c.speed;
      if (rev) { const tot = c.in + c.dur * c.speed; const a2 = tot - (sa - c.in), b2 = tot - (sb - c.in); sa = Math.min(a2, b2); sb = Math.max(a2, b2); }
      let i0 = Math.floor(sa * R), i1 = Math.max(i0 + 1, Math.ceil(sb * R));
      if (i0 >= n || i1 <= 0) continue;
      let mn = 0, mx = 0;
      for (let i = Math.max(0, i0); i < Math.min(n, i1); i++) { if (pk[i * 2] < mn) mn = pk[i * 2]; if (pk[i * 2 + 1] > mx) mx = pk[i * 2 + 1]; }
      // fundidos sobre la onda
      const tm = ta; let f = 1;
      if (c.fadeIn > 0 && tm < c.start + c.fadeIn) f = (tm - c.start) / c.fadeIn;
      if (c.fadeOut > 0 && tm > clipEnd(c) - c.fadeOut) f = Math.min(f, (clipEnd(c) - tm) / c.fadeOut);
      const k = Math.min(1, gain * clamp(f, 0, 1));
      const top = mid - Math.min(1, mx * k) * h * 0.48, bot = mid - Math.max(-1, mn * k) * h * 0.48;
      g.fillRect(x, top, 1, Math.max(1, bot - top));
    }
    void D;
  }

  /* ---------------- interacción ---------------- */
  hit(x, y) {
    const i = this.trackAt(y); if (i < 0) return null;
    const tr = this.p.tracks[i]; const ty = this.trackY(i) + 3, th = this.trackH(tr) - 7;
    const tm = this.time(x); const edge = isTouch() ? 14 : 7;
    // prioridad al seleccionado (por si se solapan)
    const list = this.p.clips.filter(c => c.trackId === tr.id && x >= this.x(c.start) - edge && x <= this.x(clipEnd(c)) + edge)
      .sort((a, b) => (this.app.sel.has(b.id) ? 1 : 0) - (this.app.sel.has(a.id) ? 1 : 0));
    for (const c of list) {
      const x0 = this.x(c.start), x1 = this.x(clipEnd(c));
      const w = x1 - x0;
      if (this.app.sel.has(c.id) && y <= ty + 22 && w > 30) {
        const fi = Math.min(x0 + c.fadeIn * this.pps, x1 - 8) + (c.fadeIn ? 0 : 7), fo = Math.max(x1 - c.fadeOut * this.pps, x0 + 8) - (c.fadeOut ? 0 : 7);
        if (Math.abs(x - fi) < 9 && Math.abs(y - (ty + 15)) < 10) return {c, tr, i, part: 'fadeIn'};
        if (Math.abs(x - fo) < 9 && Math.abs(y - (ty + 15)) < 10) return {c, tr, i, part: 'fadeOut'};
      }
      if (y < ty || y > ty + th) continue;
      if (Math.abs(x - x0) <= edge && w > edge * 2.2) return {c, tr, i, part: 'trimL'};
      if (Math.abs(x - x1) <= edge && w > edge * 2.2) return {c, tr, i, part: 'trimR'};
      if (tm >= c.start && tm <= clipEnd(c)) return {c, tr, i, part: 'body'};
    }
    return {tr, i, part: 'empty'};
  }

  snap(tm, exclude = new Set(), forceOff = false) {
    if (forceOff || !this.app.project.settings.snap) { this.snapLine = null; return tm; }
    const th = 9 / this.pps; let best = null, bd = th;
    for (const s of this.app.snapPoints(exclude)) { const d = Math.abs(s - tm); if (d < bd) { bd = d; best = s; } }
    const ph = this.app.playhead; if (Math.abs(ph - tm) < bd) { best = ph; }
    this.snapLine = best; return best ?? tm;
  }

  bind() {
    const cv = this.canvas;
    cv.addEventListener('contextmenu', e => {
      e.preventDefault();
      const r = cv.getBoundingClientRect(); const h = this.hit(e.clientX - r.left, e.clientY - r.top);
      if (h?.c) { if (!this.app.sel.has(h.c.id)) this.app.select([h.c.id]); this.app.clipMenu(h.c, e.clientX, e.clientY); }
      else this.app.emptyMenu(this.time(e.clientX - r.left), h?.tr, e.clientX, e.clientY);
    });
    cv.addEventListener('wheel', e => {
      e.preventDefault();
      const r = cv.getBoundingClientRect();
      if (e.ctrlKey || e.metaKey) { this.zoom(Math.exp(-e.deltaY * 0.0025), e.clientX - r.left); return; }
      const canV = this.totalH() > this.H - RULER;
      // Mayús, rueda lateral del ratón/panel táctil, o no hay más pistas que ver → en horizontal
      if (e.shiftKey || e.altKey || Math.abs(e.deltaX) > Math.abs(e.deltaY) || !canV || e.clientY - r.top < RULER) { this.setScrollX(this.scrollX + (e.deltaX || e.deltaY) / this.pps); }
      else { this.scrollY = clamp(this.scrollY + e.deltaY, 0, Math.max(0, this.totalH() - (this.H - RULER))); }
      this.dirty = true;
    }, {passive: false});
    cv.addEventListener('pointerdown', e => this.down(e));
    cv.addEventListener('pointermove', e => this.move(e));
    cv.addEventListener('pointerup', e => this.up(e));
    cv.addEventListener('pointercancel', e => this.up(e, true));
    cv.addEventListener('dblclick', e => {
      const r = cv.getBoundingClientRect(); const h = this.hit(e.clientX - r.left, e.clientY - r.top);
      if (h?.c) this.app.openClip(h.c);
      else if (e.clientY - r.top < RULER) this.app.addMarker(this.time(e.clientX - r.left));
    });
    // soltar archivos o medios de la biblioteca
    this.area.addEventListener('dragover', e => { e.preventDefault(); e.dataTransfer.dropEffect = 'copy'; });
    this.area.addEventListener('drop', e => {
      e.preventDefault(); const r = cv.getBoundingClientRect();
      const tm = Math.max(0, this.time(e.clientX - r.left)); const i = this.trackAt(e.clientY - r.top);
      const id = e.dataTransfer.getData('text/x-fw-media');
      const ytv = e.dataTransfer.getData('text/x-zp-yt');
      if (ytv) { try { const v = JSON.parse(ytv); this.app.addYouTube([v], {at: this.snap(tm), mode: v.music ? 'audio' : 'both'}); } catch {} }
      else if (id) this.app.addMediaToTimeline(id, {at: this.snap(tm), trackIndex: i});
      else if (e.dataTransfer.files?.length) this.app.importFiles([...e.dataTransfer.files], {at: tm, trackIndex: i});
      this.snapLine = null;
    });
    this.bindBar();
    this.heads.addEventListener('wheel', e => { e.preventDefault(); this.scrollY = clamp(this.scrollY + e.deltaY, 0, Math.max(0, this.totalH() - (this.H - RULER))); this.dirty = true; }, {passive: false});
  }

  down(e) {
    const cv = this.canvas; const r = cv.getBoundingClientRect(); const x = e.clientX - r.left, y = e.clientY - r.top;
    cv.setPointerCapture(e.pointerId);
    this.pointers.set(e.pointerId, {x, y});
    if (this.pointers.size === 2) {        // pellizco para zoom
      const [a, b] = [...this.pointers.values()];
      this.drag = {type: 'pinch', d0: Math.hypot(a.x - b.x, a.y - b.y), pps0: this.pps, mid: (a.x + b.x) / 2, t0: this.time((a.x + b.x) / 2)};
      clearTimeout(this.lp); return;
    }
    const touch = e.pointerType === 'touch';
    this.downAt = {x, y, time: performance.now()};
    // Botón central del ratón: arrastrar para moverse
    if (e.button === 1) { e.preventDefault(); this.drag = {type: 'pan', x0: x, y0: y, sx: this.scrollX, sy: this.scrollY, moved: true}; this.canvas.style.cursor = 'grabbing'; return; }
    // Regla: cabezal / bucle
    if (y < RULER) {
      const p = this.p;
      if (p.loop.on && y > RULER - 12) {
        const a = this.x(p.loop.a), b = this.x(p.loop.b);
        if (Math.abs(x - a) < 8) { this.drag = {type: 'loopA'}; return; }
        if (Math.abs(x - b) < 8) { this.drag = {type: 'loopB'}; return; }
        if (x > a && x < b) { this.drag = {type: 'loopMove', x0: x, a: p.loop.a, b: p.loop.b}; return; }
      }
      if (e.shiftKey) { const tm = Math.max(0, this.time(x)); p.loop = {on: true, a: tm, b: tm}; this.drag = {type: 'loopB', fresh: true}; return; }
      this.drag = {type: 'scrub', wasPlaying: this.app.playing}; this.app.seek(Math.max(0, this.time(x)), true); return;
    }
    const jn = (this._junctions || []).find(j => Math.abs(j.x - x) < (touch ? 14 : 10) && Math.abs(j.y - y) < (touch ? 14 : 10));
    if (jn) { this.drag = {type: 'junction', j: jn, x0: x, y0: y}; return; }
    const h = this.hit(x, y);
    if (touch) this.lp = setTimeout(() => {      // pulsación larga = menú
      if (this.drag && this.drag.moved) return;
      this.drag = null;
      if (h?.c) { if (!this.app.sel.has(h.c.id)) this.app.select([h.c.id]); this.app.clipMenu(h.c, e.clientX, e.clientY); }
      else this.app.emptyMenu(this.time(x), h?.tr, e.clientX, e.clientY);
      if (navigator.vibrate) navigator.vibrate(12);
    }, 520);
    if (!h || !h.c) {
      this.drag = touch ? {type: 'pan', x0: x, y0: y, sx: this.scrollX, sy: this.scrollY, tap: true} : {type: 'marquee', x0: x, y0: y, x1: x, y1: y, add: e.shiftKey || e.ctrlKey || e.metaKey, tap: true};
      return;
    }
    const c = h.c;
    if (this.app.trackOfClip(c)?.lock) { this.app.select([c.id]); this.app.toastLocked(); return; }
    if (e.shiftKey || e.ctrlKey || e.metaKey) { this.app.toggleSel(c.id); }
    else if (!this.app.sel.has(c.id)) this.app.select(e.altKey ? [c.id] : linkedOf(this.p, c).map(z => z.id));
    const group = [...this.app.sel].map(id => this.p.clips.find(z => z.id === id)).filter(Boolean);
    const orig = new Map(group.map(z => [z.id, {start: z.start, dur: z.dur, in: z.in, trackId: z.trackId, fadeIn: z.fadeIn, fadeOut: z.fadeOut}]));
    this.drag = {type: h.part === 'body' ? 'move' : h.part, c, x0: x, y0: y, orig, group, ti0: h.i, moved: false, touch};
  }

  move(e) {
    const r = this.canvas.getBoundingClientRect(); const x = e.clientX - r.left, y = e.clientY - r.top;
    if (this.pointers.has(e.pointerId)) this.pointers.set(e.pointerId, {x, y});
    const d = this.drag;
    if (!d) {         // cursor según lo que hay debajo
      if (y < RULER) { this.canvas.style.cursor = 'text'; return; }
      if ((this._junctions || []).some(j => Math.abs(j.x - x) < 10 && Math.abs(j.y - y) < 10)) { this.canvas.style.cursor = 'pointer'; return; }
      const h = this.hit(x, y); const part = h?.part;
      this.canvas.style.cursor = part === 'trimL' || part === 'trimR' ? 'ew-resize' : part === 'fadeIn' || part === 'fadeOut' ? 'col-resize' : part === 'body' ? 'grab' : 'default';
      return;
    }
    if (d.type === 'pinch') {
      const [a, b] = [...this.pointers.values()]; if (!b) return;
      const dist = Math.hypot(a.x - b.x, a.y - b.y);
      this.pps = clamp(d.pps0 * dist / Math.max(10, d.d0), 2, 1200);
      this.scrollX = Math.max(0, d.t0 - d.mid / this.pps); this.dirty = true; return;
    }
    const dx = x - (d.x0 ?? x), dy = y - (d.y0 ?? y);
    if (!d.moved && Math.hypot(dx, dy) > (d.touch || e.pointerType === 'touch' ? 9 : 3)) { d.moved = true; clearTimeout(this.lp); d.tap = false; }
    const p = this.p; const tm = this.time(x);
    switch (d.type) {
      case 'scrub': this.app.seek(Math.max(0, tm), true); break;
      case 'pan': if (d.moved) { this.setScrollX(d.sx - dx / this.pps); this.scrollY = clamp(d.sy - dy, 0, Math.max(0, this.totalH() - (this.H - RULER))); this.dirty = true; } break;
      case 'marquee': d.x1 = x; d.y1 = y; this.dirty = true; break;
      case 'loopA': p.loop.a = clamp(this.snap(tm), 0, p.loop.b - 0.05); this.dirty = true; break;
      case 'loopB': p.loop.b = Math.max(p.loop.a + 0.05, this.snap(tm)); this.dirty = true; break;
      case 'loopMove': { const dd = (x - d.x0) / this.pps; const len = d.b - d.a; p.loop.a = Math.max(0, this.snap(d.a + dd)); p.loop.b = p.loop.a + len; this.dirty = true; break; }
      case 'move': if (d.moved) this.dragMove(d, x, y, e); break;
      case 'trimL': case 'trimR': if (d.moved) this.dragTrim(d, tm, e); break;
      case 'fadeIn': case 'fadeOut': {
        const c = d.c;
        if (d.type === 'fadeIn') c.fadeIn = clamp(tm - c.start, 0, c.dur - c.fadeOut);
        else c.fadeOut = clamp(clipEnd(c) - tm, 0, c.dur - c.fadeIn);
        if (c.kind !== 'audio') { if (d.type === 'fadeIn') { c.transIn = {type: c.fadeIn > 0.02 ? (c.transIn.type === 'none' ? 'fade' : c.transIn.type) : 'none', dur: Math.max(0.05, c.fadeIn)}; } else { c.transOut = {type: c.fadeOut > 0.02 ? (c.transOut.type === 'none' ? 'fade' : c.transOut.type) : 'none', dur: Math.max(0.05, c.fadeOut)}; } }
        this.app.live(); break;
      }
    }
  }

  dragMove(d, x, y, e) {
    const p = this.p; let dt = (x - d.x0) / this.pps;
    const lead = d.orig.get(d.c.id);
    // imán: borde inicial o final del clip arrastrado
    const ex = new Set(d.group.map(z => z.id));
    let ns = lead.start + dt; const s1 = this.snap(ns, ex, e.altKey);
    if (this.snapLine != null) dt = s1 - lead.start;
    else { const ne = this.snap(ns + lead.dur, ex, e.altKey); if (this.snapLine != null) dt = ne - lead.dur - lead.start; }
    const minStart = Math.min(...d.group.map(z => d.orig.get(z.id).start));
    dt = Math.max(dt, -minStart);
    for (const z of d.group) z.start = d.orig.get(z.id).start + dt;
    // cambio de pista (solo un clip o un grupo de la misma pista)
    const ti = this.trackAt(y); d.ghost = null;
    const sameTrack = d.group.every(z => d.orig.get(z.id).trackId === d.c.trackId || (z.link && z.link === d.c.link));
    if (ti >= 0 && sameTrack) {
      const target = p.tracks[ti];
      const okKind = target.kind === (d.c.kind === 'image' ? 'video' : d.c.kind);
      for (const z of d.group) if (d.orig.get(z.id).trackId === d.c.trackId) z.trackId = okKind && !target.lock ? target.id : d.orig.get(z.id).trackId;
    }
    // ¿choca con otro clip?
    const ex2 = new Set(d.group.map(z => z.id));
    d.bad = d.group.some(z => !fits(p, z.trackId, z.start, z.dur, ex2));
    if (d.bad) { const z = d.c; const i = p.tracks.findIndex(tt => tt.id === z.trackId); d.ghost = {x: this.x(z.start), y: this.trackY(i) + 2, w: z.dur * this.pps, h: this.trackH(p.tracks[i]) - 5, ok: false}; }
    this.app.live();
  }

  dragTrim(d, tm, e) {
    const p = this.p;
    for (const c of d.group) {
      const o = d.orig.get(c.id), lo = d.orig.get(d.c.id);
      // solo recorta los clips que empiezan/acaban igual que el arrastrado (vídeo + su audio)
      if (d.type === 'trimL' && Math.abs(o.start - lo.start) > 0.01) continue;
      if (d.type === 'trimR' && Math.abs(o.start + o.dur - (lo.start + lo.dur)) > 0.01) continue;
      const others = p.clips.filter(z => z.trackId === c.trackId && z.id !== c.id && !d.group.includes(z));
      if (d.type === 'trimL') {
        let ns = c === d.c ? this.snap(tm, new Set([c.id]), e.altKey) : d.c.start;
        const prevEnd = Math.max(0, ...others.filter(z => clipEnd(z) <= o.start + 1e-4).map(clipEnd));
        ns = Math.max(ns, prevEnd);
        const rev = c.afx?.reverse;
        if (c.mediaId && c.kind !== 'image' && !rev) ns = Math.max(ns, o.start - o.in / c.speed);
        if (rev) { const mdur = p.media[c.mediaId]?.duration || Infinity; ns = Math.max(ns, o.start - (mdur - (o.in + o.dur * c.speed)) / c.speed); }
        ns = Math.min(ns, o.start + o.dur - 0.05);
        c.start = ns; c.dur = o.start + o.dur - ns;
        if (!rev) c.in = Math.max(0, o.in + (ns - o.start) * c.speed);
        c.fadeIn = Math.min(o.fadeIn, c.dur); c.fadeOut = Math.min(o.fadeOut, c.dur - c.fadeIn);
      } else {
        let ne = c === d.c ? this.snap(tm, new Set([c.id]), e.altKey) : clipEnd(d.c);
        const nextStart = Math.min(Infinity, ...others.filter(z => z.start >= o.start + o.dur - 1e-4).map(z => z.start));
        ne = Math.min(ne, nextStart);
        const rev = c.afx?.reverse;
        let md = maxDur(p, {...c, in: o.in});
        if (rev) md = (o.in + o.dur * c.speed) / c.speed;
        c.dur = clamp(ne - c.start, 0.05, md);
        if (rev) c.in = Math.max(0, o.in + (o.dur - c.dur) * c.speed);
        c.fadeOut = Math.min(o.fadeOut, c.dur); c.fadeIn = Math.min(o.fadeIn, c.dur - c.fadeOut);
      }
    }
    this.app.live();
  }

  up(e, cancel) {
    this.pointers.delete(e.pointerId);
    clearTimeout(this.lp);
    const d = this.drag; this.drag = null; this.snapLine = null; this.dirty = true;
    if (d?.type === 'pan') this.canvas.style.cursor = '';
    if (!d) return;
    if (d.type === 'pinch') { this.app.emit('zoom', this.pps); return; }
    if (d.type === 'junction') { if (!d.moved) this.app.transitionAt(d.j.a, d.j.b, e.clientX, e.clientY); return; }
    const r = this.canvas.getBoundingClientRect(); const x = e.clientX - r.left, y = e.clientY - r.top;
    if (cancel) { this.restore(d); return; }
    if (d.type === 'marquee') {
      if (d.tap) { this.app.select([]); this.app.seek(Math.max(0, this.time(x))); return; }
      const ta = this.time(Math.min(d.x0, d.x1)), tb = this.time(Math.max(d.x0, d.x1));
      const ids = [];
      this.p.tracks.forEach((tr, i) => {
        const ty = this.trackY(i), th = this.trackH(tr);
        if (ty + th < Math.min(d.y0, d.y1) || ty > Math.max(d.y0, d.y1)) return;
        for (const c of this.p.clips) if (c.trackId === tr.id && clipEnd(c) > ta && c.start < tb) ids.push(c.id);
      });
      this.app.select(d.add ? [...new Set([...this.app.sel, ...ids])] : ids); return;
    }
    if (d.type === 'pan') { if (d.tap) { const h = this.hit(x, y); if (h?.c) this.app.select(linkedOf(this.p, h.c).map(z => z.id)); else { this.app.select([]); this.app.seek(Math.max(0, this.time(x))); } } return; }
    if (d.type === 'scrub') { this.app.seek(this.app.playhead); if (d.wasPlaying) this.app.play(); return; }
    if (d.type.startsWith('loop')) { if (this.p.loop.b - this.p.loop.a < 0.05) this.p.loop.on = false; this.app.commit(t('Bucle')); return; }
    if (d.type === 'move') {
      if (!d.moved) {      // toque: si estaba en un grupo, dejar solo este
        if (d.touch) this.app.openClipIfMobile(d.c);
        return;
      }
      if (d.bad) { this.restore(d); this.app.toast(t('No cabe ahí: hay otro clip')); return; }
      this.app.commit(t('Mover'));
      return;
    }
    if (d.moved || d.type.startsWith('fade')) this.app.commit(d.type.startsWith('fade') ? t('Fundido') : t('Recortar'));
  }

  restore(d) {
    if (!d?.orig) return;
    for (const z of d.group) Object.assign(z, d.orig.get(z.id));
    this.app.live();
  }
}

/** Aclara (k>0) u oscurece (k<0) un color hex */
export function shade(hex, k) {
  const n = parseInt(hex.replace('#', '').slice(0, 6), 16);
  let r = (n >> 16) & 255, g = (n >> 8) & 255, b = n & 255;
  if (k < 0) { r *= 1 + k; g *= 1 + k; b *= 1 + k; } else { r += (255 - r) * k; g += (255 - g) * k; b += (255 - b) * k; }
  return '#' + [r, g, b].map(v => Math.round(clamp(v, 0, 255)).toString(16).padStart(2, '0')).join('');
}
export {HEAD_W, RULER};
