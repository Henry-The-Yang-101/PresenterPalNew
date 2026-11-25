(() => {
  const adapter = globalThis.PresenterSlides;
  if (!adapter || !/\/presentation\/(?:u\/\d+\/)?d\//.test(location.pathname)) return;
  // The editor observes and controls this iframe directly. Do not let its own
  // content script race the editor for ownership of the same slideshow.
  try { if (window.frameElement?.matches('iframe.punch-present-iframe') && /\/edit(?:$|\/)/.test(window.parent.location.pathname)) return; } catch {}
  let port, poll, reconnect, last = "", stopped = false;
  let lastRefresh = 0;
  const isTop = window === window.top;
  const send = message => { try { port?.postMessage(message); } catch { /* Worker is restarting. */ } };
  const previews = globalThis.PresenterSvgPreviews?.create(send);
  const editor = globalThis.PresenterEditor?.create(send);
  const pointer = globalThis.PresenterPointerOverlay?.create({ document });
  const captions = globalThis.PresenterCaptionOverlay?.create(document);
  const pen = globalThis.PresenterPenOverlay?.create();
  function observed(state, force = false, presentation) {
    if (!state || (!isTop && state.mode !== "presenting")) return;
    if (state.mode !== "presenting") captions?.hide();
    pen?.observe(presentation);
    if (pen && presentation) state = { ...state, penSupported: true, penColorSupported: true };
    const signature = JSON.stringify(state);
    if (signature !== last || force || (state.mode === "presenting" && Date.now() - lastRefresh >= 30_000)) {
      lastRefresh = Date.now();
      last = signature;
      send({ type: "observed", state });
    }
  }
  const observer = globalThis.PresenterSlidesObserver.create({ document, location, adapter, onState: observed });
  function connect() {
    if (stopped) return;
    try {
      port = chrome.runtime.connect({ name: "presenter-pal-player" });
      port.onMessage.addListener(message => {
        previews?.handle(message);
        editor?.handle(message);
        if (message.type === "sync") observer.sample(true);
        if (message.type === "caption" && observer.currentPresentation()) captions?.show(message.text);
        if (message.type === "pointer") pointer?.show(message);
        if (["pen.update", "pen.stop", "pen.erase", "pen.undo"].includes(message.type)) pen?.handle(message, observer.currentPresentation());
        if (message.type === "navigate") {
          const result = observer.navigate(message.command, message.target);
          send({ type: "navigation", result });
          observer.sample(true); // Boundary/animation commands may retain the same slide.
        }
      });
      port.onDisconnect.addListener(() => { previews?.stop(); pointer?.hide(); captions?.hide(); pen?.stop(); port = null; if (!stopped) reconnect = setTimeout(connect, 1000); });
      editor?.scan(true);
      observer.sample(true);
    } catch { stop(); } // Invalidated extension context: user must refresh this tab.
  }
  function stop() {
    stopped = true; previews?.stop(); pointer?.stop(); captions?.hide(); pen?.reset(); observer.stop(); clearInterval(poll); clearTimeout(reconnect); port?.disconnect(); editor?.stop();
  }
  // Mutations can be continuous during media/animations. Poll also detects SPA
  // transitions and provides a bounded fallback without observing every keypress.
  poll = setInterval(() => observer.sample(), 1000);
  window.addEventListener("pagehide", stop, { once: true });
  connect();
})();
