import test from 'node:test';
import assert from 'node:assert/strict';
import { DeckSync } from '../scripts/deck-sync.js';
import { makeManifest, canonicalManifest, hash, previewPacket, MAX_IMAGE_BYTES } from '../scripts/preview-wire.js';
import '../scripts/preview-codec.js';
import { GoogleExports } from '../scripts/google-exports.js';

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

test('skip and unskip updates bind readiness without rendering or transferring cached images', async () => {
  const h = harness(); h.advance(3000); await h.tick(3); ready(h.sync);
  const first = h.sync.manifest, renders = h.renders.length;
  const snapshot = isSkipped => h.sync.snapshot({ slides: [
    { slideId: 'a', signature: 'a', isSkipped: false }, { slideId: 'b', signature: 'b', isSkipped },
  ], saved: true, catalogUrl: 'https://docs.google.com/catalog' });
  snapshot(true); h.advance(3000); await h.tick(2);
  const skipped = h.sync.manifest;
  assert.deepEqual(skipped.slides.map(s => s.slideId), ['a', 'b']);
  assert.equal(skipped.slides[1].isSkipped, true);
  assert.notEqual(skipped.manifestHash, first.manifestHash);
  assert.equal(skipped.slides[1].contentHash, first.slides[1].contentHash);
  h.sync.receive({ type: 'previews.ready', payload: { syncId: skipped.syncId, manifestHash: first.manifestHash } });
  assert.equal(h.sync.ready, false);
  ready(h.sync); assert.equal(h.sync.ready, true);
  // An unmaterialized marker cannot clear the last known skip flag.
  snapshot(undefined); h.advance(3000); await h.tick(2);
  assert.equal(h.sync.manifest.slides[1].isSkipped, true);
  snapshot(false); h.advance(3000); await h.tick(2);
  assert.equal(h.sync.manifest.slides[1].isSkipped, undefined);
  assert.equal(h.sync.manifest.manifestHash, first.manifestHash);
  assert.equal(h.renders.length, renders);
  assert.equal(h.binary.length, 0);
});

test('skip canonicalization is additive and distinguishes metadata from image content', async () => {
  const normal = [{ slideId: 'slide', contentHash: null, width: 0, height: 0, byteLength: 0 }];
  assert.equal(canonicalManifest('deck', normal), 'presenter-previews-v1\ndeck\nslide\t-\t0\t0\t0\n');
  assert.equal(canonicalManifest('deck', normal.map(s => ({ ...s, isSkipped: false }))), canonicalManifest('deck', normal));
  assert.equal(canonicalManifest('deck', normal.map(s => ({ ...s, isSkipped: true }))),
    'presenter-previews-v1\ndeck\nslide\t-\t0\t0\t0\tskipped\n');
});

test('a skip-aware editor cannot publish a deck before every offscreen marker is known', async () => {
  const h = harness();
  h.sync.snapshot({ skipMetadata: true, slides: [
    { slideId: 'a', signature: 'a', isSkipped: false }, { slideId: 'b', signature: 'b' },
  ], saved: true, catalogUrl: 'https://docs.google.com/catalog' });
  h.advance(3000); await h.tick(2);
  assert.equal(h.sync.manifest, null);
  h.sync.snapshot({ skipMetadata: true, slides: [
    { slideId: 'a', signature: 'a', isSkipped: false }, { slideId: 'b', signature: 'b', isSkipped: true },
  ], saved: true, catalogUrl: 'https://docs.google.com/catalog' });
  h.advance(3000); await h.tick(2);
  assert.equal(h.sync.manifest.slides[1].isSkipped, true);

  const missing = harness();
  missing.sync.snapshot({ skipMetadata: true, slides: [
    { slideId: 'a', signature: 'a', isSkipped: false }, { slideId: 'b', signature: 'b' },
  ], saved: true, catalogUrl: 'https://docs.google.com/catalog' });
  missing.advance(3000); await missing.tick(4);
  assert.match(missing.sync.error, /skip status for every slide/);
  assert.equal(missing.sync.manifest, null);
});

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
test('only the current challenge and manifest hash can release the original Present action',async()=>{
  const h=harness();h.sync.begin('present');h.advance(3000);await h.tick(4);
  const m=h.sync.manifest;
  assert.ok(h.sync.gate.verified);assert.equal(h.released.length,0);
  h.sync.receive({type:'previews.ready',payload:{syncId:m.syncId,manifestHash:'0'.repeat(64)}});
  h.sync.receive({type:'previews.ready',payload:{syncId:'stale-challenge',manifestHash:m.manifestHash}});
  assert.equal(h.sync.ready,false);assert.equal(h.released.length,0);
  ready(h.sync);assert.equal(h.released.length,1);
  const [requestId,generation]=h.released[0];
  assert.equal(h.sync.confirm('other-action',generation),false);
  assert.equal(h.sync.confirm(requestId,generation+1),false);
  h.sync.connection.state.peerConnected=false;
  assert.equal(h.sync.confirm(requestId,generation),false);
  h.sync.connection.state.peerConnected=true;
  assert.equal(h.sync.confirm(requestId,generation),true);
  assert.equal(h.sync.confirm(requestId,generation),false); // Release exactly the pending action once.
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
test('save status changes preserve an active preview transfer and its remaining requests', async () => {
  const h = harness(); h.advance(3000); await h.tick(3);
  const m = h.sync.manifest, hashes = m.slides.map(s => s.contentHash);
  h.sync.receive({ type: 'previews.request', payload: { syncId: m.syncId, manifestHash: m.manifestHash, hashes } });
  await h.tick();
  const snapshot = saved => h.sync.snapshot({ slides: ['a', 'b'].map(slideId => ({ slideId, signature: slideId })),
    saved, catalogUrl: 'https://docs.google.com/catalog' });
  snapshot(false); h.advance(1500); await h.tick(); snapshot(true);
  assert.equal(h.sync.manifest, m);
  assert.equal(h.sync.inFlight, hashes[0]);
  assert.deepEqual(h.sync.pending, [hashes[1]]);
  h.sync.receive({ type: 'previews.received', payload: { syncId: m.syncId, contentHash: hashes[0] } });
  await h.tick();
  assert.equal(h.binary.length, 2);
  assert.equal(h.sync.inFlight, hashes[1]);
  assert.deepEqual(h.renders, ['a', 'b']);
});
test('a save during the Present challenge requires verification again without rerendering', async () => {
  const h = harness(); h.sync.begin('present'); h.advance(3000); await h.tick(4);
  const m = h.sync.manifest;
  h.sync.snapshot({ slides: ['a', 'b'].map(slideId => ({ slideId, signature: slideId })),
    saved: false, catalogUrl: 'https://docs.google.com/catalog' });
  ready(h.sync);
  assert.equal(h.released.length, 0);
  assert.equal(h.sync.gate.verified, false);
  h.order(['a', 'b']); h.snapshot(); await h.tick(3);
  assert.deepEqual(h.renders, ['a', 'b']);
  assert.notEqual(h.sync.manifest.syncId, m.syncId);
  assert.equal(h.released.length, 0);
  ready(h.sync); assert.equal(h.released.length, 1);
});
test('revision changes reuse observed images but still refresh unobserved slides', async () => {
  const h = harness(); h.advance(3000); await h.tick(3);
  // Model an off-screen slide no longer reported by the virtualized editor.
  h.sync.fingerprints.delete('b');
  h.order(['a', 'b']); h.sync.reconnect(); h.advance(3000); await h.tick(3);
  assert.deepEqual(h.renders, ['a', 'b', 'b']);
});
test('editing notes and one slide together rerenders only the visually changed slide', async () => {
  const h = harness(); h.advance(3000); await h.tick(3);
  const before = h.sync.manifest;
  const sent = []; h.sync.connection.sendNotes = payload => (sent.push(payload), true);
  h.sync.catalog = async () => ({ slides: ['a', 'b'], revision: '2', notes: ['New notes', ''] });
  h.sync.render = async id => { h.renders.push(id); return { dataUrl: `data:image/webp;base64,${btoa('edited-image')}`, width: 8, height: 5 }; };
  h.snapshot({ a: 'changed-a' }); h.advance(3000); await h.tick(3);
  assert.deepEqual(h.renders, ['a', 'b', 'a']);
  assert.equal(sent.at(-1).notes[0].text, 'New notes');
  assert.notEqual(h.sync.manifest.slides[0].contentHash, before.slides[0].contentHash);
  assert.equal(h.sync.manifest.slides[1].contentHash, before.slides[1].contentHash);
});
test('phone reconnect and incomplete decks cannot release Present',async()=>{
  const h=harness();h.sync.begin('present');h.advance(3000);await h.tick(1);
  assert.ok(h.sync.manifest.slides.some(s=>!s.contentHash));assert.equal(h.released.length,0);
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

test('exporting the next slide overlaps a transfer without replacing its active manifest',async()=>{
  const h=harness();h.advance(3000);await h.tick();const m=h.sync.manifest;
  assert.equal(m.slides[1].contentHash,null);
  h.sync.receive({type:'previews.request',payload:{syncId:m.syncId,manifestHash:m.manifestHash,hashes:[m.slides[0].contentHash]}});
  await h.tick();assert.equal(h.binary.length,1);assert.deepEqual(h.renders,['a','b']);
  assert.equal(h.sync.manifest,m);
  h.sync.receive({type:'previews.received',payload:{syncId:m.syncId,contentHash:m.slides[0].contentHash}});
  await h.tick();assert.notEqual(h.sync.manifest.syncId,m.syncId);
  assert.ok(h.sync.manifest.slides.every(s=>s.contentHash));
});

test('one transfer pump drains prepared slides during cooldown while Present stays gated',async()=>{
  const h=harness(), render=h.sync.render;let blocked=0;
  h.order(['a','b','c','d']);h.snapshot();h.sync.begin('present');h.advance(3000);
  h.sync.render=async id=>{
    if(id==='d'&&!blocked++){const error=new Error('Google export rate limit');error.retryAfter=30_000;throw error;}
    return render(id);
  };
  await h.tick(4);
  const batch=h.sync.manifest, hashes=batch.slides.filter(s=>s.contentHash).map(s=>s.contentHash);
  assert.equal(hashes.length,3);assert.equal(blocked,1);assert.equal(h.sync.gate.verified,false);
  h.sync.receive({type:'previews.request',payload:{syncId:batch.syncId,manifestHash:batch.manifestHash,hashes}});
  // Reentrant timer ticks never start one sender per image or send ahead of a receipt.
  await Promise.all(Array.from({length:12},()=>h.sync.tick()));
  assert.equal(h.binary.length,1);assert.equal(h.sync.inFlight,hashes[0]);
  h.sync.receive({type:'previews.received',payload:{syncId:'stale',contentHash:hashes[0]}});
  await h.tick();assert.equal(h.binary.length,1);
  for(let i=0;i<hashes.length;i++){
    assert.equal(h.sync.inFlight,hashes[i]);
    h.sync.receive({type:'previews.received',payload:{syncId:batch.syncId,contentHash:hashes[i]}});
    h.advance(250);await h.tick();
  }
  assert.equal(h.binary.length,3);assert.deepEqual(h.renders,['a','b','c']);assert.equal(blocked,1);
  assert.equal(h.sync.manifest,batch);assert.ok(h.sync.retryAt>h.sync.now());
  ready(h.sync);assert.equal(h.released.length,0);
  h.advance(h.sync.retryAt-h.sync.now());await h.tick(3);
  const final=h.sync.manifest;
  assert.equal(h.sync.gate.verified,true);assert.notEqual(final.syncId,batch.syncId);
  const missing=final.slides[3].contentHash;
  h.sync.receive({type:'previews.request',payload:{syncId:final.syncId,manifestHash:final.manifestHash,hashes:[missing]}});
  await h.tick();assert.equal(h.binary.length,4);
  h.sync.receive({type:'previews.received',payload:{syncId:final.syncId,contentHash:missing}});
  ready(h.sync);assert.equal(h.released.length,1);
});

test('phone transfers progress while the single export job is awaiting a render',async()=>{
  const h=harness(), render=h.sync.render;let finish, calls=0;
  h.sync.begin('present');h.advance(3000);await h.tick();
  const batch=h.sync.manifest, contentHash=batch.slides[0].contentHash;
  h.sync.render=async id=>{calls++;await new Promise(resolve=>{finish=resolve;});return render(id);};
  const exporting=h.sync.tick();await new Promise(resolve=>setImmediate(resolve));
  assert.equal(h.sync.busy,true);assert.equal(calls,1);
  h.sync.receive({type:'previews.request',payload:{syncId:batch.syncId,manifestHash:batch.manifestHash,hashes:[contentHash]}});
  await Promise.all(Array.from({length:8},()=>h.sync.tick()));
  assert.equal(h.binary.length,1);assert.equal(calls,1);assert.equal(h.sync.busy,true);
  h.sync.receive({type:'previews.received',payload:{syncId:batch.syncId,contentHash}});
  finish();await exporting;await h.tick();
  assert.equal(calls,1);assert.equal(h.sync.gate.verified,true);assert.equal(h.released.length,0);
  ready(h.sync);assert.equal(h.released.length,1);
});

test('acknowledging a complete batch before final verification cannot release Present',async()=>{
  const h=harness();h.advance(3000);await h.tick(3);
  const catalog=h.sync.catalog;let calls=0, finish;
  h.sync.catalog=async()=>{if(++calls===2)await new Promise(resolve=>{finish=resolve;});return catalog();};
  h.sync.begin('present');const verifying=h.sync.tick();await new Promise(resolve=>setImmediate(resolve));
  await h.tick();const batch=h.sync.manifest;
  assert.ok(batch.slides.every(s=>s.contentHash));assert.equal(h.sync.gate.verified,false);
  ready(h.sync);assert.equal(h.sync.ready,true);assert.equal(h.released.length,0);
  finish();await verifying;
  assert.equal(h.sync.gate.verified,true);assert.equal(h.sync.ready,false);
  assert.notEqual(h.sync.manifest.syncId,batch.syncId);
  h.sync.receive({type:'previews.ready',payload:{syncId:batch.syncId,manifestHash:batch.manifestHash}});
  assert.equal(h.released.length,0);ready(h.sync);assert.equal(h.released.length,1);
});

test('a phone request arriving during manifest hashing preserves its active batch',async()=>{
  const h=harness();h.advance(3000);await h.tick(3);
  const batch=h.sync.manifest, publishing=h.sync.publish(true);
  const hashes=batch.slides.map(s=>s.contentHash);
  h.sync.receive({type:'previews.request',payload:{syncId:batch.syncId,manifestHash:batch.manifestHash,hashes}});
  assert.equal(await publishing,false);assert.equal(h.sync.manifest,batch);
  assert.deepEqual(h.sync.pending,hashes);
  await h.sync.transfer();assert.equal(h.binary.length,1);assert.equal(h.sync.inFlight,hashes[0]);
});

test('preview export failures are terminal notifications and Retry requires a fresh cache acknowledgement',async()=>{
  const h=harness(), notifications=[];
  h.sync.notify=(...args)=>notifications.push(args);
  const render=h.sync.render;
  h.sync.render=async()=>{throw new Error('Static preview unavailable (validating SVG): external resource.');};
  h.sync.begin('first-attempt');h.advance(3000);await h.tick();
  assert.match(h.sync.error,/external resource/);
  assert.deepEqual(notifications.at(-1),[h.sync.error,'first-attempt','error']);
  assert.equal(h.released.length,0);
  h.sync.connection.canPresent=()=>false;await h.tick();
  assert.equal(notifications.at(-1)[2],'error'); // Connection notices cannot conceal the failure.
  h.sync.connection.canPresent=()=>true;h.sync.render=render;
  h.sync.begin('retry');await h.tick(4);
  assert.equal(h.sync.error,'');assert.equal(h.released.length,0);
  ready(h.sync);assert.equal(h.released[0][0],'retry');
});

test('backpressure before the first image is sent has a bounded no-progress timeout',async()=>{
  const h=harness(), notifications=[];
  h.sync.notify=(...args)=>notifications.push(args);
  h.sync.begin('present');h.advance(3000);await h.tick(4);
  const m=h.sync.manifest;
  h.sync.receive({type:'previews.request',payload:{syncId:m.syncId,manifestHash:m.manifestHash,hashes:[m.slides[0].contentHash]}});
  h.sync.connection.sendPreviewBytes=()=>false;
  await h.tick();assert.equal(h.sync.inFlight,null);
  h.advance(30_001);await h.tick();
  assert.match(h.sync.error,/could not be sent/);
  assert.equal(notifications.at(-1)[2],'error');assert.equal(h.released.length,0);
});

test('a cancelled export cannot apply its late error to a replacement attempt',async()=>{
  const h=harness();let reject;
  h.sync.begin('old-attempt');h.advance(3000);
  h.sync.render=()=>new Promise((resolve,fail)=>{reject=fail;});
  const old=h.sync.tick();await new Promise(r=>setImmediate(r));
  h.sync.cancel();h.sync.begin('new-attempt');
  reject(new Error('Old export failed'));await old;
  assert.equal(h.sync.error,'');assert.equal(h.sync.gate.requestId,'new-attempt');
});

test('a temporary Google limit displays a countdown and resumes without losing prepared slides',async()=>{
  const h=harness(), notifications=[];let calls=0;
  const render=h.sync.render;h.sync.notify=(...args)=>notifications.push(args);
  h.sync.render=async id=>{if(++calls<=2){const error=new Error('Google export rate limit');error.retryAfter=calls*30_000;throw error;}return render(id);};
  h.sync.begin('present');h.advance(3000);await h.tick();
  assert.equal(notifications.at(-1)[2],'waiting');assert.match(notifications.at(-1)[0],/30 seconds/);
  h.advance(1000);await h.tick();assert.equal(calls,1);assert.match(notifications.at(-1)[0],/29 seconds/);
  h.advance(29_000);await h.tick();assert.equal(calls,2);assert.match(notifications.at(-1)[0],/60 seconds/);
  h.advance(60_000);await h.tick(4);
  assert.equal(h.sync.error,'');assert.equal(h.sync.rateLimitAttempts,0);assert.equal(h.released.length,0);
  ready(h.sync);assert.equal(h.released.length,1);
});

test('eight throttled attempts stop with Retry, and Retry cannot bypass the remaining cooldown',async()=>{
  const h=harness(), notifications=[];let calls=0;
  const render=h.sync.render;h.sync.notify=(...args)=>notifications.push(args);
  h.sync.render=async()=>{calls++;const error=new Error('Google export rate limit');error.retryAfter=1000;throw error;};
  h.sync.begin('present');h.advance(3000);await h.tick();
  for(let i=0;i<7;i++){h.advance(1000);await h.tick();}
  assert.equal(calls,8);assert.match(h.sync.error,/Google repeatedly limited/);assert.equal(notifications.at(-1)[2],'error');
  await h.tick(20);assert.equal(calls,8);
  h.sync.reconnect();await h.tick();assert.equal(calls,8);assert.match(h.sync.error,/Google repeatedly limited/);
  h.sync.render=render;h.sync.begin('retry');await h.tick();
  assert.equal(h.renders.length,0);assert.equal(notifications.at(-1)[2],'waiting');
  h.advance(3000);await h.tick(4);ready(h.sync);assert.equal(h.released[0][0],'retry');
});

test('long server cooldowns fail visibly rather than leaving an hours-long spinner',async()=>{
  const h=harness();
  h.sync.render=async()=>{const error=new Error('Google export rate limit');error.retryAfter=600_000;throw error;};
  h.sync.begin('present');h.advance(3000);await h.tick();
  assert.match(h.sync.error,/Wait at least 600 seconds/);assert.equal(h.released.length,0);
});

test('deferral by another tab does not count as a failed request, but the wait is still bounded',async()=>{
  const h=harness();
  h.sync.render=async()=>{const error=new Error('Shared cooldown');error.retryAfter=30_000;error.attempted=false;throw error;};
  h.sync.begin('present');h.advance(3000);await h.tick();
  assert.equal(h.sync.rateLimitAttempts,0);
  for(let i=0;i<6;i++){h.advance(30_000);await h.tick();}
  assert.match(h.sync.error,/Google repeatedly limited/);assert.equal(h.released.length,0);
});

test('notes-only refreshes respect Google cooldown rather than retrying every three seconds',async()=>{
  const h=harness();let calls=0;
  h.sync.notesDue=0;h.sync.catalog=async()=>{calls++;const error=new Error('Google export rate limit');error.retryAfter=30_000;throw error;};
  await h.sync.refreshNotes();assert.equal(calls,1);
  h.advance(3000);await h.sync.refreshNotes();assert.equal(calls,1);
  h.advance(27_000);await h.sync.refreshNotes();assert.equal(calls,2);
});

test('a 60-slide deck resumes at the throttled slide and reuses every prepared export on Present',async()=>{
  const h=harness(), attempts=new Map(), retryTimes=[];const render=h.sync.render;
  const exports=new GoogleExports({now:h.sync.now,wait:async ms=>h.advance(ms),random:()=>0,
    fetch:async id=>{
      const count=(attempts.get(id)??0)+1;attempts.set(id,count);
      if(id==='slide-35')retryTimes.push(h.sync.now());
      return id==='slide-35'&&count<=4 ? new Response('',{status:429})
        : new Response('<svg/>',{headers:{'content-type':'image/svg+xml'}});
    }});
  h.sync.render=async id=>{await exports.text(id,{contentType:'image/svg+xml',label:'Google slide export'});return render(id);};
  h.order(Array.from({length:60},(_,i)=>`slide-${i+1}`));h.snapshot();h.sync.begin('large-deck');h.advance(3000);
  for(let i=0;i<100&&!h.sync.gate.verified;i++){
    await h.tick();
    if(h.sync.retryAt>h.sync.now())h.advance(h.sync.retryAt-h.sync.now());
  }
  assert.equal(h.sync.error,'');assert.equal(h.sync.manifest.slides.length,60);
  assert.equal(h.renders.length,60);assert.equal(attempts.get('slide-35'),5);
  assert.deepEqual(retryTimes.slice(1).map((time,i)=>time-retryTimes[i]),[1000,2000,4000,8000]);
  assert.equal([...attempts.values()].reduce((sum,n)=>sum+n,0),64);
  assert.equal(h.released.length,0);ready(h.sync);assert.equal(h.released.length,1);
  h.sync.begin('present-again');await h.tick(3);
  assert.equal(h.renders.length,60);assert.equal([...attempts.values()].reduce((sum,n)=>sum+n,0),64);
  assert.equal(h.released.length,1);ready(h.sync);assert.equal(h.released.length,2);
});

test('clicking Present cannot clear an oversized editor deck error',async()=>{
  const h=harness(), notifications=[];h.sync.notify=(...args)=>notifications.push(args);
  h.order(Array.from({length:501},(_,i)=>`slide-${i+1}`));h.snapshot();
  h.sync.begin('oversized-deck');h.advance(3000);await h.tick(4);
  assert.match(h.sync.error,/500-slide/);assert.equal(h.renders.length,0);assert.equal(h.released.length,0);
  assert.deepEqual(notifications.at(-1),[h.sync.error,'oversized-deck','error']);
  h.order(['a','b']);h.snapshot();h.sync.begin('smaller-deck');h.advance(3000);await h.tick(4);
  assert.equal(h.sync.error,'');ready(h.sync);assert.equal(h.released[0][0],'smaller-deck');
});

test('preview progress counts only the slides that changed and finishes with Ready to present',async()=>{
  const h=harness(), notifications=[];h.sync.notify=(...args)=>notifications.push(args);
  h.order(['a','b','c']);h.snapshot();h.advance(3000);await h.tick(4);ready(h.sync);
  assert.deepEqual(notifications.filter(n=>n[3]).map(n=>[n[0],n[3]]),[
    ['Preparing slide 1 of 3…',{done:0,total:3}],['Preparing slide 1 of 3…',{done:1,total:3}],
    ['Preparing slide 2 of 3…',{done:1,total:3}],['Preparing slide 2 of 3…',{done:2,total:3}],
    ['Preparing slide 3 of 3…',{done:2,total:3}],['Preparing slide 3 of 3…',{done:3,total:3}],
  ]);
  assert.equal(notifications.at(-1)[0],'Ready to present');
  notifications.length=0;
  h.snapshot({c:'c-edited'});h.advance(3000);await h.tick(4);
  assert.deepEqual(notifications.filter(n=>n[3]).map(n=>[n[0],n[3]]),[
    ['Preparing slide 1 of 1…',{done:0,total:1}],['Preparing slide 1 of 1…',{done:1,total:1}],
  ]);
});

test('cancelling Present mid-batch keeps the slide count when Present is clicked again',async()=>{
  const h=harness(), notifications=[];h.sync.notify=(...args)=>notifications.push(args);
  h.order(['a','b','c']);h.snapshot();
  h.sync.begin('first');h.advance(3000);await h.tick();
  assert.deepEqual(notifications.filter(n=>n[3]).at(-1)[3],{done:1,total:3});
  h.sync.cancel();notifications.length=0;
  h.sync.begin('second');await h.tick();
  assert.deepEqual(notifications.filter(n=>n[3]).map(n=>[n[0],n[1],n[3]])[0],['Preparing slide 2 of 3…','second',{done:1,total:3}]);
});
