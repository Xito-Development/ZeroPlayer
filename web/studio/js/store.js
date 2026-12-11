/* ZeroPlayer Studio · guardado local (IndexedDB)
 *   projects : {id, name, updated, created, thumb, data(json del proyecto)}
 *   blobs    : archivos de medios (clave = id del medio)
 *   kv       : ajustes varios
 *   snaps    : versiones guardadas de cada proyecto (clave «idProyecto|fecha»)
 */
const DB_NAME = 'zeroplayer-studio';
const DB_VER = 2;
let dbp = null;

function open() {
  if (dbp) return dbp;
  dbp = new Promise((resolve, reject) => {
    const r = indexedDB.open(DB_NAME, DB_VER);
    r.onupgradeneeded = () => {
      const db = r.result;
      if (!db.objectStoreNames.contains('projects')) db.createObjectStore('projects', {keyPath: 'id'});
      if (!db.objectStoreNames.contains('blobs')) db.createObjectStore('blobs');
      if (!db.objectStoreNames.contains('kv')) db.createObjectStore('kv');
      if (!db.objectStoreNames.contains('snaps')) db.createObjectStore('snaps');
    };
    r.onsuccess = () => {
      const db = r.result;
      // si otra pestaña con una versión nueva necesita actualizar la base, esta la suelta (y avisa)
      db.onversionchange = () => { db.close(); dbp = null; dispatchEvent(new Event('zp-db-upgraded')); };
      resolve(db);
    };
    r.onerror = () => reject(r.error || new Error('IndexedDB no disponible'));
    // otra pestaña antigua la tiene abierta: se espera a que la cierre (no se falla)
    r.onblocked = () => dispatchEvent(new Event('zp-db-blocked'));
  });
  return dbp;
}

async function tx(store, mode, fn) {
  const db = await open();
  return new Promise((resolve, reject) => {
    const t = db.transaction(store, mode);
    const s = t.objectStore(store);
    let out;
    Promise.resolve(fn(s)).then(v => { out = v; });
    t.oncomplete = () => resolve(out && out instanceof IDBRequest ? out.result : out);
    t.onerror = () => reject(t.error);
    t.onabort = () => reject(t.error || new Error('Transacción cancelada'));
  });
}

const req = r => new Promise((res, rej) => { r.onsuccess = () => res(r.result); r.onerror = () => rej(r.error); });

export async function listProjects() {
  const db = await open();
  const all = await req(db.transaction('projects').objectStore('projects').getAll());
  // La lista no necesita el proyecto entero
  return all.map(p => ({id: p.id, name: p.name, updated: p.updated, created: p.created, thumb: p.thumb, duration: p.duration || 0, size: p.size || 0, aspect: p.aspect, cloud: p.data?.cloud ? {code: p.data.cloud.code, view: !!p.data.cloud.view} : null}))
    .sort((a, b) => b.updated - a.updated);
}

export async function getProject(id) {
  const db = await open();
  return req(db.transaction('projects').objectStore('projects').get(id));
}

export async function putProject(rec) {
  return tx('projects', 'readwrite', s => s.put(rec));
}

export async function deleteProject(id) {
  const rec = await getProject(id);
  deleteSnaps(id).catch(() => {});
  await tx('projects', 'readwrite', s => s.delete(id));
  if (!rec) return;
  // Borra los archivos que ya no use ningún otro proyecto
  const mine = Object.keys(rec.data?.media || {});
  const others = new Set();
  const db = await open();
  const all = await req(db.transaction('projects').objectStore('projects').getAll());
  for (const p of all) for (const k of Object.keys(p.data?.media || {})) others.add(k);
  await tx('blobs', 'readwrite', s => { for (const k of mine) if (!others.has(k)) s.delete(k); });
}

export async function putBlob(id, blob) { return tx('blobs', 'readwrite', s => s.put(blob, id)); }
export async function getBlob(id) { const db = await open(); return req(db.transaction('blobs').objectStore('blobs').get(id)); }
export async function deleteBlob(id) { return tx('blobs', 'readwrite', s => s.delete(id)); }

export async function kvGet(k, def = null) { try { const db = await open(); const v = await req(db.transaction('kv').objectStore('kv').get(k)); return v === undefined ? def : v; } catch { return def; } }
export async function kvSet(k, v) { return tx('kv', 'readwrite', s => s.put(v, k)); }

/** Espacio usado / disponible (aproximado, lo da el navegador) */
/** Pide al navegador que no borre los proyectos por su cuenta cuando le falte espacio */
export async function persist() { try { if (navigator.storage?.persisted && !(await navigator.storage.persisted())) await navigator.storage.persist(); } catch {} }
/** ¿Cabe un archivo de `bytes` en este dispositivo? (deja un 5 % de margen) */
export async function hasRoom(bytes) {
  const u = await usage();
  return !u.quota || u.used + bytes < u.quota * 0.95;
}
export async function usage() {
  try { const e = await navigator.storage.estimate(); return {used: e.usage || 0, quota: e.quota || 0}; } catch { return {used: 0, quota: 0}; }
}

/* ---------- historial de versiones ---------- */
const snapRange = pid => IDBKeyRange.bound(pid + '|', pid + '|\uffff');
/** Guarda una versión del proyecto (texto JSON) y deja solo las `keep` más recientes */
export async function addSnap(pid, json, label = '', keep = 40) {
  const at = Date.now();
  await tx('snaps', 'readwrite', s => s.put({pid, at, label, json, size: json.length}, pid + '|' + String(at).padStart(14, '0')));
  const keys = await tx('snaps', 'readonly', s => s.getAllKeys(snapRange(pid)));
  if (keys.length > keep) await tx('snaps', 'readwrite', s => { for (const k of keys.slice(0, keys.length - keep)) s.delete(k); });
}
/** Versiones de un proyecto, de la más nueva a la más vieja (sin el contenido) */
export async function listSnaps(pid) {
  const all = await tx('snaps', 'readonly', s => s.getAll(snapRange(pid)));
  return (all || []).map(x => ({at: x.at, label: x.label, size: x.size})).reverse();
}
export async function getSnap(pid, at) { return tx('snaps', 'readonly', s => s.get(pid + '|' + String(at).padStart(14, '0'))); }
export async function deleteSnaps(pid) { const keys = await tx('snaps', 'readonly', s => s.getAllKeys(snapRange(pid))); if (keys?.length) await tx('snaps', 'readwrite', s => { for (const k of keys) s.delete(k); }); }
