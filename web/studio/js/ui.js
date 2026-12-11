/* ZeroPlayer Studio · piezas de interfaz: avisos, ventanas, menús y controles */
import {el, $, clamp} from './util.js';
import {t} from './i18n.js';

/* ---------- avisos ---------- */
export function toast(msg, kind = 'info', ms = 3200) {
  const box = $('#toasts');
  const n = el('div.toast.' + kind, {role: kind === 'error' ? 'alert' : 'status'}, msg);
  box.append(n);
  requestAnimationFrame(() => n.classList.add('in'));
  setTimeout(() => { n.classList.remove('in'); setTimeout(() => n.remove(), 300); }, ms);
  return n;
}

/* ---------- ventanas ---------- */
let modalStack = [];
export function modal({title, body, actions = [], wide = false, onClose, closable = true, cls = ''}) {
  const root = $('#modalRoot');
  const close = (v) => {
    if (!wrap.isConnected) return;
    wrap.classList.remove('in'); modalStack = modalStack.filter(m => m !== api);
    setTimeout(() => wrap.remove(), 220); onClose?.(v); resolveP(v);
  };
  let resolveP; const done = new Promise(r => resolveP = r);
  const foot = el('div.modal-foot');
  for (const a of actions) {
    const b = el('button.btn' + (a.primary ? '.primary' : '') + (a.danger ? '.danger' : ''), {type: 'button', onclick: async () => {
      if (a.onClick) { const r = await a.onClick(b); if (r === false) return; }
      if (a.close !== false) close(a.value ?? a.label);
    }}, a.label);
    foot.append(b);
  }
  const head = el('div.modal-head', {}, el('h2', {}, title || ''), closable ? el('button.icon-btn.close', {type: 'button', 'aria-label': t('Cerrar'), onclick: () => close(null), html: ICONS.close}) : null);
  const box = el('div.modal' + (wide ? '.wide' : '') + (cls ? '.' + cls : ''), {role: 'dialog', 'aria-modal': 'true'}, head, el('div.modal-body', {}, body), actions.length ? foot : null);
  const wrap = el('div.modal-wrap', {onpointerdown: e => { if (e.target === wrap && closable) wrap.dataset.down = '1'; }, onclick: e => { if (e.target === wrap && closable && wrap.dataset.down) close(null); delete wrap.dataset.down; }}, box);
  root.append(wrap);
  requestAnimationFrame(() => wrap.classList.add('in'));
  const api = {close, done, box, body: box.querySelector('.modal-body'), closable};
  modalStack.push(api);
  setTimeout(() => { const f = box.querySelector('input:not([type=range]),textarea,select,button.primary'); if (f && !matchMedia('(pointer:coarse)').matches) f.focus(); }, 50);
  return api;
}
export const topModal = () => modalStack[modalStack.length - 1];

export function confirm(msg, {ok = t('Aceptar'), cancel = t('Cancelar'), danger = false, title = ''} = {}) {
  const m = modal({title: title || t('¿Seguro?'), body: el('p', {}, msg), actions: [{label: cancel, value: false}, {label: ok, value: true, primary: !danger, danger}]});
  return m.done.then(v => v === true);
}

export function prompt(msg, value = '', {title = '', placeholder = ''} = {}) {
  const inp = el('input.input', {value, placeholder});
  const m = modal({title: title || msg, body: el('label.field', {}, title ? el('span', {}, msg) : null, inp), actions: [{label: t('Cancelar'), value: null}, {label: t('Aceptar'), primary: true, onClick: () => { m._v = inp.value; }}]});
  inp.addEventListener('keydown', e => { if (e.key === 'Enter') { m._v = inp.value; m.close('ok'); } });
  return m.done.then(v => v === null ? null : m._v ?? null);
}

/* ---------- menú contextual ---------- */
let openMenu = null;
export function menu(x, y, items) {
  closeMenu();
  const m = el('div.ctxmenu', {role: 'menu'});
  for (const it of items) {
    if (!it) continue;
    if (it === '-') { m.append(el('div.sep')); continue; }
    m.append(el('button', {type: 'button', role: 'menuitem', disabled: it.disabled, class: it.danger ? 'danger' : null, onclick: () => { closeMenu(); it.onClick(); }},
      it.icon ? el('span.mi', {html: ICONS[it.icon] || ''}) : el('span.mi'), el('span', {}, it.label), it.key ? el('kbd', {}, it.key) : null));
  }
  document.body.append(m);
  const r = m.getBoundingClientRect();
  m.style.left = clamp(x, 4, innerWidth - r.width - 4) + 'px';
  m.style.top = clamp(y, 4, innerHeight - r.height - 4) + 'px';
  openMenu = m;
  setTimeout(() => addEventListener('pointerdown', outside, true), 0);
  return m;
}
function outside(e) { if (openMenu && !openMenu.contains(e.target)) closeMenu(); }
export function closeMenu() { if (openMenu) { openMenu.remove(); openMenu = null; removeEventListener('pointerdown', outside, true); } }

/* ---------- controles de formulario ---------- */
/** Fila con deslizador y valor. fmt da el texto del valor */
export function slider(label, value, {min = 0, max = 1, step = 0.01, fmt = v => v, onInput, onChange, reset = null, hint = ''} = {}) {
  const out = el('output', {}, fmt(value));
  const r = el('input', {type: 'range', min, max, step, value});
  r.addEventListener('input', () => { out.textContent = fmt(+r.value); onInput?.(+r.value); });
  r.addEventListener('change', () => onChange?.(+r.value));
  const row = el('div.ctl', {title: hint}, el('div.ctl-top', {}, el('span', {}, label), out), r);
  if (reset != null) row.addEventListener('dblclick', e => { if (e.target === r) return; r.value = reset; out.textContent = fmt(reset); onInput?.(reset); onChange?.(reset); });
  r.addEventListener('dblclick', () => { if (reset == null) return; r.value = reset; out.textContent = fmt(reset); onInput?.(reset); onChange?.(reset); });
  return row;
}

export function select(label, value, options, onChange) {
  const s = el('select.input', {onchange: () => onChange(s.value)});
  for (const o of options) { const [v, txt] = Array.isArray(o) ? o : [o, o]; s.append(el('option', {value: v, selected: String(v) === String(value)}, txt)); }
  return label ? el('label.ctl', {}, el('div.ctl-top', {}, el('span', {}, label)), s) : s;
}

export function toggle(label, checked, onChange, hint = '') {
  const i = el('input', {type: 'checkbox', checked, onchange: () => onChange(i.checked)});
  return el('label.switch', {title: hint}, i, el('span.track'), el('span.lbl', {}, label));
}

export function color(label, value, onChange) {
  const i = el('input', {type: 'color', value: value || '#ffffff', oninput: () => onChange(i.value, false), onchange: () => onChange(i.value, true)});
  return el('label.ctl.color', {}, el('div.ctl-top', {}, el('span', {}, label)), i);
}

export function segmented(options, value, onChange, cls = '') {
  const wrap = el('div.seg' + cls);
  for (const o of options) {
    const [v, txt, icon] = Array.isArray(o) ? o : [o, o];
    const b = el('button', {type: 'button', class: String(v) === String(value) ? 'on' : null, title: icon ? txt : null, onclick: () => { for (const x of wrap.children) x.classList.remove('on'); b.classList.add('on'); onChange(v); }},
      icon ? el('span', {html: ICONS[icon] || ''}) : txt);
    wrap.append(b);
  }
  return wrap;
}

export function section(title, ...children) {
  return el('details.sec', {open: true}, el('summary', {}, title), el('div.sec-body', {}, ...children));
}

export function progressBox() {
  const bar = el('div.progress', {}, el('div.fill'));
  const txt = el('div.progress-txt');
  return {node: el('div.progress-box', {}, bar, txt), set(u, label) { bar.firstChild.style.width = clamp(u * 100, 0, 100).toFixed(1) + '%'; if (label != null) txt.textContent = label; }};
}

/* ---------- iconos (SVG en línea, trazos sencillos) ---------- */
const sv = d => `<svg viewBox="0 0 24 24" aria-hidden="true" fill="none" stroke="currentColor" stroke-width="1.9" stroke-linecap="round" stroke-linejoin="round">${d}</svg>`;
export const ICONS = {
  play: '<svg viewBox="0 0 24 24" aria-hidden="true"><path fill="currentColor" d="M7 4.8v14.4a1 1 0 0 0 1.5.86l12-7.2a1 1 0 0 0 0-1.72l-12-7.2A1 1 0 0 0 7 4.8z"/></svg>',
  pause: '<svg viewBox="0 0 24 24" aria-hidden="true"><rect fill="currentColor" x="6" y="4.5" width="4.2" height="15" rx="1.2"/><rect fill="currentColor" x="13.8" y="4.5" width="4.2" height="15" rx="1.2"/></svg>',
  stop: sv('<rect x="6" y="6" width="12" height="12" rx="2"/>'),
  start: sv('<path d="M6 5v14M19 6l-9 6 9 6z"/>'),
  end: sv('<path d="M18 5v14M5 6l9 6-9 6z"/>'),
  prev: sv('<path d="M11 6l-6 6 6 6M19 6l-6 6 6 6"/>'),
  next: sv('<path d="M13 6l6 6-6 6M5 6l6 6-6 6"/>'),
  undo: sv('<path d="M9 14L4 9l5-5"/><path d="M4 9h10.5a5.5 5.5 0 0 1 0 11H11"/>'),
  redo: sv('<path d="M15 14l5-5-5-5"/><path d="M20 9H9.5a5.5 5.5 0 0 0 0 11H13"/>'),
  split: sv('<path d="M12 3v18M6 7l-3 5 3 5M18 7l3 5-3 5"/>'),
  trash: sv('<path d="M4 7h16M10 11v6M14 11v6M6 7l1 13h10l1-13M9 7V4h6v3"/>'),
  copy: sv('<rect x="8" y="8" width="12" height="12" rx="2"/><path d="M16 8V5a1 1 0 0 0-1-1H5a1 1 0 0 0-1 1v10a1 1 0 0 0 1 1h3"/>'),
  magnet: sv('<path d="M6 3v8a6 6 0 0 0 12 0V3h-4v8a2 2 0 0 1-4 0V3z"/><path d="M6 7h4M14 7h4"/>'),
  plus: sv('<path d="M12 5v14M5 12h14"/>'),
  minus: sv('<path d="M5 12h14"/>'),
  close: sv('<path d="M6 6l12 12M18 6L6 18"/>'),
  marker: sv('<path d="M6 3h12v13l-6 5-6-5z"/>'),
  loop: sv('<path d="M17 2l4 4-4 4"/><path d="M3 11V9a3 3 0 0 1 3-3h15M7 22l-4-4 4-4"/><path d="M21 13v2a3 3 0 0 1-3 3H3"/>'),
  metro: sv('<path d="M8 21h8l-3-17h-2z"/><path d="M12 15l6-8"/><path d="M6 21h12"/>'),
  share: sv('<circle cx="18" cy="5" r="3"/><circle cx="6" cy="12" r="3"/><circle cx="18" cy="19" r="3"/><path d="M8.6 13.5l6.8 4M15.4 6.5l-6.8 4"/>'),
  export: sv('<path d="M12 3v12M7 10l5 5 5-5"/><path d="M5 21h14"/>'),
  gear: sv('<circle cx="12" cy="12" r="3"/><path d="M19.4 15a1.7 1.7 0 0 0 .3 1.8l.1.1a2 2 0 1 1-2.8 2.8l-.1-.1a1.7 1.7 0 0 0-1.8-.3 1.7 1.7 0 0 0-1 1.5V21a2 2 0 1 1-4 0v-.1a1.7 1.7 0 0 0-1.1-1.5 1.7 1.7 0 0 0-1.8.3l-.1.1a2 2 0 1 1-2.8-2.8l.1-.1a1.7 1.7 0 0 0 .3-1.8 1.7 1.7 0 0 0-1.5-1H3a2 2 0 1 1 0-4h.1a1.7 1.7 0 0 0 1.5-1.1 1.7 1.7 0 0 0-.3-1.8l-.1-.1a2 2 0 1 1 2.8-2.8l.1.1a1.7 1.7 0 0 0 1.8.3H9a1.7 1.7 0 0 0 1-1.5V3a2 2 0 1 1 4 0v.1a1.7 1.7 0 0 0 1 1.5 1.7 1.7 0 0 0 1.8-.3l.1-.1a2 2 0 1 1 2.8 2.8l-.1.1a1.7 1.7 0 0 0-.3 1.8V9a1.7 1.7 0 0 0 1.5 1H21a2 2 0 1 1 0 4h-.1a1.7 1.7 0 0 0-1.5 1z"/>'),
  media: sv('<rect x="3" y="5" width="18" height="14" rx="2"/><path d="M10 9l5 3-5 3z"/>'),
  text: sv('<path d="M5 6V4h14v2M12 4v16M9 20h6"/>'),
  trans: sv('<rect x="3" y="6" width="9" height="12" rx="1.5"/><rect x="12" y="6" width="9" height="12" rx="1.5" opacity=".5"/><path d="M12 3v18"/>'),
  fx: sv('<path d="M12 3l2.2 5.6L20 9.4l-4.4 3.8L17 19l-5-3-5 3 1.4-5.8L4 9.4l5.8-.8z"/>'),
  beat: sv('<path d="M3 12h3l2-6 4 12 3-9 2 3h4"/>'),
  mixer: sv('<path d="M6 4v16M12 4v16M18 4v16"/><rect x="4" y="13" width="4" height="3" rx="1"/><rect x="10" y="7" width="4" height="3" rx="1"/><rect x="16" y="11" width="4" height="3" rx="1"/>'),
  mic: sv('<rect x="9" y="3" width="6" height="11" rx="3"/><path d="M5 11a7 7 0 0 0 14 0M12 18v3"/>'),
  upload: sv('<path d="M12 15V3M7 8l5-5 5 5"/><path d="M5 21h14"/>'),
  folder: sv('<path d="M3 7a2 2 0 0 1 2-2h4l2 2h8a2 2 0 0 1 2 2v8a2 2 0 0 1-2 2H5a2 2 0 0 1-2-2z"/>'),
  home: sv('<path d="M3 11l9-7 9 7"/><path d="M5 10v10h14V10"/>'),
  eye: sv('<path d="M2 12s3.5-7 10-7 10 7 10 7-3.5 7-10 7S2 12 2 12z"/><circle cx="12" cy="12" r="3"/>'),
  eyeOff: sv('<path d="M3 3l18 18M10.6 5.1A10 10 0 0 1 12 5c6.5 0 10 7 10 7a17 17 0 0 1-3 3.9M6.6 6.6A17 17 0 0 0 2 12s3.5 7 10 7a9.7 9.7 0 0 0 5.4-1.6"/>'),
  lock: sv('<rect x="5" y="11" width="14" height="10" rx="2"/><path d="M8 11V7a4 4 0 0 1 8 0v4"/>'),
  unlock: sv('<rect x="5" y="11" width="14" height="10" rx="2"/><path d="M8 11V7a4 4 0 0 1 7.5-2"/>'),
  more: sv('<circle cx="5" cy="12" r="1"/><circle cx="12" cy="12" r="1"/><circle cx="19" cy="12" r="1"/>'),
  zoomIn: sv('<circle cx="11" cy="11" r="7"/><path d="M21 21l-4.3-4.3M11 8v6M8 11h6"/>'),
  zoomOut: sv('<circle cx="11" cy="11" r="7"/><path d="M21 21l-4.3-4.3M8 11h6"/>'),
  fit: sv('<path d="M4 9V4h5M20 9V4h-5M4 15v5h5M20 15v5h-5"/>'),
  camera: sv('<path d="M3 8a2 2 0 0 1 2-2h2l2-2h6l2 2h2a2 2 0 0 1 2 2v10a2 2 0 0 1-2 2H5a2 2 0 0 1-2-2z"/><circle cx="12" cy="13" r="3.5"/>'),
  full: sv('<path d="M4 9V4h5M20 9V4h-5M4 15v5h5M20 15v5h-5"/>'),
  qr: sv('<rect x="3" y="3" width="7" height="7"/><rect x="14" y="3" width="7" height="7"/><rect x="3" y="14" width="7" height="7"/><path d="M14 14h3v3h-3zM20 14v3M14 20h3M20 20v1"/>'),
  key: sv('<circle cx="7" cy="15" r="4"/><path d="M10 12l10-10M16 6l3 3"/>'),
  wave: sv('<path d="M2 12h2M6 8v8M10 5v14M14 8v8M18 10v4M22 12h0"/>'),
  info: sv('<circle cx="12" cy="12" r="9"/><path d="M12 11v6M12 7.5v.5"/>'),
  check: sv('<path d="M5 12l5 5 9-10"/>'),
  sun: sv('<circle cx="12" cy="12" r="4"/><path d="M12 2v2M12 20v2M4.9 4.9l1.4 1.4M17.7 17.7l1.4 1.4M2 12h2M20 12h2M4.9 19.1l1.4-1.4M17.7 6.3l1.4-1.4"/>'),
  vol: sv('<path d="M4 9h4l5-4v14l-5-4H4z"/><path d="M16.5 8.5a5 5 0 0 1 0 7M19 6a8.5 8.5 0 0 1 0 12"/>'),
  mute: sv('<path d="M4 9h4l5-4v14l-5-4H4z"/><path d="M17 9l5 6M22 9l-5 6"/>'),
  speed: sv('<path d="M12 14l4-6"/><path d="M3.5 18a9.5 9.5 0 1 1 17 0"/>'),
  grid: sv('<rect x="3" y="3" width="7" height="7" rx="1"/><rect x="14" y="3" width="7" height="7" rx="1"/><rect x="3" y="14" width="7" height="7" rx="1"/><rect x="14" y="14" width="7" height="7" rx="1"/>'),
  scissors: sv('<circle cx="6" cy="6" r="3"/><circle cx="6" cy="18" r="3"/><path d="M8.1 8.1L20 20M8.1 15.9L20 4"/>'),
  sparkle: sv('<path d="M12 3v4M12 17v4M3 12h4M17 12h4M6 6l2.5 2.5M15.5 15.5L18 18M6 18l2.5-2.5M15.5 8.5L18 6"/>'),
  bug: sv('<rect x="8" y="6" width="8" height="14" rx="4"/><path d="M12 6V3M4 13h4M16 13h4M5 7l3 2M19 7l-3 2M5 19l3-2M19 19l-3-2"/>'),
  link: sv('<path d="M10 14a5 5 0 0 0 7 0l3-3a5 5 0 0 0-7-7l-1 1"/><path d="M14 10a5 5 0 0 0-7 0l-3 3a5 5 0 0 0 7 7l1-1"/>'),
  unlink: sv('<path d="M10 14a5 5 0 0 0 7 0l3-3a5 5 0 0 0-7-7l-1 1"/><path d="M14 10a5 5 0 0 0-7 0l-3 3a5 5 0 0 0 7 7l1-1"/><path d="M3 3l18 18"/>'),
  youtube: sv('<rect x="2.5" y="5" width="19" height="14" rx="4"/><path d="M10 9.2v5.6l4.8-2.8z" fill="currentColor"/>'),
  cloud: sv('<path d="M7 18a4.5 4.5 0 0 1-.6-8.96A6 6 0 0 1 18 9.5a4 4 0 0 1-.5 8.5z"/><path d="M12 11v5M9.8 13.2 12 11l2.2 2.2"/>'),
  search: sv('<circle cx="11" cy="11" r="7"/><path d="M21 21l-4.3-4.3"/>'),
  history: '<svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2" stroke-linecap="round" stroke-linejoin="round"><path d="M3 12a9 9 0 1 0 3-6.7"/><path d="M3 4v5h5"/><path d="M12 7v5l3 2"/></svg>',
  keyboard: sv('<rect x="2" y="6" width="20" height="12" rx="2"/><path d="M6 10h.01M10 10h.01M14 10h.01M18 10h.01M7 14h10"/>'),
};
export const icon = (name, cls = '') => el('span.ic' + cls, {html: ICONS[name] || ''});
export function iconBtn(name, title, onClick, cls = '') {
  return el('button.icon-btn' + cls, {type: 'button', title, 'aria-label': title, onclick: onClick, html: ICONS[name] || ''});
}
