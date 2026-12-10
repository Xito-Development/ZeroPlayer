/* ZeroPlayer Studio · archivo de proyecto (.zpstudio) y nube con código (abrir y seguir editando en varios PCs) */
import {t} from './i18n.js';
import {APP_VERSION, FORMAT} from './project.js';
import * as store from './store.js';

const MAGIC = 'ZPS1', OLD_MAGIC = 'FWS1';
export const CODE_ALPHABET = '23456789ABCDEFGHJKMNPQRSTUVWXYZ';
const API = '/studio/api/';

/** Empaqueta un proyecto con todos sus archivos en un solo Blob (los de YouTube van solo como enlace) */
export async function pack(project) {
  const files = [];
  for (const m of Object.values(project.media)) {
    if (m.type === 'youtube') continue;
    const blob = await store.getBlob(m.id);
    if (blob) files.push({id: m.id, size: blob.size, type: blob.type || m.mime || '', blob});
  }
  const clean = {...project}; delete clean.cloud;
  const header = new TextEncoder().encode(JSON.stringify({format: FORMAT, app: APP_VERSION, project: clean, files: files.map(({blob, ...f}) => f)}));
  const pre = new DataView(new ArrayBuffer(8));
  for (let i = 0; i < 4; i++) pre.setUint8(i, MAGIC.charCodeAt(i));
  pre.setUint32(4, header.length, true);
  return new Blob([pre.buffer, header, ...files.map(f => f.blob)], {type: 'application/x-zpstudio'});
}

export async function unpack(blob) {
  const pre = new DataView(await blob.slice(0, 8).arrayBuffer());
  const magic = String.fromCharCode(pre.getUint8(0), pre.getUint8(1), pre.getUint8(2), pre.getUint8(3));
  if (magic !== MAGIC && magic !== OLD_MAGIC) throw new Error(t('No es un proyecto de ZeroPlayer Studio'));
  const hl = pre.getUint32(4, true);
  if (hl > 50e6) throw new Error(t('Archivo dañado'));
  const head = JSON.parse(new TextDecoder().decode(await blob.slice(8, 8 + hl).arrayBuffer()));
  const files = new Map(); let o = 8 + hl;
  for (const f of head.files) { files.set(f.id, blob.slice(o, o + f.size, f.type)); o += f.size; }
  if (o > blob.size) throw new Error(t('El archivo está incompleto'));
  return {project: head.project, files, app: head.app};
}

export const normCode = s => String(s || '').toUpperCase().replace(/[^A-Z0-9]/g, '');
export const validCode = s => /^[2-9A-HJKMNP-Z]{6}$/.test(normCode(s));
export const prettyCode = s => normCode(s).replace(/^(.{3})(.{3})$/, '$1-$2');
/** Nombre de este dispositivo para «último cambio en…» (se puede cambiar en la ventana Nube) */
export function deviceName(app) {
  if (app?.prefs?.device) return app.prefs.device;
  const ua = navigator.userAgent;
  const os = /iPhone/.test(ua) ? 'iPhone' : /iPad/.test(ua) ? 'iPad' : /Android/.test(ua) ? 'Android' : /Mac OS X/.test(ua) ? 'Mac' : /Windows/.test(ua) ? 'Windows' : /CrOS/.test(ua) ? 'Chromebook' : /Linux/.test(ua) ? 'Linux' : t('Dispositivo');
  const br = /Edg\//.test(ua) ? 'Edge' : /OPR\//.test(ua) ? 'Opera' : /Firefox\//.test(ua) ? 'Firefox' : /Chrome\//.test(ua) ? 'Chrome' : /Safari\//.test(ua) ? 'Safari' : '';
  return os + (br ? ' · ' + br : '');
}
/** Enlace corto: /s/CODIGO (editar juntos), /v/CODIGO (solo ver), /k/CODIGO (hacerse una copia propia) */
export const shareLink = (code, kind = 'c') => location.origin + '/' + ({c: 's', v: 'v', k: 'k', true: 'v', false: 's'}[kind] || 's') + '/' + normCode(code);

function serverError(code) {
  const m = {
    too_big: 'Es demasiado grande para la nube', daily_limit: 'Se ha llegado al límite de subida de hoy. Prueba mañana o exporta el archivo .zpstudio',
    rate_limited: 'Demasiados intentos seguidos. Espera un poco', not_found: 'Ese código no existe o ha caducado', conflict: 'Hay cambios más nuevos en otro dispositivo',
    not_configured: 'La nube no está configurada en el servidor', bad_request: 'Petición no válida', forbidden: 'No permitido',
    project_full: 'Este proyecto ya ocupa todo su espacio en la nube', storage_full: 'La nube está llena ahora mismo. Tus archivos siguen en este dispositivo',
    ip_limit: 'Has llegado a tu límite de subida de hoy. Prueba mañana', captcha: 'No se pudo comprobar que no eres un robot. Prueba otra vez',
  }[code];
  return m ? t(m) : null;
}

async function api(path, opts = {}) {
  const r = await fetch(API + path, opts);
  let j = null; try { j = await r.json(); } catch {}
  if (!r.ok) { const e = new Error((serverError(j?.error) || (t('Error del servidor') + ' ' + r.status)) + (j?.why ? ' (' + String(j.why).slice(0, 80) + ')' : '')); e.code = j?.error; e.status = r.status; e.data = j; throw e; }
  return j;
}

/* ---------- nube ---------- */
export const cloudCreate = (name, ts = '') => api('cloud', {method: 'POST', headers: {'Content-Type': 'application/json'}, body: JSON.stringify({name, ts})});
/** Límites de la nube y clave de Turnstile (se pide una vez) */
let cfgP = null;
export function cloudCfg() {
  cfgP ||= api('cfg').catch(() => { cfgP = null; return {sitekey: '', fileMB: 100, projectMB: 200, blobDays: 14, keepDays: 30}; });
  return cfgP;
}
/** Errores de cupo: el archivo no se sube, pero el proyecto sí se sincroniza */
export const QUOTA = new Set(['too_big', 'project_full', 'storage_full', 'ip_limit', 'daily_limit']);

/** Comprobación anti-robots de Cloudflare dentro de `box`. Devuelve el token (o '' si el servidor no la pide) */
let tsScript = null;
export async function turnstileToken(box, theme = 'dark') {
  const cfg = await cloudCfg();
  if (!cfg.sitekey) return '';
  tsScript ||= new Promise((res, rej) => {
    const sc = document.createElement('script');
    sc.src = 'https://challenges.cloudflare.com/turnstile/v0/api.js?render=explicit'; sc.async = true;
    sc.onload = () => res(); sc.onerror = () => { tsScript = null; rej(new Error(t('No se pudo cargar la comprobación anti-robots (¿sin conexión?)'))); };
    document.head.appendChild(sc);
  });
  await tsScript;
  box.hidden = false; box.innerHTML = '';
  return new Promise((res, rej) => {
    window.turnstile.render(box, {sitekey: cfg.sitekey, action: 'studio', appearance: 'interaction-only', theme: theme === 'light' ? 'light' : 'dark', language: document.documentElement.lang || 'auto',
      callback: tok => res(tok), 'error-callback': () => rej(new Error(t('No se pudo comprobar que no eres un robot. Prueba otra vez'))), 'expired-callback': () => {}});
  });
}
export const cloudMeta = code => api('cloud/' + normCode(code) + '?meta=1', {cache: 'no-store'});
export const cloudGet = code => api('cloud/' + normCode(code), {cache: 'no-store'});
export const cloudDelete = code => api('cloud/' + normCode(code), {method: 'DELETE'});
export function cloudPut(code, base, project, force = false) {
  const clean = {...project}; delete clean.cloud;
  return api('cloud/' + normCode(code), {method: 'PUT', headers: {'Content-Type': 'application/json'}, body: JSON.stringify({base, force, project: clean})});
}
/** Al cerrar la página: último intento de subir los cambios (solo si caben en una petición «keepalive», < 60 KB) */
export function cloudPutOnExit(code, base, project) {
  try {
    const clean = {...project}; delete clean.cloud;
    const body = JSON.stringify({base, force: false, project: clean});
    if (body.length > 60000) return false;
    fetch(API + 'cloud/' + normCode(code), {method: 'PUT', headers: {'Content-Type': 'application/json'}, body, keepalive: true}).catch(() => {});
    return true;
  } catch { return false; }
}

function putPart(url, headers, body, onProgress, signal) {
  return new Promise((res, rej) => {
    const x = new XMLHttpRequest();
    x.open('PUT', url); for (const [k, v] of Object.entries(headers)) x.setRequestHeader(k, v);
    x.upload.onprogress = e => e.lengthComputable && onProgress(e.loaded);
    x.onload = () => { if (x.status >= 200 && x.status < 300) res(); else { let j = null; try { j = JSON.parse(x.responseText); } catch {} const e = new Error(serverError(j?.error) || t('Error al subir (') + x.status + ')'); e.code = j?.error; rej(e); } };
    x.onerror = () => rej(new Error(t('Sin conexión')));
    signal?.addEventListener('abort', () => { x.abort(); rej(new DOMException('Cancelado', 'AbortError')); });
    x.send(body);
  });
}

/** Sube un archivo del proyecto si la nube aún no lo tiene */
export async function uploadMedia(code, mid, blob, {onProgress = () => {}, signal} = {}) {
  try { const i = await api('blob/' + mid, {cache: 'no-store'}); if (i.complete && i.size === blob.size) { onProgress(1); return; } } catch (e) { if (e.status !== 404) throw e; }
  const chunk = 1900000; const parts = Math.ceil(blob.size / chunk);
  let done = 0;
  for (let i = 0; i < parts; i++) {
    const body = blob.slice(i * chunk, Math.min(blob.size, (i + 1) * chunk));
    for (let a = 0; ; a++) {
      try { await putPart(`${API}blob/${mid}/${i}`, {'X-Code': normCode(code), 'X-Size': String(blob.size), 'Content-Type': 'application/octet-stream'}, body, l => onProgress((done + l) / blob.size), signal); break; }
      catch (e) { if (e.name === 'AbortError' || QUOTA.has(e.code) || e.code === 'forbidden' || e.code === 'not_found' || a >= 2) throw e; await new Promise(r => setTimeout(r, 1500 * (a + 1))); }
    }
    done += body.size; onProgress(done / blob.size);
  }
  await api(`blob/${mid}/done`, {method: 'POST', headers: {'Content-Type': 'application/json', 'X-Code': normCode(code)}, body: JSON.stringify({size: blob.size, parts, mime: blob.type || ''})});
}

/** Descarga un archivo del proyecto desde la nube */
export async function downloadMedia(mid, {onProgress = () => {}, signal} = {}) {
  const i = await api('blob/' + mid, {cache: 'no-store', signal});
  if (!i.complete) { const e = new Error(t('Ese archivo aún se está subiendo desde el otro dispositivo')); e.code = 'incomplete'; throw e; }
  const bufs = []; let got = 0;
  for (let n = 0; n < i.parts; n++) {
    const r = await fetch(`${API}blob/${mid}/${n}`, {signal});
    if (!r.ok) throw new Error(t('No se pudo descargar un archivo del proyecto'));
    const reader = r.body.getReader();
    for (;;) { const {done, value} = await reader.read(); if (done) break; bufs.push(value); got += value.length; onProgress(got / i.size); }
  }
  return new Blob(bufs, {type: i.mime || ''});
}

export async function qrSvg(text) {
  const {default: qrcode} = await import('../vendor/qrcode.mjs');
  const q = qrcode(0, 'M'); q.addData(text); q.make();
  return q.createSvgTag({cellSize: 4, margin: 2, scalable: true});
}
