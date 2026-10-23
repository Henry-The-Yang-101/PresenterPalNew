import test from 'node:test';
import assert from 'node:assert/strict';
import { DeckSync } from '../scripts/deck-sync.js';

test('cancel stops capture preparation, Retry restarts it, and edits invalidate pending capture', async () => {
  let now=0, invalidations=0, captures=0;
  const connection={state:{peerConnected:true},capabilities:['previews.ws.v1'],canPresent:()=>true,
    sendPreviewMessage:()=>true,sendPreviewBytes:()=>true};
  const sync=new DeckSync({connection,now:()=>now,invalidate:()=>invalidations++,
    catalog:async()=>({slides:['a'],revision:'1'}),
    render:async()=>{captures++;return {dataUrl:'data:image/webp;base64,aGVsbG8=',width:8,height:5};}});
  sync.deckId='deck';
  const snapshot=signature=>sync.snapshot({slides:[{slideId:'a',signature}],saved:true,catalogUrl:'https://docs.google.com/catalog'});
  snapshot('first'); sync.cancel(); now=3000;
  await sync.tick(); assert.equal(captures,0);
  sync.begin('retry'); await sync.tick(); assert.equal(captures,1);
  const before=invalidations; snapshot('edited');
  assert.ok(invalidations>before); assert.equal(sync.entries.get('a').dirty,true);
});
