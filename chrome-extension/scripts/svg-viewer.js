import { SvgAssets } from './svg-assets.js';

export const SVG_VIEWER_PARAMETER = 'presenterPalSvg';
export function viewerIdentity(value) {
  try {
    const url = new URL(value), deckId = url.pathname.match(/^\/presentation\/(?:u\/\d+\/)?d\/([\w-]+)\/present$/)?.[1];
    const nonce = url.searchParams.get(SVG_VIEWER_PARAMETER);
    return url.origin === 'https://docs.google.com' && deckId && /^[\w-]{36}$/.test(nonce ?? '') ? { deckId, nonce } : null;
  } catch { return null; }
}
// One render worker for the extension, with one inactive viewer reused across
// the batch. No debugger, screenshots, activeTab or capture permissions.
export class SvgViewer {
  constructor({ tabs, assets = new SvgAssets(), uuid = () => crypto.randomUUID(), deadline = 60_000, idle = 1500 } = {}) {
    Object.assign(this, { tabs, assets, uuid, deadline, idle }); this.queue = Promise.resolve(); this.epochs = new Map(); this.retired = new Set();
  }
  owns(tabId) { return this.viewer?.tabId === tabId; }
  render(source, deckId, slideId, account = '') {
    if (!/^(?:u\/\d+\/)?$/.test(account) || !/^[\w-]+$/.test(deckId) || !/^[A-Za-z0-9_.-]{1,160}$/.test(slideId)) return Promise.reject(new Error('Invalid slide identity.'));
    const epoch = this.epochs.get(source) ?? 0;
    const job = this.queue.then(() => {
      if ((this.epochs.get(source) ?? 0) !== epoch) throw new Error('Slide rendering was cancelled.');
      return this.run(source, deckId, slideId, epoch, account);
    });
    this.queue = job.catch(() => {}); return job;
  }
  async run(source, deckId, slideId, epoch, account) {
    clearTimeout(this.idleTimer);
    if (this.viewer && (this.viewer.source !== source || this.viewer.deckId !== deckId)) await this.close();
    if (!this.viewer) {
      const tab = await this.tabs.create({ url: 'about:blank', active: false });
      this.viewer = { tabId: tab.id, source, deckId };
      await this.tabs.update(tab.id, { muted: true });
    }
    if ((this.epochs.get(source) ?? 0) !== epoch) { await this.close(); throw new Error("Slide rendering was cancelled."); }
    const viewer = this.viewer, nonce = this.uuid(), controller = new AbortController();
    const url = `https://docs.google.com/presentation/${account}d/${deckId}/present?slide=id.${slideId}&${SVG_VIEWER_PARAMETER}=${nonce}`;
    try {
      return await new Promise((resolve, reject) => {
        const timer = setTimeout(() => this.finish(new Error('The background slide renderer timed out. Retry after Slides finishes loading.')), this.deadline);
        this.pending = { source, deckId, slideId, nonce, controller, timer, resolve, reject };
        this.tabs.update(viewer.tabId, { url }).catch(() => this.finish(new Error('The background slide viewer could not be opened.')));
      });
    } catch (error) { await this.close(); throw error; }
    finally {
      if (this.viewer === viewer) this.idleTimer = setTimeout(() => { this.close().catch(() => {}); }, this.idle);
    }
  }
  connect(port) {
    if (port.name !== 'presenter-pal-svg-renderer') return false;
    const identity = viewerIdentity(port.sender?.url), pending = this.pending;
    if (!pending || !this.owns(port.sender?.tab?.id) || port.sender.frameId !== 0 ||
        identity?.nonce !== pending.nonce || identity.deckId !== pending.deckId) { port.disconnect(); return true; }
    pending.port = port;
    port.onMessage.addListener(message => {
      if (this.pending !== pending || message?.nonce !== pending.nonce) return;
      if (message.type === 'svg.asset' && typeof message.assetId === 'string' && message.assetId.length < 100 && typeof message.url === 'string') {
        this.asset(port, pending, message).catch(() => {});
      }
      if (message.type === 'svg.result' && message.slideId === pending.slideId) {
        if (message.error) this.finish(new Error(String(message.error).slice(0, 500)));
        else if (typeof message.dataUrl !== 'string' || message.dataUrl.length > 700_000 || !message.dataUrl.startsWith('data:image/webp;base64,') ||
            !Number.isInteger(message.width) || !Number.isInteger(message.height) || message.width < 1 || message.width > 800 || message.height < 1 || message.height > 1600) {
          this.finish(new Error('The SVG renderer returned an invalid phone preview.'));
        } else this.finish(null, { dataUrl: message.dataUrl, width: message.width, height: message.height });
      }
    });
    port.onDisconnect.addListener(() => { if (this.pending === pending) this.finish(new Error('The background slide viewer disconnected.')); });
    port.postMessage({ type: 'svg.render', nonce: pending.nonce, slideId: pending.slideId });
    return true;
  }
  async asset(port, pending, message) {
    try {
      const item = await this.assets.read(message.url, pending.controller.signal);
      // Chunk encoded data to avoid the runtime message size ceiling on large
      // source images. Only final WebP crosses the worker/DeckSync boundary.
      for (let offset = 0; offset < item.bytes.length; offset += 192 * 1024) {
        if (this.pending !== pending) return;
        const part = item.bytes.subarray(offset, offset + 192 * 1024);
        let binary = ''; for (let start = 0; start < part.length; start += 8192) binary += String.fromCharCode(...part.subarray(start, start + 8192));
        port.postMessage({ type: 'svg.asset.result', nonce: pending.nonce, assetId: message.assetId, typeHint: item.type, data: btoa(binary),
          done: offset + part.length === item.bytes.length });
      }
    } catch (error) {
      if (this.pending === pending) {
        try { port.postMessage({ type: 'svg.asset.result', nonce: pending.nonce, assetId: message.assetId, error: error.name === 'AbortError' ? 'Slide resource loading was cancelled.' : error.message }); } catch {}
      }
    }
  }
  finish(error, result) {
    const pending = this.pending; if (!pending) return;
    this.pending = null; clearTimeout(pending.timer); pending.controller.abort();
    error ? pending.reject(error) : pending.resolve(result);
  }
  invalidate(source) {
    this.epochs.set(source, (this.epochs.get(source) ?? 0) + 1);
    if (this.pending?.source === source) this.finish(new Error('Slide rendering was cancelled.'));
    if (this.viewer?.source === source) this.close().catch(() => {});
  }
  removed(tabId) {
    if (this.retired.delete(tabId)) return true;
    if (!this.owns(tabId)) return false;
    this.viewer = null; this.finish(new Error('The background slide viewer was closed.')); return true;
  }
  async close() {
    clearTimeout(this.idleTimer);
    const viewer = this.viewer; this.viewer = null;
    if (viewer) { this.retired.add(viewer.tabId); try { await this.tabs.remove(viewer.tabId); } catch { this.retired.delete(viewer.tabId); } }
    this.assets.clear();
  }
}
