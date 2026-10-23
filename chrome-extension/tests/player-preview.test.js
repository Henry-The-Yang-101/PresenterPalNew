import test from 'node:test';
import assert from 'node:assert/strict';
import vm from 'node:vm';
import { readFileSync } from 'node:fs';
import { webcrypto } from 'node:crypto';
import { imageBytes, previewPacket, MAX_IMAGE_BYTES, MAX_MESSAGE_BYTES } from '../scripts/preview-wire.js';

function harness(search = '') {
  let receive, complete;
  const qualities = [], canvases = [];
  const window = { addEventListener() {} }; window.top = window;
  const port = {
    onMessage: { addListener: listener => { receive = listener; } },
    onDisconnect: { addListener() {} },
    postMessage: message => complete(message),
  };
  const context = vm.createContext({
    window, location: { pathname: '/presentation/d/deck/edit', search },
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
    Image: class {
      naturalWidth = 800; naturalHeight = 450;
      set src(value) { queueMicrotask(() => this.onload()); }
    },
    crypto: webcrypto, TextEncoder, Blob, URL, URLSearchParams, btoa,
    setTimeout, clearTimeout, setInterval: () => 1, clearInterval() {},
    console: { warn() {} },
  });
  for (const script of ['preview-codec', 'player']) {
    vm.runInContext(readFileSync(new URL(`../scripts/${script}.js`, import.meta.url), 'utf8'), context);
  }
  return { qualities, canvases, connected: () => !!receive, request: raster => new Promise(resolve => {
    complete = resolve;
    receive({ type: 'preview.request', slideId: 'slide', requestId: 'request', raster });
  }) };
}

test('captured pixels use the existing WebP quality steps and fit the unchanged phone frame', async () => {
  const h = harness();
  const result = await h.request('data:image/png;base64,aGVsbG8=');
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

test('non-screenshot input is rejected before encoding', async () => {
  const h = harness();
  const result = await h.request('https://docs.google.com/image.png');
  assert.match(result.error, /reading screenshot.*Invalid slide screenshot/);
  assert.deepEqual(h.qualities, []);
});

test('capture viewers never connect to pairing or presentation observers', () => {
  assert.equal(harness('?presenterPalCapture=1').connected(), false);
});
