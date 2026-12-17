'use strict';
// node web_final_interrupt_e2e.cjs SIM FW
// Real Chromium, the native lamp simulator and its persistent checkpoint.
const assert = require('node:assert/strict');
const { chromium } = require('playwright');
const { startSim, watch, login } = require('./web_sim.cjs');
const [bin, fw] = process.argv.slice(2);
const scores = [111, 379, 845], names = ['Варта', 'Обрій', 'Соколи'];
const button = (p, name) => p.getByRole('button', {name, exact:true});

(async () => {
  const sim = await startSim(bin, fw, 'teams=3', 'browser');
  const browser = await chromium.launch({executablePath:process.env.BR_CHROMIUM});
  try {
    const errors = [], writes = [];
    const p = await browser.newPage({viewport:{width:390,height:844}});
    const h = await browser.newPage({viewport:{width:1280,height:720},reducedMotion:'reduce'});
    p.setDefaultTimeout(8000); h.setDefaultTimeout(8000);
    watch(p,errors,'host'); watch(h,errors,'hall');
    p.on('request', r => { if (r.method() === 'POST' && r.url().endsWith('/api/v1/cmd')) writes.push(r.postDataJSON()); });
    await login(p,sim);
    const upload = await p.evaluate(async names => {
      const pkg = BRPack.newPackage('final-proof','Вечір запитань');
      pkg.teams = names.map(name => ({name}));
      pkg.blocks = [{id:'welcome',kind:'info',title:'Знайомство',text:'Правила гри'},
        {id:'round',kind:'board',title:'Поле',columns:['Міста'],rows:[100],questions:[
          {id:'question',col:0,row:0,type:'buzzer',text:'Питання',answer:'Відповідь',price:100}]}];
      const r = await BR.upload(pkg.id,BRPack.toJsonl(pkg),0);
      await loadLibrary(true);
      return r;
    },names);
    assert.ok(upload.ok,JSON.stringify(upload));
    const cmd = (op,args={}) => p.evaluate(async ([op,a]) => {
      const s = await BR.json('GET','state');
      return BR.cmd(op,{...a,boot:s.boot,session:s.arena?.session||0,expectedRev:s.rev});
    },[op,args]).then(r => { assert.ok(r.ok,op + ': ' + JSON.stringify(r)); return r; });
    const opened = () => h.locator('.final-row:not(.hidden)');
    const scene = v => h.locator('body[data-view=' + v + ']').waitFor({state:'attached'});
    const host = (state,view) => p.waitForFunction(([state,view]) => !App.busy &&
      App.state?.arena?.state === state && (view === undefined || App.state.arena.view === view),[state,view]);
    const pub = async () => {
      const r = await fetch(sim.base + '/arena/scenarios/api/v1/public');
      assert.equal(r.status,200); return r.json();
    };
    const panel = p.locator('.hall-panel');
    const verifyCurtain = async (view,count) => {
      await scene(view);
      const s = await pub();
      assert.equal(s.view,view, 'wrong public scene');
      assert.equal(s.ranking,undefined, 'generic order behind the curtain');
      assert.equal(await h.locator('.scores .team,.podium .step').count(),0,'ordinary scoreboard behind the curtain');
      assert.ok(s.teams.every(t => !Object.hasOwn(t,'score')),'public team totals behind the curtain');
      const all = [];
      const walk = node => { if (node && typeof node === 'object') {
        if (Object.hasOwn(node,'score')) all.push(node.score);
        Object.values(node).forEach(walk);
      }};
      walk(s);
      assert.deepEqual(all,view === 'final' ? scores.slice(0,count).reverse() : [],'unexpected score in full public DTO');
      if (view === 'final') {
        assert.equal(s.stage.final.shown,count);
        assert.equal(s.stage.final.total,3);
        assert.deepEqual(s.stage.final.ranking.map(r=>r.team),Array.from({length:count},(_,i)=>count-i-1));
      }
      await h.waitForFunction(n=>document.querySelectorAll('.final-row:not(.hidden)').length===n,view === 'final' ? count : 0);
      assert.deepEqual(await opened().locator('b').allTextContents(),view === 'final' ? names.slice(0,count).reverse() : []);
    };
    const reboot = async (v,n) => {
      const [boot,id] = await p.evaluate(()=>[App.state.boot,App.state.arena.session]);
      assert.ok((await sim.post('/sim/reboot','')).ok);
      await Promise.all([p.reload(),h.reload()]);
      await p.waitForFunction(old => !App.busy && App.state?.boot && App.state.boot !== old,boot);
      assert.equal(await p.evaluate(()=>App.state.arena.session), id);
      await verifyCurtain(v,n);
    };
    const seed = async epoch => {
      await cmd('session.start',{scenario:'final-proof',epoch,rehearsal:false,replace:true});
      await host('running','auto');
      await cmd('block',{block:1});
      for (const [team,delta] of scores.entries()) await cmd('score.adjust',{q:-1,team,delta});
      await p.waitForFunction(want => !App.busy && App.state.teams.every((t,i)=>t.score===want[i]),scores);
    };
    const finish = async (staged) => {
      await button(panel,'Завершити гру').click();
      const d=p.getByRole('dialog',{name:'Завершити гру?'});
      const input=d.getByRole('checkbox',{name:'Оголошувати місця по черзі'});
      assert.ok(await input.isChecked());
      if (!staged) await input.uncheck();
      await button(d,'Завершити гру').click();
      await host('finished',staged?'final':undefined);
    };
    const allResults = async sceneBefore => {
      await button(panel,'Підсумки').click();
      const d=p.getByRole('dialog',{name:'Показати всі місця одразу?'});
      await d.waitFor();
      await verifyCurtain(sceneBefore,0);
      return d;
    };

    await h.addInitScript(() => sessionStorage.setItem('br.hall.placed','1'));
    await h.goto(sim.base+'/arena/scenarios/public');
    await seed(2010);
    await finish(true);
    await verifyCurtain('final',0);

    await button(panel,'Чорний').click();
    await verifyCurtain('blank',0);
    await reboot('blank',0);
    await reboot('blank',0); // reboot again from the simulator's fresh restore checkpoint
    const beforeBlankResult = writes.length;
    let dialog = await allResults('blank');
    await button(dialog,'Скасувати').click();
    assert.equal(writes.length,beforeBlankResult,'cancel must not post');
    await verifyCurtain('blank',0);
    await button(panel,'Повернути оголошення').click();
    await verifyCurtain('final',0);
    await button(panel,'Оголосити наступну команду').click();
    await verifyCurtain('final',1);
    await panel.getByRole('button',{name:/Кубики/}).click();
    await verifyCurtain('dice',1);
    assert.equal(await h.locator('.dice .die').count(),2);
    assert.equal((await pub()).stage.dice.values.length,2);
    dialog = await allResults('dice');
    await button(dialog,'Скасувати').click();
    await verifyCurtain('dice',1);
    // A generic cue from an older host must not unmask the rest.
    await cmd('view',{view:'auto'});
    await verifyCurtain('final',1);
    await host('finished','final');
    await panel.getByRole('button',{name:/Кубики/}).click();
    await verifyCurtain('dice',1);
    await reboot('final',1);
    await button(panel,'Оголосити наступну команду').click();
    await verifyCurtain('final',2);
    await button(panel,'Сховати місце').click();
    await verifyCurtain('final',1);

    await button(panel,'Підсумки').click();
    dialog = p.getByRole('dialog',{name:'Показати всі місця одразу?'});
    await button(dialog,'Показати всі місця').click();
    await scene('results');
    assert.deepEqual((await pub()).teams.map(t=>t.score),scores);
    assert.deepEqual(writes.slice(-1).map(c=>[c.op,c.view,c.publishFinal]),[['view','auto',true]],'full results require the explicit intent');
    await h.locator('.podium .step').nth(2).waitFor();

    // The normal scoreboard and dice during a game still show live scores;
    // opting out of staged results still publishes the normal podium.
    await cmd('session.close');
    await seed(2020);
    await panel.getByRole('button',{name:/Кубики/}).click();
    await scene('dice');
    await h.locator('.scores .team').nth(2).waitFor();
    assert.deepEqual((await pub()).teams.map(t=>t.score),scores);
    await cmd('view',{view:'auto'});
    await host('running','auto');
    await finish(false);
    await scene('results');
    assert.deepEqual((await pub()).teams.map(t=>t.score),scores);
    assert.deepEqual((await pub()).ranking,[2,1,0]);
    await panel.getByRole('button',{name:/Кубики/}).click();
    await scene('dice');
    assert.deepEqual((await pub()).teams.map(t=>t.score),scores,'ordinary podium already published these results');

    assert.deepEqual(errors,[]);
    console.log('PASS final interruptions: blackout at 0/3, dice at 1/3, three checkpoint reboots, safe generic return, cancelled publish, explicit all and ordinary live dice/results');
  } finally { await browser.close(); sim.stop(); }
})().catch(e=>{console.error(e);process.exitCode=1});
