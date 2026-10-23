(() => {
  const idPattern = /^[A-Za-z0-9_.-]{1,160}$/;
  const marker = value => { try { return new URL(value).searchParams.has('presenterPalSvg'); } catch { return false; } };
  function filmstrip(document, slideId) {
    const thumbs = Array.from(document.querySelectorAll('.punch-filmstrip-thumbnail[data-slide-page-id]'));
    const matches = thumbs.filter(node => node.getAttribute('data-slide-page-id') === slideId);
    if (matches.length !== 1) throw new Error('This slide is not currently materialized in the filmstrip.');
    const root = matches[0].querySelector('svg');
    const group = root && Array.from(root.querySelectorAll('g[id]')).find(node => node.id.endsWith('-' + slideId) && /^filmstrip-slide-\d+-/.test(node.id));
    const background = group?.firstElementChild;
    if (!root || background?.localName !== 'path') throw new Error('The filmstrip has no complete slide geometry.');
    const box = background.getBBox();
    if (![box.x, box.y, box.width, box.height].every(Number.isFinite) || box.width <= 0 || box.height <= 0) throw new Error('Invalid filmstrip slide geometry.');
    return { root, wrapper: matches[0], document, box };
  }
  function visibleRoot(document, slideId) {
    if (!document) return null;
    for (const wrapper of document.querySelectorAll('.punch-viewer-page-wrapper')) {
      const root = wrapper.querySelector('.punch-viewer-svgpage-svgcontainer > svg'), style = document.defaultView.getComputedStyle(wrapper);
      const loading = wrapper.querySelector('.sketchyViewerCommonLoadstatus');
      if (style.display === 'none' || style.visibility === 'hidden' || wrapper.getAttribute('aria-hidden') === 'true' ||
          (loading && document.defaultView.getComputedStyle(loading).display !== 'none')) continue;
      if (root && Array.from(root.children).some(node => node.localName === 'g' && node.id === slideId)) return { root, wrapper, document };
    }
    return null;
  }
  function gesture(node) {
    if (!node) return;
    const view = node.ownerDocument.defaultView;
    for (const type of ['mousedown', 'mouseup', 'click']) node.dispatchEvent(new view.MouseEvent(type, { bubbles: true, cancelable: true, view, button: 0 }));
  }
  function localImage(url, deckId, signal) {
    const prefix = `filesystem:https://docs.google.com/persistent/docs/documents/${deckId}/image/`;
    let normalized; try { normalized = new URL(url.slice('filesystem:'.length)); } catch {}
    if (!url.startsWith('filesystem:') || !normalized?.href.startsWith(prefix.slice('filesystem:'.length)) || normalized.username || normalized.password || /[\r\n]/.test(url)) return Promise.reject(new Error('Unsupported local slide image URL.'));
    // Chrome's legacy filesystem URLs are not ordinary HTTPS downloads. Read
    // them in the editor origin; never route them through an extension proxy.
    return new Promise((resolve, reject) => {
      const request = new XMLHttpRequest();
      const abort = () => request.abort();
      request.open('GET', url); request.responseType = 'blob'; request.timeout = 3000;
      const done = () => signal?.removeEventListener('abort', abort);
      request.onload = async () => {
        done();
        try {
          const blob = request.response;
          if (!blob || (request.status && request.status !== 200)) throw new Error('Local slide image is unavailable.');
          resolve({ type: blob.type.split(';')[0], bytes: new Uint8Array(await blob.arrayBuffer()) });
        } catch (error) { reject(error); }
      };
      request.onerror = request.ontimeout = () => { done(); reject(new Error('Local slide image could not be read.')); };
      request.onabort = () => { done(); reject(new DOMException('Cancelled', 'AbortError')); };
      signal?.addEventListener('abort', abort, { once: true });
      if (signal?.aborted) { done(); reject(new DOMException('Cancelled', 'AbortError')); return; }
      request.send();
    });
  }
  class Previews {
    constructor({ send, document = globalThis.document, location = globalThis.location, renderer = globalThis.PresenterSvgRenderer } = {}) {
      Object.assign(this, { send, document, location, renderer }); this.assets = new Map(); this.snapshots = new Map(); this.snapshotChars = 0;
    }
    async pause(ms, signal) {
      signal.throwIfAborted();
      await new Promise((resolve, reject) => {
        const abort = () => { clearTimeout(timer); reject(new DOMException('Cancelled', 'AbortError')); };
        const timer = setTimeout(() => { signal.removeEventListener('abort', abort); resolve(); }, ms);
        signal.addEventListener('abort', abort, { once: true });
      });
    }
    read(url, job) {
      job.controller.signal.throwIfAborted();
      return new Promise((resolve, reject) => {
        const assetId = crypto.randomUUID(); this.assets.set(assetId, { resolve, reject, chunks: [], requestId: job.requestId });
        this.send({ type: 'preview.asset', requestId: job.requestId, assetId, url });
      });
    }
    async package(source, job) {
      const { root, document, wrapper, box } = source, signal = job.controller.signal;
      const before = root.outerHTML, copy = source.snapshot ? root.cloneNode(true) : this.renderer.snapshot(root, node => document.defaultView.getComputedStyle(node));
      if (box) copy.setAttribute('viewBox', `${box.x} ${box.y} ${box.width} ${box.height}`);
      if (!source.snapshot) this.renderer.posters(root, copy, wrapper);
      else if (copy.querySelector('foreignObject')) throw new Error('A cached HTML thumbnail needs the full viewer.');
      for (const style of copy.querySelectorAll('style')) style.remove();
      const read = url => this.read(url, job);
      const faces = copy.querySelector('text,tspan,textPath') ? await this.renderer.fontFaces(document, read) : [];
      const packager = new this.renderer.Packager({ read, base: document.baseURI, fontFaces: faces,
        readLocal: url => localImage(url, job.deckId, signal) });
      // Fail early when a programmatically loaded font has no embeddable bytes;
      // the full viewer supplies Google's exact glyph outlines for this case.
      await packager.fonts(copy); signal.throwIfAborted();
      await packager.inline(copy); signal.throwIfAborted();
      const result = await this.renderer.rasterize(copy); signal.throwIfAborted();
      if ((!source.snapshot && !root.isConnected) || root.outerHTML !== before) throw new Error('The slide changed while its preview was rendering.');
      return result;
    }
    captureFilmstrip() {
      for (const node of this.document.querySelectorAll('.punch-filmstrip-thumbnail[data-slide-page-id]')) {
        const id = node.getAttribute('data-slide-page-id');
        if (!idPattern.test(id)) continue;
        try {
          const source = filmstrip(this.document, id), signature = source.root.outerHTML;
          if (this.snapshots.get(id)?.signature === signature) continue;
          const root = this.renderer.snapshot(source.root, el => this.document.defaultView.getComputedStyle(el));
          const chars = root.outerHTML.length;
          // Bound retained clone memory; an uncached large slide still has the
          // embedded viewer path and the normal final WebP size reduction.
          if (chars > 16 * 1024 * 1024) continue;
          if (this.snapshots.has(id)) { this.snapshotChars -= this.snapshots.get(id).chars; this.snapshots.delete(id); }
          while (this.snapshotChars + chars > 16 * 1024 * 1024 && this.snapshots.size) {
            const first = this.snapshots.keys().next().value; this.snapshotChars -= this.snapshots.get(first).chars; this.snapshots.delete(first);
          }
          this.snapshots.set(id, { root, wrapper: root, document: this.document, box: source.box, snapshot: true, signature, chars });
          this.snapshotChars += chars;
        } catch { /* An incomplete/loading thumbnail is never accepted as blank. */ }
      }
    }
    async materialize(job) {
      if (this.warming) await this.warming.catch(() => {});
      const signal = job.controller.signal; signal.throwIfAborted();
      if (this.warmedRevision === this.revision) return;
      const pane = this.document.querySelector('.punch-filmstrip-scroll');
      if (!pane || pane.clientHeight <= 0) return;
      const run = async () => {
        const original = pane.scrollTop, started = Date.now(); let interrupted = false;
        const interrupt = () => { interrupted = true; };
        for (const event of ['wheel', 'pointerdown', 'keydown']) pane.addEventListener(event, interrupt, { capture: true });
        globalThis.PresenterSvgPreviews.materializing = true;
        try {
          this.captureFilmstrip();
          const step = Math.max(100, Math.floor(pane.clientHeight * .8));
          for (let top = 0; Date.now() - started < 15_000; top += step) {
            signal.throwIfAborted(); if (interrupted) break;
            const end = Math.max(0, pane.scrollHeight - pane.clientHeight);
            pane.scrollTop = Math.min(top, end);
            await this.pause(120, signal); this.captureFilmstrip();
            if (top >= end) { this.warmedRevision = this.revision; break; }
          }
        } finally {
          for (const event of ['wheel', 'pointerdown', 'keydown']) pane.removeEventListener(event, interrupt, { capture: true });
          if (!interrupted) pane.scrollTop = original;
          // Allow Slides to restore its original visible-node window before the
          // editor's fingerprint scan resumes. No slide is selected or edited.
          await new Promise(resolve => setTimeout(resolve, 150));
          globalThis.PresenterSvgPreviews.materializing = false;
          this.send({ type: 'preview.materialized', requestId: job.requestId });
        }
      };
      const warming = run(); this.warming = warming;
      try { await warming; } finally { if (this.warming === warming) this.warming = null; }
    }
    frameDocument() {
      try {
        const document = this.frame?.contentDocument;
        return document && new URL(document.URL).searchParams.get('presenterPalSvg') === this.frameNonce ? document : null;
      } catch { return null; }
    }
    async waitRoot(slideId, signal, timeout) {
      const start = Date.now(); let previous = '', stable = 0;
      while (Date.now() - start < timeout) {
        signal.throwIfAborted();
        const source = visibleRoot(this.frameDocument(), slideId);
        if (source) {
          const html = source.root.outerHTML; stable = html === previous ? stable + 1 : 0; previous = html;
          if (stable >= 2 && source.document.fonts.status === 'loaded') return source;
        }
        await this.pause(100, signal);
      }
      return null;
    }
    async viewer(job) {
      const signal = job.controller.signal;
      if (this.frame?.isConnected) {
        const document = this.frameDocument();
        if (document && !visibleRoot(document, job.slideId)) {
          const picker = document.querySelector('.punch-viewer-navbar-page'); gesture(picker);
          const options = Array.from(document.querySelectorAll('[role="menuitemradio"]'));
          const target = options.find(node => Number(node.getAttribute('aria-posinset')) === job.slideNumber || new RegExp(`^Slide ${job.slideNumber}(?:\\s*:|$)`).test(node.textContent.trim()));
          gesture(target);
          const source = target && await this.waitRoot(job.slideId, signal, 1200);
          if (source) return source;
        } else if (document) {
          const source = await this.waitRoot(job.slideId, signal, 1200); if (source) return source;
        }
      }
      signal.throwIfAborted();
      if (!this.frame?.isConnected) {
        this.frame = this.document.createElement('iframe'); this.frame.id = 'presenter-pal-svg-viewer';
        this.frame.setAttribute('aria-hidden', 'true'); this.frame.setAttribute('tabindex', '-1'); this.frame.inert = true;
        this.frame.setAttribute('allow', "autoplay 'none'; fullscreen 'none'");
        this.frame.style.cssText = 'position:fixed!important;left:-20000px!important;top:0!important;width:1280px!important;height:720px!important;border:0!important;opacity:0!important;pointer-events:none!important;';
        this.document.documentElement.append(this.frame);
      }
      this.frameNonce = crypto.randomUUID();
      this.frame.src = `https://docs.google.com/presentation/${job.account || ''}d/${job.deckId}/present?slide=id.${job.slideId}&presenterPalSvg=${this.frameNonce}`;
      const source = await this.waitRoot(job.slideId, signal, 30_000);
      if (!source) throw new Error('The embedded Slides viewer did not expose the requested SVG.');
      return source;
    }
    async render(job) {
      let result, source = 'filmstrip', candidate;
      try {
        try { candidate = filmstrip(this.document, job.slideId); }
        catch {
          candidate = this.snapshots.get(job.slideId);
          if (!candidate) { await this.materialize(job); candidate = this.snapshots.get(job.slideId); }
          if (!candidate) throw new Error('The filmstrip did not materialize this slide.');
        }
        result = await this.package(candidate, job);
      } catch (error) {
        job.controller.signal.throwIfAborted(); source = 'embedded-viewer';
        console.debug('Presenter Pal filmstrip fallback:', error.message);
        result = await this.package(await this.viewer(job), job);
      }
      console.info('Presenter Pal preview source:', source, job.slideId);
      return { ...result, source };
    }
    handle(message) {
      if (message.type === 'preview.cancel' && (!message.requestId || message.requestId === this.job?.requestId)) this.cancel();
      if (message.type === 'preview.request' && idPattern.test(message.slideId) && /^[\w-]+$/.test(message.deckId) && /^(?:u\/\d+\/)?$/.test(message.account || '')) {
        if (this.job) this.cancel(); clearTimeout(this.idleTimer);
        if (this.revision !== message.revision) { this.snapshots.clear(); this.snapshotChars = 0; this.warmedRevision = undefined; this.revision = message.revision; }
        const job = { ...message, controller: new AbortController() }; this.job = job;
        this.render(job).then(result => {
          if (this.job === job) this.send({ type: 'preview', requestId: job.requestId, slideId: job.slideId, ...result });
        }, error => {
          if (this.job === job) this.send({ type: 'preview', requestId: job.requestId, slideId: job.slideId, error: `Static SVG preview unavailable: ${error.message}` });
        }).finally(() => {
          if (this.job === job) { this.job = null; this.idleTimer = setTimeout(() => this.closeFrame(), 1500); }
        });
      }
      if (message.type === 'preview.asset.result') {
        const item = this.assets.get(message.assetId);
        if (!item || message.requestId !== this.job?.requestId || item.requestId !== message.requestId) return;
        if (message.error) { this.assets.delete(message.assetId); item.reject(new Error(message.error)); return; }
        if (typeof message.data !== 'string' || message.data.length > 262144) { this.assets.delete(message.assetId); item.reject(new Error('Invalid slide resource chunk.')); return; }
        item.chunks.push(Uint8Array.from(atob(message.data), character => character.charCodeAt(0)));
        if (message.done) {
          this.assets.delete(message.assetId);
          const bytes = new Uint8Array(item.chunks.reduce((n, part) => n + part.length, 0)); let offset = 0;
          for (const part of item.chunks) { bytes.set(part, offset); offset += part.length; }
          item.resolve({ type: message.typeHint, bytes });
        }
      }
    }
    closeFrame() { this.frame?.remove(); this.frame = null; this.frameNonce = null; }
    cancel() {
      this.job?.controller.abort(); this.job = null;
      for (const item of this.assets.values()) item.reject(new Error('Slide rendering was cancelled.')); this.assets.clear();
      this.closeFrame();
    }
    stop() { this.cancel(); clearTimeout(this.idleTimer); this.closeFrame(); this.snapshots.clear(); this.snapshotChars = 0; }
  }
  globalThis.PresenterSvgPreviews = { Previews, filmstrip, visibleRoot, marker, localImage, create: send => /\/edit(?:$|\/)/.test(location.pathname) ? new Previews({ send }) : null };
})();
