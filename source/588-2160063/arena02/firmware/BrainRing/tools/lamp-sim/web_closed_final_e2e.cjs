'use strict';
// Native lamp process + normal browser host and hall; no physical devices.
const assert = require('node:assert/strict');
const { chromium } = require('playwright');
const { startSim, watch, login, shots } = require('./web_sim.cjs');
const [bin, fw, dir] = process.argv.slice(2), shot = shots(dir);
const names = ['Соколи', 'Обрій', 'Варта'], scores = [100, 0, 0];
const button = (p, name) => p.getByRole('button', {name, exact:true});

(async () => {
  const sim = await startSim(bin, fw, 'teams=3', 'browser');
  const browser = await chromium.launch({executablePath:process.env.BR_CHROMIUM});
  try {
    const errors = [];
    let p;
    const host = async () => {
      if (p) await p.context().close();
      p = await browser.newPage({viewport:{width:390,height:844}});
      p.setDefaultTimeout(10000);watch(p,errors,'host');
      await login(p,sim);
    };
    await host();
    const h = await browser.newPage({viewport:{width:1280,height:720},reducedMotion:'reduce'});
    watch(h,errors,'hall');h.setDefaultTimeout(10000);
    await h.addInitScript(() => sessionStorage.setItem('br.hall.placed','1'));
    await h.goto(sim.base + '/arena/scenarios/public');

    const upload = await p.evaluate(async names => {
      const game = BRPack.newPackage('closed-final','Фінал сезону');
      game.teams = names.map(name => ({name}));
      game.blocks = [{id:'round',kind:'board',title:'Поле',columns:['Міста'],rows:[100],questions:[
        {id:'q',col:0,row:0,type:'buzzer',text:'Питання',answer:'Тільки для ведучого',price:100}]}];
      return BR.upload(game.id,BRPack.toJsonl(game),0);
    },names);
    assert.ok(upload.ok, JSON.stringify(upload));
    const state = () => p.evaluate(() => BR.json('GET','state'));
    const cmd = (op,args={}) => p.evaluate(async ([op,args]) => {
      const s = await BR.json('GET','state');
      return BR.cmd(op,{...args,boot:s.boot,session:s.arena?.session||0,expectedRev:s.rev});
    },[op,args]).then(x => { assert.ok(x.ok,op+': '+JSON.stringify(x)); return x; });
    const classic = op => p.evaluate(async op => {
      const {g,q,ph,tm,tk} = await Classic.state();
      return Classic.call('POST','cmd',{cid:Classic.cid,n:++Classic.n,op,g,q,ph,tm,tk});
    },op).then(x=>{assert.ok(x.ok,op+': '+JSON.stringify(x));return x.state;});
    const response = suffix => fetch(sim.base+suffix);
    const v1 = '/arena/scenarios/api/v1/', v2 = '/arena/api/v2/';
    const publicClassic = async () => (await response(v2+'public')).json();
    const publicScenario = async () => (await response(v1+'public')).json();
    const scene = name => h.locator('body[data-view='+name+']').waitFor({state:'attached'});
    const panel = () => p.locator('.hall-panel');
    const syncedScore = () => p.waitForFunction(value=>!App.busy && App.state?.teams?.[0]?.score===value,scores[0]);
    const waitHost = (mode,done) => p.waitForFunction(([mode,done])=>!App.busy && App.state?.mode===mode &&
      (!done || App.state.arena?.state==='finished'),[mode,done]);
    const seed = async epoch => {
      await cmd('session.start',{scenario:'closed-final',epoch,rehearsal:false,replace:true});
      await cmd('score.adjust',{q:-1,team:0,delta:scores[0]});
      await syncedScore();
      return (await state()).arena.session;
    };
    const finish = async staged => {
      await button(panel(),'Завершити гру').click();
      const d=p.getByRole('dialog',{name:'Завершити гру?'});
      await d.getByRole('checkbox',{name:'Оголошувати місця по черзі'}).setChecked(staged);
      await button(d,'Завершити гру').click();await waitHost('arena',true);
    };
    const close = async pending => {
      await button(p.locator('#dock'),'Закрити гру').click();
      if (pending) await button(p.getByRole('dialog'),'Закрити без оголошення').click();
      await waitHost('classic',false);
    };
    const held = async () => {
      const legacy=await publicClassic(), generic=await publicScenario();
      assert.equal(legacy.scenariosActive,false);
      assert.equal(legacy.live,false,'public Classic must not render an old scoreboard: '+JSON.stringify(legacy));
      assert.equal(legacy.scores,false);
      assert.deepEqual(legacy.teams,[]);
      for(const key of ['tm','ranking','arena','check'])assert.ok(!Object.hasOwn(legacy,key),'public Classic exposed '+key);
      assert.equal(generic.mode,'classic');
      assert.deepEqual(generic.teams,[]);
      assert.ok(!Object.hasOwn(generic,'closedScenarioHall')&&!Object.hasOwn(legacy,'closedScenarioHall'));
      assert.ok(!Object.hasOwn(generic,'ranking'));
      await scene('logo');await h.locator('#screen .logo').waitFor();
      assert.equal(await h.locator('#screen .scores,#screen .standings,#screen .podium,#screen .final-row').count(),0);
      assert.doesNotMatch((await h.locator('#screen').innerText()),/Соколи|100|Турнірна таблиця/);
    };
    const verifyPrivate = async id => {
      const [s,archive] = await Promise.all([state(),p.evaluate(()=>BR.json('GET','history'))]);
      assert.equal(s.mode,'classic');assert.deepEqual(s.teams.map(t=>t.score),scores);
      assert.equal(s.closedScenarioHall,true);
      await p.getByText('Гру закрито. Зал не бачить підсумків. Оберіть наступну гру.').waitFor();
      assert.equal(await button(p,'Продовжити гру').count(),0,'a closed game is not a running Classic match');
      assert.deepEqual(s.teams.map(t=>t.name),names);
      assert.ok(s.teams.every(t=>t.active));
      const games = archive.games.filter(g=>Number(g.file)===id);
      assert.equal(games.length,1,'single result; no loss or duplicate on Close');
      assert.deepEqual(games[0].summary.teams.map(t=>t.score),scores);
      assert.equal((await response(v1+'history')).status,401);
      assert.equal((await response(v2+'state')).status,401);
    };

    assert.equal((await classic('show_scores')).screen,'scores');
    const id = await seed(1);
    await finish(true);await scene('final');
    assert.equal((await publicScenario()).stage.final.shown,0);
    await button(panel(),'Чорний').click();await scene('blank');
    await close(true);await held();await verifyPrivate(id);
    await shot(h, 'closed-staged-final-curtain');
    await shot(p, 'closed-staged-final-host');
    for(let i=0;i<2;i++){
      const before=await publicClassic();
      await sim.coldBoot();await h.reload();await host();
      assert.notEqual((await publicClassic()).boot,before.boot);
      await held();await verifyPrivate(id);
      assert.equal((await classic('show_scores')).screen,'scores');
      await held();
    }
    // Open, then finish Classic without starting a new game. Neither an old
    // scoreboard selection nor the Classic result phase may release a hold.
    await classic('open');await held();
    await classic('finish');await held();await verifyPrivate(id);
    await classic('restart');
    const initial=await publicClassic();
    assert.ok(initial.live && initial.scores);
    assert.deepEqual(initial.teams.map(t=>t.score),[0,0,0]);
    await classic('open');assert.ok((await sim.post('/sim/press','team=1')).ok);
    await classic('correct');
    assert.deepEqual((await publicClassic()).teams.map(t=>t.score),[1,0,0]);
    assert.equal((await p.evaluate(()=>BR.json('GET','history'))).games.filter(g=>Number(g.file)===id).length,1);
    await sim.coldBoot();await h.reload();await host();
    assert.equal((await state()).closedScenarioHall,undefined,'the release survives a later cold boot too');
    await classic('show_scores');
    assert.deepEqual((await publicClassic()).teams.map(t=>t.score),[1,0,0]);

    // A hidden result remains protected for 1/3 as well, including a score
    // command issued by a legacy pult after the scenario has already begun.
    await classic('hide_scores');const second=await seed(2);
    assert.equal((await classic('show_scores')).screen,'scores');
    await finish(true);await scene('final');
    await button(panel(),'Оголосити наступну команду').click();
    await h.locator('.final-row:not(.hidden)').waitFor();
    assert.equal((await publicScenario()).stage.final.shown,1);
    await button(panel(),'Чорний').click();await scene('blank');
    await close(true);await held();await verifyPrivate(second);

    // A fresh scenario owns an independent zero-score board. The ordinary
    // final and its explicit Classic scores screen still use the old policy.
    await button(p.locator('.game-card.program'),'Грати').click();
    await button(p.getByRole('dialog',{name:'Почати гру з нуля?'}),'Почати з нуля').click();
    await waitHost('arena',false);
    assert.deepEqual((await state()).teams.map(t=>t.score),[0,0,0]);
    await cmd('score.adjust',{q:-1,team:0,delta:scores[0]});await syncedScore();
    await finish(false);await scene('results');
    assert.deepEqual((await publicScenario()).teams.map(t=>t.score),scores);
    await close();assert.equal((await classic('show_scores')).screen,'scores');
    assert.deepEqual((await publicClassic()).teams.map(t=>t.score),scores);
    await h.getByText('Турнірна таблиця', {exact:true}).waitFor();
    assert.deepEqual(errors,[]);
    console.log('PASS closed staged final 0/3 and 1/3: hall/JSON private, two cold process boots, scoped Classic restart/new score, one private history each, ordinary final visible');
  } finally {await browser.close();sim.stop();}
})().catch(e=>{console.error(e);process.exitCode=1;});
