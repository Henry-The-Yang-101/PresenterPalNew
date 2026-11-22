import test from 'node:test';
import assert from 'node:assert/strict';
import vm from 'node:vm';
import { readFileSync } from 'node:fs';
function context() {
  const result = vm.createContext({ URL, AbortController, DOMException, crypto, setTimeout, clearTimeout, console: { debug() {}, info() {} }, atob });
  vm.runInContext(readFileSync(new URL('../scripts/svg-previews.js', import.meta.url), 'utf8'), result);
  return result.PresenterSvgPreviews;
}
const api = context(), settle = () => new Promise(resolve => setImmediate(resolve));
function filmstripDocument(id = 'a') {
  const background = { localName: 'path', getBBox: () => ({ x: 0, y: 0, width: 365760, height: 205740 }) };
  const root = { outerHTML: '<svg/>', isConnected: true, querySelectorAll: () => [{ id: 'filmstrip-slide-0-' + id, firstElementChild: background }] };
  const thumb = { getAttribute: () => id, querySelector: () => root };
  return { root, document: { baseURI: 'https://docs.google.com/presentation/d/deck/edit', querySelectorAll: () => [thumb], defaultView: { getComputedStyle() {} } } };
}
const job = id => ({ requestId: id, slideId: 'a', deckId: 'deck', controller: new AbortController() });
test('only incompatible renderer adapters produce the SVG-renderer-unavailable signal', async () => {
  for (const code of ['UNSUPPORTED_CONTROLLER', 'AMBIGUOUS_CONTROLLER', 'UNSUPPORTED_THUMBNAIL',
    'FILMSTRIP_UNAVAILABLE', 'CONTROLLER_INITIALIZING', 'CONTROLLER_MISSING', 'HOOK_TIMEOUT', 'RENDER_TIMEOUT', 'THUMBNAILS_MISSING', undefined]) {
    const messages = [], previews = new api.Previews({ send: message => messages.push(message) });
    previews.render = async () => { throw Object.assign(new Error('Cannot render'), { code }); };
    previews.handle({ type: 'preview.request', requestId: 'request', slideId: 'a', deckId: 'deck' });
    await settle();
    const unavailable = ['UNSUPPORTED_CONTROLLER', 'AMBIGUOUS_CONTROLLER', 'UNSUPPORTED_THUMBNAIL'].includes(code);
    assert.equal(messages[0].code, unavailable ? 'SVG_RENDERER_UNAVAILABLE' : code);
    assert.equal(messages[0].error.startsWith('SVG renderer unavailable:'), unavailable);
    previews.stop();
  }
});
test('filmstrip uses full authored page bounds instead of the rounded thumbnail viewport', () => {
  const h = filmstripDocument(), source = api.filmstrip(h.document, 'a');
  assert.equal(source.root, h.root); assert.equal(source.box.width / source.box.height, 16 / 9);
  assert.throws(() => api.filmstrip(h.document, 'unmaterialized'), /not currently materialized/);
});
test('direct filmstrip rendering packages resources at slide geometry without creating a viewer', async () => {
  const h = filmstripDocument(), attributes = new Map(), calls = [];
  const copy = { setAttribute: (key, value) => attributes.set(key, value), querySelectorAll: () => [], querySelector: () => false };
  const previews = new api.Previews({ document: h.document, send() {}, renderer: {
    snapshot: (root, style, contentId) => { assert.equal(contentId, 'filmstrip-slide-0-a'); return copy; }, posters() {},
    Packager: class { async inline() { calls.push('resources'); } async fonts() { calls.push('fonts'); } },
    rasterize: async value => { assert.equal(value, copy); return { dataUrl: 'webp', width: 800, height: 450 }; },
  } });
  previews.materialize = async () => calls.push('validated');
  const result = await previews.render(job('request'));
  assert.equal(result.source, 'filmstrip'); assert.equal(attributes.get('viewBox'), '0 0 365760 205740');
  assert.deepEqual(calls, ['validated', 'fonts', 'resources']);
});
test('revision snapshots scope clones to the authored slide group before caching', async () => {
  const h = filmstripDocument(), ids = [];
  const previews = new api.Previews({ document: h.document, send() {}, renderer: {
    snapshot: (root, style, contentId) => { ids.push(contentId); return { outerHTML: '<svg/>' }; },
  } });
  await previews.captureFilmstrip(new AbortController().signal);
  assert.deepEqual(ids, ['filmstrip-slide-0-a']); assert.equal(previews.snapshots.get('a').snapshot, true);
});
test('unavailable font/image bytes report the failure without creating a viewer', async () => {
  const h = filmstripDocument(), messages = [];
  h.document.createElement = () => assert.fail('Preview preparation must not create an iframe');
  const previews = new api.Previews({ document: h.document, send: message => messages.push(message) });
  previews.materialize = async () => {};
  previews.package = async () => { throw new Error('Font has no embeddable bytes'); };
  previews.handle({ type: 'preview.request', requestId: 'request', slideId: 'a', deckId: 'deck' });
  await settle();
  assert.equal(messages.length, 1);
  assert.equal(messages[0].type, 'preview');
  assert.match(messages[0].error, /Static SVG preview unavailable: Font has no embeddable bytes/);
  assert.equal(previews.job, null);
  previews.stop();
});
test('a missing slide reports materialization failure without creating a viewer', async () => {
  const previews = new api.Previews({ document: {
    querySelectorAll: () => [], createElement: () => assert.fail('Must not create an iframe'),
  }, send() {} });
  previews.materialize = async () => {};
  await assert.rejects(previews.render(job('missing')), /filmstrip did not materialize/);
});
test('cancellation rejects resources; stale chunks cannot complete another job', async () => {
  const messages = [], previews = new api.Previews({ send: message => messages.push(message) });
  previews.render = value => previews.read('https://docs.google.com/slides-images/a', value);
  previews.handle({ type: 'preview.request', requestId: 'old', slideId: 'a', deckId: 'deck' });
  const asset = messages[0]; assert.equal(asset.type, 'preview.asset');
  previews.handle({ type: 'preview.cancel', requestId: 'old' }); await settle();
  previews.handle({ type: 'preview.asset.result', requestId: 'old', assetId: asset.assetId, data: btoa('stale'), done: true });
  assert.equal(previews.assets.size, 0); assert.equal(messages.filter(m => m.type === 'preview').length, 0);
  previews.stop();
});
test('replacing an in-progress request cannot publish its late image or error', async () => {
  const messages = [], previews = new api.Previews({ send: message => messages.push(message) }), resolves = [];
  previews.render = () => new Promise(resolve => resolves.push(resolve));
  previews.handle({ type: 'preview.request', requestId: 'old', slideId: 'a', deckId: 'deck' });
  previews.handle({ type: 'preview.request', requestId: 'new', slideId: 'a', deckId: 'deck' });
  resolves[0]({ dataUrl: 'old' }); resolves[1]({ dataUrl: 'new' }); await settle();
  assert.deepEqual(messages.map(m => m.requestId), ['new']); previews.stop();
});
test('asset chunks assemble only for their active preview request', async () => {
  const messages = [], previews = new api.Previews({ send: message => messages.push(message) });
  const request = job('active'); previews.job = request;
  const pending = previews.read('https://fonts.gstatic.com/font.woff2', request);
  const asset = messages[0];
  const deliver = patch => previews.handle({ type: 'preview.asset.result', requestId: 'active',
    assetId: asset.assetId, typeHint: 'font/woff2', data: btoa('ab'), done: false, ...patch });
  deliver({ requestId: 'stale', done: true });
  deliver({ assetId: 'unrelated', done: true });
  deliver({}); deliver({ data: btoa('cd'), done: true });
  const result = await pending;
  assert.equal(result.type, 'font/woff2');
  assert.deepEqual(Array.from(result.bytes), [97, 98, 99, 100]);
  assert.equal(previews.assets.size, 0); previews.stop();
});
test('cached slide SVGs are reused within a revision and discarded after an edit or stop', async () => {
  const previews = new api.Previews({ send() {} }); let rendered = 0;
  previews.render = async () => {
    if (!previews.snapshots.has('a')) {
      rendered++; previews.snapshots.set('a', { chars: 10 }); previews.snapshotChars = 10;
    }
    previews.hasWarmed = true;
    return { dataUrl: 'webp' };
  };
  const request = async revision => {
    previews.handle({ type: 'preview.request', requestId: revision, revision, slideId: 'a', deckId: 'deck' });
    await settle();
  };
  await request('first'); await request('first'); assert.equal(rendered, 1);
  await request('edited'); assert.equal(rendered, 2); assert.equal(previews.snapshotChars, 10);
  previews.stop(); assert.equal(previews.snapshots.size, 0); assert.equal(previews.snapshotChars, 0);
  assert.equal(previews.hasWarmed, false);
  await request('edited'); assert.equal(rendered, 3); previews.stop();
});
test('local filesystem reads are scoped to the current document image directory', async () => {
  for (const value of ['filesystem:https://docs.google.com/persistent/docs/documents/other/image/a', 'filesystem:https://evil.example/persistent/docs/documents/deck/image/a', 'filesystem:https://docs.google.com/persistent/docs/documents/deck/image/../../other/image/a']) {
    await assert.rejects(api.readLocalResource(value, 'deck', new AbortController().signal), /Unsupported local/);
  }
});
test('local font and image directories cannot cross scopes or traverse encoded path separators', async () => {
  const base = 'filesystem:https://docs.google.com/persistent/docs/';
  for (const [url, kind] of [[base + 'fonts/Pacifico.ttf', 'image'], [base + 'documents/deck/image/a', 'font'],
    [base + 'fonts/../private/a', 'font'], [base + 'fonts/%2F..%2Fprivate', 'font'], [base + 'fonts/a?other=1', 'font'],
    [base + 'documents/deck/image/%2F..%2Fprivate', 'image']]) {
    await assert.rejects(api.readLocalResource(url, 'deck', new AbortController().signal, kind), /Unsupported local/);
  }
});
test('pairing preloads thumbnails before previews and does not repeat for later edits', async () => {
  const h = filmstripDocument(), later = filmstripDocument('later'), messages = [];
  const visible = h.document.querySelectorAll(); h.document.querySelectorAll = () => visible;
  const previews = new api.Previews({ document: h.document, send: message => messages.push(message) });
  let finish, calls = 0, packaged = 0;
  previews.renderFilmstrip = () => {
    calls++;
    return new Promise(resolve => { finish = () => { visible.push(...later.document.querySelectorAll()); resolve(); }; });
  };
  previews.package = async source => { packaged++; assert.equal(source.root, later.root); return { width: 1600, height: 900 }; };
  previews.materialize = async () => { assert.equal(calls, 1); assert.ok(visible.includes(later.document.querySelectorAll()[0])); };
  previews.handle({ type: 'editor.config', enabled: true });
  previews.handle({ type: 'editor.config', enabled: true });
  assert.equal(calls, 1); assert.equal(api.materializing, true);
  // A phone that pairs quickly joins the startup task, never a partial SVG.
  const rendering = previews.render({ ...job('request'), slideId: 'later' });
  await settle(); assert.equal(packaged, 0); assert.equal(previews.snapshots.size, 0);
  finish(); await rendering;
  assert.equal(packaged, 1); assert.equal(api.materializing, false);
  assert.equal(messages.filter(m => m.type === 'preview.warmed').length, 1);
  previews.clearSnapshots(); // A later saved revision does not repeat startup work.
  previews.handle({ type: 'editor.config', enabled: true });
  assert.equal(calls, 1); previews.stop();
});
test('ending pairing cancels startup rendering and a new session can preload again', async () => {
  const messages = [], previews = new api.Previews({ send: message => messages.push(message) });
  let calls = 0;
  previews.renderFilmstrip = signal => {
    calls++;
    return new Promise((resolve, reject) => signal.addEventListener('abort', () => reject(new DOMException('Cancelled', 'AbortError')), { once: true }));
  };
  previews.handle({ type: 'editor.config', enabled: true });
  const startup = previews.startup.promise;
  previews.handle({ type: 'editor.config', enabled: false }); await startup;
  assert.equal(api.materializing, false); assert.equal(previews.startup, null);
  assert.equal(messages.length, 0);
  previews.handle({ type: 'editor.config', enabled: true });
  assert.equal(calls, 2);
  const restarted = previews.startup.promise; previews.stop(); await restarted;
});
test('a failed startup hook resumes scanning and leaves on-demand preparation available', async () => {
  const previews = new api.Previews({ send() {} });
  previews.renderFilmstrip = async () => { throw new Error('Unsupported Slides build'); };
  previews.handle({ type: 'editor.config', enabled: true }); await previews.startup.promise;
  assert.equal(api.materializing, false); assert.equal(previews.hasWarmed, undefined);
  previews.stop();
});
test('materialization uses the main-world hook once per revision without writing scroll position', async () => {
  const pane = { get scrollTop() { return 200; }, set scrollTop(_) { assert.fail('Must never scroll'); }, clientHeight: 100 };
  const messages = [], previews = new api.Previews({ document: { querySelector: () => pane }, send: message => messages.push(message) });
  previews.revision = 'saved'; const calls = [];
  previews.renderFilmstrip = async () => { calls.push('hook'); };
  previews.captureFilmstrip = () => calls.push('capture');
  previews.pause = async (_, signal) => signal.throwIfAborted();
  await previews.materialize(job('request'));
  await previews.materialize(job('next'));
  assert.deepEqual(calls, ['hook', 'capture']);
  assert.equal(pane.scrollTop, 200); assert.equal(api.materializing, false); assert.equal(messages.at(-1).type, 'preview.materialized');
});
test('aborting the hook always resumes fingerprint scans and permits another attempt', async () => {
  const pane = { clientHeight: 100 };
  const previews = new api.Previews({ document: { querySelector: () => pane }, send() {} }), request = job('request');
  previews.revision = 'saved'; previews.captureFilmstrip = () => {};
  previews.renderFilmstrip = async () => { request.controller.abort(); request.controller.signal.throwIfAborted(); };
  await assert.rejects(previews.materialize(request), error => error.name === 'AbortError');
  assert.equal(previews.hasWarmed, undefined); assert.equal(api.materializing, false);
});
test('an unsupported Google hook is not retried for every slide in the same revision', async () => {
  const pane = { clientHeight: 100 };
  const previews = new api.Previews({ document: { querySelector: () => pane }, send() {} }); let calls = 0;
  previews.renderFilmstrip = async () => { calls++; throw new Error('Unsupported hook'); };
  await assert.rejects(previews.materialize(job('first')), /Unsupported hook/);
  await assert.rejects(previews.materialize(job('second')), /Unsupported hook/);
  assert.equal(calls, 1); assert.equal(api.materializing, false);
});
test('a replacement pane invalidates an unsupported-controller failure in the same revision', async () => {
  let pane = { clientHeight: 100 }, calls = 0;
  const previews = new api.Previews({ document: { querySelector: () => pane }, send() {} });
  previews.renderFilmstrip = async () => { if (++calls === 1) throw new Error('Unsupported hook'); };
  previews.captureFilmstrip = async () => {};
  await assert.rejects(previews.materialize(job('first')), /Unsupported hook/);
  pane = { clientHeight: 100 };
  await previews.materialize(job('second'));
  assert.equal(calls, 2); assert.equal(previews.warmError, undefined);
});
test('transient initialization errors can recover in the same pane and saved revision', async () => {
  const pane = { clientHeight: 100 }; let calls = 0;
  const previews = new api.Previews({ document: { querySelector: () => pane }, send() {} });
  previews.renderFilmstrip = async () => { if (++calls === 1) throw Object.assign(new Error('Still loading'), { code: 'CONTROLLER_MISSING' }); };
  previews.captureFilmstrip = async () => {};
  await assert.rejects(previews.materialize(job('first')), /Still loading/);
  assert.equal(previews.hasWarmed, undefined);
  await previews.materialize(job('second')); assert.equal(calls, 2);
});
test('pane replacement during capture cannot mark a different pane as verified', async () => {
  let pane = { clientHeight: 100 };
  const previews = new api.Previews({ document: { querySelector: () => pane }, send() {} });
  previews.renderFilmstrip = async () => {};
  previews.captureFilmstrip = async () => { pane = { clientHeight: 100 }; };
  await assert.rejects(previews.materialize(job('replaced')), error => error.code === 'FILMSTRIP_REPLACED');
  assert.equal(previews.hasWarmed, undefined); assert.equal(api.materializing, false);
});
test('materialization passes saved slide IDs and can read a live thumbnail evicted from snapshots', async () => {
  const h = filmstripDocument(), visible = []; h.document.querySelectorAll = () => visible;
  const pane = { clientHeight: 100 }; h.document.querySelector = () => pane;
  const previews = new api.Previews({ document: h.document, send() {} }), request = { ...job('missing'), slideIds: ['a'] };
  previews.renderFilmstrip = async (_, ids) => { assert.equal(ids, request.slideIds); visible.push(...filmstripDocument().document.querySelectorAll()); };
  previews.captureFilmstrip = async () => {}; // Clone did not fit the bounded cache.
  previews.package = async () => ({ dataUrl: 'live' });
  assert.equal((await previews.render(request)).dataUrl, 'live');
});
test('an existing SVG background cannot bypass a failed render-completion check', async () => {
  const h = filmstripDocument(), pane = { clientHeight: 100 }; h.document.querySelector = () => pane;
  const previews = new api.Previews({ document: h.document, send() {} });
  previews.renderFilmstrip = async () => { throw Object.assign(new Error('Still drawing'), { code: 'RENDER_TIMEOUT' }); };
  previews.package = async () => assert.fail('Never package a partially drawn slide');
  await assert.rejects(previews.render(job('partial')), /Still drawing/);
  assert.equal(previews.hasWarmed, undefined);
});
test('bridge sends expected membership and preserves diagnostic error codes', async () => {
  let receive; const sent = [], origin = 'https://docs.google.com';
  const view = { addEventListener: (_, cb) => { receive = cb; }, removeEventListener() {}, postMessage: value => sent.push(value) };
  const previews = new api.Previews({ document: { defaultView: view }, location: { origin } });
  const pending = previews.renderFilmstrip(new AbortController().signal, ['a', 'b']);
  assert.deepEqual(Array.from(sent[0].slideIds), ['a', 'b']);
  receive({ source: view, origin, data: { type: sent[0].type + ':result', id: sent[0].id, error: 'Unsupported controller', code: 'UNSUPPORTED_CONTROLLER' } });
  await assert.rejects(pending, error => error.code === 'UNSUPPORTED_CONTROLLER');
});
test('bridge ignores other frames, origins and stale tokens and cancels an aborted hook', async () => {
  const listeners = new Set(), sent = [], origin = 'https://docs.google.com';
  const view = { addEventListener: (_, cb) => listeners.add(cb), removeEventListener: (_, cb) => listeners.delete(cb), postMessage: value => sent.push(value) };
  const previews = new api.Previews({ document: { defaultView: view }, location: { origin } }), controller = new AbortController();
  const pending = previews.renderFilmstrip(controller.signal), id = sent[0].id;
  const deliver = options => { for (const callback of listeners) callback({ source: view, origin, data: { type: 'presenter-pal:filmstrip-render:result', id }, ...options }); };
  deliver({ source: {} }); deliver({ origin: 'https://evil.example' }); deliver({ data: { type: sent[0].type + ':result', id: 'stale' } });
  assert.equal(listeners.size, 1);
  controller.abort(); await assert.rejects(pending, error => error.name === 'AbortError');
  assert.equal(listeners.size, 0); assert.equal(sent[1].type, 'presenter-pal:filmstrip-render:cancel');
  const next = previews.renderFilmstrip(new AbortController().signal);
  deliver({ data: { type: 'presenter-pal:filmstrip-render:result', id: sent.at(-1).id, count: 66 } }); await next;
  assert.equal(listeners.size, 0);
});

test('font capture precedes CSS discovery and both receive only the slide font families', async () => {
  const h = filmstripDocument(), calls = [], captured = { family: 'Needed', src: 'url("data:font/woff2;base64,YQ==")' };
  const copy = { setAttribute() {}, querySelectorAll: () => [], querySelector: () => true };
  const previews = new api.Previews({ document: h.document, send() {}, fontSources: {
    faces: async families => { assert.deepEqual(families, ['needed']); calls.push('captured'); return [captured]; },
  }, renderer: {
    snapshot: () => copy, posters() {}, fontFamilies: () => ['needed'],
    fontFaces: async (document, read, families) => { assert.equal(document, h.document); assert.deepEqual(families, ['needed']); calls.push('css'); return []; },
    Packager: class { constructor({ fontFaces }) { assert.equal(fontFaces[0], captured); } async fonts() {} async inline() {} },
    rasterize: async () => ({ dataUrl: 'webp' }),
  } });
  await previews.package(api.filmstrip(h.document, 'a'), job('fonts'));
  assert.deepEqual(calls, ['captured', 'css']);
});
