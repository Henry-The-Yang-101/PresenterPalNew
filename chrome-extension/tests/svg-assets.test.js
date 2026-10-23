import test from 'node:test';
import assert from 'node:assert/strict';
import { SvgAssets, assetUrl } from '../scripts/svg-assets.js';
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
