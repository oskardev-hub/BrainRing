// Tests executable functions from the actual web source, without a browser.
// Full browser and equipment tests remain separate.
'use strict';
const {test}=require('node:test');
const assert=require('node:assert/strict');
const vm=require('node:vm');
const fs=require('node:fs');
const src=fs.readFileSync(new URL('../../web/original/app.js','file:'+__filename),'utf8');
function part(a,b){const i=src.indexOf(a),j=src.indexOf(b,i+1);assert(i>=0&&j>i);return src.slice(i,j);}
function context(code,globals={}) {
  const ctx=vm.createContext({AbortController,setTimeout,clearTimeout,structuredClone, ...globals});
  vm.runInContext(code,ctx);return ctx;
}
test('request deadline aborts hanging network and hanging response body',async()=>{
  for(const fetch of [async()=>new Promise(()=>{}),async()=>({status:200,json:()=>new Promise(()=>{})})]){
    let signal;
    const ctx=context(part('  async function requestJson(', '  const form ='),{
      ANDROID:false,fetch:(p,o)=>{signal=o.signal;return fetch();}
    });
    await assert.rejects(ctx.requestJson('/arena/og/api/state',{},25),/timeout/i);
    assert.equal(signal.aborted,true);
  }
});
test('structured conflicts are returned, 503 is transport failure, 401 requires pairing',async()=>{
  let status=409;
  const ctx=context(part('  async function requestJson(', '  const form ='),{
    ANDROID:false,fetch:async()=>({status,json:async()=>({res:'stale'})})
  });
  assert.equal((await ctx.call('POST','doc')).res,'stale');
  status=503;await assert.rejects(ctx.call('GET','state'),/unavailable/);
  status=401;await assert.rejects(ctx.call('GET','state'),e=>e.auth===true);
});
test('unchanged panel keeps DOM; active stake protects only its panel',()=>{
  const focused={dataset:{bet:1}},doc={activeElement:focused};
  const panel=(contains=false)=>({contains:()=>contains,scrollTop:12,querySelectorAll:()=>[]});
  const a=panel(true),b=panel();
  const ctx=context('let opKey="same";'+part('  function updatePanel(', '  function onAir('),{document:doc});
  ctx.updatePanel(a,'stake'); assert.equal(a.innerHTML,undefined);
  ctx.updatePanel(b,'score'); assert.equal(b.innerHTML,'score');assert.equal(b.scrollTop,12);
  b.innerHTML='same nodes';ctx.updatePanel(b,'score');assert.equal(b.innerHTML,'same nodes');
  doc.activeElement=null;ctx.updatePanel(a,'stake');assert.equal(a.innerHTML,'stake');
});
test('late timer snapshot does not extend deadline',()=>{
  let now=0;
  const ctx=context('const clock={until:0,left:0};let lastTimedOut=0;'+part('  function syncClock(', '  function paintClock(')+'\nfunction deadline(){return clock.until}',{performance:{now:()=>now}});
  const initial={phase:2,qid:1,left:30000};
  ctx.syncClock(initial,null);assert.equal(ctx.deadline(),30000);
  now=600;ctx.syncClock({phase:2,qid:1,left:29900},initial);assert.equal(ctx.deadline(),30000);
  now=700;ctx.syncClock({phase:2,qid:2,left:30000},initial);assert.equal(ctx.deadline(),30700);
});
test('lost document ACK resolves by exact revision and keeps subsequent local edit',async()=>{
  let attempts=0, sent, remote, timerId=0;
  const ctx=context(`let requestEpoch=0,S={v:2,seq:1,screen:'title'},lamp={active:true},rev=3,online=true;
    const HALL=false,GID='local';function fresh(){return {v:2}};function renderOp(){};function lampLine(){};function toast(){};async function showOperator(){};
    async function takeLamp(state){lamp=state;rev=state.rev;online=true;}
    `+part('  let saving =', '  async function scoredUpdate(')+`
    function dirtyEdit(screen){S.screen=screen;S.seq++;dirty=true;}
    function snapshot(){return {rev,dirty,screen:S.screen,unconfirmed:!!unconfirmedDoc};}
  `,{newTx:()=>7,txCapable:()=>false,setTimeout:()=>++timerId,clearTimeout:()=>{},call:async(method,route,body)=>{
    attempts++;
    if(attempts===1){sent=body;remote=JSON.parse(body);throw Error('lost ACK');}
    if(attempts===2){assert.equal(body,sent);assert.equal(route,'doc?rev=3');return {res:'stale',state:{active:true,rev:4,doc:remote}};}
    assert.equal(route,'doc?rev=4');assert.equal(JSON.parse(body).screen,'question');return {res:'ok',state:{active:true,rev:5,doc:JSON.parse(body)}};
  }});
  ctx.dirtyEdit('board');await ctx.save();assert.equal(ctx.snapshot().unconfirmed,true);
  ctx.dirtyEdit('question');await ctx.save();assert.equal(ctx.snapshot().screen,'question');assert.equal(ctx.snapshot().dirty,true);
  await ctx.save();assert.equal(ctx.snapshot().rev,5);assert.equal(ctx.snapshot().dirty,false);
});
test('rejected document rolls UI back to confirmed state',async()=>{
  const ctx=context(`let requestEpoch=0,S={v:2,seq:1,screen:'question'},lamp={active:true,doc:{v:2,screen:'board'}},rev=1,online=true;
    const HALL=false,GID='local';function fresh(){return {v:2}};function renderOp(){};function lampLine(){};function toast(){};async function showOperator(){};
    async function takeLamp(state){lamp=state;}
    `+part('  let saving =', '  async function scoredUpdate(')+`
    function check(){dirty=true;return save();} function screen(){return S.screen;}
  `,{newTx:()=>7,txCapable:()=>false,call:async()=>({res:'invalid'}),setTimeout:()=>1,clearTimeout:()=>{}});
  await ctx.check();assert.equal(ctx.screen(),'board');
});
test('command is single-flight and carries question scope',async()=>{
  let release, requests=[];
  const ctx=context(`let commandPending=false,online=true,requestEpoch=0,lamp={qid:32};function lampLine(){};function toast(){};
    async function takeLamp(state){lamp=state;online=true;}
    `+part('  const form =', '  // ================================================================== state')+
    '\nfunction busy(){return commandPending;}',{
    call:(method,route,body)=>{requests.push(body);return new Promise(r=>{release=r;});}
  });
  const pending=ctx.cmd('arm',{s:30});
  assert.equal(ctx.busy(),true);
  assert.equal(await ctx.cmd('arm',{s:30}),false);
  assert.deepEqual(requests,['op=arm&qid=32&s=30']);
  release({res:'ok',state:{qid:32}});
  assert.equal(await pending,true);assert.equal(ctx.busy(),false);
});
test('lost question ACK verified by state without resending command',async()=>{
  let requests=[];
  const ctx=context(`let commandPending=false,online=true,requestEpoch=0,lamp={qid:32};function lampLine(){};function toast(){};
    async function takeLamp(state){lamp=state;online=true;}
    `+part('  const form =', '  // ================================================================== state'),{
    call:async(method,route,body)=>{requests.push(method+':'+route);if(method==='POST')throw Error('lost reply');return {state:{qid:77,active:true}};}
  });
  assert.equal(await ctx.cmd('question',{q:77}),true);
  assert.deepEqual(requests,['POST:cmd','GET:state']);
});
test('invalid imported literals fail cleanly instead of looping or exhausting stack',()=>{
  const ctx=context(part('  function parseLiteral(', '  function literal('));
  assert.throws(()=>ctx.parseLiteral('/* not closed',0),/коментар/);
  assert.throws(()=>ctx.parseLiteral('['.repeat(80)+'0'+']'.repeat(80),0),/вкладені/);
  assert.equal(ctx.parseLiteral('{questions:[1,2,3]}',0).questions[2],3);
});
test('backup console preserves the existing copy and edits during upload survive the ACK',async()=>{
  let release, writes=0;
  const ctx=context(`let HALL=false,online=true,view='game',GID='g123',G={title:'a'},PARTIAL=true;
    const lamp={active:true,doc:{game:GID},copy:2,copyId:GID};
    `+part('  const COPY_MAX', '  // "" = fine')+`
    function edit(title){PARTIAL=false;G.title=title;copyDirty=true;}
    function pending(){return copyDirty;}
  `,{TextEncoder,performance,call:()=>{writes++;return new Promise(resolve=>{release=resolve;});}});
  await ctx.syncCopy();assert.equal(writes,0);
  ctx.edit('b');const saving=ctx.syncCopy();ctx.edit('c');
  release({res:'ok'});await saving;assert.equal(ctx.pending(),true);
  const retry=ctx.syncCopy();release({res:'ok'});await retry;
  assert.equal(writes,2);assert.equal(ctx.pending(),false);
});
test('CSV protects imported formulas and preserves signed numeric awards',()=>{
  const ctx=context(part('  const csvCell','  function resultsCsv')+'this.cell=csvCell;');
  assert.equal(ctx.cell(' =1+1'), `"' =1+1"`);
  assert.equal(ctx.cell(-25), '-25');
  assert.equal(ctx.cell('A"B'), '"A""B"');
});

// ---------------------------------------------------------------- R5 protocol
test('R5: lost document ACK is repeated with the SAME operation id and settles on dup',async()=>{
  const routes=[],bodies=[];let attempts=0,ids=0;
  const ctx=context(`let requestEpoch=0,S={v:2,seq:1,screen:'title'},lamp={active:true,srev:3},rev=3,online=true;
    const HALL=false,GID='local';function fresh(){return {v:2}};function renderOp(){};function lampLine(){};function toast(){};async function showOperator(){};
    async function takeLamp(state){lamp=state;rev=state.rev;online=true;}
    function txCapable(){return true;}
    `+part('  let saving =', '  async function scoredUpdate(')+`
    function dirtyEdit(screen){S.screen=screen;S.seq++;dirty=true;}
    function snapshot(){return {rev,dirty,unconfirmed:!!unconfirmedDoc};}
  `,{newTx:()=>++ids,form:o=>Object.entries(o).map(([k,v])=>k+'='+v).join('&'),setTimeout:()=>1,clearTimeout:()=>{},call:async(method,route,body)=>{
    attempts++;routes.push(route);bodies.push(body);
    if(attempts===1)throw Error('lost ACK');
    return {res:'dup',state:{active:true,rev:4,srev:4,doc:JSON.parse(body)}};
  }});
  ctx.dirtyEdit('board');await ctx.save();assert.equal(ctx.snapshot().unconfirmed,true);
  await ctx.save();
  assert.deepEqual(routes,['tx?rev=3&tx=1','tx?rev=3&tx=1'],'same operation id on retry');
  assert.equal(bodies[0],bodies[1]);
  assert.equal(ctx.snapshot().rev,4);assert.equal(ctx.snapshot().unconfirmed,false);assert.equal(ctx.snapshot().dirty,false);
});
test('R5: command is repeated with the same operation id after a transport failure',async()=>{
  const requests=[];let ids=100;
  const ctx=context(`let commandPending=false,online=true,requestEpoch=0,lamp={qid:32,srev:1};function lampLine(){};function toast(){};
    async function takeLamp(state){lamp=state;online=true;}
    `+part('  const form =', '  // ================================================================== state'),{
    crypto:{getRandomValues:a=>{a[0]=++ids;return a;}},
    call:async(method,route,body)=>{requests.push(body);if(requests.length===1)throw Error('lost');return {res:'dup',state:{qid:32,srev:1}};}
  });
  assert.equal(await ctx.cmd('wrong',{g:5}),true);
  assert.equal(requests.length,2);assert.equal(requests[0],requests[1]);
  assert.match(requests[0],/^op=wrong&qid=32&g=5&tx=101$/);
});
test('R5: edition fingerprint ignores key order and library id, changes with content',()=>{
  const ctx=context(part('  function stable(', '  let EDITION'));
  const a={title:'T',teams:[{name:'A',color:'#fff'}],libraryId:'g1'}, b={teams:[{color:'#fff',name:'A'}],title:'T',libraryId:'g2'};
  assert.equal(ctx.editionOf(a),ctx.editionOf(b));
  assert.notEqual(ctx.editionOf(a),ctx.editionOf({...a,title:'T2'}));
  assert.match(ctx.editionOf(a),/^[0-9a-f]{8}$/);
});
const rules=vm.runInNewContext(part('  const tournament =','  function validStakes')+';tournament');
test('R6: stakes respect step, balance and pass',()=>{
  for(const [bet,score,invalid] of [[610,3800,true],[650,600,true],[-50,600,true],[0,-5,false],[50,49,true],[650,650,false],[NaN,600,true]])
    assert.equal(rules.invalidBet(bet,score),invalid);
});
test('R6: event log of the four real auctions',()=>{
 let totals=[3800,2400,1200,2000];
 for(const [t,bet,sign] of [[2,300,1],[4,500,-1],[2,650,1],[2,1000,1]]){
   const out=rules.allocate([1,2,3,4],true,{res:{[t]:sign},bets:{[t]:bet},fx:{double:[2]}});
   assert.equal(out.doubled.length,0);
   assert.equal(Object.keys(out.shown).length,1);
   totals[t-1]+=out.shown[t];
 }
 assert.deepEqual(totals,[3800,4350,1200,1500]);
});
test('R6: writing rounds allow two winners and a manual category override',()=>{
 assert(rules.written({name:'Машина часу'}));
 assert(rules.written({name:'Інше',written:true}));
 assert(!rules.written({name:'Числа',written:false}));
 const out=rules.allocate([1,2,3,4],false,{award:{1:400,4:400},fx:{double:[3]}});
 assert.deepEqual({...out.shown},{1:400,4:400});
});
test('R7: ranks stay in table order',()=>{
 for(const [s,r] of [[[800,400,400,700],[1,3,3,2]],[[800,500,400,700],[1,3,4,2]]])assert.deepEqual(s.map((_,i)=>rules.rank(s,i)),r);
});
test('R7: late papers and exact ties',()=>{
 assert.deepEqual([...rules.closest({1:42,2:4,3:null,4:null},5)],[2]);
 assert.deepEqual([...rules.closest({1:6,2:3,3:null,4:6},6)],[1,4]);
 assert.deepEqual([...rules.closest({1:490,2:490,3:490,4:null},490)],[1,2,3]);
});
test('R7: double expires on miss, guard lasts two completed cells',()=>{
 const d={q:{doubles:[4]},fx:{double:[4]},award:{1:400}};
 assert.equal(rules.allocate([1,2,3,4],false,d).shown[1],400);
 rules.finish(d,31);assert.equal(d.fx.double.length,0);
 d.fx.guard={by:1,t:4,left:2};
 for(const n of [32,33]){d.q={guardBefore:{...d.fx.guard}};rules.finish(d,n);assert.equal(d.fx.guard?.left||0,33-n);}
});
