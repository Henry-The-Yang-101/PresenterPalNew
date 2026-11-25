(() => {
  function create(document, timers = globalThis) {
    let banner, timer;
    function hide() {
      timers.clearTimeout(timer);
      banner?.remove();
      banner = undefined;
    }
    function show(text) {
      if (typeof text !== "string" || text.length > 240) return;
      if (!text.trim()) { hide(); return; }
      const host = document.fullscreenElement ?? document.body ?? document.documentElement;
      if (!banner) {
        banner = document.createElement("div");
        banner.dir = "auto";
        Object.assign(banner.style, {
          position: "fixed", bottom: "6%", left: "50%", transform: "translateX(-50%)",
          width: "max-content", maxWidth: "86%", boxSizing: "border-box", padding: "0.35em 0.65em",
          color: "#fff", background: "#111", borderRadius: "0.25em", textAlign: "center",
          font: "600 clamp(18px, 3.2vw, 56px)/1.25 system-ui, sans-serif", overflowWrap: "anywhere",
          pointerEvents: "none", zIndex: "2147483646",
        });
      }
      if (banner.parentNode !== host) host.appendChild(banner);
      banner.textContent = text;
      timers.clearTimeout(timer);
      timer = timers.setTimeout(hide, 5000);
    }
    return { show, hide };
  }
  globalThis.PresenterCaptionOverlay = { create };
})();
