(() => {
  const adapter = globalThis.PresenterSlides;
  if (!adapter || !/\/presentation\/(?:u\/\d+\/)?d\//.test(location.pathname)) return;
  let port, observer, poll, reconnect, debounce, last = "", force = false, stopped = false;
  let previewBusy = false, lastRefresh = 0, lastCatalog = "";
  const cache = new Map();
  const isTop = window === window.top;
  const send = message => { try { port?.postMessage(message); } catch { /* Worker is restarting. */ } };
  function sample() {
    if (isTop) {
      const slideIds = [...document.querySelectorAll(".punch-filmstrip-thumbnail[data-slide-page-id]")]
        .map(element => element.getAttribute("data-slide-page-id")).filter(id => adapter.idPattern.test(id)).slice(0, 10_000);
      const catalog = JSON.stringify(slideIds);
      if (slideIds.length && (catalog !== lastCatalog || force)) { lastCatalog = catalog; send({ type: "catalog", slideIds }); }
    }
    const state = adapter.read(document, location);
    if (!state || (!isTop && state.mode !== "presenting")) return;
    const signature = JSON.stringify(state);
    if (signature !== last || force || (state.mode === "presenting" && Date.now() - lastRefresh >= 30_000)) {
      lastRefresh = Date.now();
      last = signature;
      force = false;
      send({ type: "observed", state });
    }
  }
  function schedule(refresh = false) {
    force ||= refresh;
    clearTimeout(debounce);
    debounce = setTimeout(sample, 100);
  }
  async function preview(slideId, requestId, exportedSvg) {
    if (previewBusy) return send({ type: "preview", requestId, slideId, error: "busy" });
    previewBusy = true;
    let stage = "export request";
    try {
      if (typeof exportedSvg !== "string" || exportedSvg.length > 8 * 1024 * 1024) throw new Error("export unavailable");
      const digest = await crypto.subtle.digest("SHA-256", new TextEncoder().encode(exportedSvg));
      const contentHash = [...new Uint8Array(digest)].map(byte => byte.toString(16).padStart(2, "0")).join("");
      let item = cache.get(slideId);
      if (!item || item.contentHash !== contentHash) {
        const svg = exportedSvg;
        stage = "validating SVG";
        const xml = new DOMParser().parseFromString(svg, "image/svg+xml");
        if (xml.querySelector('parsererror, script, foreignObject') || xml.documentElement.localName !== "svg") throw new Error("invalid export");
        // Only self-contained exports; raw filmstrip SVGs can silently omit assets.
        if ([...xml.querySelectorAll('[href], [*|href]')].some(el => [...el.attributes].some(a => a.localName === "href" && !/^(data:image\/|#)/.test(a.value)))) throw new Error("external image");
        stage = "rendering SVG";
        const image = new Image();
        const url = URL.createObjectURL(new Blob([svg], { type: "image/svg+xml" }));
        try {
          await new Promise((resolve, reject) => {
            const timeout = setTimeout(() => reject(new Error("Image decode timed out")), 10_000);
            image.onload = () => { clearTimeout(timeout); resolve(); };
            image.onerror = () => { clearTimeout(timeout); reject(new Error("Invalid SVG image")); };
            image.src = url;
          });
          stage = "encoding PNG";
          const canvas = document.createElement("canvas");
          const box = xml.documentElement.getAttribute("viewBox")?.trim().split(/[ ,]+/).map(Number);
          const ratio = box?.length === 4 && box[2] > 0 && box[3] > 0 ? box[3] / box[2] : image.naturalHeight / image.naturalWidth;
          if (!Number.isFinite(ratio) || ratio <= 0) throw new Error("Invalid dimensions");
          canvas.width = Math.min(800, Math.round(1600 / ratio));
          canvas.height = Math.max(1, Math.round(canvas.width * ratio));
          canvas.getContext("2d").drawImage(image, 0, 0, canvas.width, canvas.height);
          let dataUrl = canvas.toDataURL("image/png");
          if (dataUrl.length > 699_074) {
            const smaller = document.createElement("canvas"); smaller.width = Math.max(1, Math.round(canvas.width / 2)); smaller.height = Math.max(1, Math.round(canvas.height / 2));
            smaller.getContext("2d").drawImage(canvas, 0, 0, smaller.width, smaller.height);
            dataUrl = smaller.toDataURL("image/png");
          }
          if (dataUrl.length > 699_074) throw new Error("preview too large");
          item = { dataUrl, contentHash };
          cache.delete(slideId); cache.set(slideId, item);
          while (cache.size > 6) cache.delete(cache.keys().next().value);
        } finally { URL.revokeObjectURL(url); }
      }
      send({ type: "preview", requestId, slideId, dataUrl: item.dataUrl });
    } catch (error) {
      console.warn("Presenter Pal preview failed during", stage);
      send({ type: "preview", requestId, slideId, error: `Static preview unavailable (${stage}).` });
    } finally { previewBusy = false; }
  }
  function connect() {
    if (stopped) return;
    try {
      port = chrome.runtime.connect({ name: "presenter-pal-player" });
      port.onMessage.addListener(message => {
        if (message.type === "sync") schedule(true);
        if (message.type === "navigate") {
          const result = adapter.navigate(document, message.command);
          send({ type: "navigation", result });
          schedule(true); // Boundary/animation commands may retain the same slide.
        }
        if (message.type === "preview.request" && adapter.idPattern.test(message.slideId)) preview(message.slideId, message.requestId, message.svg);
      });
      port.onDisconnect.addListener(() => { port = null; if (!stopped) reconnect = setTimeout(connect, 1000); });
      schedule(true);
    } catch { stop(); } // Invalidated extension context: user must refresh this tab.
  }
  function stop() {
    stopped = true; observer?.disconnect(); clearInterval(poll); clearTimeout(debounce); clearTimeout(reconnect); port?.disconnect(); cache.clear();
  }
  observer = new MutationObserver(() => schedule());
  observer.observe(document.documentElement, { subtree: true, childList: true, attributes: true, attributeFilter: ["aria-posinset", "aria-setsize", "aria-selected", "aria-label", "style", "id"] });
  // Mutations can be continuous during media/animations. Poll also detects SPA
  // transitions and provides a bounded fallback without observing every keypress.
  poll = setInterval(sample, 1000);
  document.addEventListener("keydown", e => { if (["ArrowLeft", "ArrowRight", "PageUp", "PageDown", " "].includes(e.key)) schedule(true); }, true);
  document.addEventListener("click", () => schedule(true), true);
  window.addEventListener("pagehide", stop, { once: true });
  connect();
})();
