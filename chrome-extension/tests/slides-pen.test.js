import test from 'node:test';
import assert from 'node:assert/strict';
import vm from 'node:vm';
import { readFileSync } from 'node:fs';

const context = vm.createContext({});
vm.runInContext(readFileSync(new URL('../scripts/slides-pen.js', import.meta.url), 'utf8'), context);

function harness(initiallyActive = false) {
  let active = initiallyActive;
  const events = [], actions = [], tasks = new Map();
  const document = { defaultView: { PointerEvent: class {
    constructor(type, init) { Object.assign(this, { type }, init); }
  } } };
  const viewer = { dispatchEvent: ({ type, clientX, clientY, buttons }) => events.push([type, clientX, clientY, buttons]) };
  const toolbar = { getAttribute: () => active ? 'false' : 'true' };
  const erase = { getAttribute: () => null };
  const slide = { getBoundingClientRect: () => ({ left: 100, top: 50, width: 400, height: 200 }) };
  const adapter = {
    readPen: () => ({ document, viewer, slide, toolbar, active, toggle: 'toggle', erase }),
    activate(_document, target) {
      if (target === erase) actions.push('erase');
      else { active = !active; actions.push(active ? 'on' : 'off'); }
    },
  };
  const timers = {
    setTimeout(fn) { const id = Symbol(); tasks.set(id, fn); return id; },
    clearTimeout(id) { tasks.delete(id); },
  };
  const pen = context.PresenterSlidesPen.create({ adapter, timers });
  const state = { mode: 'presenting', slideId: 'slide' };
  const handle = (type, fields = {}) => pen.handle({ type, slideId: 'slide', ...fields }, { document, state });
  return { pen, handle, events, actions, tasks, document, state };
}

test('hover maps to the visible slide; stroke IDs separate strokes and recentering lifts first', () => {
  const h = harness();
  h.handle('pen.update', { x: 0, y: 0 });
  h.handle('pen.update', { x: 0.25, y: 0.5, strokeId: 'one' });
  h.handle('pen.update', { x: 0.5, y: 1, strokeId: 'one' });
  h.handle('pen.update', { x: 0.75, y: 1, strokeId: 'two' });
  h.handle('pen.update', { x: 0.5, y: 0.5 });
  assert.deepEqual(h.actions, ['on']);
  assert.deepEqual(h.events, [
    ['pointermove', 100, 50, 0],
    ['pointerdown', 200, 150, 1],
    ['pointermove', 200, 150, 1],
    ['pointermove', 300, 250, 1],
    ['pointerleave', 300, 250, 0],
    ['pointerdown', 400, 250, 1],
    ['pointermove', 400, 250, 1],
    ['pointerleave', 400, 250, 0],
    ['pointermove', 300, 150, 0],
  ]);
  assert.equal(h.tasks.size, 1);
});

test('erase acts only on the current slide and timeout restores the previous tool', () => {
  const h = harness();
  h.handle('pen.update', { x: 0.5, y: 0.5, strokeId: 'one' });
  h.handle('pen.erase', { slideId: 'previous' });
  assert.deepEqual(h.actions, ['on']);
  h.handle('pen.erase');
  assert.deepEqual(h.actions, ['on', 'erase']);
  assert.equal(h.events.at(-1)[0], 'pointerleave');
  [...h.tasks.values()][0]();
  assert.deepEqual(h.actions, ['on', 'erase', 'off']);
  assert.equal(h.tasks.size, 0);
});

test('a slide change hides the remote cursor and preserves a pen enabled by the desktop', () => {
  const h = harness(true);
  h.handle('pen.update', { x: 0.5, y: 0.5 });
  h.pen.observe(h.document, { ...h.state, slideId: 'next' });
  assert.equal(h.events.at(-1)[0], 'pointerleave');
  assert.deepEqual(h.actions, []);
  assert.equal(h.tasks.size, 0);
});
