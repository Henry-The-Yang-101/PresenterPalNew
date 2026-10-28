// Draws the phone's laser dot over the slideshow. The phone repeats its position
// while the laser is on, so silence (off, disconnect, app closed) hides the dot.
(() => {
  const SIZE = 22;
  function valid(update) {
    return Boolean(update) && Number.isFinite(update.x) && update.x >= 0 && update.x <= 1 &&
      Number.isFinite(update.y) && update.y >= 0 && update.y <= 1 &&
      typeof update.color === "string" && /^#[0-9A-Fa-f]{6}$/.test(update.color);
  }
  function create({ document, timers = globalThis, hideAfterMillis = 500 }) {
    let dot = null, timer;
    function hide() {
      timers.clearTimeout(timer);
      dot?.remove();
      dot = null;
    }
    function show(update) {
      if (!valid(update)) return;
      // Fullscreen only paints the fullscreen element's subtree, so the dot has to live inside it.
      const host = document.fullscreenElement ?? document.body ?? document.documentElement;
      if (!dot) {
        dot = document.createElement("div");
        Object.assign(dot.style, { position: "fixed", width: `${SIZE}px`, height: `${SIZE}px`, borderRadius: "50%",
          transform: "translate(-50%, -50%)", pointerEvents: "none", zIndex: "2147483647",
          transition: "left 60ms linear, top 60ms linear, background-color 120ms" });
      }
      if (dot.parentNode !== host) host.appendChild(dot);
      Object.assign(dot.style, { left: `${update.x * 100}%`, top: `${update.y * 100}%`,
        backgroundColor: update.color, boxShadow: `0 0 ${SIZE}px ${SIZE / 3}px ${update.color}` });
      timers.clearTimeout(timer);
      timer = timers.setTimeout(hide, hideAfterMillis);
    }
    return { show, hide, stop: hide };
  }
  globalThis.PresenterPointerOverlay = { create, valid };
})();
