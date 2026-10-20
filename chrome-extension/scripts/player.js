(() => {
  const adapter = globalThis.PresenterSlides;
  if (!adapter || !/\/presentation\/(?:u\/\d+\/)?d\//.test(location.pathname)) return;
  let port, observer, poll, reconnect, debounce, last = "", force = false, stopped = false;
  let previewBusy = false;
  const cache = new Map();
  const isTop = window === window.top;
  const send = message => { try { port?.postMessage(message); } catch { /* Worker is restarting. */ } };
  function sample() {
    const state = adapter.read(document, location);
    if (!state || (!isTop && state.mode !== "presenting")) return;
    const signature = JSON.stringify(state);
    if (signature !== last || force) {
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
  async function preview(slideId, requestId) {
    if (previewBusy) return send({ type: "preview", requestId, slideId, error: "busy" });
    previewBusy = true;
    try {
      let item = cache.get(slideId);
      if (!item || Date.now() - item.time > 30_000) {
        const response = await fetch(adapter.exportUrl(location, slideId), { credentials: "include", cache: "no-store", signal: AbortSignal.timeout(15_000) });
        if (!response.ok || !response.headers.get("content-type")?.includes("image/svg+xml")) throw new Error("export unavailable");
        // Bound even chunked exports before decoding or rasterizing them.
        const reader = response.body.getReader();
        const chunks = []; let size = 0;
        try {
          while (true) {
            const {done, value} = await reader.read(); if (done) break;
            size += value.byteLength;
            if (size > 8 * 1024 * 1024) throw new Error("export too large");
            chunks.push(value);
          }
        } finally { await reader.cancel(); }
        const svg = await new Blob(chunks).text();
        const xml = new DOMParser().parseFromString(svg, "image/svg+xml");
        if (xml.querySelector('parsererror, script, foreignObject') || xml.documentElement.localName !== "svg") throw new Error("invalid export");
        // Only self-contained exports; raw filmstrip SVGs can silently omit assets.
        if ([...xml.querySelectorAll('[href], [*|href]')].some(el => [...el.attributes].some(a => a.localName === "href" && !/^(data:image\/|#)/.test(a.value)))) throw new Error("external image");
        const image = new Image();
        const url = URL.createObjectURL(new Blob([svg], { type: "image/svg+xml" }));
        try {
          await new Promise((resolve, reject) => { image.onload = resolve; image.onerror = reject; image.src = url; });
          const canvas = document.createElement("canvas");
          canvas.width = 800; canvas.height = Math.max(1, Math.min(1600, Math.round(800 * image.naturalHeight / image.naturalWidth)));
          canvas.getContext("2d").drawImage(image, 0, 0, canvas.width, canvas.height);
          let dataUrl = canvas.toDataURL("image/png");
          if (dataUrl.length > 699_074) {
            const smaller = document.createElement("canvas"); smaller.width = 400; smaller.height = Math.round(canvas.height / 2);
            smaller.getContext("2d").drawImage(canvas, 0, 0, smaller.width, smaller.height);
            dataUrl = smaller.toDataURL("image/png");
          }
          if (dataUrl.length > 699_074) throw new Error("preview too large");
          item = { dataUrl, time: Date.now() };
          cache.delete(slideId); cache.set(slideId, item);
          while (cache.size > 6) cache.delete(cache.keys().next().value);
        } finally { URL.revokeObjectURL(url); }
      }
      send({ type: "preview", requestId, slideId, dataUrl: item.dataUrl });
    } catch {
      send({ type: "preview", requestId, slideId, error: "Static preview unavailable for this slide." });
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
        if (message.type === "preview.request" && adapter.idPattern.test(message.slideId)) preview(message.slideId, message.requestId);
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
