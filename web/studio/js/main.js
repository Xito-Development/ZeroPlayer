/* ZeroPlayer Studio · punto de entrada */
import * as tel from './telemetry.js';
import {App} from './app.js';
import {$, sleep, reportError} from './util.js';
import {t} from './i18n.js';
import * as dialogs from './dialogs.js';
import {toast} from './ui.js';

tel.install();

const fill = $('#loaderFill'), txt = $('#loaderTxt');
const progress = u => { if (fill) fill.style.width = Math.round(u * 100) + '%'; };
txt.textContent = t('Preparando el estudio…');

function unsupported() {
  const missing = [];
  if (!window.indexedDB) missing.push('IndexedDB');
  if (!(window.AudioContext || window.webkitAudioContext)) missing.push('Web Audio');
  if (!window.OfflineAudioContext) missing.push('OfflineAudioContext');
  return missing;
}

async function start() {
  const t0 = performance.now();
  const miss = unsupported();
  if (miss.length) { txt.textContent = t('Tu navegador no es compatible ({x}). Prueba con Chrome, Edge, Firefox o Safari actualizados.', {x: miss.join(', ')}); return; }
  const app = window.zpStudio = new App();
  try { await app.boot(progress); }
  catch (e) { reportError(e, 'boot'); txt.textContent = t('No se pudo abrir el estudio. Recarga la página.'); return; }
  // Deja ver la animación de carga un momento (la intro dura ~3 s)
  const minShow = matchMedia('(prefers-reduced-motion: reduce)').matches ? 300 : 2600;
  await sleep(Math.max(0, minShow - (performance.now() - t0)));
  const L = $('#loader'); L.classList.add('out');
  try { $('#loaderAnim').contentWindow?.fireworkTerminar?.(); } catch {}
  setTimeout(() => L.remove(), 700);
  if (tel.consent() == null) setTimeout(() => dialogs.consent(), 500);
}

// Base local: otra pestaña de Studio (antigua) impide actualizarla, o esta pestaña se ha quedado antigua
addEventListener('zp-db-blocked', () => toast(t('Cierra las otras pestañas de ZeroPlayer Studio para terminar de actualizar'), 'warn', 10000));
addEventListener('zp-db-upgraded', () => toast(t('Hay una versión nueva de Studio abierta en otra pestaña: recarga esta página'), 'warn', 15000));
// «Instalar como app» (PWA): el botón aparece en el inicio cuando el navegador lo permite
addEventListener('beforeinstallprompt', e => { e.preventDefault(); window.zpInstall = e; dispatchEvent(new Event('zp-installable')); });
if ('serviceWorker' in navigator && location.protocol === 'https:') {
  addEventListener('load', () => navigator.serviceWorker.register('sw.js', {scope: './'}).catch(() => {}));
}

start();
