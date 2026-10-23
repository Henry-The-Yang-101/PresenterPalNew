import test from 'node:test';
import assert from 'node:assert/strict';
import vm from 'node:vm';
import { readFileSync } from 'node:fs';

const source = readFileSync(new URL('../scripts/filmstrip-hook.js', import.meta.url), 'utf8');
const id = 'a8e52adb-d637-48d4-b215-a8004e5d3296', type = 'presenter-pal:filmstrip-render';
function harness({ count = 12, throwDuringExpansion = false, ownMethod = false } = {}) {
  const replies = [], calls = [], nodes = new Set(); let listener, reply;
  const done = new Promise(resolve => { reply = resolve; });
  const pane = { isConnected: true, clientHeight: 100, scrollHeight: 2000,
    get scrollTop() { return 109; }, set scrollTop(_) { assert.fail('No scrolling permitted'); },
    get scrollLeft() { return 0; }, set scrollLeft(_) { assert.fail('No horizontal scrolling permitted'); },
    contains: node => nodes.has(node),
  };
  const size = { F: 100 }, view = { element: pane, D: false, size, R: () => 109, J: () => count };
  const proto = { getOffset() { return view; } }, owner = Object.create(proto);
  Object.assign(owner, { size, thumbnails: {}, Ba: () => pane, getHeight: () => 100,
    w8() {
      const current = this.getOffset(); calls.push(current);
      if (current === view) return;
      assert.equal(current.R(), 0); assert.equal(current.size.F, 2100);
      assert.equal(size.F, 100); assert.equal(pane.scrollTop, 109);
      if (throwDuringExpansion) throw new Error('Google render failed');
      for (let index = 0; index < count; index++) {
        const node = {}; nodes.add(node);
        this.thumbnails['slide' + index] = { J: false, lb: false, Ba: () => node,
          drawImage() { this.J = true; this.lb = true; }, oQa() { this.committed = true; } };
      }
    },
  });
  if (ownMethod) Object.defineProperty(owner, 'getOffset', { configurable: true, writable: true, value: proto.getOffset });
  pane.closure_lm_123 = { src: pane, listeners: { scroll: [{ src: pane, handler: owner }] } };
  const window = { addEventListener: (_, cb) => { listener = cb; }, postMessage: value => { replies.push(value); reply(value); } }; window.top = window;
  const location = { pathname: '/presentation/d/deck/edit', origin: 'https://docs.google.com' };
  vm.runInNewContext(source, { window, location, document: { querySelector: () => pane }, AbortController, setTimeout, clearTimeout, console: { info() {} } });
  const send = (data = {type, id}, extra = {}) => listener({ source: window, origin: location.origin, data, ...extra });
  return { pane, owner, view, calls, replies, done, send };
}
test('forces every thumbnail through Google without scroll, layout-size or persistent method changes', async () => {
  const h = harness(); h.send(); const result = await h.done;
  assert.equal(result.count, 12); assert.equal(result.error, undefined);
  assert.equal(h.calls.length, 2); assert.equal(h.calls[1], h.view);
  assert.equal(Object.hasOwn(h.owner, 'getOffset'), false);
  assert.ok(Object.values(h.owner.thumbnails).every(thumb => thumb.J && thumb.lb && thumb.committed));
});
test('restores the exact own method descriptor when Google throws during range expansion', async () => {
  const h = harness({ throwDuringExpansion: true, ownMethod: true }), saved = Object.getOwnPropertyDescriptor(h.owner, 'getOffset');
  h.send(); assert.match((await h.done).error, /Google render failed/);
  assert.deepEqual(Object.getOwnPropertyDescriptor(h.owner, 'getOffset'), saved); assert.equal(h.calls.at(-1), h.view);
});
test('unrecognized internals fail closed without invoking a controller or modifying the page', async () => {
  const h = harness(); h.pane.closure_lm_123.src = {};
  h.send(); assert.match((await h.done).error, /no recognized/); assert.equal(h.calls.length, 0);
});
test('unsupported deck counts fail before patching and cross-frame/origin/invalid messages are ignored', async () => {
  const h = harness({count: 501});
  h.send(undefined, {source: {}}); h.send(undefined, {origin: 'https://evil.example'}); h.send({type, id: 'arbitrary'});
  assert.equal(h.calls.length, 0); assert.equal(h.replies.length, 0);
  h.send(); assert.match((await h.done).error, /Unsupported filmstrip size/); assert.equal(h.calls.length, 0);
});
test('cancellation stops drawing at a batch boundary after the viewport method is already restored', async () => {
  const h = harness({count: 40}); h.send(); h.send({type: type + ':cancel', id});
  assert.match((await h.done).error, /abort/i);
  assert.equal(Object.hasOwn(h.owner, 'getOffset'), false);
  assert.ok(Object.values(h.owner.thumbnails).filter(thumb => thumb.J).length < 40);
});
test('completion waits for Google rather than treating draw-started or an SVG background as ready', async () => {
  const h = harness({count: 1}), original = h.owner.w8;
  h.owner.w8 = function() { original.call(this); for (const thumb of Object.values(this.thumbnails)) thumb.drawImage = function() { this.J = true; setTimeout(() => { this.lb = true; }, 10); }; };
  h.send(); assert.equal(h.replies.length, 0); assert.equal(Object.hasOwn(h.owner, 'getOffset'), false);
  assert.equal((await h.done).count, 1); assert.equal(h.owner.thumbnails.slide0.committed, true);
});
