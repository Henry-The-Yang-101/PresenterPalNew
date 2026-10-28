import test from 'node:test';
import assert from 'node:assert/strict';
import vm from 'node:vm';
import { readFileSync } from 'node:fs';
import { DeckSync } from '../scripts/deck-sync.js';
import { notesPayload, MAX_NOTES_CHARACTERS, MAX_NOTES_MESSAGE_BYTES } from '../scripts/notes-wire.js';

class FakeNode {
  constructor(name, attrs = {}, children = [], text = '') {
    Object.assign(this, { nodeName: name.toUpperCase(), nodeType: name === '#text' ? 3 : 1, attrs, childNodes: children, text });
    for (const child of children) child.parentElement = this;
  }
  get textContent() { return this.nodeType === 3 ? this.text : this.childNodes.map(c => c.textContent).join(''); }
  getAttribute(key) { return this.attrs[key] ?? null; }
  matches(selector) {
    return selector.split(',').some(part => {
      const [tag, cls] = part.trim().split('.');
      return (!tag || this.nodeName === tag.toUpperCase()) && (!cls || (this.attrs.class ?? '').split(' ').includes(cls));
    });
  }
  elements() { return this.childNodes.filter(c => c.nodeType === 1); }
  descendants() { return this.elements().flatMap(c => [c, ...c.descendants()]); }
  querySelectorAll(selector) {
    if (selector === '.slide > .slide-content') return this.descendants().filter(n => n.matches('.slide-content') && n.parentElement.matches('.slide'));
    if (selector.startsWith(':scope > ')) return this.elements().filter(n => n.matches(selector.slice(9)));
    return this.descendants().filter(n => n.matches(selector));
  }
  querySelector(selector) { return this.querySelectorAll(selector)[0] ?? null; }
  closest(selector) { for (let n = this; n; n = n.parentElement) if (n.matches?.(selector)) return n; return null; }
}
const el = (tag, attrs, ...children) => new FakeNode(tag, attrs, children);
const text = value => new FakeNode('#text', {}, [], value);
const slide = (id, ...notes) => el('div', { class: 'slide' },
  el('section', { class: 'slide-content', style: `background-image: url(https://docs.google.com/x?pageid=${id}&rev=7)` }),
  ...notes);

test('editor catalog reads speaker notes beside each saved slide', () => {
  const html = el('body', {},
    slide('s1', el('aside', { class: 'slide-notes' },
      el('p', {}, text('Line one'), el('br'), text('Line two')),
      el('ul', {}, el('li', {}, el('p', {}, text('Bullet')))))),
    slide('s2'),
    slide('s3', el('aside', { class: 'slide-notes' }, el('p', {}, text('  ')))));
  const sent = [];
  const context = vm.createContext({ URL, crypto, TextEncoder, setInterval: () => 1, clearInterval() {},
    location: { pathname: '/presentation/d/deck/edit' },
    document: { querySelector: () => null, querySelectorAll: () => [] },
    window: { addEventListener() {}, removeEventListener() {} },
    DOMParser: class { parseFromString() { return html; } } });
  vm.runInContext(readFileSync(new URL('../scripts/slides-adapter.js', import.meta.url), 'utf8'), context);
  vm.runInContext(readFileSync(new URL('../scripts/editor.js', import.meta.url), 'utf8'), context);
  const editor = context.PresenterEditor.create(m => sent.push(m));
  editor.handle({ type: 'editor.catalog', requestId: 'r', html: '' });
  assert.deepEqual(Array.from(sent[0].slides), ['s1', 's2', 's3']);
  assert.deepEqual(Array.from(sent[0].notes), ['Line one\nLine two\n• Bullet', '', '']);
  editor.stop();
});

test('oversized notes shrink every slide evenly instead of dropping slides', () => {
  assert.deepEqual(notesPayload('deck', ['a', 'b'], ['Hi', undefined]), { deckId: 'deck', notes: [{ slideId: 'a', text: 'Hi' }, { slideId: 'b', text: '' }] });
  const ids = Array.from({ length: 500 }, (_, i) => `slide-${i}`);
  const payload = notesPayload('deck', ids, ids.map(() => 'x'.repeat(20_000)));
  assert.equal(payload.notes.length, 500);
  assert.ok(payload.notes.every(n => n.text.length <= MAX_NOTES_CHARACTERS && n.text.endsWith('…')));
  assert.ok(new TextEncoder().encode(JSON.stringify({ v: 1, type: 'notes.update', payload })).length <= MAX_NOTES_MESSAGE_BYTES);
});

test('truncation never splits an emoji', () => {
  const text = 'x'.repeat(MAX_NOTES_CHARACTERS - 2) + '😀' + 'tail';
  const clipped = notesPayload('deck', ['a'], [text]).notes[0].text;
  assert.equal(clipped, 'x'.repeat(MAX_NOTES_CHARACTERS - 2) + '…');
  assert.ok(!/[\ud800-\udbff](?![\udc00-\udfff])/.test(clipped));
});

test('notes are sent after a saved catalog refresh, deduplicated, and resent after reconnect', async () => {
  let now = 0, accept = true, notes = ['Hello', ''];
  const sent = [];
  const connection = { state: { peerConnected: true }, capabilities: ['previews.ws.v1'], canPresent: () => true,
    sendPreviewMessage: () => true, sendPreviewBytes: () => true,
    sendNotes: payload => accept && (sent.push(payload), true) };
  const sync = new DeckSync({ connection, now: () => now, catalog: async () => ({ slides: ['a', 'b'], revision: '1', notes }),
    render: async () => ({ dataUrl: `data:image/webp;base64,${btoa('image')}`, width: 8, height: 5 }) });
  sync.deckId = 'deck';
  sync.snapshot({ slides: [{ slideId: 'a', signature: 'a' }, { slideId: 'b', signature: 'b' }], saved: true, catalogUrl: 'https://docs.google.com/catalog' });
  now += 3000; await sync.tick();
  assert.deepEqual(sent, [{ deckId: 'deck', notes: [{ slideId: 'a', text: 'Hello' }, { slideId: 'b', text: '' }] }]);

  sync.reconnect(); now += 3000; await sync.tick(); await sync.tick();
  assert.equal(sent.length, 2); // Resent once after reconnect, not again for the identical catalog.

  accept = false; notes = ['Edited', '']; sync.reconnect(); now += 3000; await sync.tick();
  assert.equal(sent.length, 2);
  accept = true; await sync.tick();
  assert.equal(sent.at(-1).notes[0].text, 'Edited');
});

test('a notes-only save refreshes notes without invalidating previews', async () => {
  let now = 0, notes = ['Hello'], revision = '1';
  const sent = [], renders = [], manifests = [], binary = [];
  const connection = { state: { peerConnected: true }, capabilities: ['previews.ws.v1'], canPresent: () => true,
    sendPreviewMessage: (type, payload) => (manifests.push(payload), true),
    sendPreviewBytes: bytes => (binary.push(bytes), true), sendNotes: payload => (sent.push(payload), true) };
  const sync = new DeckSync({ connection, now: () => now, catalog: async () => ({ slides: ['a'], revision, notes }),
    render: async id => (renders.push(id), { dataUrl: `data:image/webp;base64,${btoa('image')}`, width: 8, height: 5 }) });
  sync.deckId = 'deck';
  const snapshot = (saves, saved = true) => sync.snapshot({ slides: [{ slideId: 'a', signature: 'a' }], saved, saves, catalogUrl: 'https://docs.google.com/catalog' });
  snapshot(0); now += 3000; await sync.tick(); await sync.tick(); await sync.tick();
  const manifest = sync.manifest, rendered = renders.length;
  assert.ok(manifest);
  sync.receive({ type: 'previews.ready', payload: { syncId: manifest.syncId, manifestHash: manifest.manifestHash } });
  const generation = sync.generation, published = manifests.length;

  // A save lasting longer than the 500 ms editor poll used to invalidate the deck.
  snapshot(0, false); now += 1500; await sync.tick();
  assert.equal(sync.manifest, manifest);
  assert.equal(sync.generation, generation);
  assert.equal(sync.ready, true);
  notes = ['Edited']; revision = '2';
  snapshot(1); now += 1000; await sync.tick(); await sync.tick();
  assert.equal(sent.at(-1).notes[0].text, 'Edited');
  assert.equal(sync.manifest, manifest);
  assert.equal(renders.length, rendered);
  assert.equal(manifests.length, published);
  assert.equal(binary.length, 0);

  // Present verifies the new Google revision but reuses the same image hashes.
  const released = [];
  sync.release = (...args) => released.push(args);
  sync.begin('present-after-notes');
  await sync.tick(); await sync.tick();
  assert.equal(renders.length, rendered);
  assert.equal(sync.manifest.manifestHash, manifest.manifestHash);
  assert.notEqual(sync.manifest.syncId, manifest.syncId);
  assert.equal(released.length, 0);
  sync.receive({ type: 'previews.ready', payload: { syncId: sync.manifest.syncId, manifestHash: sync.manifest.manifestHash } });
  assert.equal(sync.confirm(...released[0]), true);

  sync.error = 'Preview preparation failed.';
  notes = ['Edited again'];
  snapshot(2); now += 1000; await sync.tick();
  assert.equal(sent.at(-1).notes[0].text, 'Edited again');
});

test('the editor counts a save even when "Saving…" clears between polls', async () => {
  const sent = [], observers = [];
  const badge = { label: 'Saved to Drive', getAttribute() { return this.label; } };
  const context = vm.createContext({ crypto, TextEncoder, setTimeout, setInterval: () => 1, clearInterval() {},
    location: { pathname: '/presentation/d/deck/edit' }, window: { addEventListener() {}, removeEventListener() {} },
    document: { querySelector: selector => selector === '#docs-save-indicator-badge' ? badge
      : selector === '#punch-html-viewer-link' ? { href: 'https://docs.google.com/catalog' } : {}, querySelectorAll: () => [] },
    MutationObserver: class {
      constructor(callback) { this.callback = callback; observers.push(this); }
      observe(target, options) { this.target = target; this.options = options; }
      disconnect() { this.target = null; }
    } });
  vm.runInContext(readFileSync(new URL('../scripts/editor.js', import.meta.url), 'utf8'), context);
  const editor = context.PresenterEditor.create(m => sent.push(m));
  await editor.scan();
  assert.equal(observers[0].target, badge);
  assert.equal(sent.at(-1).saves, 0);

  // Both mutations land before the next poll; the badge already reads "Saved" again.
  observers[0].callback([{ oldValue: 'Saved to Drive' }, { oldValue: 'Saving…' }]);
  await new Promise(resolve => setTimeout(resolve, 0));
  assert.equal(sent.at(-1).saves, 1);
  assert.equal(sent.at(-1).saved, true);

  badge.label = 'Saving…'; observers[0].callback([{ oldValue: 'Saved to Drive' }]);
  await new Promise(resolve => setTimeout(resolve, 0));
  assert.equal(sent.at(-1).saves, 1); // Still saving.
  badge.label = 'Saved to Drive'; observers[0].callback([{ oldValue: 'Saving…' }]);
  await new Promise(resolve => setTimeout(resolve, 0));
  assert.equal(sent.at(-1).saves, 2);
  editor.stop();
  assert.equal(observers[0].target, null);
});
