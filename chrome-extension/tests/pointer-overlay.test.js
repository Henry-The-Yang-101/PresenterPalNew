import test from 'node:test';
import assert from 'node:assert/strict';
import vm from 'node:vm';
import { readFileSync } from 'node:fs';

function harness({ context = true } = {}) {
  const body = hostElement('body'), fullscreen = hostElement('fullscreen');
  const created = [], dots = [], canvases = [];
  const document = { body, documentElement: hostElement('html'), fullscreenElement: null,
    defaultView: { innerWidth: 1000, innerHeight: 500, devicePixelRatio: 2 },
    createElement(tag) {
      const el = tag === 'canvas' ? canvasElement() : hostElement(tag);
      el.remove = () => { el.parentNode = null; };
      created.push(el); (tag === 'canvas' ? canvases : dots).push(el);
      return el;
    } };
  function hostElement(name) {
    return { name, style: {}, parentNode: null,
      appendChild(child) { child.parentNode = this; },
      insertBefore(child, ref) { child.parentNode = this; child.before = ref; } };
  }
  function canvasElement() {
    const el = hostElement('canvas'), calls = [], gradients = [], ctx = { calls, gradients };
    for (const m of ['clearRect', 'beginPath', 'moveTo', 'quadraticCurveTo', 'lineTo', 'arc', 'closePath', 'stroke', 'fill', 'setTransform']) {
      ctx[m] = (...args) => calls.push({ m, args, lineWidth: ctx.lineWidth, globalAlpha: ctx.globalAlpha, fillStyle: ctx.fillStyle });
    }
    ctx.createLinearGradient = (...args) => {
      const g = { args, stops: [], addColorStop: (o, c) => g.stops.push([o, c]) };
      gradients.push(g); return g;
    };
    el.getContext = () => (context ? ctx : null);
    el.ctx = ctx;
    return el;
  }
  let now = 0, next = 0, rafNext = 0; const timeouts = new Map(), frames = new Map();
  const timers = {
    setTimeout: (fn, delay) => { timeouts.set(++next, { fn, at: now + delay }); return next; },
    clearTimeout: id => timeouts.delete(id),
  };
  const raf = fn => { frames.set(++rafNext, fn); return rafNext; };
  const cancelRaf = id => frames.delete(id);
  const sandbox = { globalThis: {} }; sandbox.globalThis = sandbox;
  vm.runInNewContext(readFileSync(new URL('../scripts/pointer-overlay.js', import.meta.url), 'utf8'), sandbox);
  const overlay = sandbox.PresenterPointerOverlay.create({ document, timers, hideAfterMillis: 500,
    trailMillis: 350, raf, cancelRaf, now: () => now });
  const tick = ms => { now += ms; for (const [id, t] of [...timeouts]) if (t.at <= now) { timeouts.delete(id); t.fn(); } };
  // Runs the pending animation frame, if any.
  const frame = () => { const [id, fn] = [...frames][0] ?? []; if (fn) { frames.delete(id); fn(); } };
  return { overlay, document, body, fullscreen, tick, frame, frames, created, dots, canvases,
    get dot() { return dots[0]; }, get canvas() { return canvases[0]; },
    valid: sandbox.PresenterPointerOverlay.valid };
}
const update = { x: 0.5, y: 0.25, color: '#EA4D47' };

test('dot style follows the update, is click-through, and moves in place', () => {
  const h = harness();
  h.overlay.show(update);
  assert.equal(h.dot.parentNode, h.body);
  assert.equal(h.dot.style.left, '50%'); assert.equal(h.dot.style.top, '25%');
  assert.equal(h.dot.style.backgroundColor, '#EA4D47');
  assert.equal(h.dot.style.pointerEvents, 'none');
  h.overlay.show({ x: 1, y: 0, color: '#4A4AFF' });
  assert.equal(h.dot.style.left, '100%'); assert.equal(h.dot.style.backgroundColor, '#4A4AFF');
});

test('silence hides the dot and every update postpones that', () => {
  const h = harness();
  h.overlay.show(update); h.tick(400);
  h.overlay.show(update); h.tick(400);
  assert.equal(h.dot.parentNode, h.body);
  h.tick(100);
  assert.equal(h.dot.parentNode, null);
  h.overlay.show(update);
  assert.notEqual(h.dots[1].parentNode, null);
  h.overlay.stop();
  assert.equal(h.dots[1].parentNode, null);
});

test('fullscreen moves the dot into the fullscreen element', () => {
  const h = harness();
  h.overlay.show(update);
  h.document.fullscreenElement = h.fullscreen;
  h.overlay.show(update);
  assert.equal(h.dot.parentNode, h.fullscreen);
});

test('out-of-range positions, bad colours and junk are ignored', () => {
  const h = harness();
  for (const bad of [null, {}, { ...update, x: 1.1 }, { ...update, y: -0.1 }, { ...update, x: NaN },
    { ...update, color: 'red' }, { ...update, color: 'url(javascript:alert(1))' },
    { ...update, size: 7 }, { ...update, size: 65 }, { ...update, size: 22.5 }, { ...update, size: '30px' }]) {
    h.overlay.show(bad);
    assert.equal(h.valid(bad), false);
  }
  assert.equal(h.created.length, 0);
});

test('dot size follows the update and defaults when the phone omits it', () => {
  const h = harness();
  h.overlay.show(update);
  assert.equal(h.dot.style.width, '22px'); assert.equal(h.dot.style.height, '22px');
  h.overlay.show({ ...update, size: 48 });
  assert.equal(h.dot.style.width, '48px'); assert.equal(h.dot.style.height, '48px');
  assert.match(h.dot.style.boxShadow, /^0 0 48px 16px /);
  h.overlay.show({ ...update, size: 8 });
  assert.equal(h.dot.style.width, '8px');
});

test('first update creates a click-through canvas in body, below the dot', () => {
  const h = harness();
  h.overlay.show(update);
  assert.equal(h.canvas.parentNode, h.body);
  assert.equal(h.canvas.before, h.dot);
  assert.equal(h.canvas.style.pointerEvents, 'none'); assert.equal(h.canvas.style.position, 'fixed');
  assert.ok(Number(h.canvas.style.zIndex) < Number(h.dot.style.zIndex));
  assert.equal(h.frames.size, 1);
  assert.doesNotMatch(h.dot.style.transition, /left|top/);
});

test('a frame fills one gradient ribbon per colour run', () => {
  const h = harness();
  h.overlay.show(update); h.tick(30);
  h.overlay.show({ ...update, x: 0.55 }); h.tick(30);
  h.overlay.show({ ...update, x: 0.6 });
  h.frame();
  const calls = h.canvas.ctx.calls;
  assert.equal(calls.filter(c => c.m === 'fill').length, 1);
  assert.equal(calls.filter(c => c.m === 'stroke').length, 0);
  assert.equal(calls.filter(c => c.m === 'closePath').length, 1);
  assert.ok(calls.some(c => c.m === 'quadraticCurveTo') && calls.some(c => c.m === 'arc'));
  assert.deepEqual(h.canvas.ctx.gradients.map(g => g.stops), [[[0, 'rgba(234,77,71,0)'], [1, 'rgba(234,77,71,0.6)']]]);
  assert.equal(calls.find(c => c.m === 'fill').globalAlpha, 1);
  assert.deepEqual(calls.find(c => c.m === 'setTransform').args, [2, 0, 0, 2, 0, 0]);
  assert.equal(h.canvas.width, 2000); assert.equal(h.canvas.height, 1000);
  assert.equal(h.frames.size, 1);
});

test('each colour run gets its own filled shape', () => {
  const h = harness();
  h.overlay.show(update); h.tick(30);
  h.overlay.show({ ...update, x: 0.55 }); h.tick(30);
  h.overlay.show({ ...update, x: 0.6, color: '#4A4AFF' }); h.tick(30);
  h.overlay.show({ ...update, x: 0.65, color: '#4A4AFF' });
  h.frame();
  assert.equal(h.canvas.ctx.calls.filter(c => c.m === 'fill').length, 2);
  assert.equal(h.canvas.ctx.calls.filter(c => c.m === 'stroke').length, 0);
  assert.deepEqual(h.canvas.ctx.gradients.map(g => g.stops[1][1]), ['rgba(234,77,71,0.6)', 'rgba(74,74,255,0.6)']);
});

test('repeated identical updates add no points and let the loop stop', () => {
  const h = harness();
  h.overlay.show(update); h.tick(30);
  h.overlay.show({ ...update, x: 0.55 });
  for (let i = 0; i < 6; i++) { h.tick(200); h.overlay.show({ ...update, x: 0.55 }); }
  h.frame(); // now 1200 ms later: both points expired or lone
  assert.equal(h.canvas.ctx.calls.at(-1).m, 'clearRect');
  assert.equal(h.frames.size, 0);
  h.tick(200); h.overlay.show({ ...update, x: 0.55 });
  assert.equal(h.frames.size, 0);
  assert.equal(h.dot.parentNode, h.body); // repeats keep resetting the hide timer
  h.overlay.show({ ...update, x: 0.56 });
  assert.equal(h.frames.size, 1);
});

test('a size or colour change at the same position is a new point', () => {
  const h = harness();
  h.overlay.show(update); h.tick(30);
  h.overlay.show({ ...update, size: 30 }); h.tick(30);
  h.overlay.show({ ...update, size: 30, color: '#4A4AFF' });
  h.frame();
  assert.equal(h.canvas.ctx.calls.filter(c => c.m === 'fill').length, 2);
});

test('old points are dropped and the loop stops once all expire', () => {
  const h = harness();
  h.overlay.show(update); h.tick(30);
  h.overlay.show({ ...update, x: 0.6 }); h.tick(30);
  h.overlay.show({ ...update, x: 0.7 });
  h.tick(330); // the first two points are now older than 350 ms
  h.frame();
  assert.equal(h.canvas.ctx.calls.filter(c => c.m === 'fill').length, 0);
  assert.equal(h.canvas.ctx.calls.at(-1).m, 'clearRect');
  assert.equal(h.frames.size, 0);
  h.overlay.show(update);
  assert.equal(h.frames.size, 1);
});

test('a big jump restarts the trail instead of streaking across', () => {
  const h = harness();
  h.overlay.show({ ...update, x: 0.1, y: 0.1 }); h.tick(30);
  h.overlay.show({ ...update, x: 0.15, y: 0.1 }); h.tick(30);
  h.overlay.show({ ...update, x: 0.9, y: 0.9 });
  h.frame();
  assert.equal(h.canvas.ctx.calls.filter(c => c.m === 'fill').length, 0);
  h.tick(30);
  h.overlay.show({ ...update, x: 0.92, y: 0.9 });
  h.frame();
  const fills = h.canvas.ctx.calls.filter(c => c.m === 'fill');
  assert.equal(fills.length, 1);
  assert.deepEqual(h.canvas.ctx.gradients.at(-1).args.slice(0, 2), [0.9 * 1000, 0.9 * 500]);
});

test('fullscreen moves the canvas into the fullscreen element', () => {
  const h = harness();
  h.overlay.show(update);
  h.document.fullscreenElement = h.fullscreen;
  h.overlay.show(update);
  assert.equal(h.canvas.parentNode, h.fullscreen);
  assert.equal(h.canvas.before, h.dot);
});

test('hide, stop and silence remove the canvas and cancel the frame', () => {
  const h = harness();
  h.overlay.show(update);
  h.overlay.hide();
  assert.equal(h.canvas.parentNode, null); assert.equal(h.frames.size, 0);
  h.overlay.show(update);
  h.overlay.stop();
  assert.equal(h.canvases[1].parentNode, null); assert.equal(h.frames.size, 0);
  h.overlay.show(update);
  assert.equal(h.frames.size, 1);
  h.tick(500);
  assert.equal(h.canvases[2].parentNode, null); assert.equal(h.frames.size, 0);
});

test('invalid updates add no points and create no canvas', () => {
  const h = harness();
  h.overlay.show({ ...update, x: 2 });
  assert.equal(h.canvases.length, 0); assert.equal(h.frames.size, 0);
  h.overlay.show(update);
  h.overlay.show({ ...update, color: 'red' });
  h.frame();
  assert.equal(h.canvas.ctx.calls.filter(c => c.m === 'fill').length, 0);
});

test('without a 2d context the dot still works', () => {
  const h = harness({ context: false });
  h.overlay.show(update); h.overlay.show({ ...update, x: 0.6 });
  assert.equal(h.dot.parentNode, h.body);
  assert.equal(h.dot.style.left, '60%');
  assert.equal(h.frames.size, 0);
  assert.equal(h.canvas.parentNode, null);
});
