// La web en una tele (2.27): en el navegador de una tele (Android TV, Fire TV, Samsung, LG…) la página se maneja
// con el mando (flechas para moverse, OK para pulsar) y arriba sale lo que sirve en la tele: ZeroPlayer TV y el
// Web Player en modo TV. Se activa sola en las teles; ?tv=1 lo fuerza y ?tv=0 lo quita. No envía nada.
(function () {
  const UA = /SMART-?TV|SmartTV|Tizen|Web0S|webOS|NetCast|BRAVIA|HbbTV|Android TV|\bAFT[A-Z0-9]+|GoogleTV|Google TV|CrKey|Roku|VIDAA|Hisense|Viera|Opera TV|AppleTV|Vewd|PlayStation|Xbox/i;
  let on;
  try {
    const q = new URLSearchParams(location.search).get("tv");
    if (q === "1" || q === "0") localStorage.setItem("zpTv", q);
    const v = localStorage.getItem("zpTv");
    on = v ? v === "1" : UA.test(navigator.userAgent);
  } catch (e) { on = UA.test(navigator.userAgent); }
  if (!on) return;

  const TXT = {
    es: ["Estás en una tele", "Instala ZeroPlayer TV (hecha para el mando) o usa el Web Player aquí mismo.", "Descargar ZeroPlayer TV", "Web Player en modo TV", "Flechas: moverte · OK: elegir"],
    en: ["You're on a TV", "Install ZeroPlayer TV (made for the remote) or use the Web Player right here.", "Download ZeroPlayer TV", "Web Player in TV mode", "Arrows: move · OK: select"],
    pt: ["Estás numa TV", "Instala o ZeroPlayer TV (feito para o comando) ou usa o Web Player aqui mesmo.", "Transferir ZeroPlayer TV", "Web Player em modo TV", "Setas: mover · OK: escolher"],
    fr: ["Tu es sur une télé", "Installe ZeroPlayer TV (faite pour la télécommande) ou utilise le Web Player ici même.", "Télécharger ZeroPlayer TV", "Web Player en mode TV", "Flèches : se déplacer · OK : choisir"],
    de: ["Du bist auf einem Fernseher", "Installiere ZeroPlayer TV (für die Fernbedienung gemacht) oder nutze den Web Player direkt hier.", "ZeroPlayer TV herunterladen", "Web Player im TV-Modus", "Pfeile: bewegen · OK: auswählen"],
    it: ["Sei su una TV", "Installa ZeroPlayer TV (fatta per il telecomando) o usa il Web Player qui.", "Scarica ZeroPlayer TV", "Web Player in modalità TV", "Frecce: muoverti · OK: scegliere"],
  };
  const lang = () => {
    const l = (window.ZPLang && ZPLang.lang) || document.documentElement.lang || navigator.language || "en";
    return TXT[l.slice(0, 2)] ? l.slice(0, 2) : "en";
  };
  const root = location.pathname.startsWith("/download") || location.pathname.startsWith("/privacy") ? "../" : "";

  function start() {
    document.body.classList.add("tv");
    const st = document.createElement("style");
    st.textContent =
      "body.tv a:focus,body.tv button:focus,body.tv [tabindex]:focus,body.tv summary:focus{outline:4px solid #5df2b0!important;outline-offset:4px;border-radius:14px;box-shadow:0 0 0 10px rgba(93,242,176,.2)}" +
      "#zp-tv{margin:84px auto 0;max-width:min(1100px,calc(100vw - 32px));display:flex;flex-wrap:wrap;align-items:center;gap:18px;padding:22px 26px;border-radius:26px;" +
      "background:linear-gradient(135deg,rgba(25,195,125,.22),rgba(255,255,255,.06));border:1px solid rgba(93,242,176,.35);color:#f5f5f7;font:16px/1.4 Inter,system-ui,sans-serif;position:relative;z-index:5}" +
      "#zp-tv .tx{flex:1;min-width:260px}#zp-tv b{display:block;font-size:24px;margin-bottom:4px}#zp-tv span{color:#c9c9cf}" +
      "#zp-tv a{display:inline-flex;align-items:center;padding:14px 24px;border-radius:99px;font-weight:700;text-decoration:none;font-size:18px}" +
      "#zp-tv a.p{background:#19c37d;color:#04120b}#zp-tv a.g{background:rgba(255,255,255,.12);color:#fff}" +
      "#zp-tv small{flex-basis:100%;color:#a1a1a6;font-size:13px}";
    document.head.appendChild(st);
    const t = TXT[lang()];
    const box = document.createElement("div");
    box.id = "zp-tv";
    box.innerHTML = '<div class="tx"><b></b><span></span></div><a class="p"></a><a class="g"></a><small></small>';
    box.querySelector("b").textContent = t[0];
    box.querySelector("span").textContent = t[1];
    const dl = box.querySelector("a.p"); dl.textContent = t[2]; dl.href = root + "download/#tv";
    const wp = box.querySelector("a.g"); wp.textContent = t[3]; wp.href = root + "web-player/?tv=1";
    box.querySelector("small").textContent = t[4];
    const anchor = document.querySelector("header") || document.body.firstElementChild;
    // Arriba del todo, justo debajo del menú.
    if (anchor && anchor.parentNode) anchor.parentNode.insertBefore(box, anchor); else document.body.prepend(box);
    // En la página de descargas, directo a la app de la tele.
    const tvSec = document.getElementById("tv");
    if (tvSec && location.pathname.startsWith("/download")) {
      box.style.display = "none";
      setTimeout(() => {
        tvSec.scrollIntoView({ block: "start" });
        const b = document.querySelector('a[data-i="tvapk"]');
        if (b) b.focus({ preventScroll: true });
      }, 200);
    } else setTimeout(() => { dl.focus({ preventScroll: true }); window.scrollTo(0, 0); }, 200);
  }

  function visible(el) {
    const r = el.getBoundingClientRect();
    if (r.width < 2 || r.height < 2) return false;
    const s = getComputedStyle(el);
    // (Las partes que aparecen al bajar empiezan transparentes: cuentan igual.)
    return s.visibility !== "hidden" && s.display !== "none";
  }
  function move(dir) {
    const list = [...document.querySelectorAll("a[href],button,input,select,summary,[tabindex]:not([tabindex='-1'])")].filter(visible);
    const cur = document.activeElement;
    if (!cur || cur === document.body || !list.includes(cur)) { (list.find(e => e.closest("#zp-tv")) || list[0])?.focus(); return; }
    const a = cur.getBoundingClientRect(), ax = a.left + a.width / 2, ay = a.top + a.height / 2;
    let best = null, bd = Infinity;
    for (const el of list) {
      if (el === cur) continue;
      const b = el.getBoundingClientRect(), bx = b.left + b.width / 2, by = b.top + b.height / 2;
      const ov = Math.min(a.bottom, b.bottom) - Math.max(a.top, b.top) > 0, oh = Math.min(a.right, b.right) - Math.max(a.left, b.left) > 0;
      let m, c;
      if (dir === "ArrowRight") { if (bx <= ax + 2) continue; m = Math.max(0, b.left - a.right); c = ov ? 0 : Math.abs(by - ay); }
      else if (dir === "ArrowLeft") { if (bx >= ax - 2) continue; m = Math.max(0, a.left - b.right); c = ov ? 0 : Math.abs(by - ay); }
      else if (dir === "ArrowDown") { if (by <= ay + 2) continue; m = Math.max(0, b.top - a.bottom); c = oh ? 0 : Math.abs(bx - ax); }
      else { if (by >= ay - 2) continue; m = Math.max(0, a.top - b.bottom); c = oh ? 0 : Math.abs(bx - ax); }
      const d = m + c * 2.2;
      if (d < bd) { bd = d; best = el; }
    }
    if (best) { best.focus({ preventScroll: true }); best.scrollIntoView({ block: "center", inline: "nearest", behavior: "smooth" }); }
    else window.scrollBy({ top: dir === "ArrowDown" ? 300 : dir === "ArrowUp" ? -300 : 0, behavior: "smooth" });
  }
  document.addEventListener("keydown", e => {
    const k = e.key && e.key !== "Unidentified" ? e.key : ({ 37: "ArrowLeft", 38: "ArrowUp", 39: "ArrowRight", 40: "ArrowDown" })[e.keyCode] || "";
    if (!k.startsWith("Arrow")) return;
    const t = e.target;
    if (t && (t.tagName === "TEXTAREA" || (t.tagName === "INPUT" && (k === "ArrowLeft" || k === "ArrowRight")))) return;
    e.preventDefault();
    move(k);
  }, true);

  if (document.readyState === "loading") document.addEventListener("DOMContentLoaded", start); else start();
})();
