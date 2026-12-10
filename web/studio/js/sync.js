/* ZeroPlayer Studio · sincronizar un proyecto entre dispositivos con un código */
import * as cloud from './share.js';
import * as store from './store.js';
import * as media from './media.js';
import * as P from './project.js';
import {t} from './i18n.js';
import {toast, modal} from './ui.js';
import {reportError, el, fmtBytes} from './util.js';
import * as tel from './telemetry.js';

/* ---------- fusión automática de cambios hechos a la vez en dos dispositivos ---------- */
const SNAP = p => { const c = {...p}; delete c.cloud; delete c.updated; delete c.lastBy; delete c.lastAt; return JSON.stringify(c); };
const same = (a, b) => JSON.stringify(a) === JSON.stringify(b);
/** Junta por elementos (clips, pistas, archivos, marcadores, ajustes): lo que solo cambió aquí se queda,
 *  lo que solo cambió allí llega, y si los dos tocaron lo mismo gana lo de este dispositivo. */
export function merge3(base, local, remote) {
  const out = JSON.parse(JSON.stringify(remote));
  const byId = arr => new Map((arr || []).map(x => [x.id, x]));
  for (const key of ['clips', 'tracks', 'markers']) {
    const B = byId(base[key]), L = byId(local[key]), R = byId(remote[key]);
    const res = new Map(R);
    for (const [id, l] of L) {
      const b = B.get(id), r = R.get(id);
      if (!b) { if (!r) res.set(id, l); else if (!same(l, r)) res.set(id, l); }   // nuevo aquí
      else if (!same(l, b)) res.set(id, l);                                       // cambiado aquí
    }
    for (const [id, b] of B) if (!L.has(id) && R.has(id) && same(R.get(id), b)) res.delete(id);   // borrado aquí
    // orden: el de allí, con lo nuevo de aquí al final (las pistas conservan su orden relativo)
    const order = (remote[key] || []).map(x => x.id).filter(id => res.has(id));
    for (const x of local[key] || []) if (res.has(x.id) && !order.includes(x.id)) order.push(x.id);
    out[key] = order.map(id => res.get(id));
  }
  for (const key of ['media', 'analysis']) {
    const B = base[key] || {}, L = local[key] || {}, R = remote[key] || {};
    const res = {...R};
    for (const id of Object.keys(L)) if (!(id in B) || !same(L[id], B[id])) res[id] = L[id];
    for (const id of Object.keys(B)) if (!(id in L) && id in R && same(R[id], B[id]) && !out.clips.some(c => c.mediaId === id)) delete res[id];
    out[key] = res;
  }
  for (const key of ['settings', 'loop']) {
    const B = base[key] || {}, L = local[key] || {}, R = remote[key] || {};
    const res = {...R};
    for (const k of Object.keys(L)) if (!same(L[k], B[k])) res[k] = L[k];
    out[key] = res;
  }
  if (local.name !== base.name) out.name = local.name;
  return out;
}

export class Sync {
  constructor(app) {
    this.app = app; this.status = 'off'; this.busy = false; this.timer = null; this.pushT = null; this.progress = 0;
    // Comprobación adaptable: cada 5 s si estás usando el editor o hubo cambios hace poco, cada 25 s si no
    this.lastAct = Date.now(); this.lastRemote = 0;
    for (const ev of ['pointerdown', 'keydown', 'wheel']) addEventListener(ev, () => { this.lastAct = Date.now(); }, {passive: true, capture: true});
    const tick = () => {
      const now = Date.now(), hot = now - this.lastAct < 180000 || now - this.lastRemote < 120000;
      this.check(); setTimeout(tick, hot ? 5000 : 25000);
    };
    setTimeout(tick, 5000);
    addEventListener('focus', () => this.check());
    // cerrar la pestaña con cambios sin subir: se intenta enviarlos (si ya no llegan, se suben al volver a abrir)
    addEventListener('pagehide', () => {
      const p = this.p;
      if (this.dirty && p?.cloud && !p.cloud.view && navigator.onLine && !this.busy) { p.lastBy = cloud.deviceName(this.app); cloud.cloudPutOnExit(p.cloud.code, p.cloud.ver, p); }
    });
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
    this.dirty = !!this.p?.cloud?.dirty; clearTimeout(this.pushT);
    if (!this.linked) { this.set('off'); return; }
    this.set(!navigator.onLine ? 'offline' : this.p.cloud.view ? 'view' : 'synced');
    this.check(true);
  }

  /** Después de cada cambio */
  changed() {
    if (!this.linked) return;
    if (this.p.cloud.view) { if (!this._viewWarned) { this._viewWarned = true; toast(t('Estás en modo «solo ver»: tus cambios no se suben. Pulsa «Editar» (o en la Nube) para editar con los demás.'), 'info', 6000); } return; }
    if (!this.dirty) { this.dirty = true; this.p.cloud.dirty = true; }
    this.set(navigator.onLine ? 'dirty' : 'offline'); this.pushSoon(2500);
  }
  pushSoon(ms) { clearTimeout(this.pushT); this.pushT = setTimeout(() => this.push(), ms); }

  async enable(ts = '') {
    const p = this.p; if (!p) return;
    this.set('uploading', 0);
    const r = await cloud.cloudCreate(p.name, ts);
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
    if (p.cloud.view) { this.set('view'); return; }
    if (!navigator.onLine) { this.set('offline'); return; }
    this.busy = true;
    try {
      const up = p.cloud.up ||= {};
      const skip = p.cloud.skip ||= {};
      const cfg = await cloud.cloudCfg();
      const now = Date.now();
      // Los que no cupieron se reintentan cada 6 h (salvo los que son demasiado grandes, que no van a caber nunca)
      const todo = Object.values(p.media).filter(m => m.type !== 'youtube' && !up[m.id] &&
        !(skip[m.id] && (skip[m.id].c === 'too_big' || now - skip[m.id].at < 6 * 3600000)));
      for (const k of Object.keys(skip)) if (!p.media[k]) delete skip[k];
      const total = todo.reduce((a, m) => a + (m.size || 0), 0) || 1; let done = 0;
      const left = [];
      for (const m of todo) {
        const blob = await store.getBlob(m.id); if (!blob) continue;
        if (blob.size > cfg.fileMB * 1048576) { skip[m.id] = {c: 'too_big', at: now}; left.push(m); continue; }
        this.set('uploading', done / total);
        try {
          await cloud.uploadMedia(p.cloud.code, m.id, blob, {onProgress: u => this.set('uploading', (done + u * blob.size) / total)});
          up[m.id] = true; delete skip[m.id];
        } catch (e) {
          if (!cloud.QUOTA.has(e.code)) throw e;
          // no cabe: se queda solo en este dispositivo y el resto del proyecto se sincroniza igual
          skip[m.id] = {c: e.code, at: now}; left.push(m);
          if (e.code === 'storage_full' || e.code === 'ip_limit' || e.code === 'daily_limit') { for (const r of todo) if (!up[r.id] && !skip[r.id]) { skip[r.id] = {c: e.code, at: now}; left.push(r); } break; }
        }
        done += blob.size;
      }
      if (left.length) this.quotaNotice(left, skip);
      this.set('uploading', 1);
      p.lastBy = cloud.deviceName(this.app); p.lastAt = Date.now();
      const r = await cloud.cloudPut(p.cloud.code, p.cloud.ver, p, force);
      if (this.p !== p) return;
      p.cloud.ver = r.ver; p.cloud.at = r.updated; this.dirty = false; delete p.cloud.dirty;
      p.cloud.base = SNAP(p);   // punto de partida para juntar cambios si otro dispositivo edita a la vez
      await this.app.save();
      this.set('synced');
    } catch (e) {
      if (e.code === 'conflict') { this.busy = false; if (!(await this.autoMerge())) { this.set('conflict'); this.conflict(e.data); } }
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
        if (this.dirty) { if (!(await this.autoMerge())) { this.set('conflict'); this.conflict(m); } }
        else await this.pull();
      } else if (first && this.dirty) this.push();
      else if (!this.dirty && this.status !== 'synced' && this.status !== 'view') this.set(p.cloud.view ? 'view' : 'synced');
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
      remote.cloud = {code: p.cloud.code, ver: r.ver, at: r.updated, up: Object.fromEntries(Object.keys(remote.media).map(k => [k, true])), skip: p.cloud.skip || {}, ...(p.cloud.view ? {view: true} : {})};
      remote.cloud.base = SNAP(remote);
      this.dirty = false; this.lastRemote = Date.now();
      await this.app.replaceProject(remote);
      this.set(p.cloud.view ? 'view' : 'synced');
      toast(remote.lastBy && remote.lastBy !== cloud.deviceName(this.app) ? t('Actualizado con los cambios de {d}', {d: remote.lastBy}) : t('Actualizado con los cambios de otro dispositivo'), 'ok', 2200);
    } catch (e) { reportError(e, 'sync.pull'); this.set('error'); toast(t('No se pudieron traer los cambios') + ': ' + e.message, 'error', 6000); }
    finally { this.busy = false; }
  }

  /** Hay cambios aquí y allí: se intentan juntar solos. Devuelve true si se pudo. */
  async autoMerge() {
    const p = this.p; if (!p?.cloud?.base || this.busy) return false;
    this.busy = true;
    try {
      const r = await cloud.cloudGet(p.cloud.code);
      if (this.p !== p) return true;
      const base = JSON.parse(p.cloud.base), local = JSON.parse(SNAP(p)), remote = P.normalize(r.project);
      const merged = P.normalize(merge3(base, local, remote));
      await fetchMissing(merged, u => this.set('downloading', u));
      merged.id = p.id; merged.created = p.created;
      merged.cloud = {...p.cloud, ver: r.ver, at: r.updated, base: SNAP(remote), dirty: true};
      for (const id of Object.keys(remote.media)) (merged.cloud.up ||= {})[id] = merged.cloud.up[id] || !(id in local.media);
      this.lastRemote = Date.now();
      await this.app.replaceProject(merged);
      toast(t('Tus cambios se han juntado con los de {d}', {d: r.by || remote.lastBy || t('otro dispositivo')}), 'ok', 3000);
      tel.crumb('nube fusion');
      this.busy = false; this.dirty = true; await this.push();
      return true;
    } catch (e) { reportError(e, 'sync.merge'); return false; }
    finally { this.busy = false; }
  }

  /** Aviso (una vez por sesión y motivo) de los archivos que no se han podido subir */
  quotaNotice(list, skip) {
    this._noticed ||= new Set();
    const why = skip[list[0].id]?.c || 'too_big';
    if (this._noticed.has(why)) return; this._noticed.add(why);
    const names = list.slice(0, 3).map(m => '«' + m.name + '»').join(', ') + (list.length > 3 ? ' +' + (list.length - 3) : '');
    const reason = {
      too_big: t('son demasiado grandes para la nube'), project_full: t('el proyecto ya ocupa todo su espacio en la nube'),
      storage_full: t('la nube está llena ahora mismo (se reintentará más tarde)'), ip_limit: t('has llegado a tu límite de subida de hoy (se reintentará más tarde)'),
      daily_limit: t('se ha llegado al límite de subida de hoy (se reintentará más tarde)'),
    }[why] || '';
    toast(t('No se han subido {n}: {r}. El resto del proyecto sí se sincroniza; en otro dispositivo tendrás que añadirlos a mano o usar el archivo .zpstudio.', {n: names, r: reason}), 'warn', 12000);
  }

  conflict(remote) {
    if (this._conflictOpen) return; this._conflictOpen = true;
    const when = (remote?.updated ? new Date(remote.updated).toLocaleString() : '') + (remote?.by ? ' · ' + remote.by : '');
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
  let missing = 0;
  for (const m of need) {
    try {
      const blob = await cloud.downloadMedia(m.id, {onProgress: u => onProgress((done + u * (m.size || 0)) / total)});
      await media.adopt(m, blob);
    } catch (e) {
      // no está en la nube (no cupo, caducó o aún se está subiendo): el clip queda como «falta el archivo»
      if (e.status === 404 || e.code === 'not_found' || e.code === 'incomplete') missing++;
      else throw e;
    }
    done += m.size || 0;
  }
  onProgress(1);
  if (missing) toast(t('{n} archivos del proyecto no están en la nube (no cupieron o caducaron). Añádelos en este dispositivo con «Sustituir por archivo».', {n: missing}), 'warn', 10000);
  return need.length - missing;
}

export const STATUS_TEXT = () => ({off: t('Sin sincronizar'), synced: t('Sincronizado'), dirty: t('Cambios por subir'), uploading: t('Subiendo…'), downloading: t('Descargando…'), offline: t('Sin conexión: se subirá al volver'), conflict: t('Conflicto de cambios'), error: t('Error al sincronizar'), view: t('Solo ver')});
export {fmtBytes};
