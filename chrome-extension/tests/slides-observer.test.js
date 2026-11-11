import test from 'node:test';
import assert from 'node:assert/strict';
import vm from 'node:vm';
import { readFileSync } from 'node:fs';
import { PresentationCoordinator } from '../scripts/presentation.js';

function harness(path = '/presentation/d/deck/edit') {
  const observers = new Set(), tasks = new Map(), states = [], navigations = [];
  let frame = null, taskId = 0;
  class Doc extends EventTarget {
    constructor(pathname) {
      super(); this.location = { pathname }; this.documentElement = {};
      this.state = { mode: 'idle', deckId: 'deck' };
      this.defaultView = { getComputedStyle: el => el.style };
    }
    querySelector() { return frame; }
  }
  class Frame extends EventTarget {
    constructor() {
      super(); this.contentDocument = new Doc('/presentation/d/deck/present');
      this.style = { visibility: 'hidden', display: 'block' };
    }
    getClientRects() { return [{}]; }
  }
  class Observer {
    constructor(callback) { this.callback = callback; }
    observe(target) { this.target = target; observers.add(this); }
    disconnect() { observers.delete(this); }
  }
  const document = new Doc(path);
  const timers = {
    setTimeout(fn) { tasks.set(++taskId, fn); return taskId; },
    clearTimeout(id) { tasks.delete(id); },
  };
  const adapter = {
    read: doc => doc.state,
    readPresentation: doc => doc.state && { state: doc.state, surface: doc.documentElement },
    navigate(doc, command) { navigations.push([doc, command]); return 'dispatched'; },
  };
  const context = vm.createContext({});
  vm.runInContext(readFileSync(new URL('../scripts/slides-observer.js', import.meta.url), 'utf8'), context);
  const monitor = context.PresenterSlidesObserver.create({ document, location: document.location, adapter, timers, Observer,
    onState: state => states.push(state) });
  const mutate = doc => { for (const o of [...observers]) if (o.target === doc.documentElement) o.callback([]); };
  const flush = () => { for (const [id, fn] of [...tasks]) { tasks.delete(id); fn(); } };
  const ready = f => { f.style.visibility = 'visible'; f.contentDocument.state = {
    mode: 'presenting', deckId: 'deck', slideId: 'slide-2', slideNumber: 2, slideCount: 5,
  }; mutate(document); flush(); };
  return { document, monitor, states, navigations, tasks, observers, mutate, flush, ready,
    add() { frame = new Frame(); mutate(document); return frame; },
    remove() { frame = null; mutate(document); },
    replaceDocument(f) { f.contentDocument = new Doc('/presentation/d/deck/present'); f.dispatchEvent(new Event('load')); },
  };
}

test('only a visible ready slide starts; exiting fullscreen stays presenting; removal stops without unload', () => {
  const h = harness(); h.monitor.sample();
  const frame = h.add();
  frame.contentDocument.state = { mode: 'presenting', deckId: 'deck', slideId: 'slide-1', slideNumber: 1, slideCount: 5 };
  frame.dispatchEvent(new Event('load')); h.flush();
  assert.deepEqual(h.states.map(s => s.mode), ['idle']); // Ready DOM is still hidden while loading.
  h.ready(frame);
  assert.equal(h.states.at(-1).slideNumber, 2);
  h.document.dispatchEvent(new Event('fullscreenchange')); h.flush();
  assert.equal(h.states.at(-1).mode, 'presenting');
  assert.equal(h.monitor.navigate('slide.next'), 'dispatched');
  assert.equal(h.navigations[0][0], frame.contentDocument);
  h.remove();
  assert.equal(h.states.at(-1).mode, 'idle');
  assert.equal(h.monitor.navigate('slide.next'), 'unavailable');
  h.monitor.stop();
});

test('cancelled loading emits no start and replacement preserves a stop then a fresh run', () => {
  const h = harness(); h.monitor.sample(); h.add(); h.remove();
  assert.ok(h.states.every(s => s.mode === 'idle'));
  const first = h.add(); h.ready(first);
  const coordinator = new PresentationCoordinator({ publish() {}, requestPreview() {}, uuid: (() => { let n = 0; return () => `run-${++n}`; })() });
  const port = {};
  coordinator.observe(port, h.states.at(-1));
  const run = coordinator.latest.instanceId;
  const before = h.states.length;
  const second = h.add(); // Replacement in one batch, with no empty DOM in between.
  assert.equal(h.states.at(-1).mode, 'idle');
  h.ready(second);
  assert.deepEqual(h.states.slice(before).map(s => s.mode), ['idle', 'presenting']);
  for (const state of h.states.slice(before)) coordinator.observe(port, state);
  assert.notEqual(coordinator.latest.instanceId, run);
  h.monitor.stop();
});

test('load rebinds the child document, incomplete slide transitions do not stop, and continuous mutations cannot starve sampling', () => {
  const h = harness(); const frame = h.add(); h.replaceDocument(frame); h.ready(frame);
  frame.contentDocument.state = null;
  h.mutate(frame.contentDocument); h.flush();
  assert.equal(h.states.at(-1).mode, 'presenting');
  frame.contentDocument.state = { mode: 'presenting', deckId: 'deck', slideId: 'slide-3', slideNumber: 3, slideCount: 5 };
  h.mutate(frame.contentDocument);
  const task = [...h.tasks.keys()][0];
  for (let i = 0; i < 20; i++) h.mutate(frame.contentDocument);
  assert.deepEqual([...h.tasks.keys()], [task]);
  h.flush(); assert.equal(h.states.at(-1).slideNumber, 3);
  h.monitor.stop(); assert.equal(h.observers.size, 0); assert.equal(h.tasks.size, 0);
  const count = h.states.length;
  h.document.dispatchEvent(new Event('fullscreenchange')); h.flush(); h.monitor.sample();
  assert.equal(h.states.length, count);
});

test('a standalone presentation observes its own document and ignores loading gaps', () => {
  const h = harness('/presentation/d/deck/present'); h.monitor.sample();
  assert.equal(h.states.length, 0);
  h.document.state = { mode: 'presenting', deckId: 'deck', slideId: 'slide-4', slideNumber: 4, slideCount: 5 };
  h.mutate(h.document); h.flush();
  assert.equal(h.states.at(-1).slideNumber, 4);
  h.document.state = { mode: 'idle', deckId: 'deck' };
  h.mutate(h.document); h.flush();
  assert.equal(h.states.at(-1).mode, 'presenting');
  h.monitor.stop();
});

test('the editor-managed iframe does not create a competing player connection', () => {
  let connected = false;
  const context = vm.createContext({
    PresenterSlides: {}, location: { pathname: '/presentation/d/deck/present' },
    window: { frameElement: { matches: selector => selector === 'iframe.punch-present-iframe' },
      parent: { location: { pathname: '/presentation/d/deck/edit' } } },
    chrome: { runtime: { connect() { connected = true; } } },
  });
  vm.runInContext(readFileSync(new URL('../scripts/player.js', import.meta.url), 'utf8'), context);
  assert.equal(connected, false);
});
