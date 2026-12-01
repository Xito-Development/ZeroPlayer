// Idioma de la web (español, inglés, portugués, francés, alemán e italiano). El español y el inglés van dentro de
// cada página; los demás se cargan de assets/i18n/<idioma>.json. Se recuerda en localStorage («zp-lang»), igual
// que en el Web Player.
window.ZPLang = (function () {
  const LANGS = ["es", "en", "pt", "fr", "de", "it"];
  const NAMES = { es: "Español", en: "English", pt: "Português", fr: "Français", de: "Deutsch", it: "Italiano" };
  const base = (document.currentScript && document.currentScript.src || "").replace(/assets\/site\/lang\.js.*$/, "");
  let cur = "";
  try { cur = localStorage.getItem("zp-lang") || ""; } catch (e) {}
  if (!LANGS.includes(cur)) { cur = (navigator.language || "en").slice(0, 2).toLowerCase(); if (!LANGS.includes(cur)) cur = "en"; }
  const cache = {};
  function load(l) {
    if (l === "es" || l === "en") return Promise.resolve(null);
    return cache[l] || (cache[l] = fetch(base + "assets/i18n/" + l + ".json").then(r => r.ok ? r.json() : null).catch(() => null));
  }
  function setup(sel, onChange) {
    sel.innerHTML = LANGS.map(l => '<option value="' + l + '">' + NAMES[l] + "</option>").join("");
    sel.value = cur;
    sel.onchange = () => { cur = sel.value; try { localStorage.setItem("zp-lang", cur); } catch (e) {} onChange(cur); };
  }
  return { LANGS, NAMES, get lang() { return cur; }, load, setup };
})();
