import test from 'node:test';
import assert from 'node:assert/strict';
import vm from 'node:vm';
import { readFileSync } from 'node:fs';

const source = readFileSync(new URL('../scripts/filmstrip-hook.js', import.meta.url), 'utf8');
const id = 'a8e52adb-d637-48d4-b215-a8004e5d3296', type = 'presenter-pal:filmstrip-render';
class Element {}
function harness(options = {}) {
  const replies = [], calls = [], diagnostics = []; let listener, reply, current;
  const done = new Promise(resolve => { reply = resolve; });
  const location = { pathname: '/presentation/d/deck/edit', origin: 'https://docs.google.com', hash: '#slide=id.slide0' };
  function fixture({ count = 12, adapter = 'current', existingCount = 1, complete = false, ownMethod = false,
    throwDuringExpansion = false, neverComplete = false, completionDelay = 0, geometry = true, mapKey = 'closure_lm_123', renamed = false, renamedNodes = false, drawFinalizer = false } = {}) {
    const structural = adapter === 'structural', started = structural ? 'begun' : 'J';
    const [update, ready, commit] = { legacy: ['w8', 'lb', 'oQa'], current: ['L8', 'kb', 'IQa'], a9: ['a9', 'jb', 'PQa'],
      structural: ['refreshRange', 'finished', 'attachSvg'] }[adapter];
    const nodes = new Set(), pane = { isConnected: true, clientHeight: 100, scrollHeight: 2000,
      get scrollTop() { return 109; }, set scrollTop(_) { assert.fail('No scrolling permitted'); },
      get scrollLeft() { return 0; }, set scrollLeft(_) { assert.fail('No horizontal scrolling permitted'); },
      contains: node => nodes.has(node),
    };
    Object.setPrototypeOf(pane, Element.prototype);
    const size = { F: 100 }, view = { element: pane, D: false, size, R: () => 109, J: () => count };
    const proto = { getOffset() { return view; } }, owner = Object.create(proto);
    function thumb(index) {
      const slideId = 'slide' + index;
      const background = { localName: 'path', getBBox: () => ({ x: 0, y: 0, width: 1600, height: 900 }) };
      const ownerDocument = {}, node = { ownerDocument, getAttribute: () => slideId,
        querySelectorAll: () => geometry ? [{ id: `filmstrip-slide-${index}-${slideId}`, firstElementChild: background }] : [] };
      Object.setPrototypeOf(node, Element.prototype);
      nodes.add(node);
      const result = { [started]: complete, [ready]: complete, slideElement: node, Ba: () => node,
        drawImage() {
          this[started] = true;
          if (!neverComplete) {
            if (completionDelay) setTimeout(() => { this[ready] = true; }, completionDelay);
            else this[ready] = true;
          }
        },
        [commit]() { assert.equal(this[ready], true); this.committed = true; },
      };
      if (renamed || structural) {
        delete result[commit];
        result.fragment = { nodeType: 11, ownerDocument };
        result.container = { nodeType: 1, localName: 'g', ownerDocument, firstChild: {},
          insertBefore(buffer, first) {
            assert.equal(result[ready], true); assert.equal(buffer, result.fragment); assert.equal(first, this.firstChild); result.committed = true;
          },
        };
        node.contains = value => value === result.container;
        result.renamedCommit = function() { this.fragment && (this.container.insertBefore(this.fragment, this.container.firstChild), this.fragment = null); };
      }
      if (structural) {
        const draw = result.drawImage;
        result.events = { registrations: {} }; result.signal = { dispatchEvent() {} };
        result.engine = { render() {} }; result.geometry = {};
        const callback = vm.runInNewContext('(function(event){self.finished=!0;self.signal.dispatchEvent(event)})', { self: result });
        const register = () => { result.events.registrations.done = { callback }; };
        const finalizer = drawFinalizer ? 'finishDrawing(this);' : '';
        result.drawImage = vm.runInNewContext('(function(){var self=this;begin(this);this.onDraw&&connect(this.events,this.signal,function(){return self.onDraw(self)});this.engine.render(this.geometry);' + finalizer + 'this.begun=!0})',
          { begin(thumb) { register(); draw.call(thumb); }, connect() {}, finishDrawing(thumb) { thumb.finalizedDrawing = true; } });
        if (index === 0 || complete) { register(); result.begun = true; result.finished = !neverComplete; }
      }
      if (renamedNodes) {
        result.yc = node; delete result.slideElement;
        result.Aa = () => assert.fail('Discover node ownership without calling the renamed DOM accessor');
        if (structural) {
          // Current Slides reuses the old Ba method name as the pending fragment.
          result.Ba = result.fragment; result.V = result.container;
          delete result.fragment; delete result.container; delete result.renamedCommit;
          node.contains = value => value === result.V;
          result.V.insertBefore = (buffer, first) => {
            assert.equal(result[ready], true); assert.equal(buffer, result.Ba); assert.equal(first, result.V.firstChild); result.committed = true;
          };
          result.MQa = function() { this.Ba && (this.V.insertBefore(this.Ba, this.V.firstChild), this.Ba = null); };
        } else result.Ba = null;
      }
      return result;
    }
    Object.assign(owner, { size, thumbnails: {}, paneElement: pane, Ba: () => pane, getHeight: () => 100,
      [update]() {
        const offset = this.getOffset(); calls.push(offset);
        if (offset === view) return;
        assert.equal(offset.R(), 0); assert.equal(offset.size.F, 2100);
        assert.equal(size.F, 100); assert.equal(pane.scrollTop, 109);
        if (throwDuringExpansion) throw new Error('Google render failed');
        for (let index = 0; index < count; index++) this.thumbnails['slide' + index] ??= thumb(index);
      },
    });
    for (let index = 0; index < existingCount; index++) owner.thumbnails['slide' + index] = thumb(index);
    if (ownMethod) Object.defineProperty(owner, 'getOffset', { configurable: true, writable: true, value: proto.getOffset });
    if (renamedNodes) {
      owner.yc = pane; delete owner.paneElement; owner.Ba = {};
      owner.Aa = () => assert.fail('Do not call replacement DOM getters');
    }
    let listener;
    if (structural) {
      const updateRange = owner[update];
      proto[update] = vm.runInNewContext('(function(){layoutRange(this);renderRange(this)})',
        { layoutRange() {}, renderRange(value) { updateRange.call(value); } });
      owner.isReady = () => true;
      owner[update] = vm.runInNewContext('(function(){this.isReady()&&(prepare(this,!1),Base.prototype.refreshRange.call(this))})',
        { prepare() {}, Base: { prototype: proto } });
      listener = vm.runInNewContext('(function(){renderRange(this,void 0,!0)})');
    }
    pane[mapKey] = { src: pane, listeners: { scroll: [{ src: pane, handler: owner, listener }] } };
    return { pane, owner, view, ready, commit, update, started, proto, nodes, map: pane[mapKey] };
  }
  current = fixture(options);
  const window = { addEventListener: (_, cb) => { listener = cb; }, postMessage: value => { replies.push(value); reply(value); } }; window.top = window;
  vm.runInNewContext(source, { window, location, document: { querySelector: () => current?.pane }, AbortController, Element,
    setTimeout: (cb, ms) => setTimeout(cb, ms === 8000 && options.fastTimeout ? 80 : ms), clearTimeout,
    console: { info() {}, debug: (...args) => diagnostics.push(args) } });
  const send = (data = { type, id }, extra = {}) => listener({ source: window, origin: location.origin, data, ...extra });
  return { ...current, calls, replies, diagnostics, done, send, location,
    replace(nextOptions = {}) { current.pane.isConnected = false; current = fixture(nextOptions); return current; },
  };
}
const adapterIds = { legacy: 'filmstrip-w8', current: 'filmstrip-L8', a9: 'filmstrip-a9' };
test('structural discovery supports a draw finalizer before the draw-started flag', async () => {
  const h = harness({ adapter: 'structural', drawFinalizer: true, completionDelay: 20 });
  h.send();
  const result = await h.done;
  assert.equal(result.adapter, 'filmstrip-structural-buffered-svg');
  assert.equal(result.count, 12);
  assert.ok(Object.values(h.owner.thumbnails).slice(1).every(thumb => thumb.finalizedDrawing && thumb.finished && thumb.committed));
});
test('renamed DOM accessors cannot hide an attached controller or its thumbnails', async () => {
  const h = harness({ renamedNodes: true }); h.send();
  const result = await h.done;
  assert.equal(result.count, 12); assert.equal(result.adapter, 'filmstrip-L8');
  assert.ok(Object.values(h.owner.thumbnails).every(thumb => thumb.committed));
});
test('structural discovery handles renamed DOM accessors and Ba reused as an SVG buffer', async () => {
  const h = harness({ adapter: 'structural', renamedNodes: true }); h.send();
  const result = await h.done;
  assert.equal(result.count, 12); assert.equal(result.adapter, 'filmstrip-structural-buffered-svg');
  assert.ok(Object.values(h.owner.thumbnails).every(thumb => thumb.committed && thumb.Ba === null));
  assert.equal(Object.hasOwn(h.owner, 'getOffset'), false);
});
test('DOM ownership discovery ignores accessors and ordinary objects with nodeType getters', async () => {
  const h = harness({ renamedNodes: true });
  for (const value of [h.owner, h.owner.thumbnails.slide0]) {
    Object.defineProperty(value, 'Ba', { get() { assert.fail('Do not invoke obsolete getters'); } });
    Object.defineProperty(value, 'extraElement', { get() { assert.fail('Do not invoke candidate getters'); } });
    value.decoy = Object.defineProperty({}, 'nodeType', { get() { assert.fail('Only inspect native elements'); } });
  }
  h.send(); assert.equal((await h.done).count, 12);
});
test('ambiguous owned slide elements fail before range expansion or thumbnail drawing', async () => {
  const h = harness(), thumb = h.owner.thumbnails.slide0;
  const decoy = Object.assign(new Element(), { getAttribute: () => 'slide0' });
  h.nodes.add(decoy); thumb.extraElement = decoy;
  h.send(); assert.equal((await h.done).code, 'UNSUPPORTED_CONTROLLER'); assert.equal(h.calls.length, 0);
  assert.equal(thumb.committed, undefined);
});
test('an attached owner with missing pane ownership reports a capability mismatch instead of missing controller', async () => {
  const h = harness(); delete h.owner.paneElement;
  h.send(); assert.equal((await h.done).code, 'UNSUPPORTED_CONTROLLER'); assert.equal(h.calls.length, 0);
  assert.ok(JSON.parse(h.diagnostics[0][1]).checks.includes('controller has no owned scroll-pane element'));
});
test('structural discovery tolerates simultaneous updater, drawing, completion and commit renames', async () => {
  const h = harness({ adapter: 'structural', completionDelay: 20 }); h.send();
  const result = await h.done;
  assert.equal(result.error, undefined); assert.equal(result.adapter, 'filmstrip-structural-buffered-svg');
  assert.equal(result.count, 12); assert.equal(h.calls.length, 2); assert.equal(h.calls[1], h.view);
  assert.equal(Object.hasOwn(h.owner, 'getOffset'), false);
  assert.ok(Object.values(h.owner.thumbnails).every(t => t.begun && t.finished && t.committed));
});
test('structural discovery never trial-calls an updater unlinked to the owned scroll listener', async () => {
  for (const listener of [function() {}, function() { unrelated(this, void 0, !0); },
    function() { return 'renderRange(this,void0,!0)'; }]) {
    const h = harness({ adapter: 'structural' }); h.map.listeners.scroll[0].listener = listener;
    h.send(); assert.equal((await h.done).code, 'UNSUPPORTED_CONTROLLER'); assert.equal(h.calls.length, 0);
  }
});
test('structural discovery rejects an updater wrapper with extra side effects', async () => {
  const h = harness({ adapter: 'structural' });
  h.owner.refreshRange = function() { this.isReady() && (prepare(this, !1), Base.prototype.refreshRange.call(this)); assert.fail('Do not invoke'); };
  h.send(); assert.equal((await h.done).code, 'UNSUPPORTED_CONTROLLER'); assert.equal(h.calls.length, 0);
});
test('ambiguous structural range updaters stop before viewport expansion', async () => {
  const h = harness({ adapter: 'structural' }); h.proto.otherRange = h.proto.refreshRange;
  h.send(); assert.equal((await h.done).code, 'AMBIGUOUS_CONTROLLER'); assert.equal(h.calls.length, 0);
});
test('structural updater traversal respects accessor shadowing without invoking getters', async () => {
  const h = harness({ adapter: 'structural' });
  Object.defineProperty(h.owner, 'refreshRange', { get() { assert.fail('Do not invoke updater getters'); } });
  h.send(); assert.equal((await h.done).code, 'UNSUPPORTED_CONTROLLER'); assert.equal(h.calls.length, 0);
});
test('structural updater discovery cannot skip an unverified intermediate override', async () => {
  const h = harness({ adapter: 'structural' }), parent = Object.create(h.proto);
  parent.refreshRange = () => assert.fail('Do not invoke intermediate overrides');
  Object.setPrototypeOf(h.owner, parent);
  h.send(); assert.equal((await h.done).code, 'UNSUPPORTED_CONTROLLER'); assert.equal(h.calls.length, 0);
});
test('structural completion requires the owned manager and the emitter used by drawImage', async () => {
  for (const mutate of [t => { t.events.registrations = {}; }, t => {
    t.events.registrations.done.callback = function(event) { self.finished = !0; self.otherSignal.dispatchEvent(event); };
  }, t => {
    t.events.registrations.done.callback = function(event) { self.finished = !0; self.signal.dispatchEvent(event); dangerous(); };
  }, t => {
    t.alternative = false;
    t.events.registrations.other = { callback: function(event) { self.alternative = !0; self.signal.dispatchEvent(event); } };
  }]) {
    const h = harness({ adapter: 'structural' }); mutate(h.owner.thumbnails.slide0);
    h.send(); assert.equal((await h.done).code, 'UNSUPPORTED_CONTROLLER'); assert.equal(h.calls.length, 0);
  }
});
test('structural traversal ignores completion-manager getters', async () => {
  const h = harness({ adapter: 'structural' });
  Object.defineProperty(h.owner.thumbnails.slide0.events, 'trap', { get() { assert.fail('Do not invoke listener getters'); } });
  h.send(); assert.equal((await h.done).count, 12);
});
test('structural rendering rechecks the completion registration after drawing offscreen thumbnails', async () => {
  const h = harness({ adapter: 'structural', existingCount: 12 }), t = h.owner.thumbnails.slide1;
  t.engine.render = () => { t.events.registrations = {}; };
  h.send(); assert.equal((await h.done).code, 'UNSUPPORTED_THUMBNAIL');
  assert.ok(Object.values(h.owner.thumbnails).every(t => !t.committed));
  assert.equal(Object.hasOwn(h.owner, 'getOffset'), false);
});
test('structural rendering waits for true completion and never commits on timeout', async () => {
  const h = harness({ adapter: 'structural', neverComplete: true, fastTimeout: true });
  h.send(); assert.equal((await h.done).code, 'RENDER_TIMEOUT');
  assert.ok(Object.values(h.owner.thumbnails).every(t => !t.committed));
});
test('structurally recognized complete decks need no range override or drawing', async () => {
  const h = harness({ adapter: 'structural', existingCount: 12, complete: true });
  h.send(); assert.equal((await h.done).count, 12); assert.equal(h.calls.length, 0);
});
for (const adapter of ['legacy', 'current', 'a9']) {
  test(`${adapter} adapter renders every thumbnail and restores the viewport without scrolling`, async () => {
    const h = harness({ adapter }); h.send(); const result = await h.done;
    assert.equal(result.count, 12); assert.equal(result.error, undefined);
    assert.equal(result.adapter, adapterIds[adapter]);
    assert.equal(h.calls.length, 2); assert.equal(h.calls[1], h.view);
    assert.equal(Object.hasOwn(h.owner, 'getOffset'), false);
    assert.ok(Object.values(h.owner.thumbnails).every(thumb => thumb.J && thumb[h.ready] && thumb.committed));
  });
}
test('discovers by scroll-map ownership even when its property name changes, without invoking pane getters', async () => {
  const h = harness({ mapKey: 'renamedListenerMap' });
  Object.defineProperty(h.pane, 'trap', { get() { assert.fail('Do not invoke arbitrary pane getters'); } });
  h.pane.decoy = { src: {}, listeners: { scroll: [{ src: h.pane, handler: {} }] } };
  h.map.listeners.scroll.unshift({ src: h.pane, handler: {} });
  h.send(); assert.equal((await h.done).count, 12);
});
test('uses a fully rendered deck without overriding the viewport or redrawing thumbnails', async () => {
  const h = harness({ existingCount: 12, complete: true });
  for (const thumb of Object.values(h.owner.thumbnails)) thumb.drawImage = () => assert.fail('Already rendered');
  h.send(); assert.equal((await h.done).count, 12); assert.equal(h.calls.length, 0);
});
test('restores the exact own method descriptor when Google throws during range expansion', async () => {
  const h = harness({ throwDuringExpansion: true, ownMethod: true }), saved = Object.getOwnPropertyDescriptor(h.owner, 'getOffset');
  h.send(); assert.match((await h.done).error, /Google render failed/);
  assert.deepEqual(Object.getOwnPropertyDescriptor(h.owner, 'getOffset'), saved); assert.equal(h.calls.at(-1), h.view);
});
test('unsupported methods or completion flags fail before invoking any renderer', async () => {
  for (const change of [h => { delete h.owner.L8; h.owner.unknown = () => assert.fail('Never probe unknown methods'); },
    h => { delete h.owner.thumbnails.slide0.kb; }, h => { h.owner.size.F = 10; }]) {
    const h = harness(); change(h); h.send();
    assert.equal((await h.done).code, 'UNSUPPORTED_CONTROLLER'); assert.equal(h.calls.length, 0);
    assert.ok(h.diagnostics.length);
  }
});
test('ambiguous supported controllers are rejected before either renderer is invoked', async () => {
  const h = harness(); h.owner.w8 = h.owner.L8;
  for (const thumb of Object.values(h.owner.thumbnails)) { thumb.lb = false; thumb.oQa = thumb.IQa; }
  h.send(); assert.equal((await h.done).code, 'AMBIGUOUS_CONTROLLER'); assert.equal(h.calls.length, 0);
});
test('a controller that attaches during initialization is found by bounded rediscovery', async () => {
  const h = harness(), map = h.pane.closure_lm_123; delete h.pane.closure_lm_123;
  h.send(); setTimeout(() => { h.pane.renamedMap = map; }, 20);
  assert.equal((await h.done).count, 12);
});
test('a missing controller reports a specific initialization failure after bounded retries', async () => {
  const h = harness(); h.map.src = {};
  h.send(); assert.equal((await h.done).code, 'CONTROLLER_MISSING'); assert.equal(h.calls.length, 0);
});
test('unsupported deck counts fail before patching and untrusted or invalid messages are ignored', async () => {
  const h = harness({ count: 501 });
  h.send(undefined, { source: {} }); h.send(undefined, { origin: 'https://evil.example' }); h.send({ type, id: 'arbitrary' });
  for (const slideIds of [[], ['a', 'a'], ['bad id'], [null]]) h.send({ type, id, slideIds });
  assert.equal(h.calls.length, 0); assert.equal(h.replies.length, 0);
  h.send(); assert.equal((await h.done).code, 'UNSUPPORTED_SIZE'); assert.equal(h.calls.length, 0);
});
test('non-configurable viewport overrides fail before mutation', async () => {
  const h = harness(); Object.defineProperty(h.owner, 'getOffset', { value: () => h.view });
  h.send(); assert.equal((await h.done).code, 'UNPATCHABLE_VIEWPORT'); assert.equal(h.calls.length, 0);
});
test('cancellation stops drawing at a batch boundary with the viewport already restored', async () => {
  const h = harness({ count: 40 }); h.send(); h.send({ type: type + ':cancel', id });
  assert.match((await h.done).error, /abort/i);
  assert.equal(Object.hasOwn(h.owner, 'getOffset'), false);
  assert.ok(Object.values(h.owner.thumbnails).filter(thumb => thumb.J).length < 40);
});
test('draw-started and SVG backgrounds cannot bypass the render-complete notification', async () => {
  const h = harness({ count: 1, completionDelay: 20 });
  h.send(); assert.equal(h.replies.length, 0); assert.equal(Object.hasOwn(h.owner, 'getOffset'), false);
  assert.equal((await h.done).count, 1); assert.equal(h.owner.thumbnails.slide0.committed, true);
});
test('a renderer that never completes times out without committing partial thumbnails', async () => {
  const h = harness({ count: 1, neverComplete: true, fastTimeout: true });
  h.send(); assert.equal((await h.done).code, 'RENDER_TIMEOUT');
  assert.equal(h.owner.thumbnails.slide0.committed, undefined); assert.equal(Object.hasOwn(h.owner, 'getOffset'), false);
});
test('a9 waits for jb rather than the previous build completion field', async () => {
  const h = harness({ adapter: 'a9', count: 1, neverComplete: true, fastTimeout: true });
  h.owner.thumbnails.slide0.kb = true;
  h.send(); assert.equal((await h.done).code, 'RENDER_TIMEOUT');
  assert.equal(h.owner.thumbnails.slide0.committed, undefined);
  assert.equal(Object.hasOwn(h.owner, 'getOffset'), false);
});
test('a9 rejects a missing completion field before invoking its updater', async () => {
  const h = harness({ adapter: 'a9' }); delete h.owner.thumbnails.slide0.jb;
  h.owner.thumbnails.slide0.kb = true;
  h.send(); assert.equal((await h.done).code, 'UNSUPPORTED_CONTROLLER');
  assert.equal(h.calls.length, 0);
});
test('a replaced filmstrip is rediscovered without committing detached thumbnails', async () => {
  const h = harness({ count: 1, neverComplete: true }); h.send();
  const next = h.replace({ count: 2 });
  assert.equal((await h.done).count, 2);
  assert.equal(h.owner.thumbnails.slide0.committed, undefined);
  assert.ok(Object.values(next.owner.thumbnails).every(thumb => thumb.committed));
  assert.equal(Object.hasOwn(h.owner, 'getOffset'), false); assert.equal(Object.hasOwn(next.owner, 'getOffset'), false);
});
test('initialization reflow gets a bounded rediscovery of the same pane', async () => {
  const h = harness({ count: 1, completionDelay: 10 }), initial = h.view;
  h.send();
  const next = { ...initial }; h.owner.getOffset = () => next;
  assert.equal((await h.done).count, 1);
  assert.equal(h.owner.getOffset(), next); assert.equal(h.owner.thumbnails.slide0.committed, true);
});
test('a changing slide count or thumbnail identity invalidates asynchronous work', async () => {
  for (const change of [h => { h.view.J = () => 2; }, h => {
    const thumb = h.owner.thumbnails.slide0; h.owner.thumbnails.slide0 = { ...thumb, kb: true }; thumb.kb = true;
  }]) {
    const h = harness({ count: 1, neverComplete: true }); h.send(); change(h);
    assert.match((await h.done).code, /FILMSTRIP_CHANGED|THUMBNAILS_CHANGED|THUMBNAILS_MISSING/);
    assert.equal(h.owner.thumbnails.slide0.committed, undefined);
  }
});
test('expected saved slide IDs, uniqueness and complete geometry are verified independently', async () => {
  const valid = harness({ count: 2 }); valid.send({ type, id, slideIds: ['slide1', 'slide0'] }); assert.equal((await valid.done).count, 2);
  const wrong = harness({ count: 2 }); wrong.send({ type, id, slideIds: ['slide0', 'missing'] }); assert.equal((await wrong.done).code, 'SLIDE_IDS_CHANGED');
  const duplicate = harness({ count: 2, existingCount: 2, complete: true });
  duplicate.owner.thumbnails.slide1.Ba().getAttribute = () => 'slide0'; duplicate.send(); assert.equal((await duplicate.done).code, 'INVALID_SLIDE_IDS');
  const incomplete = harness({ count: 1, geometry: false }); incomplete.send(); assert.equal((await incomplete.done).code, 'INCOMPLETE_GEOMETRY');
});
test('unexpected selection changes during expansion stop rendering after restoring the descriptor', async () => {
  const h = harness(), update = h.owner.L8;
  h.owner.L8 = function() { update.call(this); h.location.hash = '#slide=id.other'; };
  h.send(); assert.equal((await h.done).code, 'VIEWPORT_CHANGED'); assert.equal(Object.hasOwn(h.owner, 'getOffset'), false);
});

for (const adapter of ['current', 'legacy', 'a9']) {
  test(`${adapter} controller accepts a renamed commit only after matching the entire buffered-SVG operation`, async () => {
    const h = harness({ adapter, renamed: true, completionDelay: 10 }); h.send();
    const result = await h.done;
    assert.equal(result.error, undefined); assert.match(result.adapter, /buffered-svg$/);
    assert.equal(result.count, 12);
    assert.ok(Object.values(h.owner.thumbnails).every(thumb => thumb.committed && thumb.fragment === null));
    assert.equal(Object.hasOwn(h.owner, 'getOffset'), false);
  });
}
test('renamed commits still wait for true completion and respect timeouts', async () => {
  const h = harness({ renamed: true, count: 1, neverComplete: true, fastTimeout: true }); h.send();
  assert.equal((await h.done).code, 'RENDER_TIMEOUT'); assert.equal(h.owner.thumbnails.slide0.committed, undefined);
});
test('a renamed commit cannot substitute for an unknown completion flag', async () => {
  const h = harness({ renamed: true }); delete h.owner.thumbnails.slide0.kb; h.owner.thumbnails.slide0.otherReady = true;
  h.send(); assert.equal((await h.done).code, 'UNSUPPORTED_CONTROLLER'); assert.equal(h.calls.length, 0);
  const report = JSON.parse(h.diagnostics[0][1]);
  assert.ok(report.thumbnails[0].flags.includes('otherReady'));
  assert.equal(report.thumbnails[0].possibleCommits[0].name, 'renamedCommit');
});
test('matching a keyword is insufficient: extra side effects in a candidate commit are rejected without invocation', async () => {
  const h = harness({ renamed: true }), thumb = h.owner.thumbnails.slide0;
  thumb.renamedCommit = function() { this.fragment && (this.container.insertBefore(this.fragment, this.container.firstChild), this.fragment = null); assert.fail('Never invoke this'); };
  h.send(); assert.equal((await h.done).code, 'UNSUPPORTED_CONTROLLER'); assert.equal(h.calls.length, 0);
});
test('ambiguous commit candidates fail before viewport expansion', async () => {
  const h = harness({ renamed: true }), thumb = h.owner.thumbnails.slide0;
  thumb.otherCommit = thumb.renamedCommit;
  h.send(); assert.equal((await h.done).code, 'AMBIGUOUS_CONTROLLER'); assert.equal(h.calls.length, 0);
});
test('commit discovery respects accessor shadowing without invoking candidate getters', async () => {
  const h = harness({ renamed: true }), thumb = h.owner.thumbnails.slide0, inherited = { otherCommit: thumb.renamedCommit };
  Object.setPrototypeOf(thumb, inherited);
  Object.defineProperty(thumb, 'otherCommit', { get() { assert.fail('Do not invoke getters'); } });
  h.send(); assert.equal((await h.done).count, 12);
});
test('buffer fragments and destination containers must belong to the matching thumbnail and document', async () => {
  for (const mutate of [t => { t.fragment.ownerDocument = {}; }, t => { t.container.ownerDocument = {}; },
    t => { t.fragment.nodeType = 1; }, t => { t.container.localName = 'script'; },
    t => { t.Ba().contains = () => false; }, t => { Object.defineProperty(t, 'fragment', { writable: false }); }]) {
    const h = harness({ renamed: true }); mutate(h.owner.thumbnails.slide0);
    h.send(); assert.equal((await h.done).code, 'UNSUPPORTED_CONTROLLER'); assert.equal(h.calls.length, 0);
  }
});
test('a changed commit body on a newly materialized thumbnail is rejected before drawing', async () => {
  const h = harness({ renamed: true }), update = h.owner.L8;
  h.owner.L8 = function() { update.call(this); if (this.thumbnails.slide1) this.thumbnails.slide1.renamedCommit = () => assert.fail('Do not invoke replaced implementation'); };
  h.send(); assert.equal((await h.done).code, 'UNSUPPORTED_THUMBNAIL');
  assert.ok(Object.values(h.owner.thumbnails).every(thumb => !thumb.committed));
});
test('recognizes the exact live Google commit body under a different method name', async () => {
  const h = harness({ renamed: true, count: 1 }), thumb = h.owner.thumbnails.slide0;
  // Captured from the live Slides thumbnail prototype; preserve Google's field
  // names and function text while assigning it a different property name.
  thumb.Ca = thumb.fragment; thumb.V = thumb.container;
  delete thumb.fragment; delete thumb.container;
  thumb.Ba().contains = value => value === thumb.V;
  thumb.V.insertBefore = (buffer, first) => {
    assert.equal(thumb.kb, true); assert.equal(buffer, thumb.Ca); assert.equal(first, thumb.V.firstChild); thumb.committed = true;
  };
  thumb.renamedCommit = vm.runInNewContext('(function(){this.Ca&&(this.V.insertBefore(this.Ca,this.V.firstChild),this.Ca=null)})');
  h.send(); assert.equal((await h.done).adapter, 'filmstrip-L8-buffered-svg');
  assert.equal(thumb.Ca, null); assert.equal(thumb.committed, true);
});
