/*
 * ZeroPlayer · mando por internet (https://zeroplayer.pages.dev/web-player/api)
 *
 * El móvil (la app) se conecta aquí y espera órdenes; el navegador (por ejemplo, el del Tesla) entra con el código
 * de 6 cifras que enseña el móvil. Solo se pasan mensajes de uno a otro: no se guarda música ni cuentas.
 * Base de datos: Cloudflare D1 "zeroplayer-relay" (binding DB, ver wrangler.toml).
 */

const PHONE_WAIT_IDLE = 25;   // s que el móvil espera órdenes si nadie mira
const PHONE_WAIT_VIEWER = 3;  // … si hay alguien mirando. Las órdenes llegan al momento igual (se mira cada 150 ms);
                              // esperar más es para gastar menos peticiones del plan de Cloudflare (2.20).
const PAIR_WAIT = 150;        // s que tiene el móvil para aceptar un navegador nuevo
const CALL_TIMEOUT = 15;      // s que el navegador espera la respuesta del móvil
const ONLINE = 35;            // s sin noticias del móvil para darlo por desconectado (espera como mucho 25 s)
const MAX_BODY = 262144;
const MAX_RESPONSE = 3145728;
const COOKIE = 'zp_t';

const now = () => Math.floor(Date.now() / 1000);
const sleep = ms => new Promise(r => setTimeout(r, ms));
const hex = n => [...crypto.getRandomValues(new Uint8Array(n))].map(b => b.toString(16).padStart(2, '0')).join('');
const isHex = (s, len) => typeof s === 'string' && s.length === len && /^[0-9a-f]+$/i.test(s);
async function sha256(s) { const d = await crypto.subtle.digest('SHA-256', new TextEncoder().encode(s)); return [...new Uint8Array(d)].map(b => b.toString(16).padStart(2, '0')).join(''); }

// Lo que contesta el móvil nunca se trata como una página: solo JSON, imágenes o texto, y sin poder ejecutar nada.
const SAFE = { 'X-Content-Type-Options': 'nosniff', 'Content-Security-Policy': "default-src 'none'; sandbox", 'X-Frame-Options': 'DENY', 'Referrer-Policy': 'no-referrer' };
const safeType = t => /^(application\/json|image\/(jpeg|png|webp)|text\/plain)(;\s*charset=utf-8)?$/i.test(String(t || '')) ? String(t) : 'application/json; charset=utf-8';

class Fail extends Error { constructor(status, why) { super(why); this.status = status; } }
const json = (data, status = 200, headers = {}) => new Response(JSON.stringify(data), {
  status, headers: { 'Content-Type': 'application/json; charset=utf-8', 'Cache-Control': 'no-store', 'X-Content-Type-Options': 'nosniff', 'Referrer-Policy': 'no-referrer', 'X-Frame-Options': 'DENY', ...headers },
});

async function readBody(req, max = MAX_BODY) {
  const t = await req.text();
  if (t.length > max) throw new Fail(413, 'too_big');
  try { const j = JSON.parse(t || '{}'); return j && typeof j === 'object' ? j : {}; } catch { return {}; }
}

async function salt(db) {
  let r = await db.prepare('SELECT v FROM meta WHERE k = ?').bind('salt').first();
  if (r) return r.v;
  await db.prepare('INSERT OR IGNORE INTO meta (k, v) VALUES (?, ?)').bind('salt', hex(32)).run();
  return (await db.prepare('SELECT v FROM meta WHERE k = ?').bind('salt').first()).v;
}
const codeHash = async (db, code) => (await sha256((await salt(db)) + ':' + code)).slice(0, 40);

/** Límite de intentos por dirección. */
async function limit(db, req, what, max, windowS) {
  let ip = req.headers.get('CF-Connecting-IP') || '';
  // IPv6: cada casa o móvil tiene millones de direcciones (un bloque /64); se cuentan juntas.
  if (ip.includes(':')) ip = ip.split(':').slice(0, 4).join(':') + '::/64';
  const k = what + ':' + (await sha256(ip + 'zp')).slice(0, 24) + ':' + Math.floor(now() / windowS);
  const r = await db.prepare('INSERT INTO rate (k, n, t) VALUES (?, 1, ?) ON CONFLICT(k) DO UPDATE SET n = n + 1 RETURNING n').bind(k, now()).first();
  if (r && r.n > max) throw new Fail(429, 'slow_down');
}

async function cleanup(db) {
  if (Math.random() > 0.02) return;
  const t = now();
  await db.batch([
    db.prepare('DELETE FROM reqs WHERE t < ?').bind(t - 120),
    db.prepare('DELETE FROM res WHERE t < ?').bind(t - 120),
    db.prepare('DELETE FROM art WHERE t < ?').bind(t - 86400),
    db.prepare('DELETE FROM rate WHERE t < ?').bind(t - 7200),
    db.prepare('DELETE FROM captcha WHERE t < ?').bind(t - 600),
    db.prepare('DELETE FROM pending WHERE t < ?').bind(t - 600),
    db.prepare('DELETE FROM tokens WHERE COALESCE(NULLIF(used, 0), created) < ?').bind(t - 90 * 86400),
    db.prepare('DELETE FROM tokens WHERE sid IN (SELECT sid FROM sessions WHERE seen < ?)').bind(t - 60 * 86400),
    db.prepare('DELETE FROM sessions WHERE seen < ?').bind(t - 60 * 86400),
  ]);
}

/** El móvil se identifica con su secreto; la sesión es su huella (el secreto no se guarda). */
async function phone(db, b, extra = '') {
  if (!isHex(b.secret, 64)) throw new Fail(400, 'secret');
  const sid = (await sha256(b.secret)).slice(0, 32);
  const s = await db.prepare('SELECT * FROM sessions WHERE sid = ?').bind(sid).first();
  if (!s) throw new Fail(404, 'register');
  return { sid, s };
}

/** Nombre corto del navegador y del sistema, para que el móvil sepa quién se ha conectado. */
function describeUa(ua) {
  const b = /Tesla/i.test(ua) ? 'Tesla' : /Edg\//.test(ua) ? 'Edge' : /OPR\//.test(ua) ? 'Opera' : /SamsungBrowser/.test(ua) ? 'Samsung Internet' : /Firefox\//.test(ua) ? 'Firefox' : /Chrome\//.test(ua) ? 'Chrome' : /Safari\//.test(ua) ? 'Safari' : 'Navegador';
  const o = /Tesla|QtCarBrowser/i.test(ua) ? 'coche' : /iPad/.test(ua) ? 'iPad' : /iPhone/.test(ua) ? 'iPhone' : /Android/.test(ua) ? 'Android' : /Windows/.test(ua) ? 'Windows' : /Mac OS X/.test(ua) ? 'Mac' : /CrOS/.test(ua) ? 'ChromeOS' : /Linux/.test(ua) ? 'Linux' : '';
  return (b + (o ? ' · ' + o : '')).slice(0, 60);
}

function cookieToken(req) {
  const m = (req.headers.get('Cookie') || '').match(/(?:^|;\s*)zp_t=([0-9a-f]{32})/);
  return m ? m[1] : '';
}

async function viewer(db, req, token) {
  const t = isHex(token, 32) ? token : cookieToken(req);
  if (!isHex(t, 32)) throw new Fail(401, 'pair');
  const r = await db.prepare('SELECT s.*, k.used AS tused FROM tokens k JOIN sessions s ON s.sid = k.sid WHERE k.token = ?').bind(t).first();
  if (!r) throw new Fail(401, 'pair');
  // Marca que hay alguien mirando (como mucho una vez cada 5 s, para escribir poco) y cuándo se usó este navegador.
  const w = [];
  if (now() - (r.viewer || 0) > 5) w.push(db.prepare('UPDATE sessions SET viewer = ? WHERE sid = ?').bind(now(), r.sid));
  if (now() - (r.tused || 0) > 3600) w.push(db.prepare('UPDATE tokens SET used = ? WHERE token = ?').bind(now(), t));
  if (w.length) await db.batch(w);
  return r;
}

const online = s => now() - (s.seen || 0) < ONLINE;
/** Conectado por consultas (y la conexión directa no dice que se fue después) o conectado directamente. */
const gone = (s, d) => !!(d && d.gone && d.gone / 1000 >= (s.seen || 0));
const onlineD = (s, d) => !!d?.phone || (online(s) && !gone(s, d));

// ------------------------------------------------------------ Conexión directa (2.21)
// Si la web tiene la variable SESSION (el «Durable Object» de cloudflare/relay-do), el móvil y los navegadores se
// conectan por WebSocket y todo pasa al momento sin tocar la base de datos. Sin ella, o con apps antiguas, todo sigue
// funcionando como antes (consultas cada pocos segundos).
const stub = (env, sid) => env.SESSION ? env.SESSION.get(env.SESSION.idFromName(sid)) : null;
async function doJson(env, sid, path, init) {
  const st = stub(env, sid); if (!st) return null;
  try { const r = await st.fetch('https://do' + path, init); return { status: r.status, j: await r.json().catch(() => ({})) }; } catch { return null; }
}
/** ¿Está el móvil conectado directamente? (y su último estado) */
async function doState(env, sid) { const r = await doJson(env, sid, '/state'); return r && r.status === 200 ? r.j : null; }
/** Pregunta al móvil por la conexión directa; null si no está conectado así (entonces se usa la base de datos). */
async function relayCall(db, env, s, path, body) {
  const r = await doJson(env, s.sid, '/call', { method: 'POST', body: JSON.stringify({ path, body }) });
  if (r && r.status === 504) throw new Fail(504, 'timeout');
  if (r && r.status === 200) return r.j;
  if (r && r.status === 503 && gone(s, r.j)) throw new Fail(503, 'offline'); // se desconectó: no esperar en balde
  return tunnel(db, s, path, body);
}

/** Pasa una petición del navegador al móvil y espera su respuesta. */
async function tunnel(db, s, path, body) {
  if (!online(s)) throw new Fail(503, 'offline');
  const id = hex(8);
  await db.prepare('INSERT INTO reqs (id, sid, path, body, t) VALUES (?, ?, ?, ?, ?)').bind(id, s.sid, path, body == null ? null : JSON.stringify(body), now()).run();
  const end = Date.now() + CALL_TIMEOUT * 1000;
  // Se mira a menudo al principio (la respuesta suele llegar en unas décimas) y luego algo menos.
  let wait = 25;
  while (Date.now() < end) {
    await sleep(wait); wait = Math.min(150, wait + 15);
    const r = await db.prepare('SELECT * FROM res WHERE id = ? AND (sid = ? OR sid IS NULL)').bind(id, s.sid).first();
    if (r) { await db.prepare('DELETE FROM res WHERE id = ?').bind(id).run(); return r; }
  }
  await db.prepare('DELETE FROM reqs WHERE id = ?').bind(id).run();
  throw new Fail(504, 'timeout');
}

function b64ToBytes(b64) { const s = atob(b64); const a = new Uint8Array(s.length); for (let i = 0; i < s.length; i++) a[i] = s.charCodeAt(i); return a; }

// ------------------------------------------------------------ Captcha propio (cifras deformadas en SVG, de un solo uso)
const GLYPHS = {
  0: [[[.2, 0], [.8, 0], [1, .2], [1, .8], [.8, 1], [.2, 1], [0, .8], [0, .2], [.2, 0]]],
  1: [[[.25, .2], [.6, 0], [.6, 1]], [[.25, 1], [.95, 1]]],
  2: [[[0, .2], [.2, 0], [.8, 0], [1, .2], [1, .4], [0, 1], [1, 1]]],
  3: [[[0, 0], [1, 0], [.45, .42], [.8, .48], [1, .7], [.8, 1], [.2, 1], [0, .85]]],
  4: [[[.7, 1], [.7, 0], [0, .7], [1, .7]]],
  5: [[[1, 0], [.1, 0], [0, .45], [.7, .4], [1, .6], [1, .8], [.8, 1], [0, 1]]],
  6: [[[.9, 0], [.3, .1], [0, .5], [0, .85], [.2, 1], [.8, 1], [1, .8], [1, .62], [.8, .45], [.2, .45], [0, .6]]],
  7: [[[0, 0], [1, 0], [.4, 1]], [[.3, .5], [.85, .5]]],
  8: [[[.5, .45], [.15, .35], [.15, .1], [.35, 0], [.65, 0], [.85, .1], [.85, .35], [.5, .45], [.1, .6], [0, .85], [.25, 1], [.75, 1], [1, .85], [.9, .6], [.5, .45]]],
  9: [[[1, .5], [.8, .58], [.2, .58], [0, .4], [0, .15], [.2, 0], [.8, 0], [1, .15], [1, .5], [.8, .9], [.3, 1]]],
};
function captchaSvg(text) {
  const rnd = (a, b) => a + Math.random() * (b - a);
  const W = 220, H = 80;
  let g = '';
  for (let i = 0; i < 5; i++) g += `<path d="M${rnd(0, W)} ${rnd(0, H)} Q ${rnd(0, W)} ${rnd(0, H)} ${rnd(0, W)} ${rnd(0, H)}" stroke="hsl(${rnd(0, 360) | 0},55%,60%)" stroke-width="${rnd(1, 1.8).toFixed(1)}" fill="none" opacity=".45"/>`;
  for (let i = 0; i < 40; i++) g += `<circle cx="${rnd(0, W).toFixed(0)}" cy="${rnd(0, H).toFixed(0)}" r="${rnd(.5, 2).toFixed(1)}" fill="#fff" opacity="${rnd(.2, .6).toFixed(2)}"/>`;
  // Cifras dibujadas a trazos (no como texto, para que un programa no las lea directamente del SVG).
  [...text].forEach((ch, i) => {
    // 2.19: menos giro y menos temblor, y cada cifra en su sitio: se leían mal cuando dos se montaban.
    const w = rnd(24, 29), h = rnd(38, 44), x0 = 26 + i * 46 + rnd(-3, 3), y0 = 19 + rnd(-4, 4);
    const cx = x0 + w / 2, cy = y0 + h / 2, r = rnd(-12, 12);
    const d = GLYPHS[ch].map(st => 'M' + st.map(([u, v]) => `${(x0 + u * w + rnd(-1.2, 1.2)).toFixed(1)} ${(y0 + v * h + rnd(-1.2, 1.2)).toFixed(1)}`).join(' L')).join(' ');
    g += `<path d="${d}" transform="rotate(${r.toFixed(0)} ${cx.toFixed(0)} ${cy.toFixed(0)})" stroke="hsl(${rnd(150, 200) | 0},85%,${rnd(72, 86) | 0}%)" stroke-width="${rnd(4, 5).toFixed(1)}" stroke-linecap="round" stroke-linejoin="round" fill="none"/>`;
  });
  for (let i = 0; i < 3; i++) g += `<line x1="0" y1="${rnd(10, H - 10)}" x2="${W}" y2="${rnd(10, H - 10)}" stroke="#fff" stroke-width="1.2" opacity=".3"/>`;
  return `<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 ${W} ${H}" width="${W}" height="${H}"><rect width="100%" height="100%" rx="14" fill="#16161a"/>${g}</svg>`;
}
async function checkCaptcha(db, id, answer) {
  if (!isHex(String(id || ''), 16)) return false;
  const r = await db.prepare('DELETE FROM captcha WHERE id = ? RETURNING h, t').bind(id).first();
  if (!r || now() - r.t > 600) return false;
  return r.h === await sha256((await salt(db)) + ':cap:' + String(answer || '').replace(/\D/g, ''));
}

// ------------------------------------------------------------ Cloudflare Turnstile («No soy un robot»)
// Se activa poniendo en Cloudflare Pages (Ajustes › Variables y secretos) TURNSTILE_SITEKEY y el secreto TURNSTILE_SECRET.
// TURNSTILE_HOSTNAMES (opcional): direcciones de la web separadas por comas; si no, la misma desde la que se llama.
function turnstile(env) {
  const sitekey = String(env.TURNSTILE_SITEKEY || '').trim(), secret = String(env.TURNSTILE_SECRET || '').trim();
  return sitekey && secret ? { sitekey, secret, hosts: String(env.TURNSTILE_HOSTNAMES || '').split(',').map(h => h.trim()).filter(Boolean) } : null;
}
async function checkTurnstile(ts, token, req, url) {
  if (typeof token !== 'string' || !token || token.length > 2048) return false;
  const hosts = new Set(ts.hosts.length ? ts.hosts : [url.hostname]);
  try {
    const r = await fetch('https://challenges.cloudflare.com/turnstile/v0/siteverify', {
      method: 'POST',
      headers: { 'Content-Type': 'application/x-www-form-urlencoded' },
      signal: AbortSignal.timeout(10000),
      body: new URLSearchParams({ secret: ts.secret, response: token, remoteip: req.headers.get('CF-Connecting-IP') || '' }),
    });
    if (!r.ok) return false;
    const j = await r.json();
    return j.success === true && j.action === 'pair' && hosts.has(j.hostname);
  } catch { return false; } // sin respuesta de Cloudflare: no se deja pasar
}

/** Solo desde nuestra propia página (o la app): otra web no puede usar la cookie para dar órdenes. */
function sameOrigin(req, url) {
  const o = req.headers.get('Origin');
  if (o && o !== url.origin) throw new Fail(403, 'origin');
}

/** Acceso para un navegador (un año, como cookie). */
async function newToken(db, s, ua) {
  const token = hex(16);
  await db.prepare('INSERT INTO tokens (token, sid, created, used, ua) VALUES (?, ?, ?, ?, ?)').bind(token, s.sid, now(), now(), ua).run();
  return json({ token, device: s.name || 'ZeroPlayer' }, 200, { 'Set-Cookie': `${COOKIE}=${token}; Path=/web-player; Max-Age=31536000; Secure; HttpOnly; SameSite=Lax` });
}

const actions = {
  // ------------------------------------------------------------ Móvil
  async register(db, req) {
    const b = await readBody(req);
    if (!isHex(b.secret, 64)) throw new Fail(400, 'secret');
    const sid = (await sha256(b.secret)).slice(0, 32);
    const name = String(b.name || '').slice(0, 60);
    let s = await db.prepare('SELECT sid FROM sessions WHERE sid = ?').bind(sid).first();
    if (s) {
      await db.prepare('UPDATE sessions SET seen = ?, name = ?, appr = ? WHERE sid = ?').bind(now(), name, b.approve === 1 ? 1 : 0, sid).run();
      // El código no se guarda tal cual: si el móvil no lo recuerda, se le da uno nuevo.
      if (/^\d{6}$/.test(String(b.code || '')) && (await db.prepare('SELECT 1 FROM sessions WHERE sid = ? AND code_h = ?').bind(sid, await codeHash(db, b.code)).first())) return json({ code: b.code });
    } else {
      await limit(db, req, 'register', 20, 3600);
    }
    for (let i = 0; i < 20; i++) {
      const code = String(crypto.getRandomValues(new Uint32Array(1))[0] % 1000000).padStart(6, '0');
      const h = await codeHash(db, code);
      if (await db.prepare('SELECT 1 FROM sessions WHERE code_h = ?').bind(h).first()) continue;
      if (s) await db.prepare('UPDATE sessions SET code_h = ? WHERE sid = ?').bind(h, sid).run();
      else await db.prepare('INSERT INTO sessions (sid, code_h, name, created, seen, appr) VALUES (?, ?, ?, ?, ?, ?)').bind(sid, h, name, now(), now(), b.approve === 1 ? 1 : 0).run();
      return json({ code });
    }
    throw new Fail(503, 'busy');
  },

  async unregister(db, req) {
    const { sid } = await phone(db, await readBody(req));
    await db.batch([db.prepare('DELETE FROM tokens WHERE sid = ?').bind(sid), db.prepare('DELETE FROM reqs WHERE sid = ?').bind(sid), db.prepare('DELETE FROM sessions WHERE sid = ?').bind(sid)]);
    return json({ ok: true });
  },

  /** El móvil manda su estado y espera órdenes. */
  async pull(db, req) {
    const b = await readBody(req);
    const { sid, s } = await phone(db, b);
    // 2.20 · Menos escrituras (el plan gratis de Cloudflare tiene 100 000 al día para todos): el estado solo se guarda
    // si ha cambiado algo más que la posición (la web la calcula sola) o cada 15 s, y «visto» cada 10 s.
    let state = b.state && typeof b.state === 'object' ? b.state : null;
    const same = (a, c) => { try { const x = JSON.parse(a || 'null'); if (!x || !c) return false; const k = o => JSON.stringify({ ...o, pos: 0, t: 0, srv: 0 }); return k(x) === k(c); } catch { return false; } };
    if (state && same(s.state, state) && now() - (s.state_at || 0) < 15) state = null;
    const appr = b.approve === 1 ? 1 : 0;
    if (state || now() - (s.seen || 0) >= 10 || s.wake || (s.appr || 0) !== appr) {
      const st = state ? JSON.stringify({ ...state, srv: Date.now() }) : null;
      await db.prepare('UPDATE sessions SET seen = ?, wake = 0, appr = ?' + (st ? ', state = ?, state_at = ?' : '') + ' WHERE sid = ?')
        .bind(...(st ? [now(), appr, st, now(), sid] : [now(), appr, sid])).run();
    }
    const watching = now() - (s.viewer || 0) < 20;
    const end = Date.now() + (watching ? PHONE_WAIT_VIEWER : PHONE_WAIT_IDLE) * 1000;
    let reqs = [];
    for (;;) {
      const r = await db.prepare('SELECT id, path, body, t FROM reqs WHERE sid = ?').bind(sid).all();
      if (r.results.length) {
        await db.batch(r.results.map(x => db.prepare('DELETE FROM reqs WHERE id = ?').bind(x.id)));
        reqs = r.results.filter(x => now() - x.t < CALL_TIMEOUT).map(x => ({ id: x.id, path: x.path, body: x.body == null ? null : JSON.parse(x.body) }));
        if (reqs.length) break;
      }
      if (Date.now() >= end) break;
      await sleep(watching ? 150 : 400);
      // Si aparece alguien mirando mientras se espera, se contesta antes para refrescar el estado.
      if (!watching) { const v = await db.prepare('SELECT viewer FROM sessions WHERE sid = ?').bind(sid).first(); if (v && now() - v.viewer < 3) break; }
    }
    const last = await db.prepare('SELECT MAX(created) AS c, COUNT(*) AS n FROM tokens WHERE sid = ?').bind(sid).first();
    return json({ reqs, viewer: watching, devices: last?.n || 0, lastPair: last?.c || 0 });
  },

  /** Respuestas del móvil a las peticiones del navegador. */
  async push(db, req) {
    const b = await readBody(req, MAX_RESPONSE);
    const { sid } = await phone(db, b);
    const rs = Array.isArray(b.responses) ? b.responses : [];
    // Cada respuesta queda ligada al móvil que la manda: otro móvil no puede contestar por él.
    const st = rs.filter(r => isHex(r.id, 16)).map(r => db.prepare('INSERT OR REPLACE INTO res (id, sid, status, type, body, b64, t) VALUES (?, ?, ?, ?, ?, ?, ?)')
      .bind(r.id, sid, Number(r.status) || 200, String(r.type || ''), r.body == null ? null : String(r.body), r.b64 == null ? null : String(r.b64), now()));
    if (st.length) await db.batch(st);
    return json({ ok: true });
  },

  /** Navegadores emparejados con este móvil (para verlos y quitarlos desde Ajustes). */
  async devices(db, req) {
    const { sid } = await phone(db, await readBody(req));
    const r = await db.prepare('SELECT substr(token, 1, 8) AS id, ua, created, used FROM tokens WHERE sid = ? ORDER BY created DESC').bind(sid).all();
    return json({ items: r.results });
  },

  async revoke(db, req) {
    const b = await readBody(req);
    const { sid } = await phone(db, b);
    const id = String(b.id || '');
    if (id === 'all') await db.prepare('DELETE FROM tokens WHERE sid = ?').bind(sid).run();
    else if (isHex(id, 8)) await db.prepare('DELETE FROM tokens WHERE sid = ? AND substr(token, 1, 8) = ?').bind(sid, id).run();
    return json({ ok: true });
  },

  /** El móvil (con la app cerrada) pregunta de vez en cuando si alguien ha pedido encenderlo desde la web. */
  async wakecheck(db, req) {
    const { s } = await phone(db, await readBody(req));
    return json({ wake: now() - (s.wake || 0) < 30 * 60 });
  },

  // ------------------------------------------------------------ Navegador
  /** Captcha nuevo para la pantalla de emparejar. */
  async captcha(db, req, url, env) {
    await limit(db, req, 'captcha', 60, 600);
    // Con Turnstile configurado (Cloudflare «No soy un robot») se usa ese; si no, el captcha propio de cifras.
    const ts = turnstile(env);
    if (ts) return json({ turnstile: ts.sitekey });
    const text = String(crypto.getRandomValues(new Uint32Array(1))[0] % 10000).padStart(4, '0');
    const id = hex(8);
    await db.prepare('INSERT INTO captcha (id, h, t) VALUES (?, ?, ?)').bind(id, await sha256((await salt(db)) + ':cap:' + text), now()).run();
    return json({ id, svg: captchaSvg(text) });
  },

  async pair(db, req, url, env) {
    await limit(db, req, 'pair', 12, 600);
    const b = await readBody(req);
    // 2.20 · Primero el captcha / «No soy un robot»: antes el freno general se sumaba sin resolverlo y cualquiera
    // podía cerrar el emparejamiento a todo el mundo con 61 peticiones vacías.
    const ts = turnstile(env);
    if (ts ? !(await checkTurnstile(ts, b.ts, req, url)) : !(await checkCaptcha(db, b.cid, b.cans))) throw new Fail(403, 'captcha');
    const code = String(b.code || '').replace(/\D/g, '');
    if (code.length !== 6) throw new Fail(400, 'code');
    const hour = 'pairall:' + Math.floor(now() / 3600);
    const g = await db.prepare('SELECT n FROM rate WHERE k = ?').bind(hour).first();
    if (g && g.n > 60) throw new Fail(429, 'slow_down');
    const s = await db.prepare('SELECT sid, name, seen, appr FROM sessions WHERE code_h = ?').bind(await codeHash(db, code)).first();
    // Solo se puede emparejar con un móvil que tiene el mando por internet encendido AHORA (si no, el código de un móvil
    // apagado se podría ir adivinando con tiempo). Mismo error en los dos casos: no se sabe si el código existe.
    if (!s || !onlineD(s, env.SESSION ? await doState(env, s.sid) : null)) {
      // Freno general (si alguien prueba códigos desde muchas direcciones): cuentan solo los códigos que fallan.
      await db.prepare('INSERT INTO rate (k, n, t) VALUES (?, 1, ?) ON CONFLICT(k) DO UPDATE SET n = n + 1').bind(hour, now()).run();
      throw new Fail(404, 'code');
    }
    const ua = describeUa(req.headers.get('User-Agent') || '');
    if (s.appr) {
      // El móvil tiene que aceptar este navegador: adivinar el código ya no sirve de nada.
      const pid = hex(16);
      await db.prepare('INSERT INTO pending (pid, sid, ua, t, ok) VALUES (?, ?, ?, ?, 0)').bind(pid, s.sid, ua, now()).run();
      // Al móvil le llega al momento si está conectado directamente; si no, en su próxima consulta.
      const n = await doJson(env, s.sid, '/notify', { method: 'POST', body: JSON.stringify({ path: '/zp/pair', body: { pid, ua } }) });
      if (!n || n.status !== 200) await db.prepare('INSERT INTO reqs (id, sid, path, body, t) VALUES (?, ?, ?, ?, ?)').bind(hex(8), s.sid, '/zp/pair', JSON.stringify({ pid, ua }), now()).run();
      return json({ pending: pid, device: s.name || 'ZeroPlayer', wait: PAIR_WAIT });
    }
    // Versiones antiguas de la app (no saben preguntar): como antes.
    return newToken(db, s, ua);
  },

  /** El navegador pregunta si el móvil ya le ha aceptado. */
  async pairstatus(db, req) {
    await limit(db, req, 'pairstatus', 300, 600);
    const b = await readBody(req);
    if (!isHex(b.pid, 32)) throw new Fail(400, 'pid');
    const p = await db.prepare('SELECT * FROM pending WHERE pid = ?').bind(b.pid).first();
    if (!p) throw new Fail(404, 'expired');
    if (p.ok === -1) { await db.prepare('DELETE FROM pending WHERE pid = ?').bind(b.pid).run(); throw new Fail(403, 'rejected'); }
    if (p.ok !== 1) {
      if (now() - p.t > PAIR_WAIT) { await db.prepare('DELETE FROM pending WHERE pid = ?').bind(b.pid).run(); throw new Fail(404, 'expired'); }
      return json({ wait: true });
    }
    await db.prepare('DELETE FROM pending WHERE pid = ?').bind(b.pid).run();
    const s = await db.prepare('SELECT sid, name FROM sessions WHERE sid = ?').bind(p.sid).first();
    if (!s) throw new Fail(404, 'expired');
    return newToken(db, s, p.ua || '');
  },

  /** El móvil acepta (o no) un navegador nuevo. */
  async approve(db, req) {
    const b = await readBody(req);
    const { sid } = await phone(db, b);
    if (!isHex(b.pid, 32)) throw new Fail(400, 'pid');
    await db.prepare('UPDATE pending SET ok = ? WHERE pid = ? AND sid = ? AND ok = 0').bind(b.ok === true ? 1 : -1, b.pid, sid).run();
    return json({ ok: true });
  },

  async forget(db, req) {
    const b = await readBody(req);
    const t = isHex(b.t, 32) ? b.t : cookieToken(req);
    if (t) await db.prepare('DELETE FROM tokens WHERE token = ?').bind(t).run();
    return json({ ok: true }, 200, { 'Set-Cookie': `${COOKIE}=; Path=/web-player; Max-Age=0; Secure; HttpOnly; SameSite=Lax` });
  },

  /** Pedir que el móvil encienda el mando (lo mira cada pocos minutos aunque la app esté cerrada). */
  async wake(db, req) {
    const b = await readBody(req);
    const s = await viewer(db, req, b.t);
    await db.prepare('UPDATE sessions SET wake = ? WHERE sid = ?').bind(now(), s.sid).run();
    return json({ ok: true });
  },

  async call(db, req, url, env) {
    const b = await readBody(req);
    const s = await viewer(db, req, b.t);
    const path = String(b.path || '');
    if (!path.startsWith('/api/') || path.length > 2000) throw new Fail(400, 'path');
    // Móvil conectado directamente: el estado (si es reciente) sale del objeto, y lo demás se le pregunta por ahí.
    const d = env.SESSION && (path === '/api/check' || path === '/api/state') ? await doState(env, s.sid) : null;
    if (d?.phone && path === '/api/state' && d.state && d.state.ageMs < 5000) return json(d.state);
    if (path === '/api/check') return json({ ok: true, online: onlineD(s, d), ws: !!env.SESSION, seen: s.seen, device: s.name || 'ZeroPlayer', token: isHex(b.t, 32) ? undefined : cookieToken(req), waking: now() - (s.wake || 0) < 30 * 60 });
    // El estado sale de aquí (el móvil lo manda cada segundo mientras alguien mira).
    if (path === '/api/state' && !d?.phone) {
      if (!onlineD(s, d)) return json({ error: 'offline', seen: s.seen, device: s.name || 'ZeroPlayer', waking: now() - (s.wake || 0) < 30 * 60 }, 503);
      // Mientras el móvil se entera de que hay alguien mirando (hasta 3 s), vale el último estado.
      if (s.state && now() - s.state_at < 30) { const x = JSON.parse(s.state); x.age = now() - s.state_at; if (x.srv) x.ageMs = Date.now() - x.srv; return json(x); }
    }
    const r = await relayCall(db, env, s, path, b.body ?? null);
    // Una orden devuelve el estado ya cambiado: se guarda para que la siguiente consulta no enseñe el de antes.
    if (path === '/api/cmd' && r.status === 200 && r.body) { try { const st = JSON.parse(r.body); if (st && st.has !== undefined) await db.prepare('UPDATE sessions SET state = ?, state_at = ? WHERE sid = ?').bind(r.body, now(), s.sid).run(); } catch (e) {} }
    const headers = { 'Content-Type': safeType(r.type), 'Cache-Control': 'no-store', ...SAFE };
    return new Response(r.b64 != null ? b64ToBytes(r.b64) : (r.body ?? ''), { status: r.status || 200, headers });
  },

  /** Conexión directa (WebSocket) del móvil o de un navegador ya emparejado. */
  async ws(db, req, url, env) {
    if (!env.SESSION) throw new Fail(404, 'nows');
    if ((req.headers.get('Upgrade') || '').toLowerCase() !== 'websocket') throw new Fail(426, 'websocket');
    await limit(db, req, 'ws', 120, 600);
    const isPhone = url.searchParams.get('role') === 'phone';
    let sid, vid = '';
    if (isPhone) {
      ({ sid } = await phone(db, { secret: req.headers.get('X-ZP-Secret') || '' }));
      await db.prepare('UPDATE sessions SET seen = ?, appr = 1 WHERE sid = ?').bind(now(), sid).run();
    } else {
      sameOrigin(req, url);
      sid = (await viewer(db, req, url.searchParams.get('t') || '')).sid;
      vid = hex(8);
    }
    const h = new Headers();
    h.set('Upgrade', 'websocket');
    h.set('X-Role', isPhone ? 'phone' : 'viewer');
    h.set('X-Vid', vid);
    return stub(env, sid).fetch('https://do/ws', { headers: h });
  },

  /**
   * 2.26 · Salas: Jam (código de 6 letras), vincular un dispositivo (código de 6 cifras) y tus dispositivos vinculados
   * (clave secreta en la cabecera X-ZP-Room o en ?k=). No se guarda nada en la base de datos salvo el límite de intentos.
   */
  async room(db, req, url, env) {
    if (!env.SESSION) throw new Fail(404, 'nows');
    if ((req.headers.get('Upgrade') || '').toLowerCase() !== 'websocket') throw new Fail(426, 'websocket');
    sameOrigin(req, url);
    const q = url.searchParams;
    const kind = q.get('kind');
    const create = q.get('create') === '1';
    let key;
    if (kind === 'jam') {
      const c = String(q.get('code') || '').toUpperCase();
      if (!/^[A-HJ-NP-Z2-9]{6}$/.test(c)) throw new Fail(400, 'code');
      key = 'jam:' + c;
    } else if (kind === 'pair') {
      const c = String(q.get('code') || '');
      if (!/^\d{6}$/.test(c)) throw new Fail(400, 'code');
      key = 'pair:' + c;
    } else if (kind === 'link') {
      const k = req.headers.get('X-ZP-Room') || q.get('k') || '';
      if (!isHex(k, 64)) throw new Fail(400, 'key');
      key = 'link:' + (await sha256('zp-link:' + k)).slice(0, 40);
    } else throw new Fail(400, 'kind');
    // Entrar con un código que no es tuyo cuenta más (para que no se puedan probar códigos a ciegas).
    await limit(db, req, kind === 'link' || create ? 'room' : 'roomjoin', kind === 'link' || create ? 120 : 30, 600);
    // Cada dispositivo se identifica con una clave suya (pk) de la que sale su id: nadie puede hacerse pasar por otro
    // (ni por el anfitrión de un Jam) aunque vea su id.
    const pk = String(q.get('pk') || '');
    const peer = isHex(pk, 32) ? (await sha256('zp-peer:' + pk)).slice(0, 16) : hex(8);
    const h = new Headers();
    h.set('Upgrade', 'websocket');
    h.set('X-Kind', kind);
    h.set('X-Peer', peer);
    h.set('X-Name', String(q.get('name') || '').replace(/[\u0000-\u001f<>]/g, '').slice(0, 40));
    h.set('X-Dev', String(q.get('dev') || 'web'));
    h.set('X-Create', create ? '1' : '0');
    const r = await stub(env, 'room:' + key).fetch('https://do/room', { headers: h });
    if (r.status === 101) return r;
    throw new Fail(r.status === 409 ? 409 : r.status === 429 ? 429 : 404, r.status === 409 ? 'taken' : r.status === 429 ? 'full' : 'none');
  },

  /** Carátulas de las canciones del móvil (se guardan un día). */
  async art(db, req, url, env) {
    const s = await viewer(db, req, url.searchParams.get('t') || '');
    const p = url.searchParams.get('p') || '';
    if (!p.startsWith('/api/art') || p.length > 300) throw new Fail(400, 'path');
    const k = s.sid + ':' + (await sha256(p)).slice(0, 24);
    let row = await db.prepare('SELECT b64 FROM art WHERE k = ? AND t > ?').bind(k, now() - 86400).first();
    if (!row) {
      const r = await relayCall(db, env, s, p, null);
      if (r.status !== 200 || !r.b64) return new Response(null, { status: 404 });
      if (r.b64.length < 1500000) await db.prepare('INSERT OR REPLACE INTO art (k, b64, t) VALUES (?, ?, ?)').bind(k, r.b64, now()).run();
      row = { b64: r.b64 };
    }
    return new Response(b64ToBytes(row.b64), { headers: { 'Content-Type': 'image/jpeg', 'Cache-Control': 'private, max-age=86400', ...SAFE } });
  },
};

/**
 * 2.24 · Título y artista de un vídeo de YouTube (para los enlaces pegados en el web player): se pregunta al oEmbed
 * oficial de YouTube y se guarda en la caché de Cloudflare una semana. No toca la base de datos.
 */
async function oembed(request, url) {
  const id = url.searchParams.get('id') || '';
  if (!/^[\w-]{11}$/.test(id)) return json({ error: 'id' }, 400);
  // Solo desde la propia página (los navegadores mandan Sec-Fetch-Site).
  const site = request.headers.get('Sec-Fetch-Site');
  if (site && site !== 'same-origin') return json({ error: 'origin' }, 403);
  const cache = caches.default;
  const key = new Request(`https://zp-oembed.invalid/${id}`);
  const hit = await cache.match(key);
  if (hit) return hit;
  let out = { t: '', a: '' };
  try {
    const r = await fetch(`https://www.youtube.com/oembed?format=json&url=${encodeURIComponent('https://www.youtube.com/watch?v=' + id)}`, { cf: { cacheTtl: 604800 } });
    if (r.ok) {
      const j = await r.json();
      out = { t: String(j.title || '').slice(0, 300), a: String(j.author_name || '').replace(/\s+-\s+Topic$/, '').slice(0, 200) };
    } else if (r.status === 401 || r.status === 403 || r.status === 404) out.blocked = true;
  } catch {}
  const res = new Response(JSON.stringify(out), { headers: { 'Content-Type': 'application/json', 'Cache-Control': 'public, max-age=604800' } });
  if (out.t || out.blocked) await cache.put(key, res.clone());
  return res;
}

export async function onRequest({ request, env }) {
  const url = new URL(request.url);
  const a = url.searchParams.get('a') || '';
  if (a === 'oembed' && request.method === 'GET') return oembed(request, url);
  if (a === 'ytm' && request.method === 'GET') {
    try { return await ytm(request, url); }
    catch (e) { console.warn(JSON.stringify({ a: 'ytm', err: String(e?.message || e).slice(0, 200) })); return json({ error: 'ytm' }, 502); }
  }
  const fn = Object.prototype.hasOwnProperty.call(actions, a) ? actions[a] : null;
  if (!fn) return json({ error: 'unknown' }, 404);
  if (!env.DB) return json({ error: 'no_db' }, 500);
  if (a !== 'art' && a !== 'ws' && a !== 'room' && request.method !== 'POST') return json({ error: 'method' }, 405);
  try {
    if (['pair', 'pairstatus', 'forget', 'wake', 'call', 'art', 'captcha'].includes(a)) sameOrigin(request, url);
    const res = await fn(env.DB, request, url, env);
    if (res.status === 101) return res;
    try { await cleanup(env.DB); } catch {}
    return res;
  } catch (e) {
    // Registro (Cloudflare › Workers & Pages › zeroplayer › registros): acción, código y motivo; nunca IPs ni tokens.
    if (e instanceof Fail) {
      if (e.status >= 429) console.warn(JSON.stringify({ a, status: e.status, why: e.message, colo: request.cf?.colo }));
      return json({ error: e.message }, e.status);
    }
    console.error(JSON.stringify({ a, status: 500, err: String(e?.stack || e).slice(0, 800), colo: request.cf?.colo }));
    return json({ error: 'server' }, 500);
  }
}

/* =====================================================================================================================
 * 2.27.2 · YouTube Music sin móvil (modo «Usar sin móvil» del web player): búsqueda, sugerencias, inicio, álbumes,
 * listas, artistas y radio, pidiéndolo a la API pública de la web de YouTube Music (la misma que usa su página, sin
 * cuenta ni claves). Es lo que hace la app en el móvil (features/YtMusic.kt), pasado a JavaScript. Las respuestas se
 * guardan un rato en la caché de Cloudflare; no se guarda nada en la base de datos.
 * ===================================================================================================================== */
const YTM_BASE = 'https://music.youtube.com/youtubei/v1/';
const YTM_ORIGIN = 'https://music.youtube.com';
const YTM_VERSION = '1.20251110.01.00';
const YTM_UA = 'Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36';
let ytmVisitor = null;

async function ytmPost(endpoint, body, hl, gl) {
  const client = { clientName: 'WEB_REMIX', clientVersion: YTM_VERSION, hl, gl };
  if (ytmVisitor) client.visitorData = ytmVisitor;
  const headers = {
    'Content-Type': 'application/json', 'User-Agent': YTM_UA, Origin: YTM_ORIGIN, Referer: YTM_ORIGIN + '/',
    'X-YouTube-Client-Name': '67', 'X-YouTube-Client-Version': YTM_VERSION,
  };
  if (ytmVisitor) headers['X-Goog-Visitor-Id'] = ytmVisitor;
  const r = await fetch(YTM_BASE + endpoint + '?prettyPrint=false', { method: 'POST', headers, body: JSON.stringify({ ...body, context: { client } }) });
  if (!r.ok) throw new Fail(502, 'ytm' + r.status);
  const o = await r.json();
  const v = o?.responseContext?.visitorData; if (v) ytmVisitor = v;
  return o;
}

function ytFind(o, key, out = []) {
  if (Array.isArray(o)) { for (const x of o) ytFind(x, key, out); }
  else if (o && typeof o === 'object') for (const k of Object.keys(o)) { const v = o[k]; if (k === key && v && typeof v === 'object' && !Array.isArray(v)) out.push(v); ytFind(v, key, out); }
  return out;
}
const ytRuns = o => (o && Array.isArray(o.runs)) ? o.runs : null;
const ytText = o => { const r = ytRuns(o); return r ? r.map(x => x.text || '').join('') : (o?.simpleText || ''); };
const ytPageType = run => run?.navigationEndpoint?.browseEndpoint?.browseEndpointContextSupportedConfigs?.browseEndpointContextMusicConfig?.pageType || null;
function ytThumb(o) {
  if (!o) return null;
  const urls = [];
  (function scan(x) {
    if (Array.isArray(x)) x.forEach(scan);
    else if (x && typeof x === 'object') { if (Array.isArray(x.thumbnails)) x.thumbnails.forEach(t => urls.push([t.width || 0, t.url || ''])); for (const k of Object.keys(x)) if (k !== 'thumbnails') scan(x[k]); }
  })(o);
  urls.sort((a, b) => b[0] - a[0]);
  let u = urls[0]?.[1]; if (!u) return null;
  if (u.startsWith('//')) u = 'https:' + u;
  if (/googleusercontent\.com|ggpht\.com/.test(u)) u = u.replace(/=w\d+-h\d+[^&]*$/, '=w544-h544-l90-rj').replace(/=s\d+[^&]*$/, '=s544');
  return u;
}
const YT_LABELS = new Set(['canción', 'song', 'vídeo', 'video', 'álbum', 'album', 'sencillo', 'single', 'ep', 'lista', 'playlist', 'artista', 'artist', 'episodio', 'episode', 'pódcast', 'podcast', 'perfil', 'profile', 'música', 'music', 'titre', 'chanson', 'vidéo', 'artiste', 'liste de lecture', 'épisode', 'profil', 'titel', 'lied', 'künstler', 'künstlerin', 'folge', 'brano', 'canzone', 'profilo', 'faixa', 'emisora', 'station']);
const YT_JOIN = new Set([',', '&', 'y', 'and', 'e', 'et', 'und', 'x', 'con', 'with', 'feat.', 'ft.', '·']);
const YT_STAT = ['visualiza', 'view', 'reproduc', 'play', 'vue', 'aufruf', 'wiedergab', 'visualizza', 'riproduz', 'suscript', 'subscri', 'abonn', 'iscritt', 'inscrit', 'oyente', 'listener', 'usuario', 'user', 'utilisateur', 'nutzer', 'utent', 'ouvinte', 'auditeur', 'hörer', 'ascoltator'];
const ytClean = s => s.trim().replace(/ [-–] Topic$/, '').trim();
const ytIsStat = t => {
  const s = t.trim().toLowerCase();
  // Años, «1,2 M de visualizaciones» y fechas («23 nov», «hace 2 días», «2 days ago») no son artistas.
  return /^(19|20)\d{2}$/.test(s) || (/^\d/.test(s) && YT_STAT.some(w => s.includes(w))) || /^\d{1,2}\s+\p{L}{3,}\.?(\s+\d{4})?$/u.test(s) || /^(hace|il y a|vor|há)\s|\b(ago|fa)$/.test(s);
};
const ytDur = s => /^\d{1,2}(:\d{2}){1,2}$/.test(s.trim()) ? s.trim().split(':').reduce((a, p) => a * 60 + (+p || 0), 0) : null;
const ytVideoType = o => ytFind(o, 'watchEndpointMusicConfig')[0]?.musicVideoType || null;

function ytSplitMeta(all) {
  const segs = [[]];
  for (const r of all) { const t = r.text || ''; if (t.trim() === '•' || (t.trim() === '·' && !ytPageType(r) && t.length <= 3)) segs.push([]); else segs[segs.length - 1].push(r); }
  let album = '', dur = 0, artistSeg = null;
  for (const seg of segs) {
    if (!seg.length) continue;
    const joined = seg.map(r => r.text || '').join('').trim();
    const types = seg.map(ytPageType).filter(Boolean);
    if (types.includes('MUSIC_PAGE_TYPE_ALBUM')) album = (seg.find(r => ytPageType(r) === 'MUSIC_PAGE_TYPE_ALBUM').text || '').trim();
    else if (ytDur(joined) != null) dur = ytDur(joined);
    else if (types.some(t => t === 'MUSIC_PAGE_TYPE_ARTIST' || t === 'MUSIC_PAGE_TYPE_USER_CHANNEL')) { if (!artistSeg || !artistSeg.some(ytPageType)) artistSeg = seg; }
    else if (!artistSeg && !YT_LABELS.has(joined.toLowerCase()) && !ytIsStat(joined)) artistSeg = seg;
  }
  const names = [];
  if (artistSeg && !artistSeg.some(ytPageType)) names.push(ytClean(artistSeg.map(r => r.text || '').join('')));
  else if (artistSeg) for (const r of artistSeg) {
    const t = r.text || '', ty = ytPageType(r);
    if (ty === 'MUSIC_PAGE_TYPE_ALBUM') continue;
    if (ty) { names.push(ytClean(t)); continue; }
    t.split(/\s*,\s*|\s+&\s+|\s+(?:y|and|e|et|und|x|con|with|feat\.|ft\.)\s+/).map(x => x.trim()).filter(x => x && !YT_JOIN.has(x.toLowerCase())).forEach(x => names.push(ytClean(x)));
  }
  return [[...new Set(names.filter(Boolean))].join(', '), album, dur];
}
const ytArtistIds = runs => [...new Set(runs.filter(r => ['MUSIC_PAGE_TYPE_ARTIST', 'MUSIC_PAGE_TYPE_USER_CHANNEL'].includes(ytPageType(r))).map(r => r.navigationEndpoint?.browseEndpoint?.browseId).filter(Boolean))];
const YT_JUNK = /\s*[(\[](?:[^)\]]*\b(?:official|oficial|offizielles|officiel|ufficiale|video|vídeo|vidéo|videoclip|clip|audio|lyrics?|letra|paroles|testo|visuali[sz]er|mv|m\/v|hd|hq|4k)\b[^)\]]*)[)\]]/gi;
function ytPolish(t, runs) {
  if (!t.v) return t;
  const channelOnly = !runs.some(r => ytPageType(r) === 'MUSIC_PAGE_TYPE_ARTIST');
  let title = t.t.replace(YT_JUNK, '').trim() || t.t, artists = t.a;
  const m = /^(.{1,80}?)\s+[-–—]\s+(.+)$/.exec(title);
  if (m) {
    const norm = s => s.toLowerCase().replace(/vevo$|official$|music$|records$/, '').replace(/[^\p{L}\p{N}]+/gu, '');
    const a = norm(artists), l = norm(m[1]);
    if (channelOnly || !a || (l && (a.includes(l) || l.includes(a)))) { artists = (channelOnly || !a || l.includes(a)) ? m[1].trim() : artists; title = m[2].trim(); }
  }
  artists = artists.replace(/VEVO$/, '').trim() || t.a;
  return { ...t, t: title, a: artists };
}
function ytCollection(be, title, subtitle, thumb) {
  const id = be?.browseId; if (!id) return null;
  const pt = be.browseEndpointContextSupportedConfigs?.browseEndpointContextMusicConfig?.pageType || '';
  let kind = { MUSIC_PAGE_TYPE_ALBUM: 'ALBUM', MUSIC_PAGE_TYPE_AUDIOBOOK: 'ALBUM', MUSIC_PAGE_TYPE_PLAYLIST: 'PLAYLIST', MUSIC_PAGE_TYPE_ARTIST: 'ARTIST', MUSIC_PAGE_TYPE_LIBRARY_ARTIST: 'ARTIST', MUSIC_PAGE_TYPE_USER_CHANNEL: 'ARTIST' }[pt]
    || (id.startsWith('VL') || id.startsWith('MPRE') ? 'PLAYLIST' : null);
  if (!kind) return null;
  return { id: kind === 'ARTIST' && id.startsWith('MPLA') ? id.slice(4) : id, title, subtitle, thumb, kind };
}
const ytTrack = (id, title, meta, thumb, vt, extra = {}) => {
  const [a, al, d] = ytSplitMeta(meta);
  const t = { id, t: title, a, al: al || extra.album || '', d: d || extra.d || 0, th: thumb || null, v: !!(vt && vt !== 'MUSIC_VIDEO_TYPE_ATV'), ids: ytArtistIds(meta) };
  return ytPolish(t, meta);
};
function ytListItem(r, fbThumb, fbAlbum) {
  const cols = (r.flexColumns || []).map(c => c?.musicResponsiveListItemFlexColumnRenderer?.text).filter(Boolean);
  if (!cols.length) return null;
  const title = ytText(cols[0]).trim();
  const meta = [];
  cols.slice(1).forEach(c => { meta.push({ text: ' • ' }); (ytRuns(c) || []).forEach(x => meta.push(x)); });
  (r.fixedColumns || []).forEach(f => { meta.push({ text: ' • ' }); (ytRuns(f?.musicResponsiveListItemFixedColumnRenderer?.text) || []).forEach(x => meta.push(x)); });
  const vid = r.playlistItemData?.videoId || ytFind(r.overlay, 'watchEndpoint')[0]?.videoId || ytRuns(cols[0])?.[0]?.navigationEndpoint?.watchEndpoint?.videoId;
  const thumb = ytThumb(r.thumbnail) || fbThumb;
  if (vid) return ytTrack(vid, title, meta, thumb, ytVideoType(r), { album: fbAlbum });
  const be = r.navigationEndpoint?.browseEndpoint; if (!be) return null;
  return ytCollection(be, title, meta.map(x => x.text || '').join('').split('•').map(s => s.trim()).filter(Boolean).join(' • '), thumb);
}
function ytTwoRow(r) {
  const title = ytText(r.title).trim();
  const sub = ytRuns(r.subtitle) || [];
  const thumb = ytThumb(r.thumbnailRenderer);
  const nav = r.navigationEndpoint || ytRuns(r.title)?.[0]?.navigationEndpoint;
  const vid = nav?.watchEndpoint?.videoId;
  if (vid) return ytTrack(vid, title, sub, thumb, ytVideoType(r));
  if (!nav?.browseEndpoint) return null;
  return ytCollection(nav.browseEndpoint, title, sub.map(x => x.text || '').join(''), thumb);
}
function ytPanel(r) {
  if (!r.videoId) return null;
  const by = ytRuns(r.longBylineText) || [];
  return ytTrack(r.videoId, ytText(r.title).trim(), by, ytThumb(r), ytVideoType(r), { d: ytDur(ytText(r.lengthText)) || 0 });
}
const isTrack = x => x && x.t !== undefined && x.kind === undefined;
function ytItems(o, fbThumb, fbAlbum) {
  return [
    ...ytFind(o, 'musicResponsiveListItemRenderer').map(r => ytListItem(r, fbThumb, fbAlbum)),
    ...ytFind(o, 'musicTwoRowItemRenderer').map(ytTwoRow),
  ].filter(Boolean);
}
const uniq = (l, k) => { const s = new Set(); return l.filter(x => !s.has(k(x)) && s.add(k(x))); };
const outTrack = t => ({ id: t.id, t: t.t, a: t.a, al: t.al, d: t.d, th: t.th, v: t.v });
function ytShelves(o, out = []) {
  if (Array.isArray(o)) { o.forEach(x => ytShelves(x, out)); return out; }
  if (!o || typeof o !== 'object') return out;
  for (const k of Object.keys(o)) {
    const v = o[k];
    if ((k === 'musicCarouselShelfRenderer' || k === 'gridRenderer' || k === 'musicShelfRenderer') && v && typeof v === 'object') {
      const title = (k === 'musicShelfRenderer' ? ytText(v.title) : ytText(ytFind(v.header, 'title')[0])).trim();
      const it = ytItems(v);
      const tracks = uniq(it.filter(isTrack), x => x.id).slice(0, 20).map(outTrack);
      const collections = uniq(it.filter(x => x.kind), x => x.id).slice(0, 20);
      // Botones de géneros y estados de ánimo.
      const buttons = ytFind(v, 'musicNavigationButtonRenderer').map(b => {
        const be = ytFind(b.clickCommand, 'browseEndpoint')[0] || ytFind(b, 'browseEndpoint')[0];
        return be?.browseId ? { id: be.browseId, p: be.params || '', title: ytText(b.buttonText).trim() } : null;
      }).filter(x => x && x.title).slice(0, 40);
      if (title && (tracks.length || collections.length || buttons.length)) out.push({ title, tracks, collections, buttons });
    } else ytShelves(v, out);
  }
  return out;
}
const ytNextToken = o => ytFind(o, 'continuationCommand').map(c => c.token).find(Boolean) || ytFind(o, 'nextContinuationData').map(c => c.continuation).find(Boolean) || null;

async function ytmRadio(id, hl, gl) {
  const o = await ytmPost('next', { videoId: id, playlistId: 'RDAMVM' + id, isAudioOnly: true }, hl, gl);
  return uniq(ytFind(o, 'playlistPanelVideoRenderer').map(ytPanel).filter(Boolean), x => x.id);
}
async function ytmPage(browseId, max, hl, gl) {
  const id = /^(VL|MPRE|FE|UC)/.test(browseId) ? browseId : 'VL' + browseId;
  let o = await ytmPost('browse', { browseId: id }, hl, gl);
  const header = ytFind(o, 'musicResponsiveHeaderRenderer')[0] || ytFind(o, 'musicDetailHeaderRenderer')[0] || ytFind(o, 'musicImmersiveHeaderRenderer')[0];
  const title = ytText(header?.title) || ytText(ytFind(o, 'title')[0]);
  const subtitle = [ytText(header?.straplineTextOne), ytText(header?.subtitle)].filter(Boolean).join(' · ');
  const thumb = ytThumb(header?.thumbnail);
  const isAlbum = id.startsWith('MPRE');
  let tracks = ytItems(o, isAlbum ? thumb : null, isAlbum ? title : '').filter(isTrack);
  let token = ytNextToken(o), pages = 0;
  while (token && tracks.length < max && pages < 6) {
    o = await ytmPost('browse', { continuation: token }, hl, gl);
    const more = ytItems(o, isAlbum ? thumb : null, isAlbum ? title : '').filter(isTrack);
    if (!more.length) break;
    tracks = tracks.concat(more); token = ytNextToken(o); pages++;
  }
  if (isAlbum) {
    const by = ytSplitMeta(ytRuns(header?.straplineTextOne) || [])[0] || ytSplitMeta(ytRuns(header?.subtitle) || [])[0];
    if (by) tracks = tracks.map(t => t.a ? t : { ...t, a: by });
  }
  return { title, subtitle, thumb, tracks: uniq(tracks, x => x.id) };
}
async function ytmArtist(browseId, hl, gl) {
  const o = await ytmPost('browse', { browseId }, hl, gl);
  const header = ytFind(o, 'musicImmersiveHeaderRenderer')[0] || ytFind(o, 'musicVisualHeaderRenderer')[0];
  const title = ytText(header?.title), thumb = ytThumb(header?.thumbnail);
  const all = ytItems(o);
  let tracks = uniq(all.filter(isTrack), x => x.id);
  const collections = uniq(all.filter(x => x.kind), x => x.id);
  // Su lista «Canciones» completa (el «Ver todo»), solo con las que son suyas (no otro artista con el mismo nombre).
  const list = ytFind(o, 'musicShelfRenderer').map(sh => [ytRuns(sh.title)?.[0]?.navigationEndpoint?.browseEndpoint?.browseId, sh.bottomEndpoint?.browseEndpoint?.browseId].find(x => x && x.startsWith('VL'))).find(Boolean);
  if (list) {
    try {
      const more = (await ytmPage(list, 300, hl, gl)).tracks;
      const merged = uniq(tracks.concat(more), x => x.id);
      const mine = merged.filter(t => !t.ids?.length || t.ids.includes(browseId));
      tracks = (mine.length >= 10 || mine.length * 10 >= merged.length * 3) ? mine : merged;
    } catch {}
  }
  return { title, thumb, tracks: tracks.map(outTrack), collections };
}

const ytmHits = new Map(); // límite sencillo por dirección (en cada servidor de Cloudflare)
async function ytm(request, url) {
  const site = request.headers.get('Sec-Fetch-Site');
  if (site && site !== 'same-origin') return json({ error: 'origin' }, 403);
  const op = url.searchParams.get('op') || '';
  if (!['search', 'suggest', 'page', 'radio', 'home', 'feed'].includes(op)) return json({ error: 'op' }, 400);
  const ip = request.headers.get('CF-Connecting-IP') || '';
  const m = Math.floor(Date.now() / 60000), hk = ip + '|' + m, n = (ytmHits.get(hk) || 0) + 1;
  ytmHits.set(hk, n); if (ytmHits.size > 5000) ytmHits.clear();
  if (n > 150) return json({ error: 'slow' }, 429);
  const hl = (url.searchParams.get('hl') || 'es').replace(/[^a-z]/gi, '').slice(0, 2).toLowerCase() || 'es';
  const gl = String(request.cf?.country || 'ES').replace(/[^A-Z]/g, '').slice(0, 2) || 'ES';
  const q = (url.searchParams.get('q') || '').slice(0, 200), id = (url.searchParams.get('id') || '').slice(0, 120);
  const cache = caches.default;
  const key = new Request(`https://zp-ytm.invalid/${op}?q=${encodeURIComponent(q)}&id=${encodeURIComponent(id)}&p=${encodeURIComponent(url.searchParams.get('p') || '')}&k=${url.searchParams.get('kind') || ''}&hl=${hl}&gl=${gl}`);
  const hit = await cache.match(key); if (hit) return hit;
  let out, ttl = 3600;
  if (op === 'search') {
    if (!q.trim()) return json({ tracks: [], collections: [] });
    const o = await ytmPost('search', { query: q }, hl, gl);
    const all = ytItems(o);
    // Las canciones de la tarjeta del mejor resultado (un artista) no traen su nombre: se les pone el de la tarjeta.
    for (const card of ytFind(o, 'musicCardShelfRenderer')) {
      const r0 = ytRuns(card.title)?.[0];
      if (!['MUSIC_PAGE_TYPE_ARTIST', 'MUSIC_PAGE_TYPE_USER_CHANNEL'].includes(ytPageType(r0))) continue;
      const name = ytClean(ytText(card.title));
      const ids = new Set(ytItems({ contents: card.contents || [] }).filter(isTrack).map(t => t.id));
      all.forEach(t => { if (isTrack(t) && !t.a && ids.has(t.id)) t.a = name; });
    }
    const tr = uniq(all.filter(isTrack), x => x.id);
    out = { tracks: tr.filter(t => !t.v).concat(tr.filter(t => t.v)).slice(0, 40).map(outTrack), collections: uniq(all.filter(x => x.kind), x => x.id).slice(0, 20) };
    ttl = 1800;
  } else if (op === 'suggest') {
    if (!q.trim()) return json({ items: [] });
    const o = await ytmPost('music/get_search_suggestions', { input: q }, hl, gl);
    out = { items: [...new Set(ytFind(o, 'searchSuggestionRenderer').map(s => ytText(s.suggestion)).filter(Boolean))].slice(0, 8) };
    ttl = 86400;
  } else if (op === 'radio') {
    if (!/^[\w-]{11}$/.test(id)) return json({ error: 'id' }, 400);
    out = { tracks: (await ytmRadio(id, hl, gl)).map(outTrack) };
    ttl = 21600;
  } else if (op === 'page') {
    if (!/^[\w-]{2,100}$/.test(id)) return json({ error: 'id' }, 400);
    out = url.searchParams.get('kind') === 'ARTIST' || id.startsWith('UC') ? await ytmArtist(id, hl, gl) : await ytmPage(id, 300, hl, gl);
    if (out.tracks && out.tracks[0] && out.tracks[0].ids) out.tracks = out.tracks.map(outTrack);
    ttl = 21600;
  } else if (op === 'home') {
    const o = await ytmPost('browse', { browseId: 'FEmusic_home' }, hl, gl);
    let shelves = ytShelves(o);
    // Sin cuenta, en algunos países el inicio llega vacío: entonces, lo de Explorar y las listas de éxitos.
    if (shelves.length < 2) for (const b of ['FEmusic_explore', 'FEmusic_charts']) {
      try { const x = await ytmPost('browse', { browseId: b }, hl, gl); shelves = shelves.concat(ytShelves(x.contents || x)); } catch {}
    }
    out = { shelves: shelves.slice(0, 14) };
    ttl = 3600;
  } else if (op === 'feed') {
    if (!/^FEmusic_[a-z_]{2,40}$/.test(id)) return json({ error: 'id' }, 400);
    const params = (url.searchParams.get('p') || '').slice(0, 300);
    if (params && !/^[\w%=+\/-]+$/.test(params)) return json({ error: 'p' }, 400);
    const o = await ytmPost('browse', params ? { browseId: id, params } : { browseId: id }, hl, gl);
    out = { shelves: ytShelves(o.contents || o).slice(0, 20) };
  }
  const res = new Response(JSON.stringify(out), { headers: { 'Content-Type': 'application/json; charset=utf-8', 'Cache-Control': 'public, max-age=' + Math.min(ttl, 3600), 'X-Content-Type-Options': 'nosniff' } });
  if (out && (out.tracks?.length || out.collections?.length || out.items?.length || out.shelves?.length)) await cache.put(key, res.clone());
  return res;
}
