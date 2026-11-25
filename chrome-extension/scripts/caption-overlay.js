(() => {
  function create(document, timers = globalThis) {
    let banner, line, timer;
    function hide() {
      timers.clearTimeout(timer);
      banner?.remove();
      banner = undefined;
      line = undefined;
    }
    function show(text) {
      if (typeof text !== "string" || text.length > 240) return;
      if (!text.trim()) { hide(); return; }
      const host = document.fullscreenElement ?? document.body ?? document.documentElement;
      if (!banner) {
        banner = document.createElement("div");
        banner.dir = "auto";
        Object.assign(banner.style, {
          position: "fixed", bottom: "5%", left: "7%", right: "7%",
          color: "#fff", textAlign: "center",
          font: "500 clamp(18px, 2.7vw, 48px)/1.55 system-ui, sans-serif", overflowWrap: "anywhere",
          pointerEvents: "none", zIndex: "2147483646",
        });
        line = document.createElement("span");
        Object.assign(line.style, {
          backgroundColor: "rgba(20, 22, 27, 0.86)", borderRadius: "0.17em",
          padding: "0.1em 0.35em",
          // Clone the backing onto each wrapped line instead of covering the gap around shorter lines.
          webkitBoxDecorationBreak: "clone", boxDecorationBreak: "clone",
        });
        banner.appendChild(line);
      }
      if (banner.parentNode !== host) host.appendChild(banner);
      line.textContent = text;
      timers.clearTimeout(timer);
      timer = timers.setTimeout(hide, 5000);
    }
    return { show, hide };
  }
  globalThis.PresenterCaptionOverlay = { create };
})();
