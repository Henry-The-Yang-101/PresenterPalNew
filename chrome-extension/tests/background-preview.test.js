import test from 'node:test';
import assert from 'node:assert/strict';
import vm from 'node:vm';
import { readFileSync } from 'node:fs';

const source = readFileSync(new URL('../scripts/background.js', import.meta.url), 'utf8');
function harness() {
  const listeners = [], sent = [], queued = [];
  let receive, disconnected, deck, connection, ticks = 0;
  const port = {
    name: 'presenter-pal-player',
    sender: { tab: { id: 1 }, url: 'https://docs.google.com/presentation/d/deck/edit' },
    onMessage: { addListener: callback => { receive = callback; } },
    onDisconnect: { addListener: callback => { disconnected = callback; } }, postMessage: message => sent.push(message),
    disconnect: () => assert.fail('The Slides editor port must be accepted'),
  };
  const context = vm.createContext({
    URL, crypto, AbortController, clearTimeout, setInterval() {},
    setTimeout: (callback, delay) => {
      if (delay !== 0) return setTimeout(callback, delay);
      queued.push(callback); return 0;
    },
    chrome: {
      runtime: { onConnect: { addListener: callback => listeners.push(callback) } },
      tabs: { onRemoved: { addListener() {} } },
      storage: { session: { setAccessLevel: async () => {}, get: async () => ({}) } },
    },
    GoogleExports: class {}, SvgAssets: class {}, PresentationCoordinator: class { disconnect() {} },
    PresenterSlides: { idPattern: /^[\w-]+$/ },
    PresenterConnection: class { constructor() { connection = this; } restore() {} },
    DeckSync: class {
      constructor(options) { Object.assign(this, options); this.order = ['slide']; deck = this; }
      snapshot() {}
      tick() { ticks++; }
    },
  });
  // Keep the worker's real listeners and validation; stub network/Chrome services.
  vm.runInContext(source.replace(/^import .*;\n/gm, ''), context);
  listeners.forEach(listener => listener(port));
  receive({ type: 'editor.snapshot', slides: [{ slideId: 'slide', signature: 'a'.repeat(64) }] });
  return {
    async render() {
      await new Promise(resolve => setImmediate(resolve));
      const pending = deck.render('slide');
      return { pending, request: sent.at(-1) };
    },
    reply: message => receive(message), sent, queued,
    wake: () => deck.wake(), disconnect: () => disconnected(), ticks: () => ticks,
    connection: () => connection,
  };
}

test('the worker preserves only the explicit renderer-unavailable code on preview failures', async () => {
  for (const code of ['SVG_RENDERER_UNAVAILABLE', 'HOOK_TIMEOUT', undefined]) {
    const h = harness(), { pending, request } = await h.render();
    h.reply({ type: 'preview', requestId: request.requestId, error: 'Renderer failed', code });
    await assert.rejects(pending, error => error.message === 'Renderer failed' &&
      error.code === (code === 'SVG_RENDERER_UNAVAILABLE' ? code : undefined));
  }
});

test('the worker accepts high-resolution renderer replies for every supported aspect ratio', async () => {
  const h = harness();
  for (const [width, height] of [[1600, 900], [1600, 1200], [1600, 1000], [1600, 1600], [900, 1600], [800, 450]]) {
    const { pending, request } = await h.render();
    assert.deepEqual(Array.from(request.slideIds), ['slide']);
    h.reply({ type: 'preview', requestId: request.requestId, slideId: 'slide',
      dataUrl: 'data:image/webp;base64,AQID', width, height });
    const result = await pending;
    assert.equal(result.width, width); assert.equal(result.height, height);
  }
});

test('the worker still rejects out-of-bounds or malformed previews and cancels their jobs', async () => {
  const h = harness();
  for (const patch of [{ width: 1601 }, { height: 1601 }, { width: 0 }, { height: -1 },
    { width: 900.5 }, { dataUrl: 'data:image/png;base64,AQID' }, { dataUrl: 'x'.repeat(700001) }]) {
    const { pending, request } = await h.render();
    h.reply({ type: 'preview', requestId: request.requestId, slideId: 'slide',
      dataUrl: 'data:image/webp;base64,AQID', width: 1600, height: 900, ...patch });
    await assert.rejects(pending, /invalid phone preview/);
    assert.equal(h.sent.at(-1).type, 'preview.cancel');
  }
});

test('the worker coalesces immediate wakeups and ignores a disconnected deck', async () => {
  const h = harness(), { pending, request } = await h.render();
  h.reply({ type: 'preview', requestId: request.requestId, slideId: 'slide',
    dataUrl: 'data:image/webp;base64,AQID', width: 1600, height: 900 });
  await pending;
  h.wake(); h.wake(); h.wake();
  assert.equal(h.queued.length, 1);
  h.queued.shift()(); assert.equal(h.ticks(), 1);
  h.wake(); h.disconnect(); h.queued.shift()();
  assert.equal(h.ticks(), 1);
});

test('startup completion scans only the current editor while a pairing session exists', async () => {
  const h = harness(), { pending, request } = await h.render();
  h.reply({ type: 'preview', requestId: request.requestId, slideId: 'slide',
    dataUrl: 'data:image/webp;base64,AQID', width: 1600, height: 900 }); await pending;
  const scans = () => h.sent.filter(m => m.type === 'editor.scan').length;
  h.reply({ type: 'preview.warmed' }); assert.equal(scans(), 0);
  h.connection().session = {};
  h.reply({ type: 'preview.warmed' }); assert.equal(scans(), 1);
  h.disconnect(); h.reply({ type: 'preview.warmed' }); assert.equal(scans(), 1);
});
