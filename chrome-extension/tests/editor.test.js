import test from 'node:test';
import assert from 'node:assert/strict';
import vm from 'node:vm';
import { readFileSync } from 'node:fs';

test('editor progress stays quiet until Present, iframe shortcut gates, and visual numbers determine order',async()=>{
  const messages=[], listeners=new Map(), iframeListeners=new Map(), overlays=[], dispatched=[];
  class Element {
    constructor(){this.style={};this.dataset={};this.children=[];this.isConnected=true;}
    append(...children){this.children.push(...children);}
    setAttribute(){} focus(){} remove(){this.isConnected=false;}
    closest(){return null;}
    querySelector(){return this.children.flatMap(c=>c.children?.length?c.children:[c]).find(c=>c.dataset?.message);}
    dispatchEvent(e){dispatched.push(e.type);}
  }
  const button=new Element(), root={append:el=>overlays.push(el)};
  const thumbs=[3,1,2].map(n=>({getAttribute:()=>`slide-${n}`,querySelector:sel=>sel==='svg'?{outerHTML:`<svg>${n}</svg>`}:{textContent:String(n)}}));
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
  editor.handle({type:'editor.config',enabled:true});await editor.scan();
  assert.deepEqual(Array.from(messages.at(-1).slides,s=>s.slideId),['slide-1','slide-2','slide-3']);
  let prevented=false;
  iframeListeners.get('keydown')({type:'keydown',key:'Enter',metaKey:true,target:{},preventDefault(){prevented=true;},stopImmediatePropagation(){}});
  await new Promise(r=>setImmediate(r));await editor.scan(true);
  assert.equal(prevented,true);assert.equal(overlays.length,1);assert.equal(dispatched.length,0);
  const request=messages.find(m=>m.type==='editor.present');assert.ok(request);
  editor.handle({type:'editor.release',requestId:'stale'});assert.equal(dispatched.length,0);
  editor.handle({type:'editor.release',requestId:request.requestId});assert.deepEqual(dispatched,['mousedown','mouseup','click']);
  editor.stop();
});
