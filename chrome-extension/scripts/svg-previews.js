(() => {
  const idPattern = /^[A-Za-z0-9_.-]{1,160}$/;
  const snapshotLimit = 16 * 1024 * 1024;
  const textSelector = 'text,tspan,textPath';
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
    return { root, wrapper: matches[0], document, box, contentId: group.id };
  }
  function readLocalResource(url, deckId, signal, kind = 'image') {
    const prefix = kind === 'font' ? 'filesystem:https://docs.google.com/persistent/docs/fonts/' : `filesystem:https://docs.google.com/persistent/docs/documents/${deckId}/image/`;
    let normalized; try { normalized = new URL(url.slice('filesystem:'.length)); } catch {}
    let filename; try { filename = decodeURIComponent(normalized?.pathname.slice(new URL(prefix.slice('filesystem:'.length)).pathname.length)); } catch {}
    if (!url.startsWith('filesystem:') || !normalized?.href.startsWith(prefix.slice('filesystem:'.length)) || normalized.username || normalized.password || normalized.search || normalized.hash ||
        !filename || /[/\\\x00-\x1f]/.test(filename) || ['.', '..'].includes(filename)) return Promise.reject(new Error(`Unsupported local slide ${kind} URL.`));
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
          if (!blob || (request.status && request.status !== 200)) throw new Error(`Local slide ${kind} is unavailable.`);
          resolve({ type: blob.type.split(';')[0], bytes: new Uint8Array(await blob.arrayBuffer()) });
        } catch (error) { reject(error); }
      };
      request.onerror = request.ontimeout = () => { done(); reject(new Error(`Local slide ${kind} could not be read.`)); };
      request.onabort = () => { done(); reject(new DOMException('Cancelled', 'AbortError')); };
      signal?.addEventListener('abort', abort, { once: true });
      if (signal?.aborted) { done(); reject(new DOMException('Cancelled', 'AbortError')); return; }
      request.send();
    });
  }
  class Previews {
    constructor({ send, document = globalThis.document, location = globalThis.location, renderer = globalThis.PresenterSvgRenderer,
      fontSources = globalThis.PresenterFontSources?.create(document) } = {}) {
      Object.assign(this, { send, document, location, renderer, fontSources }); this.assets = new Map(); this.snapshots = new Map(); this.snapshotChars = 0;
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
      const before = root.outerHTML, copy = source.snapshot ? root.cloneNode(true) : this.renderer.snapshot(root, node => document.defaultView.getComputedStyle(node), source.contentId);
      if (box) copy.setAttribute('viewBox', `${box.x} ${box.y} ${box.width} ${box.height}`);
      if (!source.snapshot) this.renderer.posters(root, copy, wrapper);
      else if (copy.querySelector('foreignObject')) throw new Error('A cached HTML thumbnail cannot be rendered without its original media geometry.');
      for (const style of copy.querySelectorAll('style')) style.remove();
      const read = url => this.read(url, job);
      const hasText = !!copy.querySelector(textSelector);
      const families = hasText ? this.renderer.fontFamilies(copy) : [], faces = [];
      if (hasText && this.fontSources) {
        try {
          const captured = await this.fontSources.faces(families, signal); faces.push(...captured);
          if (captured.length) console.info('Presenter Pal captured fonts:', JSON.stringify(captured.map(face => ({ family: face.family, kind: face.kind, length: face.length }))));
        }
        catch (error) { signal.throwIfAborted(); console.debug('Presenter Pal font source capture:', error.message); }
      }
      if (hasText) faces.unshift(...await this.renderer.fontFaces(document, read, families));
      const packager = new this.renderer.Packager({ read, base: document.baseURI, fontFaces: faces,
        readLocal: (url, kind) => readLocalResource(url, job.deckId, signal, kind) });
      // Captured FontFace sources supplement CSS rules with Google's exact bytes.
      await packager.fonts(copy); signal.throwIfAborted();
      await packager.inline(copy); signal.throwIfAborted();
      const result = await this.renderer.rasterize(copy); signal.throwIfAborted();
      if ((!source.snapshot && !root.isConnected) || root.outerHTML !== before) throw new Error('The slide changed while its preview was rendering.');
      return result;
    }
    async captureFilmstrip(signal) {
      let batch = 0;
      for (const node of this.document.querySelectorAll('.punch-filmstrip-thumbnail[data-slide-page-id]')) {
        signal.throwIfAborted();
        if (batch++ % 4 === 3) await this.pause(0, signal);
        const id = node.getAttribute('data-slide-page-id');
        if (!idPattern.test(id)) continue;
        try {
          const source = filmstrip(this.document, id), signature = source.root.outerHTML;
          if (this.snapshots.get(id)?.signature === signature) continue;
          const root = this.renderer.snapshot(source.root, el => this.document.defaultView.getComputedStyle(el), source.contentId);
          const chars = root.outerHTML.length;
          // Bound retained clone memory; a materialized slide can still be read live.
          if (chars > snapshotLimit) continue;
          this.removeSnapshot(id);
          while (this.snapshotChars + chars > snapshotLimit && this.snapshots.size) {
            this.removeSnapshot(this.snapshots.keys().next().value);
          }
          this.snapshots.set(id, { root, wrapper: root, document: this.document, box: source.box, snapshot: true, signature, chars });
          this.snapshotChars += chars;
        } catch { /* An incomplete/loading thumbnail is never accepted as blank. */ }
      }
    }
    removeSnapshot(id) {
      const snapshot = this.snapshots.get(id);
      if (!snapshot) return;
      this.snapshotChars -= snapshot.chars;
      this.snapshots.delete(id);
    }
    clearSnapshots() {
      this.snapshots.clear();
      this.snapshotChars = 0;
      this.hasWarmed = false;
      this.warmError = null;
      this.warmedPane = null;
    }
    prewarm() {
      // Pairing starts before the phone can request previews. Use that time
      // to load Google's off-screen thumbnails, without caching a revision
      // that the saved catalog has not verified yet.
      if (this.startupAttempted || this.job || this.warming) return;
      this.startupAttempted = true;
      const startup = { controller: new AbortController() };
      this.startup = startup;
      globalThis.PresenterSvgPreviews.materializing = true;
      startup.promise = (async () => {
        try {
          await this.renderFilmstrip(startup.controller.signal);
        } catch (error) {
          if (!startup.controller.signal.aborted) console.debug('Presenter Pal startup thumbnails:', error.message);
        } finally {
          if (this.startup === startup) {
            this.startup = null;
            globalThis.PresenterSvgPreviews.materializing = false;
            if (!startup.controller.signal.aborted) this.send({ type: 'preview.warmed' });
          }
        }
      })();
    }
    async materialize(job) {
      if (this.warming) await this.warming.catch(() => {});
      const signal = job.controller.signal; signal.throwIfAborted();
      const pane = this.document.querySelector('.punch-filmstrip-scroll');
      if (this.hasWarmed && this.warmedRevision === this.revision && this.warmedPane === pane) {
        if (this.warmError) throw this.warmError;
        return;
      }
      const run = async () => {
        globalThis.PresenterSvgPreviews.materializing = true;
        let failure, renderedPane;
        try {
          await this.renderFilmstrip(signal, job.slideIds);
          renderedPane = this.document.querySelector('.punch-filmstrip-scroll');
          await this.captureFilmstrip(signal);
          if (this.document.querySelector('.punch-filmstrip-scroll') !== renderedPane) {
            throw Object.assign(new Error('The filmstrip was replaced while capturing previews.'), { code: 'FILMSTRIP_REPLACED' });
          }
        } catch (error) {
          failure = error;
          throw error;
        } finally {
          // Unsupported hooks are attempted once per saved revision. A large
          // deck must not pay the hook timeout again for each missing slide.
          const transient = ['FILMSTRIP_UNAVAILABLE', 'CONTROLLER_MISSING', 'CONTROLLER_INITIALIZING',
            'FILMSTRIP_REPLACED', 'FILMSTRIP_CHANGED', 'RENDER_TIMEOUT', 'HOOK_TIMEOUT'].includes(failure?.code);
          if (!signal.aborted && !transient) {
            this.warmedRevision = this.revision; this.hasWarmed = true;
            this.warmedPane = renderedPane ?? pane; this.warmError = failure;
          }
          globalThis.PresenterSvgPreviews.materializing = false;
          this.send({ type: 'preview.materialized', requestId: job.requestId });
        }
      };
      const warming = run(); this.warming = warming;
      try { await warming; } finally { if (this.warming === warming) this.warming = null; }
    }
    renderFilmstrip(signal, slideIds) {
      const view = this.document.defaultView, id = crypto.randomUUID();
      return new Promise((resolve, reject) => {
        const finish = error => {
          clearTimeout(timer); view.removeEventListener('message', receive); signal.removeEventListener('abort', abort);
          if (error) view.postMessage({ type: 'presenter-pal:filmstrip-render:cancel', id }, this.location.origin);
          error ? reject(error) : resolve();
        };
        const receive = event => {
          if (event.source !== view || event.origin !== this.location.origin || event.data?.type !== 'presenter-pal:filmstrip-render:result' || event.data.id !== id) return;
          finish(event.data.error ? Object.assign(new Error(event.data.error), { code: event.data.code }) : null);
        };
        const abort = () => finish(new DOMException('Cancelled', 'AbortError'));
        const timer = setTimeout(() => finish(Object.assign(new Error('The Slides filmstrip hook timed out.'), { code: 'HOOK_TIMEOUT' })), 8250);
        view.addEventListener('message', receive); signal.addEventListener('abort', abort, { once: true });
        if (signal.aborted) { abort(); return; }
        view.postMessage({ type: 'presenter-pal:filmstrip-render', id, ...(slideIds ? { slideIds } : {}) }, this.location.origin);
      });
    }
    async render(job) {
      const started = Date.now();
      // A quick pairing can finish before startup rendering does. Join the
      // same bounded task rather than racing Google's partially drawn SVGs.
      await this.startup?.promise;
      job.controller.signal.throwIfAborted();
      // Validate completion and saved membership once per revision/pane even
      // when a live SVG exists: an in-progress drawing can already have its
      // background path. A ready deck performs no expansion or redraw.
      await this.materialize(job);
      let candidate;
      try { candidate = filmstrip(this.document, job.slideId); }
      catch {
        candidate = this.snapshots.get(job.slideId);
      }
      if (!candidate) throw new Error('The filmstrip did not materialize this slide.');
      const packagedAt = Date.now();
      const result = await this.package(candidate, job);
      console.info('Presenter Pal preview source:', 'filmstrip', job.slideId);
      console.info('Presenter Pal preview timings:', JSON.stringify({ slideId: job.slideId,
        sourceMs: packagedAt - started, renderMs: Date.now() - packagedAt, totalMs: Date.now() - started }));
      return { ...result, source: 'filmstrip' };
    }
    handle(message) {
      if (message.type === 'editor.config') {
        if (message.enabled) this.prewarm(); else this.stop();
      }
      if (message.type === 'preview.cancel' && (!message.requestId || message.requestId === this.job?.requestId)) this.cancel();
      if (message.type === 'preview.request' && idPattern.test(message.slideId) && /^[\w-]+$/.test(message.deckId)) {
        if (this.job) this.cancel();
        if (this.revision !== message.revision) { this.clearSnapshots(); this.revision = message.revision; }
        const job = { ...message, controller: new AbortController() }; this.job = job;
        this.render(job).then(result => {
          if (this.job === job) this.send({ type: 'preview', requestId: job.requestId, slideId: job.slideId, ...result });
        }, error => {
          // Only a verified adapter incompatibility permits presenting without
          // previews. Timeouts, incomplete slides and asset failures still fail.
          const unavailable = ['UNSUPPORTED_CONTROLLER', 'AMBIGUOUS_CONTROLLER', 'UNSUPPORTED_THUMBNAIL'].includes(error.code);
          if (this.job === job) this.send({ type: 'preview', requestId: job.requestId, slideId: job.slideId,
            code: unavailable ? 'SVG_RENDERER_UNAVAILABLE' : error.code,
            error: `${unavailable ? 'SVG renderer unavailable' : 'Static SVG preview unavailable'}: ${error.message}` });
        }).finally(() => {
          if (this.job === job) this.job = null;
        });
      }
      if (message.type === 'preview.asset.result') this.receiveAsset(message);
    }
    receiveAsset(message) {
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
    cancel() {
      this.job?.controller.abort(); this.job = null;
      for (const item of this.assets.values()) item.reject(new Error('Slide rendering was cancelled.')); this.assets.clear();
    }
    stop() {
      this.startup?.controller.abort();
      this.startupAttempted = false;
      this.cancel(); this.clearSnapshots(); this.fontSources?.clear();
    }
  }
  globalThis.PresenterSvgPreviews = { Previews, filmstrip, readLocalResource, create: send => /\/edit(?:$|\/)/.test(location.pathname) ? new Previews({ send }) : null };
})();
