// Feed the audience viewer's own pen. Its pointer handlers own the red
// cursor, stroke geometry, per-slide ink and erase behavior.
(() => {
  function create({ adapter, timers = globalThis, timeout = 500 }) {
    let controls, slideId, ownsToggle, strokeId, lastPoint, timer;

    function dispatch(type, point, buttons) {
      const view = controls.document.defaultView;
      if (!view) return;
      controls.viewer.dispatchEvent(new view.PointerEvent(type, {
        bubbles: type !== "pointerleave", cancelable: true, view,
        clientX: point.x, clientY: point.y, button: type === "pointerdown" ? 0 : -1, buttons,
        pointerId: 1, pointerType: "mouse", isPrimary: true,
      }));
    }
    function lift() {
      // Google's pointerleave ends the current trail without adding a point.
      // The next hover can be anywhere, including the recalibrated center.
      if (lastPoint) dispatch("pointerleave", lastPoint, 0);
      strokeId = lastPoint = undefined;
    }
    function stop() {
      timers.clearTimeout(timer);
      if (!controls) return;
      lift();
      const current = ownsToggle && adapter.readPen(controls.document);
      if (current?.viewer === controls.viewer && current.active) adapter.activate(current.document, current.toggle);
      controls = slideId = ownsToggle = undefined;
    }
    function observe(document, state) {
      if (controls && (controls.document !== document || state.mode !== "presenting" || state.slideId !== slideId)) stop();
    }
    function handle(message, presentation) {
      if (!presentation || message.slideId !== presentation.state.slideId) return;
      const current = adapter.readPen(presentation.document);
      if (controls && (controls.viewer !== current?.viewer || slideId !== message.slideId)) stop();
      if (!current) return;
      if (message.type === "pen.stop") return stop();
      if (message.type === "pen.erase") {
        lift();
        if (current.erase.getAttribute("aria-disabled") !== "true") adapter.activate(current.document, current.erase);
        return;
      }
      if (!Number.isFinite(message.x) || message.x < 0 || message.x > 1 ||
          !Number.isFinite(message.y) || message.y < 0 || message.y > 1) return;
      const bounds = current.slide.getBoundingClientRect();
      if (bounds.width <= 0 || bounds.height <= 0) return;
      if (!current.active) {
        adapter.activate(current.document, current.toggle);
        if (current.toolbar.getAttribute("aria-hidden") !== "false") return;
        ownsToggle = true;
      }
      controls = current;
      slideId = message.slideId;
      const point = { x: bounds.left + message.x * bounds.width, y: bounds.top + message.y * bounds.height };
      const nextStroke = message.strokeId;
      if (nextStroke !== strokeId) {
        if (strokeId) lift();
        if (nextStroke) dispatch("pointerdown", point, 1);
        strokeId = nextStroke;
      }
      dispatch("pointermove", point, strokeId ? 1 : 0);
      lastPoint = point;
      timers.clearTimeout(timer);
      timer = timers.setTimeout(stop, timeout);
    }
    return { handle, observe, stop };
  }
  globalThis.PresenterSlidesPen = { create };
})();
