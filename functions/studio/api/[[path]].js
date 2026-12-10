/*
 * ZeroPlayer Studio · servidor (Cloudflare Pages Functions + D1 «DB», la misma base del Web Player)
 *
 *   Nube (abrir y seguir editando en varios PCs con un código):
 *     POST   /studio/api/cloud               → crear un código para un proyecto          {name}
 *     GET    /studio/api/cloud/CODE          → proyecto (?meta=1 solo versión y fecha)
 *     PUT    /studio/api/cloud/CODE          → guardar una versión nueva                  {base, force, project}
 *     DELETE /studio/api/cloud/CODE          → borrar de la nube
 *   Archivos del proyecto (vídeos, audios e imágenes propios; los de YouTube van como enlace):
 *     GET    /studio/api/blob/ID             → ¿está subido?
 *     PUT    /studio/api/blob/ID/N           → subir el trozo N (cabecera X-Code)
 *     POST   /studio/api/blob/ID/done        → terminar                                   {size, parts, mime, code}
 *     GET    /studio/api/blob/ID/N           → descargar el trozo N
 *   YouTube (solo datos públicos; la búsqueda es la del Web Player: /web-player/api?a=ytm&op=search):
 *     GET    /studio/api/yt/info?id=…   → título, canal y duración (oEmbed; con YT_API_KEY también la duración exacta)
 *   Errores (solo si el usuario lo acepta):
 *     POST   /studio/api/telemetry
 *     GET    /studio/api/telemetry?token=…   → lectura para arreglarlos (token de administración)
 *
 *   GET    /studio/api/cfg             → límites y clave pública de Turnstile para la app
 *
 * Protección del almacenamiento (la base de D1 gratis tiene 500 MB y la comparte el Web Player):
 *   - Tope total de la nube (STUDIO_TOTAL_MB, 350): si se llena se borra lo caducado y, si sigue llena, no se aceptan
 *     archivos nuevos (el proyecto y los enlaces de YouTube siguen sincronizándose). Nunca se borra lo de otros.
 *   - Por archivo STUDIO_FILE_MB (100), por proyecto STUDIO_PROJECT_MB (200), por IP al día STUDIO_IP_DAILY_MB (250),
 *     en total al día STUDIO_DAILY_MB (800); 10 proyectos nuevos al día por IP y Turnstile al crear (si hay claves).
 *   - Los archivos caducan a los 14 días sin uso (STUDIO_BLOB_DAYS), los proyectos a los 30, las subidas a medias a las 6 h.
 *   - Si existe el enlace D1 «STUDIO_DB» (una base solo para Studio) se usa esa y el Web Player queda totalmente aparte.
 * Variables opcionales: las de arriba, STUDIO_TEL_DAILY (200), STUDIO_ADMIN_SHA, TURNSTILE_SITEKEY/SECRET/HOSTNAMES.
 */

const ALPHA = '23456789ABCDEFGHJKMNPQRSTUVWXYZ';
const CODE_RE = /^[2-9A-HJKMNP-Z]{6}$/;
const MID_RE = /^m[a-z0-9]{6,20}$/;
const PART = 1900000;                       // D1 admite filas de hasta 2 MB
const DAY = 86400000, KEEP = 30 * DAY;
const MAX_JSON = 1500000;
// Huella del token para leer los errores (el token no está en el código)
const ADMIN_SHA = 'c70cb89d2f9b7d4811d43181828a2be31eba1688e4455018a4ebcd2b72fdc6cc';

const json = (data, status = 200, extra = {}) => new Response(JSON.stringify(data), {
  status, headers: {'Content-Type': 'application/json; charset=utf-8', 'Cache-Control': 'no-store', 'X-Robots-Tag': 'noindex', ...extra},
});
const num = (v, d) => { const n = Number(v); return Number.isFinite(n) && n > 0 ? n : d; };
const MB = 1048576, PARTIAL = 6 * 3600000;
const lim = env => ({
  file: num(env.STUDIO_FILE_MB, 100) * MB, project: num(env.STUDIO_PROJECT_MB, 200) * MB, total: num(env.STUDIO_TOTAL_MB, env.STUDIO_DB ? 460 : 350) * MB,
  ipDay: num(env.STUDIO_IP_DAILY_MB, 250) * MB, day: num(env.STUDIO_DAILY_MB, 800) * MB, blobKeep: num(env.STUDIO_BLOB_DAYS, 14) * DAY,
});
function tsCfg(env) {
  const sitekey = String(env.TURNSTILE_SITEKEY || '').trim(), secret = String(env.TURNSTILE_SECRET || '').trim();
  return sitekey && secret ? {sitekey, secret, hosts: String(env.TURNSTILE_HOSTNAMES || '').split(',').map(h => h.trim()).filter(Boolean)} : null;
}
async function tsOk(req, env, token) {
  const cfg = tsCfg(env); if (!cfg) return true;
  token = String(token || ''); if (!token || token.length > 2048) return false;
  const hosts = new Set(cfg.hosts.length ? cfg.hosts : [new URL(req.url).hostname]);
  try {
    const r = await fetch('https://challenges.cloudflare.com/turnstile/v0/siteverify', {method: 'POST', headers: {'Content-Type': 'application/x-www-form-urlencoded'}, signal: AbortSignal.timeout(10000),
      body: new URLSearchParams({secret: cfg.secret, response: token, remoteip: req.headers.get('CF-Connecting-IP') || ''})});
    const j = r.ok ? await r.json() : null;
    if (j && j.success === true && j.action === 'studio' && hosts.has(j.hostname)) return true;
    tsOk.why = j ? (j['error-codes'] || []).concat(j.success ? ['action:' + j.action, 'host:' + j.hostname] : []).join(',') : 'http_' + r.status;
    return false;
  } catch (e) { tsOk.why = 'fetch'; return false; }
}
const today = () => new Date().toISOString().slice(0, 10);
const s = (v, n) => String(v ?? '').slice(0, n);

async function sha(text, n = 32) {
  const h = await crypto.subtle.digest('SHA-256', new TextEncoder().encode(text));
  return [...new Uint8Array(h)].slice(0, n).map(b => b.toString(16).padStart(2, '0')).join('');
}
function newCode() { return [...crypto.getRandomValues(new Uint8Array(6))].map(x => ALPHA[x % ALPHA.length]).join(''); }
function sameOrigin(req) { const o = req.headers.get('Origin'); return !o || o === new URL(req.url).origin; }
const ipOf = req => req.headers.get('CF-Connecting-IP') || 'x';

let ready = false;
async function init(db) {
  if (ready) return;
  await db.exec([
    'CREATE TABLE IF NOT EXISTS studio_proj (code TEXT PRIMARY KEY, ver INTEGER, name TEXT, data TEXT, size INTEGER, created INTEGER, updated INTEGER, expires INTEGER)',
    'CREATE TABLE IF NOT EXISTS studio_bmeta (mid TEXT PRIMARY KEY, code TEXT, size INTEGER, parts INTEGER, mime TEXT, complete INTEGER, created INTEGER, expires INTEGER)',
    'CREATE TABLE IF NOT EXISTS studio_blob (mid TEXT, part INTEGER, data BLOB, PRIMARY KEY (mid, part))',
    'CREATE TABLE IF NOT EXISTS studio_tel (fp TEXT PRIMARY KEY, day TEXT, count INTEGER, first INTEGER, last INTEGER, data TEXT)',
    'CREATE TABLE IF NOT EXISTS studio_rate (k TEXT PRIMARY KEY, n INTEGER, t INTEGER)',
  ].join('\n'));
  // columna añadida en la 1.4.1: en qué dispositivo se hizo el último cambio
  try { await db.exec('ALTER TABLE studio_proj ADD COLUMN lastby TEXT'); } catch {}
  ready = true;
}

/** Contador con ventana: devuelve true si se pasa del límite */
async function limited(db, key, max, windowMs, add = 1) {
  const now = Date.now();
  const row = await db.prepare('SELECT n, t FROM studio_rate WHERE k = ?').bind(key).first();
  const live = row && now - row.t < windowMs;
  const n = (live ? row.n : 0) + add;
  if (n > max) return true;
  if (live) await db.prepare('UPDATE studio_rate SET n = ? WHERE k = ?').bind(n, key).run();
  else await db.prepare('INSERT OR REPLACE INTO studio_rate (k, n, t) VALUES (?, ?, ?)').bind(key, n, now).run();
  return false;
}

async function cleanup(db) {
  const now = Date.now();
  await db.batch([
    db.prepare('DELETE FROM studio_bmeta WHERE complete = 0 AND created < ?').bind(now - PARTIAL),
    db.prepare('DELETE FROM studio_blob WHERE mid IN (SELECT mid FROM studio_bmeta WHERE expires < ?)').bind(now),
    db.prepare('DELETE FROM studio_bmeta WHERE expires < ?').bind(now),
    db.prepare('DELETE FROM studio_proj WHERE expires < ?').bind(now),
    db.prepare('DELETE FROM studio_tel WHERE last < ?').bind(now - KEEP),
    db.prepare('DELETE FROM studio_rate WHERE t < ?').bind(now - 2 * DAY),
    db.prepare('DELETE FROM studio_bmeta WHERE code NOT IN (SELECT code FROM studio_proj)'),
    db.prepare('DELETE FROM studio_blob WHERE mid NOT IN (SELECT mid FROM studio_bmeta)'),
  ]);
}

/* ---------------- nube ---------------- */
async function usage(db, code = '') {
  const b = await db.prepare('SELECT COALESCE(SUM(size), 0) AS t, COALESCE(SUM(CASE WHEN code = ? THEN size ELSE 0 END), 0) AS p, COUNT(*) AS n FROM studio_bmeta').bind(code).first();
  const j = await db.prepare('SELECT COALESCE(SUM(size), 0) AS t, COUNT(*) AS n FROM studio_proj').first();
  return {total: b.t + j.t, project: b.p, files: b.n, projects: j.n};
}

async function cloudCreate(req, db, env) {
  if (!sameOrigin(req)) return json({error: 'forbidden'}, 403);
  let body = {}; try { body = JSON.parse(await req.text() || '{}'); } catch {}
  tsOk.why = '';
  if (!(await tsOk(req, env, body.ts))) return json({error: 'captcha', why: tsOk.why || (body.ts ? 'invalid' : 'missing')}, 403);
  if (await limited(db, 'create:' + await sha(ipOf(req), 8), 10, DAY)) return json({error: 'rate_limited'}, 429);
  for (let i = 0; i < 8; i++) {
    const code = newCode(); const now = Date.now();
    const r = await db.prepare('INSERT OR IGNORE INTO studio_proj (code, ver, name, data, size, created, updated, expires) VALUES (?, 0, ?, NULL, 0, ?, ?, ?)')
      .bind(code, s(body.name, 80), now, now, now + KEEP).run();
    if (r.meta.changes) return json({code, ver: 0});
  }
  return json({error: 'server_error'}, 500);
}

async function cloudGet(req, db, env, code) {
  // freno a quien prueba códigos al azar
  const ipk = 'look:' + await sha(ipOf(req), 8);
  const row = await db.prepare(new URL(req.url).searchParams.get('meta') ? 'SELECT ver, name, updated, expires, size, lastby FROM studio_proj WHERE code = ?' : 'SELECT ver, name, updated, expires, size, lastby, data FROM studio_proj WHERE code = ?').bind(code).first();
  if (!row || row.expires < Date.now()) {
    if (await limited(db, ipk, 40, 600000)) return json({error: 'rate_limited'}, 429);
    return json({error: 'not_found'}, 404);
  }
  const out = {code, ver: row.ver, name: row.name, updated: row.updated, expires: row.expires, size: row.size, by: row.lastby || ''};
  if (row.data != null) {
    out.project = JSON.parse(row.data);
    // abrirlo cuenta como usarlo: se alarga la vida del proyecto y de sus archivos
    const now = Date.now();
    await db.batch([
      db.prepare('UPDATE studio_proj SET expires = ? WHERE code = ?').bind(now + KEEP, code),
      db.prepare('UPDATE studio_bmeta SET expires = ? WHERE code = ? AND complete = 1').bind(now + lim(env).blobKeep, code),
    ]);
  }
  return json(out);
}

async function cloudPut(req, db, env, code) {
  if (!sameOrigin(req)) return json({error: 'forbidden'}, 403);
  const text = await req.text();
  if (text.length > MAX_JSON) return json({error: 'too_big'}, 413);
  let body; try { body = JSON.parse(text); } catch { return json({error: 'bad_request'}, 400); }
  if (!body.project || typeof body.project !== 'object') return json({error: 'bad_request'}, 400);
  const row = await db.prepare('SELECT ver, updated, lastby FROM studio_proj WHERE code = ?').bind(code).first();
  if (!row) return json({error: 'not_found'}, 404);
  if (await limited(db, 'put:' + code, 600, 3600000)) return json({error: 'rate_limited'}, 429);
  if (!body.force && Number(body.base) !== row.ver) return json({error: 'conflict', ver: row.ver, updated: row.updated, by: row.lastby || ''}, 409);
  const now = Date.now(); const ver = row.ver + 1;
  const data = JSON.stringify(body.project);
  const mids = Object.keys(body.project.media || {}).filter(m => MID_RE.test(m)).slice(0, 400);
  const r = await db.prepare('UPDATE studio_proj SET ver = ?, name = ?, data = ?, size = ?, updated = ?, expires = ?, lastby = ? WHERE code = ? AND ver = ?')
    .bind(ver, s(body.project.name, 80), data, data.length, now, now + KEEP, s(body.project.lastBy, 40), code, row.ver).run();
  if (!r.meta.changes) return json({error: 'conflict', ver: row.ver + 1}, 409);
  // solo los archivos de ESTE proyecto que ya terminaron de subirse
  if (mids.length) await db.prepare(`UPDATE studio_bmeta SET expires = ? WHERE code = ? AND complete = 1 AND mid IN (${mids.map(() => '?').join(',')})`).bind(now + lim(env).blobKeep, code, ...mids).run();
  return json({ok: true, ver, updated: now});
}

async function cloudDelete(req, db, code) {
  if (!sameOrigin(req)) return json({error: 'forbidden'}, 403);
  await db.batch([
    db.prepare('DELETE FROM studio_blob WHERE mid IN (SELECT mid FROM studio_bmeta WHERE code = ?)').bind(code),
    db.prepare('DELETE FROM studio_bmeta WHERE code = ?').bind(code),
    db.prepare('DELETE FROM studio_proj WHERE code = ?').bind(code),
  ]);
  return json({ok: true});
}

/* ---------------- archivos ---------------- */
async function blobInfo(db, mid) {
  const m = await db.prepare('SELECT size, parts, mime, complete FROM studio_bmeta WHERE mid = ? AND expires > ?').bind(mid, Date.now()).first();
  if (!m) return json({error: 'not_found'}, 404);
  return json({mid, size: m.size, parts: m.parts, mime: m.mime, complete: !!m.complete, chunk: PART});
}

async function blobPut(req, db, env, mid, n) {
  if (!sameOrigin(req)) return json({error: 'forbidden'}, 403);
  const code = (req.headers.get('X-Code') || '').toUpperCase();
  if (!CODE_RE.test(code)) return json({error: 'forbidden'}, 403);
  const p = await db.prepare('SELECT code FROM studio_proj WHERE code = ? AND expires > ?').bind(code, Date.now()).first();
  if (!p) return json({error: 'not_found'}, 404);
  const L = lim(env);
  const total = Number(req.headers.get('X-Size') || 0);
  if (!(total > 0) || !Number.isInteger(total)) return json({error: 'bad_request'}, 400);
  const parts = Math.ceil(total / PART);
  if (!(n >= 0 && n < parts)) return json({error: 'bad_request'}, 400);
  const meta = await db.prepare('SELECT code, size, complete FROM studio_bmeta WHERE mid = ?').bind(mid).first();
  const now = Date.now();
  if (meta) {
    // solo el proyecto que empezó la subida puede seguirla, y sin cambiar el tamaño
    if (meta.code !== code) return json({error: 'forbidden'}, 403);
    if (meta.complete) return json({ok: true, already: true});
    if (meta.size !== total) return json({error: 'bad_request'}, 400);
  } else {
    if (total > L.file) return json({error: 'too_big', max: L.file}, 413);
    let u = await usage(db, code);
    if (u.project + total > L.project) return json({error: 'project_full', max: L.project}, 413);
    if (u.total + total > L.total) {
      await cleanup(db); u = await usage(db, code);
      if (u.total + total > L.total) return json({error: 'storage_full'}, 507);
    }
    // el cupo se cobra entero al empezar: así no se puede ir subiendo trozos sueltos sin límite
    if (await limited(db, 'upip:' + today() + ':' + await sha(ipOf(req), 8), L.ipDay, DAY, total)) return json({error: 'ip_limit'}, 429);
    if (await limited(db, 'up:' + today(), L.day, DAY, total)) return json({error: 'daily_limit'}, 429);
    await db.prepare('INSERT INTO studio_bmeta (mid, code, size, parts, mime, complete, created, expires) VALUES (?, ?, ?, ?, ?, 0, ?, ?) ON CONFLICT(mid) DO NOTHING')
      .bind(mid, code, total, parts, '', now, now + PARTIAL).run();
  }
  const buf = await req.arrayBuffer();
  const expect = n === parts - 1 ? total - n * PART : PART;
  if (buf.byteLength !== expect) return json({error: 'bad_size', expect, got: buf.byteLength}, 400);
  await db.prepare('INSERT OR REPLACE INTO studio_blob (mid, part, data) VALUES (?, ?, ?)').bind(mid, n, buf).run();
  return json({ok: true});
}

async function blobDone(req, db, env, mid) {
  if (!sameOrigin(req)) return json({error: 'forbidden'}, 403);
  let body; try { body = JSON.parse(await req.text()); } catch { return json({error: 'bad_request'}, 400); }
  const m = await db.prepare('SELECT parts, code, complete FROM studio_bmeta WHERE mid = ?').bind(mid).first();
  if (!m) return json({error: 'not_found'}, 404);
  const code = (req.headers.get('X-Code') || body.code || '').toUpperCase();
  if (code !== m.code) return json({error: 'forbidden'}, 403);
  if (m.complete) return json({ok: true});
  const c = await db.prepare('SELECT COUNT(*) AS n FROM studio_blob WHERE mid = ?').bind(mid).first();
  if (c.n < m.parts) return json({error: 'incomplete', have: c.n, need: m.parts}, 400);
  await db.prepare('UPDATE studio_bmeta SET complete = 1, mime = ?, expires = ? WHERE mid = ?').bind(s(body.mime, 80), Date.now() + lim(env).blobKeep, mid).run();
  return json({ok: true});
}

async function blobGet(db, mid, n) {
  const r = await db.prepare('SELECT b.data AS data FROM studio_blob b JOIN studio_bmeta m ON m.mid = b.mid WHERE b.mid = ? AND b.part = ? AND m.complete = 1 AND m.expires > ?').bind(mid, n, Date.now()).first();
  if (!r) return json({error: 'not_found'}, 404);
  const data = r.data instanceof ArrayBuffer ? r.data : new Uint8Array(r.data).buffer;
  return new Response(data, {headers: {'Content-Type': 'application/octet-stream', 'Cache-Control': 'private, max-age=86400, immutable'}});
}

/* ---------------- YouTube (API oficial de datos + oEmbed) ---------------- */
function isoDur(d) { const m = /PT(?:(\d+)H)?(?:(\d+)M)?(?:(\d+)S)?/.exec(d || ''); return m ? (+m[1] || 0) * 3600 + (+m[2] || 0) * 60 + (+m[3] || 0) : 0; }

async function cached(req, ctx, ttl, make) {
  const cache = typeof caches !== 'undefined' ? caches.default : null;
  const key = new Request(new URL(req.url).toString(), {method: 'GET'});
  if (cache) { const hit = await cache.match(key).catch(() => null); if (hit) return hit; }
  const res = await make();
  if (cache && res.status === 200 && ctx?.waitUntil) {
    const copy = new Response(res.clone().body, res); copy.headers.set('Cache-Control', `public, max-age=${ttl}`);
    ctx.waitUntil(cache.put(key, copy).catch(() => {}));
  }
  return res;
}

async function ytInfo(req, env, ctx) {
  const id = new URL(req.url).searchParams.get('id') || '';
  if (!/^[A-Za-z0-9_-]{11}$/.test(id)) return json({error: 'bad_request'}, 400);
  return cached(req, ctx, 604800, async () => {
    const out = {id, title: '', channel: '', thumb: `https://i.ytimg.com/vi/${id}/mqdefault.jpg`, duration: 0, embeddable: true};
    const o = await fetch('https://www.youtube.com/oembed?format=json&url=' + encodeURIComponent('https://www.youtube.com/watch?v=' + id));
    if (o.status === 401 || o.status === 403) out.embeddable = false;
    else if (!o.ok) return json({error: 'not_found'}, 404);
    else { const j = await o.json(); out.title = j.title || ''; out.channel = j.author_name || ''; }
    if (env.YT_API_KEY) {
      const v = await fetch('https://www.googleapis.com/youtube/v3/videos?' + new URLSearchParams({part: 'contentDetails,status,snippet', id, key: env.YT_API_KEY}));
      if (v.ok) { const it = (await v.json()).items?.[0]; if (it) { out.duration = isoDur(it.contentDetails?.duration); out.embeddable = it.status?.embeddable !== false; out.title ||= it.snippet?.title || ''; out.channel ||= it.snippet?.channelTitle || ''; } }
    }
    return json(out, 200, {'Cache-Control': 'public, max-age=604800'});
  });
}

/* ---------------- errores ---------------- */
async function telPost(req, db, env) {
  if (!sameOrigin(req)) return json({error: 'forbidden'}, 403);
  const text = await req.text();
  if (text.length > 40000) return json({error: 'too_big'}, 413);
  let body; try { body = JSON.parse(text); } catch { return json({error: 'bad_request'}, 400); }
  if (!Array.isArray(body.errors)) return json({error: 'bad_request'}, 400);
  const e0 = body.env || {};
  const env1 = {app: s(e0.app, 20), ua: s(e0.ua, 300), lang: s(e0.lang, 20), platform: s(e0.platform, 40), mobile: !!e0.mobile, screen: s(e0.screen, 30),
    mem: Number(e0.mem) || null, cores: Number(e0.cores) || null, standalone: !!e0.standalone, features: typeof e0.features === 'object' ? e0.features : {}, country: req.cf?.country || ''};
  let stored = 0; const now = Date.now(); const day = today();
  for (const er of body.errors.slice(0, 10)) {
    const item = {kind: s(er.kind, 20), name: s(er.name, 60), msg: s(er.msg, 400), stack: s(er.stack, 2500), where: s(er.where, 80), at: s(er.at, 30),
      crumbs: Array.isArray(er.crumbs) ? er.crumbs.slice(-10).map(c => ({a: s(c?.a, 60), t: Number(c?.t) || 0})) : []};
    const fp = await sha(item.name + '|' + item.msg + '|' + (item.stack.split('\n')[1] || ''), 12);
    const cur = await db.prepare('SELECT count, data FROM studio_tel WHERE fp = ?').bind(fp).first();
    if (cur) {
      if (cur.count >= 500) continue;
      const d = JSON.parse(cur.data); if (d.samples.length < 4) d.samples.push({env: env1, crumbs: item.crumbs, where: item.where, at: item.at});
      await db.prepare('UPDATE studio_tel SET count = count + 1, last = ?, day = ?, data = ? WHERE fp = ?').bind(now, day, JSON.stringify(d), fp).run();
    } else {
      if (await limited(db, 'tel:' + day, num(env.STUDIO_TEL_DAILY, 200), DAY)) continue;
      const d = {...item, samples: [{env: env1, crumbs: item.crumbs, where: item.where, at: item.at}]};
      await db.prepare('INSERT INTO studio_tel (fp, day, count, first, last, data) VALUES (?, ?, 1, ?, ?, ?)').bind(fp, day, now, now, JSON.stringify(d)).run();
    }
    stored++;
  }
  return json({ok: true, stored}, 202);
}

async function telGet(req, db, env) {
  const tok = new URL(req.url).searchParams.get('token') || '';
  if (!tok || (await sha(tok)) !== (env.STUDIO_ADMIN_SHA || ADMIN_SHA)) {
    if (await limited(db, 'tok:' + await sha(ipOf(req), 8), 10, 3600000)) return json({error: 'rate_limited'}, 429);
    return json({error: 'forbidden'}, 403);
  }
  const since = Date.now() - num(new URL(req.url).searchParams.get('days'), 7) * DAY;
  const rows = await db.prepare('SELECT fp, count, first, last, data FROM studio_tel WHERE last > ? ORDER BY last DESC LIMIT 100').bind(since).all();
  const L = lim(env); const u = await usage(db);
  return json({storage: {usedMB: +(u.total / MB).toFixed(1), limitMB: L.total / MB, files: u.files, projects: u.projects}, errors: rows.results.map(r => ({fp: r.fp, count: r.count, first: new Date(r.first).toISOString(), last: new Date(r.last).toISOString(), ...JSON.parse(r.data)}))});
}

export async function onRequest(context) {
  const {request: req, env, params} = context;
  const path = Array.isArray(params.path) ? params.path : [params.path].filter(Boolean);
  const m = req.method;
  try {
    if (path[0] === 'yt') {
      if (path[1] === 'info' && m === 'GET') return ytInfo(req, env, context);
      return json({error: 'not_found'}, 404);
    }
    const db = env.STUDIO_DB || env.DB;
    if (path[0] === 'health') return json({ok: true, db: !!db, own: !!env.STUDIO_DB, ytKey: !!env.YT_API_KEY});
    if (path[0] === 'cfg') { const L = lim(env); return json({sitekey: tsCfg(env)?.sitekey || '', fileMB: L.file / MB, projectMB: L.project / MB, blobDays: L.blobKeep / DAY, keepDays: KEEP / DAY}, 200, {'Cache-Control': 'public, max-age=300'}); }
    if (!db) return json({error: 'not_configured'}, 503);
    await init(db);
    if (Math.random() < 0.02) context.waitUntil?.(cleanup(db).catch(() => {}));
    if (path[0] === 'telemetry') return m === 'POST' ? telPost(req, db, env) : m === 'GET' ? telGet(req, db, env) : json({error: 'not_found'}, 404);
    if (path[0] === 'cloud') {
      if (path.length === 1 && m === 'POST') return cloudCreate(req, db, env);
      const code = (path[1] || '').toUpperCase();
      if (!CODE_RE.test(code)) return json({error: 'not_found'}, 404);
      if (m === 'GET') return cloudGet(req, db, env, code);
      if (m === 'PUT') return cloudPut(req, db, env, code);
      if (m === 'DELETE') return cloudDelete(req, db, code);
    }
    if (path[0] === 'blob') {
      const mid = path[1] || '';
      if (!MID_RE.test(mid)) return json({error: 'bad_request'}, 400);
      if (path.length === 2 && m === 'GET') return blobInfo(db, mid);
      if (path[2] === 'done' && m === 'POST') return blobDone(req, db, env, mid);
      if (/^\d+$/.test(path[2] || '')) {
        const n = Number(path[2]);
        if (m === 'PUT') return blobPut(req, db, env, mid, n);
        if (m === 'GET') return blobGet(db, mid, n);
      }
    }
    return json({error: 'not_found'}, 404);
  } catch (e) {
    return json({error: 'server_error', message: String(e && e.message || e).slice(0, 200)}, 500);
  }
}
