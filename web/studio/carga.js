/* ================================================================
   firework Innovations · animaciones de intro del logo (v6)
   - Cada variante es una función del tiempo t (en segundos).
   - Parámetros de la URL:
       ?v=1..4        variante (por defecto la de este archivo)
       ?loop=1        repetir sin parar
       ?ui=0          ocultar botones
       ?fondo=0       fondo transparente
   - Clic o tecla R = volver a reproducir.
   ================================================================ */
const G = {"kind": "icon", "simple": true, "S": 200, "sw": 30.600000000000005, "base": 0, "ly": -54.43200000000001, "lt": 18.972, "lx0": -4.0, "lx1": 101.0, "fx": 33.0, "top": -147.4, "bx": 118.30000000000001, "by": -131.0, "R": 37.0, "ranges": [], "fRange": [2.399999999999995, 63.60000000000001], "boxes": [], "subBoxes": [], "rays": [{"a": -1.5707963267948966, "r0": 20.35, "r1": 38.85, "w": 11.628000000000002}, {"a": -0.7853981633974483, "r0": 20.35, "r1": 31.45, "w": 8.721}, {"a": 0.0, "r0": 20.35, "r1": 38.85, "w": 11.628000000000002}, {"a": 0.7853981633974483, "r0": 20.35, "r1": 31.45, "w": 8.721}, {"a": 1.5707963267948966, "r0": 20.35, "r1": 38.85, "w": 11.628000000000002}, {"a": 2.356194490192345, "r0": 20.35, "r1": 31.45, "w": 8.721}], "dots": [], "core": 14.076000000000002, "bbox": [-4.0, -169.85, 157.15, 0], "colors": ["#FFE066", "#FF8A1F", "#FF2E7E", "#FFFFFF"], "bg": "#0C0E18", "bg2": "#1A1530"};
const START_VARIANT = 18;
const SHOW_MENU = false;
const $ = id => document.getElementById(id);
const svg = $('stage');

/* ---------- encuadre: 16:9 (vídeo), banner 3:1 o cuadrado (icono) ---------- */
const Q = new URLSearchParams(location.search);
const [bx0, by0, bx1, by1] = G.bbox;
const LC = {x: (bx0 + bx1) / 2, y: (by0 + by1) / 2};
const MARCO = Q.get('marco') || (G.kind === 'icon' ? 'cuadrado' : G.layout === 'h' ? 'banner' : '169');
let VW, VH; const bw = bx1 - bx0, bh = by1 - by0;
if (G.kind === 'anuncio') {                                     // mismos márgenes que el anuncio estático
  const [asp, fw, fh] = {'169': [16 / 9, 0.62, 0.68], cuadrado: [1, 0.80, 0.62], story: [9 / 16, 0.84, 0.40], banner: [3, 0.84, 0.62]}[MARCO];
  VW = Math.max(bw / fw, bh / fh * asp); VH = VW / asp;
}
else if (MARCO === 'banner') { VW = bw / 0.60; VH = VW / 3; if (bh / VH > 0.66) { VH = bh / 0.66; VW = VH * 3; } }
else if (MARCO === 'cuadrado') { VW = VH = Math.max(bw, bh) / (G.simple ? 0.84 : 0.72); }
else { VW = bw / 0.62; VH = VW * 9 / 16; }
{ const k = Math.min(3, Math.max(1, parseFloat(Q.get('margen')) || 1)); VW *= k; VH *= k; }   // margen extra para que el brillo no se corte
svg.setAttribute('viewBox', `${LC.x - VW / 2} ${LC.y - VH / 2} ${VW} ${VH}`);
{ const f = document.getElementById('flash'); f.setAttribute('x', LC.x - VW); f.setAttribute('y', LC.y - VH);
  f.setAttribute('width', VW * 2); f.setAttribute('height', VH * 2); }

/* ---------- curvas de suavizado ---------- */
const clamp = (v, a = 0, b = 1) => Math.min(b, Math.max(a, v));
const lerp = (a, b, u) => a + (b - a) * u;
const seg = (t, t0, d) => clamp((t - t0) / d);          // progreso 0..1 de un tramo
const E = {
  lin: u => u,
  inQ: u => u * u,
  outC: u => 1 - Math.pow(1 - u, 3),
  outQ: u => 1 - Math.pow(1 - u, 4),
  outE: u => u >= 1 ? 1 : 1 - Math.pow(2, -10 * u),
  inOutC: u => u < .5 ? 4 * u * u * u : 1 - Math.pow(-2 * u + 2, 3) / 2,
  inOutS: u => -(Math.cos(Math.PI * u) - 1) / 2,
  outB: (u, s = 1.6) => 1 + (s + 1) * Math.pow(u - 1, 3) + s * Math.pow(u - 1, 2),
  spring: u => u >= 1 ? 1 : 1 - Math.exp(-6.5 * u) * Math.cos(10.5 * u),
};
function rng(seed) { return () => { seed |= 0; seed = seed + 0x6D2B79F5 | 0; let t = Math.imul(seed ^ seed >>> 15, 1 | seed);
  t = t + Math.imul(t ^ t >>> 7, 61 | t) ^ t; return ((t ^ t >>> 14) >>> 0) / 4294967296; }; }

/* ---------- referencias a las piezas del logo ---------- */
const P = {
  cam: $('cam'), fG: $('fG'), fline: $('fline'), lrv: $('lrv'), cutF: $('cutF'), glow: $('glow'), rev: $('rev'),
  head: $('head'), spark: $('spark'), core: $('core'), shine: $('shine'), shineG: $('shineG'), parts: $('parts'),
  cuts: G.ranges.map((_, j) => $('cut' + j)),
  L: G.boxes.map((_, k) => $('L' + k)), mk: G.boxes.map((_, k) => $('mk' + k)),
  Ls: G.boxes.map((_, k) => $('Ls' + k)), Lf: G.boxes.map((_, k) => $('Lf' + k)),
  oldT: $('oldT'), oldClip: $('oldClip'), nowT: $('nowT'), arrow: $('arrow'),
  fwipe: $('fwipe'), wipeG: $('wipeG'), ring: $('ring'), glint: $('glint'), flash: $('flash'), amb: $('amb'),
  s: G.subBoxes.map((_, k) => $('s' + k)),
  rays: G.rays.map((_, k) => $('ray' + k)), dots: G.dots.map((_, k) => $('dot' + k)),
};
const FLEN = P.fline.getTotalLength();
P.fline.setAttribute('stroke-dasharray', `${FLEN} ${FLEN * 3}`);
const SW = G.sw, S = G.S, BX = G.bx, BY = G.by;
const set = (el, a, v) => el.setAttribute(a, v);

/* ---------- partículas (chispas de la explosión y del cohete) ---------- */
const NP = 130, partEls = [];
for (let i = 0; i < NP; i++) {
  const l = document.createElementNS('http://www.w3.org/2000/svg', 'line');
  l.setAttribute('stroke-linecap', 'round'); P.parts.appendChild(l); partEls.push(l);
}
function makeBurstParticles(seed, n, speed) {
  const r = rng(seed), out = [];
  for (let i = 0; i < n; i++) {
    const a = r() * Math.PI * 2, v = speed * (0.45 + 0.75 * r());
    out.push({x: BX, y: BY, vx: Math.cos(a) * v, vy: Math.sin(a) * v - speed * 0.12, t0: r() * 0.06,
              life: 0.75 + r() * 0.75, w: SW * (0.07 + r() * 0.09), c: G.colors[Math.floor(r() * 4)]});
  }
  return out;
}
/* dibuja las partículas en el tiempo tl (segundos desde que nacen) */
function drawParticles(list, tl, {grav = S * 1.3, drag = 2.2, ws = 1, off = 0} = {}) {
  partEls.forEach((el, j) => {
    const i = j - off; if (i < 0) return;
    const p = list[i];
    if (!p || tl < p.t0 || tl - p.t0 > p.life) { el.setAttribute('opacity', 0); return; }
    const pos = tt => { const k = (1 - Math.exp(-drag * tt)) / drag;
      return [p.x + p.vx * k, p.y + p.vy * k + 0.5 * grav * tt * tt]; };
    const tt = tl - p.t0, [x2, y2] = pos(tt), [x1, y1] = pos(Math.max(0, tt - 0.045));
    const u = tt / p.life;
    set(el, 'x1', x1); set(el, 'y1', y1); set(el, 'x2', x2); set(el, 'y2', y2);
    set(el, 'stroke', p.c); set(el, 'stroke-width', p.w * ws * (1 - 0.6 * u));
    set(el, 'opacity', Math.pow(1 - u, 1.4));
  });
}

/* ---------- piezas animables ---------- */
let PUSH = 1;
function camera(x, y, s) { set(P.cam, 'transform', `translate(${LC.x} ${LC.y}) scale(${s * PUSH}) translate(${-x} ${-y})`); }
function drawF(frac, fromEnd = false) {                      // dibuja la f (0 = nada, 1 = entera)
  const d = FLEN * clamp(frac);
  set(P.fline, 'stroke-dasharray', `${d} ${FLEN * 3}`);
  set(P.fline, 'stroke-opacity', d > 0.01 ? 1 : 0);            // evita el puntito cuando aún no hay nada
  set(P.fline, 'stroke-linecap', fromEnd && frac < 0.995 ? 'butt' : 'round');
  set(P.fline, 'stroke-dashoffset', fromEnd ? d - FLEN : 0);
}
function fWipe(u) {                                          // barrido vertical con borde suave (u: 0 nada, 1 entera)
  const on = u < 1; set(P.fwipe, 'opacity', on ? 1 : 0); set(P.fline, 'opacity', on ? 0 : 1);
  if (!on) return; const y0 = G.by - G.R * 1.1, y1 = G.base + SW, fe = 0.22 * S, Y = lerp(y0, y1 + fe, u);
  set(P.wipeG, 'y1', Y - fe); set(P.wipeG, 'y2', Y);
}
function fTip(frac) { const p = P.fline.getPointAtLength(FLEN * clamp(frac)); return [p.x, p.y]; }
function xform(el, o) {                                       // o = {tx,ty,sx,sy,rot,ox,oy,op}
  const {tx = 0, ty = 0, sx = 1, sy = sx, rot = 0, ox = 0, oy = 0} = o;
  set(el, 'transform', `translate(${tx + ox} ${ty + oy}) rotate(${rot}) scale(${sx} ${sy}) translate(${-ox} ${-oy})`);
}
function setF(o) { xform(P.fG, Object.assign({ox: G.fx, oy: G.base}, o)); set(P.fG, 'opacity', o.op ?? 1); }
function line(a, b, head = 0) {                               // línea visible entre x=a y x=b
  if (b < a) b = a;
  set(P.lrv, 'x', a); set(P.lrv, 'width', b - a);
  G.ranges.forEach(([r0, r1], j) => { const x0 = Math.max(r0, a), x1 = Math.min(r1, b);
    set(P.cuts[j], 'x', x0); set(P.cuts[j], 'width', Math.max(0, x1 - x0)); });
  const [f0, f1] = G.fRange, x0 = Math.max(f0, a), x1 = Math.min(f1, b);
  set(P.cutF, 'x', x0); set(P.cutF, 'width', Math.max(0, x1 - x0));
  set(P.head, 'opacity', head); set(P.head, 'transform', `translate(${b - G.lt * 0.3} ${G.ly})`);
}
function letter(k, o) {                                       // letra k de "irework"
  const b = G.boxes[k], oo = Object.assign({ox: (b[0] + b[2]) / 2, oy: G.base}, o);
  xform(P.L[k], oo); xform(P.mk[k], oo);
  const op = clamp(o.op ?? 1); set(P.Lf[k], 'opacity', op); set(P.Ls[k], 'opacity', op * op * op); set(P.mk[k], 'opacity', op);
}
function sub(k, o) { const b = G.subBoxes[k];
  xform(P.s[k], Object.assign({ox: (b[0] + b[2]) / 2, oy: b[3]}, o)); set(P.s[k], 'opacity', clamp(o.op ?? 1)); }
function burst(u) {                                           // explosión: 0 = nada, 1 = final
  G.rays.forEach((r, k) => {
    const uo = E.outE(clamp(u / 0.55)) * (1 + 0.10 * Math.sin(Math.PI * clamp(u / 0.7))); // sale disparado
    const ui = E.outC(clamp((u - 0.12) / 0.6));               // la cola le sigue
    const r1 = r.r1 * uo, r0 = Math.min(r.r0 * ui, r1);
    const c = Math.cos(r.a), s = Math.sin(r.a);
    set(P.rays[k], 'x1', BX + r0 * c); set(P.rays[k], 'y1', BY + r0 * s);
    set(P.rays[k], 'x2', BX + r1 * c); set(P.rays[k], 'y2', BY + r1 * s);
    set(P.rays[k], 'opacity', u > 0 ? 1 : 0);
  });
  G.dots.forEach((d, k) => {
    const v = clamp((u - 0.28) / 0.55), rr = d.rr * lerp(0.6, 1, E.outC(v));
    set(P.dots[k], 'cx', BX + rr * Math.cos(d.a)); set(P.dots[k], 'cy', BY + rr * Math.sin(d.a));
    set(P.dots[k], 'r', d.r * E.outB(v, 2.2)); set(P.dots[k], 'opacity', v > 0 ? 1 : 0);
  });
  const vc = clamp(u / 0.5);
  set(P.core, 'r', G.core * (u <= 0 ? 0 : lerp(2.2, 1, E.outC(vc)) * Math.min(1, u * 12)));
}
function glow(op, s = 1) { set(P.glow, 'opacity', op); xform(P.glow, {ox: BX, oy: BY, sx: s}); }
function spark(x, y, op, s = 1) { set(P.spark, 'opacity', op); set(P.spark, 'transform', `translate(${x} ${y}) scale(${s})`); }
function shine(u) {                                           // brillo que recorre la línea
  set(P.shineG, 'opacity', u > 0 && u < 1 ? 1 : 0);
  const x = lerp(G.lx0 - 0.4 * S, G.lx1 + 0.05 * S, E.inOutS(u));
  set(P.shine, 'gradientTransform', `translate(${x} 0)`);
}
function reveal(r) { set(P.rev, 'r', r); }
function ring(u, ws = 1) {                                    // onda expansiva de la explosión
  const v = E.outC(clamp(u)); set(P.ring, 'r', lerp(G.R * 0.4, G.R * 3.2, v));
  set(P.ring, 'stroke-width', SW * 0.18 * ws * (1 - v)); set(P.ring, 'opacity', u > 0 && u < 1 ? (1 - v) * 0.6 : 0);
}
function glint(u) {                                           // destello de estrella sobre la explosión
  const k = Math.sin(Math.PI * clamp(u));
  set(P.glint, 'opacity', u > 0 && u < 1 ? k : 0);
  set(P.glint, 'transform', `translate(${BX + G.R * 0.05} ${BY - G.R * 0.05}) rotate(${45 * u}) scale(${0.2 + 0.8 * k})`);
}
function flash(op) { set(P.flash, 'opacity', op); }
/* anuncio: nombre antiguo, tachado, "IS NOW" y flecha */
function annSet(o = {}) {
  if (!G.ann) return; const A = G.ann;
  const {old = 1, oldTy = 0, strike = 1, now = 1, nowTy = 0, arrow = 1} = o;
  set(P.oldT, 'opacity', old * lerp(0.95, 0.62, clamp(strike)));
  set(P.oldT, 'transform', `translate(0 ${oldTy})`);
  set(P.oldClip, 'width', Math.max(0, (A.sx1 - A.sx0 + 2 * A.slt) * strike)); set(P.oldClip, 'transform', `translate(0 ${oldTy})`);
  set(P.nowT, 'opacity', now); set(P.nowT, 'transform', `translate(0 ${nowTy})`);
  if (P.arrow) { const L = +P.arrow.getAttribute('data-len'); set(P.arrow, 'stroke-dasharray', `${L} ${L}`);
    set(P.arrow, 'stroke-dashoffset', L * (1 - arrow)); set(P.arrow, 'opacity', arrow > 0 ? 1 : 0); }
}
/* chispitas de fondo que flotan muy despacio (solo con fondo) */
const AMB = (() => { const r = rng(21), out = [];
  for (let i = 0; i < 46; i++) { const el = document.createElementNS('http://www.w3.org/2000/svg', 'circle');
    el.setAttribute('fill', G.colors[Math.floor(r() * 3)]); P.amb.appendChild(el);
    out.push({el, x: LC.x + (r() - 0.5) * VW, y: LC.y + (r() - 0.5) * VH, r: SW * (0.04 + r() * 0.07),
              o: 0.25 + r() * 0.45, sp: 6 + r() * 14, ph: r() * 6.28, tw: 1.5 + r() * 2.5, d: 0.3 + r() * 1.2}); }
  return out; })();
let AMB_ON = true;
function ambient(t) {
  const fade = E.outC(seg(t, 0, 1.4));
  AMB.forEach(a => { set(a.el, 'cx', a.x + Math.sin(t * 0.6 + a.ph) * 3); set(a.el, 'cy', LC.y - VH / 2 + (((a.y - a.sp * t - (LC.y - VH / 2)) % VH) + VH) % VH); set(a.el, 'r', a.r);
    set(a.el, 'opacity', AMB_ON ? fade * a.o * (0.55 + 0.45 * Math.sin(t * a.tw + a.ph)) : 0); });
}

/* estado final (logo completo) — cada variante parte de aquí y cambia lo que necesita */
function resetAll() {
  camera(LC.x, LC.y, 1); drawF(1); fWipe(1); setF({}); line(G.lx0, G.lx1, 0);
  G.boxes.forEach((_, k) => letter(k, {})); G.subBoxes.forEach((_, k) => sub(k, {}));
  G.rays.forEach((r, i) => set(P.rays[i], 'stroke-width', r.w)); lineFade(1);
  burst(1); glow(0); spark(0, 0, 0); shine(0); reveal(10000); drawParticles([], 0); ring(0); glint(0); flash(0); annSet();
}

/* ================= VARIANTES ================= */
const nL = G.boxes.length, nS = G.subBoxes.length;
let START1 = null, EMBERS = null;
/* variante 1: posición de la punta de la raya. Un solo movimiento continuo: sale despacio del palo de la f,
   forma el travesaño y acelera suavemente hacia la derecha (sin parones ni tirones) */
function B1(t) {
  const u = seg(t, 0.5, 1.8);
  return lerp(G.fx, G.lx1, 0.5 * E.inOutS(u) + 0.5 * E.inOutC(u));   // mezcla suave: arranca lento, nunca se detiene
}
const subIn = (t, t0, gap = 0.035, mode = 'up') => G.subBoxes.forEach((_, k) => {
  const u = E.outC(seg(t, t0 + k * gap, 0.55));
  if (mode === 'up') sub(k, {op: u, ty: 22 * (1 - u)});
  else sub(k, {op: u, tx: (k - (nS - 1) / 2) * 9 * (1 - u)});   // 'track': las letras se juntan
});

const V = {
  /* 1 · DESPLIEGUE — la f aparece sola, su raya se despliega y "arrastra" el resto de letras */
  1: {name: 'Despliegue', dur: 4.6, f(t) {
    const fc = {x: G.fx + 0.12 * S, y: (G.top + G.base) / 2 - 0.05 * S};
    const cu = E.inOutC(seg(t, 0.95, 1.35));
    camera(lerp(fc.x, LC.x, cu), lerp(fc.y, LC.y, cu), Math.exp(lerp(Math.log(MARCO === 'banner' ? 1.7 : 2.3), 0, cu)));
    drawF(E.inOutC(seg(t, 0.1, 0.6)));
    const pop = seg(t, 0.1, 0.7); setF({sx: lerp(0.9, 1, E.outB(pop)), op: clamp(pop * 4)});
    // raya: nace del palo de la f hacia los dos lados (travesaño) y sin parar se despliega a la derecha
    const a = lerp(G.fx, G.lx0, E.outQ(seg(t, 0.5, 0.5)));
    const b = B1(t);
    line(a, b, E.inOutS(seg(t, 0.6, 0.4)) * (1 - E.inOutS(seg(t, 2.05, 0.25))));
    if (!START1) START1 = G.boxes.map(bx => { const x = bx[0] + 0.1 * S; let tt = 0.5;
      while (tt < 3 && B1(tt) < x) tt += 0.005; return tt; });
    G.boxes.forEach((bx, k) => {                                // cada letra se levanta cuando la raya llega
      const w = seg(t, START1[k] - 0.04, 0.6);
      letter(k, {sy: E.outB(w, 1.8), sx: lerp(0.75, 1, E.outC(w)), ty: 6 * (1 - E.outC(w)), op: w * 3});
    });
    const ub = seg(t, 2.35, 1.0); burst(ub); ring(seg(t, 2.38, 0.8));
    glow(Math.sin(Math.PI * clamp(ub / 0.8)) * 0.9, lerp(0.6, 1.3, E.outC(ub)));
    subIn(t, 2.7, 0.03, 'track');
  }},

  /* 2 · DESPEGUE — una chispa sube como un cohete dibujando la f y explota en el punto de la i */
  2: {name: 'Despegue', dur: 4.8, f(t) {
    const uf = seg(t, 0.2, 0.95), fr = E.inOutC(uf);
    drawF(fr);
    let [sx, sy] = fTip(fr);
    const ue = E.inQ(seg(t, 1.15, 0.12));                      // último tramo hasta el centro de la explosión
    sx = lerp(sx, BX, ue); sy = lerp(sy, BY, ue);
    spark(sx, sy, t < 0.2 ? E.outC(seg(t, 0, 0.2)) : (t < 1.27 ? 1 : 0), 1 + 0.15 * Math.sin(t * 40));
    const T0 = 1.27, ub = seg(t, T0, 1.0);
    burst(ub); ring(seg(t, T0 + 0.02, 0.9)); flash(0.10 * Math.pow(1 - clamp((t - T0) / 0.35), 2) * (t >= T0));
    glow(t < T0 ? 0 : Math.pow(1 - clamp((t - T0) / 1.1), 2) * 1.0, lerp(0.5, 1.6, E.outC(ub)));
    drawParticles(PARTS2, t - T0);
    if (!EMBERS) { const r = rng(3); EMBERS = Array.from({length: 36}, (_, i) => {
      const ts = 0.25 + 0.95 * i / 36, [x, y] = fTip(E.inOutC(seg(ts, 0.2, 0.95)));
      const a = Math.PI / 2 + (r() - 0.5) * 1.6, v = S * (0.25 + 0.5 * r());
      return {x, y, vx: Math.cos(a) * v, vy: Math.sin(a) * v, t0: ts, life: 0.35 + 0.35 * r(),
              w: SW * (0.05 + 0.06 * r()), c: G.colors[Math.floor(r() * 2)]}; }); }
    drawParticles(EMBERS, t, {off: 90, grav: S * 0.8});
    reveal(t < T0 ? 0 : lerp(0, 1.25 * S * 5, E.outC(seg(t, T0, 1.1))));
    G.boxes.forEach((bx, k) => {
      const cx = (bx[0] + bx[2]) / 2, dist = Math.abs(cx - BX) / S;
      const u = E.outC(seg(t, T0 + 0.05 + dist * 0.18, 0.7));
      letter(k, {sx: lerp(0.86, 1, u), op: u});
    });
    const ul = E.outQ(seg(t, 1.9, 0.75));
    line(G.lx0, lerp(G.lx0, G.lx1, ul), ul > 0 && ul < 1 ? 1 - ul * ul : 0);
    subIn(t, 2.45, 0.035, 'up');
  }},

  /* 3 · TRAZO — primero la raya cruza la pantalla, después caen las letras y se entrelazan con ella */
  3: {name: 'Trazo', dur: 4.6, f(t) {
    const ul = E.inOutC(seg(t, 0.1, 0.9));
    line(G.lx0, lerp(G.lx0, G.lx1, ul), ul > 0 && ul < 1 ? Math.sin(Math.PI * ul) : 0);
    drawF(E.inOutC(seg(t, 0.75, 0.6)));
    G.boxes.forEach((_, k) => {
      const u = seg(t, 0.9 + k * 0.075, 0.6);
      const fall = 1 - E.outB(u, 1.3), land = Math.sin(Math.PI * clamp((u - 0.35) / 0.4)) * (u > 0.35);
      letter(k, {ty: -0.45 * S * fall, sy: 1 + 0.16 * Math.max(0, fall) - 0.07 * land, sx: 1 - 0.06 * Math.max(0, fall) + 0.05 * land, op: u * 3});
    });
    const ub = seg(t, 1.6, 1.0); burst(ub); ring(seg(t, 1.63, 0.8));
    glow(Math.sin(Math.PI * clamp(ub / 0.8)) * 0.7, lerp(0.6, 1.2, E.outC(ub)));
    shine(seg(t, 2.25, 0.9));
    subIn(t, 2.05, 0.03, 'up');
  }},

  /* 4 · BIG BANG — empieza dentro de la explosión, la cámara se aleja y todo se ensambla */
  4: {name: 'Big Bang', dur: 4.4, f(t) {
    const ub = seg(t, 0.05, 1.0); burst(ub);
    flash(0.12 * Math.pow(1 - clamp(t / 0.4), 2));
    glow(Math.sin(Math.PI * clamp(ub / 0.9)) * 0.6, lerp(0.3, 1.2, E.outC(ub)));
    const cu = E.inOutC(seg(t, 0.2, 1.5)), cs = Math.exp(lerp(Math.log(4.2), 0, cu));
    ring(seg(t, 0.08, 1.0), 1 / cs);
    camera(lerp(BX, LC.x, cu), lerp(BY, LC.y, cu), cs);
    drawParticles(PARTS4, t - 0.05, {ws: 1 / Math.sqrt(cs)});
    // la f "cae" desde la explosión: barrido suave de arriba abajo + leve caída (sin cortes raros)
    const uw = E.inOutC(seg(t, 0.5, 0.85)); fWipe(uw);
    setF({ty: -0.06 * S * (1 - E.outC(seg(t, 0.5, 0.95))), sy: lerp(1.03, 1, E.outC(seg(t, 0.5, 0.95))), op: E.outC(seg(t, 0.5, 0.3))});
    G.boxes.forEach((bx, k) => {
      const u = E.outQ(seg(t, 0.85 + k * 0.05, 0.85));
      const cx = (bx[0] + bx[2]) / 2, c0 = (G.boxes[0][0] + G.boxes[0][2]) / 2;
      letter(k, {tx: (cx - c0) * 0.45 * (1 - u), op: u});        // se juntan hacia la f (no pasan por encima de ella)
    });
    const mid = (G.lx0 + G.lx1) / 2, ul = E.inOutC(seg(t, 1.55, 0.7));
    line(lerp(mid, G.lx0, ul), lerp(mid, G.lx1, ul), 0);
    subIn(t, 1.95, 0.0, 'track');
  }},
};
const PARTS2 = makeBurstParticles(7, 90, S * 2.6);
const PARTS_I = makeBurstParticles(5, G.simple ? 0 : 36, S * 1.1);
Object.assign(V, {
  /* 5 · ICONO (arranque) — la chispa dibuja la f, explota y la raya la cruza */
  5: {name: 'Icono · arranque', kind: 'icon', dur: 3.4, f(t) {
    const fr = E.inOutC(seg(t, 0.15, 0.8)); drawF(fr);
    let [sx, sy] = fTip(fr); const ue = E.inQ(seg(t, 0.95, 0.1));
    spark(lerp(sx, BX, ue), lerp(sy, BY, ue), t < 0.15 ? E.outC(seg(t, 0, 0.15)) : (t < 1.05 ? 1 : 0), 1 + 0.12 * Math.sin(t * 40));
    const T0 = 1.05, ub = seg(t, T0, 0.9); burst(ub); ring(seg(t, T0 + 0.02, 0.8), 0.6);
    glow(t < T0 ? 0 : Math.pow(1 - clamp((t - T0) / 0.9), 2) * 0.9, lerp(0.5, 1.3, E.outC(ub)));
    flash(t >= T0 ? 0.08 * Math.pow(1 - clamp((t - T0) / 0.3), 2) : 0);
    drawParticles(PARTS_I, t - T0, {grav: S * 0.9});
    const ul = E.outQ(seg(t, 1.3, 0.55)); line(G.lx0, lerp(G.lx0, G.lx1, ul), ul > 0 && ul < 1 ? 1 - ul * ul : 0);
  }},
  /* 6 · ICONO (bucle infinito) — la chispa recorre la f y la explosión se vuelve a encender; empieza y acaba igual */
  6: {name: 'Icono · bucle', kind: 'icon', loop: true, dur: 3.0, f(t) {
    const us = seg(t, 0.05, 0.85), fr = E.inOutS(us), [sx, sy] = fTip(fr);
    spark(sx, sy, us > 0 && us < 1 ? Math.sin(Math.PI * us) : 0, 0.8 + 0.1 * Math.sin(t * 40));
    const shrink = E.inOutS(seg(t, 0.45, 0.45)), ub = seg(t, 0.92, 0.95);
    burst(t < 0.92 ? 1 - shrink * 0.999 : ub); ring(seg(t, 0.94, 0.8), 0.6);
    glow(t < 0.92 ? 0 : Math.sin(Math.PI * clamp((t - 0.92) / 0.9)) * 0.7, lerp(0.5, 1.2, E.outC(ub)));
    drawParticles(PARTS_I, t - 0.92, {grav: S * 0.9});
  }},
});
const PARTS4 = makeBurstParticles(11, 90, S * 1.6);

/* ================= PANTALLAS DE CARGA E INTROS DEL ICONO ================= */
/* bucle de carga del logo (3 s): la raya se borra hacia la derecha, vuelve a dibujarse de izquierda a derecha
   levantando un poco cada letra al pasar, y la explosión se reenciende al llegar. Empieza y acaba con el logo entero. */
function logoLoop(p) {
  const T = 3.0; p = ((p % T) + T) % T;
  const ua = E.inOutS(seg(p, 0.0, 0.75)), ub = E.inOutS(seg(p, 0.75, 1.3));
  const a = p < 0.75 ? lerp(G.lx0, G.lx1, ua) : G.lx0, b = p < 0.75 ? G.lx1 : lerp(G.lx0, G.lx1, ub);
  line(a, b, p >= 0.75 && ub < 1 ? Math.sin(Math.PI * ub) : 0);
  G.boxes.forEach((bx, k) => { const cx = (bx[0] + bx[2]) / 2, d = (b - cx) / (0.22 * S);
    const bump = p >= 0.75 && ub < 1 ? Math.exp(-d * d) : 0; letter(k, {ty: -0.05 * S * bump, sy: 1 + 0.04 * bump}); });
  const sh = E.inOutS(seg(p, 1.9, 0.3)), ue = seg(p, 2.2, 0.8);
  burst(p < 2.2 ? 1 - 0.999 * sh : ue); ring(seg(p, 2.22, 0.75));
  glow(p < 2.2 ? 0 : Math.sin(Math.PI * clamp((p - 2.2) / 0.8)) * 0.55, lerp(0.6, 1.1, E.outC(ue)));
}
/* bucle de carga del icono "pulso" (1.6 s): los rayos de la explosión se encienden en círculo, como un spinner */
function iconPulse(p, amt = 1) {
  const T = 1.6, ph = ((p % T) + T) % T / T, n = G.rays.length;
  const order = G.rays.map((r, k) => [((r.a + Math.PI / 2) % (2 * Math.PI) + 2 * Math.PI) % (2 * Math.PI), k]).sort((x, y) => x[0] - y[0]);
  order.forEach(([ang, k]) => {
    const r = G.rays[k], d = ((ph - ang / (2 * Math.PI)) % 1 + 1) % 1, pulse = Math.pow(1 - d, 3);
    const op = lerp(1, 0.25 + 0.75 * pulse, amt), len = lerp(1, 0.78 + 0.22 * pulse, amt);
    const c = Math.cos(r.a), si = Math.sin(r.a), r1 = r.r0 + (r.r1 - r.r0) * len;
    set(P.rays[k], 'x2', BX + r1 * c); set(P.rays[k], 'y2', BY + r1 * si); set(P.rays[k], 'opacity', op);
  });
  G.dots.forEach((d, k) => set(P.dots[k], 'opacity', lerp(1, 0.35 + 0.65 * Math.pow(Math.sin(Math.PI * ((ph * 2 + k / G.dots.length) % 1)), 2), amt)));
  set(P.core, 'r', G.core * (1 + 0.12 * amt * Math.sin(2 * Math.PI * ph)));
}
const introPush = (v, t) => lerp(0.955, 1, E.outQ(seg(t, 0, V[v].dur - 0.9)));
const CUT = v => V[v].dur - 0.35;                                 // la intro se corta tras su brillo final
Object.assign(V, {
  7: {name: 'Carga · ahora', loop: true, dur: 3.0, glint: t => seg(t, 2.45, 0.5), f(t) { logoLoop(t); }},
  8: {name: 'Carga · tras intro', get loopFrom() { return CUT(1); }, get dur() { return CUT(1) + 3.0; },
      get exportDur() { return CUT(1) + 3.0 * 3; },
      push: t => t < CUT(1) ? introPush(1, t) : 1,
      glint: t => t < CUT(1) ? seg(t, V[1].dur - 1.05, 0.7) : seg((t - CUT(1)) % 3.0, 2.45, 0.5),
      f(t) { if (t < CUT(1)) V[1].f(t); else logoLoop(t - CUT(1)); }},

  /* ---- icono: intros ---- */
  9: {name: 'Icono · Despliegue', kind: 'icon', dur: 3.2, f(t) {
    drawF(E.inOutC(seg(t, 0.1, 0.6))); const pop = seg(t, 0.1, 0.7); setF({sx: lerp(0.85, 1, E.outB(pop)), op: clamp(pop * 4)});
    const u = seg(t, 0.55, 0.7);
    line(lerp(G.fx, G.lx0, E.outQ(u)), lerp(G.fx, G.lx1, 0.5 * E.inOutS(u) + 0.5 * E.outQ(u)), u > 0 && u < 1 ? Math.sin(Math.PI * u) : 0);
    const ub = seg(t, 1.15, 0.9); burst(ub); ring(seg(t, 1.17, 0.8), 0.6);
    glow(Math.sin(Math.PI * clamp(ub / 0.8)) * 0.8, lerp(0.5, 1.2, E.outC(ub))); drawParticles(PARTS_I, t - 1.15, {grav: S * 0.9});
  }},
  10: {name: 'Icono · Trazo', kind: 'icon', dur: 3.2, f(t) {
    const ul = E.inOutC(seg(t, 0.1, 0.6)); line(G.lx0, lerp(G.lx0, G.lx1, ul), ul > 0 && ul < 1 ? Math.sin(Math.PI * ul) : 0);
    drawF(E.inOutC(seg(t, 0.5, 0.6)));                        // la f crece hacia arriba desde la raya
    const ub = seg(t, 1.15, 0.9); burst(ub); ring(seg(t, 1.17, 0.8), 0.6);
    glow(Math.sin(Math.PI * clamp(ub / 0.8)) * 0.7, lerp(0.5, 1.2, E.outC(ub))); drawParticles(PARTS_I, t - 1.15, {grav: S * 0.9});
    shine(seg(t, 1.6, 0.6));
  }},
  11: {name: 'Icono · Big Bang', kind: 'icon', dur: 3.2, f(t) {
    const ub = seg(t, 0.05, 0.9); burst(ub);
    flash(0.1 * Math.pow(1 - clamp(t / 0.35), 2));
    glow(Math.sin(Math.PI * clamp(ub / 0.9)) * 0.6, lerp(0.3, 1.1, E.outC(ub)));
    const cu = E.inOutC(seg(t, 0.15, 1.0)), cs = Math.exp(lerp(Math.log(2.6), 0, cu));
    camera(lerp(BX, LC.x, cu), lerp(BY, LC.y, cu), cs); ring(seg(t, 0.07, 0.9), 0.6 / cs);
    drawParticles(PARTS_I, t - 0.05, {grav: S * 0.9, ws: 1 / Math.sqrt(cs)});
    fWipe(E.inOutC(seg(t, 0.45, 0.7)));
    setF({ty: -0.05 * S * (1 - E.outC(seg(t, 0.45, 0.8))), op: E.outC(seg(t, 0.45, 0.25))});
    const mid = (G.lx0 + G.lx1) / 2, ul = E.inOutC(seg(t, 1.0, 0.5)); line(lerp(mid, G.lx0, ul), lerp(mid, G.lx1, ul), 0);
  }},
  /* ---- icono: pantallas de carga ---- */
  12: {name: 'Icono · carga pulso', kind: 'icon', loop: true, dur: 1.6, glint: () => 0, f(t) { iconPulse(t); }},
  13: {name: 'Icono · carga tras intro', kind: 'icon', get loopFrom() { return CUT(5) + 1.6; }, get dur() { return CUT(5) + 3.2; },
       get exportDur() { return CUT(5) + 1.6 * 4; },
       push: t => t < CUT(5) ? introPush(5, t) : 1,
       glint: t => t < CUT(5) ? seg(t, V[5].dur - 1.05, 0.7) : 0,
       f(t) { if (t < CUT(5)) V[5].f(t); else iconPulse(t - CUT(5), E.inOutS(seg(t - CUT(5), 0, 0.8))); }},
});
/* ---- icono pequeño: carga "latido", repliegue y carga ya replegado ---- */
const SM = x => { x = clamp(x); return x * x * (3 - 2 * x); };
/* explosión escalada: k = tamaño de los rayos (0 = recogidos en el centro), kc = tamaño del núcleo */
function burstK(k, kc = k) {
  G.rays.forEach((r, i) => { const c = Math.cos(r.a), si = Math.sin(r.a);
    set(P.rays[i], 'x1', BX + r.r0 * k * c); set(P.rays[i], 'y1', BY + r.r0 * k * si);
    set(P.rays[i], 'x2', BX + r.r1 * k * c); set(P.rays[i], 'y2', BY + r.r1 * k * si);
    set(P.rays[i], 'opacity', clamp(k * 6)); });
  G.dots.forEach((d, i) => { set(P.dots[i], 'cx', BX + d.rr * k * Math.cos(d.a)); set(P.dots[i], 'cy', BY + d.rr * k * Math.sin(d.a));
    set(P.dots[i], 'r', d.r * k); set(P.dots[i], 'opacity', clamp(k * 6)); });
  set(P.core, 'r', G.core * Math.max(0, kc));
}
const LINE_G = document.querySelector('[clip-path="url(#cLine)"]');
function lineFade(op) { if (LINE_G) set(LINE_G, 'opacity', op); set(P.cutF, 'opacity', op); }
/* carga "latido" (2 s): los rayos largos y cortos se intercambian como una estrella que titila,
   el núcleo respira y un brillo recorre la raya. amt = intensidad (0 = logo quieto) */
const LAT_T = 2.0;
function iconLatido(p, amt = 1) {
  const ph = ((p % LAT_T) + LAT_T) % LAT_T / LAT_T, w = (0.5 - 0.5 * Math.cos(2 * Math.PI * ph)) * amt;
  const rl = Math.max(...G.rays.map(r => r.r1)), rs = Math.min(...G.rays.map(r => r.r1));
  G.rays.forEach((r, i) => { const lng = r.r1 > (rl + rs) / 2, c = Math.cos(r.a), si = Math.sin(r.a);
    const g = 1 + 0.10 * amt * Math.sin(2 * Math.PI * ph), r1 = (lng ? lerp(rl, rs, w) : lerp(rs, rl, w)) * g;
    set(P.rays[i], 'x1', BX + r.r0 * g * c); set(P.rays[i], 'y1', BY + r.r0 * g * si);
    set(P.rays[i], 'x2', BX + r1 * c); set(P.rays[i], 'y2', BY + r1 * si);
    set(P.rays[i], 'stroke-width', r.w * (lng ? lerp(1, 0.75, w) : lerp(1, 1.333, w))); });
  set(P.core, 'r', G.core * (1 + 0.14 * amt * Math.sin(2 * Math.PI * ph)));
  glow(0.35 * amt * (0.5 - 0.5 * Math.cos(4 * Math.PI * ph)), 0.9);
  if (amt > 0.5) shine(seg(ph, 0.12, 0.76));
}
/* repliegue (u: 0 → 1): la explosión se recoge, la raya vuelve al palo de la f y la f hace un pequeño rebote */
function iconFold(u) {
  const v = E.inOutC(seg(u, 0, 0.5)); burstK(1 - v, (1 - v) * (1 + 0.25 * Math.sin(Math.PI * v)));
  glow(0.45 * Math.sin(Math.PI * seg(u, 0.1, 0.45)), 0.8);
  const w = E.inOutC(seg(u, 0.3, 0.55)); line(lerp(G.lx0, G.fx, 0.8 * w), lerp(G.lx1, G.fx, 0.8 * w), 0);
  lineFade(1 - SM((w - 0.45) / 0.55));               // la raya se funde con la f al llegar al palo
  setF({sy: 1 - 0.06 * Math.sin(Math.PI * seg(u, 0.8, 0.2))});
}
/* carga con el icono replegado (2 s): una chispa sube por la f y en la punta salta una mini explosión que se recoge */
function foldedLoop(p) {
  const T = 2.0; p = ((p % T) + T) % T;
  burstK(0); line(G.fx, G.fx, 0);
  const us = seg(p, 0.1, 0.85), [sx, sy] = fTip(E.inOutS(us));
  spark(sx, sy, clamp(us * 6) * (1 - E.inQ(seg(p, 0.9, 0.12))), 0.8 + 0.1 * Math.sin(p * 40));
  const ub = seg(p, 0.93, 0.9), k = ub <= 0 ? 0 : 0.62 * (ub < 0.3 ? E.outC(ub / 0.3) : 1 - E.inOutS((ub - 0.3) / 0.7));
  burstK(k, Math.min(1, k * 1.5)); glow(0.55 * Math.sin(Math.PI * ub), 0.7);
}
const RAMP = 0.6, FOLD = 1.3;
Object.assign(V, {
  15: {name: 'Icono · carga latido', kind: 'icon', loop: true, dur: LAT_T, glint: () => 0, f(t) { iconLatido(t); }},
  16: {name: 'Icono · despliegue + carga + repliegue', kind: 'icon',
       get dur() { return CUT(9) + RAMP + 2 * LAT_T + RAMP + FOLD + 0.35 + 0.5; },
       push: t => t < CUT(9) ? introPush(9, t) : 1,
       glint: t => t < CUT(9) ? seg(t, V[9].dur - 1.05, 0.7) : 0,
       f(t) { if (t < CUT(9)) return V[9].f(t);
         const s = t - CUT(9), Lt = 2 * RAMP + 2 * LAT_T;
         if (s < Lt) return iconLatido(s, SM(s / RAMP) * SM((Lt - s) / RAMP));
         const sf = s - Lt; iconFold(sf / FOLD);
         if (sf > FOLD + 0.35) drawF(1 - E.inOutC(seg(sf, FOLD + 0.35, 0.5)));   // la f se recoge hacia abajo y vuelve a empezar
       }},
  17: {name: 'Icono · despliegue + repliegue + carga', kind: 'icon',
       get loopFrom() { return CUT(9) + 0.3 + FOLD; }, get dur() { return CUT(9) + 0.3 + FOLD + 2.0; },
       get exportDur() { return CUT(9) + 0.3 + FOLD + 2.0 * 3; },
       push: t => t < CUT(9) ? introPush(9, t) : 1,
       glint: t => t < CUT(9) ? seg(t, V[9].dur - 1.05, 0.7) : 0,
       f(t) { if (t < CUT(9)) return V[9].f(t);
         const s = t - CUT(9) - 0.3; if (s < FOLD) return iconFold(clamp(s / FOLD));
         iconFold(1); foldedLoop(s - FOLD); }},
  18: {name: 'Icono · despliegue + carga', kind: 'icon',
       get loopFrom() { return CUT(9) + LAT_T; }, get dur() { return CUT(9) + 2 * LAT_T; },
       get exportDur() { return CUT(9) + 4 * LAT_T; },
       push: t => t < CUT(9) ? introPush(9, t) : 1,
       glint: t => t < CUT(9) ? seg(t, V[9].dur - 1.05, 0.7) : 0,
       f(t) { if (t < CUT(9)) return V[9].f(t); const s = t - CUT(9); iconLatido(s, SM(s / RAMP)); }},
});
/* ---- anuncio animado: Xito Development se tacha con la raya de fuego, "IS NOW" y despega el logo ---- */
const ANN_T0 = 2.3;
V[14] = {name: 'Anuncio', kind: 'anuncio', get dur() { return ANN_T0 + V[2].dur; }, f(t) {
  const uo = E.outC(seg(t, 0.15, 0.7)), us = E.inOutC(seg(t, 0.95, 0.55));
  const un = E.outC(seg(t, 1.6, 0.55)), ua = E.inOutC(seg(t, 1.85, 0.5));
  annSet({old: uo, oldTy: 14 * (1 - uo), strike: us, now: un, nowTy: 12 * (1 - un), arrow: ua});
  V[2].f(Math.max(0, t - ANN_T0));
  if (us > 0 && us < 1) { const A = G.ann;                    // destello en la punta del tachado
    set(P.head, 'opacity', Math.sin(Math.PI * us)); set(P.head, 'transform', `translate(${lerp(A.sx0, A.sx1, us)} ${A.sly}) scale(0.6)`); }
}};
V[5].name = 'Icono · Despegue';
V[6].name = 'Icono · carga chispa';

/* ---------- reproductor ---------- */
const q = Q;
let cur = +(q.get('v') || START_VARIANT), t0 = performance.now(), playing = true, manual = false;
const LOOP = q.get('loop') === '1';
if (q.get('fondo') === '0') document.body.classList.add('transparente');
if ((q.get('fondo') === '0' && q.get('chispas') !== '1') || G.kind === 'icon' || q.get('chispas') === '0') AMB_ON = false;
function render(t) {
  t = Math.max(0, t); const D = V[cur].dur;
  const VV = V[cur];
  PUSH = VV.push ? VV.push(t) : VV.loop ? 1 : lerp(0.955, 1, E.outQ(seg(t, 0, D - 0.9)));   // acercamiento lento y continuo
  resetAll(); VV.f(t); ambient(t);
  glint(VV.glint ? VV.glint(t) : seg(t, D - 1.05, 0.7));       // brillo final sobre la explosión
  if (VV.loop) ambient(0);
}
window.seek = (t, v) => { manual = true; if (v) cur = v; render(t); };   // para exportar vídeo
window.DUR = v => V[v || cur].exportDur || V[v || cur].dur;
/* para usarlo como pantalla de carga en una web: llama a fireworkTerminar() cuando tu página esté lista */
window.fireworkTerminar = () => { document.body.style.transition = 'opacity .6s ease'; document.body.style.opacity = '0'; };
if (Q.get('demo')) setTimeout(window.fireworkTerminar, +Q.get('demo') * 1000);
window.IS_LOOP = v => !!V[v || cur].loop;
function play(v) { if (v) cur = v; t0 = performance.now(); playing = true; manual = false; buildUI(); }
function tick(now) {
  if (!manual && playing) {
    let t = (now - t0) / 1000;
    const VV = V[cur], lp = LOOP || VV.loop || VV.loopFrom != null;
    if (VV.loopFrom != null && t > VV.dur) t = VV.loopFrom + (t - VV.loopFrom) % (VV.dur - VV.loopFrom);   // intro y luego bucle
    else if (t > VV.dur + (lp && !VV.loop ? 0.6 : 0)) { if (lp) { t0 = now; t = 0; } else { t = VV.dur; playing = false; } }
    render(t);
  }
  requestAnimationFrame(tick);
}
function buildUI() {
  const ui = $('ui');
  if (q.get('ui') === '0') { ui.classList.add('oculto'); return; }
  ui.innerHTML = '';
  const keys = SHOW_MENU ? Object.keys(V).filter(k => (V[k].kind || 'logo') === (G.kind || 'logo')) : [cur];
  keys.forEach(k => { const b = document.createElement('button');
    b.textContent = SHOW_MENU ? `${k} · ${V[k].name}` : '↻ Repetir';
    if (SHOW_MENU && +k === cur) b.classList.add('on');
    b.onclick = e => { e.stopPropagation(); play(+k); }; ui.appendChild(b); });
  if (SHOW_MENU) { const b = document.createElement('button'); b.textContent = '↻ Repetir';
    b.onclick = e => { e.stopPropagation(); play(); }; ui.appendChild(b); }
}
svg.addEventListener('click', () => play());
addEventListener('keydown', e => { if (e.key === 'r' || e.key === 'R') play(); if (V[e.key]) play(+e.key); });
if (matchMedia('(prefers-reduced-motion: reduce)').matches && !q.get('v')) { render(99); playing = false; }
buildUI(); render(0); requestAnimationFrame(tick);
