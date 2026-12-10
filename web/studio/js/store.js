/* ZeroPlayer Studio · guardado local (IndexedDB)
 *   projects : {id, name, updated, created, thumb, data(json del proyecto)}
 *   blobs    : archivos de medios (clave = id del medio)
 *   kv       : ajustes varios
 */
const DB_NAME = 'zeroplayer-studio';
const DB_VER = 1;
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
    };
    r.onsuccess = () => resolve(r.result);
    r.onerror = () => reject(r.error || new Error('IndexedDB no disponible'));
    r.onblocked = () => reject(new Error('IndexedDB bloqueado por otra pestaña'));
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
