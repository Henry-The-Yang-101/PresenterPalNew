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
      // The newest point stays (even stale) so the phone's repeats of a still position are recognised.
      points = points.filter((p, i) => i === points.length - 1 || t - p.at <= trailMillis);
      const w = view.innerWidth ?? 0, h = view.innerHeight ?? 0, dpr = view.devicePixelRatio || 1;
      const key = `${w}x${h}@${dpr}`;
      if (key !== sized) {
        sized = key; canvas.width = Math.round(w * dpr); canvas.height = Math.round(h * dpr);
        ctx.setTransform(dpr, 0, 0, dpr, 0, 0);
      }
      ctx.clearRect(0, 0, w, h);
      if (points.length < 2) return;
      // One filled, tapering ribbon per colour run (no overlapping round caps), faded along its length.
      const runs = [];
      points.forEach((p, i) => {
        if (i && p.color === points[i - 1].color) runs[runs.length - 1].push(p);
        else runs.push(i ? [points[i - 1], p] : [p]);
      });
      for (const run of runs) if (run.length > 1) ribbon(run, t, w, h);
      frameId = raf(frame);
    }
    function ribbon(run, t, w, h) {
      const n = run.length, rgb = run[n - 1].color.slice(1).match(/../g).map(v => parseInt(v, 16)).join(",");
      const P = run.map(p => ({ x: p.x * w, y: p.y * h, hw: p.size * 0.3 * (1 - Math.min(1, (t - p.at) / trailMillis)) }));
      // Heading toward the next point (last point: from the previous one); zero-length reuses a neighbour's.
      const a = P.map((q, i) => { const [u, v] = i < n - 1 ? [P[i + 1], q] : [q, P[i - 1]];
        return u.x === v.x && u.y === v.y ? null : Math.atan2(u.y - v.y, u.x - v.x); });
      for (let i = n - 2; i >= 0; i--) a[i] ??= a[i + 1];
      for (let i = 1; i < n; i++) a[i] ??= a[i - 1];
      const edge = s => P.map((q, i) => ({ x: q.x + s * -Math.sin(a[i] ?? 0) * q.hw, y: q.y + s * Math.cos(a[i] ?? 0) * q.hw }));
      const mid = (u, v) => ({ x: (u.x + v.x) / 2, y: (u.y + v.y) / 2 }), L = edge(1), R = edge(-1), head = P[n - 1];
      ctx.beginPath(); ctx.moveTo(L[0].x, L[0].y);
      for (let i = 1; i < n - 1; i++) { const m = mid(L[i], L[i + 1]); ctx.quadraticCurveTo(L[i].x, L[i].y, m.x, m.y); }
      ctx.lineTo(L[n - 1].x, L[n - 1].y);
      ctx.arc(head.x, head.y, head.hw, (a[n - 1] ?? 0) + Math.PI / 2, (a[n - 1] ?? 0) - Math.PI / 2, true);
      for (let i = n - 2; i > 0; i--) { const m = mid(R[i], R[i - 1]); ctx.quadraticCurveTo(R[i].x, R[i].y, m.x, m.y); }
      ctx.lineTo(R[0].x, R[0].y); ctx.closePath();
      const g = ctx.createLinearGradient(P[0].x, P[0].y, head.x, head.y);
      g.addColorStop(0, `rgba(${rgb},0)`); g.addColorStop(1, `rgba(${rgb},0.6)`);
      ctx.fillStyle = g; ctx.globalAlpha = 1; ctx.fill();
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
      // The phone repeats a still position; only changes are recorded so a still dot's trail dies out.
      const repeat = last && last.x === update.x && last.y === update.y && last.color === update.color && last.size === size;
      if (!repeat) points = [...points.filter(p => now() - p.at <= trailMillis), { x: update.x, y: update.y, color: update.color, size, at: now() }];
      ensureCanvas(host);
      if (canvas && !repeat && frameId === null) frameId = raf(frame);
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
