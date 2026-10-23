import test from 'node:test';
import assert from 'node:assert/strict';
import { SlideCapture, captureTarget } from '../scripts/slide-capture.js';

const source = 'https://docs.google.com/presentation/u/2/d/deck/edit?authuser=2#slide=id.a';
function harness(options = {}) {
  let now = 0, selected, nextId = 100, builds = options.builds ?? 0, captured = false, digits = '';
  const calls = [], removed = [], created = [];
  const state = id => ({ slideId:id, slideNumber:id === 'a' ? 1 : 2,
    signature:options.changeDuringCapture && captured ? 2 : builds + 10, fontsReady:true,
    nextDisabled:id === 'b' && builds === 0, clip:{x:0,y:50,width:1600,height:900} });
  const browser = {
    tabs: {
      create: async value => { created.push(value); return {id:nextId++}; },
      update: async (...args) => calls.push(['update', ...args]),
      remove: async id => { removed.push(id); capture.removed(id); },
    },
    debugger: {
      attach: async target => calls.push(['attach',target]),
      detach: async target => calls.push(['detach',target]),
      sendCommand: async (target, method, params) => {
        calls.push([method,target,params]);
        if (method === 'Page.navigate') selected = new URL(params.url).searchParams.get('slide').slice(3);
        if (method === 'Runtime.evaluate') {
          if (params.expression.includes('"action":"focus"')) return {result:{value:{focused:true}}};
          if (params.expression.includes('"action":"previous"')) { selected='a'; return {result:{value:{dispatched:true}}}; }
          if (params.expression.includes('"action":"next"')) { builds--; return {result:{value:{dispatched:true}}}; }
          return {result:{value:options.wrongSlide ? null : state(selected)}};
        }
        if (method === 'Input.dispatchKeyEvent' && params.type === 'keyDown') {
          if (params.key === 'Enter') { selected=Number(digits)===1?'a':'b'; digits=''; }
          else digits+=params.key;
        }
        if (method === 'Page.captureScreenshot') { captured=true; return {data:'cGl4ZWxz'}; }
        return {};
      },
    },
  };
  const capture = new SlideCapture({ browser, now:()=>now, pause:async ms=>{now+=ms;}, timeout:2000, idle:60_000 });
  return {capture,browser,calls,removed,created};
}

test('capture URLs preserve account, isolate the viewer, and validate the source and full order', () => {
  const target = captureTarget(source,'a',['a','b']);
  const url = new URL(target.url);
  assert.equal(url.pathname,'/presentation/u/2/d/deck/present');
  assert.equal(url.searchParams.get('authuser'),'2');
  assert.equal(url.searchParams.get('presenterPalCapture'),'1');
  assert.equal(url.searchParams.get('slide'),'id.b');
  assert.deepEqual(target.expected,{slideId:'a',slideNumber:1});
  assert.throws(()=>captureTarget('https://evil.example/presentation/d/deck/edit','a',['a']));
  assert.throws(()=>captureTarget(source,'a',['a','a']));
  assert.throws(()=>captureTarget(source,'missing',['a']));
});

test('one inactive muted viewer captures completed builds serially and is cleaned up', async () => {
  const h=harness();
  const results = await Promise.all([h.capture.capture(7,source,'a',['a','b']),h.capture.capture(7,source,'b',['a','b'])]);
  assert.deepEqual(results,['data:image/png;base64,cGl4ZWxz','data:image/png;base64,cGl4ZWxz']);
  assert.deepEqual(h.created,[{url:'about:blank',active:false}]);
  assert.ok(h.calls.some(([method,,params])=>method==='update' && params.muted===true));
  const captures=h.calls.filter(([method])=>method==='Page.captureScreenshot');
  assert.equal(captures.length,2);
  assert.deepEqual(captures[0][2],{format:'png',fromSurface:true,clip:{x:0,y:50,width:1600,height:900,scale:0.5}});
  assert.ok(h.calls.every(([,target])=>!target?.tabId || target.tabId===100));
  assert.equal(h.calls.filter(([m])=>m==='Page.navigate').length,1);
  assert.ok(h.calls.findIndex(([m])=>m==='Page.captureScreenshot') < h.calls.findLastIndex(([m])=>m==='Input.dispatchKeyEvent'));
  h.capture.cancel(7); await new Promise(resolve=>setImmediate(resolve));
  assert.deepEqual(h.removed,[100]);
  assert.equal(h.capture.sessions.size,0);
});

test('a wrong or skipped slide fails within the deadline and closes its viewer', async () => {
  const h=harness({wrongSlide:true});
  await assert.rejects(h.capture.capture(7,source,'a',['a','b']),/did not finish rendering/);
  assert.deepEqual(h.removed,[100]);
  assert.equal(h.calls.filter(([m])=>m==='Page.captureScreenshot').length,0);
});

test('debugger denial is reported and never falls back to an SVG export', async () => {
  const h=harness();
  h.browser.debugger.attach=async()=>{throw new Error('permission denied');};
  await assert.rejects(h.capture.capture(7,source,'a',['a','b']),/permission denied/);
  assert.deepEqual(h.removed,[100]);
});

test('last-slide builds finish before capture and a slide changing during capture is rejected', async () => {
  const h=harness({builds:2});
  await h.capture.capture(7,source,'b',['a','b']);
  assert.equal(h.calls.filter(([m,,p])=>m==='Runtime.evaluate' && p.expression.includes('"action":"next"')).length,2);
  h.capture.cancel(7); await new Promise(resolve=>setImmediate(resolve));
  const changing=harness({changeDuringCapture:true});
  await assert.rejects(changing.capture.capture(7,source,'b',['a','b']),/changed during capture/);
  assert.deepEqual(changing.removed,[100]);
});

test('cancel invalidates queued work and cleans a tab created after cancellation', async () => {
  const h=harness(); let finishOpening;
  h.browser.tabs.create=()=>new Promise(resolve=>{finishOpening=resolve;});
  const first=h.capture.capture(7,source,'a',['a','b']);
  const second=h.capture.capture(7,source,'b',['a','b']);
  await new Promise(resolve=>setImmediate(resolve));
  h.capture.cancel(7); finishOpening({id:100});
  const results=await Promise.allSettled([first,second]);
  assert.ok(results.every(r=>r.status==='rejected' && /cancelled/.test(r.reason.message)));
  assert.deepEqual(h.removed,[100]);
  assert.equal(h.calls.filter(([m])=>m==='attach').length,0);
});
