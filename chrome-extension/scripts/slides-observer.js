// The editor owns its same-origin slideshow iframe. Its removal is observable
// even if the viewer never sends an unload event. Fullscreen is only a hint.
(() => {
  function create({ document, location, adapter, onState, timers = globalThis, Observer = MutationObserver }) {
    const isEditor = /\/edit(?:$|\/)/.test(location.pathname);
    const selector = 'iframe.punch-present-iframe';
    const options = { subtree: true, childList: true, attributes: true,
      attributeFilter: ['aria-posinset', 'aria-setsize', 'aria-selected', 'aria-label', 'aria-hidden', 'style', 'class', 'id', 'hidden'] };
    let frame = null, viewer = null, viewerObserver, pending, stopped = false, last;
    const idle = () => adapter.read(document, location);
    function visible(element) {
      for (let el = element; el; el = el.parentElement) {
        const style = document.defaultView.getComputedStyle(el);
        if (el.hidden || style.display === 'none' || style.visibility === 'hidden' || style.visibility === 'collapse') return false;
      }
      return element.getClientRects().length > 0;
    }
    function publish(state, force, presentation) {
      if (!state) return;
      last = state;
      onState(state, force, presentation);
    }
    function unbindViewer() {
      viewerObserver?.disconnect();
      viewer?.removeEventListener('keydown', input, true);
      viewer?.removeEventListener('click', input, true);
      viewer?.removeEventListener('fullscreenchange', schedule);
      viewer = null;
    }
    function bindViewer(next) {
      if (viewer === next) return;
      unbindViewer(); viewer = next;
      if (!viewer?.documentElement) return;
      viewerObserver = new Observer(schedule);
      viewerObserver.observe(viewer.documentElement, options);
      viewer.addEventListener('keydown', input, true);
      viewer.addEventListener('click', input, true);
      viewer.addEventListener('fullscreenchange', schedule);
    }
    function target() {
      if (!isEditor) return document;
      const next = document.querySelector(selector);
      if (frame !== next) {
        frame?.removeEventListener('load', loaded);
        unbindViewer();
        // Preserve stop/start order even if Google replaces both frames in one
        // mutation batch without an intermediate empty editor snapshot.
        if (last?.mode === 'presenting') publish(idle());
        frame = next;
        frame?.addEventListener('load', loaded);
      }
      let nextDocument;
      try { nextDocument = frame?.contentDocument; } catch { /* Not a same-origin player. */ }
      bindViewer(nextDocument ?? null);
      return frame && visible(frame) ? viewer : null;
    }
    function sample(force = false) {
      if (stopped) return;
      timers.clearTimeout(pending); pending = undefined;
      const current = target();
      if (isEditor && !frame) return publish(idle(), force);
      // A loading frame or transient incomplete slide is not a stop event.
      const presentation = readCurrent(current);
      if (presentation) publish(presentation.state, force, presentation);
    }
    function schedule() {
      // A bounded throttle avoids starvation during continuous animations.
      if (!stopped && pending === undefined) pending = timers.setTimeout(sample, 100);
    }
    function input(event) {
      if (event.type === 'click' || ['ArrowLeft', 'ArrowRight', 'PageUp', 'PageDown', ' ', 'Escape'].includes(event.key)) schedule();
    }
    function loaded() { sample(); }
    const observer = new Observer(() => {
      if (isEditor && document.querySelector(selector) !== frame) sample();
      else schedule();
    });
    observer.observe(document.documentElement, options);
    document.addEventListener('keydown', input, true);
    document.addEventListener('click', input, true);
    document.addEventListener('fullscreenchange', schedule);
    function readCurrent(current) {
      const presentation = current && adapter.readPresentation(current, current.location);
      return presentation?.state.mode === 'presenting' ? { document: current, ...presentation } : null;
    }
    const currentPresentation = () => readCurrent(target());
    return {
      sample,
      currentPresentation,
      navigate(command, destination) {
        sample();
        const current = currentPresentation();
        return current ? adapter.navigate(current.document, command, destination) : 'unavailable';
      },
      stop() {
        stopped = true; observer.disconnect(); unbindViewer();
        frame?.removeEventListener('load', loaded);
        timers.clearTimeout(pending);
        document.removeEventListener('keydown', input, true);
        document.removeEventListener('click', input, true);
        document.removeEventListener('fullscreenchange', schedule);
      },
    };
  }
  globalThis.PresenterSlidesObserver = { create };
})();
