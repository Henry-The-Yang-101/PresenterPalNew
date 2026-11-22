import test from 'node:test';
import assert from 'node:assert/strict';
import { DeckSync } from '../scripts/deck-sync.js';

const unavailable = () => Object.assign(new Error('SVG renderer unavailable: unsupported controller'), { code: 'SVG_RENDERER_UNAVAILABLE' });

function harness() {
  let now = 0, revision = '1', notes = ['First notes', 'Second notes', 'Third notes'];
  const sent = [], released = [], renders = [];
  const connection = {
    state: { peerConnected: true }, capabilities: ['previews.ws.v1', 'notes.v1'], canPresent: () => true,
    sendPreviewMessage: (type, payload) => (sent.push({ type, payload }), true),
    sendPreviewBytes: bytes => (sent.push({ type: 'image', bytes }), true),
    sendNotes: payload => (sent.push({ type: 'notes.update', payload }), true),
  };
  const sync = new DeckSync({
    connection, now: () => now,
    catalog: async () => ({ slides: ['a', 'b', 'c'], revision, notes }),
    render: async id => {
      renders.push(id);
      throw unavailable();
    },
    release: (...args) => released.push(args),
  });
  sync.deckId = 'deck';
  const snapshot = (saved = true) => sync.snapshot({
    slides: [{ slideId: 'a', signature: 'a', isSkipped: false }], // Offscreen skip markers may be unavailable too.
    skipMetadata: true, saved, saves: revision, catalogUrl: 'https://docs.google.com/catalog',
  });
  snapshot(); sync.begin('present'); now = 3000;
  return { sync, sent, released, renders, connection, snapshot,
    advance: ms => { now += ms; },
    editNotes: () => { revision = '2'; notes = ['Edited notes', '', '']; snapshot(); },
    tick: async (count = 1) => { for (let i = 0; i < count; i++) await sync.tick(); },
    receive: (type, payload = {}, manifest = sync.manifest) => sync.receive({ type,
      payload: { syncId: manifest.syncId, manifestHash: manifest.manifestHash, ...payload } }),
  };
}

test('an unavailable renderer sends notes and image-free slide metadata, then starts without a preview acknowledgement', async () => {
  const h = harness(); await h.tick(3);
  assert.equal(h.sync.error, '');
  assert.deepEqual(h.renders, ['a']);
  assert.equal(h.sync.ready, false);
  assert.deepEqual(h.sync.manifest.slides.map(s => s.slideId), ['a', 'b', 'c']);
  assert.ok(h.sync.manifest.slides.every(s => s.contentHash === null && s.byteLength === 0));
  assert.deepEqual(h.sent[0], { type: 'notes.update', payload: { deckId: 'deck', notes: [
    { slideId: 'a', text: 'First notes' }, { slideId: 'b', text: 'Second notes' }, { slideId: 'c', text: 'Third notes' },
  ] } });
  assert.equal(h.sync.confirm(...h.released[0]), true);
  h.editNotes(); h.advance(1000); await h.tick();
  assert.equal(h.sent.filter(m => m.type === 'notes.update').at(-1).payload.notes[0].text, 'Edited notes');
  assert.deepEqual(h.renders, ['a']); // Notes keep refreshing without retrying the incompatible renderer.
});

test('ordinary rendering and pending phone receipts still block Present', async () => {
  const h = harness(); h.sync.skipAware = false;
  let finish;
  h.sync.render = id => new Promise(resolve => { finish = () => resolve({
    dataUrl: `data:image/webp;base64,${btoa(id)}`, width: 8, height: 5,
  }); });
  for (let i = 0; i < 3; i++) {
    const rendering = h.sync.tick(); await new Promise(resolve => setImmediate(resolve));
    await h.tick(); assert.equal(h.released.length, 0);
    finish(); await rendering;
  }
  await h.tick(2);
  assert.equal(h.sync.rendererUnavailable, false);
  assert.equal(h.released.length, 0);
  const hashes = h.sync.manifest.slides.map(s => s.contentHash);
  h.receive('previews.request', { hashes });
  for (const contentHash of hashes) {
    await h.tick(); assert.equal(h.sync.inFlight, contentHash); assert.equal(h.released.length, 0);
    h.receive('previews.received', { contentHash });
  }
  await h.tick(); assert.equal(h.released.length, 0);
  h.receive('previews.ready');
  assert.equal(h.sync.confirm(...h.released[0]), true);
});

for (const beginDuringTransfer of [false, true]) test(`renderer failure drains every pending receipt, including Present during transfer: ${beginDuringTransfer}`, async () => {
  const h = harness(); h.sync.skipAware = false;
  h.sync.render = async id => {
    if (id === 'c') throw unavailable();
    return { dataUrl: `data:image/webp;base64,${btoa(id)}`, width: 8, height: 5 };
  };
  await h.tick(2);
  const batch = h.sync.manifest, hashes = batch.slides.filter(s => s.contentHash).map(s => s.contentHash);
  h.receive('previews.request', { hashes });
  await h.tick(3);
  assert.equal(h.sync.rendererUnavailable, true);
  assert.equal(h.sync.manifest, batch);
  assert.equal(h.sync.inFlight, hashes[0]);
  assert.equal(h.released.length, 0);
  if (beginDuringTransfer) {
    h.sync.begin('present-during-transfer'); await h.tick(2);
    assert.equal(h.sync.manifest, batch);
    assert.equal(h.sync.inFlight, hashes[0]);
    assert.equal(h.released.length, 0);
  }
  h.receive('previews.received', { contentHash: hashes[0], syncId: 'stale' });
  await h.tick(); assert.equal(h.sync.inFlight, hashes[0]);
  for (const contentHash of hashes) {
    assert.equal(h.sync.inFlight, contentHash); assert.equal(h.released.length, 0);
    h.receive('previews.received', { contentHash }, batch); await h.tick();
  }
  assert.equal(h.sent.filter(m => m.type === 'image').length, 2);
  assert.notEqual(h.sync.manifest.syncId, batch.syncId);
  assert.ok(h.sync.manifest.slides.every(s => s.contentHash === null));
  assert.equal(h.sync.confirm(...h.released[0]), true);
});

test('an unacknowledged active batch still times out instead of starting without previews', async () => {
  const h = harness(); h.sync.skipAware = false;
  h.sync.render = async id => {
    if (id !== 'a') throw unavailable();
    return { dataUrl: `data:image/webp;base64,${btoa(id)}`, width: 8, height: 5 };
  };
  await h.tick(); h.receive('previews.request', { hashes: [h.sync.manifest.slides[0].contentHash] });
  await h.tick(3); h.advance(30_001); await h.tick();
  assert.match(h.sync.error, /stopped acknowledging/);
  assert.equal(h.released.length, 0);
  h.sync.begin('retry-after-timeout'); await h.tick(3);
  assert.equal(h.sync.confirm(...h.released[0]), true);
});

test('catalog errors cannot masquerade as a renderer failure', async () => {
  const h = harness(); h.sync.catalog = async () => { throw unavailable(); };
  await h.tick(3);
  assert.equal(h.sync.rendererUnavailable, false);
  assert.match(h.sync.error, /SVG renderer unavailable/);
  assert.equal(h.released.length, 0);
});

test('unrelated preview failures cannot use the renderer fallback', async () => {
  for (const error of [new Error('SVG renderer unavailable'), new Error('Missing image bytes'),
    Object.assign(new Error('Hook timed out'), { code: 'HOOK_TIMEOUT' })]) {
    const h = harness(); h.sync.render = async () => { throw error; };
    await h.tick(3);
    assert.equal(h.sync.rendererUnavailable, false);
    assert.equal(h.sync.error, error.message);
    assert.equal(h.released.length, 0);
  }
});

test('fallback waits for notes and metadata backpressure, then rechecks saving and connection at confirmation', async () => {
  const h = harness(), sendNotes = h.connection.sendNotes, sendManifest = h.connection.sendPreviewMessage;
  h.connection.sendNotes = () => false;
  await h.tick(3); assert.equal(h.released.length, 0);
  h.connection.sendNotes = sendNotes;
  h.sync.begin('second'); h.connection.sendPreviewMessage = () => false;
  await h.tick(3); assert.equal(h.released.length, 0);
  h.connection.sendPreviewMessage = sendManifest;
  await h.tick(); const released = h.released.at(-1); assert.ok(released);
  h.connection.state.peerConnected = false;
  assert.equal(h.sync.confirm(...released), false);
  h.connection.state.peerConnected = true; h.snapshot(false);
  assert.equal(h.sync.confirm(...released), false);
  h.snapshot(); h.advance(1000); await h.tick(2);
  assert.equal(h.sync.confirm(...h.released.at(-1)), true);
});

test('a stale renderer failure cannot bypass a cancelled/replacement attempt', async () => {
  const h = harness(); let reject;
  h.sync.render = () => new Promise((resolve, fail) => { reject = fail; });
  const pending = h.sync.tick(); await new Promise(resolve => setImmediate(resolve));
  h.sync.cancel(); h.sync.begin('replacement'); reject(unavailable()); await pending;
  assert.equal(h.sync.rendererUnavailable, false);
  assert.equal(h.released.length, 0);
});

test('fallback resends notes after reconnect and rejects the old confirmation', async () => {
  const h = harness(); await h.tick(3); const released = h.released[0];
  h.sync.reconnect();
  assert.equal(h.sync.confirm(...released), false);
  h.advance(3000); await h.tick(3);
  assert.equal(h.sent.filter(m => m.type === 'notes.update').length, 2);
  assert.equal(h.sync.confirm(...h.released.at(-1)), true);
});
