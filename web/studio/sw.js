/* ZeroPlayer Studio · funciona sin conexión (guarda la app en caché; tus proyectos ya están en el dispositivo) */
const VERSION = 'zp-studio-v1.3.1';
const SHELL = [
  './', 'carga', 'carga.js', 'css/studio.css', 'manifest.webmanifest',
  'js/main.js', 'js/app.js', 'js/util.js', 'js/i18n.js', 'js/i18n-en.js', 'js/project.js', 'js/store.js', 'js/media.js', 'js/audio.js',
  'js/render.js', 'js/timeline.js', 'js/analysis.js', 'js/analysis-worker.js', 'js/export.js', 'js/share.js', 'js/telemetry.js',
  'js/ui.js', 'js/panels.js', 'js/dialogs.js', 'js/home.js', 'js/yt.js', 'js/ytlayer.js', 'js/sync.js',
  'vendor/mp4-muxer.mjs', 'vendor/webm-muxer.mjs', 'vendor/lamejs.mjs', 'vendor/qrcode.mjs',
  'img/zp-logo.svg', 'img/studios-h-blanco.svg', 'img/studios-h-negro.svg', 'img/studios-anim.webp', 'img/icono-192.png', 'img/icono-512.png',
  'fonts/outfit-400.woff2', 'fonts/outfit-700.woff2', 'fonts/unbounded-500.woff2',
];

self.addEventListener('install', e => {
  e.waitUntil(caches.open(VERSION).then(c => c.addAll(SHELL)).then(() => self.skipWaiting()));
});
self.addEventListener('activate', e => {
  e.waitUntil(caches.keys().then(keys => Promise.all(keys.filter(k => k.startsWith('zp-studio-') && k !== VERSION).map(k => caches.delete(k)))).then(() => self.clients.claim()));
});
self.addEventListener('fetch', e => {
  const url = new URL(e.request.url);
  if (e.request.method !== 'GET' || url.origin !== location.origin) return;
  // Solo la app: nunca la nube (/studio/api/), el buscador ni los archivos del usuario
  if (!url.pathname.startsWith('/studio/') || url.pathname.startsWith('/studio/api/')) return;
  // Primero la red (para recibir actualizaciones), y si no hay conexión, la copia guardada
  e.respondWith(fetch(e.request).then(res => {
    if (res.ok && res.type === 'basic' && !res.redirected) { const copy = res.clone(); caches.open(VERSION).then(c => c.put(e.request, copy)); }
    return res;
  }).catch(() => caches.match(e.request, {ignoreSearch: url.pathname.endsWith('/carga')}).then(r => r || caches.match('./'))));
});
