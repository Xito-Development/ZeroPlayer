// ZeroPlayer · Comprobación de Cloudflare al entrar en la web (2.26)
// La primera vez que alguien abre una página de la web (portada, descargas, privacidad, Web Player) desde el
// navegador, ve «Comprobando que no eres un robot…» con Cloudflare Turnstile. Al pasarla, el servidor lo confirma con
// Cloudflare (siteverify, acción «gate») y deja una cookie firmada que vale 24 h. No afecta a nada que no sea abrir una
// página: las apps, la API del Web Player, los archivos, el changelog, /tv y /jam siguen igual (ver _routes.json).
// Usa el mismo widget que el emparejado (TURNSTILE_SITEKEY y TURNSTILE_SECRET en Cloudflare Pages); sin ellos, no hace nada.

const COOKIE = 'zp_ok';
const HOURS = 24;
const VERIFY = '/__zp/verify';
// Buscadores y vistas previas de enlaces (WhatsApp, Telegram…) pasan sin comprobación: si no, no verían la página.
const CRAWLERS = new RegExp([
  // Google: buscador, herramienta de inspección de Search Console, verificación del sitio, IA y otros
  'Googlebot', 'Google-InspectionTool', 'Google-Site-Verification', 'GoogleOther', 'Google-Extended', 'Google-CloudVertexBot', 'Storebot-Google', 'AdsBot-Google', 'Mediapartners-Google', 'APIs-Google', 'FeedFetcher-Google', 'Google-Read-Aloud',
  // Otros buscadores y asistentes de IA (para que puedan hablar de ZeroPlayer)
  'bingbot', 'BingPreview', 'msnbot', 'DuckDuckBot', 'YandexBot', 'Applebot', 'Baiduspider', 'Qwantbot', 'Ecosia', 'Brave',
  'GPTBot', 'OAI-SearchBot', 'ChatGPT-User', 'PerplexityBot', 'Perplexity-User', 'ClaudeBot', 'Claude-User', 'Claude-SearchBot', 'CCBot', 'Amazonbot', 'meta-externalagent',
  // Vistas previas de enlaces
  'facebookexternalhit', 'Facebot', 'Twitterbot', 'LinkedInBot', 'WhatsApp', 'TelegramBot', 'Discordbot', 'Slackbot', 'Pinterestbot', 'redditbot', 'SkypeUriPreview', 'Embedly',
].join('|'), 'i');

const enc = new TextEncoder();
const b64u = buf => btoa(String.fromCharCode(...new Uint8Array(buf))).replace(/\+/g, '-').replace(/\//g, '_').replace(/=+$/, '');

async function sign(secret, text) {
  const key = await crypto.subtle.importKey('raw', enc.encode('zp-gate:' + secret), { name: 'HMAC', hash: 'SHA-256' }, false, ['sign']);
  return b64u(await crypto.subtle.sign('HMAC', key, enc.encode(text)));
}

function cookieOf(req, name) {
  const c = req.headers.get('Cookie') || '';
  for (const part of c.split(';')) { const i = part.indexOf('='); if (i > 0 && part.slice(0, i).trim() === name) return part.slice(i + 1).trim(); }
  return '';
}

async function passed(req, secret) {
  const v = cookieOf(req, COOKIE);
  const m = /^(\d{10})\.([A-Za-z0-9_-]{43})$/.exec(v);
  if (!m || Number(m[1]) * 1000 < Date.now()) return false;
  const want = await sign(secret, m[1]);
  // Comparación sin atajos.
  let diff = 0; for (let i = 0; i < want.length; i++) diff |= want.charCodeAt(i) ^ m[2].charCodeAt(i);
  return diff === 0;
}

function config(env) {
  const sitekey = String(env.TURNSTILE_SITEKEY || '').trim(), secret = String(env.TURNSTILE_SECRET || '').trim();
  return sitekey && secret ? { sitekey, secret, hosts: String(env.TURNSTILE_HOSTNAMES || '').split(',').map(h => h.trim()).filter(Boolean) } : null;
}

/** ¿Es alguien abriendo una página en el navegador? (no una petición de la app, de un script o de un archivo). */
function isPageVisit(req) {
  if (req.method !== 'GET') return false;
  const dest = req.headers.get('Sec-Fetch-Dest');
  if (dest) return dest === 'document';
  return (req.headers.get('Accept') || '').includes('text/html');
}

const SEC = {
  'X-Content-Type-Options': 'nosniff',
  'Referrer-Policy': 'strict-origin-when-cross-origin',
  'X-Frame-Options': 'DENY',
  'Strict-Transport-Security': 'max-age=31536000',
};
// Las cabeceras de _headers no se aplican a lo que sirve una Function: para el Web Player se ponen aquí también.
const WEBPLAYER = {
  ...SEC,
  'Permissions-Policy': 'microphone=(self), camera=(), geolocation=(), autoplay=(self "https://www.youtube.com"), fullscreen=(self)',
  'Content-Security-Policy': "default-src 'self'; script-src 'self' 'unsafe-inline' https://www.youtube.com https://s.ytimg.com https://challenges.cloudflare.com; frame-src https://www.youtube.com https://www.youtube-nocookie.com https://challenges.cloudflare.com; img-src 'self' data: blob: https:; connect-src 'self' https://lrclib.net https://sponsor.ajay.app; style-src 'self' 'unsafe-inline'; media-src 'self' blob: https:; frame-ancestors 'none'; base-uri 'self'; form-action 'self'",
};

function withHeaders(res, extra) {
  const r = new Response(res.body, res);
  for (const [k, v] of Object.entries(extra)) if (!r.headers.has(k)) r.headers.set(k, v);
  return r;
}

async function verify(req, url, cfg) {
  if (req.method !== 'POST') return new Response('method', { status: 405 });
  const o = req.headers.get('Origin');
  if (o && o !== url.origin) return new Response('origin', { status: 403 });
  let token = '';
  try { token = String((await req.json()).token || ''); } catch { /* nada */ }
  if (!token || token.length > 2048) return new Response(JSON.stringify({ ok: false }), { status: 403, headers: { 'Content-Type': 'application/json' } });
  const hosts = new Set(cfg.hosts.length ? cfg.hosts : [url.hostname]);
  let j = null;
  try {
    const r = await fetch('https://challenges.cloudflare.com/turnstile/v0/siteverify', {
      method: 'POST',
      headers: { 'Content-Type': 'application/x-www-form-urlencoded' },
      signal: AbortSignal.timeout(10000),
      body: new URLSearchParams({ secret: cfg.secret, response: token, remoteip: req.headers.get('CF-Connecting-IP') || '' }),
    });
    if (r.ok) j = await r.json();
  } catch { j = null; } // sin respuesta de Cloudflare: no se deja pasar
  if (!j || j.success !== true || j.action !== 'gate' || !hosts.has(j.hostname)) {
    return new Response(JSON.stringify({ ok: false }), { status: 403, headers: { 'Content-Type': 'application/json', 'Cache-Control': 'no-store' } });
  }
  const exp = String(Math.floor(Date.now() / 1000) + HOURS * 3600);
  const secure = url.protocol === 'https:' ? '; Secure' : '';
  return new Response(JSON.stringify({ ok: true }), {
    headers: {
      'Content-Type': 'application/json', 'Cache-Control': 'no-store',
      'Set-Cookie': `${COOKIE}=${exp}.${await sign(cfg.secret, exp)}; Path=/; Max-Age=${HOURS * 3600}; HttpOnly; SameSite=Lax${secure}`,
    },
  });
}

function challenge(cfg) {
  const html = `<!doctype html>
<html lang="es"><head><meta charset="utf-8"><meta name="viewport" content="width=device-width,initial-scale=1">
<meta name="robots" content="noindex"><title>ZeroPlayer</title><link rel="icon" href="/favicon.png">
<style>
:root{color-scheme:dark;--bg:#0b0b0d;--card:#151518;--line:rgba(255,255,255,.09);--fg:#f5f5f7;--muted:#a1a1a6;--accent:#19c37d}
*{box-sizing:border-box}html,body{height:100%}body{margin:0;background:radial-gradient(80% 55% at 50% 0%,#0f3324,var(--bg) 70%);color:var(--fg);font:16px/1.45 Inter,system-ui,-apple-system,"Segoe UI",Roboto,sans-serif;display:grid;place-items:center;padding:16px}
.card{width:min(100%,420px);background:var(--card);border:1px solid var(--line);border-radius:28px;padding:32px 26px 26px;text-align:center;box-shadow:0 30px 80px rgba(0,0,0,.5)}
img{width:64px;height:64px;border-radius:18px}h1{font-size:21px;margin:16px 0 6px}p{color:var(--muted);margin:0 0 20px;font-size:14.5px}
#ts{min-height:70px;display:flex;justify-content:center}
.err{color:#ff8a8a;margin:14px 0 0;font-size:14px;display:none}
button{margin-top:14px;height:42px;padding:0 20px;border-radius:21px;border:0;background:var(--accent);color:#03140c;font:600 15px inherit;cursor:pointer;display:none}
small{display:block;margin-top:18px;color:#6e6e73;font-size:12px}
</style></head>
<body><main class="card">
<img src="/favicon.png" alt="">
<h1 id="h">Comprobando que no eres un robot…</h1>
<p id="p">Es un momento. Lo hace Cloudflare para proteger ZeroPlayer.</p>
<div id="ts"></div>
<div class="err" id="e"></div>
<button id="b" type="button">Reintentar</button>
<noscript><p>Activa JavaScript para entrar.</p></noscript>
<small>ZeroPlayer · Cloudflare Turnstile</small>
</main>
<script>
(function(){
var L={
 es:["Comprobando que no eres un robot…","Es un momento. Lo hace Cloudflare para proteger ZeroPlayer.","No se ha podido comprobar. Vuelve a intentarlo.","Reintentar"],
 en:["Checking you're not a robot…","Just a moment. Cloudflare does this to protect ZeroPlayer.","Couldn't verify. Please try again.","Try again"],
 pt:["A verificar que não és um robô…","É só um momento. A Cloudflare faz isto para proteger o ZeroPlayer.","Não foi possível verificar. Tenta outra vez.","Tentar outra vez"],
 fr:["Vérification que tu n'es pas un robot…","Un instant. Cloudflare le fait pour protéger ZeroPlayer.","Impossible de vérifier. Réessaie.","Réessayer"],
 de:["Wir prüfen, dass du kein Roboter bist…","Einen Moment. Cloudflare macht das, um ZeroPlayer zu schützen.","Die Prüfung hat nicht geklappt. Versuch es noch einmal.","Erneut versuchen"],
 it:["Verifichiamo che non sei un robot…","Solo un momento. Lo fa Cloudflare per proteggere ZeroPlayer.","Verifica non riuscita. Riprova.","Riprova"]};
var lang="es";try{lang=(localStorage.getItem("zp-lang")||navigator.language||"es").slice(0,2)}catch(e){lang=(navigator.language||"es").slice(0,2)}
if(!L[lang])lang="en";var t=L[lang];document.documentElement.lang=lang;
document.getElementById("h").textContent=t[0];document.getElementById("p").textContent=t[1];document.getElementById("b").textContent=t[3];
var id=null;
function fail(){var e=document.getElementById("e");e.textContent=t[2];e.style.display="block";document.getElementById("b").style.display="inline-block"}
function ok(token){
 fetch(${JSON.stringify(VERIFY)},{method:"POST",headers:{"Content-Type":"application/json"},credentials:"same-origin",body:JSON.stringify({token:token})})
 .then(function(r){if(r.ok)location.reload();else fail()}).catch(fail)}
document.getElementById("b").onclick=function(){document.getElementById("e").style.display="none";this.style.display="none";try{turnstile.reset(id)}catch(e){location.reload()}};
window.zpTs=function(){id=turnstile.render("#ts",{sitekey:${JSON.stringify(cfg.sitekey)},action:"gate",theme:"dark",language:lang,callback:ok,"error-callback":fail,"expired-callback":function(){try{turnstile.reset(id)}catch(e){}}})};
var s=document.createElement("script");s.src="https://challenges.cloudflare.com/turnstile/v0/api.js?render=explicit&onload=zpTs";s.async=true;s.onerror=fail;document.head.appendChild(s);
})();
</script></body></html>`;
  return new Response(html, {
    status: 200,
    headers: {
      ...SEC,
      'Content-Type': 'text/html; charset=utf-8',
      'Cache-Control': 'no-store',
      'X-Robots-Tag': 'noindex',
      'Content-Security-Policy': "default-src 'none'; script-src 'unsafe-inline' https://challenges.cloudflare.com; frame-src https://challenges.cloudflare.com; connect-src 'self'; img-src 'self' data:; style-src 'unsafe-inline'; base-uri 'none'; form-action 'none'; frame-ancestors 'none'",
    },
  });
}

export async function onRequest(context) {
  const { request: req, env, next } = context;
  const url = new URL(req.url);
  const cfg = config(env);
  if (url.pathname === VERIFY) return cfg ? verify(req, url, cfg) : new Response('off', { status: 404 });
  const gate = cfg && isPageVisit(req) && !CRAWLERS.test(req.headers.get('User-Agent') || '') && !(await passed(req, cfg.secret));
  if (gate) return challenge(cfg);
  const res = await next();
  // Solo a la página del Web Player (no a la API ni a las conexiones WebSocket).
  if (res.status === 101 || res.webSocket || !url.pathname.startsWith('/web-player/') || !(res.headers.get('Content-Type') || '').includes('text/html')) return res;
  return withHeaders(res, WEBPLAYER);
}
