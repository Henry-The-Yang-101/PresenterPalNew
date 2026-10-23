(() => {
  const url = new URL(location.href), nonce = url.searchParams.get('presenterPalSvg');
  if (!/^[\w-]{36}$/.test(nonce ?? '') || !/\/present$/.test(url.pathname) || window !== window.top) return;
  const renderer = globalThis.PresenterSvgRenderer;
  let stopped = false, busy = false;
  const port = chrome.runtime.connect({ name: 'presenter-pal-svg-renderer' }), assets = new Map();
  const send = message => { if (!stopped) port.postMessage({ ...message, nonce }); };
  const read = value => new Promise((resolve, reject) => {
    const assetId = crypto.randomUUID(); assets.set(assetId, { resolve, reject, chunks: [] });
    send({ type: 'svg.asset', assetId, url: value });
  });
  const heartbeat = setInterval(() => send({ type: 'svg.heartbeat' }), 15_000);
  function stop() {
    stopped = true; clearInterval(heartbeat);
    for (const item of assets.values()) item.reject(new Error('The slide viewer disconnected.')); assets.clear();
  }
  port.onDisconnect.addListener(stop);
  window.addEventListener('pagehide', () => { stop(); port.disconnect(); }, { once: true });
  async function ready(slideId) {
    const started = Date.now(); let previous = '', stable = 0;
    while (!stopped && Date.now() - started < 45_000) {
      for (const wrapper of document.querySelectorAll('.punch-viewer-page-wrapper')) {
        const root = wrapper.querySelector('.punch-viewer-svgpage-svgcontainer > svg');
        const identity = root && Array.from(root.children).some(node => node.localName === 'g' && node.id === slideId);
        const style = getComputedStyle(wrapper), loading = wrapper.querySelector('.sketchyViewerCommonLoadstatus');
        if (!identity || style.display === 'none' || style.visibility === 'hidden' || (loading && getComputedStyle(loading).display !== 'none')) continue;
        const source = root.outerHTML;
        stable = source === previous ? stable + 1 : 0; previous = source;
        if (stable >= 2 && document.fonts.status === 'loaded') return { wrapper, root };
      }
      await new Promise(resolve => setTimeout(resolve, 100));
    }
    throw new Error('Google Slides did not expose the requested full-slide SVG.');
  }
  function posters(original, copy, wrapper) {
    const originals = Array.from(original.querySelectorAll('foreignObject')), clones = Array.from(copy.querySelectorAll('foreignObject'));
    for (let index = 0; index < originals.length; index++) {
      const object = originals[index], clone = clones[index], video = object.querySelector('video'), poster = video?.poster || object.querySelector('img')?.currentSrc;
      if (!poster) continue; // Packager fails explicitly on unsupported HTML.
      const media = video || object.querySelector('img'), style = getComputedStyle(media);
      const objectBox = object.getBoundingClientRect(), mediaBox = media.getBoundingClientRect();
      if (Math.abs(objectBox.width - mediaBox.width) > 2 || Math.abs(objectBox.height - mediaBox.height) > 2 ||
          Math.abs(objectBox.x - mediaBox.x) > 2 || Math.abs(objectBox.y - mediaBox.y) > 2 || style.transform !== 'none') {
        throw new Error('This HTML video poster has an unsupported inner layout or transform.');
      }
      const image = renderer.posterImage(clone, poster, style.objectFit, style.objectPosition);
      clone.replaceWith(image);
    }
    // Google often paints the video thumbnail in the SVG already. HTML players
    // must never silently replace that with a blank rectangle in our preview.
    for (const media of wrapper.querySelectorAll('video,iframe')) {
      if (original.contains(media)) continue;
      const box = media.getBoundingClientRect(); if (box.width < 1 || box.height < 1) continue;
      const represented = Array.from(original.querySelectorAll('image')).some(image => {
        const rect = image.getBoundingClientRect();
        return Math.abs(rect.x - box.x) < 3 && Math.abs(rect.y - box.y) < 3 && Math.abs(rect.width - box.width) < 3 && Math.abs(rect.height - box.height) < 3;
      });
      if (!represented) throw new Error('This video has no SVG thumbnail. Its HTML player cannot yet be placed faithfully in a static preview.');
    }
  }
  async function render(message) {
    if (busy) return; busy = true;
    try {
      const { wrapper, root } = await ready(message.slideId);
      const before = root.outerHTML, copy = renderer.snapshot(root);
      posters(root, copy, wrapper);
      // Live SVG rules have been resolved onto each element. A page stylesheet
      // must not re-target our copy or retain viewer-specific animation rules.
      for (const style of copy.querySelectorAll('style')) style.remove();
      const faces = copy.querySelector('text,tspan,textPath') ? await renderer.fontFaces(document, read) : [];
      const packager = new renderer.Packager({ read, base: location.href, fontFaces: faces });
      await packager.inline(copy); await packager.fonts(copy);
      const result = await renderer.rasterize(copy);
      // Reject a slide that changed underneath resource loading/encoding.
      if (!root.isConnected || root.outerHTML !== before) throw new Error('The slide changed while its preview was rendering. Retry the saved deck.');
      send({ type: 'svg.result', slideId: message.slideId, dataUrl: result.dataUrl, width: result.width, height: result.height });
    } catch (error) {
      console.warn('Presenter Pal SVG preview:', error.message);
      send({ type: 'svg.result', slideId: message.slideId, error: `Static SVG preview unavailable: ${error.message}` });
    } finally { busy = false; }
  }
  port.onMessage.addListener(message => {
    if (message?.nonce !== nonce) return;
    if (message.type === 'svg.render' && /^[A-Za-z0-9_.-]{1,160}$/.test(message.slideId)) render(message);
    if (message.type === 'svg.asset.result') {
      const item = assets.get(message.assetId); if (!item) return;
      if (message.error) { assets.delete(message.assetId); item.reject(new Error(message.error)); return; }
      if (typeof message.data !== 'string' || message.data.length > 262_144) { assets.delete(message.assetId); item.reject(new Error('Invalid slide dependency chunk.')); return; }
      const binary = atob(message.data); item.chunks.push(Uint8Array.from(binary, c => c.charCodeAt(0)));
      if (message.done) {
        assets.delete(message.assetId);
        const bytes = new Uint8Array(item.chunks.reduce((n, chunk) => n + chunk.length, 0)); let offset = 0;
        for (const chunk of item.chunks) { bytes.set(chunk, offset); offset += chunk.length; }
        item.resolve({ bytes, type: message.typeHint });
      }
    }
  });
})();
