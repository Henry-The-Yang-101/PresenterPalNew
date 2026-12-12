import test from 'node:test';
import assert from 'node:assert/strict';
import vm from 'node:vm';
import { readFileSync } from 'node:fs';

const source = readFileSync(new URL('../scripts/filmstrip-hook.js', import.meta.url), 'utf8');
const type = 'presenter-pal:filmstrip-render', id = 'a8e52adb-d637-48d4-b215-a8004e5d3296';
class Element {}
class DocumentFragment { nodeType = 11; childNodes = [{}]; }
class SVGElement extends Element {}

function harness({ count = 4, complete = false, delay = 10, commitDelay = 0, neverComplete = false,
  neverCommit = false, ownMethod = false, offsetField = false, noGeometry = false, onScroll = () => {},
  completionField = 'finished', bufferField = 'buffer', containerField = 'container', commitMethod,
  managerField = 'subscriptions', emitterField = 'eventOutput', rendererField = 'renderer', domField = 'dom' } = {}) {
  const calls = [], diagnostics = [], nodes = new Set(), registrations = new WeakMap(); let receive, resolve;
  const done = new Promise(r => { resolve = r; });
  const location = { pathname: '/presentation/d/test/edit', origin: 'https://docs.google.com', hash: '#slide=id.s0' };
  const pane = Object.assign(new Element(), { isConnected: true, clientHeight: 100, scrollHeight: 2000,
    contains: node => nodes.has(node) });
  Object.defineProperties(pane, {
    scrollTop: { get: () => 109, set: () => assert.fail('Do not scroll') },
    scrollLeft: { get: () => 0, set: () => assert.fail('Do not scroll') },
  });
  const size = { F: 100 }, view = { element: pane, size, R: () => 109, J: () => count };
  const owner = Object.assign(Object.create(offsetField ? {} : { getOffset() { return view; } }), {
    size, thumbnails: {}, dom: pane, getHeight: () => 100,
    // Neither these names nor their implementations should be consulted.
    changedUpdater() { assert.fail('Do not call private updater'); },
  });
  if (offsetField) owner.offset = view;
  const viewport = () => offsetField ? owner.offset : owner.getOffset();
  if (ownMethod) Object.defineProperty(owner, 'getOffset', { value: () => view, configurable: true, writable: true });
  function thumb(index, ready = false) {
    const source = { dispatchEvent() {} }, emitter = { dispatchEvent() {} };
    const node = Object.assign(new Element(), { ownerDocument: {}, getAttribute: () => 's' + index });
    nodes.add(node);
    const t = { [domField]: node, [completionField]: ready, [emitterField]: emitter, [rendererField]: { completion: source },
      [managerField]: { entries: {} }, [bufferField]: ready ? null : Object.assign(new DocumentFragment(), { ownerDocument: node.ownerDocument }), attached: ready,
      drawImage() {
        this.draws = (this.draws ?? 0) + 1;
        this.register();
        if (!neverComplete) setTimeout(() => {
          registration.callback({});
          if (!neverCommit && !commitMethod) setTimeout(() => { this[bufferField] = null; this.attached = true; }, commitDelay);
        }, delay);
      },
      changedCommit() { assert.fail('Let Google call its own commit helper'); },
    };
    // Same completion callback as the observed build, with all field names changed.
    const registration = { eventSource: source, callback: vm.runInNewContext(
      `(function(e){thumbnail.${completionField}=!0;thumbnail.${emitterField}.dispatchEvent(e)})`, { thumbnail: t }) };
    registrations.set(t, registration);
    t.register = () => { t[managerField].entries.renderDone = registration; };
    if (commitMethod) {
      t[containerField] = Object.assign(new SVGElement(), { nodeType: 1, localName: 'g', ownerDocument: node.ownerDocument, firstChild: {},
        getAttribute: () => null, insertBefore(buffer, first) {
          assert.equal(t[completionField], true, 'Never attach an unfinished SVG');
          assert.equal(buffer, t[bufferField]); assert.equal(first, this.firstChild);
          t.attached = true; t.commits = (t.commits ?? 0) + 1;
        } });
      node.contains = value => value === t[containerField];
      t[commitMethod] = vm.runInNewContext(`(function(){this.${bufferField}&&(this.${containerField}.insertBefore(this.${bufferField},this.${containerField}.firstChild),this.${bufferField}=null)})`);
    } else t.drained = vm.runInNewContext(`(function(){return this.${bufferField}===null})`);
    if (ready || index === 0) t.register();
    const background = { localName: 'path', getBBox: () => ({ x: 0, y: 0, width: 1600, height: 900 }) };
    node.querySelectorAll = () => t.attached && !noGeometry ? [{ id: `filmstrip-slide-${index}-s${index}`, firstElementChild: background }] : [];
    return t;
  }
  owner.thumbnails.s0 = thumb(0, true);
  if (complete) for (let i = 1; i < count; i++) owner.thumbnails['s' + i] = thumb(i, true);
  const entry = { src: pane, handler: owner, listener: function nativeScrollHandler() {} };
  pane.renamedMap = { src: pane, listeners: { scroll: [entry] } };
  pane.dispatchEvent = event => {
    assert.equal(event.type, 'scroll'); calls.push(viewport()); onScroll(owner, location, calls.length);
    if (viewport() === view) return true;
    assert.equal(viewport().R(), 0); assert.equal(viewport().size.F, 2100); assert.equal(size.F, 100);
    for (let i = 0; i < count; i++) {
      const t = owner.thumbnails['s' + i] ??= thumb(i);
      if (t[completionField]) continue;
      // Real Slides creates offscreen objects here, but defers drawing until
      // after the synchronous viewport override has already been restored.
      t.register();
    }
    return true;
  };
  const document = { querySelector: () => pane.isConnected ? pane : null };
  const window = { addEventListener: (_, listener) => { receive = listener; }, postMessage: reply => resolve(reply) }; window.top = window;
  vm.runInNewContext(source, { window, document, location, Element, SVGElement, DocumentFragment, Event, AbortController,
    setTimeout: (fn, ms) => setTimeout(fn, ms === 8000 ? 180 : ms), clearTimeout,
    console: { info() {}, debug: (...args) => diagnostics.push(args) } });
  const send = (message = { type, id, slideIds: Array.from({ length: count }, (_, i) => 's' + i) }) =>
    receive({ source: window, origin: location.origin, data: message });
  return { owner, pane, view, calls, done, send, diagnostics, location, entry, document, registrations };
}

test('native scroll rendering needs no minified updater, draw shape or commit method', async () => {
  const h = harness({ commitDelay: 25 }); h.send();
  assert.equal(Object.hasOwn(h.owner, 'getOffset'), false, 'Restore before yielding');
  const result = await h.done;
  assert.equal(result.error, undefined); assert.equal(result.adapter, 'filmstrip-native-scroll'); assert.equal(result.count, 4);
  assert.equal(h.calls.length, 2); assert.equal(h.calls[1], h.view);
  assert.ok(Object.values(h.owner.thumbnails).every(t => t.finished && t.attached && t.buffer === null));
  assert.equal(h.owner.thumbnails.s0.draws, undefined);
  assert.ok(Object.values(h.owner.thumbnails).slice(1).every(t => t.draws === 1));
});
test('native scroll expands and restores the owned offset field when getOffset is absent', async () => {
  const h = harness({ offsetField: true });
  const saved = Object.getOwnPropertyDescriptor(h.owner, 'offset');
  h.send();
  assert.deepEqual(Object.getOwnPropertyDescriptor(h.owner, 'offset'), saved, 'Restore before yielding');
  assert.equal((await h.done).count, 4);
  assert.equal(h.calls.length, 2);
  assert.equal(h.calls[1], h.view);
});
test('an offset accessor cannot establish viewport ownership', async () => {
  const h = harness({ offsetField: true });
  Object.defineProperty(h.owner, 'offset', { get() { assert.fail('Do not invoke getters'); } });
  h.send();
  assert.equal((await h.done).code, 'UNSUPPORTED_CONTROLLER');
  assert.equal(h.calls.length, 0);
});
test('native completion cannot accept an unrelated registration source or ambiguous flag', async () => {
  for (const mutate of [(t, r) => { r.eventSource = { dispatchEvent() {} }; },
    t => { t.renderer = {}; }, t => { t.eventOutput = {}; },
    (t, r) => { t.otherDone = true; t.subscriptions.entries.other = { eventSource: r.eventSource,
      callback: function(e) { thumbnail.otherDone = !0; thumbnail.eventOutput.dispatchEvent(e); } }; }]) {
    const h = harness(), t = h.owner.thumbnails.s0; mutate(t, h.registrations.get(t)); h.send();
    assert.equal((await h.done).code, 'UNSUPPORTED_CONTROLLER'); assert.equal(h.calls.length, 0);
  }
});
test('native discovery ignores accessors throughout the ownership chain', async () => {
  const h = harness(), t = h.owner.thumbnails.s0;
  for (const o of [t, t.renderer, t.subscriptions, t.subscriptions.entries, h.registrations.get(t)]) {
    Object.defineProperty(o, 'trap', { get() { assert.fail('Do not invoke accessors'); } });
  }
  h.send(); assert.equal((await h.done).count, 4);
});
test('native rendering requires a real registered scroll listener', async () => {
  const h = harness(); delete h.entry.listener; h.send();
  assert.equal((await h.done).code, 'UNSUPPORTED_CONTROLLER'); assert.equal(h.calls.length, 0);
});
test('native complete decks skip events and viewport overrides', async () => {
  const h = harness({ complete: true }); h.send(); assert.equal((await h.done).count, 4); assert.equal(h.calls.length, 0);
});
test('native rendering preserves exact own viewport descriptors on failure and cancellation', async () => {
  for (const fail of ['throw', 'cancel']) {
    const h = harness({ ownMethod: true, neverComplete: true,
      onScroll: (_, __, n) => { if (fail === 'throw' && n === 1) throw new Error('render failed'); } });
    const before = Object.getOwnPropertyDescriptor(h.owner, 'getOffset');
    h.send(); if (fail === 'cancel') h.send({ type: type + ':cancel', id });
    assert.ok((await h.done).error); assert.deepEqual(Object.getOwnPropertyDescriptor(h.owner, 'getOffset'), before);
    assert.equal(h.calls.at(-1), h.view);
  }
});
test('native rendering never treats a draw-start flag, background or undrained buffer as complete', async () => {
  for (const options of [{ neverComplete: true }, { neverCommit: true }, { noGeometry: true }]) {
    const h = harness(options); h.send();
    for (const t of Object.values(h.owner.thumbnails)) { t.drawStarted = true; if (options.neverComplete) t.attached = true; }
    assert.equal((await h.done).code, 'RENDER_TIMEOUT'); assert.equal(h.calls.at(-1), h.view);
    assert.equal(Object.hasOwn(h.owner, 'getOffset'), false);
  }
});
test('native rendering revalidates completion ownership on newly created thumbnails', async () => {
  const h = harness({ delay: 40 }); h.send(); h.registrations.get(h.owner.thumbnails.s1).eventSource = {};
  assert.equal((await h.done).code, 'UNSUPPORTED_THUMBNAIL'); assert.equal(h.calls.at(-1), h.view);
});
test('native rendering rejects stale identities and mismatched saved membership', async () => {
  const stale = harness({ delay: 40 }); stale.send(); stale.owner.thumbnails.s1 = { ...stale.owner.thumbnails.s1 };
  assert.equal((await stale.done).code, 'THUMBNAILS_CHANGED');
  const wrong = harness(); wrong.send({ type, id, slideIds: ['s0', 's1', 's2', 'absent'] });
  assert.equal((await wrong.done).code, 'SLIDE_IDS_CHANGED'); assert.equal(wrong.calls.at(-1), wrong.view);
});
test('native rendering detects selection changes during expansion and still restores', async () => {
  const h = harness({ onScroll: (_, location, n) => { if (n === 1) location.hash = '#slide=id.changed'; } }); h.send();
  assert.equal((await h.done).code, 'VIEWPORT_CHANGED'); assert.equal(Object.hasOwn(h.owner, 'getOffset'), false);
});
test('native rendering rejects multiple matching controllers before sending events', async () => {
  const h = harness(); h.pane.renamedMap.listeners.scroll.push({ ...h.entry, handler: { ...h.owner, getOffset: () => h.view } });
  h.send(); assert.equal((await h.done).code, 'AMBIGUOUS_CONTROLLER'); assert.equal(h.calls.length, 0);
});
test('native SVG-element buffers must drain even after completion and background geometry appear', async () => {
  const h = harness({ neverCommit: true }); h.send();
  const t = h.owner.thumbnails.s1;
  t.buffer = Object.assign(new SVGElement(), { ownerDocument: t.dom.ownerDocument }); t.attached = true;
  assert.equal((await h.done).code, 'RENDER_TIMEOUT'); assert.equal(h.calls.at(-1), h.view);
});
test('native buffer discovery rejects ambiguous null predicates without invoking them', async () => {
  const h = harness(), t = h.owner.thumbnails.s0;
  t.unrelated = null; t.otherPredicate = function() { return this.unrelated === null; };
  h.send(); assert.equal((await h.done).code, 'UNSUPPORTED_CONTROLLER'); assert.equal(h.calls.length, 0);
});
test('native buffers reject foreign documents, connected nodes and ordinary elements', async () => {
  for (const make of [t => Object.assign(new SVGElement(), { ownerDocument: {} }),
    t => Object.assign(new SVGElement(), { ownerDocument: t.dom.ownerDocument, isConnected: true }),
    t => Object.assign(new Element(), { ownerDocument: t.dom.ownerDocument })]) {
    const h = harness({ delay: 40 }); h.send(); const t = h.owner.thumbnails.s1; t.buffer = make(t);
    assert.equal((await h.done).code, 'UNSUPPORTED_THUMBNAIL');
  }
});
test('native rendering revalidates readiness after the restoring scroll event', async () => {
  const h = harness({ onScroll: (owner, _, n) => { if (n === 2) owner.thumbnails.s0.finished = false; } }); h.send();
  assert.equal((await h.done).code, 'THUMBNAILS_CHANGED'); assert.equal(h.calls.at(-1), h.view);
});

// Reconstruct the interface variations recorded in Git; these are fixtures,
// not archived Google bundles. The updater is deliberately unusable so the
// native path must preserve the old buffered commit contract on its own.
const historicalBuilds = [
  { commit: '9b91d19', update: 'w8', completionField: 'lb', commitMethod: 'oQa' },
  { commit: '1a0f631', update: 'L8', completionField: 'kb', commitMethod: 'IQa' },
  { commit: '4f656be', update: 'L8', completionField: 'kb', commitMethod: 'KQa' },
  { commit: 'db46c02', update: 'a9', completionField: 'jb', commitMethod: 'PQa', bufferField: 'Ca', containerField: 'V' },
  { commit: 'd1051c3', update: 'renamedUpdater', completionField: 'finished', commitMethod: 'renamedCommit' },
  { commit: 'd5fb238', update: 'renamedUpdater', completionField: 'finished', commitMethod: 'MQa', bufferField: 'Ba', containerField: 'V', domField: 'yc' },
  { commit: 'd4ea3e7', update: 'renamedUpdater', completionField: 'gb', commitMethod: 'QRa', bufferField: 'Da', containerField: 'W', managerField: 'Sa', emitterField: 'La' },
  { commit: 'dd1c851', update: 'renamedUpdater', completionField: 'Ua', bufferField: 'za', managerField: 'Sa', emitterField: 'Da' },
];
for (const build of historicalBuilds) {
  test(`historical interface ${build.commit}: completion ${build.completionField}, commit ${build.commitMethod ?? 'self'}`, async () => {
    const h = harness(build);
    h.owner[build.update] = () => assert.fail('Native path must not require the old updater');
    h.owner.Aa = () => assert.fail('Never call the renamed DOM accessor');
    h.owner.Ba = {};
    h.send(); const result = await h.done;
    assert.equal(result.error, undefined); assert.equal(result.count, 4);
    assert.match(result.adapter, /^filmstrip-native-scroll/);
    assert.equal(Object.hasOwn(h.owner, 'getOffset'), false);
    assert.ok(Object.values(h.owner.thumbnails).every(t => t[build.completionField] && t.attached && t[build.bufferField ?? 'buffer'] === null));
    if (build.commitMethod) assert.ok(Object.values(h.owner.thumbnails).slice(1).every(t => t.commits === 1));
  });
}
test('native buffered commits wait for true completion and never run on timeout', async () => {
  const h = harness({ commitMethod: 'oldCommit', neverComplete: true }); h.send();
  assert.equal((await h.done).code, 'RENDER_TIMEOUT');
  assert.ok(Object.values(h.owner.thumbnails).every(t => !t.commits));
});
test('completed older buffers are attached without redrawing', async () => {
  const h = harness({ commitMethod: 'oldCommit', complete: true });
  for (const t of Object.values(h.owner.thumbnails)) {
    t.buffer = Object.assign(new DocumentFragment(), { ownerDocument: t.dom.ownerDocument }); t.attached = false;
    t.drawImage = () => assert.fail('A completed drawing only needs its pending commit');
  }
  h.send(); assert.equal((await h.done).count, 4);
  assert.ok(Object.values(h.owner.thumbnails).every(t => t.buffer === null && t.commits === 1));
});
test('native buffered discovery rejects ambiguous methods or foreign destinations before expansion', async () => {
  for (const change of [t => { t.duplicate = t.oldCommit; }, t => { t.container.ownerDocument = {}; }]) {
    const h = harness({ commitMethod: 'oldCommit' }); change(h.owner.thumbnails.s0); h.send();
    assert.equal((await h.done).code, 'UNSUPPORTED_CONTROLLER'); assert.equal(h.calls.length, 0);
  }
});
test('native buffered commits revalidate newly materialized methods before invocation', async () => {
  const h = harness({ commitMethod: 'oldCommit', delay: 40 }); h.send();
  h.owner.thumbnails.s1.oldCommit = () => assert.fail('Do not call a changed commit');
  assert.equal((await h.done).code, 'UNSUPPORTED_THUMBNAIL');
  assert.ok(Object.values(h.owner.thumbnails).every(t => !t.commits));
});
