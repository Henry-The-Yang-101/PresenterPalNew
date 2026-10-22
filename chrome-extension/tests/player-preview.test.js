import test from 'node:test';
import assert from 'node:assert/strict';
import vm from 'node:vm';
import { readFileSync } from 'node:fs';
import { webcrypto } from 'node:crypto';
import { DOMParser, XMLSerializer } from '@xmldom/xmldom';
import { imageBytes, previewPacket, MAX_IMAGE_BYTES, MAX_MESSAGE_BYTES } from '../scripts/preview-wire.js';

function harness() {
  let receive, complete;
  const qualities = [], canvases = [];
  const window = { addEventListener() {} }; window.top = window;
  const port = {
    onMessage: { addListener: listener => { receive = listener; } },
    onDisconnect: { addListener() {} },
    postMessage: message => complete(message),
  };
  const context = vm.createContext({
    window, location: { pathname: '/presentation/d/deck/edit' },
    chrome: { runtime: { connect: () => port } },
    PresenterSlides: { idPattern: /^slide$/ },
    PresenterSlidesObserver: { create: () => ({ sample() {}, stop() {} }) },
    document: { createElement: () => {
      const canvas = {
        getContext: () => ({ drawImage() {} }),
        toBlob: (done, type, quality) => {
          qualities.push(quality);
          done(new Blob([new Uint8Array(quality > 0.85 ? MAX_IMAGE_BYTES + 1 : MAX_IMAGE_BYTES - 16)], { type }));
        },
      };
      canvases.push(canvas); return canvas;
    } },
    // Native image decoding and canvas rendering are covered separately in Chrome.
    Image: class { set src(value) { queueMicrotask(() => this.onload()); } },
    crypto: webcrypto, TextEncoder, Blob, URL,
    DOMParser: class extends DOMParser {
      constructor() { super({ onError: () => { throw new Error('Invalid XML'); } }); }
    }, XMLSerializer, btoa,
    setTimeout, clearTimeout, setInterval: () => 1, clearInterval() {},
    console: { warn() {} },
  });
  for (const script of ['preview-svg', 'preview-codec', 'player']) {
    vm.runInContext(readFileSync(new URL(`../scripts/${script}.js`, import.meta.url), 'utf8'), context);
  }
  return { qualities, canvases, request: svg => new Promise(resolve => {
    complete = resolve;
    receive({ type: 'preview.request', slideId: 'slide', requestId: 'request', svg });
  }) };
}

test('a source above 8 MiB reaches WebP quality reduction and fits the phone frame', async () => {
  const h = harness();
  const svg = '<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 800 450"><!--' +
    ('x'.repeat(16 * 1024) + '--><!--').repeat(512) + '--><rect width="800" height="450" fill="red"/></svg>';
  const result = await h.request(svg);
  assert.equal(result.error, undefined);
  assert.equal(result.slideId, 'slide');
  assert.equal(result.requestId, 'request');
  assert.equal(result.width, 800); assert.equal(result.height, 450);
  assert.deepEqual(h.qualities, [1, 0.95, 0.9, 0.85]);
  const bytes = imageBytes(result.dataUrl);
  assert.ok(bytes.length <= MAX_IMAGE_BYTES);
  const packet = previewPacket({ deckId: 'deck', syncId: 'sync' }, 'a'.repeat(64), bytes);
  assert.ok(packet.length <= MAX_MESSAGE_BYTES);
});

test('large sources still undergo SVG validation before encoding', async () => {
  const h = harness();
  const result = await h.request('<svg xmlns="http://www.w3.org/2000/svg"><!--' +
    ('x'.repeat(16 * 1024) + '--><!--').repeat(512) + '--><script>bad()</script></svg>');
  assert.match(result.error, /validating SVG.*unsupported script element/);
  assert.deepEqual(h.qualities, []);
});
