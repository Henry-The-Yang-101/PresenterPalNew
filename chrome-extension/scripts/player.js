(() => {
  const adapter = globalThis.PresenterSlides;
  if (!adapter || !/\/presentation\/(?:u\/\d+\/)?d\//.test(location.pathname)) return;
  // The editor observes and controls this iframe directly. Do not let its own
  // content script race the editor for ownership of the same slideshow.
  try { if (window.frameElement?.matches('iframe.punch-present-iframe') && /\/edit(?:$|\/)/.test(window.parent.location.pathname)) return; } catch {}
  if (new URLSearchParams(location.search).has('presenterPalCapture')) return;
  let port, poll, reconnect, last = "", stopped = false;
  let previewBusy = false, lastRefresh = 0;
  const cache = new Map();
  const isTop = window === window.top;
  const send = message => { try { port?.postMessage(message); } catch { /* Worker is restarting. */ } };
  const editor = globalThis.PresenterEditor?.create(send);
  function observed(state, force = false) {
    if (!state || (!isTop && state.mode !== "presenting")) return;
    const signature = JSON.stringify(state);
    if (signature !== last || force || (state.mode === "presenting" && Date.now() - lastRefresh >= 30_000)) {
      lastRefresh = Date.now();
      last = signature;
      send({ type: "observed", state });
    }
  }
  const observer = globalThis.PresenterSlidesObserver.create({ document, location, adapter, onState: observed });
  async function preview(slideId, requestId, raster) {
    if (previewBusy) return send({ type: "preview", requestId, slideId, error: "busy" });
    previewBusy = true;
    let stage = "reading screenshot";
    try {
      if (typeof raster !== "string" || !/^data:image\/png;base64,[A-Za-z0-9+/]+={0,2}$/.test(raster)) throw new Error("Invalid slide screenshot");
      const digest = await crypto.subtle.digest("SHA-256", new TextEncoder().encode(raster));
      const contentHash = [...new Uint8Array(digest)].map(byte => byte.toString(16).padStart(2, "0")).join("");
      let item = cache.get(slideId);
      if (!item || item.contentHash !== contentHash) {
        stage = "decoding screenshot";
        const image = new Image();
        await new Promise((resolve, reject) => {
          const timeout = setTimeout(() => reject(new Error("Image decode timed out")), 10_000);
          image.onload = () => { clearTimeout(timeout); resolve(); };
          image.onerror = () => { clearTimeout(timeout); reject(new Error("Invalid screenshot image")); };
          image.src = raster;
        });
        stage = "encoding WebP";
        const canvas = document.createElement("canvas");
        const ratio = image.naturalHeight / image.naturalWidth;
        if (!Number.isFinite(ratio) || ratio <= 0) throw new Error("Invalid dimensions");
        canvas.width = Math.max(1, Math.min(800, Math.floor(1600 / ratio)));
        canvas.height = Math.min(1600, Math.max(1, Math.round(canvas.width * ratio)));
        canvas.getContext("2d").drawImage(image, 0, 0, canvas.width, canvas.height);
        item = { ...await globalThis.PresenterPreviewCodec.encode(canvas), contentHash };
        cache.delete(slideId); cache.set(slideId, item);
        while (cache.size > 6) cache.delete(cache.keys().next().value);
      }
      send({ type: "preview", requestId, slideId, dataUrl: item.dataUrl, width: item.width, height: item.height });
    } catch (error) {
      const reason = error?.message || 'Unknown preview error.';
      console.warn("Presenter Pal preview failed during", stage, reason);
      send({ type: "preview", requestId, slideId, error: `Static preview unavailable (${stage}): ${reason}` });
    } finally { previewBusy = false; }
  }
  function connect() {
    if (stopped) return;
    try {
      port = chrome.runtime.connect({ name: "presenter-pal-player" });
      port.onMessage.addListener(message => {
        editor?.handle(message);
        if (message.type === "sync") observer.sample(true);
        if (message.type === "navigate") {
          const result = observer.navigate(message.command);
          send({ type: "navigation", result });
          observer.sample(true); // Boundary/animation commands may retain the same slide.
        }
        if (message.type === "preview.request" && adapter.idPattern.test(message.slideId)) preview(message.slideId, message.requestId, message.raster);
      });
      port.onDisconnect.addListener(() => { port = null; if (!stopped) reconnect = setTimeout(connect, 1000); });
      editor?.scan(true);
      observer.sample(true);
    } catch { stop(); } // Invalidated extension context: user must refresh this tab.
  }
  function stop() {
    stopped = true; observer.stop(); clearInterval(poll); clearTimeout(reconnect); port?.disconnect(); cache.clear(); editor?.stop();
  }
  // Mutations can be continuous during media/animations. Poll also detects SPA
  // transitions and provides a bounded fallback without observing every keypress.
  poll = setInterval(() => observer.sample(), 1000);
  window.addEventListener("pagehide", stop, { once: true });
  connect();
})();
