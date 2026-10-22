// Shared by every paired tab: editor exports use Google's browser endpoints,
// whose limits are not the published Slides API quotas.
export class GoogleExports {
  constructor({ fetch = globalThis.fetch.bind(globalThis), now = Date.now,
    wait = ms => new Promise(resolve => setTimeout(resolve, ms)), random = Math.random } = {}) {
    Object.assign(this, { fetch, now, wait, random });
    this.pending = new Map(); this.tail = Promise.resolve();
    this.lastStarted = -Infinity; this.cooldownUntil = 0; this.throttles = 0;
  }

  limited(attempted) {
    const error = new Error('Google is temporarily limiting slide exports.');
    error.retryAfter = Math.max(1, this.cooldownUntil - this.now());
    error.attempted = attempted;
    return error;
  }

  text(url, { contentType, label, maxBytes = Infinity }) {
    const key = `${contentType}:${maxBytes}:${url}`;
    if (this.pending.has(key)) return this.pending.get(key);
    const result = this.tail.then(async () => {
      if (this.now() < this.cooldownUntil) throw this.limited(false);
      const delay = this.lastStarted + 1000 - this.now();
      if (delay > 0) await this.wait(delay);
      this.lastStarted = this.now();
      const response = await this.fetch(url, {
        credentials: 'include', cache: 'no-store', signal: AbortSignal.timeout(15_000),
      });
      if (response.status === 429) {
        const header = response.headers.get('retry-after')?.trim();
        const seconds = header && /^\d+$/.test(header) ? Number(header) : NaN;
        const date = /^(Mon|Tue|Wed|Thu|Fri|Sat|Sun)/i.test(header ?? '') ? Date.parse(header) : NaN;
        const requested = Number.isFinite(seconds) ? seconds * 1000 : date - this.now();
        // Follow Google's requested wait when supplied. Otherwise probe using
        // short exponential backoff, not an assumed browser-export quota.
        const backoff = Math.min(64_000, 1000 * 2 ** Math.min(this.throttles++, 6));
        const delay = Number.isFinite(requested) && requested >= 0 ? requested : backoff;
        this.cooldownUntil = this.now() + delay + Math.floor(this.random() * 1000);
        await response.body?.cancel();
        throw this.limited(true);
      }
      if (!response.ok || !response.headers.get('content-type')?.includes(contentType)) {
        await response.body?.cancel();
        throw new Error(`${label} failed (HTTP ${response.status}).`);
      }
      const reader = response.body.getReader(), chunks = []; let size = 0;
      try {
        for (;;) {
          const { done, value } = await reader.read(); if (done) break;
          size += value.byteLength;
          // SVG input size does not predict the size of its rendered WebP.
          // Only metadata callers impose a download budget; previews are
          // constrained after rasterization and encoding instead.
          if (size > maxBytes) throw new Error(`${label} exceeds the ${maxBytes / (1024 * 1024)} MiB download limit.`);
          chunks.push(value);
        }
      } finally { await reader.cancel(); }
      this.throttles = 0;
      return new Blob(chunks).text();
    }).finally(() => this.pending.delete(key));
    this.pending.set(key, result);
    this.tail = result.catch(() => {});
    return result;
  }
}
