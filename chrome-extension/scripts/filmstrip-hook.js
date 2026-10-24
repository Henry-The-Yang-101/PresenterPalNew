// Runs in Slides' MAIN world. The only bridge operation is to render existing
// thumbnails; it exposes no extension APIs, arbitrary evaluation or asset proxy.
(() => {
  if (window !== window.top || !/\/edit(?:$|\/)/.test(location.pathname)) return;
  const requestType = 'presenter-pal:filmstrip-render', resultType = requestType + ':result';
  function controller(pane) {
    for (const key of Object.getOwnPropertyNames(pane).filter(key => key.startsWith('closure_lm_'))) {
      const map = Object.getOwnPropertyDescriptor(pane, key)?.value;
      for (const entry of map?.listeners?.scroll || []) {
        const value = entry.handler;
        if (map.src !== pane || entry.src !== pane || typeof value?.getOffset !== 'function' ||
            typeof value.w8 !== 'function' || typeof value.Ba !== 'function' || value.Ba() !== pane || !value.thumbnails) continue;
        const view = value.getOffset();
        if (view?.element === pane && view.size === value.size && !view.D &&
            typeof view.J === 'function' && typeof view.R === 'function' &&
            view.R() === pane.scrollTop && view.size.F === value.getHeight()) return value;
      }
    }
    throw new Error('This Slides build has no recognized filmstrip renderer.');
  }
  async function render(signal) {
    const started = Date.now();
    const pane = document.querySelector('.punch-filmstrip-scroll');
    if (!pane || pane.clientHeight <= 0) throw new Error('The filmstrip is unavailable.');
    const owner = controller(pane), view = owner.getOffset(), count = view.J();
    if (!Number.isInteger(count) || count < 1 || count > 500 || pane.scrollHeight > 200000) throw new Error('Unsupported filmstrip size.');
    const saved = Object.getOwnPropertyDescriptor(owner, 'getOffset'), top = pane.scrollTop, left = pane.scrollLeft;
    const expanded = Object.create(view), size = Object.create(view.size);
    size.F = pane.scrollHeight + pane.clientHeight; expanded.size = size; expanded.R = () => 0;
    // Expand only the renderer's range calculation, never DOM dimensions,
    // scroll offsets, selection or global browser APIs. Restore synchronously
    // before yielding so user input always sees the real viewport.
    try {
      Object.defineProperty(owner, 'getOffset', { configurable: true, value: () => expanded });
      owner.w8();
    } finally {
      if (saved) Object.defineProperty(owner, 'getOffset', saved); else delete owner.getOffset;
      owner.w8();
    }
    const thumbs = Object.values(owner.thumbnails);
    if (thumbs.length !== count || thumbs.some(thumb => typeof thumb.drawImage !== 'function' || typeof thumb.oQa !== 'function' ||
        typeof thumb.J !== 'boolean' || typeof thumb.lb !== 'boolean' || typeof thumb.Ba !== 'function' ||
        !pane.contains(thumb.Ba()))) throw new Error('Slides changed its thumbnail renderer.');
    for (let index = 0; index < thumbs.length; index++) {
      signal.throwIfAborted();
      if (!pane.isConnected) throw new Error('The filmstrip was replaced.');
      const thumb = thumbs[index];
      if (!thumb.J) thumb.drawImage();
      if (index % 4 === 3) await new Promise(resolve => setTimeout(resolve, 0));
    }
    // J means drawing started; lb is Google's render-complete notification.
    // A background path alone is not evidence that a rich slide is finished.
    while (thumbs.some(thumb => !thumb.lb)) {
      signal.throwIfAborted();
      if (!pane.isConnected || owner.getOffset().J() !== count) throw new Error('The filmstrip changed while rendering.');
      await new Promise(resolve => setTimeout(resolve, 25));
    }
    signal.throwIfAborted();
    for (const thumb of thumbs) thumb.oQa();
    console.info('Presenter Pal filmstrip hook:', JSON.stringify({ count, durationMs: Date.now() - started,
      topBefore: top, topAfter: pane.scrollTop, leftBefore: left, leftAfter: pane.scrollLeft }));
    return { count };
  }
  let running;
  window.addEventListener('message', event => {
    const message = event.data;
    if (event.source !== window || event.origin !== location.origin || ![requestType, requestType + ':cancel'].includes(message?.type) ||
        !/^[a-f0-9-]{36}$/.test(message.id)) return;
    if (message.type.endsWith(':cancel')) { if (running?.id === message.id) running.controller.abort(); return; }
    if (running && !running.controller.signal.aborted) return;
    const job = { id: message.id, controller: new AbortController() }; running = job;
    const timer = setTimeout(() => job.controller.abort(new Error('The Slides thumbnail renderer timed out.')), 8000);
    render(job.controller.signal).then(result => window.postMessage({ type: resultType, id: job.id, ...result }, location.origin),
      error => window.postMessage({ type: resultType, id: job.id, error: error.message }, location.origin)).finally(() => {
      clearTimeout(timer); if (running === job) running = null;
    });
  });
})();
