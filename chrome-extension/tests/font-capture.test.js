import test from 'node:test';
import assert from 'node:assert/strict';
import vm from 'node:vm';
import { readFileSync } from 'node:fs';
const source = readFileSync(new URL('../scripts/font-capture.js', import.meta.url), 'utf8');
const id = 'bccda172-3af7-416f-8582-50d54105226a';
function harness() {
  const fonts = new Set(), replies = []; let listener;
  class Native {
    constructor(family, data, descriptors = {}) {
      if (data === 'invalid') throw new SyntaxError('Invalid font');
      Object.assign(this, { family, weight: '400', style: 'normal', stretch: 'normal', unicodeRange: 'U+0-10FFFF', status: 'loaded' }, descriptors);
    }
    load() { assert.ok(this instanceof Native); return Promise.resolve(this); }
  }
  const window = { FontFace: Native, addEventListener: (_, callback) => { listener = callback; }, postMessage: value => replies.push(value) };
  const document = { baseURI: 'https://docs.google.com/presentation/d/deck/edit', fonts };
  const context = vm.createContext({ window, document, FontFace: Native, location: { pathname: '/presentation/d/deck/edit', origin: 'https://docs.google.com' }, ArrayBuffer, Uint8Array });
  vm.runInContext(source, context);
  const send = (message, extra = {}) => {
    listener({ source: window, origin: 'https://docs.google.com', data: { type: 'presenter-pal:font-source', id, ...message }, ...extra });
    return replies.at(-1);
  };
  return { fonts, replies, Native, FontFace: window.FontFace, send };
}
test('native construction, subclassing, load and exceptions retain their original behavior', async () => {
  const h = harness(), font = new h.FontFace('docs-Pacifico', 'url("exact.woff2")'); h.fonts.add(font);
  assert.ok(font instanceof h.Native); assert.ok(font instanceof h.FontFace); assert.equal(await font.load(), font);
  class Derived extends h.FontFace {}
  assert.ok(new Derived('Other', 'url(other)') instanceof Derived);
  assert.throws(() => new h.FontFace('Bad', 'invalid'), SyntaxError);
  assert.equal(h.send({ operation: 'list', families: ['docs-pacifico'] }).faces.length, 1);
});
test('captures the exact CSS source and reads current font descriptors only after registration/loading', () => {
  const h = harness(), src = 'url("blob:https://docs.google.com/exact") format("woff2")';
  const font = new h.FontFace('docs-Pacifico', src, { weight: '700', style: 'italic', unicodeRange: 'U+0-FF', variationSettings: '"wght" 700' });
  assert.equal(h.send({ operation: 'list', families: ['docs-pacifico'] }).faces.length, 0);
  h.fonts.add(font); font.status = 'loading';
  assert.equal(h.send({ operation: 'list', families: ['docs-pacifico'] }).faces.length, 0);
  font.status = 'loaded'; font.ascentOverride = '90%';
  const face = h.send({ operation: 'list', families: ['docs-pacifico'] }).faces[0];
  assert.equal(face.weight, '700'); assert.equal(face.ascentOverride, '90%'); assert.equal(face.variationSettings, '"wght" 700');
  assert.equal(h.send({ operation: 'read', key: face.key, offset: 0 }).chunk, src);
});
test('copies only a binary view slice before Google can mutate or detach the original buffer', () => {
  const h = harness(), input = new Uint8Array([8, 1, 2, 3, 9]), view = new DataView(input.buffer, 1, 3);
  const font = new h.FontFace('Exact', view); h.fonts.add(font); input.fill(0);
  const face = h.send({ operation: 'list', families: ['exact'] }).faces[0];
  assert.equal(face.length, 3); assert.equal(face.kind, 'bytes');
  assert.deepEqual([...h.send({ operation: 'read', key: face.key, offset: 0 }).chunk], [1, 2, 3]);
  assert.match(h.send({ operation: 'read', key: face.key, offset: 3 }).error, /could not/);
});
test('chunks binary sources and ignores other frames, origins, arbitrary fetches and invalid IDs', () => {
  const h = harness(), data = new Uint8Array(200000); data[199999] = 12;
  const font = new h.FontFace('Exact', data); h.fonts.add(font);
  h.send({ operation: 'list', families: ['exact'] }, {source: {}}); h.send({operation: 'list', families: ['exact']}, {origin: 'https://evil.example'});
  h.send({ operation: 'list', families: ['exact'], id: 'invalid' }); h.send({operation: 'fetch', url: 'https://evil.example'});
  assert.equal(h.replies.length, 0);
  const face = h.send({operation: 'list', families: ['exact']}).faces[0];
  assert.equal(h.send({operation: 'read', key: face.key, offset: 0}).done, false);
  const last = h.send({operation: 'read', key: face.key, offset: 192 * 1024});
  assert.equal(last.done, true); assert.equal(last.chunk.at(-1), 12);
  h.fonts.delete(font); assert.match(h.send({operation: 'read', key: face.key, offset: 0}).error, /could not/);
});
test('bounds retained constructor records without interfering with fonts evicted from capture', async () => {
  const h = harness(), fonts = Array.from({length: 257}, (_, i) => new h.FontFace('Same', 'url(' + i + ')'));
  fonts.forEach(font => h.fonts.add(font));
  assert.equal(h.send({operation: 'list', families: ['same']}).faces.length, 256);
  assert.equal(await fonts[0].load(), fonts[0]);
});
