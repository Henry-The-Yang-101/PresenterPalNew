import test from 'node:test';
import assert from 'node:assert/strict';
import vm from 'node:vm';
import {readFileSync} from 'node:fs';
class MouseEvent {
  constructor(type, options) { this.type = type; Object.assign(this, options); }
}
const context = vm.createContext({ URL, URLSearchParams, MouseEvent });
vm.runInContext(readFileSync(new URL('../scripts/slides-adapter.js', import.meta.url),'utf8'),context);
const adapter = context.PresenterSlides;
const location = new URL('https://docs.google.com/presentation/u/1/d/deck-123/localpresent?slide=id.old');
function page(id, number, hidden = false) {
  return {
    style: { display: hidden ? 'none' : '' },
    getAttribute: () => null,
    querySelector: () => ({ getAttribute: () => `Slide ${number} of 5: Title` }),
    querySelectorAll: selector => selector.endsWith('svg > g[id]') ? [{ id }] : [],
  };
}
function doc(number, wrappers) {
  const option = { getAttribute: name => name === 'aria-posinset' ? String(number) : '5' };
  return { querySelector: () => option, querySelectorAll: () => wrappers };
}
function cachedPages(...pages) {
  return {
    style: {}, getAttribute: () => null,
    querySelector: selector => pages[0].querySelector(selector),
    querySelectorAll: selector => selector === '.appsSketchyViewerSvgPageComponentEl'
      ? pages : pages.flatMap(page => page.querySelectorAll(selector)),
  };
}
test('a shared wrapper can retain the outgoing page before, during and after a reversal', () => {
  const first = page('first', 1), second = page('second', 2);
  const wrapper = cachedPages(first, second);
  first.style.display = 'none';
  const current = adapter.readPresentation(doc(2, [wrapper]), location);
  assert.equal(current.state.slideId, 'second');
  assert.equal(current.surface, wrapper);
  first.style.display = '';
  assert.equal(adapter.read(doc(1, [wrapper]), location).slideId, 'first');
  assert.equal(adapter.read(doc(2, [wrapper]), location).slideId, 'second');
  second.style.display = 'none';
  assert.equal(adapter.read(doc(2, [wrapper]), location), null);
  assert.equal(adapter.read(doc(2, [cachedPages(page('a', 2), page('b', 2))]), location), null);
});
test('active-slide identity agrees with navbar during overlapping slide transitions',()=>{
  const current = adapter.readPresentation(doc(3,[page('old',2),page('current',3)]),location);
  assert.equal(current.state.slideId,'current'); assert.equal(current.state.slideNumber,3);
  assert.equal(current.surface.querySelectorAll('svg > g[id]')[0].id, 'current');
  assert.equal(adapter.read(doc(3,[page('a',3),page('b',3)]),location),null);
  assert.equal(adapter.read(doc(3,[page('old',2)]),location),null);
});
test('export targets the requested slide and retains the selected Google account',()=>{
  const url=new URL(adapter.exportUrl(location,'slide-5'));
  assert.equal(url.pathname,'/presentation/u/1/d/deck-123/export/svg');
  assert.equal(url.searchParams.get('pageid'),'slide-5');
  assert.equal(location.searchParams.get('slide'),'id.old');
  assert.throws(()=>adapter.exportUrl(location,'../other'));
});

// Model the observed Closure button contract: activation happens on mouseup
// after mousedown. A click alone does nothing. The player owns build/slide order.
function nativePlayer() {
  const events = [], activations = [];
  const position = { slide: 1, build: 0 };
  const builds = [1, 0];
  const document = { defaultView: {}, querySelector: selector => buttons[selector] ?? null };
  function button(direction) {
    let pressed = false;
    return {
      getAttribute: name => name === 'aria-disabled' ? String(direction === 'next'
        ? position.slide === builds.length && position.build === builds.at(-1)
        : position.slide === 1 && position.build === 0) : null,
      dispatchEvent(event) {
        events.push({ direction, event });
        if (event.type === 'mousedown') pressed = true;
        if (event.type !== 'mouseup' || !pressed) return;
        pressed = false;
        activations.push(direction);
        if (direction === 'next') {
          if (position.build < builds[position.slide - 1]) position.build++;
          else { position.slide++; position.build = 0; }
        } else if (position.build > 0) position.build--;
        else { position.slide--; position.build = builds[position.slide - 1]; }
      },
    };
  }
  const buttons = { '.punch-viewer-navbar-next': button('next'), '.punch-viewer-navbar-prev': button('previous') };
  return { document, buttons, events, activations, position };
}

test('native navigation sends one complete mouse gesture to the selected viewer control', () => {
  const h = nativePlayer();
  assert.equal(adapter.navigate(h.document, 'slide.next'), 'dispatched');
  assert.deepEqual(h.activations, ['next']);
  assert.deepEqual(h.events.map(({ event }) => event.type), ['mousedown', 'mouseup', 'click']);
  for (const { event } of h.events) {
    assert.equal(event.view, h.document.defaultView);
    assert.equal(event.button, 0);
    assert.equal(event.bubbles, true);
    assert.equal(event.cancelable, true);
  }
});

test('Next and Previous let the native player reveal and undo builds before crossing slides', () => {
  const h = nativePlayer();
  const navigate = command => {
    assert.equal(adapter.navigate(h.document, command), 'dispatched');
    return { ...h.position };
  };
  assert.deepEqual(navigate('slide.next'), { slide: 1, build: 1 });
  assert.deepEqual(navigate('slide.next'), { slide: 2, build: 0 });
  assert.deepEqual(navigate('slide.previous'), { slide: 1, build: 1 });
  assert.deepEqual(navigate('slide.previous'), { slide: 1, build: 0 });
  assert.deepEqual(h.activations, ['next', 'next', 'previous', 'previous']);
});

test('native disabled state protects deck boundaries without suppressing first-slide builds', () => {
  const h = nativePlayer();
  assert.equal(adapter.navigate(h.document, 'slide.previous'), 'boundary');
  assert.equal(h.events.length, 0);
  adapter.navigate(h.document, 'slide.next'); // The first slide can still undo its build.
  assert.equal(adapter.navigate(h.document, 'slide.previous'), 'dispatched');
  adapter.navigate(h.document, 'slide.next');
  adapter.navigate(h.document, 'slide.next');
  const count = h.events.length;
  assert.equal(adapter.navigate(h.document, 'slide.next'), 'boundary');
  assert.equal(h.events.length, count);
  assert.deepEqual(h.position, { slide: 2, build: 0 });
});

test('missing controls and unknown commands do not fall back to keyboard or slide jumps', () => {
  const h = nativePlayer();
  assert.equal(adapter.navigate(h.document, 'slide.jump'), 'unavailable');
  delete h.buttons['.punch-viewer-navbar-next'];
  assert.equal(adapter.navigate(h.document, 'slide.next'), 'unavailable');
  assert.equal(h.events.length, 0);
  assert.deepEqual(h.position, { slide: 1, build: 0 });
});

// Exercise the actual isolated-world adapter and MAIN-world hook together.
// Menu creation is deliberately absent: a cold first tap must work without it.
function jumpHarness({ hook = true } = {}) {
  const calls = [], listeners = new Map();
  const slides = ['a', 'b', 'skipped', 'd', 'e'].map(id => ({ id }));
  const model = { ordered: slides, byId: Object.fromEntries(slides.map(slide => [slide.id, slide])) };
  const position = { index: 0 };
  class CustomEvent {
    constructor(type, options) { this.type = type; this.detail = options.detail; }
  }
  const action = {
    metadata: { 'docs-impression-code': 552 },
    isEnabled() { return true; },
    fireAction(index) { calls.push(index); position.index = index; },
  };
  const registry = { renamedActions: { 'viewer-999': action }, duplicateMap: { 'viewer-999': action } };
  const controller = { renamedModel: model, renamedRegistry: registry };
  const option = { getAttribute: key => String(key === 'aria-posinset' ? position.index + 1 : slides.length) };
  const picker = { querySelector: () => option, dispatchEvent: () => assert.fail('Never activate the picker') };
  const select = { renamedElement: picker };
  const navbar = { controller, renamedSelect: select, renamedRegistry: registry };
  function register(source, type, handler) {
    source.renamedListenerMap = { src: source, renamedTypes: { [type]: [{ src: source, type, handler }] } };
  }
  register(picker, 'mousedown', select);
  register(select, 'action', navbar);
  const document = {
    location, defaultView: { CustomEvent },
    querySelector: selector => selector === '.punch-viewer-navbar-page' ? picker : option,
    querySelectorAll: selector => {
      assert.equal(selector, '.punch-viewer-page-wrapper');
      return [cachedPages(page('cached', 1, true), page(slides[position.index].id, position.index + 1))];
    },
    addEventListener(type, callback) {
      if (!listeners.has(type)) listeners.set(type, new Set());
      listeners.get(type).add(callback);
    },
    removeEventListener(type, callback) { listeners.get(type)?.delete(callback); },
    dispatchEvent(event) {
      event.target = this;
      for (const callback of listeners.get(event.type) ?? []) callback(event);
    },
  };
  if (hook) vm.runInNewContext(readFileSync(new URL('../scripts/slides-navigation-hook.js', import.meta.url), 'utf8'),
    { document, location, CustomEvent });
  const jump = (slideId = 'skipped', extra = {}) => adapter.navigate(document, 'slide.goto', { deckId: 'deck-123', slideId, ...extra });
  return { document, calls, jump, action, registry, controller, model, navbar, select, listeners, slides, position };
}

test('first tap jumps once to the stable slide ID without creating a picker, including skipped slides', () => {
  const h = jumpHarness();
  assert.equal(h.jump(), 'dispatched');
  assert.deepEqual(h.calls, [2]);
  assert.equal(adapter.read(h.document, location).slideId, 'skipped');
  assert.equal(h.listeners.get('presenter-pal:slide-goto:result').size, 0);
  assert.equal(h.jump('e'), 'dispatched');
  assert.deepEqual(h.calls, [2, 4]);
});

test('jumps use the live native order after reordering and rediscover replaced registries', () => {
  const h = jumpHarness();
  [h.slides[1], h.slides[2]] = [h.slides[2], h.slides[1]];
  assert.equal(h.jump('skipped', { slideNumber: 3 }), 'dispatched');
  assert.deepEqual(h.calls, [1]);
  h.navbar.renamedRegistry = h.controller.renamedRegistry = { newMap: { newId: h.action } };
  assert.equal(h.jump('e'), 'dispatched');
  assert.deepEqual(h.calls, [1, 4]);
});

test('missing hook, stale IDs, foreign decks and unsupported native actions fail without UI fallback', () => {
  assert.equal(jumpHarness({ hook: false }).jump(), 'unavailable');
  for (const mutate of [
    h => { h.action.metadata['docs-impression-code'] = 553; },
    h => { h.action.isEnabled = () => false; },
    h => { h.registry.renamedActions.other = { ...h.action }; },
    h => { h.navbar.controller = null; },
    h => { h.controller.renamedModel = null; },
    h => { h.model.byId.a = h.slides[1]; },
    h => { h.select.renamedElement = null; },
    h => { h.action.fireAction = () => { throw new Error('Viewer changed'); }; },
  ]) {
    const h = jumpHarness(); mutate(h);
    assert.equal(h.jump(), 'unavailable');
    assert.deepEqual(h.calls, []);
    assert.equal(h.listeners.get('presenter-pal:slide-goto:result').size, 0);
  }
  const h = jumpHarness();
  assert.equal(h.jump('deleted'), 'unavailable');
  assert.equal(h.jump('skipped', { deckId: 'other' }), 'unavailable');
  assert.equal(h.jump('../bad'), 'unavailable');
  assert.deepEqual(h.calls, []);
});

test('discovery ignores accessors and rejects ambiguous live slide orders', () => {
  const h = jumpHarness();
  Object.defineProperty(h.controller, 'getter', { get() { assert.fail('No getter discovery'); } });
  assert.equal(h.jump(), 'dispatched');
  h.controller.anotherModel = { ...h.model, ordered: [h.slides[1], h.slides[0], ...h.slides.slice(2)] };
  // Both orders agree on the current slide but disagree on other membership positions.
  assert.equal(h.jump('e'), 'unavailable');
  assert.deepEqual(h.calls, [2]);
});
