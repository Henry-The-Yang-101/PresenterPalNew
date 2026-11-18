// Draws the phone's laser dot over the slideshow. The phone repeats its position
// while the laser is on, so silence (off, disconnect, app closed) hides the dot.
// A short fading trail follows the dot. It is built only from the few positions
// received in the last fraction of a second and is never stored or sent anywhere.
(() => {
  const DEFAULT_SIZE = 22, MIN_SIZE = 8, MAX_SIZE = 64;
  const TRAIL_MILLIS = 350, MAX_JUMP = 0.25;
  function valid(update) {
    return Boolean(update) && Number.isFinite(update.x) && update.x >= 0 && update.x <= 1 &&
      Number.isFinite(update.y) && update.y >= 0 && update.y <= 1 &&
      typeof update.color === "string" && /^#[0-9A-Fa-f]{6}$/.test(update.color) &&
      // Phones that predate the size control omit it.
      (update.size == null || (Number.isInteger(update.size) && update.size >= MIN_SIZE && update.size <= MAX_SIZE));
  }
  function create({ document, timers = globalThis, hideAfterMillis = 500, trailMillis = TRAIL_MILLIS,
    raf = cb => globalThis.requestAnimationFrame(cb), cancelRaf = id => globalThis.cancelAnimationFrame(id),
    now = () => globalThis.performance.now() }) {
    let dot = null, timer, points = [], canvas = null, ctx = null, frameId = null, trailOff = false, sized = "";
    function hide() {
      timers.clearTimeout(timer);
      if (frameId !== null) cancelRaf(frameId);
      frameId = null; points = []; ctx = null; trailOff = false; sized = "";
      canvas?.remove();
      canvas = null;
      dot?.remove();
      dot = null;
    }
    function ensureCanvas(host) {
      if (trailOff) return;
      if (!canvas) {
        try {
          const c = document.createElement("canvas"), context = c.getContext("2d");
          if (!context) { trailOff = true; return; }
          canvas = c; ctx = context;
        } catch { trailOff = true; return; }
        Object.assign(canvas.style, { position: "fixed", inset: "0", left: "0", top: "0",
          width: "100%", height: "100%", pointerEvents: "none", zIndex: "2147483646" });
      }
      if (canvas.parentNode !== host) host.insertBefore(canvas, dot);
    }
    function frame() {
      frameId = null;
      const t = now(), view = document.defaultView ?? globalThis;
      points = points.filter(p => t - p.at <= trailMillis);
      const w = view.innerWidth ?? 0, h = view.innerHeight ?? 0, dpr = view.devicePixelRatio || 1;
      const key = `${w}x${h}@${dpr}`;
      if (key !== sized) {
        sized = key; canvas.width = Math.round(w * dpr); canvas.height = Math.round(h * dpr);
        ctx.setTransform(dpr, 0, 0, dpr, 0, 0);
      }
      ctx.clearRect(0, 0, w, h);
      if (!points.length) return;
      const px = p => ({ x: p.x * w, y: p.y * h }), mid = (a, b) => ({ x: (a.x + b.x) / 2, y: (a.y + b.y) / 2 });
      ctx.lineCap = ctx.lineJoin = "round";
      for (let i = 1; i < points.length; i++) {
        const p = points[i], c = px(p), age = Math.min(1, (t - p.at) / trailMillis);
        const from = i === 1 ? px(points[0]) : mid(px(points[i - 1]), c);
        const to = i === points.length - 1 ? c : mid(c, px(points[i + 1]));
        ctx.beginPath(); ctx.moveTo(from.x, from.y); ctx.quadraticCurveTo(c.x, c.y, to.x, to.y);
        ctx.lineWidth = p.size * 0.6 * (1 - age); ctx.globalAlpha = 0.6 * (1 - age);
        ctx.strokeStyle = p.color; ctx.stroke();
      }
      ctx.globalAlpha = 1;
      frameId = raf(frame);
    }
    function show(update) {
      if (!valid(update)) return;
      // Fullscreen only paints the fullscreen element's subtree, so the dot has to live inside it.
      const host = document.fullscreenElement ?? document.body ?? document.documentElement;
      const size = update.size ?? DEFAULT_SIZE;
      if (!dot) {
        dot = document.createElement("div");
        Object.assign(dot.style, { position: "fixed", borderRadius: "50%",
          transform: "translate(-50%, -50%)", pointerEvents: "none", zIndex: "2147483647",
          transition: "width 120ms, height 120ms, background-color 120ms" });
      }
      if (dot.parentNode !== host) host.appendChild(dot);
      const last = points[points.length - 1];
      if (last && Math.hypot(update.x - last.x, update.y - last.y) > MAX_JUMP) points = [];
      points.push({ x: update.x, y: update.y, color: update.color, size, at: now() });
      ensureCanvas(host);
      if (canvas && frameId === null) frameId = raf(frame);
      Object.assign(dot.style, { left: `${update.x * 100}%`, top: `${update.y * 100}%`,
        width: `${size}px`, height: `${size}px`,
        backgroundColor: update.color, boxShadow: `0 0 ${size}px ${size / 3}px ${update.color}` });
      timers.clearTimeout(timer);
      timer = timers.setTimeout(hide, hideAfterMillis);
    }
    return { show, hide, stop: hide };
  }
  globalThis.PresenterPointerOverlay = { create, valid };
})();
