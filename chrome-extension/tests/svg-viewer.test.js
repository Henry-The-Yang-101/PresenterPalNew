import test from 'node:test';
import assert from 'node:assert/strict';
import { SvgViewer, viewerIdentity } from '../scripts/svg-viewer.js';
const nonce = '00000000-0000-4000-8000-000000000000';
const settle = () => new Promise(resolve => setImmediate(resolve));
function harness() {
  const calls = [], listeners = {}, assets = { clear() {}, read: async () => ({ bytes: new Uint8Array(400_000), type: 'image/png' }) };
  const viewer = new SvgViewer({ uuid: () => nonce, assets, tabs: {
    create: async options => { calls.push(['create', options]); return { id: 100 }; },
    update: async (id, options) => { calls.push(['update', id, options]); },
    remove: async id => { calls.push(['remove', id]); },
  } });
  const messages = [];
  const port = { name: 'presenter-pal-svg-renderer', sender: { tab: { id: 100 }, frameId: 0, url: `https://docs.google.com/presentation/d/deck/present?presenterPalSvg=${nonce}` },
    onMessage: { addListener: fn => listeners.message = fn }, onDisconnect: { addListener: fn => listeners.disconnect = fn },
    postMessage: message => messages.push(message), disconnect() { this.rejected = true; } };
  const done = () => listeners.message({ type: 'svg.result', nonce, slideId: viewer.pending.slideId, dataUrl: 'data:image/webp;base64,eA==', width: 800, height: 450 });
  return { viewer, calls, port, messages, listeners, done };
}
test('one serial inactive viewer preserves slide identity and reuses its tab without capture APIs', async () => {
  const h = harness(), first = h.viewer.render(1, 'deck', 'a', 'u/2/'), second = h.viewer.render(1, 'deck', 'b');
  await settle(); assert.equal(h.viewer.pending.slideId, 'a');
  assert.match(h.calls.find(c => c[2]?.url)?.[2].url, /presentation\/u\/2\/d\/deck\/present/);
  assert.equal(h.calls[0][1].active, false); assert.equal(h.viewer.connect(h.port), true); h.done();
  assert.equal((await first).width, 800); await settle();
  assert.equal(h.viewer.pending.slideId, 'b'); h.viewer.connect(h.port); h.done(); await second;
  assert.equal(h.calls.filter(c => c[0] === 'create').length, 1);
  await h.viewer.close(); assert.equal(h.viewer.removed(100), true);
});
test('a spoofed normal tab, iframe or stale navigation cannot request private resources or complete a render', async () => {
  const h = harness(), job = h.viewer.render(1, 'deck', 'a'); await settle();
  for (const change of [{ tab: { id: 99 } }, { frameId: 3 }, { url: h.port.sender.url.replace(nonce, 'other') }]) {
    const port = { ...h.port, sender: { ...h.port.sender, ...change } }; h.viewer.connect(port); assert.equal(port.rejected, true);
  }
  h.viewer.connect(h.port); h.listeners.message({ type: 'svg.result', nonce: 'stale', slideId: 'a', error: 'bad' });
  assert.ok(h.viewer.pending); h.done(); await job; await h.viewer.close();
  assert.equal(viewerIdentity('https://example.com/presentation/d/deck/present?presenterPalSvg=' + nonce), null);
});
test('resource chunks stay below message ceilings and cancellation rejects queued jobs', async () => {
  const h = harness(), job = h.viewer.render(1, 'deck', 'a'); await settle(); h.viewer.connect(h.port);
  h.listeners.message({ type: 'svg.asset', nonce, assetId: 'asset', url: 'https://docs.google.com/slides-images/a' });
  await settle(); const chunks = h.messages.filter(m => m.type === 'svg.asset.result');
  assert.equal(chunks.length, 3); assert.ok(chunks.every(c => c.data.length <= 262144)); assert.equal(chunks.at(-1).done, true);
  const queued = h.viewer.render(1, 'deck', 'b');
  const assertions = [assert.rejects(job, /cancelled/), assert.rejects(queued, /cancelled/)];
  h.viewer.invalidate(1); await Promise.all(assertions); await h.viewer.close();
});
test('closing a viewer or sending an oversized result is a visible failure', async () => {
  const h = harness(), job = h.viewer.render(1, 'deck', 'a'); await settle(); h.viewer.connect(h.port);
  h.listeners.message({ type: 'svg.result', nonce, slideId: 'a', width: 800, height: 450, dataUrl: 'data:image/webp;base64,' + 'x'.repeat(700_000) });
  await assert.rejects(job, /invalid phone preview/); await h.viewer.close(); h.viewer.removed(100);
  const next = h.viewer.render(1, 'deck', 'b'); await settle(); h.viewer.removed(100); await assert.rejects(next, /closed/);
});
