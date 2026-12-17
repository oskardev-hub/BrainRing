'use strict';
// node scripts/journey/board_handoff.cjs SIM_BIN FW_DIR [PRIVATE_SHOT_DIR]
// Small shareable fixture. Every game action uses a visible control. The only
// direct simulator interactions are lamp boot, pairing approval and team press.
const assert = require('node:assert/strict');
const path = require('node:path');
const { chromium } = require('playwright');
const [binary, fw, out] = process.argv.slice(2);
const { startSim, login, watch, shots } = require(path.resolve(fw, 'tools/lamp-sim/web_sim.cjs'));
const shot = shots(out);
const button = (p, name) => p.getByRole('button',{ name, exact: typeof name === 'string' });
const dock = p => p.locator('#dock');
const primary = p => dock(p).locator('button.primary');
const teams = [{name:'Орбіта',color:'#1dabc9'}, {name:'Промінь',color:'#e7b04c'}];
const game = {
  format:'brainring.arena', version:1, id:'stagewalk', title:'Вечір відкриттів', teams,
  rules:{ reveal:'onSelect', falseStart:'ignore', captureSeconds:20, answerSeconds:30 },
  blocks:[0,1].map(i=>({id:'b'+i,title:i?'Поле 2':'Поле 1',kind:'board',columns:['Винаходи'],rows:[100],
    questions:[{id:'q'+i,type:'buzzer',text:i?'Що дає змогу бачити зорі зблизька?':'Що вимірює термометр?',
      answer:i?'Телескоп':'Температуру',row:0,col:0}]}))
};
game.blocks.push({id:'a',kind:'sequence',title:'Аукціон',requires:2,hidden:true,questions:[{
  id:'bid',type:'auction',price:0,text:'Місяць',answer:'Супутник',auction:{judge:'each',win:'bid',stake:'points'}
}]});
const data = g => ({ name:'game.json', mimeType:'application/json', buffer:Buffer.from(JSON.stringify(g)) });
const stage = p => p.locator('.game-card',{hasText:game.title}).first();
const current = p => p.evaluate(()=>BR.json('GET','state'));
const tab = (p,name) => p.locator('#tabs button[data-tab="'+name+'"]').click();
const phase = (p,q,step,block) => p.waitForFunction(([q,step,b])=>{
  const a=App.state?.arena;
  return !App.busy && a?.q===q && a.phase===step && (b===null || a.block===b);
},[q,step,block??null]);
const playCell = async(p,sim,q,replay=false) => {
  await p.locator('[data-focus$=":board-cell:'+q+'"]').click();
  if (replay) await button(p.getByRole('dialog'),'Зіграти повторно').click();
  await phase(p,q,'ready');
  assert.match(await primary(p).innerText(),/Відкрити кнопки/);
  await primary(p).click();
  await phase(p,q,'open');
  assert.equal((await (await sim.post('/sim/press','team=1')).json()).result,1);
  await phase(p,q,'answer');
  await dock(p).locator('button.ok').click();
  await phase(p,q,'resolved');
};

async function setup(p,sim) {
  await login(p,sim);
  await p.locator('.game-card.add input[type=file]').setInputFiles(data(game));
  await stage(p).waitFor();
  await button(stage(p),'Репетиція').click();
  await phase(p,-1,'idle',0);
}
async function transfers(p,sim) {
  const auction = p.locator('select[data-focus$=":block"] option[value="2"]');
  assert.equal(await auction.evaluate(n=>n.disabled),true);
  // The active button must acknowledge the actual next round, without
  // selecting a question, opening answer inputs or replaying a scored cell.
  await playCell(p,sim,0);
  await button(p,'Показати відповідь').click();
  await p.waitForFunction(()=>!App.busy&&App.state.arena.answerShown);
  await shot(p,'next-field');
  assert.match(await primary(p).innerText(),/Далі: Поле 2/);
  assert.equal((await current(p)).arena.q,0);
  await primary(p).click(); await phase(p,-1,'idle',1);
  assert.equal(await auction.evaluate(n=>n.disabled),true);
  assert.equal((await current(p)).arena.answerShown,false);
  await playCell(p,sim,1);
  assert.match(await primary(p).innerText(),/Далі: Аукціон/);
  assert.equal((await current(p)).teams[0].score,200);
  await shot(p,'next-auction');
  // Returning to a completed page intentionally should still offer the
  // remaining section, but not until after a deliberately selected replay.
  await button(p.locator('.question-tools'),'Назад на поле').click();
  await phase(p,-1,'idle',1);
  await p.locator('.board-page').first().click(); await phase(p,-1,'idle',0);
  assert.match(await primary(p).innerText(),/Далі: Аукціон/);
  await playCell(p,sim,0,true);
  const replay=await current(p);
  assert.equal(replay.arena.played,2);
  assert.equal(replay.teams[0].score,300);
  await primary(p).click(); await phase(p,-1,'idle',2);
  assert.equal((await current(p)).teams[0].score,300);
  console.log('PASS completed fields → next unlocked round, old field revisit, deliberate replay, no automatic bid or rewind');
}

async function finish(p) {
  await button(p.locator('.hall-panel'),'Завершити гру').click();
  await button(p.getByRole('dialog'), 'Завершити гру').click();
  await p.waitForFunction(()=> !App.busy && App.state?.arena?.state === 'finished');
}
async function startAfterPractice(p,sim) {
  await tab(p,'settings');
  const row=p.locator('#settings-content .team-row').first();
  await row.getByLabel('Назва команди 1').fill('Вітрила');
  await row.getByLabel('Колір команди 1').fill('#2441f1');
  await button(row,'Зберегти').click();
  await p.waitForFunction(()=>!App.busy && App.state.teams[0].name==='Вітрила' && App.state.teams[0].color.toLowerCase()==='#2441f1');
  await tab(p,'game');
  await finish(p);
  const old=await current(p);
  assert.ok(old.arena.rehearsal);
  await p.reload();
  await p.waitForFunction(()=>App.state?.arena?.state==='finished');
  const commands=[];
  p.on('request',req=>{
    if(req.method()==='POST' && req.url().endsWith('/api/v1/cmd')) commands.push(req.postDataJSON());
  });
  await shot(p,'after-rehearsal');
  assert.match(await primary(p).innerText(),/Почати гру з нуля/);
  const confirm=p.getByRole('dialog',{name:'Почати гру з нуля?'});
  await primary(p).click();
  await button(confirm,'Скасувати').click();
  await p.waitForFunction(()=>!App.starting);
  assert.deepEqual(commands,[]);
  assert.equal((await current(p)).teams[0].score,300);
  await primary(p).click();
  await button(confirm,'Почати з нуля').click();
  await phase(p,-1,'idle',0);
  const now=await current(p);
  assert.equal(now.arena.rehearsal,false);
  assert.notEqual(now.arena.session,old.arena.session);
  assert.equal(now.arena.played,0);
  assert.deepEqual(now.teams.map(t=>t.score),[0,0]);
  const roster=s=>s.teams.map(({name,color,active})=>({name,color,active}));
  assert.deepEqual(roster(now),roster(old));
  assert.deepEqual(commands.map(c=>c.op),['session.start']);
  assert.equal(commands[0].session,old.arena.session);
  assert.equal(commands[0].expectedRev,old.rev);
  assert.ok(commands[0].scenarioRev>0);
  assert.equal(await p.evaluate(async()=>(await BR.json('GET','history')).games.length),0);
  console.log('PASS cancellation, then a single revision-pinned live start: edited names, colours, zero scores, no rehearsal history');
}

async function gated(browser,mode) {
  const sim=await startSim(binary,fw,'teams=2','browser');
  const p=await browser.newPage({viewport:{width:360,height:740},reducedMotion:'reduce'});
  p.setDefaultTimeout(6000);
  const errors=[];
  watch(p,errors,'gated');
  let peer;
  try {
    await setup(p,sim);
    await playCell(p,sim,0);
    if (mode==='withdrawn') {
      await tab(p,'settings');
      await p.locator('#settings-content .team-row input[type=checkbox]').nth(1).uncheck();
      await p.waitForFunction(()=> !App.busy && !App.state.teams[1].active);
      await tab(p,'game');
    }
    await finish(p);
    const before=await current(p);
    const commands=[];
    p.on('request',req=>{
      if(req.method()==='POST' && req.url().endsWith('/api/v1/cmd')) commands.push(req.postDataJSON().op);
    });
    if (mode==='withdrawn') {
      assert.equal(await button(dock(p),'Почати гру з нуля').count(),0);
      assert.equal((await current(p)).teams[1].active,false);
      assert.ok(await button(dock(p),'Закрити гру').isEnabled());
    } else {
      await primary(p).click();
      const confirm=p.getByRole('dialog',{name:'Почати гру з нуля?'});
      await confirm.waitFor();
      peer=await browser.newPage();
      peer.setDefaultTimeout(6000); watch(peer,errors,'peer');
      await login(peer,sim,'#tabs');
      await tab(peer,'library');
      if (mode==='changed') {
        const patch=JSON.parse(JSON.stringify(game));
        patch.blocks[0].questions[0].answer='ТемпературИ';
        assert.equal(data(patch).buffer.length,data(game).buffer.length);
        const saved=peer.waitForResponse(r=>r.request().method()==='PUT' && r.url().includes('/scenario?'));
        await peer.locator('#tab-library input[type=file]').first().setInputFiles(data(patch));
        await button(peer.getByRole('dialog'),'Замінити').click();
        assert.ok((await saved).ok());
        await button(confirm,'Почати з нуля').click();
        await p.waitForFunction(()=> !App.starting);
        await p.getByText(/Сценарій на лампі змінився/).waitFor();
        const same=await current(p);
        assert.equal(same.arena.session,before.arena.session);
        assert.equal(same.teams[0].score,100);
      } else {
        await button(peer.locator('.game-row',{hasText:game.title}),'Грати').click();
        await phase(peer,-1,'idle',0);
        const live=await current(peer);
        await p.waitForFunction(session=>App.state?.arena?.session===session,live.arena.session);
        await button(confirm,'Почати з нуля').click();
        await p.waitForFunction(()=> !App.starting);
        assert.equal((await current(p)).arena.session,live.arena.session);
      }
    }
    assert.deepEqual(commands,[]);
    assert.deepEqual(errors,[]);
    console.log('PASS no replacement after rehearsal:',mode);
  } finally { await peer?.close(); await p.close(); sim.stop(); }
}

async function ordinaryBack(browser) {
  const sim = await startSim(binary, fw, 'teams=2', 'browser');
  const p = await browser.newPage({viewport:{width:412,height:915}, reducedMotion:'reduce'});
  p.setDefaultTimeout(5000);
  try {
    await login(p, sim);
    const local = structuredClone(game);
    local.id = 'regularback'; local.title = 'Незавершене поле';
    local.blocks = [local.blocks[0]];
    local.blocks[0].rows = [100,200];
    local.blocks[0].questions.push({...local.blocks[0].questions[0], id:'q2', row:1, price:200});
    await p.locator('.game-card.add input[type=file]').setInputFiles(data(local));
    await button(p.locator('.game-card', {hasText:local.title}).first(), 'Репетиція').click();
    await phase(p,-1,'idle',0);
    await playCell(p,sim,0);
    assert.equal(await p.getByRole('button',{name:/^Назад на поле/}).count(), 1);
    assert.match(await primary(p).innerText(), /Назад на поле/);
    assert.equal(await button(p.locator('.question-tools'),'Назад на поле').count(), 0);
    await primary(p).click();
    await phase(p,-1,'idle',0);
    console.log('PASS ordinary question: exactly one Back to board action when the board is not complete');
  } finally { await p.close(); sim.stop(); }
}

async function main() {
  const sim=await startSim(binary,fw,'teams=2','browser');
  let browser;
  try {
    browser=await chromium.launch({executablePath:process.env.BR_CHROMIUM});
    const p=await browser.newPage({viewport:{width:412,height:915},reducedMotion:'reduce'});
    const errors=[]; watch(p,errors,'pult'); p.setDefaultTimeout(5000);
    await setup(p,sim);
    await transfers(p,sim);
    await startAfterPractice(p,sim);
    for (const mode of ['withdrawn','changed','other host']) await gated(browser,mode);
    await ordinaryBack(browser);
    assert.deepEqual(errors,[]);
  } finally { await browser?.close(); sim.stop(); }
}
main().catch(e=>{console.error(e);process.exitCode=1;});
