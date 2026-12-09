/* ZeroPlayer Studio · sincronizar un proyecto entre dispositivos con un código */
import * as cloud from './share.js';
import * as store from './store.js';
import * as media from './media.js';
import * as P from './project.js';
import {t} from './i18n.js';
import {toast, modal} from './ui.js';
import {reportError, el, fmtBytes} from './util.js';
import * as tel from './telemetry.js';

export class Sync {
  constructor(app) {
    this.app = app; this.status = 'off'; this.busy = false; this.timer = null; this.pushT = null; this.progress = 0;
    setInterval(() => this.check(), 20000);
    addEventListener('online', () => { if (this.linked) { this.set(this.dirty ? 'dirty' : 'synced'); this.pushSoon(500); this.check(); } });
    addEventListener('offline', () => this.linked && this.set('offline'));
    document.addEventListener('visibilitychange', () => { if (document.visibilityState === 'visible') this.check(); else if (this.dirty) this.push(); });
  }
  get p() { return this.app.project; }
  get linked() { return !!this.p?.cloud?.code; }
  get code() { return this.p?.cloud?.code; }

  set(s, extra) { this.status = s; if (extra != null) this.progress = extra; this.app.emit('sync', s); }

  /** Al abrir un proyecto */
  attach() {
    this.dirty = false; clearTimeout(this.pushT);
    if (!this.linked) { this.set('off'); return; }
    this.set(navigator.onLine ? 'synced' : 'offline');
    this.check(true);
  }

  /** Después de cada cambio */
  changed() { if (!this.linked) return; this.dirty = true; this.set(navigator.onLine ? 'dirty' : 'offline'); this.pushSoon(4000); }
  pushSoon(ms) { clearTimeout(this.pushT); this.pushT = setTimeout(() => this.push(), ms); }

  async enable() {
    const p = this.p; if (!p) return;
    this.set('uploading', 0);
    const r = await cloud.cloudCreate(p.name);
    p.cloud = {code: r.code, ver: 0, up: {}};
    await this.app.save();
    this.dirty = true; await this.push();
    tel.crumb('nube activada');
    return r.code;
  }

  async disable(removeRemote) {
    const p = this.p; if (!p?.cloud) return;
    const code = p.cloud.code;
    if (removeRemote) { try { await cloud.cloudDelete(code); } catch (e) { reportError(e, 'cloudDelete'); } }
    delete p.cloud; await this.app.save(); this.set('off');
  }

  /** Sube los archivos que falten y la versión nueva del proyecto */
  async push(force = false) {
    clearTimeout(this.pushT);
    const p = this.p; if (!p?.cloud || this.busy) { if (this.busy) this.pushSoon(3000); return; }
    if (!navigator.onLine) { this.set('offline'); return; }
    this.busy = true;
    try {
      const up = p.cloud.up ||= {};
      const todo = Object.values(p.media).filter(m => m.type !== 'youtube' && !up[m.id]);
      const total = todo.reduce((a, m) => a + (m.size || 0), 0) || 1; let done = 0;
      for (const m of todo) {
        const blob = await store.getBlob(m.id); if (!blob) continue;
        this.set('uploading', done / total);
        await cloud.uploadMedia(p.cloud.code, m.id, blob, {onProgress: u => this.set('uploading', (done + u * blob.size) / total)});
        done += blob.size; up[m.id] = true;
      }
      this.set('uploading', 1);
      const r = await cloud.cloudPut(p.cloud.code, p.cloud.ver, p, force);
      if (this.p !== p) return;
      p.cloud.ver = r.ver; p.cloud.at = r.updated; this.dirty = false;
      await this.app.save();
      this.set('synced');
    } catch (e) {
      if (e.code === 'conflict') { this.set('conflict'); this.conflict(e.data); }
      else if (e.code === 'not_found') { this.set('error'); toast(t('El proyecto ya no está en la nube (caducó o se borró). Actívalo otra vez para tener un código nuevo.'), 'error', 8000); delete p.cloud; this.app.save(); this.set('off'); }
      else { this.set(navigator.onLine ? 'error' : 'offline'); if (navigator.onLine) { reportError(e, 'sync.push'); toast(t('No se pudo sincronizar') + ': ' + e.message, 'error', 6000); this.pushSoon(30000); } }
    } finally { this.busy = false; }
  }

  /** Mira si otro dispositivo ha guardado algo más nuevo */
  async check(first = false) {
    const p = this.p;
    if (!p?.cloud || this.busy || !navigator.onLine || document.visibilityState !== 'visible') return;
    try {
      const m = await cloud.cloudMeta(p.cloud.code);
      if (this.p !== p) return;
      if (m.ver > p.cloud.ver) {
        if (this.dirty) { this.set('conflict'); this.conflict(m); }
        else await this.pull();
      } else if (first && this.dirty) this.push();
      else if (!this.dirty && this.status !== 'synced') this.set('synced');
    } catch (e) {
      if (e.code === 'not_found') { this.set('error'); }
      else if (!navigator.onLine) this.set('offline');
    }
  }

  /** Trae la versión de la nube (y los archivos que falten) */
  async pull() {
    const p = this.p; if (!p?.cloud || this.busy) return;
    this.busy = true; this.set('downloading', 0);
    try {
      const r = await cloud.cloudGet(p.cloud.code);
      const remote = P.normalize(r.project);
      await fetchMissing(remote, u => this.set('downloading', u));
      if (this.p !== p) return;
      remote.id = p.id; remote.created = p.created;
      remote.cloud = {code: p.cloud.code, ver: r.ver, at: r.updated, up: Object.fromEntries(Object.keys(remote.media).map(k => [k, true]))};
      this.dirty = false;
      await this.app.replaceProject(remote);
      this.set('synced');
      toast(t('Actualizado con los cambios de otro dispositivo'), 'ok');
    } catch (e) { reportError(e, 'sync.pull'); this.set('error'); toast(t('No se pudieron traer los cambios') + ': ' + e.message, 'error', 6000); }
    finally { this.busy = false; }
  }

  conflict(remote) {
    if (this._conflictOpen) return; this._conflictOpen = true;
    const when = remote?.updated ? new Date(remote.updated).toLocaleString() : '';
    modal({title: t('Cambios en otro dispositivo'), closable: false,
      body: el('p', {}, t('Este proyecto se ha cambiado en otro dispositivo ({d}) y aquí también hay cambios sin subir. ¿Con cuáles te quedas?', {d: when})),
      onClose: () => { this._conflictOpen = false; },
      actions: [
        {label: t('Guardar los míos como copia y traer los otros'), onClick: async () => { await this.app.saveCopy(); this.dirty = false; await this.pull(); }},
        {label: t('Traer los de la nube'), onClick: async () => { this.dirty = false; await this.pull(); }},
        {label: t('Quedarme con los míos'), primary: true, onClick: () => this.push(true)},
      ]});
  }
}

/** Descarga los archivos de un proyecto de la nube que no estén en este dispositivo */
export async function fetchMissing(project, onProgress = () => {}) {
  const need = [];
  for (const m of Object.values(project.media)) if (m.type !== 'youtube' && !(await store.getBlob(m.id))) need.push(m);
  const total = need.reduce((a, m) => a + (m.size || 0), 0) || 1; let done = 0;
  for (const m of need) {
    const blob = await cloud.downloadMedia(m.id, {onProgress: u => onProgress((done + u * (m.size || 0)) / total)});
    await media.adopt(m, blob); done += m.size || 0;
  }
  onProgress(1);
  return need.length;
}

export const STATUS_TEXT = () => ({off: t('Sin sincronizar'), synced: t('Sincronizado'), dirty: t('Cambios por subir'), uploading: t('Subiendo…'), downloading: t('Descargando…'), offline: t('Sin conexión: se subirá al volver'), conflict: t('Conflicto de cambios'), error: t('Error al sincronizar')});
export {fmtBytes};
