import test from 'node:test';
import assert from 'node:assert/strict';
import vm from 'node:vm';
import { readFileSync } from 'node:fs';

const context = vm.createContext({});
vm.runInContext(readFileSync(new URL('../scripts/pen-overlay.js', import.meta.url), 'utf8'), context);

class Element {
  style = {};
  attributes = new Map();
  children = [];
  setAttribute(name, value) { this.attributes.set(name, value); }
  getAttribute(name) { return this.attributes.get(name); }
  appendChild(node) {
    node.remove();
    node.parentNode = this;
    this.children.push(node);
  }
  append(...nodes) { for (const node of nodes) this.appendChild(node); }
  remove() {
    if (this.parentNode) this.parentNode.children.splice(this.parentNode.children.indexOf(this), 1);
    this.parentNode = undefined;
  }
  replaceChildren() { for (const node of [...this.children]) node.remove(); }
}

function harness() {
  const document = { createElement: () => new Element(), createElementNS: () => new Element() };
  const surface = new Element();
  const presentation = { document, surface, state: { mode: 'presenting', deckId: 'deck', slideId: 'slide' } };
  const tasks = new Map();
  const pen = context.PresenterPenOverlay.create({ timers: {
    setTimeout(fn) { const id = Symbol(); tasks.set(id, fn); return id; },
    clearTimeout(id) { tasks.delete(id); },
  } });
  const handle = (type, fields = {}, current = presentation) =>
    pen.handle({ type, slideId: current.state.slideId, ...fields }, current);
  const move = (x, y, strokeId, current) => handle('pen.update', { x, y, strokeId }, current);
  const ink = (current = presentation) => current.surface.children[0]?.children[0];
  return { pen, handle, move, ink, tasks, presentation, surface };
}

test('hover passes input through and only held samples add ink', () => {
  const h = harness();
  h.move(0.25, 0.75);
  const [root] = h.surface.children;
  const [ink, cursor] = root.children;
  assert.equal(root.style.pointerEvents, 'none');
  assert.equal(ink.getAttribute('viewBox'), '0 0 1 1');
  assert.equal(ink.children.length, 0);
  assert.equal(cursor.style.left, '25%');
  assert.equal(cursor.style.top, '75%');
  h.move(0.25, 0.75, 'one');
  h.move(0.5, 0.25, 'one');
  h.move(0.9, 0.9);
  h.move(0.2, 0.2, 'two');
  assert.deepEqual(ink.children.map(path => path.getAttribute('d')), [
    'M 0.25000 0.75000 l 0 0 L 0.50000 0.25000',
    'M 0.20000 0.20000 l 0 0',
  ]);
  h.handle('pen.stop');
  assert.equal(cursor.hidden, true);
  assert.equal(ink.children.length, 2);
  assert.equal(h.tasks.size, 0);
});

test('ink follows the slide across wrapper replacements and Erase all clears only the current slide', () => {
  const h = harness();
  h.move(0.5, 0.5, 'one');
  const ink = h.ink();
  const next = { ...h.presentation, surface: new Element(), state: { ...h.presentation.state, slideId: 'next' } };
  h.pen.observe(next);
  assert.equal(h.surface.children.length, 0);
  h.move(0.2, 0.7, 'two', next);
  h.handle('pen.erase', { slideId: 'slide' }, next);
  assert.equal(next.surface.children[0].children[0].children.length, 1);
  h.handle('pen.erase', {}, next);
  assert.equal(next.surface.children[0].children[0].children.length, 0);
  const replacement = { ...h.presentation, surface: new Element() };
  h.pen.observe(replacement);
  assert.equal(replacement.surface.children[0].children[0], ink);
  assert.equal(ink.children.length, 1);
  h.pen.observe(null);
  assert.equal(replacement.surface.children.length, 0);
  h.pen.observe(h.presentation);
  assert.equal(h.surface.children.length, 0);
});

test('a timed-out hold cannot join old ink to the next position', () => {
  const h = harness();
  h.move(0.1, 0.1, 'one');
  [...h.tasks.values()][0]();
  assert.equal(h.surface.children[0].children[1].hidden, true);
  h.move(0.9, 0.9, 'one');
  assert.deepEqual(h.ink().children.map(path => path.getAttribute('d')), [
    'M 0.10000 0.10000 l 0 0',
    'M 0.90000 0.90000 l 0 0',
  ]);
});

test('a new color changes the cursor and preserves the color of existing strokes', () => {
  const h = harness();
  h.handle('pen.update', { x: 0.25, y: 0.75, strokeId: 'blue', color: '#4A4AFF' });
  h.handle('pen.update', { x: 0.5, y: 0.5, color: '#92FF5A' });
  assert.equal(h.surface.children[0].children[1].style.backgroundColor, '#92FF5A');
  h.handle('pen.update', { x: 0.5, y: 0.5, strokeId: 'green', color: '#92FF5A' });
  h.handle('pen.update', { x: 0.75, y: 0.25, strokeId: 'default', color: 'invalid' });
  assert.deepEqual(h.ink().children.map(path => path.getAttribute('stroke')), ['#4A4AFF', '#92FF5A', '#EA4D47']);
});

test('undo removes the latest stroke as one operation, including split paths', () => {
  const h = harness();
  h.move(0.1, 0.1, 'first');
  for (let i = 0; i < 260; i++) {
    const x = i / 260;
    h.move(x, 1 - x, 'long');
  }
  assert.equal(h.ink().children.length, 3);
  h.handle('pen.undo');
  assert.equal(h.ink().children.length, 1);
  h.handle('pen.undo');
  assert.equal(h.ink()?.children.length ?? 0, 0);
  h.handle('pen.undo');
  assert.equal(h.ink()?.children.length ?? 0, 0);
});

test('undo restores the latest erase and history remains isolated per slide', () => {
  const h = harness();
  h.move(0.1, 0.1, 'first');
  h.move(0.2, 0.2, 'second');
  h.handle('pen.erase');
  assert.equal(h.ink().children.length, 0);
  h.handle('pen.undo');
  assert.equal(h.ink().children.length, 2);

  const next = { ...h.presentation, surface: new Element(), state: { ...h.presentation.state, slideId: 'next' } };
  h.pen.observe(next);
  h.move(0.8, 0.8, 'next-stroke', next);
  h.handle('pen.undo', {}, next);
  assert.equal(h.ink(next)?.children.length ?? 0, 0);
  h.pen.observe(h.presentation);
  assert.equal(h.ink().children.length, 2);
});
