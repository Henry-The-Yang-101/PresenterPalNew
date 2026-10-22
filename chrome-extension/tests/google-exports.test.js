import test from 'node:test';
import assert from 'node:assert/strict';
import { GoogleExports } from '../scripts/google-exports.js';

const options = { contentType:'image/svg+xml', label:'Google slide export' };
const limited = header => new Response('', {status:429, headers:header == null ? {} : {'retry-after':header}});
const image = () => new Response('<svg/>', {headers:{'content-type':'image/svg+xml'}});
function harness(responses) {
  let now=0;
  const calls=[], waits=[];
  const queue=new GoogleExports({now:()=>now, random:()=>0,
    wait:async ms=>{waits.push(ms);now+=ms;},
    fetch:async(url,config)=>{calls.push({url,config,time:now});const response=responses.shift();if(response instanceof Error)throw response;return response;}});
  return {queue,calls,waits,advance:ms=>now+=ms};
}

test('one shared queue serializes and spaces exports from different tabs',async()=>{
  const h=harness([image(),image(),image()]);
  assert.deepEqual(await Promise.all(['tab-one','tab-two','tab-three'].map(url=>h.queue.text(url,options))),['<svg/>','<svg/>','<svg/>']);
  assert.deepEqual(h.calls.map(c=>c.time),[0,1000,2000]);
  assert.ok(h.calls.every(c=>c.config.credentials==='include'&&c.config.cache==='no-store'));
});

test('concurrent requests for the same export share a single download',async()=>{
  const h=harness([image()]);
  const first=h.queue.text('same-slide',options),second=h.queue.text('same-slide',options);
  assert.equal(first,second);await first;assert.equal(h.calls.length,1);
});

test('a 429 pauses all tabs, defers new requests without fetching and increases backoff',async()=>{
  const h=harness([limited(),limited()]);
  await assert.rejects(h.queue.text('slide-one',options),error=>error.attempted&&error.retryAfter===1000);
  await assert.rejects(h.queue.text('other-tab',options),error=>error.attempted===false&&error.retryAfter===1000);
  assert.equal(h.calls.length,1);
  h.advance(1000);
  await assert.rejects(h.queue.text('slide-one',options),error=>error.attempted&&error.retryAfter===2000);
  assert.equal(h.calls.length,2);
});

test('Retry-After seconds and HTTP dates are respected even beyond the old two-minute cap',async()=>{
  for (const header of ['600',new Date(600_000).toUTCString()]) {
    const h=harness([limited(header)]);
    await assert.rejects(h.queue.text('slide',options),error=>error.retryAfter===600_000);
    h.advance(120_000);
    await assert.rejects(h.queue.text('slide',options),error=>error.attempted===false&&error.retryAfter===480_000);
    assert.equal(h.calls.length,1);
  }
});

test('catalog requests share the export cooldown and a successful response resets backoff',async()=>{
  const h=harness([limited(),new Response('<html/>',{headers:{'content-type':'text/html'}}),limited()]);
  await assert.rejects(h.queue.text('slide',options));
  const catalog={contentType:'text/html',label:'Google slide list export'};
  await assert.rejects(h.queue.text('catalog',catalog),error=>error.attempted===false);
  h.advance(1000);assert.equal(await h.queue.text('catalog',catalog),'<html/>');
  await assert.rejects(h.queue.text('slide',options),error=>error.retryAfter===1000);
});

test('missing Retry-After uses short exponential waits capped at 64 seconds',async()=>{
  const h=harness(Array.from({length:9},()=>limited()));
  for(const wait of [1000,2000,4000,8000,16000,32000,64000,64000,64000]){
    await assert.rejects(h.queue.text('slide',options),error=>error.retryAfter===wait);
    h.advance(wait);
  }
});

test('server-requested shorter waits are not overridden by local exponential backoff',async()=>{
  for(const header of ['2',new Date(5000).toUTCString()]){
    const h=harness([limited(),limited(),limited(header)]);
    await assert.rejects(h.queue.text('slide',options));h.advance(1000);
    await assert.rejects(h.queue.text('slide',options));h.advance(2000);
    await assert.rejects(h.queue.text('slide',options),error=>error.retryAfter===2000);
  }
});

test('a zero server wait still obeys global request spacing and jitter never retries early',async()=>{
  const h=harness([limited('0'),image()]);
  await assert.rejects(h.queue.text('slide',options),error=>error.retryAfter===1);
  assert.equal(await h.queue.text('slide',options),'<svg/>');
  assert.deepEqual(h.calls.map(c=>c.time),[0,1000]);
  const queue=new GoogleExports({now:()=>0,random:()=>0.5,fetch:async()=>limited('2')});
  await assert.rejects(queue.text('slide',options),error=>error.retryAfter===2500);
});

test('invalid Retry-After values fall back to short backoff',async()=>{
  for(const header of ['', 'invalid', '-1', '0.5', 'Infinity',new Date(-1000).toUTCString()]){
    const h=harness([limited(header)]);
    await assert.rejects(h.queue.text('slide',options),error=>error.retryAfter===1000);
  }
});

test('failed downloads release the queue and preserve content-type validation',async()=>{
  const h=harness([new Error('Network failed'),new Response('Not SVG',{headers:{'content-type':'text/html'}}),
    image()]);
  await assert.rejects(h.queue.text('network',options),/Network failed/);
  await assert.rejects(h.queue.text('wrong-type',options),/Google slide export failed/);
  assert.equal(await h.queue.text('working',options),'<svg/>');
});

test('SVG downloads above 8 MiB reach rendering rather than a source-size rejection',async()=>{
  const svg='<svg xmlns="http://www.w3.org/2000/svg"><!--'+'x'.repeat(8*1024*1024)+'--></svg>';
  const h=harness([new Response(svg,{headers:{'content-type':'image/svg+xml'}})]);
  assert.equal(await h.queue.text('large-slide',options),svg);
});

test('catalog size limits remain enforced and a rejected download releases the queue',async()=>{
  const h=harness([new Response(new Uint8Array(8*1024*1024+1),{headers:{'content-type':'text/html'}}),image()]);
  await assert.rejects(h.queue.text('large-catalog',{
    contentType:'text/html',label:'Google slide list export',maxBytes:8*1024*1024,
  }),/Google slide list export exceeds the 8 MiB download limit/);
  assert.equal(await h.queue.text('working',options),'<svg/>');
});
