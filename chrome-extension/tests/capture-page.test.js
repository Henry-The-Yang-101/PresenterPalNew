import test from 'node:test';
import assert from 'node:assert/strict';
import vm from 'node:vm';
import { capturePage } from '../scripts/capture-page.js';

function harness({ number=1, id='a', brokenImage=false }={}) {
  const events=[], navbar={style:{}};
  const next={getAttribute:()=> 'true',dispatchEvent:e=>events.push(e.type)};
  const svg={outerHTML:'<svg><g id="a"/></svg>',getBoundingClientRect:()=>({x:0,y:50,width:1600,height:900}),
    querySelectorAll:()=>[{href:{baseVal:'https://example.test/already-rendered-image'}}]};
  const wrapper={getAttribute:()=>null,querySelector:()=>null,
    querySelectorAll:()=>[{id,ownerSVGElement:svg}]};
  const document={fonts:{ready:Promise.resolve(),status:'loaded'},querySelectorAll:()=>[wrapper],querySelector:selector=>{
    if(selector.includes('[aria-selected='))return {getAttribute:()=>String(number)};
    if(selector==='.punch-viewer-navbar')return navbar;
    if(selector==='.punch-viewer-navbar-next')return next;
    if(selector==='.punch-viewer-navbar-prev')return next;
  }};
  const context={document,window:{},getComputedStyle:()=>({display:'block',visibility:'visible'}),
    MouseEvent:class{constructor(type){this.type=type;}},Image:class{async decode(){if(brokenImage)throw new Error('image decode failed');}}};
  return {events,navbar,run:action=>vm.runInNewContext(`(${capturePage.toString()})(${JSON.stringify({slideId:'a',slideNumber:1,action})})`,context)};
}

test('capture readiness requires actual slide identity and image decoding, and excludes viewer controls',async()=>{
  const h=harness(); const result=await h.run('assets');
  assert.equal(result.slideId,'a'); assert.equal(result.fontsReady,true);
  assert.equal(h.navbar.style.visibility,'hidden');
  assert.equal(await harness({number:2}).run(),null);
  assert.equal(await harness({id:'wrong'}).run(),null);
  await assert.rejects(harness({brokenImage:true}).run('assets'),/image decode failed/);
});

test('capture navigation respects disabled controls',async()=>{
  const h=harness(); const result=await h.run('previous');
  assert.equal(result.boundary,true); assert.deepEqual(h.events,[]);
});
