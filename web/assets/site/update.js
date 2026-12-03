// Aviso de «hay una versión nueva de la web» (2.26). Mientras la página está abierta mira cada pocos minutos si la
// página (o lang.js) ha cambiado en el servidor; si es así, sale una barra abajo para recargar. No envía nada:
// solo vuelve a pedir la misma página, sin guardar en caché.
(function () {
  if (!/^https?:$/.test(location.protocol) || !window.fetch) return;
  const TXT = {
    es: ["Hay una nueva versión de la web", "Recarga para verla.", "Recargar", "Cerrar"],
    en: ["There's a new version of this site", "Refresh to see it.", "Refresh", "Close"],
    pt: ["Há uma nova versão do site", "Recarrega para a ver.", "Recarregar", "Fechar"],
    fr: ["Une nouvelle version du site est disponible", "Actualise pour la voir.", "Actualiser", "Fermer"],
    de: ["Es gibt eine neue Version der Website", "Lade neu, um sie zu sehen.", "Neu laden", "Schließen"],
    it: ["C'è una nuova versione del sito", "Ricarica per vederla.", "Ricarica", "Chiudi"],
  };
  const lang = () => {
    const l = (window.ZPLang && ZPLang.lang) || document.documentElement.lang || navigator.language || "en";
    return TXT[l.slice(0, 2)] ? l.slice(0, 2) : "en";
  };
  const me = document.currentScript && document.currentScript.src;
  const urls = [location.pathname, me ? me.replace(/update\.js.*$/, "lang.js") : null].filter(Boolean);
  const EVERY = 5 * 60 * 1000;

  async function sig(u) {
    const r = await fetch(u, { cache: "no-store", credentials: "same-origin" });
    if (!r.ok) return null;
    const e = r.headers.get("etag");
    const t = await r.text();
    if (e) return e.replace(/^W\//, "");
    if (window.crypto && crypto.subtle) {
      const h = await crypto.subtle.digest("SHA-256", new TextEncoder().encode(t));
      return Array.from(new Uint8Array(h).slice(0, 12), b => b.toString(16).padStart(2, "0")).join("");
    }
    let h = 0; for (let i = 0; i < t.length; i++) h = (h * 31 + t.charCodeAt(i)) | 0;
    return t.length + ":" + h;
  }
  async function all() {
    try { return (await Promise.all(urls.map(sig))).join("|"); } catch (e) { return null; }
  }

  let first = null, last = 0, shown = false, timer = 0;
  async function check() {
    if (shown || document.hidden) return;
    last = Date.now();
    const s = await all();
    if (!s || s.includes("null")) return;
    if (first == null) { first = s; return; }
    if (s !== first) show();
  }

  function show() {
    shown = true; clearInterval(timer);
    const t = TXT[lang()];
    const st = document.createElement("style");
    st.textContent =
      "#zp-upd{position:fixed;left:50%;bottom:20px;z-index:9999;display:flex;align-items:center;gap:14px;max-width:calc(100vw - 32px);" +
      "padding:12px 12px 12px 18px;border-radius:20px;background:rgba(22,22,25,.94);border:1px solid rgba(255,255,255,.12);color:#f5f5f7;" +
      "box-shadow:0 18px 50px rgba(0,0,0,.55);backdrop-filter:blur(14px);-webkit-backdrop-filter:blur(14px);font:14.5px/1.35 Inter,system-ui,-apple-system,'Segoe UI',sans-serif;" +
      "transform:translate(-50%,140%);opacity:0;transition:transform .45s cubic-bezier(.2,.8,.2,1),opacity .3s}" +
      "#zp-upd.on{transform:translate(-50%,0);opacity:1}" +
      "#zp-upd .d{width:10px;height:10px;flex:none;border-radius:50%;background:#19c37d;box-shadow:0 0 0 4px rgba(25,195,125,.2)}" +
      "#zp-upd b{display:block;font-weight:600}#zp-upd span{color:#a1a1a6;font-size:13px}" +
      "#zp-upd button{font:inherit;cursor:pointer;border:0}" +
      "#zp-upd .r{flex:none;padding:9px 16px;border-radius:999px;background:#19c37d;color:#03140c;font-weight:700}" +
      "#zp-upd .r:hover{background:#5df2b0}" +
      "#zp-upd .x{flex:none;width:32px;height:32px;border-radius:50%;background:none;color:#86868b;font-size:20px;line-height:1}" +
      "#zp-upd .x:hover{background:rgba(255,255,255,.08);color:#fff}" +
      "@media (max-width:520px){#zp-upd{left:16px;right:16px;bottom:16px;transform:translateY(140%);max-width:none}#zp-upd.on{transform:none}}" +
      "@media (prefers-reduced-motion:reduce){#zp-upd{transition:none}}";
    document.head.appendChild(st);
    const box = document.createElement("div");
    box.id = "zp-upd"; box.setAttribute("role", "status"); box.setAttribute("aria-live", "polite");
    box.innerHTML = '<i class="d"></i><div><b></b><span></span></div><button class="r" type="button"></button><button class="x" type="button">×</button>';
    box.querySelector("b").textContent = t[0];
    box.querySelector("span").textContent = t[1];
    box.querySelector(".r").textContent = t[2];
    box.querySelector(".x").setAttribute("aria-label", t[3]);
    box.querySelector(".r").onclick = () => location.reload();
    box.querySelector(".x").onclick = () => { box.classList.remove("on"); setTimeout(() => box.remove(), 500); };
    document.body.appendChild(box);
    requestAnimationFrame(() => requestAnimationFrame(() => box.classList.add("on")));
  }

  setTimeout(check, 4000);
  timer = setInterval(check, EVERY);
  document.addEventListener("visibilitychange", () => { if (!document.hidden && Date.now() - last > 60000) check(); });
})();
