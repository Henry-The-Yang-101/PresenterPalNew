import test from 'node:test';
import assert from 'node:assert/strict';
import vm from 'node:vm';
import {readFileSync} from 'node:fs';
const context = vm.createContext({ URL, URLSearchParams });
vm.runInContext(readFileSync(new URL('../scripts/slides-adapter.js', import.meta.url),'utf8'),context);
const adapter = context.PresenterSlides;
const location = new URL('https://docs.google.com/presentation/u/1/d/deck-123/localpresent?slide=id.old');
function doc(number, wrappers) {
  const option = {getAttribute: name => name === 'aria-posinset' ? String(number) : '5'};
  return {querySelector: () => option, querySelectorAll: () => wrappers.map(([id,n,hidden])=>({
    style: {display:hidden?'none':''}, getAttribute:()=>null,
    querySelector:()=>({getAttribute:()=>`Slide ${n} of 5: Title`}), querySelectorAll:()=>[{id}],
  }))};
}
test('active-slide identity agrees with navbar during overlapping slide transitions',()=>{
  const value=adapter.read(doc(3,[['old',2],['current',3]]),location);
  assert.equal(value.slideId,'current'); assert.equal(value.slideNumber,3);
  assert.equal(adapter.read(doc(3,[['a',3],['b',3]]),location),null);
  assert.equal(adapter.read(doc(3,[['old',2]]),location),null);
});
test('export targets the requested slide and retains the selected Google account',()=>{
  const url=new URL(adapter.exportUrl(location,'slide-5'));
  assert.equal(url.pathname,'/presentation/u/1/d/deck-123/export/svg');
  assert.equal(url.searchParams.get('pageid'),'slide-5');
  assert.equal(location.searchParams.get('slide'),'id.old');
  assert.throws(()=>adapter.exportUrl(location,'../other'));
});
