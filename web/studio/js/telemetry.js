/* ZeroPlayer Studio · informes de errores (solo si el usuario acepta)
 * Qué se envía: el mensaje y el lugar del error, la versión de la app, el navegador y el tipo de dispositivo,
 * y las últimas acciones (p. ej. "exportar mp4"). Nunca se envían archivos, nombres de proyecto ni textos.
 */
import {errorHooks} from './util.js';
import {APP_VERSION} from './project.js';

const KEY = 'zps.telemetry';        // 'yes' | 'no'
const LOG = 'zps.errlog';
const sid = Math.random().toString(36).slice(2, 10);
const crumbs = [];
const seen = new Set();
let queue = [], timer = null, sent = 0;

export const consent = () => { try { return localStorage.getItem(KEY); } catch { return 'no'; } };
export function setConsent(v) { try { localStorage.setItem(KEY, v ? 'yes' : 'no'); } catch {} if (v) flushSoon(); else queue = []; }

/** Anota una acción (sin datos personales) para entender qué pasó antes de un error */
export function crumb(action) {
  crumbs.push({a: String(action).slice(0, 60), t: Math.round(performance.now() / 100) / 10});
  if (crumbs.length > 15) crumbs.shift();
}

function clean(s, n) {
  return String(s || '').replace(/(blob:)?https?:\/\/[^\s)]+?(\/studio\/[^\s):]*|\/[^\s):]*)/g, (m, b, path) => (b ? 'blob:' : '') + (path || '')).slice(0, n);
}

function features() {
  return {
    webcodecs: typeof VideoEncoder !== 'undefined', offscreen: typeof OffscreenCanvas !== 'undefined',
    mediarec: typeof MediaRecorder !== 'undefined', audioworklet: typeof AudioWorkletNode !== 'undefined',
    canvasFilter: (() => { try { return 'filter' in document.createElement('canvas').getContext('2d'); } catch { return false; } })(),
  };
}

function envInfo() {
  const n = navigator;
  return {
    app: APP_VERSION, ua: n.userAgent.slice(0, 300), lang: n.language, platform: n.userAgentData?.platform || n.platform || '',
    mobile: !!n.userAgentData?.mobile || /Mobi|Android/i.test(n.userAgent), screen: `${screen.width}x${screen.height}@${devicePixelRatio}`,
    mem: n.deviceMemory || null, cores: n.hardwareConcurrency || null, online: n.onLine, standalone: matchMedia('(display-mode: standalone)').matches,
    features: features(),
  };
}

export function record(err, ctx = {}) {
  const e = err instanceof Error ? err : new Error(typeof err === 'string' ? err : (err?.message || JSON.stringify(err)?.slice(0, 200) || 'Error'));
  if (e.name === 'AbortError') return;
  const item = {
    kind: ctx.kind || 'error', name: e.name || 'Error', msg: clean(e.message, 400), stack: clean(e.stack, 2500),
    where: ctx.where ? String(ctx.where).slice(0, 80) : '', at: new Date().toISOString(), crumbs: crumbs.slice(-10),
  };
  // registro local (lo puede ver y copiar el usuario en Ajustes)
  try {
    const log = JSON.parse(localStorage.getItem(LOG) || '[]'); log.push({at: item.at, msg: item.msg, where: item.where, stack: item.stack.slice(0, 600)});
    localStorage.setItem(LOG, JSON.stringify(log.slice(-40)));
  } catch {}
  if (consent() !== 'yes') return;
  const fp = item.name + '|' + item.msg + '|' + (item.stack.split('\n')[1] || '');
  if (seen.has(fp) || sent + queue.length >= 15) return;
  seen.add(fp); queue.push(item); flushSoon();
}

function flushSoon() { clearTimeout(timer); timer = setTimeout(flush, 2500); }
export async function flush(beacon = false) {
  if (!queue.length || consent() !== 'yes') return;
  const errors = queue.splice(0, 10); sent += errors.length;
  const body = JSON.stringify({v: 1, sid, env: envInfo(), errors});
  try {
    if (beacon && navigator.sendBeacon) navigator.sendBeacon('/studio/api/telemetry', new Blob([body], {type: 'application/json'}));
    else await fetch('/studio/api/telemetry', {method: 'POST', headers: {'Content-Type': 'application/json'}, body, keepalive: true});
  } catch {}
}

export function localLog() { try { return JSON.parse(localStorage.getItem(LOG) || '[]'); } catch { return []; } }
export function clearLocalLog() { try { localStorage.removeItem(LOG); } catch {} }

export function install() {
  addEventListener('error', e => { if (e.error || e.message) record(e.error || new Error(e.message), {where: 'window'}); });
  addEventListener('unhandledrejection', e => record(e.reason, {where: 'promise'}));
  addEventListener('pagehide', () => flush(true));
  errorHooks.push((e, ctx) => record(e, typeof ctx === 'string' ? {where: ctx} : ctx || {}));
}
