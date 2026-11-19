(() => {
  const SVG = "http://www.w3.org/2000/svg";
  const DEFAULT_COLOR = "#EA4D47";
  const COLOR_PATTERN = /^#[0-9A-Fa-f]{6}$/;
  const POINTS_PER_PATH = 256;

  function makeOverlay(document) {
    const root = document.createElement("div");
    root.setAttribute("data-presenter-pal-pen", "");
    root.setAttribute("aria-hidden", "true");
    Object.assign(root.style, { position: "absolute", inset: "0", overflow: "hidden", pointerEvents: "none", zIndex: "1" });
    const ink = document.createElementNS(SVG, "svg");
    ink.setAttribute("viewBox", "0 0 1 1");
    ink.setAttribute("preserveAspectRatio", "none");
    Object.assign(ink.style, { display: "block", width: "100%", height: "100%" });
    const cursor = document.createElement("div");
    cursor.setAttribute("data-presenter-pal-pen-cursor", "");
    Object.assign(cursor.style, { position: "absolute", width: "10px", height: "10px", borderRadius: "50%",
      transform: "translate(-50%, -50%)", backgroundColor: DEFAULT_COLOR, boxShadow: "0 0 0 1px #0009" });
    cursor.hidden = true;
    root.append(ink, cursor);
    return { root, ink, cursor, history: [] };
  }

  function create({ timers = globalThis, timeout = 500 } = {}) {
    const drawings = new Map();
    let document, deckId, slideId, overlay, stroke, timer;

    function stop() {
      timers.clearTimeout(timer);
      stroke = undefined;
      if (!overlay) return;
      overlay.cursor.hidden = true;
      if (!drawings.has(slideId)) {
        overlay.root.remove();
        overlay = undefined;
      }
    }

    function reset() {
      stop();
      overlay?.root.remove();
      drawings.clear();
      document = deckId = slideId = overlay = undefined;
    }

    function observe(presentation) {
      if (!presentation || document !== presentation.document || deckId !== presentation.state.deckId) reset();
      if (!presentation) return;
      document = presentation.document;
      deckId = presentation.state.deckId;
      if (slideId !== presentation.state.slideId) {
        stop();
        overlay?.root.remove();
        slideId = presentation.state.slideId;
        overlay = drawings.get(slideId);
      }
      // Attach to the same wrapper that owns the current slide ID. It scales
      // with the slide and can be replaced during a build or navigation.
      if (overlay && overlay.root.parentNode !== presentation.surface) presentation.surface.appendChild(overlay.root);
    }

    function draw(id, point, color) {
      const previous = stroke?.id === id ? stroke : undefined;
      if (previous?.last === point) return;
      const operation = previous?.operation ?? { type: "stroke", paths: [] };
      if (!previous) overlay.history.push(operation);
      // Split long holds into paths so each update rewrites only a bounded
      // number of points. Adjacent paths share their endpoint.
      if (!previous || previous.count === POINTS_PER_PATH) {
        const path = document.createElementNS(SVG, "path");
        path.setAttribute("fill", "none");
        const inkColor = previous?.color ?? color;
        path.setAttribute("stroke", inkColor);
        path.setAttribute("stroke-width", "4");
        path.setAttribute("stroke-linecap", "round");
        path.setAttribute("stroke-linejoin", "round");
        path.setAttribute("vector-effect", "non-scaling-stroke");
        const start = previous?.last ?? point;
        stroke = { id, path, color: inkColor, last: start, commands: `M ${start} l 0 0`, count: 1, operation };
        overlay.ink.appendChild(path);
        operation.paths.push(path);
        drawings.set(slideId, overlay);
      }
      if (stroke.last !== point) {
        stroke.commands += ` L ${point}`;
        stroke.last = point;
        stroke.count++;
      }
      stroke.path.setAttribute("d", stroke.commands);
    }

    function handle(message, presentation) {
      if (!presentation || message.slideId !== presentation.state.slideId) return;
      observe(presentation);
      if (message.type === "pen.stop") return stop();
      if (message.type === "pen.undo") {
        stop();
        const operation = overlay?.history.pop();
        if (!operation) return;
        if (operation.type === "stroke") {
          for (const path of operation.paths) path.remove();
        } else {
          for (const path of operation.paths) overlay.ink.appendChild(path);
        }
        if (overlay.ink.children.length || overlay.history.length) drawings.set(slideId, overlay);
        else {
          drawings.delete(slideId);
          overlay.root.remove();
          overlay = undefined;
        }
        return;
      }
      if (message.type === "pen.erase") {
        const paths = overlay ? [...overlay.ink.children] : [];
        if (paths.length) {
          overlay.history.push({ type: "erase", paths });
          drawings.set(slideId, overlay);
          overlay.ink.replaceChildren();
        }
        stroke = undefined;
        if (overlay?.cursor.hidden) stop();
        return;
      }
      const { x, y, strokeId } = message;
      if (message.type !== "pen.update" || !Number.isFinite(x) || x < 0 || x > 1 ||
          !Number.isFinite(y) || y < 0 || y > 1) return;
      if (!overlay) {
        overlay = makeOverlay(document);
        presentation.surface.appendChild(overlay.root);
      }
      overlay.cursor.hidden = false;
      overlay.cursor.style.left = `${x * 100}%`;
      overlay.cursor.style.top = `${y * 100}%`;
      const color = typeof message.color === "string" && COLOR_PATTERN.test(message.color) ? message.color : DEFAULT_COLOR;
      overlay.cursor.style.backgroundColor = color;
      if (strokeId) draw(strokeId, `${x.toFixed(5)} ${y.toFixed(5)}`, color);
      else stroke = undefined;
      timers.clearTimeout(timer);
      timer = timers.setTimeout(stop, timeout);
    }

    return { handle, observe, stop, reset };
  }
  globalThis.PresenterPenOverlay = { create };
})();
