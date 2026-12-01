// ZeroPlayer · conexión directa del mando por internet (2.21)
//
// Un objeto por móvil (se busca por el identificador de su sesión). El móvil y los navegadores se quedan conectados
// por WebSocket; las órdenes y el estado pasan de uno a otro al momento, sin escribir nada en la base de datos.
// Mientras no hay mensajes el objeto «duerme» (hibernación) y no cuenta para el plan de Cloudflare.
//
// Solo se llega aquí desde la web (functions/web-player/api.js), que antes comprueba quién es cada uno:
//   /ws     (X-Role: phone | viewer, X-Vid: id del navegador)  → conexión WebSocket
//   /call   POST {path, body}  → pregunta al móvil y espera su respuesta (para la web sin WebSocket)
//   /notify POST {path, body}  → avisa al móvil sin esperar (un navegador quiere entrar)
//   /state  GET                → último estado y si el móvil está conectado
import { DurableObject } from 'cloudflare:workers';

const CALL_MS = 15000;
const MAX_MSG = 4 * 1024 * 1024;

export class Session extends DurableObject {
  constructor(ctx, env) {
    super(ctx, env);
    this.pending = new Map(); // id → resolver de /call (solo mientras se espera, por eso no se pierde al dormir)
    this.last = null;         // último estado del móvil (si el objeto se duerme se pierde y se le vuelve a pedir)
    // «ping» → «pong» sin despertar al objeto (para que las conexiones no se corten).
    ctx.setWebSocketAutoResponse(new WebSocketRequestResponsePair('ping', 'pong'));
  }

  sockets(role) { return this.ctx.getWebSockets(role); }
  phone() { const l = this.sockets('phone'); return l[l.length - 1] || null; }
  send(ws, o) { try { ws.send(JSON.stringify(o)); } catch {} }
  viewers() { return this.sockets('viewer').length; }
  tellPhoneViewers() { const p = this.phone(); if (p) this.send(p, { type: 'viewers', n: this.viewers() }); }

  async fetch(req) {
    const url = new URL(req.url);
    if (url.pathname === '/ws') return this.connect(req);
    if (url.pathname === '/state') return Response.json({ phone: !!this.phone(), viewers: this.viewers(), state: this.stateOut(), gone: await this.gone() });
    if (url.pathname === '/call' && req.method === 'POST') return this.call(await req.json());
    if (url.pathname === '/notify' && req.method === 'POST') {
      const p = this.phone();
      if (!p) return Response.json({ ok: false }, { status: 503 });
      const b = await req.json();
      this.send(p, { type: 'req', id: 'n' + rnd(), path: String(b.path || ''), body: b.body ?? null });
      return Response.json({ ok: true });
    }
    return new Response('not found', { status: 404 });
  }

  // Cuándo se desconectó el móvil (ms). Se guarda para que la web no lo dé por conectado con su última visita.
  async gone() { return (await this.ctx.storage.get('gone')) || 0; }

  stateOut() { return this.last ? { ...this.last.state, ageMs: Date.now() - this.last.at } : null; }

  connect(req) {
    if (req.headers.get('Upgrade') !== 'websocket') return new Response('websocket', { status: 426 });
    const role = req.headers.get('X-Role') === 'phone' ? 'phone' : 'viewer';
    const vid = (req.headers.get('X-Vid') || rnd()).slice(0, 32);
    const { 0: client, 1: server } = new WebSocketPair();
    if (role === 'phone') for (const old of this.sockets('phone')) { try { old.close(4000, 'replaced'); } catch {} }
    this.ctx.acceptWebSocket(server, [role]);
    server.serializeAttachment({ role, vid });
    if (role === 'phone') {
      this.ctx.storage.delete('gone');
      this.send(server, { type: 'viewers', n: this.viewers() });
      for (const v of this.sockets('viewer')) this.send(v, { type: 'phone', online: true });
    } else {
      this.send(server, { type: 'hello', phone: !!this.phone(), state: this.stateOut() });
      this.tellPhoneViewers();
      const p = this.phone(); if (p) this.send(p, { type: 'hello' }); // que mande el estado ya
    }
    return new Response(null, { status: 101, webSocket: client });
  }

  async call(b) {
    const p = this.phone();
    if (!p) return Response.json({ error: 'offline', gone: await this.gone() }, { status: 503 });
    const id = 'h' + rnd();
    const r = await new Promise(resolve => {
      const t = setTimeout(() => { this.pending.delete(id); resolve(null); }, CALL_MS);
      this.pending.set(id, x => { clearTimeout(t); resolve(x); });
      this.send(p, { type: 'req', id, path: String(b.path || ''), body: b.body ?? null });
    });
    if (!r) return Response.json({ error: 'timeout' }, { status: 504 });
    return Response.json(r);
  }

  webSocketMessage(ws, msg) {
    if (typeof msg !== 'string' || msg.length > MAX_MSG) return;
    let m; try { m = JSON.parse(msg); } catch { return; }
    const a = ws.deserializeAttachment() || {};
    if (a.role === 'phone') {
      if (m.type === 'state' && m.state && typeof m.state === 'object') {
        this.last = { state: m.state, at: Date.now() };
        const out = JSON.stringify({ type: 'state', state: m.state });
        for (const v of this.sockets('viewer')) { try { v.send(out); } catch {} }
      } else if (m.type === 'res' && typeof m.id === 'string') {
        const res = { status: Number(m.status) || 200, ctype: String(m.ctype || ''), body: m.body ?? null, b64: m.b64 ?? null };
        const done = this.pending.get(m.id);
        if (done) { this.pending.delete(m.id); done({ status: res.status, type: res.ctype, body: res.body, b64: res.b64 }); return; }
        // Respuesta para un navegador conectado: el id lleva quién lo pidió (v:<navegador>:<su id>).
        const [, vid, rid] = m.id.match(/^v:([^:]{1,32}):(.{1,64})$/) || [];
        if (!vid) return;
        for (const v of this.sockets('viewer')) if ((v.deserializeAttachment() || {}).vid === vid) this.send(v, { type: 'res', id: rid, ...res });
      }
    } else if (m.type === 'req' && typeof m.id === 'string' && m.id.length <= 64) {
      const path = String(m.path || '');
      if (!path.startsWith('/api/') || path.length > 2000) return this.send(ws, { type: 'res', id: m.id, status: 400, ctype: 'application/json', body: '{"error":"path"}' });
      const p = this.phone();
      if (!p) return this.send(ws, { type: 'res', id: m.id, status: 503, ctype: 'application/json', body: '{"error":"offline"}' });
      if (path === '/api/state' && this.last && Date.now() - this.last.at < 5000) return this.send(ws, { type: 'res', id: m.id, status: 200, ctype: 'application/json', body: JSON.stringify(this.stateOut()) });
      this.send(p, { type: 'req', id: `v:${a.vid}:${m.id}`, path, body: m.body ?? null });
    }
  }

  webSocketClose(ws, code) { try { ws.close(code === 1005 || code === 1006 ? 1000 : code, 'bye'); } catch {} this.closed(ws); }
  webSocketError(ws) { this.closed(ws); }
  closed(ws) {
    const a = ws.deserializeAttachment() || {};
    if (a.role === 'phone') {
      if (!this.sockets('phone').some(x => x !== ws)) {
        this.ctx.storage.put('gone', Date.now());
        for (const v of this.sockets('viewer')) this.send(v, { type: 'phone', online: false });
      }
    } else {
      const p = this.phone();
      if (p) this.send(p, { type: 'viewers', n: this.sockets('viewer').filter(x => x !== ws).length });
    }
  }
}

function rnd() { const b = new Uint8Array(8); crypto.getRandomValues(b); return [...b].map(x => x.toString(16).padStart(2, '0')).join(''); }

export default {
  fetch() { return new Response('ZeroPlayer', { status: 404 }); },
};
