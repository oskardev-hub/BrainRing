// Fast tests of the actual embedded console script, independent of Chrome
// permissions and physical monitor availability.
// Run: node --test tools/lamp-sim/stage_popup.test.cjs
'use strict';
const { readFileSync }=require('node:fs');
const vm=require('node:vm');
const assert=require('node:assert/strict');
const { test }=require('node:test');

const html=readFileSync(new URL('../../web/operator/console.html','file:'+__filename),'utf8');
const code=html.slice(html.indexOf('const STAGE_URL='),html.indexOf('const WHY='));
const first={left:1440,top:0,width:1920,height:1080,availLeft:1440,availTop:0,availWidth:1920,availHeight:1080};
const second={...first,left:3360,availLeft:3360};
const origin='https://brainring.local';
function popup(events,label,ready=true){
  return {
    ready,closed:false,location:{origin,pathname:'/arena/public'},
    document:{body:{classList:{contains:x=>x==='stagewin'}},
      getElementById:id=>id==='veil'?{classList:{contains:x=>x==='off'&&ready}}:null},
    focus(){events.push(label+':focus')},
    close(){events.push(label+':close');this.closed=true}
  };
}
function fixture(){
  let ms=0;
  const events=[],opened=[],results=[];
  const ctx=vm.createContext({location:{origin},Date:{now:()=>ms},setTimeout:f=>{ms+=100;f()},
    window:{open(...args){opened.push(args);events.push('open');return results.shift()}}});
  vm.runInContext(code,ctx);
  return {events,opened,results,at:sc=>ctx.openAt(sc)};
}

test('same screen reuses the active viewer rather than reloading it',async()=>{
  const x=fixture(),old=popup(x.events,'old');x.results.push(old);
  assert.equal(await x.at(first),true);
  assert.equal(await x.at(first),true);
  assert.equal(await x.at(null),true);
  assert.deepEqual(x.events,['open','old:focus','old:focus']);
  assert.equal(x.opened[0][1],'bible-arena-stage');
});

test('blocked replacement never closes old viewer; manual fallback still finds it',async()=>{
  const x=fixture(),old=popup(x.events,'old');x.results.push(old,null);
  assert.equal(await x.at(first),true);
  assert.equal(await x.at(second),false);
  assert.equal(old.closed,false);
  assert.equal(x.opened[1][1],'_blank');
  assert.equal(await x.at(null),true);
  assert.deepEqual(x.events,['open','open','old:focus']);
});

test('loading failure discards the candidate, not the active viewer',async()=>{
  const x=fixture(),old=popup(x.events,'old'),candidate=popup(x.events,'new',false);
  x.results.push(old,candidate);
  assert.equal(await x.at(first),true);
  assert.equal(await x.at(second),null);
  assert.equal(old.closed,false);
  assert.equal(candidate.closed,true);
  assert.deepEqual(x.events,['open','open','new:close','old:focus']);
});

test('successful replacement waits for live viewing before closing old window',async()=>{
  const x=fixture(),old=popup(x.events,'old'),candidate=popup(x.events,'new');
  let checks=0;
  candidate.document.getElementById=()=>({classList:{contains:()=>{
    assert.equal(old.closed,false);
    return ++checks===3;
  }}});
  x.results.push(old,candidate);
  assert.equal(await x.at(first),true);
  assert.equal(await x.at(second),true);
  assert.equal(checks,3);
  assert.equal(old.closed,true);
  assert.equal(candidate.closed,false);
  assert.equal(candidate.name,'bible-arena-stage');
  assert.deepEqual(x.events,['open','open','old:close']);
});
