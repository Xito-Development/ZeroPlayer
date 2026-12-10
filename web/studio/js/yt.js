/* ZeroPlayer Studio · YouTube y YouTube Music: enlaces, búsqueda (API oficial) e información del vídeo.
 * Los vídeos de YouTube NO se descargan: se reproducen con el reproductor oficial y el proyecto guarda solo el enlace. */
import {uid} from './util.js';
import {t} from './i18n.js';

const ID = '([A-Za-z0-9_-]{11})';
const RE = new RegExp(String.raw`(?:youtube\.com\/(?:watch\?(?:[^#\s]*&)?v=|shorts\/|embed\/|live\/|v\/)|youtu\.be\/|youtube-nocookie\.com\/embed\/)` + ID);

/** Saca los vídeos de un texto con enlaces de YouTube o YouTube Music */
export function parseLinks(text) {
  const out = []; const seen = new Set();
  for (const part of String(text || '').split(/\s+/)) {
    const m = part.match(RE); if (!m || seen.has(m[1])) continue;
    seen.add(m[1]);
    const tm = part.match(/[?&#](?:t|start)=(\d+)(?:s)?/);
    out.push({id: m[1], music: /music\.youtube\.com/.test(part), start: tm ? +tm[1] : 0});
  }
  return out;
}
export const isLink = text => RE.test(String(text || ''));
/** Enlace de lista de reproducción o álbum (…list=PL…) sin vídeo concreto */
export function playlistId(text) { const m = String(text || '').match(/[?&]list=([A-Za-z0-9_-]{10,80})/); return m && !RE.test(text) ? m[1] : null; }
export const thumbUrl = id => `https://i.ytimg.com/vi/${id}/mqdefault.jpg`;
export const watchUrl = (id, music) => (music ? 'https://music.youtube.com/watch?v=' : 'https://www.youtube.com/watch?v=') + id;

async function api(path) {
  const r = await fetch('/studio/api/yt/' + path);
  let j = null; try { j = await r.json(); } catch {}
  if (!r.ok) { const e = new Error(j?.error === 'no_key' ? t('El buscador de YouTube aún no está activado. Mientras tanto, pega el enlace del vídeo.') : j?.error === 'quota' ? t('Se ha gastado la búsqueda de YouTube de hoy. Pega el enlace del vídeo o prueba mañana.') : t('No se pudo buscar en YouTube')); e.code = j?.error; throw e; }
  return j;
}

const infoCache = new Map();
export async function info(id) {
  if (infoCache.has(id)) return infoCache.get(id);
  const p = api('info?id=' + encodeURIComponent(id)).catch(() => ({id, title: '', channel: '', thumb: thumbUrl(id), duration: 0, embeddable: true}));
  infoCache.set(id, p); return p;
}

/** Búsqueda en YouTube Music y YouTube (la misma del Web Player de ZeroPlayer, sin clave) */
const HL = () => (navigator.language || 'es').slice(0, 2);
async function ytm(params) {
  const r = await fetch('/web-player/api?' + new URLSearchParams({a: 'ytm', hl: HL(), ...params}));
  if (!r.ok) throw new Error(r.status === 429 ? t('Demasiadas búsquedas seguidas. Espera un momento.') : t('No se pudo buscar en YouTube'));
  return r.json();
}
const mapTracks = list => (list || []).filter(x => /^[A-Za-z0-9_-]{11}$/.test(x.id || '')).map(x => ({
  id: x.id, title: x.t || '', channel: [x.a, x.al].filter(Boolean).join(' · '), thumb: x.th || thumbUrl(x.id), duration: x.d || 0, video: !!x.v,
}));
export async function search(q) {
  const j = await ytm({op: 'search', q});
  const items = mapTracks(j.tracks);
  const lists = (j.collections || []).filter(c => c.id && ['ALBUM', 'PLAYLIST', 'ARTIST', 'SINGLE', 'EP'].includes(String(c.kind).toUpperCase()))
    .map(c => ({id: c.id, title: c.title || '', sub: c.subtitle || '', thumb: c.thumb || '', kind: String(c.kind).toUpperCase()}));
  return {songs: items.filter(x => !x.video), videos: items.filter(x => x.video), lists};
}
/** Canciones de un álbum, lista o artista */
export async function page(id, kind = '') {
  const j = await ytm({op: 'page', id, kind});
  return {title: j.title || '', sub: j.subtitle || '', thumb: j.thumb || '', tracks: mapTracks(j.tracks)};
}
/** Canciones parecidas (la «radio» de YouTube Music a partir de una canción) */
export async function radio(id) { return mapTracks((await ytm({op: 'radio', id})).tracks).filter(x => x.id !== id); }
export async function suggest(q) {
  try { const r = await fetch('/web-player/api?' + new URLSearchParams({a: 'ytm', op: 'suggest', hl: (navigator.language || 'es').slice(0, 2), q})); return r.ok ? (await r.json()).items || [] : []; } catch { return []; }
}

/** Información del medio de YouTube para el proyecto (sin archivo) */
export function makeMedia(v) {
  return {
    id: uid('y'), type: 'youtube', yt: v.id, music: !!v.music, name: v.title || 'YouTube ' + v.id, channel: v.channel || '',
    thumb: v.thumb || thumbUrl(v.id), duration: v.duration || 0, width: 1280, height: 720, hasAudio: true, size: 0, mime: 'video/youtube',
    added: Date.now(), embeddable: v.embeddable !== false,
  };
}

/* ---------- carga de la API del reproductor ---------- */
let apiP = null;
export function loadPlayerApi() {
  if (apiP) return apiP;
  apiP = new Promise((resolve, reject) => {
    if (window.YT && window.YT.Player) return resolve(window.YT);
    const prev = window.onYouTubeIframeAPIReady;
    window.onYouTubeIframeAPIReady = () => { prev?.(); resolve(window.YT); };
    const s = document.createElement('script'); s.src = 'https://www.youtube.com/iframe_api'; s.async = true;
    s.onerror = () => { apiP = null; reject(new Error(t('No se pudo cargar el reproductor de YouTube (¿sin conexión?)'))); };
    document.head.append(s);
  });
  return apiP;
}

/** Duración real con un reproductor oculto (cuando no hay clave de la API) */
export async function probeDuration(id) {
  const YT = await loadPlayerApi();
  return new Promise(res => {
    const host = document.createElement('div'); host.style.cssText = 'position:fixed;left:-9999px;top:0;width:320px;height:180px;opacity:0;pointer-events:none';
    const div = document.createElement('div'); host.append(div); document.body.append(host);
    let done = false; const fin = v => { if (done) return; done = true; try { pl.destroy(); } catch {} host.remove(); res(v); };
    const pl = new YT.Player(div, {host: 'https://www.youtube-nocookie.com', videoId: id, playerVars: {controls: 0, playsinline: 1, origin: location.origin},
      events: {onReady: e => { const d = e.target.getDuration(); if (d > 0) fin(d); else { e.target.mute(); e.target.playVideo(); setTimeout(() => fin(e.target.getDuration() || 0), 2500); } }, onError: () => fin(-1)}});
    setTimeout(() => fin(0), 12000);
  });
}
