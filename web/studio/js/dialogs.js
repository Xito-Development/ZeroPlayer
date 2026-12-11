/* ZeroPlayer Studio · ventanas: exportar, compartir, abrir con código, grabar, ajustes, atajos, bienvenida, permiso de errores, montajes al ritmo */
import {$, el, clamp, fmtTime, fmtBytes, downloadBlob, safeName, uid, reportError, sleep} from './util.js';
import * as P from './project.js';
import * as media from './media.js';
import * as store from './store.js';
import * as exporter from './export.js';
import * as share from './share.js';
import * as tel from './telemetry.js';
import {countIn} from './audio.js';
import {t, lang, setLang, applyI18n} from './i18n.js';
import {modal, toast, confirm, slider, select, toggle, segmented, section, progressBox, ICONS, icon} from './ui.js';

/* ================= permiso de informes de errores ================= */
export function consent() {
  const m = modal({
    title: t('¿Nos ayudas a mejorar ZeroPlayer Studio?'), closable: false, cls: 'consent',
    body: el('div', {},
      el('p', {}, t('Si algo falla, la app puede enviar un informe automático del error para que podamos arreglarlo.')),
      el('ul.ticks', {},
        el('li', {}, t('Solo se envía el error técnico, la versión de la app y el tipo de navegador y dispositivo.')),
        el('li', {}, t('Nunca se envían tus vídeos, canciones, nombres de proyecto ni textos.')),
        el('li', {}, t('Los informes se borran solos a los 30 días.')),
        el('li', {}, t('Puedes cambiarlo cuando quieras en Ajustes.')))),
    actions: [{label: t('No, gracias'), onClick: () => tel.setConsent(false)}, {label: t('Sí, enviar informes'), primary: true, onClick: () => tel.setConsent(true)}],
  });
  return m.done;
}

/* ================= bienvenida ================= */
export function onboarding(app) {
  const slides = [
    {ic: 'media', h: t('Añade tus archivos'), p: t('Arrastra vídeos, canciones o imágenes, o pulsa «Importar». De un vídeo puedes usar la imagen, la música o las dos cosas.')},
    {ic: 'scissors', h: t('Edita en la línea de tiempo'), p: t('Mueve los clips, recórtalos por los bordes, divide con S y haz fundidos arrastrando los puntos blancos. Todo se guarda solo en tu dispositivo.')},
    {ic: 'beat', h: t('Al ritmo de la música'), p: t('La app detecta el BPM, los compases, los cambios de tempo y los «drops». Los clips se pegan a los pulsos y el metrónomo puede seguir la canción.')},
    {ic: 'share', h: t('Exporta y comparte'), p: t('Exporta en MP4, WAV o MP3, o comparte el proyecto con un código corto para seguir editándolo en otro dispositivo.')},
  ];
  let i = 0;
  const box = el('div.onb');
  const dots = el('div.dots');
  const render = () => {
    const s = slides[i]; box.innerHTML = '';
    box.append(el('div.onb-ic', {html: ICONS[s.ic]}), el('h3', {}, s.h), el('p', {}, s.p));
    dots.innerHTML = ''; slides.forEach((_, j) => dots.append(el('i', {class: j === i ? 'on' : null})));
    nextB.textContent = i === slides.length - 1 ? t('¡Empezar!') : t('Siguiente');
  };
  const nextB = el('button.btn.primary', {type: 'button', onclick: () => { if (i < slides.length - 1) { i++; render(); } else { localStorage.setItem('zps.onboarded', '1'); m.close(); } }});
  const m = modal({title: t('Bienvenido a ZeroPlayer Studio'), body: el('div', {}, box, el('div.onb-foot', {}, dots, el('button.btn.ghost', {type: 'button', onclick: () => { localStorage.setItem('zps.onboarded', '1'); m.close(); }}, t('Saltar')), nextB)), onClose: () => localStorage.setItem('zps.onboarded', '1')});
  render();
}

/* ================= atajos ================= */
export function shortcuts() {
  const rows = [
    ['Espacio / K', t('Reproducir / pausa')], ['S', t('Dividir en el cabezal')], ['Supr', t('Eliminar')], ['Mayús + Supr', t('Eliminar y cerrar hueco')],
    ['Ctrl + Z / Ctrl + Y', t('Deshacer / rehacer')], ['Ctrl + C / V / D', t('Copiar / pegar / duplicar')], ['Ctrl + A', t('Seleccionar todo')],
    ['← / →', t('Fotograma anterior / siguiente')], ['Mayús + ← / →', t('Pulso anterior / siguiente')], ['↑ / ↓', t('Corte anterior / siguiente')],
    ['0 · Inicio / Fin', t('Principio / final')], ['1 … 9', t('Ir al marcador 1 … 9')], ['M', t('Añadir marcador')], ['L', t('Repetir el tramo A-B')], ['N', t('Imán (pegar a pulsos y clips)')],
    ['B', t('Metrónomo')], ['T', t('Marcar el tempo con toques')], ['+ / - / Z', t('Acercar / alejar / ajustar')], ['Ctrl + E', t('Exportar')],
    ['Alt + arrastrar', t('Mover sin imán / sin el clip enlazado')], ['Mayús + arrastrar en la regla', t('Crear bucle')], ['Ctrl + rueda', t('Zoom en la línea de tiempo')],
    ['J', t('Atrás 5 segundos')], ['H', t('Versiones guardadas')], ['F', t('Pantalla completa')], ['[ / ]', t('Marcar A / B del tramo que se repite')], ['Q / W', t('Recortar principio / final hasta el cabezal')], ['V', t('Vista previa grande')],
    ['Mayús + rueda · rueda sobre la regla', t('Moverse en horizontal')], ['Botón central + arrastrar', t('Moverse por la línea de tiempo')],
  ];
  modal({title: t('Atajos de teclado'), wide: true, body: el('div.keys', {}, ...rows.map(([k, d]) => el('div.krow', {}, el('kbd', {}, k), el('span', {}, d)))), actions: [{label: t('Cerrar'), primary: true}]});
}

/* ================= ajustes ================= */
export function settings(app) {
  const log = tel.localLog();
  const usageTxt = el('span', {}, '…');
  store.usage().then(u => { usageTxt.textContent = u.quota ? t('{u} usados de {q}', {u: fmtBytes(u.used), q: fmtBytes(u.quota)}) : fmtBytes(u.used); });
  const body = el('div.settings',
    {},
    section(t('General'),
      select(t('Idioma'), lang, [['es', 'Español'], ['en', 'English']], v => { setLang(v); location.reload(); }),
      segmented([['dark', t('Oscuro')], ['light', t('Claro')]], app.prefs.theme, v => { app.prefs.theme = v; app.savePrefs(); app.applyTheme(); app.timeline?.invalidate(); }),
      select(t('Calidad de la vista previa'), app.prefs.previewQ, [[1, t('Alta')], [0.6, t('Media')], [0.35, t('Baja (móviles lentos)')]], v => { app.prefs.previewQ = +v; app.savePrefs(); app.layoutPreview(); })),
    app.project ? section(t('Grabación'),
      slider(t('Compensar retraso del micrófono'), app.project.settings.latencyMs, {min: 0, max: 400, step: 5, fmt: v => v + ' ms', onChange: v => { app.project.settings.latencyMs = v; app.commit(t('Latencia')); }}),
      el('p.hint', {}, t('Si tu voz grabada queda un poco por detrás de la música, sube este valor.'))) : null,
    section(t('Informes de errores'),
      toggle(t('Enviar informes de errores anónimos'), tel.consent() === 'yes', v => { tel.setConsent(v); toast(v ? t('Gracias, nos ayudas a mejorar') : t('No se enviarán informes'), 'ok'); }),
      el('p.hint', {}, t('Solo el error técnico, la versión y el tipo de navegador. Nunca tus archivos ni tus textos.')),
      el('div.row.wrap', {},
        el('button.btn.small.ghost', {type: 'button', onclick: () => errorLog()}, t('Ver registro de errores ({n})', {n: log.length})))),
    section(t('Almacenamiento'),
      el('div.kv', {}, el('span', {}, t('Espacio')), usageTxt),
      el('p.hint', {}, t('Los proyectos y sus archivos se guardan solo en este dispositivo (en el navegador). Para pasarlos a otro dispositivo usa «Nube» o exporta el archivo .zpstudio.'))),
    section(t('Acerca de'),
      el('div.about', {}, el('span.wordmark', {}, el('img', {src: 'img/zp-logo.svg', alt: '', width: 36, height: 36}), 'ZeroPlayer ', el('b', {}, 'Studio')),
        el('p', {}, 'ZeroPlayer Studio v' + P.APP_VERSION), el('img.about-studios', {src: `img/studios-h-${app.prefs.theme === 'light' ? 'negro' : 'blanco'}.svg`, alt: 'firework Studios by firework Innovations', width: 220, height: 31}),
        el('p.hint', {}, t('Hecho en el navegador: tus archivos no salen de tu dispositivo salvo cuando compartes un proyecto.')),
        el('div.row.wrap.center', {}, el('a.link', {href: '/', target: '_blank', rel: 'noopener'}, 'zeroplayer.pages.dev'), el('a.link', {href: 'https://firework-innovations.pages.dev/', target: '_blank', rel: 'noopener'}, 'firework Studios')))));
  modal({title: t('Ajustes'), body, wide: true, actions: [{label: t('Cerrar'), primary: true}]});
}

function errorLog() {
  const log = tel.localLog();
  const txt = log.map(e => `[${e.at}] ${e.where ? '(' + e.where + ') ' : ''}${e.msg}\n${e.stack || ''}`).join('\n\n') || t('Sin errores registrados. ¡Bien!');
  const ta = el('textarea.input.mono', {rows: 14, readonly: true, value: txt});
  modal({title: t('Registro de errores'), wide: true, body: el('div', {}, el('p.hint', {}, t('Se guarda solo en este dispositivo.')), ta), actions: [
    {label: t('Borrar'), danger: true, onClick: () => { tel.clearLocalLog(); ta.value = ''; return false; }},
    {label: t('Copiar'), onClick: async () => { try { await navigator.clipboard.writeText(ta.value); toast(t('Copiado'), 'ok'); } catch { ta.select(); } return false; }},
    {label: t('Cerrar'), primary: true}]});
}

/* ================= exportar ================= */
export function exportDialog(app) {
  const p = app.project; if (!p) return;
  if (!app.duration()) { toast(t('Añade algo a la línea de tiempo antes de exportar')); return; }
  app.pause();
  const hasVisual = p.clips.some(c => c.kind !== 'audio');
  const st = app._exp ||= {tab: hasVisual ? 'video' : 'audio', format: 'mp4', res: Math.min(1080, Math.min(p.settings.width, p.settings.height)), fps: p.settings.fps, quality: 'high', afmt: 'mp3', kbps: 320, range: 'all'};
  const body = el('div.export');
  const prog = progressBox(); prog.node.hidden = true;
  const result = el('div.result'); result.hidden = true;
  let ctrl = null;
  const render = () => {
    body.innerHTML = '';
    body.append(segmented([['video', t('Vídeo')], ['audio', t('Audio')], ['more', t('Más')]], st.tab, v => { st.tab = v; render(); }));
    const pane = el('div.exp-pane');
    if (st.tab === 'video') {
      if (!exporter.hasWebCodecs()) pane.append(el('p.warn', {}, t('Tu navegador exportará en tiempo real (tarda lo mismo que dura el vídeo). Con Chrome o Edge es mucho más rápido.')));
      pane.append(
        select(t('Formato'), st.format, [['mp4', 'MP4 (H.264 + AAC) · ' + t('recomendado')], ['webm', 'WebM (VP9 + Opus)']], v => { st.format = v; }),
        select(t('Resolución'), st.res, [[480, '480p'], [720, '720p HD'], [1080, '1080p Full HD'], [1440, '1440p 2K'], [2160, '2160p 4K']].map(([v, n]) => { const [W, H] = exporter.outputSize(p, v); return [v, `${n} · ${W}×${H}`]; }), v => { st.res = +v; }),
        select(t('Fotogramas por segundo'), st.fps, [24, 25, 30, 50, 60].map(v => [v, v + ' fps']), v => { st.fps = +v; }),
        select(t('Calidad'), st.quality, [['high', t('Alta')], ['medium', t('Media (archivo más pequeño)')], ['low', t('Baja (para enviar rápido)')]], v => { st.quality = v; }));
    } else if (st.tab === 'audio') {
      pane.append(select(t('Formato'), st.afmt, [['mp3', 'MP3'], ['wav', 'WAV 16 bits'], ['wav24', 'WAV 24 bits (estudio)']], v => { st.afmt = v; render(); }));
      if (st.afmt === 'mp3') pane.append(select(t('Calidad'), st.kbps, [[128, '128 kbps'], [192, '192 kbps'], [256, '256 kbps'], [320, '320 kbps · ' + t('máxima')]], v => { st.kbps = +v; }));
      pane.append(el('p.hint', {}, t('Exporta solo el sonido de la mezcla (música, voz y el audio de los vídeos).')));
    } else {
      pane.append(el('div.more-grid', {},
        moreBtn('wave', t('Pistas por separado'), t('Cada pista de audio en un WAV (ZIP)'), () => run('stems')),
        moreBtn('camera', t('Fotograma actual'), t('Imagen PNG del cabezal'), () => run('png')),
        moreBtn('text', t('Subtítulos'), t('Los textos como archivo .srt'), () => run('srt')),
        moreBtn('folder', t('Archivo del proyecto'), t('.zpstudio con todo, para guardar o pasar'), () => run('pack')),
        moreBtn('youtube', t('Capítulos para YouTube'), t('Copia la lista «0:00 Canción» para la descripción'), () => copyChapters(p))));
    }
    if (st.tab !== 'more') {
      pane.append(select(t('Qué exportar'), st.range, [['all', t('Todo el proyecto') + ' · ' + fmtTime(app.duration(), 1)], ...(p.loop.on ? [['loop', t('Solo el bucle') + ' · ' + fmtTime(p.loop.b - p.loop.a, 1)]] : [])], v => { st.range = v; }));
      pane.append(el('button.btn.primary.block.big', {type: 'button', onclick: () => run(st.tab), html: ICONS.export + '<span>' + t('Exportar') + '</span>'}));
    }
    body.append(pane, prog.node, result);
  };
  const moreBtn = (ic, h, d, fn) => el('button.more-btn', {type: 'button', onclick: fn}, el('span.mi', {html: ICONS[ic]}), el('b', {}, h), el('small', {}, d));
  const name = safeName(p.name);
  async function run(kind) {
    const rng = st.range === 'loop' && p.loop.on ? [p.loop.a, p.loop.b] : [0, app.duration()];
    if (['video', 'audio', 'stems', 'png'].includes(kind) && app.hasYouTube(...rng) && !run._ytOk) {
      const ch = await modal({title: t('Hay clips de YouTube'), body: el('div', {},
        el('p', {}, t('YouTube no permite guardar sus vídeos ni su música en un archivo, así que esos trozos saldrán en negro y sin sonido.')),
        el('p.hint', {}, t('Para incluirlos, cambia cada clip de YouTube por tu propio archivo (menú del clip → «Sustituir por archivo»). Para enseñarlo tal cual, usa la pantalla completa o el enlace para ver el montaje.'))),
        actions: [{label: t('Cancelar'), value: 'no'}, {label: t('Ver en pantalla completa'), value: 'present'}, {label: t('Exportar sin YouTube'), primary: true, value: 'go'}]}).done;
      if (ch === 'present') { m.close(); app.present(true); return; }
      if (ch !== 'go') return;
    }
    tel.crumb('exportar ' + kind + (kind === 'video' ? ' ' + st.format + ' ' + st.res : kind === 'audio' ? ' ' + st.afmt : ''));
    const range = st.range === 'loop' && p.loop.on ? {from: p.loop.a, to: p.loop.b} : {from: 0, to: app.duration()};
    ctrl = new AbortController();
    prog.node.hidden = false; result.hidden = true; prog.set(0, t('Preparando…'));
    body.querySelector('.exp-pane')?.classList.add('busy');
    m.box.querySelector('.cancel-btn').hidden = false;
    const t0 = performance.now();
    try {
      let r;
      const onProgress = (u, eta, phase) => prog.set(u, (phase === 'audio' ? t('Mezclando el audio…') : phase === 'realtime' ? t('Grabando en tiempo real…') : t('Creando el vídeo…')) + ' ' + Math.round(u * 100) + '%' + (eta != null && isFinite(eta) && u > 0.02 ? ' · ' + t('quedan {s}', {s: fmtTime(eta, 0)}) : ''));
      if (kind === 'video') r = await exporter.exportVideo(p, app.comp, {...range, res: st.res, fps: st.fps, quality: st.quality, format: st.format, signal: ctrl.signal, onProgress, analysisFor: id => app.analysisFor(id)});
      else if (kind === 'audio') r = await exporter.exportAudio(p, {...range, format: st.afmt, kbps: st.kbps, signal: ctrl.signal, onProgress: u => prog.set(u, t('Mezclando el audio…') + ' ' + Math.round(u * 100) + '%'), analysisFor: id => app.analysisFor(id)});
      else if (kind === 'stems') r = await exporter.exportStems(p, {onProgress: u => prog.set(u, t('Exportando pistas…')), analysisFor: id => app.analysisFor(id)});
      else if (kind === 'png') r = await exporter.snapshot(p, app.comp, app.playhead, Math.max(1080, Math.min(p.settings.width, p.settings.height)));
      else if (kind === 'srt') r = {blob: exporter.toSrt(p), ext: 'srt'};
      else if (kind === 'pack') { prog.set(0.3, t('Empaquetando…')); r = {blob: await share.pack(p), ext: 'fwstudio'}; }
      prog.set(1, t('¡Listo!') + ' · ' + fmtBytes(r.blob.size) + ' · ' + fmtTime((performance.now() - t0) / 1000, 0));
      showResult(r, kind);
    } catch (e) {
      if (e.name === 'AbortError') prog.set(0, t('Cancelado'));
      else { reportError(e, 'export:' + kind); prog.set(0, t('Error al exportar') + ': ' + (e.message || e)); toast(t('No se pudo exportar') + ': ' + (e.message || e), 'error', 7000); }
    } finally {
      body.querySelector('.exp-pane')?.classList.remove('busy');
      const cb = m.box.querySelector('.cancel-btn'); if (cb) cb.hidden = true; ctrl = null;
      app.comp.sync(p, app.playhead, false); app.previewDirty = true;
    }
  }
  function showResult(r, kind) {
    const file = `${name}.${r.ext}`;
    result.hidden = false; result.innerHTML = '';
    const url = URL.createObjectURL(r.blob);
    if (kind === 'video') result.append(el('video.res-video', {src: url, controls: true, playsInline: true}));
    else if (kind === 'audio') result.append(el('audio', {src: url, controls: true}));
    else if (kind === 'png') result.append(el('img.res-img', {src: url, alt: ''}));
    const fileObj = new File([r.blob], file, {type: r.blob.type});
    const canShare = navigator.canShare && navigator.canShare({files: [fileObj]});
    result.append(el('div.row.wrap', {},
      el('button.btn.primary', {type: 'button', onclick: () => downloadBlob(r.blob, file), html: ICONS.export + '<span>' + t('Descargar') + '</span>'}),
      canShare ? el('button.btn.ghost', {type: 'button', onclick: () => navigator.share({files: [fileObj], title: p.name}).catch(() => {}), html: ICONS.share + '<span>' + t('Enviar a…') + '</span>'}) : null,
      el('span.hint', {}, file + ' · ' + fmtBytes(r.blob.size))));
  }
  const m = modal({title: t('Exportar'), wide: true, body, onClose: () => ctrl?.abort(), actions: [{label: t('Cancelar exportación'), close: false, onClick: () => { ctrl?.abort(); }}, {label: t('Cerrar')}]});
  m.box.querySelector('.modal-foot button').classList.add('cancel-btn'); m.box.querySelector('.cancel-btn').hidden = true;
  render();
}

/* ================= nube: sincronizar entre dispositivos ================= */
export { cloudDlg as share };
function cloudDlg(app) {
  const p = app.project; if (!p) return;
  const sync = app.sync;
  const body = el('div.share');
  let size = 0; for (const mm of Object.values(p.media)) if (mm.type !== 'youtube') size += mm.size || 0;
  const ytN = Object.values(p.media).filter(m => m.type === 'youtube').length;
  const prog = progressBox(); prog.node.hidden = true;
  const copy = async s => { try { await navigator.clipboard.writeText(s); toast(t('Copiado'), 'ok', 1200); } catch { toast(s, 'info', 6000); } };
  const off = app.on('sync', st => { if (st === 'uploading' || st === 'downloading') { prog.node.hidden = false; prog.set(sync.progress, st === 'uploading' ? t('Subiendo… {p}%', {p: Math.round(sync.progress * 100)}) : t('Descargando… {p}%', {p: Math.round(sync.progress * 100)})); } else { prog.node.hidden = true; if (body.isConnected) render(); } });
  const tsBox = el('div.ts-box'); tsBox.hidden = true;
  async function render() {
    body.innerHTML = '';
    if (!sync.linked) {
      const cfg = await share.cloudCfg();
      const big = Object.values(p.media).filter(m => m.type !== 'youtube' && (m.size || 0) > cfg.fileMB * 1048576);
      body.append(
        el('p', {}, t('Guarda el proyecto en la nube y ábrelo en otros PCs o móviles con un código. Los cambios se sincronizan solos: editas en uno y sigues en otro.')),
        el('ul.ticks', {},
          el('li', {}, ytN ? t('Los vídeos y canciones de YouTube van solo como enlace: no ocupan nada.') : t('Solo se suben tus archivos una vez; después solo viajan los cambios.')),
          el('li', {}, t('Tus archivos: {s} (máximo {f} MB cada uno y {p} MB por proyecto).', {s: fmtBytes(size), f: cfg.fileMB, p: cfg.projectMB})),
          big.length ? el('li.storage-warn', {}, t('No caben en la nube y se quedarán solo en este dispositivo: {n}', {n: big.slice(0, 3).map(m => '«' + m.name + '»').join(', ') + (big.length > 3 ? ' +' + (big.length - 3) : '')})) : null,
          el('li', {}, t('Tus archivos se guardan {b} días desde la última vez que se abre o cambia el proyecto; el proyecto, {k} días.', {b: cfg.blobDays, k: cfg.keepDays}))),
        tsBox,
        el('button.btn.primary.block.big', {type: 'button', onclick: async e => {
          const btn = e.currentTarget; btn.disabled = true;
          try {
            prog.node.hidden = false; prog.set(0, t('Comprobando que no eres un robot…'));
            const ts = await share.turnstileToken(tsBox, app.prefs.theme);
            tsBox.hidden = true; prog.set(0, t('Preparando…'));
            await sync.enable(ts); render();
          } catch (err) { reportError(err, 'cloud.enable'); toast(err.message || t('No se pudo activar la nube'), 'error', 7000); btn.disabled = false; tsBox.hidden = true; prog.node.hidden = true; }
        }, html: ICONS.share + '<span>' + t('Activar la nube y crear código') + '</span>'}), prog.node);
      return;
    }
    const code = sync.code; const link = share.shareLink(code);
    const st = (await import('./sync.js')).STATUS_TEXT()[sync.status] || '';
    body.append(
      el('p.center', {}, t('Código de este proyecto. Escríbelo en otro dispositivo (Inicio → «Abrir con código»):')),
      el('div.code-big', {}, share.prettyCode(code)),
      el('div.row.wrap.center', {},
        el('button.btn.ghost.small', {type: 'button', onclick: () => copy(share.prettyCode(code))}, t('Copiar código')),
        el('button.btn.ghost.small', {type: 'button', title: t('Quien lo abra edita el mismo proyecto que tú'), onclick: () => copy(link)}, t('Enlace para editar juntos')),
        el('button.btn.ghost.small', {type: 'button', title: t('Se abre a pantalla completa para verlo'), onclick: () => copy(share.shareLink(code, 'v'))}, t('Enlace para ver')),
        el('button.btn.ghost.small', {type: 'button', title: t('Quien lo abra se guarda su propia copia; sus cambios no te llegan'), onclick: () => copy(share.shareLink(code, 'k'))}, t('Enlace para hacerse una copia')),
        navigator.share ? el('button.btn.ghost.small', {type: 'button', onclick: () => navigator.share({title: 'ZeroPlayer Studio', text: t('Abre mi proyecto «{n}» en ZeroPlayer Studio con el código {c}', {n: p.name, c: share.prettyCode(code)}), url: link}).catch(() => {})}, t('Enviar…')) : null),
      el('div.qr', {html: await share.qrSvg(link)}),
      el('div.link-show', {}, el('code', {}, link.replace(/^https?:\/\//, ''))),
      el('div.kv', {}, el('span', {}, t('Estado')), el('b', {}, st)),
      p.lastBy ? el('div.kv', {}, el('span', {}, t('Último cambio')), el('b', {}, p.lastBy === share.deviceName(app) ? t('este dispositivo') : p.lastBy)) : null,
      el('label.ctl', {}, el('div.ctl-top', {}, el('span', {}, t('Nombre de este dispositivo'))), (() => { const i = el('input.input', {value: share.deviceName(app), maxlength: 40, onchange: () => { app.prefs.device = i.value.trim().slice(0, 40); app.savePrefs(); }}); return i; })()),
      (() => { const sk = Object.keys(p.cloud.skip || {}).map(id => p.media[id]).filter(Boolean); return sk.length ? el('p.hint.storage-warn', {}, t('Solo en este dispositivo (no cupieron en la nube): {n}', {n: sk.slice(0, 4).map(m => '«' + m.name + '»').join(', ') + (sk.length > 4 ? ' +' + (sk.length - 4) : '')})) : null; })(),
      p.cloud.at ? el('div.kv', {}, el('span', {}, t('Última sincronización')), el('b', {}, new Date(p.cloud.at).toLocaleString())) : null,
      prog.node,
      el('div.row.wrap.center', {},
        el('button.btn.small', {type: 'button', onclick: async () => { await sync.push(); await sync.check(); render(); }}, t('Sincronizar ahora')),
        el('button.btn.small.ghost', {type: 'button', onclick: async () => { if (await confirm(t('Este dispositivo dejará de sincronizar este proyecto (la copia de la nube sigue ahí).'), {ok: t('Dejar de sincronizar')})) { await sync.disable(false); render(); } }}, t('Dejar de sincronizar')),
        el('button.btn.small.ghost.danger', {type: 'button', onclick: async () => { if (await confirm(t('Se borrará de la nube y el código dejará de funcionar en todos los dispositivos.'), {danger: true, ok: t('Borrar de la nube')})) { await sync.disable(true); render(); } }}, t('Borrar de la nube'))));
  }
  render();
  modal({title: t('Nube · varios dispositivos'), body, onClose: () => off(), actions: [{label: t('Cerrar')}]});
}

/** Abrir un proyecto con un código (también desde el enlace /studio/#c=CODIGO o #v=CODIGO para verlo) */
export function openCode(app, preset = '', mode = 'edit') {
  if (mode === true) mode = 'view'; else if (!mode) mode = 'edit';
  const view = mode === 'view';
  const inp = el('input.input.code-in', {value: share.prettyCode(preset) || '', placeholder: 'ABC-234', maxlength: 7, autocomplete: 'off', autocapitalize: 'characters', spellcheck: 'false', inputmode: 'text'});
  inp.addEventListener('input', () => {
    // también vale pegar el enlace entero (…/s/ABC234, …#c=ABC234)
    const lk = inp.value.match(/(?:\/[svk]\/|[#?&][cvk]=)([A-Za-z0-9]{3}-?[A-Za-z0-9]{3})/);
    const n = share.normCode(lk ? lk[1] : inp.value).slice(0, 6); inp.value = n.length > 3 ? n.slice(0, 3) + '-' + n.slice(3) : n;
  });
  inp.removeAttribute('maxlength');
  const prog = progressBox(); prog.node.hidden = true;
  let busy = false;
  const go = async () => {
    if (busy) return false;
    const code = share.normCode(inp.value);
    if (!share.validCode(code)) { toast(t('El código tiene 6 letras o números'), 'error'); return false; }
    busy = true; prog.node.hidden = false; prog.set(0, t('Buscando…'));
    try {
      const r = await share.cloudGet(code);
      if (!r.project) throw new Error(t('Ese proyecto todavía se está subiendo'));
      const {fetchMissing} = await import('./sync.js');
      await fetchMissing(P.normalize(r.project), u => prog.set(u, t('Descargando… {p}%', {p: Math.round(u * 100)})));
      prog.set(1, t('Guardando en este dispositivo…'));
      const rec = await adoptProject(r.project, new Map(), mode === 'copy' ? null : {code, ver: r.ver, at: r.updated, view});
      m.close();
      toast(mode === 'copy' ? t('Copia de «{n}» guardada en este dispositivo (no se sincroniza con el original)', {n: rec.name}) : t('Proyecto «{n}» abierto', {n: rec.name}), 'ok', 3500);
      await app.openProject({data: rec});
      if (view) app.present(true);
    } catch (e) { prog.set(0, e.message); if (e.status !== 404) reportError(e, 'openCode'); }
    finally { busy = false; }
    return false;
  };
  inp.addEventListener('keydown', e => { if (e.key === 'Enter') go(); });
  const m = modal({title: view ? t('Ver montaje') : mode === 'copy' ? t('Hacer una copia') : t('Abrir con código'), body: el('div', {}, el('p', {}, t('Escribe el código del proyecto (lo da el botón «Nube» en el otro dispositivo).')), inp, prog.node),
    actions: [{label: t('Cancelar')}, {label: t('Abrir'), primary: true, onClick: go}]});
  if (preset) setTimeout(go, 200);
}

/** Guarda un proyecto que llega de fuera (nube o archivo). Si ya existe el mismo enlace de nube, lo reutiliza. */
export async function adoptProject(project, files, cloudInfo = null) {
  const p = P.normalize(project);
  if (cloudInfo) {
    const all = await store.listProjects();
    let had = null;
    for (const r of all) { const full = await store.getProject(r.id); if (full?.data?.cloud?.code === cloudInfo.code) { p.id = r.id; had = full.data.cloud; break; } }
    if (!all.some(r => r.id === p.id) && (await store.getProject(p.id))) p.id = uid('p');
    p.cloud = {code: cloudInfo.code, ver: cloudInfo.ver, at: cloudInfo.at, up: Object.fromEntries(Object.keys(p.media).map(k => [k, true]))};
    // «solo ver» no sube cambios; si en este dispositivo ya se editaba, se queda editable
    if (cloudInfo.view && !(had && !had.view)) p.cloud.view = true;
  } else {
    const exists = await store.getProject(p.id);
    if (exists) { p.id = uid('p'); p.name = p.name + ' (' + t('copia') + ')'; }
    delete p.cloud;
  }
  for (const [id, blob] of files) await media.adopt(p.media[id] || {id}, blob);
  p.updated = Date.now();
  let size = 0; for (const mm of Object.values(p.media)) size += mm.size || 0;
  await store.putProject({id: p.id, name: p.name, created: p.created || Date.now(), updated: p.updated, duration: P.projectDuration(p), size, aspect: p.settings.aspect, thumb: null, data: p});
  return p;
}

function copyChapters(p) {
  const txt = chaptersText(p);
  if (!txt) { toast(t('No hay canciones ni marcadores para hacer la lista'), 'info'); return; }
  navigator.clipboard.writeText(txt).then(() => toast(t('Lista de capítulos copiada'), 'ok', 2000), () => modal({title: t('Lista de canciones / capítulos'), body: el('textarea.input', {rows: 10, value: txt, readOnly: true}), actions: [{label: t('Cerrar')}]}));
}
/** «0:00 Canción» por cada canción o vídeo seguido de la pista principal (o los marcadores si hay) */
export function chaptersText(p) {
  const fmt = x => { x = Math.max(0, Math.round(x)); const h = Math.floor(x / 3600), m = Math.floor(x % 3600 / 60), s = x % 60; return (h ? h + ':' + String(m).padStart(2, '0') : m) + ':' + String(s).padStart(2, '0'); };
  let items = p.markers.filter(m => (m.label || '').trim()).sort((a, b) => a.t - b.t).map(m => ({t: m.t, name: m.label.trim()}));
  if (items.length < 2) {
    const tracks = p.tracks.filter(tr => tr.kind === 'video').concat(p.tracks.filter(tr => tr.kind === 'audio'));
    let best = [];
    for (const tr of tracks) {
      const cs = p.clips.filter(c => c.trackId === tr.id && (c.kind === 'video' || c.kind === 'audio')).sort((a, b) => a.start - b.start);
      const list = [];
      for (const c of cs) { const name = (p.media[c.mediaId]?.name || '').replace(/\.[a-z0-9]{2,4}$/i, ''); if (!list.length || list[list.length - 1].mid !== c.mediaId) list.push({t: c.start, name, mid: c.mediaId}); }
      if (list.length > best.length) best = list;
    }
    items = best;
  }
  if (!items.length) return '';
  items[0] = {...items[0], t: 0};   // YouTube pide que el primero empiece en 0:00
  return items.map(x => fmt(x.t) + ' ' + x.name).join('\n');
}

/* ================= versiones guardadas ================= */
export async function versions(app) {
  const p = app.project; if (!p) return;
  const list = el('div.snap-list');
  const m = modal({title: t('Versiones guardadas'), body: el('div', {},
    el('p.hint', {}, t('Se guarda una versión cada 5 minutos de trabajo y antes de traer cambios de otro dispositivo (las 40 últimas, solo en este dispositivo).')),
    el('button.btn.small.ghost', {type: 'button', onclick: async () => { await app.snapMaybe(t('Guardada a mano'), true); paint(); toast(t('Versión guardada'), 'ok', 1500); }}, t('Guardar versión ahora')),
    list), actions: [{label: t('Cerrar')}]});
  async function paint() {
    list.innerHTML = '';
    const snaps = await store.listSnaps(p.id);
    if (!snaps.length) { list.append(el('p.hint.center', {}, t('Aún no hay versiones de este proyecto.'))); return; }
    const ago = at => { const s = (Date.now() - at) / 1000; return s < 90 ? t('hace un momento') : s < 3600 ? t('hace {n} min', {n: Math.round(s / 60)}) : s < 86400 ? t('hace {n} h', {n: Math.round(s / 3600)}) : new Date(at).toLocaleDateString(); };
    for (const sn of snaps) list.append(el('div.snap-row', {},
      el('div.grow', {}, el('b', {}, new Date(sn.at).toLocaleString()), el('small', {}, [ago(sn.at), sn.label].filter(Boolean).join(' · '))),
      el('button.btn.small', {type: 'button', onclick: async () => { m.close(); await app.restoreSnap(sn.at); }}, t('Volver a esta'))));
  }
  paint();
}

/* ================= transición en un corte ================= */
/** Pone la transición `type` de `d` segundos en el corte entre a (sale) y b (entra), con fundido cruzado del sonido si withAudio */
export function applyCutTransition(P_, a, b, type, d, withAudio) {
  d = clamp(d, 0.05, Math.max(0.05, Math.min(10, b.dur)));
  b.transIn = {type, dur: d, audio: withAudio};
  if (type !== 'cross') a.transOut = {type: type === 'fade' ? 'fade' : 'none', dur: Math.min(d, a.dur)};
  else a.transOut = {type: 'none', dur: a.transOut?.dur || 0.5};
  // Sonido: fundido CRUZADO de verdad (el de antes sigue sonando y baja mientras sube el nuevo).
  // Vale para los vídeos/canciones de YouTube y para los audios de la misma pista que se tocan en el corte.
  const at = b.start;
  for (const c of P_.clips) {
    const isSound = c.kind === 'audio' || P_.media[c.mediaId]?.type === 'youtube';
    if (!isSound) continue;
    const startsHere = Math.abs(c.start - at) < 0.06, endsHere = Math.abs(P.clipEnd(c) - at) < 0.06;
    if (!startsHere && !endsHere) continue;
    if (!withAudio) { if (c.transIn?.audio && startsHere) c.transIn.audio = false; continue; }
    const prev = startsHere && P_.clips.find(x => x !== c && x.trackId === c.trackId && Math.abs(P.clipEnd(x) - at) < 0.06);
    const next = endsHere && P_.clips.find(x => x !== c && x.trackId === c.trackId && Math.abs(x.start - at) < 0.06);
    if (startsHere) {
      c.fadeIn = Math.min(d, c.dur);
      if (prev) { c.transIn = c === b ? b.transIn : {...(c.transIn || {}), type: c.transIn?.type && c.transIn.type !== 'none' ? c.transIn.type : 'cross', dur: d, audio: true}; prev.fadeOut = 0; }
    }
    if (endsHere && !next) c.fadeOut = Math.min(d, c.dur);   // sin nada detrás: se apaga suave
  }
}
/** La misma transición en todos los cortes (clips que se tocan) de una pista. Devuelve cuántos */
export function applyToAllCuts(P_, trackId, type, d, withAudio) {
  const list = P_.clips.filter(c => c.trackId === trackId).sort((x, y) => x.start - y.start);
  let n = 0;
  for (let i = 1; i < list.length; i++) if (Math.abs(P.clipEnd(list[i - 1]) - list[i].start) < 0.06) { applyCutTransition(P_, list[i - 1], list[i], type, d, withAudio); n++; }
  return n;
}

export function cutTransition(app, a, b) {
  const names = {none: t('Ninguna'), fade: t('Fundido'), cross: t('Fundido cruzado'), black: t('A negro'), white: t('A blanco'), slideL: t('Deslizar ←'), slideR: t('Deslizar →'), slideU: t('Deslizar ↑'), slideD: t('Deslizar ↓'), zoom: t('Zoom'), zoomOut: t('Rebote'), wipe: t('Barrido'), circle: t('Círculo'), blur: t('Desenfoque'), spin: t('Giro'), glitch: t('Glitch'), flash: t('Destello')};
  let type = b.transIn?.type && b.transIn.type !== 'none' ? b.transIn.type : 'cross';
  const durIn = el('input.input.dur-in', {type: 'number', min: 0.1, max: 10, step: 0.1, value: (b.transIn?.type !== 'none' ? b.transIn.dur : app._lastTransDur || 1).toFixed(1)});
  const grid = el('div.trans-grid');
  for (const k of Object.keys(names)) if (k !== 'none') grid.append(el('button.trans' + (k === type ? '.on' : ''), {type: 'button', dataset: {t: k}, onclick: e => { type = k; for (const x of grid.children) x.classList.remove('on'); e.currentTarget.classList.add('on'); }}, el('span.tv', {}, el('i')), el('span', {}, names[k])));
  const audio = toggle(t('Fundir también el audio'), true, () => {});
  const allCuts = toggle(t('Poner esta transición en todos los cortes de la pista'), false, () => {});
  const body = el('div', {},
    el('p.hint', {}, t('Entre «{a}» y «{b}».', {a: app.project.media[a.mediaId]?.name || t('Texto'), b: app.project.media[b.mediaId]?.name || t('Texto')})),
    el('label.ctl', {}, el('div.ctl-top', {}, el('span', {}, t('Duración (segundos)'))), durIn),
    el('div.row.wrap', {}, ...[0.3, 0.5, 1, 1.5, 2, 3].map(v => el('button.btn.small.ghost', {type: 'button', onclick: () => { durIn.value = v; }}, v + ' s'))),
    grid, audio, allCuts);
  modal({title: t('Transición en el corte'), wide: true, body, actions: [
    {label: t('Quitar'), danger: true, onClick: () => { b.transIn = {type: 'none', dur: b.transIn?.dur || 0.5}; a.transOut = {type: 'none', dur: a.transOut?.dur || 0.5}; app.commit(t('Quitar transición')); }},
    {label: t('Cancelar')},
    {label: t('Escuchar'), close: false, onClick: () => {
      // aplica lo elegido y lo hace sonar desde 3 s antes del corte hasta 2 s después de la transición
      const d = clamp(+durIn.value || 1, 0.05, 10);
      applyCutTransition(app.project, a, b, type, d, audio.querySelector('input').checked); app.commit(t('Transición'));
      clearTimeout(app._auditionT); app.pause(); app.seek(Math.max(0, b.start - 3)); app.play();
      app._auditionT = setTimeout(() => { if (app.playing) app.pause(); }, (3 + d + 2) * 1000);
    }},
    {label: t('Aplicar'), primary: true, onClick: () => {
      clearTimeout(app._auditionT);
      const d = clamp(+durIn.value || 1, 0.05, 10);
      app._lastTransDur = d;
      applyCutTransition(app.project, a, b, type, d, audio.querySelector('input').checked);
      if (allCuts.querySelector('input').checked) {
        const n = applyToAllCuts(app.project, b.trackId, type, d, audio.querySelector('input').checked);
        toast(t('Transición puesta en {n} cortes', {n}), 'ok', 2000);
      }
      tel.crumb('transicion corte ' + type);
      app.commit(t('Transición'));
    }}]});
}

/* ================= modo presentación ================= */
export function presentBar(app) {
  return el('div.present-bar', {},
    el('b.present-title', {}, app.project?.name || ''),
    el('button.btn.primary', {type: 'button', onclick: () => app.toggle(), html: ICONS.play + '<span>' + t('Reproducir') + '</span>'}),
    el('button.btn.ghost', {type: 'button', onclick: () => { app.present(false); if (app.project?.cloud?.view) { delete app.project.cloud.view; app.save(); app.sync.attach(); toast(t('Ahora editas este proyecto: tus cambios se sincronizan con los demás'), 'info', 3500); } }, html: ICONS.gear + '<span>' + t('Editar') + '</span>'}));
}

/* ================= grabar voz ================= */
export async function record(app) {
  const p = app.project; if (!p) return;
  if (!navigator.mediaDevices?.getUserMedia || typeof MediaRecorder === 'undefined') { toast(t('Este navegador no puede grabar audio'), 'error'); return; }
  app.pause();
  let stream = null, rec = null, chunks = [], raf = 0, startedAt = 0, startPos = 0;
  const meter = el('div.rec-meter', {}, el('i'));
  const timeL = el('div.rec-time', {}, '0:00');
  const status = el('p.hint', {}, t('Pulsa grabar. Sonará el proyecto desde el cabezal para que grabes encima.'));
  const devSel = el('select.input');
  const withPlay = toggle(t('Reproducir el proyecto mientras grabo'), true, () => {});
  const withMetro = toggle(t('Metrónomo mientras grabo'), p.settings.metronome.on, () => {});
  const recBtn = el('button.rec-btn', {type: 'button', 'aria-label': t('Grabar')}, el('i'));
  const body = el('div.record', {}, el('label.ctl', {}, el('div.ctl-top', {}, el('span', {}, t('Micrófono'))), devSel), meter, timeL, recBtn, withPlay, withMetro, status);
  const stopAll = () => { cancelAnimationFrame(raf); if (stream) stream.getTracks().forEach(tr => tr.stop()); stream = null; };
  const open = async (deviceId) => {
    stopAll();
    try {
      stream = await navigator.mediaDevices.getUserMedia({audio: {deviceId: deviceId ? {exact: deviceId} : undefined, echoCancellation: false, noiseSuppression: false, autoGainControl: false}});
    } catch (e) { status.textContent = t('No hay permiso para usar el micrófono.'); return; }
    const devs = (await navigator.mediaDevices.enumerateDevices()).filter(d => d.kind === 'audioinput');
    devSel.innerHTML = ''; devs.forEach((d, i) => devSel.append(el('option', {value: d.deviceId, selected: stream.getAudioTracks()[0]?.getSettings().deviceId === d.deviceId}, d.label || t('Micrófono {n}', {n: i + 1}))));
    const ac = app.audio.init(p); const src = ac.createMediaStreamSource(stream); const an = ac.createAnalyser(); an.fftSize = 1024; src.connect(an);
    const buf = new Float32Array(an.fftSize);
    const tick = () => { an.getFloatTimeDomainData(buf); let mx = 0; for (const v of buf) mx = Math.max(mx, Math.abs(v)); meter.firstChild.style.width = Math.min(100, mx * 140) + '%'; meter.classList.toggle('hot', mx > 0.95); if (rec?.state === 'recording') timeL.textContent = fmtTime((performance.now() - startedAt) / 1000, 1); raf = requestAnimationFrame(tick); };
    tick();
  };
  devSel.onchange = () => open(devSel.value);
  recBtn.onclick = async () => {
    if (rec?.state === 'recording') { rec.stop(); return; }
    if (!stream) await open();
    if (!stream) return;
    const types = ['audio/webm;codecs=opus', 'audio/mp4', 'audio/ogg;codecs=opus', 'audio/webm'];
    const mime = types.find(x => MediaRecorder.isTypeSupported(x)) || '';
    rec = new MediaRecorder(stream, mime ? {mimeType: mime, audioBitsPerSecond: 192000} : undefined); chunks = [];
    rec.ondataavailable = e => e.data.size && chunks.push(e.data);
    rec.onstop = async () => {
      recBtn.classList.remove('on'); app.pause(); app.recording = false;
      const blob = new Blob(chunks, {type: rec.mimeType || 'audio/webm'});
      const ext = (rec.mimeType || '').includes('mp4') ? 'm4a' : (rec.mimeType || '').includes('ogg') ? 'ogg' : 'webm';
      const file = new File([blob], `${t('Voz')} ${new Date().toLocaleTimeString().replace(/:/g, '-')}.${ext}`, {type: blob.type});
      status.textContent = t('Guardando la grabación…');
      try {
        const info = await media.importFile(file);
        p.media[info.id] = info;
        const at = Math.max(0, startPos - (p.settings.latencyMs || 0) / 1000);
        let tr = p.tracks.find(x => x.kind === 'audio' && x.voice && P.fits(p, x.id, at, info.duration)) || p.tracks.find(x => x.kind === 'audio' && !x.lock && P.fits(p, x.id, at, info.duration));
        if (!tr) { tr = P.addTrack(p, 'audio'); tr.name = t('Voz'); tr.voice = true; }
        const c = P.makeClip('audio', tr.id, {mediaId: info.id, start: at, dur: info.duration});
        p.clips.push(c); app.commit(t('Grabación')); app.select([c.id]);
        toast(t('Grabación añadida'), 'ok'); m.close();
      } catch (e) { reportError(e, 'record'); status.textContent = t('No se pudo guardar la grabación') + ': ' + e.message; }
    };
    const play = withPlay.querySelector('input').checked;
    p.settings.metronome.on = withMetro.querySelector('input').checked;
    // Cuenta atrás con clics
    const bars = p.settings.metronome.countIn || 0;
    if (bars) {
      const ac = app.audio.init(p); await ac.resume();
      status.textContent = t('Preparado…');
      const d = countIn(ac, ac.destination, p, bars * (p.settings.timeSig || 4), ac.currentTime + 0.1);
      await sleep(d * 1000 + 80);
    }
    startPos = app.playhead; app.recording = true;
    rec.start(250); startedAt = performance.now(); recBtn.classList.add('on'); status.textContent = t('Grabando… pulsa otra vez para parar');
    if (play) app.play();
    tel.crumb('grabar voz');
  };
  const m = modal({title: t('Grabar voz o instrumento'), body, onClose: () => { if (rec?.state === 'recording') rec.stop(); stopAll(); app.recording = false; }, actions: [{label: t('Cerrar')}]});
  open();
}

/* ================= cortar al ritmo ================= */
export function cutToBeat(app, c) {
  const p = app.project;
  let every = 4, from = 'beat';
  const body = el('div', {},
    el('p', {}, t('Divide este clip en trozos que cambian con la música. Después puedes borrar o mover los trozos.')),
    select(t('Cortar cada'), every, [[1, t('1 pulso')], [2, t('2 pulsos')], [4, t('1 compás')], [8, t('2 compases')], [16, t('4 compases')]], v => { every = +v; }),
    select(t('Usando'), from, [['beat', t('Los pulsos (canción o cuadrícula)')], ['sections', t('Solo los cambios de la canción')]], v => { from = v; }));
  modal({title: t('Cortar al ritmo'), body, actions: [{label: t('Cancelar')}, {label: t('Cortar'), primary: true, onClick: () => {
    let times;
    if (from === 'sections') times = app.songFlags(c.start, P.clipEnd(c)).map(f => f.t);
    else { const bs = app.gridBeats(c.start, P.clipEnd(c)); times = bs.filter((_, i) => i % every === 0).map(b => b.t); }
    times = times.filter(x => x > c.start + 0.05 && x < P.clipEnd(c) - 0.05).sort((a, b) => b - a);
    if (!times.length) { toast(t('No hay pulsos dentro del clip. Detecta el ritmo de la canción primero.')); return; }
    let n = 0; for (const x of times) { const cur = p.clips.find(z => z.trackId === c.trackId && x > z.start && x < P.clipEnd(z) && z.mediaId === c.mediaId); if (cur && P.splitClip(p, cur, x)) n++; }
    app.commit(t('Cortar al ritmo')); toast(t('{n} cortes al ritmo', {n}), 'ok');
  }}]});
}

/* ================= montaje automático al ritmo ================= */
export function beatMontage(app, musicId) {
  const p = app.project;
  const songs = Object.values(p.media).filter(m => m.hasAudio && app.analysisFor(m.id));
  if (!songs.length) { toast(t('Primero detecta el ritmo de una canción (pestaña Ritmo)')); return; }
  const visuals = Object.values(p.media).filter(m => m.type !== 'audio');
  if (!visuals.length) { toast(t('Importa algunas imágenes o vídeos para el montaje')); return; }
  let song = musicId && songs.find(s => s.id === musicId) ? musicId : songs[0].id;
  let every = 4, order = 'order', trans = 'cross', fx = true, onlyFrom = 'start';
  const body = el('div', {},
    el('p', {}, t('Coloca tus imágenes y vídeos uno detrás de otro, cambiando justo en los pulsos de la canción. Ideal para reels y TikTok.')),
    select(t('Canción'), song, songs.map(s => [s.id, s.name]), v => { song = v; }),
    select(t('Cambiar de imagen cada'), every, [[1, t('1 pulso (muy rápido)')], [2, t('2 pulsos')], [4, t('1 compás')], [8, t('2 compases')]], v => { every = +v; }),
    select(t('Orden'), order, [['order', t('Como están en la biblioteca')], ['shuffle', t('Al azar')]], v => { order = v; }),
    select(t('Transición'), trans, [['none', t('Corte seco')], ['cross', t('Fundido cruzado')], ['flash', t('Destello')], ['zoom', t('Zoom')], ['glitch', 'Glitch']], v => { trans = v; }),
    select(t('Empezar'), onlyFrom, [['start', t('Desde el principio de la canción')], ['drop', t('Desde el primer drop')]], v => { onlyFrom = v; }),
    toggle(t('Zoom suave al pulso y movimiento en las fotos'), fx, v => { fx = v; }),
    el('p.hint', {}, t('{n} imágenes/vídeos disponibles. Se repiten si hacen falta más.', {n: visuals.length})));
  modal({title: t('Montaje automático al ritmo'), body, wide: true, actions: [{label: t('Cancelar')}, {label: t('Crear montaje'), primary: true, onClick: () => {
    const an = app.analysisFor(song); const sm = p.media[song];
    let beats = an.beats.filter((_, i) => i % every === 0);
    let startSong = an.start || 0;
    if (onlyFrom === 'drop') { const d = an.sections.find(s => s.type === 'drop') || an.sections.find(s => s.type === 'up'); if (d) startSong = d.t; }
    beats = beats.filter(b => b >= startSong - 0.01);
    if (beats.length < 2) { toast(t('La canción es demasiado corta para el montaje')); return; }
    // pistas nuevas para no tocar lo que hay
    const firstV = p.tracks.findIndex(x => x.kind === 'video');
    const vt = P.addTrack(p, 'video', firstV >= 0 ? firstV : null); vt.name = t('Montaje');   // encima del resto de vídeos
    const at = P.addTrack(p, 'audio'); at.name = sm.name.slice(0, 30);
    const t0 = 0;
    const songClip = P.makeClip('audio', at.id, {mediaId: song, start: t0, in: beats[0], dur: (sm.duration - beats[0])});
    songClip.fadeOut = Math.min(2, songClip.dur / 4);
    p.clips.push(songClip);
    let list = visuals.slice(); if (order === 'shuffle') list.sort(() => Math.random() - 0.5);
    for (let i = 0; i < beats.length - 1; i++) {
      const m = list[i % list.length];
      const st = t0 + beats[i] - beats[0], dur = beats[i + 1] - beats[i];
      if (dur < 0.08) continue;
      const kind = m.type === 'image' ? 'image' : 'video';
      const inPt = kind === 'video' ? Math.max(0, Math.min((m.duration || 0) - dur, (m.duration || 0) * 0.25)) : 0;
      if (kind === 'video' && (m.duration || 0) < 0.2) continue;
      const c = P.makeClip(kind, vt.id, {mediaId: m.id, start: st, in: inPt, dur: kind === 'video' ? Math.min(dur, m.duration - inPt) : dur});
      c.tf.fit = 'cover';
      if (fx) { c.fx.beatZoom = 0.35; if (kind === 'image') c.tf.kenburns = ['in', 'out', 'left', 'right'][i % 4]; }
      if (trans !== 'none' && i > 0) c.transIn = {type: trans, dur: Math.min(trans === 'cross' ? 0.3 : 0.2, dur / 2)};
      p.clips.push(c);
    }
    const lastEnd = Math.max(...p.clips.filter(c => c.trackId === vt.id).map(P.clipEnd));
    songClip.dur = Math.min(songClip.dur, lastEnd - t0);
    p.settings.metronome.follow = songClip.id;
    if (p.settings.aspect === '16:9' && visuals.every(v => v.height > v.width)) { const [W, H] = P.ASPECTS['9:16']; p.settings.aspect = '9:16'; p.settings.width = W; p.settings.height = H; app.layoutPreview(); }
    tel.crumb('montaje al ritmo');
    app.commit(t('Montaje al ritmo')); app.timeline.renderHeads(); app.timeline.fit(); app.seek(0);
    toast(t('¡Montaje creado! Dale al play'), 'ok');
  }}]});
}
