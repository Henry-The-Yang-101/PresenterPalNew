import test from 'node:test';
import assert from 'node:assert/strict';
import { PresentationCoordinator, validState } from '../scripts/presentation.js';
const state = { mode: 'presenting', deckId: 'deck', slideId: 'slide-2', slideNumber: 2, slideCount: 5 };
function harness() {
  const sent = [], previews = [], commands = [];
  let count = 0;
  const c = new PresentationCoordinator({ publish: s => sent.push(s), requestPreview: (p,s) => previews.push(s), uuid: () => `run-${++count}` });
  const player = { postMessage: m => commands.push(m) };
  return {c, sent, previews, commands, player};
}
test('keyboard observations and phone navigation share one state publisher; commands never infer position', () => {
  const h = harness(); h.c.observe(h.player, state);
  h.c.navigate('slide.next');
  assert.equal(h.sent.length, 1);
  assert.deepEqual(h.commands, [{type:'navigate',command:'slide.next'}]);
  h.c.observe(h.player, state); // Native animation step keeps the same slide.
  assert.equal(h.sent.at(-1).slideNumber, 2);
  assert.equal(h.sent.at(-1).seq, 2);
  h.c.observe(h.player, {...state, slideId:'slide-4',slideNumber:4}); // Keyboard jump.
  assert.equal(h.sent.at(-1).slideNumber, 4);
  assert.equal(h.sent.at(-1).instanceId, h.sent[0].instanceId);
});
test('editor idle cannot overwrite the active player, and exiting emits idle', () => {
  const h = harness(); h.c.observe(h.player, state);
  h.c.observe({}, {mode:'idle',deckId:'deck'});
  assert.equal(h.sent.length, 1);
  h.c.disconnect(h.player);
  assert.equal(h.sent.at(-1).mode, 'idle');
  assert.equal(h.sent.at(-1).seq, 2);
  assert.equal(h.c.navigate('slide.next'), false);
  h.c.observe(h.player,state);
  assert.notEqual(h.sent.at(-1).instanceId,h.sent[0].instanceId);
});
test('reconnect requests observed state and never replays a navigation command', () => {
  const h = harness(); h.c.observe(h.player,state); h.c.navigate('slide.previous'); h.c.sync();
  assert.deepEqual(h.commands, [{type:'navigate',command:'slide.previous'},{type:'sync'}]);
});
test('invalid observation and injected routing fields cannot reach transport', () => {
  for (const s of [{...state,sessionId:'other'}, {...state,slideNumber:6}, {...state,slideId:'../other'}, {...state,mode:'idle'}]) assert.equal(validState(s),false);
  const h=harness(); h.c.observe(h.player,{...state,slideCount:0}); assert.equal(h.sent.length,0);
});

test('only the active player receives commands when another player frame appears',()=>{
  const h=harness(); const other={postMessage:()=>assert.fail('second player must not receive commands')};
  h.c.observe(h.player,state); h.c.observe(other,{...state,slideNumber:4,slideId:'slide-4'});
  h.c.navigate('slide.next'); assert.equal(h.sent.at(-1).slideNumber,2);
  assert.equal(h.commands.length,1);
});
test('pointer updates go only to the active player and are never replayed', () => {
  const h = harness();
  assert.equal(h.c.pointer({ x: 0.5, y: 0.5, color: '#EA4D47' }), false);
  h.c.observe(h.player, state);
  assert.equal(h.c.pointer({ x: 0.5, y: 0.5, color: '#EA4D47' }), true);
  assert.deepEqual(h.commands, [{ type: 'pointer', x: 0.5, y: 0.5, color: '#EA4D47' }]);
  h.c.sync();
  assert.equal(h.commands.length, 2);
  assert.equal(h.sent.length, 1); // Pointer traffic never touches presentation state.
});

test('pen commands target only the matching slide in the current run', () => {
  const h = harness();
  h.c.observe(h.player, { ...state, penSupported: true, penColorSupported: true });
  const { instanceId, slideId } = h.c.latest;
  h.c.pen('pen.erase', { instanceId: 'old-run', slideId });
  h.c.pen('pen.erase', { instanceId, slideId: 'old-slide' });
  assert.deepEqual(h.commands, []);
  h.c.pen('pen.update', { instanceId, slideId, x: 0.5, y: 0.5, strokeId: 'one', color: '#4A4AFF' });
  h.c.pen('pen.undo', { instanceId, slideId });
  assert.deepEqual(h.commands, [
    { type: 'pen.update', slideId, x: 0.5, y: 0.5, strokeId: 'one', color: '#4A4AFF' },
    { type: 'pen.undo', slideId, x: undefined, y: undefined, strokeId: undefined, color: undefined },
  ]);
});
