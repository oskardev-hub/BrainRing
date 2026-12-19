'use strict';
// Two host browsers, one native lamp, an unfinished keyboard entry and a
// missed whole replay of the same board cell. No real devices or files.
const assert = require('node:assert/strict'), path = require('node:path');
const {chromium} = require('playwright');
const [bin,fw,out] = process.argv.slice(2);
const {startSim,login,watch,shots} = require(path.resolve(fw,'tools/lamp-sim/web_sim.cjs'));
const shot = shots(out), button = (root,name) => root.getByRole('button',{name,exact:true});
const names = ['Сині','Сонце'];
const game = {format:'brainring.arena',version:1,id:'draft-check',title:'Чернетки ведучого',teams:names.map(name=>({name})),
  rules:{writeSeconds:240},blocks:[{id:'b',kind:'board',columns:['Число','Оцінка','Ставка','Вибір'],rows:[100],questions:[
    {id:'n',col:0,row:0,type:'numeric',target:-5,awards:[100],text:'Число?'},
    {id:'w',col:1,row:0,type:'written',text:'Ваша відповідь?'},
    {id:'a',col:2,row:0,type:'auction',auction:{stake:'count'},text:'Ставка?'},
    {id:'m',col:3,row:0,type:'buzzer',rules:{buzzer:false},text:'Хто відповідає?'}
  ]}]};
const at = (p,phase,q) => p.waitForFunction(([phase,q])=>!App.busy && App.state?.arena?.phase===phase &&
  (q===undefined || App.state.arena.q===q),[phase,q]);
const send = async (p,op,args={}) => {
  const r = await p.evaluate(async ([op,args])=>{await poll(true); return actionFor(App.state)(op,args);},[op,args]);
  assert.equal(r.ok,true,op+' '+JSON.stringify(r));
};
async function run(browser) {
  const sim=await startSim(bin,fw,'teams=2&auto=0','browser'), errors=[];
  const a=await browser.newContext({viewport:{width:390,height:844},reducedMotion:'reduce'}),
    b=await browser.newContext({viewport:{width:1366,height:820},reducedMotion:'reduce'});
  try {
    const p=await a.newPage(), other=await b.newPage();
    for(const [page,label] of [[p,'phone'],[other,'desk']]){watch(page,errors,label);page.setDefaultTimeout(8000);await login(page,sim);}
    await other.locator('.game-card.add input[type=file]').setInputFiles({name:'board.json',mimeType:'application/json',buffer:Buffer.from(JSON.stringify(game))});
    await button(other.locator('.game-card',{hasText:game.title}),'Грати').click();
    await at(other,'idle',-1);
    const next=()=>send(other,'next'), select=(q,replay=false)=>send(other,'select',{q,replay});
    await select(0); await next(); await at(p,'writing',0);
    const value=i=>p.getByLabel('Число команди '+names[i],{exact:true});
    const remote=i=>other.getByLabel('Число команди '+names[i],{exact:true});
    const remoteValue=async n=>{
      await remote(1).fill(String(n)); await button(remote(1).locator('..'),'Зберегти').click();
      await p.waitForFunction(n=>App.state.arena.entries.some(e=>e.team===1 && e.value===n), n);
    };
    // A physical key, not fill(): number inputs hide a lone sign from .value.
    await value(0).focus();await p.keyboard.type('-');await remoteValue(10);
    await p.keyboard.type('5');
    assert.equal(await value(0).inputValue(),'-5','lamp refresh swallowed the minus and changed the answer');
    await value(0).fill('');await p.keyboard.type('1.');await remoteValue(11);
    assert.equal(await value(0).inputValue(),'1.','fraction separator survived a redraw');
    await p.keyboard.type('25');assert.equal(await value(0).inputValue(),'1.25');
    await value(0).fill('');await p.keyboard.type('1e-');await remoteValue(12);
    assert.equal(await value(0).inputValue(),'1e-','unfinished exponent survived a redraw');
    const submits=[];p.on('request',r=>{if(r.url().endsWith('/api/v1/cmd')) submits.push(r.postDataJSON().op);});
    await button(p,'Зафіксувати результати').click();
    await p.getByText(/Введіть допустиме число/).last().waitFor();
    assert.deepEqual(submits,[], 'invalid draft must not clear a lamp value or close the round');
    await value(0).fill('-5');await button(p,'Зафіксувати результати').click();await at(p,'resolved',0);
    assert.deepEqual(await p.evaluate(()=>App.state.teams.map(t=>t.score)),[100,0]);
    console.log('PASS two hosts: sign, fraction, exponent; invalid commit sent no command; real score 100:0');
    // Reopen the same cell. Miss the entire close/replay on the first host.
    const replay=async (q,phase,prepare,resolve,after)=>{
      await select(q,q===0);await next();await at(p,phase,q);await prepare();
      await a.setOffline(true);
      try {await p.waitForFunction(()=>document.getElementById('conn').dataset.connection==='offline');
        await resolve();await select(q,true);await next();await after();}
      finally {await a.setOffline(false);}
      await p.waitForFunction(()=>document.getElementById('conn').dataset.connection==='online');
      await at(p,phase,q);
    };
    await replay(0,'writing',()=>value(0).fill('73'),async()=>{
      await send(other,'value',{q:0,team:1,value:34});await next();await send(other,'entries.commit',{q:0});
    },()=>send(other,'value',{q:0,team:1,value:41}));
    assert.equal(await value(0).inputValue(),'','do not resubmit 73 in a different play');
    assert.equal(await value(1).inputValue(),'41');await next();await send(other,'entries.commit',{q:0});
    const pts=p.getByLabel('Бали команди '+names[0],{exact:true});
    await replay(1,'writing',()=>pts.fill('58'),async()=>{
      await send(other,'mark',{q:1,team:1,mark:'correct'});await next();await send(other,'entries.commit',{q:1});
    },async()=>{});
    assert.equal(await pts.inputValue(),'','old points cannot be awarded on replay');await next();
    await send(other,'mark',{q:1,team:1,mark:'correct'});await send(other,'entries.commit',{q:1});
    const bid=p.getByLabel('Ставка команди '+names[0],{exact:true});
    await replay(2,'bidding',()=>bid.fill('15'),async()=>{
      await send(other,'bid',{q:2,team:1,value:4});await send(other,'bids.close',{q:2,team:-1});
      await send(other,'judge',{q:2,team:1,ok:true});
    },async()=>{});
    assert.equal(await bid.inputValue(),'','old bids cannot decide a replay');await send(other,'question.close',{q:2});
    const choice=p.getByLabel('Команда для ручної відповіді');
    await replay(3,'open',()=>choice.selectOption('0'),async()=>{
      await send(other,'judge',{q:3,team:1,ok:true});
    },async()=>{});
    assert.equal(await choice.inputValue(),'-1','do not suggest an earlier respondent on replay');
    assert.deepEqual(errors,[]);
    const fits=p=>p.evaluate(()=>document.documentElement.scrollWidth<=innerWidth+1);
    assert.ok(await fits(p));assert.ok(await fits(other));await shot(p,'host-phone');await shot(other,'host-desktop');
    console.log('PASS disconnected host: same-cell numeric, written, bid and manual selection; 390/1366px no page overflow');
  } finally {await a.close();await b.close();sim.stop();}
}
(async()=>{const browser=await chromium.launch({executablePath:process.env.BR_CHROMIUM});try{await run(browser);}finally{await browser.close();}})().catch(e=>{console.error(e);process.exitCode=1;});
