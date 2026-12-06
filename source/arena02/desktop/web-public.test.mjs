import {readFileSync} from 'node:fs';
import {runInNewContext} from 'node:vm';
import assert from 'node:assert/strict';
const header=readFileSync(new URL('../firmware/BrainRing/src/adapters/ArenaPublicPage.h',import.meta.url),'utf8');
const script=header.split('<script>')[1].split('</script>')[0];
// Exercise the exact decoder served by the controller, without the DOM.
const decode=runInNewContext(script.split('// UI follows')[0]+'\ndecodePublic;');
const [hidden,final,unavailable]=readFileSync(0,'utf8').trim().split('\n');
assert.equal(decode(hidden).active,true);
assert.equal(decode(hidden).scores.length,0);
assert.equal(decode(final).scores.length,32);
assert.equal(decode(final).scores[0],123);
assert.equal(decode(final).scores[31],-37);
assert.equal(decode(unavailable).active,false);
assert.equal(decode(unavailable).scores.length,0);
assert.throws(()=>decode(final.slice(0,128)+hidden.slice(128)));
assert.throws(()=>decode(final.slice(1)));
const mutate=(hex,index,value)=>{
  const b=Buffer.from(hex,'hex');b[index]=value;
  const base=index<64?0:64;
  b[base+63]=b.subarray(base,base+63).reduce((a,x)=>a^x,0);
  return b.toString('hex');
};
assert.throws(()=>decode(mutate(hidden,31,1)));
assert.throws(()=>decode(mutate(final,16,99)));
assert.throws(()=>decode(mutate(mutate(final,26,3),90,3)));
assert.throws(()=>decode(mutate(mutate(hidden,11,3),75,3)));
console.log('PASS browser public decoder: controller vectors, score disclosure, page consistency, corruption rejection');
