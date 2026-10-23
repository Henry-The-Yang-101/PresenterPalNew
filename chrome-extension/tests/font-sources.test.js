import test from 'node:test';
import assert from 'node:assert/strict';
import vm from 'node:vm';
import { readFileSync } from 'node:fs';
function harness() {
  const context = vm.createContext({ URL, Uint8Array, crypto, setTimeout, clearTimeout, DOMException, PresenterSvgRenderer: {
    dataUrl: bytes => 'data:application/octet-stream;base64,' + Buffer.from(bytes).toString('base64'),
  } });
  vm.runInContext(readFileSync(new URL('../scripts/font-sources.js', import.meta.url), 'utf8'), context);
  return context.PresenterFontSources.Sources;
}
const Sources = harness(), signal = () => new AbortController().signal;
const metadata = {key: '1', kind: 'bytes', length: 4, family: 'docs-Pacifico', weight: '400', style: 'normal', base: 'https://docs.google.com/presentation/d/deck/edit'};
test('assembles exact binary sources into embeddable data URLs and reuses the bounded cache', async () => {
  const sources = new Sources(); let reads = 0;
  sources.request = async message => message.operation === 'list' ? {faces: [{...metadata}]} : (reads++, {chunk: new Uint8Array([1,2,3,4]), done: true});
  const first = await sources.faces(['docs-pacifico'], signal()), second = await sources.faces(['docs-pacifico'], signal());
  assert.equal(first[0].src, 'url("data:application/octet-stream;base64,AQIDBA==")'); assert.equal(second[0].src, first[0].src); assert.equal(reads, 1);
  sources.clear(); assert.equal(sources.cache.size, 0); assert.equal(sources.bytes, 0);
});
test('preserves the actual CSS URL and base instead of looking up a replacement by font name', async () => {
  const sources = new Sources(), src = 'url("https://fonts.gstatic.com/exact-version.woff2")';
  sources.request = async message => message.operation === 'list' ? {faces: [{...metadata, kind: 'css', length: src.length, unicodeRange: 'U+0-FF'}]} : {chunk: src, done: true};
  const [face] = await sources.faces(['docs-pacifico'], signal()); assert.equal(face.src, src); assert.equal(face.range, 'U+0-FF'); assert.equal(face.base, metadata.base);
});
test('rejects malformed metadata, injected descriptors, oversized or truncated font chunks', async () => {
  for (const patch of [{length: 40 * 1024 * 1024}, {family: 'Other'}, {weight: '400;} @import url(evil);'}, {key: 'other'}]) {
    const sources = new Sources(); sources.request = async () => ({faces: [{...metadata, ...patch}]});
    await assert.rejects(sources.faces(['docs-pacifico'], signal()), /metadata/);
  }
  for (const response of [{chunk: new Uint8Array(5), done: true}, {chunk: new Uint8Array(0), done: true}, {chunk: new Uint8Array(2), done: true}, {chunk: 'bad', done: true}]) {
    const sources = new Sources(); sources.request = async message => message.operation === 'list' ? {faces: [metadata]} : response;
    await assert.rejects(sources.faces(['docs-pacifico'], signal()), /chunk|length/);
  }
});
test('message bridge ignores spoofed/stale replies and cleans up on cancellation', async () => {
  const listeners = new Set(), sent = [], origin = 'https://docs.google.com';
  const view = {addEventListener: (_, cb) => listeners.add(cb), removeEventListener: (_, cb) => listeners.delete(cb), postMessage: message => sent.push(message)};
  const sources = new Sources({URL: origin + '/presentation/d/deck/edit', defaultView: view}), controller = new AbortController();
  const pending = sources.request({operation: 'list', families: ['docs-pacifico']}, controller.signal), id = sent[0].id;
  for (const extra of [{source: {}}, {origin: 'https://evil.example'}, {data: {id: 'old'}}]) for (const cb of listeners) cb({source: view, origin, data: {type: 'presenter-pal:font-source:result', id, faces: []}, ...extra});
  assert.equal(listeners.size, 1); controller.abort(); await assert.rejects(pending, error => error.name === 'AbortError'); assert.equal(listeners.size, 0);
});
