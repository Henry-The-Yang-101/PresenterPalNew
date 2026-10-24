import test from 'node:test';
import assert from 'node:assert/strict';
import vm from 'node:vm';
import { readFileSync } from 'node:fs';
import { DOMParser, XMLSerializer } from '@xmldom/xmldom';
import { imageBytes, previewPacket, MAX_IMAGE_BYTES, MAX_MESSAGE_BYTES } from '../scripts/preview-wire.js';
const scripts = ['svg-renderer', 'preview-codec'].map(script => readFileSync(new URL(`../scripts/${script}.js`, import.meta.url), 'utf8'));
function harness() {
  const qualities = [];
  const makeCanvas = () => ({ getContext: () => ({ drawImage() {} }), toBlob: (done, type, quality) => {
    qualities.push(quality); done(new Blob([new Uint8Array(quality > .85 ? MAX_IMAGE_BYTES + 1 : MAX_IMAGE_BYTES - 16)], { type }));
  } });
  const context = vm.createContext({ DOMParser, XMLSerializer, TextEncoder, TextDecoder, Blob, URL, btoa,
    setTimeout, clearTimeout, Image: class { set src(value) { queueMicrotask(() => this.onload()); } } });
  for (const script of scripts) vm.runInContext(script, context);
  return { renderer: context.PresenterSvgRenderer, qualities, makeCanvas };
}
test('a self-contained source above 8 MiB still reaches the unchanged WebP quality ladder and fits the wire', async () => {
  const h = harness();
  const svg = '<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 800 450"><!--' + ('x'.repeat(16 * 1024) + '--><!--').repeat(512) + '--><rect width="800" height="450" fill="red"/></svg>';
  const root = h.renderer.parse(svg), result = await h.renderer.rasterize(root, h.makeCanvas);
  assert.equal(result.width, 1600); assert.equal(result.height, 900); assert.deepEqual(h.qualities, [1, .95, .9, .85]);
  const bytes = imageBytes(result.dataUrl); assert.ok(bytes.length <= MAX_IMAGE_BYTES);
  assert.ok(previewPacket({ deckId: 'deck', syncId: 'sync' }, 'a'.repeat(64), bytes).length <= MAX_MESSAGE_BYTES);
});
test('slide aspect ratios use the higher resolution within the existing phone bounds', async () => {
  const h = harness();
  for (const [viewBox, width, height] of [
    ['16 9', 1600, 900], ['4 3', 1600, 1200], ['16 10', 1600, 1000],
    ['1 1', 1600, 1600], ['9 16', 900, 1600], ['5 1', 1600, 320], ['1 5', 320, 1600],
  ]) {
    const root = h.renderer.parse(`<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 ${viewBox}"/>`);
    const result = await h.renderer.rasterize(root, h.makeCanvas);
    assert.equal(result.width, width, viewBox); assert.equal(result.height, height, viewBox);
  }
  await assert.rejects(h.renderer.rasterize(h.renderer.parse('<svg xmlns="http://www.w3.org/2000/svg"/>'), h.makeCanvas), /dimensions/);
});
