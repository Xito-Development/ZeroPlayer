/* ZeroPlayer Studio · inicio: plantillas, abrir con código, proyectos guardados en el dispositivo */
import {$, el, fmtTime, fmtBytes, downloadBlob, safeName, uid, reportError} from './util.js';
import * as store from './store.js';
import * as share from './share.js';
import * as P from './project.js';
import {t} from './i18n.js';
import {ICONS, menu, prompt, confirm, toast, iconBtn} from './ui.js';
import * as dialogs from './dialogs.js';

const TEMPLATES = () => [
  {id: 'yt', aspect: '16:9', name: t('Vídeo horizontal'), sub: 'YouTube · 16:9', tracks: ['text', 'video', 'audio', 'audio']},
  {id: 'tt', aspect: '9:16', name: t('Vídeo vertical'), sub: 'TikTok · Reels · Shorts', tracks: ['text', 'video', 'audio', 'audio']},
  {id: 'ig', aspect: '1:1', name: t('Cuadrado'), sub: 'Instagram · 1:1', tracks: ['text', 'video', 'audio']},
  {id: 'mix', aspect: '16:9', name: t('Mezcla de música'), sub: t('Solo audio · pistas'), tracks: ['audio', 'audio', 'audio', 'audio'], music: true},
  {id: 'pod', aspect: '16:9', name: t('Podcast / voz'), sub: t('Voz + música que se aparta'), tracks: ['audio', 'audio'], podcast: true},
];

export async function show(app) {
  const root = $('#home'); root.hidden = false; root.innerHTML = '';
  const theme = app.prefs.theme === 'light' ? 'negro' : 'blanco';
  const head = el('header.home-head', {},
    el('a.home-logo', {href: './', 'aria-label': 'ZeroPlayer Studio'},
      el('span.wordmark', {}, el('img', {src: 'img/zp-logo.svg', alt: '', width: 40, height: 40}), 'ZeroPlayer ', el('b', {}, 'Studio')),
      el('span.byline', {}, 'by ', el('img', {src: `img/studios-h-${theme}.svg`, alt: 'firework Studios by firework Innovations', width: 200, height: 28}))),
    el('div.row', {},
      iconBtn('gear', t('Ajustes'), () => dialogs.settings(app)),
      el('a.btn.ghost.small.hide-s', {href: '/', title: 'ZeroPlayer'}, 'ZeroPlayer ↗')));
  const hero = el('section.home-hero', {},
    el('h1', {}, el('span.fire', {}, t('Mezcla vídeo y música')), el('br'), t('al ritmo, en tu navegador.')),
    el('p', {}, t('Busca en YouTube y YouTube Music o usa tus archivos, recorta, encadena con transiciones, detecta el BPM y sigue editando en otro PC con un código.')));
  const tpl = el('div.tpl-grid');
  for (const tp of TEMPLATES()) {
    const ratio = tp.aspect.replace(':', '/');
    tpl.append(el('button.tpl', {type: 'button', onclick: () => create(app, tp)},
      el('span.tpl-shape', {}, el('i', {style: {aspectRatio: tp.music || tp.podcast ? '16/9' : ratio}, html: tp.music ? ICONS.wave : tp.podcast ? ICONS.mic : ICONS.media})),
      el('b', {}, tp.name), el('small', {}, tp.sub)));
  }
  const install = el('button.btn.ghost', {type: 'button', hidden: !window.zpInstall, onclick: async () => { const ev = window.zpInstall; if (!ev) return; ev.prompt(); try { await ev.userChoice; } catch {} window.zpInstall = null; install.hidden = true; }, html: ICONS.export + '<span>' + t('Instalar como app') + '</span>'});
  addEventListener('zp-installable', () => { install.hidden = false; });
  const actions = el('div.home-actions', {},
    el('button.btn.ghost', {type: 'button', onclick: () => dialogs.openCode(app), html: ICONS.key + '<span>' + t('Abrir con código') + '</span>'}),
    el('button.btn.ghost', {type: 'button', onclick: () => openFile(app), html: ICONS.folder + '<span>' + t('Abrir archivo .zpstudio') + '</span>'}), install);
  const listBox = el('div.proj-grid');
  const usage = el('p.hint.center');
  root.append(head, el('main.home-main', {}, hero,
    el('h2.h-sec', {}, t('Nuevo proyecto')), tpl, actions,
    el('h2.h-sec', {}, t('Mis proyectos'), el('span.hint', {}, ' · ' + t('guardados en este dispositivo'))), listBox, usage),
    el('footer.home-foot', {}, el('span', {}, 'ZeroPlayer Studio v' + P.APP_VERSION + ' · '), el('a', {href: '/'}, 'ZeroPlayer'), el('span', {}, ' · by '), el('a', {href: 'https://firework-innovations.pages.dev/', target: '_blank', rel: 'noopener'}, 'firework Studios by firework Innovations')));
  await renderList(app, listBox);
  store.usage().then(u => { if (u.used) usage.textContent = t('Espacio usado: {u}', {u: fmtBytes(u.used)}) + (u.quota ? ' / ' + fmtBytes(u.quota) : ''); });
  // soltar un .zpstudio en el inicio
  root.ondragover = e => e.preventDefault();
  root.ondrop = e => { e.preventDefault(); const f = e.dataTransfer.files?.[0]; if (f) importPack(app, f); };
}

async function renderList(app, box) {
  let list = [];
  try { list = await store.listProjects(); } catch (e) { reportError(e, 'listProjects'); box.append(el('p.warn', {}, t('No se puede guardar en este navegador (¿modo incógnito?). Los proyectos no se conservarán.'))); return; }
  box.innerHTML = '';
  if (!list.length) { box.append(el('div.empty', {}, el('span', {html: ICONS.sparkle}), el('p', {}, t('Aún no tienes proyectos. Elige una plantilla para empezar.')))); return; }
  for (const r of list) {
    const ratio = (P.ASPECTS[r.aspect] || [16, 9]).join('/');
    const card = el('div.proj-card', {tabindex: 0, role: 'button', onclick: e => { if (!e.target.closest('.icon-btn')) open(app, r.id); }, onkeydown: e => { if (e.key === 'Enter') open(app, r.id); }},
      el('div.pc-thumb', {style: {aspectRatio: ratio}}, r.thumb ? el('img', {src: r.thumb, alt: '', loading: 'lazy'}) : el('span', {html: ICONS.media}),
        r.cloud ? el('span.pc-cloud' + (r.cloud.view ? '.view' : ''), {title: r.cloud.view ? t('Solo ver') : t('Sincronizado con la nube')}, el('span', {html: ICONS.cloud}), r.cloud.view ? t('Solo ver') : share.prettyCode(r.cloud.code)) : null),
      el('div.pc-info', {}, el('b', {}, r.name),
        el('small', {}, new Date(r.updated).toLocaleDateString(undefined, {day: 'numeric', month: 'short', year: 'numeric'}) + ' · ' + fmtTime(r.duration || 0, 0) + (r.size ? ' · ' + fmtBytes(r.size) : ''))),
      iconBtn('more', t('Opciones'), e => { e.stopPropagation(); const b = e.currentTarget.getBoundingClientRect(); projMenu(app, r, b.left, b.bottom, box); }));
    card.addEventListener('contextmenu', e => { e.preventDefault(); projMenu(app, r, e.clientX, e.clientY, box); });
    box.append(card);
  }
}

function projMenu(app, r, x, y, box) {
  menu(x, y, [
    {label: t('Abrir'), icon: 'folder', onClick: () => open(app, r.id)},
    {label: t('Renombrar'), icon: 'text', onClick: async () => { const n = await prompt(t('Nombre del proyecto'), r.name); if (!n) return; const rec = await store.getProject(r.id); rec.name = rec.data.name = n.slice(0, 80); await store.putProject(rec); renderList(app, box); }},
    {label: t('Duplicar'), icon: 'copy', onClick: async () => { const rec = await store.getProject(r.id); const c = JSON.parse(JSON.stringify(rec)); c.id = c.data.id = uid('p'); c.name = c.data.name = rec.name + ' (' + t('copia') + ')'; c.updated = c.created = Date.now(); await store.putProject(c); renderList(app, box); }},
    {label: t('Guardar archivo .zpstudio'), icon: 'export', onClick: async () => { const rec = await store.getProject(r.id); const tt = toast(t('Empaquetando…'), 'info', 60000); try { downloadBlob(await share.pack(P.normalize(rec.data)), safeName(rec.name) + '.zpstudio'); } finally { tt.remove(); } }},
    '-',
    {label: t('Eliminar'), icon: 'trash', danger: true, onClick: async () => { if (await confirm(t('Se borrará «{n}» y sus archivos de este dispositivo.', {n: r.name}), {danger: true, ok: t('Eliminar')})) { await store.deleteProject(r.id); renderList(app, box); } }},
  ]);
}

async function open(app, id) {
  const rec = await store.getProject(id);
  if (!rec) { toast(t('No se encontró el proyecto'), 'error'); return; }
  await app.openProject(rec);
}

async function create(app, tp) {
  await app.newProject({aspect: tp.aspect, tracks: tp.tracks, name: tp.name});
  const p = app.project;
  if (tp.podcast) { p.tracks[0].name = t('Voz'); p.tracks[0].voice = true; p.tracks[1].name = t('Música'); p.tracks[1].duck = true; }
  if (tp.music) p.tracks.forEach((tr, i) => { tr.name = [t('Base'), t('Melodía'), t('Voz'), t('Efectos')][i] || tr.name; });
  app.history.reset(p); app.refreshAll(); app.save();
}

function openFile(app) {
  const inp = el('input', {type: 'file', accept: '.zpstudio,.fwstudio,application/x-zpstudio'});
  inp.onchange = () => inp.files[0] && importPack(app, inp.files[0]);
  inp.click();
}

async function importPack(app, file) {
  const tt = toast(t('Abriendo {n}…', {n: file.name}), 'info', 60000);
  try {
    const {project, files} = await share.unpack(file);
    const p = await dialogs.adoptProject(project, files);
    await app.openProject({data: p});
  } catch (e) { reportError(e, 'importPack'); toast(e.message || t('No se pudo abrir el archivo'), 'error', 6000); }
  finally { tt.remove(); }
}
