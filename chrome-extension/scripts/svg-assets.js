// Asset access is deliberately separate from GoogleExports: these are the
// viewer's image/font dependencies, never /export/svg requests.
export function assetUrl(value) {
  const url = new URL(value);
  const host = url.hostname;
  if (url.protocol !== 'https:' || url.username || url.password || url.port ||
      !(host === 'docs.google.com' || host.endsWith('.googleusercontent.com') ||
        ['fonts.gstatic.com', 'fonts.googleapis.com', 'i.ytimg.com'].includes(host))) {
    // Identify the rejected endpoint without exposing signed paths, query
    // parameters, fragments or credentials in UI/logs (also applies to redirects).
    throw new Error(`A slide dependency is on an unsupported resource host (${url.protocol}//${url.host}).`);
  }
  // Never expose a general authenticated Google Docs fetch proxy.
  if (host === 'docs.google.com' && !/^\/(?:u\/\d+\/)?(?:slides-images(?:-rt)?|drawings\/d\/[^/]+\/image)\//.test(url.pathname)) {
    throw new Error('Unsupported Google slide image URL.');
  }
  url.hash = '';
  return url;
}
export class SvgAssets {
  constructor({ fetcher = globalThis.fetch.bind(globalThis), cacheBytes = 32 * 1024 * 1024 } = {}) {
    Object.assign(this, { fetcher, cacheBytes }); this.cache = new Map(); this.bytes = 0;
  }
  async read(value, signal) {
    const first = assetUrl(value), key = first.href;
    if (this.cache.has(key)) {
      const item = this.cache.get(key); this.cache.delete(key); this.cache.set(key, item); return item;
    }
    const timeout = AbortSignal.timeout(20_000);
    const combined = signal ? AbortSignal.any([signal, timeout]) : timeout;
    let url = first, response;
    for (let redirects = 0; redirects <= 5; redirects++) {
      response = await this.fetcher(url.href, { signal: combined, redirect: 'manual',
        credentials: url.hostname === 'docs.google.com' || url.hostname.endsWith('.googleusercontent.com') ? 'include' : 'omit' });
      if (response.status >= 300 && response.status < 400) {
        const destination = response.headers.get('location');
        if (!destination || redirects === 5) throw new Error('Slide dependency redirect could not be resolved.');
        url = assetUrl(new URL(destination, url).href); continue;
      }
      break;
    }
    if (!response.ok) throw new Error(`Slide dependency download failed (HTTP ${response.status}).`);
    const type = (response.headers.get('content-type') || '').split(';')[0].trim().toLowerCase();
    if (!(type.startsWith('image/') || type.startsWith('font/') || ['text/css', 'application/font-woff', 'application/vnd.ms-fontobject', 'application/octet-stream'].includes(type))) {
      throw new Error('A slide dependency returned an unexpected content type.');
    }
    const bytes = new Uint8Array(await response.arrayBuffer());
    if (!bytes.length) throw new Error('A slide dependency is empty.');
    const item = { type, bytes };
    // Large inputs are allowed to shrink through the existing WebP ladder;
    // only retained cache memory is bounded, not the raw export size.
    if (bytes.length <= this.cacheBytes) {
      while (this.bytes + bytes.length > this.cacheBytes && this.cache.size) {
        const oldest = this.cache.keys().next().value; this.bytes -= this.cache.get(oldest).bytes.length; this.cache.delete(oldest);
      }
      this.cache.set(key, item); this.bytes += bytes.length;
    }
    return item;
  }
  clear() { this.cache.clear(); this.bytes = 0; }
}

// Only an outstanding preview job on the editor's exact port may download an
// asset. A page cannot turn this into an arbitrary authenticated fetch proxy.
export async function sendPreviewAsset({ jobs, assets, port, message }) {
  const job = jobs.get(message?.requestId);
  if (!job || job.port !== port || job.kind !== 'preview.request' || typeof message.assetId !== 'string' ||
      message.assetId.length > 100 || typeof message.url !== 'string') return false;
  const send = value => { if (jobs.get(message.requestId) === job) port.postMessage({ type: 'preview.asset.result', requestId: message.requestId, assetId: message.assetId, ...value }); };
  try {
    const item = await assets.read(message.url, job.controller.signal);
    for (let offset = 0; offset < item.bytes.length; offset += 192 * 1024) {
      if (jobs.get(message.requestId) !== job) return true;
      const part = item.bytes.subarray(offset, offset + 192 * 1024); let binary = '';
      for (let start = 0; start < part.length; start += 8192) binary += String.fromCharCode(...part.subarray(start, start + 8192));
      send({ data: btoa(binary), typeHint: item.type, done: offset + part.length === item.bytes.length });
    }
  } catch (error) { try { send({ error: error.name === 'AbortError' ? 'Slide resource loading was cancelled.' : error.message }); } catch {} }
  return true;
}
