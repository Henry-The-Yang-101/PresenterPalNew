import test from 'node:test';
import assert from 'node:assert/strict';
import { SvgAssets, assetUrl, sendPreviewAsset } from '../scripts/svg-assets.js';
const url = 'https://docs.google.com/u/0/slides-images-rt/image';
const response = (body, type = 'image/png') => new Response(body, { headers: { 'content-type': type } });
test('resource broker permits only viewer image paths and known public asset hosts', () => {
  assert.equal(assetUrl(url).href, url);
  for (const value of ['https://docs.google.com/document/d/private', 'https://docs.google.com/presentation/d/deck/export/svg', 'https://presenter-pal.duckdns.org/token', 'http://localhost/a', 'https://googleusercontent.com.evil.example/a', 'https://x:y@docs.google.com/slides-images/a', 'https://docs.google.com:444/slides-images/a']) assert.throws(() => assetUrl(value));
});
test('authenticated images cache within a bounded LRU while large raw inputs remain allowed', async () => {
  let calls = 0;
  const assets = new SvgAssets({ cacheBytes: 10, fetcher: async (_, options) => {
    calls++; assert.equal(options.credentials, 'include'); assert.equal(options.redirect, 'manual'); return response(new Uint8Array(20));
  } });
  assert.equal((await assets.read(url)).bytes.length, 20); assert.equal(assets.bytes, 0);
  await assets.read(url); assert.equal(calls, 2);
  assets.fetcher = async () => { calls++; return response(new Uint8Array(4)); };
  await assets.read(url); await assets.read(url); assert.equal(calls, 3);
  await assets.read(url + '2'); await assets.read(url + '3'); assert.equal(assets.bytes, 8); assert.equal(assets.cache.size, 2);
});
test('public fonts omit credentials and redirects cannot escape the allowlist', async () => {
  const assets = new SvgAssets({ fetcher: async (_, options) => {
    assert.equal(options.credentials, 'omit'); return response(new Uint8Array(8), 'font/woff2');
  } });
  assert.equal((await assets.read('https://fonts.gstatic.com/font.woff2')).type, 'font/woff2');
  assets.fetcher = async () => new Response(null, { status: 302, headers: { location: 'https://example.com/private' } });
  await assert.rejects(assets.read(url), /unsupported resource host/);
});
test('HTML/login errors fail explicitly and aborted resource requests are cancellable', async () => {
  const assets = new SvgAssets({ fetcher: async () => response('login', 'text/html') });
  await assert.rejects(assets.read(url), /unexpected content type/);
  assets.fetcher = async (_, options) => { options.signal.throwIfAborted(); return response('image'); };
  const controller = new AbortController(); controller.abort();
  await assert.rejects(assets.read(url, controller.signal), error => error.name === 'AbortError');
});
test('default asset fetch preserves the browser-global receiver', async () => {
  const original = globalThis.fetch;
  try {
    globalThis.fetch = function () { assert.equal(this, globalThis); return Promise.resolve(response('pixels')); };
    assert.equal((await new SvgAssets().read(url)).bytes.length, 6);
  } finally { globalThis.fetch = original; }
});
test('asset broker rejects wrong ports, stale jobs and catalog requests before fetching', async () => {
  const port = { postMessage() {} }, controller = new AbortController(), jobs = new Map([['request', { port, kind: 'preview.request', controller }]]);
  const assets = { read: () => assert.fail('unauthorized resource fetch') };
  const message = { requestId: 'request', assetId: 'asset', url };
  assert.equal(await sendPreviewAsset({ jobs, assets, port: {}, message }), false);
  assert.equal(await sendPreviewAsset({ jobs, assets, port, message: { ...message, requestId: 'stale' } }), false);
  jobs.get('request').kind = 'editor.catalog'; assert.equal(await sendPreviewAsset({ jobs, assets, port, message }), false);
});
test('owned preview resources use bounded chunks and stop publishing after invalidation', async () => {
  const messages = [], port = { postMessage: message => messages.push(message) }, jobs = new Map(), controller = new AbortController();
  jobs.set('request', { port, kind: 'preview.request', controller });
  const assets = { read: async () => ({ type: 'image/png', bytes: new Uint8Array(400_000) }) }, message = { requestId: 'request', assetId: 'asset', url };
  await sendPreviewAsset({ jobs, assets, port, message });
  assert.equal(messages.length, 3); assert.ok(messages.every(m => m.data.length <= 262144)); assert.equal(messages.at(-1).done, true);
  messages.length = 0; assets.read = async () => { jobs.clear(); return { type: 'image/png', bytes: new Uint8Array(10) }; };
  await sendPreviewAsset({ jobs, assets, port, message }); assert.equal(messages.length, 0);
});

test('blocked-resource errors identify the endpoint without revealing credentials or signed URLs', async () => {
  assert.throws(() => assetUrl('https://secret-user:secret-pass@blocked.example/private-path?token=private-token#private-fragment'), error => {
    assert.match(error.message, /unsupported resource host \(https:\/\/blocked.example\)/);
    assert.doesNotMatch(error.message, /secret-user|secret-pass|private-/); return true;
  });
  const assets = new SvgAssets({ fetcher: async () => new Response(null, { status: 302,
    headers: { location: 'https://redirected.example/private-path?token=private-token' } }) });
  await assert.rejects(assets.read(url), error => {
    assert.match(error.message, /https:\/\/redirected.example/); assert.doesNotMatch(error.message, /private-/); return true;
  });
});
