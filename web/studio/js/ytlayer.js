/* ZeroPlayer Studio · capa de YouTube en la vista previa.
 * Cada clip de YouTube se reproduce con el reproductor oficial (youtube-nocookie) colocado encima del lienzo.
 * Las transiciones y los filtros se hacen con CSS (opacidad, movimiento, filtros, recortes). */
import {clamp} from './util.js';
import {clipEnd, srcTime, audibleTracks, crossTail, eqPow} from './project.js';
import {loadPlayerApi} from './yt.js';
import {PRESETS} from './render.js';
import {t} from './i18n.js';

const ease = u => 1 - Math.pow(1 - u, 3);
const PRELOAD = 2.5, MAX_PLAYERS = 8;

export class YTLayer {
  constructor(app, host) {
    this.app = app; this.host = host;
    this.players = new Map();      // clipId → {wrap, cover, div, player, ready, vid, err, lastSeek, vol, rate, mute}
    this.failed = new Set();
    this.onError = () => {};
  }

  isYT(p, c) { const m = p.media[c.mediaId]; return !!m && m.type === 'youtube'; }
  any(p) { return p.clips.some(c => this.isYT(p, c)); }

  ensure(c, m) {
    let e = this.players.get(c.id);
    if (e && e.vid === m.yt) return e;
    if (e) this.drop(c.id);
    if (this.players.size >= MAX_PLAYERS) {   // quita el más lejano
      let far = null, fd = -1;
      for (const [id] of this.players) { const cc = this.app.project.clips.find(x => x.id === id); const d = cc ? Math.abs(cc.start - this.app.playhead) : 1e9; if (d > fd) { fd = d; far = id; } }
      if (far) this.drop(far);
    }
    const wrap = document.createElement('div'); wrap.className = 'yt-clip';
    const div = document.createElement('div'); wrap.append(div);
    const cover = document.createElement('div'); cover.className = 'yt-cover'; wrap.append(cover);
    this.host.append(wrap);
    e = {wrap, cover, div, player: null, ready: false, vid: m.yt, err: 0, lastSeek: 0, vol: -1, rate: 1, playing: false, primed: false, thumb: m.thumb};
    cover.style.backgroundImage = `url("${(m.thumb || '').replace(/"/g, '')}")`;
    this.players.set(c.id, e);
    loadPlayerApi().then(YT => {
      if (this.players.get(c.id) !== e) return;
      e.player = new YT.Player(div, {
        host: 'https://www.youtube-nocookie.com', width: '100%', height: '100%', videoId: m.yt,
        playerVars: {autoplay: 0, controls: 0, disablekb: 1, fs: 0, rel: 0, playsinline: 1, iv_load_policy: 3, modestbranding: 1, cc_load_policy: 0, origin: location.origin, start: Math.floor(c.in || 0)},
        events: {
          onReady: ev => {
            e.ready = true; ev.target.mute(); e.vol = 0;
            const d = ev.target.getDuration?.() || 0;
            if (d > 0) this.app.ytDuration?.(m.id, d);
            // No se reproduce solo: hasta darle a Reproducir se ve la portada del vídeo
            this.app.previewDirty = true;
          },
          onStateChange: ev => {
            if (ev.data === 1) {
              e.primed = true; try { ev.target.unloadModule?.('captions'); } catch {}
              // si empezó a sonar sin que estemos reproduciendo (p. ej. el navegador lo arrancó), se para
              if (!this.app.playing && !e.preroll && !(this.scrubUntil > performance.now())) { try { ev.target.pauseVideo(); } catch {} }
              this.app.previewDirty = true;
            }
          },
          onError: ev => {
            e.err = ev.data || 1;
            if (!this.failed.has(m.yt)) { this.failed.add(m.yt); this.onError(m, e.err); }
          },
        },
      });
    }).catch(err => { e.err = -1; this.onError(m, -1, err); });
    return e;
  }

  /** Arranca ya (dentro del gesto del usuario) los reproductores de lo que suena en `tm` */
  kick(p, tm) {
    const on = audibleTracks(p);
    for (const c of p.clips) {
      if (!this.isYT(p, c) || tm < c.start || tm >= clipEnd(c)) continue;
      const e = this.players.get(c.id); if (!e?.ready || !e.player) continue;
      try {
        e.player.seekTo(Math.max(0, srcTime(c, tm)), true);
        if (on.has(c.trackId) && !c.ytMute && c.volume > 0 && !(c.fadeIn > 0 && tm < c.start + 0.05)) { e.player.unMute(); e.vol = -1; } else e.player.mute();
        e.player.playVideo(); e.lastSeek = performance.now();
      } catch {}
    }
  }

  /** El cabezal se ha movido en pausa: durante un momento los vídeos de YouTube corren para enseñar el fotograma
   *  (y, si sound, para que se oiga al arrastrar); después vuelven a la pausa justo en su sitio */
  scrub(sound) {
    this.scrubUntil = performance.now() + (sound ? 320 : 260); this.scrubSound = !!sound;
    this.app.previewDirty = true;
    clearTimeout(this.scrubT);
    this.scrubT = setTimeout(() => { this.app.previewDirty = true; this.scrubT = setTimeout(() => { this.app.previewDirty = true; }, 350); }, sound ? 340 : 280);
  }

  drop(id) { const e = this.players.get(id); if (!e) return; try { e.player?.destroy(); } catch {} e.wrap.remove(); this.players.delete(id); }
  clear() { for (const id of [...this.players.keys()]) this.drop(id); }

  /** Coloca la capa encima del lienzo */
  place(canvas) {
    const r = canvas.getBoundingClientRect(), pr = this.host.parentElement.getBoundingClientRect();
    Object.assign(this.host.style, {left: (r.left - pr.left) + 'px', top: (r.top - pr.top) + 'px', width: r.width + 'px', height: r.height + 'px'});
    this.W = r.width; this.H = r.height;
  }

  /** Llamar en cada fotograma de la vista previa */
  sync(p, tm, playing) {
    if (!this.any(p)) { if (this.players.size) this.clear(); this.host.hidden = true; return; }
    this.host.hidden = false;
    const W = this.W || 1, H = this.H || 1;
    const on = audibleTracks(p);
    const vis = new Set(this.app.comp.visible(p, tm).map(v => v.c.id));
    const keep = new Set();
    const order = new Map(p.tracks.map((tr, i) => [tr.id, p.tracks.length - i]));
    const hideVideo = !!this.app.prefs?.ytHidden;
    for (const c of p.clips) {
      if (!this.isYT(p, c)) continue;
      const m = p.media[c.mediaId];
      const tr = p.tracks.find(x => x.id === c.trackId);
      const end = clipEnd(c);
      const active = tm >= c.start && tm < end;
      const soon = !active && c.start > tm && c.start - tm < PRELOAD;
      const xt = crossTail(p, c, m.duration > 0 ? m.duration : Infinity);
      const tailA = !active && xt > 0 && tm >= end && tm < end + xt;   // cola de sonido del fundido cruzado
      const tailV = !active && vis.has(c.id);                          // cola de imagen del fundido cruzado
      const tail = tailA || tailV;
      if (!active && !soon && !tail) continue;
      keep.add(c.id);
      const e = this.ensure(c, m);
      const isVideo = c.kind === 'video' && !tr?.hidden && !hideVideo;
      // ---- aspecto ----
      const st = e.wrap.style;
      if (!(active || tailV) || !isVideo) { st.visibility = 'hidden'; st.opacity = '0'; }
      else this.style(e, c, tm, W, H, order.get(c.trackId) || 1, tailV);
      if (!e.ready || !e.player) continue;
      const pl = e.player;
      // ---- volumen (curvas de potencia constante) ----
      let vol = 0;
      const scrubbing = !playing && this.scrubUntil > performance.now() && (active || tailV);
      if ((playing || (scrubbing && this.scrubSound)) && (active || tailA) && on.has(c.trackId) && !c.ytMute) {
        let f = 1;
        if (active) {
          if (c.fadeIn > 0 && tm < c.start + c.fadeIn) f = eqPow((tm - c.start) / c.fadeIn);
          if (!xt && c.fadeOut > 0 && tm > end - c.fadeOut) f = Math.min(f, eqPow((end - tm) / c.fadeOut));
        } else f = eqPow(1 - (tm - end) / xt);
        vol = clamp(c.volume * (tr?.volume ?? 1) * (p.settings.master ?? 1) * f, 0, 1);
      }
      const v100 = Math.round(vol * 100);
      if (Math.abs(v100 - e.vol) >= 1 || (v100 === 0) !== (e.vol === 0)) {
        e.vol = v100;
        try { if (v100 === 0) pl.mute(); else { pl.unMute(); pl.setVolume(v100); } } catch {}
      }
      // ---- tiempo ----
      const now = performance.now();
      let cur = 0; try { cur = pl.getCurrentTime() || 0; } catch {}
      const state = (() => { try { return pl.getPlayerState(); } catch { return -1; } })();
      // Arranque anticipado: el que entra empieza a correr (en silencio y oculto) un poco antes para que no haya hueco en el corte
      const lead = soon ? c.start - tm : 0;
      const preroll = playing && soon && lead < 1.2 && c.in - lead * c.speed >= 0.05;
      e.preroll = preroll;
      const target = active || tail ? Math.max(0, srcTime(c, tm)) : preroll ? c.in - lead * c.speed : c.in;
      if (playing && (active || tail || preroll)) {
        if (e.rate !== c.speed) { e.rate = c.speed; try { pl.setPlaybackRate(clamp(c.speed, 0.25, 2)); } catch {} }
        if (state !== 1 && state !== 3) { if (Math.abs(cur - target) > 0.25) { try { pl.seekTo(target, true); } catch {} } try { pl.playVideo(); } catch {} }
        // salto grande (bucle A-B, clic en la regla): enseguida; desfase pequeño: con calma para no dar tirones
        else if (Math.abs(cur - target) > 0.35 && (now - e.lastSeek > 800 || Math.abs(cur - target) > 1.5)) { e.lastSeek = now; try { pl.seekTo(target, true); } catch {} }
      } else if (scrubbing || (!playing && this.scrubUntil > now && active)) {
        // vistazo al moverse en pausa: corre un instante desde el punto nuevo
        if (state !== 1 && state !== 3) { try { pl.seekTo(target, true); pl.playVideo(); } catch {} e.lastSeek = now; }
        else if (Math.abs(cur - target) > 0.3 && now - e.lastSeek > 120) { e.lastSeek = now; try { pl.seekTo(target, true); } catch {} }
      } else {
        if (state === 1 || state === 3) { try { pl.pauseVideo(); } catch {} }
        // Solo se mueve si ya está en pausa: en YouTube, «seekTo» sobre un vídeo sin empezar lo pone a reproducir
        if (state === 2 && Math.abs(cur - target) > 0.06 && now - e.lastSeek > 140) { e.lastSeek = now; try { pl.seekTo(target, true); } catch {} }
      }
    }
    for (const id of [...this.players.keys()]) if (!keep.has(id)) { const e = this.players.get(id); try { e.player?.pauseVideo(); } catch {} e.wrap.style.visibility = 'hidden'; if (!p.clips.find(c => c.id === id)) this.drop(id); }
  }

  /** Transiciones, posición y filtros con CSS */
  style(e, c, tm, W, H, z, tail) {
    const fx = c.fx || {}, tf = c.tf || {};
    const di = Math.min(c.transIn?.dur || 0, c.dur), dout = Math.min(c.transOut?.dur || 0, c.dur);
    const inU = !tail && c.transIn?.type !== 'none' && di > 0 ? clamp((tm - c.start) / di, 0, 1) : 1;
    const outU = !tail && c.transOut?.type !== 'none' && dout > 0 ? clamp((clipEnd(c) - tm) / dout, 0, 1) : 1;
    let op = tf.opacity ?? 1, dx = 0, dy = 0, sc = 1, rot = 0, blur = 0, clip = 'none', cover = 0, coverCol = '#000';
    const apply = (type, u, dir) => {
      if (!type || type === 'none' || u >= 1) return; const k = ease(u);
      switch (type) {
        case 'fade': case 'cross': case 'glitch': op *= k; break;
        case 'black': cover = Math.max(cover, 1 - k); coverCol = '#000'; break;
        case 'white': case 'flash': cover = Math.max(cover, 1 - k); coverCol = '#fff'; break;
        case 'slideL': dx += (1 - k) * W * dir; break;
        case 'slideR': dx -= (1 - k) * W * dir; break;
        case 'slideU': dy += (1 - k) * H * dir; break;
        case 'slideD': dy -= (1 - k) * H * dir; break;
        case 'zoom': sc *= 1 + (1 - k) * 0.35; op *= k; break;
        case 'zoomOut': sc *= 0.55 + 0.45 * k; op *= Math.min(1, u * 2); break;
        case 'wipe': clip = dir > 0 ? `inset(0 ${(1 - k) * 100}% 0 0)` : `inset(0 0 0 ${(1 - k) * 100}%)`; break;
        case 'circle': clip = `circle(${k * 75}% at 50% 50%)`; break;
        case 'blur': blur += (1 - k) * 18; op *= Math.min(1, k * 1.5); break;
        case 'spin': rot += (1 - k) * 90 * dir; sc *= 0.6 + 0.4 * k; op *= k; break;
      }
    };
    apply(c.transIn?.type, inU, 1); apply(c.transOut?.type, outU, -1);
    // Encaje del vídeo de YouTube (16:9) dentro del lienzo
    const ar = 16 / 9; let w, h;
    if ((tf.fit || 'contain') === 'cover') { if (W / H > ar) { w = W; h = W / ar; } else { h = H; w = H * ar; } }
    else if (tf.fit === 'fill') { w = W; h = H; }
    else { if (W / H > ar) { h = H; w = H * ar; } else { w = W; h = W / ar; } }
    const S = (tf.scale ?? 1) * sc;
    const filters = [];
    if (fx.preset && PRESETS[fx.preset]) filters.push(PRESETS[fx.preset]);
    if (fx.brightness) filters.push(`brightness(${1 + fx.brightness})`);
    if (fx.contrast) filters.push(`contrast(${1 + fx.contrast})`);
    if (fx.saturate) filters.push(`saturate(${1 + fx.saturate})`);
    if (fx.hue) filters.push(`hue-rotate(${fx.hue}deg)`);
    if (fx.grayscale) filters.push(`grayscale(${fx.grayscale})`);
    if (fx.sepia) filters.push(`sepia(${fx.sepia})`);
    if (fx.invert) filters.push(`invert(${fx.invert})`);
    const bl = (fx.blur || 0) * W / 200 + blur * W / 1920; if (bl > 0.2) filters.push(`blur(${bl.toFixed(1)}px)`);
    const st = e.wrap.style;
    st.visibility = 'visible'; st.zIndex = String(z);
    st.width = w + 'px'; st.height = h + 'px';
    st.left = ((W - w) / 2) + 'px'; st.top = ((H - h) / 2) + 'px';
    st.opacity = String(clamp(op, 0, 1));
    st.transform = `translate(${dx + (tf.x || 0) * W}px, ${dy + (tf.y || 0) * H}px) rotate(${(tf.rot || 0) + rot}deg) scale(${S * (tf.flipX ? -1 : 1)}, ${S})`;
    st.filter = filters.length ? filters.join(' ') : 'none';
    st.clipPath = clip;
    // Hasta que el reproductor está listo se ve la portada del vídeo
    const showThumb = !e.primed || e.err;
    e.cover.classList.toggle('thumb', !!showThumb);
    e.cover.style.opacity = showThumb ? '1' : String(clamp(cover, 0, 1));
    e.cover.style.backgroundColor = showThumb ? '#000' : coverCol;
    if (!showThumb) e.cover.style.backgroundImage = 'none'; else e.cover.style.backgroundImage = `url("${(e.thumb || '').replace(/"/g, '')}")`;
    e.cover.textContent = e.err ? ytErrorText(e.err) : '';
    e.cover.classList.toggle('err', !!e.err);
  }
}

export function ytErrorText(code) { return ({2: t('Enlace de YouTube no válido'), 5: t('El vídeo no se puede reproducir aquí'), 100: t('El vídeo ya no existe o es privado'), 101: t('YouTube no deja reproducirlo fuera de su web (decisión de su dueño o bloqueo de YouTube)'), 150: t('YouTube no deja reproducirlo fuera de su web (decisión de su dueño o bloqueo de YouTube)'), 153: t('YouTube no deja reproducirlo fuera de su web (decisión de su dueño o bloqueo de YouTube)'), [-1]: t('No se pudo cargar el reproductor de YouTube (¿sin conexión?)')})[code] || t('Error de YouTube'); }
