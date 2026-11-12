import test from 'node:test';
import assert from 'node:assert/strict';
import vm from 'node:vm';
import { readFileSync } from 'node:fs';

function harness() {
  const body = hostElement('body'), fullscreen = hostElement('fullscreen');
  const document = { body, documentElement: hostElement('html'), fullscreenElement: null,
    createElement: () => { const el = hostElement('dot'); el.remove = () => { el.parentNode = null; }; return el; } };
  function hostElement(name) {
    return { name, style: {}, parentNode: null, appendChild(child) { child.parentNode = this; } };
  }
  let now = 0, next = 0; const timeouts = new Map();
  const timers = {
    setTimeout: (fn, delay) => { timeouts.set(++next, { fn, at: now + delay }); return next; },
    clearTimeout: id => timeouts.delete(id),
  };
  const sandbox = { globalThis: {} }; sandbox.globalThis = sandbox;
  vm.runInNewContext(readFileSync(new URL('../scripts/pointer-overlay.js', import.meta.url), 'utf8'), sandbox);
  const overlay = sandbox.PresenterPointerOverlay.create({ document, timers, hideAfterMillis: 500 });
  const tick = ms => { now += ms; for (const [id, t] of [...timeouts]) if (t.at <= now) { timeouts.delete(id); t.fn(); } };
  return { overlay, document, body, fullscreen, tick, valid: sandbox.PresenterPointerOverlay.valid };
}
const update = { x: 0.5, y: 0.25, color: '#EA4D47' };

test('dot style follows the update, is click-through, and moves in place', () => {
  const h = harness(); let created = null;
  const create = h.document.createElement;
  h.document.createElement = () => (created = create());
  h.overlay.show(update);
  assert.equal(created.parentNode, h.body);
  assert.equal(created.style.left, '50%'); assert.equal(created.style.top, '25%');
  assert.equal(created.style.backgroundColor, '#EA4D47');
  assert.equal(created.style.pointerEvents, 'none');
  h.overlay.show({ x: 1, y: 0, color: '#4A4AFF' });
  assert.equal(created.style.left, '100%'); assert.equal(created.style.backgroundColor, '#4A4AFF');
});

test('silence hides the dot and every update postpones that', () => {
  const h = harness(); let created = null;
  const create = h.document.createElement;
  h.document.createElement = () => (created = create());
  h.overlay.show(update); h.tick(400);
  h.overlay.show(update); h.tick(400);
  assert.equal(created.parentNode, h.body);
  h.tick(100);
  assert.equal(created.parentNode, null);
  h.overlay.show(update);
  assert.notEqual(created.parentNode, null);
  h.overlay.stop();
  assert.equal(created.parentNode, null);
});

test('fullscreen moves the dot into the fullscreen element', () => {
  const h = harness(); let created = null;
  const create = h.document.createElement;
  h.document.createElement = () => (created = create());
  h.overlay.show(update);
  h.document.fullscreenElement = h.fullscreen;
  h.overlay.show(update);
  assert.equal(created.parentNode, h.fullscreen);
});

test('out-of-range positions, bad colours and junk are ignored', () => {
  const h = harness(); let created = null;
  const create = h.document.createElement;
  h.document.createElement = () => (created = create());
  for (const bad of [null, {}, { ...update, x: 1.1 }, { ...update, y: -0.1 }, { ...update, x: NaN },
    { ...update, color: 'red' }, { ...update, color: 'url(javascript:alert(1))' },
    { ...update, size: 7 }, { ...update, size: 65 }, { ...update, size: 22.5 }, { ...update, size: '30px' }]) {
    h.overlay.show(bad);
    assert.equal(h.valid(bad), false);
  }
  assert.equal(created, null);
});

test('dot size follows the update and defaults when the phone omits it', () => {
  const h = harness(); let created = null;
  const create = h.document.createElement;
  h.document.createElement = () => (created = create());
  h.overlay.show(update);
  assert.equal(created.style.width, '22px'); assert.equal(created.style.height, '22px');
  h.overlay.show({ ...update, size: 48 });
  assert.equal(created.style.width, '48px'); assert.equal(created.style.height, '48px');
  assert.match(created.style.boxShadow, /^0 0 48px 16px /);
  h.overlay.show({ ...update, size: 8 });
  assert.equal(created.style.width, '8px');
});
