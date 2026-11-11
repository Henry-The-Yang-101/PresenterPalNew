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
function doc(number, wrappers) {
  const option = {getAttribute: name => name === 'aria-posinset' ? String(number) : '5'};
  return {querySelector: () => option, querySelectorAll: () => wrappers.map(([id,n,hidden])=>({
    style: {display:hidden?'none':''}, getAttribute:()=>null,
    querySelector:()=>({getAttribute:()=>`Slide ${n} of 5: Title`}), querySelectorAll:()=>[{id}],
  }))};
}
test('active-slide identity agrees with navbar during overlapping slide transitions',()=>{
  const current = adapter.readPresentation(doc(3,[['old',2],['current',3]]),location);
  assert.equal(current.state.slideId,'current'); assert.equal(current.state.slideNumber,3);
  assert.equal(current.surface.querySelectorAll('svg > g[id]')[0].id, 'current');
  assert.equal(adapter.read(doc(3,[['a',3],['b',3]]),location),null);
  assert.equal(adapter.read(doc(3,[['old',2]]),location),null);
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

test('direct selection uses the native picker, including skipped slides, without next/previous loops', () => {
  const document = doc(1, [['a', 1]]);
  document.location = location;
  document.defaultView = {};
  const originalQuery = document.querySelector, originalAll = document.querySelectorAll;
  const events = [];
  const options = Array.from({length: 5}, (_, index) => ({dispatchEvent: event => events.push([index + 1, event.type])}));
  const picker = {getAttribute: () => 'false', dispatchEvent: event => events.push(['picker', event.type])};
  document.querySelector = selector => selector === '.punch-viewer-navbar-page' ? picker : originalQuery(selector);
  document.querySelectorAll = selector => selector.includes('menuitemradio') ? options : originalAll(selector);
  assert.equal(adapter.navigate(document, 'slide.goto', {deckId: 'deck-123', slideId: 'target', slideNumber: 5}), 'dispatched');
  assert.deepEqual(events, [['picker', 'mousedown'], ['picker', 'mouseup'], ['picker', 'click'], [5, 'mousedown'], [5, 'mouseup'], [5, 'click']]);
  events.length = 0;
  for (const target of [{deckId: 'other', slideId: 'target', slideNumber: 2}, {deckId: 'deck-123', slideId: 'target', slideNumber: 6}]) {
    assert.equal(adapter.navigate(document, 'slide.goto', target), 'unavailable');
  }
  assert.equal(events.length, 0);
});
