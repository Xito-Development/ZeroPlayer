/* ZeroPlayer Studio · idiomas (español por defecto, inglés). Los textos se escriben en español
 * y aquí se traducen. Si falta una traducción se muestra el texto en español. */
import EN from './i18n-en.js';

const saved = (() => { try { return localStorage.getItem('zps.lang'); } catch { return null; } })();
export let lang = saved || ((navigator.language || 'es').toLowerCase().startsWith('es') ? 'es' : 'en');

export function setLang(l) { lang = l === 'en' ? 'en' : 'es'; try { localStorage.setItem('zps.lang', lang); } catch {} document.documentElement.lang = lang; }
document.documentElement.lang = lang;

export function t(s, vars) {
  let out = lang === 'en' ? (EN[s] ?? s) : s;
  if (vars) for (const [k, v] of Object.entries(vars)) out = out.split('{' + k + '}').join(v);
  return out;
}

/** Traduce los elementos con data-t (texto) y data-t-title / data-t-placeholder / data-t-aria */
export function applyI18n(root = document) {
  for (const n of root.querySelectorAll('[data-t]')) { n.dataset.tSrc ??= n.textContent.trim(); n.textContent = t(n.dataset.tSrc); }
  for (const a of ['title', 'placeholder', 'aria-label']) {
    for (const n of root.querySelectorAll(`[data-t-${a === 'aria-label' ? 'aria' : a}]`)) {
      const key = a === 'aria-label' ? 'tAria' : 't' + a[0].toUpperCase() + a.slice(1);
      n.setAttribute(a, t(n.dataset[key]));
    }
  }
}
