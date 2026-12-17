'use strict';
const assert = require('node:assert/strict');
const { chromium } = require('playwright');
const { startSim, login } = require('./web_sim.cjs');
const [bin, fw] = process.argv.slice(2);
const fixture = {format:'brainring.arena',version:1,id:'each-audit',title:'Each Auction Audit',
  teams:[{name:'Alpha'},{name:'Beta'},{name:'Passing'}],
  rules:{answerSeconds:120,reveal:'onSelect'},
  blocks:[{id:'b',kind:'sequence',title:'Fixture',questions:[
    {id:'each',type:'auction',price:100,text:'Fixture question',auction:{min:1,max:100,stake:'points',win:'bid',judge:'each'}}
  ]}]};
async function main(){
 const sim = await startSim(bin, fw, 'teams=3');
 const browser = await chromium.launch({executablePath:process.env.BR_CHROMIUM});
 try {
  const p = await browser.newPage({viewport:{width:1440,height:900}});
  await login(p,sim);
  const upload = await p.evaluate(f=>BR.upload(f.id,BRPack.toJsonl(f),0),fixture);
  assert.equal(upload.ok,true,JSON.stringify(upload));
  await p.reload();
  await p.locator('.game-card',{hasText:fixture.title}).getByRole('button',{name:'Грати',exact:true}).click();
  await p.waitForFunction(()=>App.state?.arena?.state==='running'&&!App.busy);
  for(const team of [0,1]) {
   const r=await p.evaluate(t=>act('score.adjust',{team:t,delta:50,q:App.state.arena.q}),team);
   assert.equal(r.ok,true,r.err);
  }
  await p.locator('#dock button.primary').click();
  await p.waitForFunction(()=>App.state.arena.phase==='ready'&&!App.busy);
  await p.locator('#dock button.primary').click();
  await p.waitForFunction(()=>App.state.arena.phase==='bidding'&&!App.busy);
  for(const [team,name] of [[0,'Alpha'],[1,'Beta']]){
   const input=p.getByLabel('Ставка команди '+name);
   await input.fill('10');
   await input.locator('..').getByRole('button',{name:'Зберегти',exact:true}).click();
   await p.waitForFunction(t=>App.state.arena.entries.some(e=>e.team===t&&e.bid===10)&&!App.busy,team);
  }
  await p.getByRole('button',{name:'Закрити ставки',exact:true}).click();
  await p.waitForFunction(()=>App.state.arena.phase==='entry'&&!App.busy);
  const commit=p.getByRole('button',{name:'Зафіксувати результати',exact:true});
  assert.equal(await commit.count(),1,'each auction needs a visible results action after bids close');
  assert.equal(await p.getByRole('row').filter({hasText:'Passing'}).count(),0);
  for(const [team,name,label,mark] of [[0,'Alpha','Вірно','correct'],[1,'Beta','Невірно','wrong']]){
   await p.getByRole('row').filter({hasText:name}).getByRole('button',{name:label,exact:true}).click();
   await p.waitForFunction(([t,m])=>App.state.arena.entries.some(e=>e.team===t&&e.mark===m)&&!App.busy,[team,mark]);
  }
  await commit.click();
  await p.waitForFunction(()=>App.state.arena.phase==='resolved'&&!App.busy);
  assert.deepEqual(await p.evaluate(()=>App.state.teams.map(t=>t.score)),[60,40,0]);
  console.log('PASS real browser + native simulator: each bids, pass, verdicts and score');
 } finally { await browser.close(); sim.stop(); }
}
main().catch(e=>{ console.error(e); process.exitCode=1; });
