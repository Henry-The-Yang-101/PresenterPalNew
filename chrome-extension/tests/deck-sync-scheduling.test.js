import test from 'node:test';
import assert from 'node:assert/strict';
import { DeckSync } from '../scripts/deck-sync.js';

function harness(count = 66) {
  const ids = Array.from({ length: count }, (_, i) => `slide-${i}`);
  const renders = [], binary = [], queued = [];
  let scheduled = false, catalogs = 0;
  const sync = new DeckSync({
    now: () => 3000,
    wake: () => {
      if (scheduled) return;
      scheduled = true;
      queued.push(async () => { scheduled = false; await sync.tick(); });
    },
    connection: {
      state: { peerConnected: true }, capabilities: ['previews.ws.v1'], canPresent: () => true,
      sendPreviewMessage: () => true, sendPreviewBytes: bytes => { binary.push(bytes); return true; },
    },
    catalog: async () => {
      catalogs++;
      return { slides: ids, notes: ids.map(() => ''), revision: 'saved' };
    },
    render: async id => {
      renders.push(id);
      return { dataUrl: `data:image/webp;base64,${btoa(id)}`, width: 1600, height: 900 };
    },
  });
  Object.assign(sync, { deckId: 'deck', saved: true, catalogUrl: 'https://docs.google.com/catalog', catalogDue: 0, notesDue: 0 });
  return { sync, renders, binary, queued, catalogs: () => catalogs,
    async drain() {
      let turns = 0;
      while (queued.length) {
        assert.ok(++turns < 1000, 'An idle/cooling-down deck must not spin');
        await queued.shift()();
      }
    },
  };
}

test('one initial tick drains 66 serial renders without periodic poll delays', async () => {
  const h = harness();
  let active = 0, maximum = 0;
  const render = h.sync.render;
  h.sync.render = async id => {
    maximum = Math.max(maximum, ++active);
    await new Promise(resolve => setImmediate(resolve));
    const result = await render(id); active--; return result;
  };
  await h.sync.tick(); await h.drain();
  assert.equal(h.renders.length, 66); assert.equal(maximum, 1);
  assert.equal(h.sync.manifest.slides.filter(s => s.contentHash).length, 66);
  assert.equal(h.sync.ready, false); // Rendering is not a phone acknowledgement.
  assert.equal(h.catalogs(), 1); // The same catalog supplies notes and order.
  assert.equal(h.sync.notesDue, Infinity);
  assert.equal(h.queued.length, 0);
});

test('phone requests and matching receipts wake transfers; stale receipts do not', async () => {
  const h = harness(3); await h.sync.tick(); await h.drain();
  const m = h.sync.manifest, hashes = m.slides.map(s => s.contentHash);
  const event = (type, payload) => h.sync.receive({ type, payload: { syncId: m.syncId, ...payload } });
  event('previews.request', { manifestHash: m.manifestHash, hashes });
  await h.drain(); assert.equal(h.binary.length, 1);
  event('previews.received', { syncId: 'old', contentHash: hashes[0] });
  event('previews.received', { contentHash: hashes[2] });
  assert.equal(h.queued.length, 0); assert.equal(h.binary.length, 1);
  event('previews.received', { contentHash: hashes[0] });
  await h.drain(); assert.equal(h.binary.length, 2);
  event('previews.received', { contentHash: hashes[1] });
  await h.drain(); assert.equal(h.binary.length, 3);
  event('previews.received', { contentHash: hashes[2] }); await h.drain();
  assert.equal(h.sync.ready, false);
  event('previews.ready', { manifestHash: m.manifestHash });
  assert.equal(h.sync.ready, true);
});

test('a throttled renderer waits for its cooldown instead of continuously waking itself', async () => {
  const h = harness(); let attempts = 0;
  h.sync.render = async () => {
    attempts++;
    throw Object.assign(new Error('Google limit'), { retryAfter: 1000 });
  };
  await h.sync.tick(); await h.drain();
  assert.equal(attempts, 1); assert.equal(h.queued.length, 0);
  assert.equal(h.sync.retryAt, 4000);
});

test('cancelling before the queued continuation starts prevents further renders', async () => {
  const h = harness(); await h.sync.tick();
  assert.equal(h.renders.length, 1);
  h.sync.cancel(); await h.drain();
  assert.equal(h.renders.length, 1);
});

test('a save during catalog loading keeps its later notes refresh pending', async () => {
  const h = harness(1); let resolve;
  h.sync.saves = 1;
  h.sync.catalog = () => new Promise(done => { resolve = done; });
  const loading = h.sync.refreshCatalog();
  h.sync.saves = 2; h.sync.notesDue = 4000;
  resolve({ slides: ['slide-0'], notes: ['earlier notes'], revision: 'saved' });
  await loading;
  assert.equal(h.sync.notesDue, 4000);
});
