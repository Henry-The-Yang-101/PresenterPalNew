(() => {
  const limit = 32 * 1024 * 1024, chunkLimit = 192 * 1024;
  const descriptorProperties = ['family', 'weight', 'style', 'stretch', 'unicodeRange', 'variant', 'featureSettings', 'variationSettings', 'ascentOverride', 'descentOverride', 'lineGapOverride', 'sizeAdjust'];
  class Sources {
    constructor(document) { this.document = document; this.cache = new Map(); this.bytes = 0; }
    request(message, signal) {
      const view = this.document.defaultView, origin = new URL(this.document.URL).origin, id = crypto.randomUUID();
      return new Promise((resolve, reject) => {
        const finish = (error, value) => {
          clearTimeout(timer); view.removeEventListener('message', receive); signal.removeEventListener('abort', abort);
          error ? reject(error) : resolve(value);
        };
        const receive = event => {
          if (event.source !== view || event.origin !== origin || event.data?.type !== 'presenter-pal:font-source:result' || event.data.id !== id) return;
          finish(event.data.error ? new Error('Captured font data is unavailable.') : null, event.data);
        };
        const abort = () => finish(new DOMException('Cancelled', 'AbortError'));
        const timer = setTimeout(() => finish(new Error('The font source hook timed out.')), 2000);
        view.addEventListener('message', receive); signal.addEventListener('abort', abort, { once: true });
        if (signal.aborted) { abort(); return; }
        view.postMessage({ type: 'presenter-pal:font-source', id, ...message }, origin);
      });
    }
    async faces(families, signal) {
      const { faces } = await this.request({ operation: 'list', families }, signal);
      if (!Array.isArray(faces) || faces.length > 256) throw new Error('Invalid captured font list.');
      const result = [];
      for (const face of faces) {
        signal.throwIfAborted();
        if (!['css', 'bytes'].includes(face.kind) || !/^\d{1,12}$/.test(face.key) || !Number.isSafeInteger(face.length) || face.length < 1 ||
            face.length * (face.kind === 'css' ? 2 : 1) > limit || typeof face.base !== 'string' || face.base.length > 4096 ||
            descriptorProperties.some(key => face[key] !== undefined && (typeof face[key] !== 'string' || face[key].length > 300 || /[;{}<>\x00-\x1f]/.test(face[key]))) ||
            typeof face.family !== 'string' || !families.some(value => value.toLowerCase() === face.family.trim().replace(/^['"]|['"]$/g, '').toLowerCase())) throw new Error('Invalid captured font metadata.');
        const cacheKey = JSON.stringify(face);
        if (this.cache.has(cacheKey)) {
          const cached = this.cache.get(cacheKey); this.cache.delete(cacheKey); this.cache.set(cacheKey, cached); result.push(cached.face); continue;
        }
        const parts = []; let offset = 0;
        while (offset < face.length) {
          const response = await this.request({ operation: 'read', key: face.key, offset }, signal), chunk = response.chunk;
          if (face.kind === 'css' ? typeof chunk !== 'string' : Object.prototype.toString.call(chunk) !== '[object Uint8Array]') throw new Error('Invalid captured font chunk.');
          if (!chunk.length || chunk.length > chunkLimit || offset + chunk.length > face.length || response.done !== (offset + chunk.length === face.length)) throw new Error('Invalid captured font source length.');
          parts.push(chunk); offset += chunk.length;
        }
        let src;
        if (face.kind === 'css') src = parts.join('');
        else {
          const bytes = new Uint8Array(face.length); let index = 0;
          for (const part of parts) { bytes.set(part, index); index += part.length; }
          src = `url("${globalThis.PresenterSvgRenderer.dataUrl(bytes, 'application/octet-stream')}")`;
        }
        const embedded = { ...face, family: face.family.trim().replace(/^['"]|['"]$/g, ''), src, range: face.unicodeRange }, cost = src.length * 2;
        if (cost <= limit) {
          while (this.bytes + cost > limit && this.cache.size) { const first = this.cache.keys().next().value; this.bytes -= this.cache.get(first).cost; this.cache.delete(first); }
          this.cache.set(cacheKey, { face: embedded, cost }); this.bytes += cost;
        }
        result.push(embedded);
      }
      return result;
    }
    clear() { this.cache.clear(); this.bytes = 0; }
  }
  globalThis.PresenterFontSources = { Sources, create: document => new Sources(document) };
})();
