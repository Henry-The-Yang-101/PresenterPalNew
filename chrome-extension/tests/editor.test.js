import test from 'node:test';
import assert from 'node:assert/strict';
import vm from 'node:vm';
import { readFileSync } from 'node:fs';

test('editor progress stays quiet until Present, iframe shortcut gates, and visual numbers determine order',async()=>{
  const messages=[], listeners=new Map(), iframeListeners=new Map(), overlays=[], dispatched=[];
  class Element {
    constructor(){this.style={};this.dataset={};this.children=[];this.isConnected=true;}
    append(...children){this.children.push(...children);}
    setAttribute(){} removeAttribute(){} focus(){} remove(){this.isConnected=false;}
    closest(){return null;}
    querySelector(){return this.children.flatMap(c=>c.children?.length?c.children:[c]).find(c=>c.dataset?.message);}
    dispatchEvent(e){dispatched.push(e.type);}
  }
  const button=new Element(), root={append:el=>overlays.push(el)};
  const thumbs=[3,1,2].map(n=>({getAttribute:()=>`slide-${n}`,querySelector:sel=>sel==='svg'?{outerHTML:`<svg>${n}</svg>`}:sel.includes('title')?null:{textContent:String(n)}}));
  const frame={contentWindow:{addEventListener:(t,f)=>iframeListeners.set(t,f),removeEventListener(){}}};
  const document={documentElement:root,createElement:()=>new Element(),
    querySelector:sel=>sel==='#punch-start-presentation-left'?button:sel==='#punch-html-viewer-link'?{href:'https://docs.google.com/catalog'}:{getAttribute:()=> 'Saved to Drive'},
    querySelectorAll:sel=>sel.includes('iframe')?[frame]:thumbs};
  const context=vm.createContext({document,window:{addEventListener:(t,f)=>listeners.set(t,f),removeEventListener(){}},Element,
    location:{pathname:'/presentation/d/deck/edit'},crypto,TextEncoder,setTimeout,setInterval:()=>1,clearInterval(){},
    MouseEvent:class {constructor(type){this.type=type;}}});
  vm.runInContext(readFileSync(new URL('../scripts/editor.js',import.meta.url),'utf8'),context);
  const editor=context.PresenterEditor.create(m=>messages.push(m));
  editor.handle({type:'editor.progress',text:'background preload'});assert.equal(overlays.length,0);
  editor.handle({type:'editor.config',enabled:true});
  context.PresenterSvgPreviews={materializing:true};await editor.scan();
  assert.equal(messages.filter(m=>m.type==='editor.snapshot').length,0);
  context.PresenterSvgPreviews.materializing=false;await editor.scan();
  assert.deepEqual(Array.from(messages.at(-1).slides,s=>s.slideId),['slide-1','slide-2','slide-3']);
  let prevented=false;
  iframeListeners.get('keydown')({type:'keydown',key:'Enter',metaKey:true,target:{},preventDefault(){prevented=true;},stopImmediatePropagation(){}});
  await new Promise(r=>setImmediate(r));await editor.scan(true);
  assert.equal(prevented,true);assert.equal(overlays.length,1);assert.equal(dispatched.length,0);
  const request=messages.find(m=>m.type==='editor.present');assert.ok(request);
  const card=overlays[0].children[0], count=card.children[1], error=card.children[2];
  const [retry,cancel]=card.children[3].children;
  const [countLabel,bar]=count.children, fill=bar.children[0];
  const indeterminate=()=>bar.className.includes('presenter-pal-sync-bar-indeterminate');
  // The bar is on screen from the first frame, moving until a slide count arrives.
  assert.equal(count.hidden,false);assert.equal(indeterminate(),true);assert.equal(countLabel.textContent,'Preparing slides…');
  assert.equal(error.hidden,true);assert.equal(retry.hidden,true);
  editor.handle({type:'editor.progress',requestId:request.requestId,waiting:true,text:'Google is limiting slide exports. Retrying in 29 seconds…'});
  assert.equal(count.hidden,false);assert.equal(indeterminate(),true);assert.match(countLabel.textContent,/29 seconds/);
  assert.equal(error.hidden,true);assert.equal(retry.hidden,true);
  editor.handle({type:'editor.progress',requestId:request.requestId,text:'Preparing slide 2 of 4…',progress:{done:1,total:4}});
  assert.equal(error.hidden,true);assert.equal(count.hidden,false);assert.equal(indeterminate(),false);
  assert.equal(countLabel.textContent,'Preparing slide 2 of 4…');assert.equal(fill.style.width,'25%');
  editor.handle({type:'editor.progress',requestId:request.requestId,text:'Verifying the saved deck before starting…'});
  assert.equal(count.hidden,false);assert.equal(indeterminate(),true);assert.equal(fill.style.width,'');
  editor.handle({type:'editor.progress',requestId:'stale',failed:true,text:'Old failure'});
  assert.equal(error.hidden,true);
  editor.handle({type:'editor.progress',requestId:request.requestId,failed:true,text:'Static preview unavailable: external resource.'});
  assert.equal(count.hidden,true);assert.equal(error.hidden,false);assert.match(error.textContent,/external resource/);
  assert.equal(retry.hidden,false);assert.equal(dispatched.length,0);
  retry.onclick();await new Promise(r=>setImmediate(r));await editor.scan(true);
  const retried=messages.filter(m=>m.type==='editor.present').at(-1);
  assert.notEqual(retried.requestId,request.requestId);
  assert.equal(count.hidden,false);assert.equal(indeterminate(),true);assert.equal(error.hidden,true);assert.equal(retry.hidden,true);
  editor.handle({type:'editor.release',requestId:request.requestId});assert.equal(dispatched.length,0);
  editor.handle({type:'editor.release',requestId:'stale'});assert.equal(dispatched.length,0);
  editor.handle({type:'editor.release',requestId:retried.requestId});assert.deepEqual(dispatched,['mousedown','mouseup','click']);
  // Cancel during an asynchronous scan must not create a new background gate.
  iframeListeners.get('keydown')({type:'keydown',key:'Enter',metaKey:true,target:{},preventDefault(){},stopImmediatePropagation(){}});
  overlays.at(-1).children[0].children[3].children[1].onclick();
  const before=messages.filter(m=>m.type==='editor.present').length;
  await new Promise(r=>setImmediate(r));
  assert.equal(messages.filter(m=>m.type==='editor.present').length,before);
  editor.stop();
});

test('skip metadata comes from the editor viewport title, including when SVG content is unchanged', async () => {
  const messages = [];
  let title = 'Skipped in slideshow mode';
  const thumb = {
    getAttribute: () => 'slide',
    querySelector: selector => selector === ':scope > g[clip-path] > title' ? (title === null ? null : { textContent: title })
      : selector === 'svg' ? { outerHTML: '<svg><title>Authored title</title></svg>' } : { textContent: '1' },
  };
  const context = vm.createContext({ crypto, TextEncoder, setTimeout, setInterval: () => 1, clearInterval() {},
    location: { pathname: '/presentation/d/deck/edit' }, window: { addEventListener() {}, removeEventListener() {} },
    document: { querySelector: selector => selector === '#punch-html-viewer-link' ? { href: 'https://docs.google.com/catalog' }
      : { getAttribute: () => 'Saved to Drive' }, querySelectorAll: selector => selector.includes('thumbnail') ? [thumb] : [] } });
  vm.runInContext(readFileSync(new URL('../scripts/editor.js', import.meta.url), 'utf8'), context);
  const editor = context.PresenterEditor.create(m => messages.push(m));
  await editor.scan();
  assert.equal(messages.at(-1).slides[0].isSkipped, true);
  const signature = messages.at(-1).slides[0].signature;
  title = ''; await editor.scan();
  assert.equal(messages.at(-1).slides[0].isSkipped, false);
  assert.equal(messages.at(-1).slides[0].signature, signature);
  title = 'Ignorée en mode diaporama'; await editor.scan();
  assert.equal(messages.at(-1).slides[0].isSkipped, true);
  title = null; await editor.scan();
  assert.equal(messages.at(-1).slides[0].isSkipped, undefined);
  editor.stop();
});
