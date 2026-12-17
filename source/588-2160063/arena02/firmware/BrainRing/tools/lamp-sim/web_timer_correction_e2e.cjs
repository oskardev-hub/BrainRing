'use strict';
// Browser replay of a recovered, stopped clock. The native simulator
// restarts from disk; real flash/radio and hardware power cuts are not tested.
const assert = require('node:assert/strict');
const { chromium } = require('playwright');
const { startSim, watch, login, shots } = require('./web_sim.cjs');
const [binary, firmware, out] = process.argv.slice(2), shot = shots(out);
const button = (p,name) => p.getByRole('button',{name,exact:true});
const waitPhase = (p,phase) => p.waitForFunction(want => !App.busy && App.state?.arena?.phase === want,phase);
const current = p => p.evaluate(() => App.state);
async function install(p) {
  const saved = await p.evaluate(async () => {
    const pkg = BRPack.newPackage('timed', 'Гра на час');
    pkg.rules = {captureSeconds:20,answerSeconds:120,attempts:1};
    pkg.abilities = [{id:'mentor',title:'Порадитися',effect:'consult',value:10,grant:1}];
    pkg.blocks = [{id:'field',kind:'board',title:'Поле',columns:['Міста'],rows:[100,200],questions:[
      {id:'capital',col:0,row:0,type:'buzzer',price:100,text:'Назвіть столицю',answer:'Київ'},
      {id:'river',col:0,row:1,type:'buzzer',price:200,text:'Назвіть річку',answer:'Дніпро'}]}];
    const result = await BR.upload(pkg.id,BRPack.toJsonl(pkg),0);
    await loadLibrary(true);
    return result;
  });
  assert.ok(saved.ok,JSON.stringify(saved));
  await p.locator('.game-card.program button.primary').click();
}
async function main() {
  const sim = await startSim(binary,firmware,'teams=3&n1=Сонце&n2=Хвиля&n3=Вітрила','browser');
  const errors = [], sent = [];
  let browser;
  try {
    browser = await chromium.launch({ executablePath:process.env.BR_CHROMIUM });
    const page = async (role,w,h) => {
      const p = await browser.newPage({viewport:{width:w,height:h},reducedMotion:'reduce'});
      watch(p,errors,role); p.setDefaultTimeout(10000); return p;
    };
    const p = await page('host',390,844), peer = await page('other host',1366,768), hall = await page('hall',1280,720);
    await login(p,sim); await install(p);
    await login(peer,sim,'.arena-board');
    await hall.goto(sim.base+'/arena/scenarios/public');
    await hall.locator('#screen').waitFor();
    if (await hall.locator('#placeSkip').isVisible()) await hall.locator('#placeSkip').click();
    p.on('request',r => {
      if (r.method() === 'POST' && r.url().endsWith('/api/v1/cmd')) sent.push(r.postDataJSON());
    });
    const openQuestion = async i => {
      await p.locator('.arena-board .cell').nth(i).click(); await waitPhase(p,'ready');
      await p.locator('#dock button.primary').click(); await waitPhase(p,'open');
    };
    const buzz = async () => {
      await sim.post('/sim/press','team=1'); await waitPhase(p,'answer');
    };
    const paused = p => p.waitForFunction(() => !App.busy && App.state?.arena?.paused);
    const hardBoundary = async () => {
      const {boot} = await current(p);
      assert.ok((await sim.post('/sim/reboot','')).ok);
      await p.waitForFunction(old => App.state?.boot !== old && App.state?.arena?.technical,boot);
      await paused(p);
    };
    const adjust = button(p,'Скоригувати залишок');
    const dialog = p.getByRole('dialog',{name:'Скоригувати час'});
    const time = dialog.getByLabel('Залишок у секундах');
    const save = button(dialog,'Зберегти час');
    const resume = () => button(p.locator('#banners'),'Продовжити гру').click();
    const neutral = async () => {
      await p.evaluate(() => document.activeElement.blur());
      await p.keyboard.press('Enter'); await p.keyboard.press('Space');
    };
    const hallPause = async () => {
      await hall.locator('body[data-view="pause"]').waitFor({state:'attached'});
      const pub = await hall.evaluate(() => BR.json('GET','public'));
      assert.equal(pub.view,'pause');
      assert.equal(pub.timerCorrection,undefined);
      assert.equal(pub.arena?.timerCorrection,undefined);
      assert.equal(pub.timerCorrectionPending,undefined);
      assert.equal(pub.arena?.timerCorrectionPending,undefined);
      assert.equal(pub.question,undefined);
    };
    const confirm = async (value,typed) => {
      const s = await current(p), n = sent.length;
      if (typed != null) await time.fill(typed);
      await save.click();
      await dialog.waitFor({state:'detached'});
      await paused(p);
      const op = sent[n];
      assert.equal(sent.length,n+1);
      assert.equal(op.op,'timer.correct');
      assert.equal(op.remainingMs,value);
      assert.equal(op.q,s.arena.q);
      assert.equal(op.boot,s.boot);
      assert.equal(op.session,s.arena.session);
      assert.equal(op.expectedRev,s.rev);
      return op;
    };

    const stageContext = async (expected,filename) => {
      const line = p.locator('.technical-context');
      assert.equal(await line.innerText(),expected);
      const visible = await line.evaluate(el => {
        const box=el.getBoundingClientRect(), button=el.closest('.technical-pause').querySelector('button.primary');
        return box.width > 0 && box.top >= 0 && box.bottom < Math.min(window.innerHeight,button.getBoundingClientRect().top)
          && document.documentElement.scrollWidth <= innerWidth+1;
      });
      assert.ok(visible,'private phase visible at 360 px, before Resume, no horizontal overflow');
      assert.ok(!(await hall.locator('body').innerText()).includes(expected));
      await shot(p,filename);
    };
    await p.setViewportSize({width:360,height:760});
    await openQuestion(0);
    // Recover the previous committed snapshot with the new idle flush
    // failing. No correction has been sent and that alone must not keep
    // the host from choosing to continue the restored round.
    assert.ok((await sim.post('/sim/storage','fail=1')).ok);
    await hardBoundary(); await hallPause();
    const reopened = await current(p);
    assert.equal(reopened.persist.ok,false);
    if (reopened.arena.timerCorrection) assert.equal(reopened.arena.timerCorrectionPending,false);
    assert.ok(await button(p.locator('#banners'),'Продовжити гру').isEnabled());
    await stageContext('Прийом відповідей','context-capture');
    await resume();
    await p.waitForFunction(() => !App.busy && !App.state?.arena?.paused && App.state?.arena?.timer?.running);
    assert.ok((await sim.post('/sim/storage','fail=0')).ok);
    await buzz();
    await button(p,'Пауза').first().click(); await paused(p);
    assert.equal((await current(p)).arena.technical,false);
    assert.equal(await adjust.count(),0,'ordinary pause is not a technical correction');
    await hardBoundary(); await hallPause();
    await stageContext('Відповідає: Сонце','context-answer');
    assert.deepEqual(await p.evaluate(() => {
      const a=App.state.arena, t=App.state.teams;
      return ['answer','writing','bidding','unexpected'].map(phase => pausedContext({
        teams:t,arena:{...a,phase,player:-1,consult:undefined}
      }));
    }), ['Відповідає команда','Письмова відповідь','Прийом ставок','Перевірте перебіг гри']);
    if (process.env.BR_TEST_TIMER_LEGACY === '1') {
      assert.equal(await adjust.count(),0,'old firmware has no correction control');
      await resume();
      await p.waitForFunction(() => !App.busy && !App.state?.arena?.paused);
      assert.ok((await current(p)).arena.timer.running);
      assert.deepEqual(errors,[]);
      console.log('PASS legacy firmware falls back to normal resume, no timer correction command');
      return;
    }
    assert.deepEqual((await current(p)).arena.timerCorrection,{main:120000});
    const before = sent.length;
    await neutral(); await paused(p); assert.equal(sent.length,before,'neutral keys cannot restart a recovered clock');

    await adjust.click(); await dialog.waitFor();
    assert.ok(await time.evaluate(el => document.activeElement === el));
    await dialog.getByText('Основний таймер',{exact:true}).waitFor();
    for (const invalid of ['', '-1', '1.5001', '121', '1e2', '0 0', 'x']) {
      await time.fill(invalid); await save.click();
      assert.equal(await time.getAttribute('aria-invalid'),'true');
      await dialog.getByRole('alert').getByText(/Введіть секунди/ ).waitFor();
      assert.equal(sent.length,before);
    }
    await p.keyboard.press('Escape'); await dialog.waitFor({state:'detached'});
    assert.equal(sent.length,before,'cancel sends no command even after editing');

    // The same revision must still be visible to both hosts. A new scene
    // or a new boot invalidates a previously offered correction.
    await adjust.click(); await time.fill('4');
    await paused(peer);
    await button(peer.locator('.hall-panel'),'Заставка').click();
    await p.waitForFunction(() => App.state?.arena?.view === 'logo');
    await save.click(); await dialog.waitFor({state:'detached'});
    assert.equal(sent.length,before,'no stale correction after another host acted');
    await button(p.locator('.hall-panel'),'Пауза').click();
    await p.waitForFunction(() => App.state?.arena?.view === 'auto');
    await adjust.click(); await time.fill('5'); const priorBoot = sent.length;
    await hardBoundary();
    if (await save.isVisible()) await save.click();
    await dialog.waitFor({state:'detached'});
    assert.equal(sent.length,priorBoot,'no command from a dialog opened before reboot');

    await p.setViewportSize({width:320,height:640});
    assert.ok(await p.locator('.technical-pause > .grow').evaluate(e => e.getBoundingClientRect().width > 240));
    await shot(p,'00-technical-phone');
    await p.setViewportSize({width:390,height:844});
    await adjust.click(); await shot(p,'01-correct-main');
    const status = '**/api/v1/state*';
    // A real lamp writes asynchronously. The native simulator normally
    // commits before the next HTTP read, so hold that read at pending.
    await p.route(status, async route => {
      const response = await route.fetch();
      const data = await response.json().catch(()=>null);
      if (!data?.persist || data.arena?.timer?.left !== 2487) return route.fulfill({response});
      await route.fulfill({response,json:{...data,arena:{...data.arena,timerCorrectionPending:true},
        persist:{...data.persist,ok:false,pending:true}}});
    });
    assert.equal((await confirm(2487,'2,487')).clock,'main');
    await p.getByText('Зберігаємо стан на лампі…').waitFor();
    assert.ok(await button(p.locator('#banners'),'Продовжити гру').isDisabled());
    assert.ok(await p.locator('#dock button.primary').isDisabled());
    assert.equal(await p.getByText('Час збережено. Гра залишається на паузі.').count(),0);
    await p.waitForRequest(r => {
      const u=new URL(r.url());
      return u.pathname.endsWith('/api/v1/state') && u.searchParams.get('timerGate')==='1';
    });
    await p.unrouteAll({behavior:'wait'});
    await p.waitForFunction(() => App.state?.persist?.ok && App.state?.arena?.timer?.left === 2487);
    await hallPause();
    await hardBoundary();
    let a = (await current(p)).arena;
    assert.equal(a.timer.left,2487); assert.equal(a.timer.running,false);
    assert.equal(a.answerExpired,false);
    await adjust.click(); assert.equal(await time.inputValue(),'2,487');
    await confirm(2487); // Opening and saving the original value is exact.
    await adjust.click(); await confirm(2487,'2.487');
    await sim.post('/sim/storage','fail=1'); // an actual failed checkpoint write
    await adjust.click(); await confirm(1600,'1,6');
    await p.getByText(/Лампа не підтвердила запис/).waitFor();
    assert.equal((await current(p)).arena.timerCorrectionPending,true);
    await peer.waitForFunction(() => App.state?.arena?.timerCorrectionPending === true);
    assert.ok(await button(peer.locator('#banners'),'Продовжити гру').isDisabled());
    assert.ok(await button(p.locator('#banners'),'Продовжити гру').isDisabled());
    assert.ok(await p.locator('#dock button.primary').isDisabled());
    assert.ok(await adjust.isEnabled(),'the host can retry a failed correction');
    const failed = sent.length;
    await neutral(); await p.keyboard.press('p'); await paused(p); await hallPause();
    assert.equal(sent.length,failed,'keyboard cannot bypass a failed correction');
    await sim.post('/sim/storage','fail=0');
    await p.waitForFunction(() => App.state?.persist?.ok && App.state?.arena?.timer?.left === 1600 &&
      App.state.arena.timerCorrectionPending === false);
    await peer.waitForFunction(() => App.state?.arena?.timerCorrectionPending === false && App.state?.arena?.timer?.left === 1600);
    assert.ok(await button(peer.locator('#banners'),'Продовжити гру').isEnabled());
    await adjust.click(); assert.equal(await time.inputValue(),'1,6');
    assert.equal((await confirm(0,'0')).clock,'main');
    a = (await current(p)).arena;
    assert.equal(a.timer.left,0); assert.equal(a.paused,true); assert.equal(a.answerExpired,false);
    const after = sent.length;
    await neutral(); await paused(p); assert.equal(sent.length,after);
    await resume();
    await p.waitForFunction(() => !App.busy && !App.state?.arena?.paused && App.state?.arena?.answerExpired);
    assert.deepEqual(sent.slice(after).map(op => op.op),['session.resume']);
    assert.deepEqual((await current(p)).teams.map(t=>t.score),[0,0,0]);
    console.log('PASS technical resume: invalid/cancelled/stale edits never send, frozen seconds survive restart, explicit zero expires only on resume');

    await p.locator('#dock button.ok').click(); await waitPhase(p,'resolved');
    await p.locator('#dock button.primary').click();
    await openQuestion(1); await buzz();
    await p.getByLabel('Команда, що грає карту').selectOption('0');
    await button(p.locator('.card-item'),'Зіграти').click();
    await p.waitForFunction(() => App.state?.arena?.consult?.running);
    await hardBoundary(); await hallPause();
    assert.deepEqual((await current(p)).arena.timerCorrection,{consult:10000});
    assert.equal(await p.locator('.technical-context').innerText(),'Обговорює: Сонце');
    await adjust.click();
    await dialog.getByText('Таймер допомоги',{exact:true}).waitFor();
    await shot(p,'02-correct-consult');
    assert.equal((await confirm(0,'0')).clock,'consult');
    assert.equal((await current(p)).arena.consult.left,0);
    assert.equal((await current(p)).arena.timer.running,false);
    await resume();
    await p.waitForFunction(() => !App.busy && !App.state?.arena?.paused && !App.state?.arena?.consult && App.state?.arena?.timer?.running);
    assert.deepEqual((await current(p)).teams.map(t=>t.score),[100,0,0]);
    assert.deepEqual(errors,[]);
    console.log('PASS consulting clock: only the active slot is editable, 0 is round-tripped and explicit resume returns to main without scoring');
  } catch (e) {
    for (const [index, pg] of (browser?.contexts() || []).flatMap(c=>c.pages()).entries())
      await shot(pg,'failure-'+index).catch(()=>{});
    throw e;
  } finally { if (browser) await browser.close(); sim.stop(); }
}
main().catch(e => { console.error(e.stack || e); process.exitCode=1; });
