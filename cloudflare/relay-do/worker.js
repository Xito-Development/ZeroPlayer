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
//   /room   (X-Kind: jam | pair | link, X-Peer, X-Name, X-Dev, X-Create) → sala (2.26, ver más abajo)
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
    if (url.pathname === '/room') return this.joinRoom(req);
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
    if (a.role === 'room') return this.roomMessage(ws, a, m);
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

  // ------------------------------------------------------------ Salas (2.26)
  // Un objeto por sala. Tres tipos:
  //   jam  · código de 6 letras: el anfitrión (X-Create) manda el estado (cola, canción, posición) y los demás lo ven,
  //          añaden canciones o controlan; si el anfitrión se va, la sala aguanta 6 h por si vuelve.
  //   pair · código de 6 cifras para vincular un dispositivo: solo vive mientras el que lo enseña está conectado.
  //   link · tus dispositivos vinculados (clave secreta compartida): cada uno dice qué suena y se pasan la música.
  // Los mensajes: {type:'to', to, data} a uno · {type:'all', data} a todos · {type:'state', state} (anfitrión del jam)
  // · {type:'np', np} (qué suena, en link) · {type:'end'} (el anfitrión cierra el jam).
  roomSockets() { return this.ctx.getWebSockets('room'); }
  peers(except) {
    return this.roomSockets().filter(x => x !== except).map(x => x.deserializeAttachment() || {})
      .map(a => ({ peer: a.peer, name: a.name, dev: a.dev, host: !!a.host, np: a.np || null }));
  }
  roomCast(o, except) { const out = JSON.stringify(o); for (const x of this.roomSockets()) if (x !== except) { try { x.send(out); } catch {} } }

  async joinRoom(req) {
    if (req.headers.get('Upgrade') !== 'websocket') return new Response('websocket', { status: 426 });
    const kind = ['jam', 'pair', 'link'].includes(req.headers.get('X-Kind')) ? req.headers.get('X-Kind') : 'link';
    const peer = (req.headers.get('X-Peer') || rnd()).slice(0, 32);
    const name = (req.headers.get('X-Name') || '').slice(0, 40);
    const dev = ['phone', 'pc', 'web', 'tv'].includes(req.headers.get('X-Dev')) ? req.headers.get('X-Dev') : 'web';
    const create = req.headers.get('X-Create') === '1';
    const st = this.ctx.storage;
    let host = false;
    if (kind !== 'link') {
      const open = await st.get('open');
      const owner = await st.get('host');
      if (create) {
        // Código repetido: si la sala ya es de otro y sigue viva, se elige otro código.
        if (open && owner && owner !== peer && Date.now() - ((await st.get('hostAt')) || 0) < 6 * 3600e3) return new Response('taken', { status: 409 });
        if (!open || owner !== peer) { await st.deleteAll(); await st.put({ open: true, host: peer, kind }); }
        host = true;
      } else {
        if (!open || (await st.get('kind')) !== kind) return new Response('none', { status: 404 });
        host = owner === peer;
      }
      if (host) { await st.put('hostAt', Date.now()); await st.deleteAlarm(); }
    }
    const others = this.roomSockets();
    if (others.length >= 40) return new Response('full', { status: 429 });
    // El mismo dispositivo que vuelve a entrar sustituye a su conexión anterior.
    for (const old of others) if ((old.deserializeAttachment() || {}).peer === peer) { try { old.serializeAttachment({ ...old.deserializeAttachment(), gone: true }); old.close(4000, 'replaced'); } catch {} }
    const { 0: client, 1: server } = new WebSocketPair();
    this.ctx.acceptWebSocket(server, ['room']);
    server.serializeAttachment({ role: 'room', kind, peer, name, dev, host });
    const state = kind === 'jam' ? await st.get('state') : null;
    const at = kind === 'jam' ? await st.get('stateAt') : 0;
    this.send(server, { type: 'welcome', kind, you: peer, host, peers: this.peers(server).filter(p => p.peer !== peer), state: state || null, ageMs: state ? Date.now() - at : 0, hostOnline: kind !== 'jam' || host || this.peers(server).some(p => p.host) });
    this.roomCast({ type: 'join', peer, name, dev, host }, server);
    return new Response(null, { status: 101, webSocket: client });
  }

  async roomMessage(ws, a, m) {
    if (a.gone) return;
    const from = { from: a.peer, name: a.name, dev: a.dev };
    if (m.type === 'to' && typeof m.to === 'string') {
      for (const x of this.roomSockets()) if ((x.deserializeAttachment() || {}).peer === m.to) this.send(x, { type: 'msg', ...from, data: m.data ?? null });
    } else if (m.type === 'all') {
      this.roomCast({ type: 'msg', ...from, data: m.data ?? null }, ws);
    } else if (m.type === 'state' && a.kind === 'jam' && a.host && m.state && typeof m.state === 'object') {
      await this.ctx.storage.put({ state: m.state, stateAt: Date.now(), hostAt: Date.now() });
      this.roomCast({ type: 'state', state: m.state }, ws);
    } else if (m.type === 'np' && a.kind === 'link') {
      const np = m.np && typeof m.np === 'object' ? m.np : null;
      if (np && JSON.stringify(np).length > 1200) return;
      ws.serializeAttachment({ ...a, np });
      this.roomCast({ type: 'np', peer: a.peer, name: a.name, dev: a.dev, np }, ws);
    } else if (m.type === 'end' && a.host) {
      this.roomCast({ type: 'end' }, ws);
      await this.ctx.storage.deleteAll();
      for (const x of this.roomSockets()) if (x !== ws) { try { x.close(4001, 'end'); } catch {} }
    }
  }

  async roomLeft(ws, a) {
    if (a.gone) return;
    this.roomCast({ type: 'leave', peer: a.peer, host: !!a.host }, ws);
    if (!a.host) return;
    if (a.kind === 'pair') { await this.ctx.storage.deleteAll(); return; }
    if (a.kind === 'jam' && await this.ctx.storage.get('open')) await this.ctx.storage.setAlarm(Date.now() + 6 * 3600e3);
  }

  // El anfitrión del jam no ha vuelto en 6 h: se cierra la sala.
  async alarm() {
    if (this.roomSockets().some(x => (x.deserializeAttachment() || {}).host)) return;
    this.roomCast({ type: 'end' });
    await this.ctx.storage.deleteAll();
  }

  webSocketClose(ws, code) { try { ws.close(code === 1005 || code === 1006 ? 1000 : code, 'bye'); } catch {} this.closed(ws); }
  webSocketError(ws) { this.closed(ws); }
  closed(ws) {
    const a = ws.deserializeAttachment() || {};
    if (a.role === 'room') return this.roomLeft(ws, a);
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
