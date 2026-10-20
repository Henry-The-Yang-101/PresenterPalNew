import test from 'node:test';
import assert from 'node:assert/strict';
import { DeckSync } from '../scripts/deck-sync.js';
import { makeManifest, canonicalManifest, hash, previewPacket, MAX_IMAGE_BYTES } from '../scripts/preview-wire.js';
import '../scripts/preview-codec.js';

function harness() {
  let now = 0, ids = ['a','b'], revision = '1';
  const sent = [], binary = [], released = [], renders = [];
  const connection = { state:{peerConnected:true}, capabilities:['previews.ws.v1'], canPresent:()=>true,
    sendPreviewMessage:(type,payload)=>(sent.push({type,payload}),true), sendPreviewBytes:bytes=>(binary.push(bytes),true) };
  const sync = new DeckSync({ connection, now:()=>now, catalog:async()=>({slides:ids,revision}),
    render:async id => { renders.push(id); return {dataUrl:`data:image/webp;base64,${btoa(id.repeat(12))}`,width:8,height:5}; },
    release:(...args)=>released.push(args) });
  sync.deckId='deck';
  const snapshot = (signatures={}) => sync.snapshot({slides:ids.map(slideId=>({slideId,signature:signatures[slideId]??slideId})),saved:true,catalogUrl:'https://docs.google.com/catalog'});
  snapshot();
  return {sync,sent,binary,released,renders,snapshot,advance:n=>now+=n,order:value=>{ids=value;revision=String(+revision+1);}, tick:async(n=1)=>{for(let i=0;i<n;i++)await sync.tick();}};
}
const ready = sync => sync.receive({type:'previews.ready',payload:{syncId:sync.manifest.syncId,manifestHash:sync.manifest.manifestHash}});

test('encoding starts at 100 and steps by five using exact binary byte budget',async()=>{
  const qualities=[];
  const canvas={width:800,height:450,toBlob(cb,type,q){qualities.push(q);cb(new Blob([new Uint8Array(q>.9?MAX_IMAGE_BYTES+1:MAX_IMAGE_BYTES)],{type}));}};
  const result=await globalThis.PresenterPreviewCodec.encode(canvas);
  assert.deepEqual(qualities,[1,.95,.9]);assert.equal(result.quality,90);assert.equal(result.width,800);
});
test('encoding exhausts quality before resizing and rejects silent PNG fallback',async()=>{
  const qualities=[];
  const canvas={width:2,height:2,toBlob(cb,type,q){qualities.push(q);cb(new Blob([new Uint8Array(MAX_IMAGE_BYTES+1)],{type}));}};
  const result=await globalThis.PresenterPreviewCodec.encode(canvas,()=>({getContext:()=>({drawImage(){}}),toBlob(cb,type,q){assert.equal(q,1);cb(new Blob(['small'],{type}));}}));
  assert.equal(qualities.length,21);assert.equal(qualities.at(-1),0);assert.equal(result.width,1);
  await assert.rejects(globalThis.PresenterPreviewCodec.encode({toBlob:cb=>cb(new Blob(['x'],{type:'image/png'}))}));
});
test('debounce restarts on edits and reordered or duplicated entries change the manifest',async()=>{
  const h=harness();await h.tick();assert.equal(h.renders.length,0);
  h.advance(2999);await h.tick();assert.equal(h.renders.length,0);
  h.snapshot({a:'edited'});h.advance(3000);await h.tick(3);assert.deepEqual(h.renders,['a','b']);
  const before=h.sync.manifest;
  h.order(['b','a','c']);h.snapshot({a:'edited'});h.advance(3000);await h.tick(4);
  assert.deepEqual(h.sync.manifest.slides.map(s=>s.slideId),['b','a','c']);
  assert.notEqual(before.manifestHash,h.sync.manifest.manifestHash);
  assert.equal(before.slides[0].contentHash,h.sync.manifest.slides[1].contentHash);
  h.order(['c','a']);h.snapshot();h.advance(3000);await h.tick(3);
  assert.equal(h.sync.entries.has('b'),false);
});
test('matching hashes send no images but Present still requires a fresh complete acknowledgement',async()=>{
  const h=harness();h.advance(3000);await h.tick(3);ready(h.sync);assert.equal(h.binary.length,0);
  const old=h.sync.manifest, rendered=h.renders.length;h.sync.begin('present');h.advance(3000);await h.tick(4);
  assert.equal(h.renders.length,rendered); // No exports or image retransfers for an unchanged deck.
  h.sync.receive({type:'previews.ready',payload:{syncId:old.syncId,manifestHash:old.manifestHash}});
  assert.equal(h.released.length,0);ready(h.sync);assert.equal(h.released.length,1);
  assert.equal(h.binary.length,0);assert.notEqual(old.syncId,h.sync.manifest.syncId);
  h.snapshot({a:'new edit'});assert.equal(h.sync.confirm(...h.released[0]),false);
});
test('missing images use binary stop-and-wait and stale receipts do not advance',async()=>{
  const h=harness();h.advance(3000);await h.tick(3);const m=h.sync.manifest;
  h.sync.receive({type:'previews.request',payload:{syncId:m.syncId,manifestHash:m.manifestHash,hashes:m.slides.map(s=>s.contentHash)}});
  await h.tick(2);assert.equal(h.binary.length,1);ready(h.sync);assert.equal(h.sync.ready,false);
  h.sync.receive({type:'previews.received',payload:{syncId:'old',contentHash:m.slides[0].contentHash}});
  await h.tick();assert.equal(h.binary.length,1);
  h.sync.receive({type:'previews.received',payload:{syncId:m.syncId,contentHash:m.slides[0].contentHash}});
  await h.tick();assert.equal(h.binary.length,2);
  h.sync.receive({type:'previews.received',payload:{syncId:m.syncId,contentHash:m.slides[1].contentHash}});
  ready(h.sync);assert.equal(h.sync.ready,true);
});
test('phone reconnect and incomplete decks cannot release Present',async()=>{
  const h=harness();h.sync.begin('present');h.advance(3000);await h.tick(1);
  assert.equal(h.sync.manifest,null);assert.equal(h.released.length,0);
  await h.tick(3);const old=h.sync.manifest;h.sync.reconnect();
  h.sync.receive({type:'previews.ready',payload:{syncId:old.syncId,manifestHash:old.manifestHash}});
  assert.equal(h.released.length,0);
});
test('canonical hash includes order and membership, but excludes challenge',async()=>{
  const entries=[{slideId:'a',contentHash:'a'.repeat(64),width:8,height:5,byteLength:12}];
  const a=await makeManifest('deck',entries), b=await makeManifest('deck',entries);
  assert.equal(a.manifestHash,b.manifestHash);assert.notEqual(a.syncId,b.syncId);
  assert.equal(a.manifestHash,await hash(new TextEncoder().encode(canonicalManifest('deck',entries))));
  const wire=previewPacket(a,entries[0].contentHash,new Uint8Array(MAX_IMAGE_BYTES));assert.ok(wire.length<=524288);
  assert.throws(()=>previewPacket(a,entries[0].contentHash,new Uint8Array(MAX_IMAGE_BYTES+1)));
});

test('editing a second slide does not restart the first slide debounce',async()=>{
  const h=harness();h.advance(3000);await h.tick(3);h.renders.length=0;
  h.snapshot({a:'changed-a'});h.advance(2000);h.snapshot({a:'changed-a',b:'changed-b'});
  h.advance(1000);await h.tick();assert.deepEqual(h.renders,['a']);
  await h.tick();assert.deepEqual(h.renders,['a']);
  h.advance(2000);await h.tick();assert.deepEqual(h.renders,['a','b']);
});
test('an edit invalidates its own in-progress export but not another slide export',async()=>{
  const h=harness();h.advance(3000);await h.tick(3);let resolve;
  h.sync.render=()=>new Promise(r=>resolve=r);
  h.snapshot({a:'edited'});h.advance(3000);const tick=h.sync.tick();
  await new Promise(r=>setImmediate(r));
  h.snapshot({a:'edited',b:'other'});
  resolve({dataUrl:`data:image/webp;base64,${btoa('new-image')}`,width:8,height:5});await tick;
  assert.equal(h.sync.entries.get('a').dirty,false);assert.equal(h.sync.entries.get('b').dirty,true);
});

test('a prepared slide transfers while later slides are still waiting to render',async()=>{
  const h=harness();h.advance(3000);await h.tick();const m=h.sync.manifest;
  assert.equal(m.slides[1].contentHash,null);
  h.sync.receive({type:'previews.request',payload:{syncId:m.syncId,manifestHash:m.manifestHash,hashes:[m.slides[0].contentHash]}});
  await h.tick();assert.equal(h.binary.length,1);assert.deepEqual(h.renders,['a']);
  h.sync.receive({type:'previews.received',payload:{syncId:m.syncId,contentHash:m.slides[0].contentHash}});
  await h.tick();assert.deepEqual(h.renders,['a','b']);
});
