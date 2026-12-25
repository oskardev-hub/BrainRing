'use strict';
// Two authorised consoles, one public screen and a native simulated lamp.
// node web_resume_e2e.cjs SIM_BIN FW_DIR [shots]
const assert = require('node:assert/strict');
const { chromium } = require('playwright');
const { startSim, login, watch, shots } = require('./web_sim.cjs');
const [binary, firmware, out] = process.argv.slice(2), shot = shots(out);
const button = (root, name) => root.getByRole('button', { name, exact:true });
const secret = 'СЕКРЕТ_ПИТАННЯ';

async function install(p) {
  const saved = await p.evaluate(async answer => {
    const pkg = BRPack.newPackage('resume', 'Безпечне продовження');
    pkg.blocks = [{id:'field',kind:'board',title:'Поле',columns:['Міста'],rows:[100,200],questions:[
      {id:'first',col:0,row:0,type:'buzzer',price:100,text:'Назвіть столицю',answer},
      {id:'second',col:0,row:1,type:'buzzer',price:200,text:'Назвіть річку'}]}];
    const result = await BR.upload(pkg.id,BRPack.toJsonl(pkg),0);
    await loadLibrary(true);
    return result;
  }, secret);
  assert.ok(saved.ok, JSON.stringify(saved));
  await p.locator('.game-card.program button.primary').click();
  await p.locator('.arena-board .cell').first().click();
}
async function main() {
  const sim = await startSim(binary,firmware,'teams=3','browser');
  const errors = [], writes = [];
  let browser;
  try {
    browser = await chromium.launch({ executablePath:process.env.BR_CHROMIUM });
    const page = async (role,width,height) => {
      const p = await browser.newPage({viewport:{width,height},reducedMotion:'reduce'});
      watch(p,errors,role); p.setDefaultTimeout(9000); return p;
    };
    const p = await page('host',390,844), peer = await page('peer',1366,768), h = await page('hall',1280,720);
    await login(p,sim); await install(p);
    await login(peer,sim,'.question-tools');
    await h.goto(sim.base+'/arena/scenarios/public');
    await h.locator('#screen').waitFor();
    if (await h.locator('#placeSkip').isVisible()) await h.locator('#placeSkip').click();
    p.on('request',r => { if (r.method() === 'POST' && r.url().endsWith('/api/v1/cmd')) writes.push(r.postDataJSON()); });
    const wait = (host,paused,view='auto',answer=true) => host.waitForFunction(([paused,view,answer]) => {
      const a = App.state?.arena;
      return !App.busy && a?.paused === paused && a.view === view && a.answerShown === answer;
    },[paused,view,answer]);
    const screen = async (view,visible=false) => {
      await h.locator('body[data-view="'+view+'"]').waitFor({state:'attached'});
      await h.waitForFunction(([answer,shown]) => document.body.innerText.includes(answer) === shown,[secret,visible]);
      const pub = await h.evaluate(() => BR.json('GET','public'));
      assert.equal(pub.view,view); assert.equal(pub.question?.answer, visible ? secret : undefined);
      if (view !== 'question') assert.equal(pub.question,undefined);
    };
    const dock = () => p.locator('#dock button.primary').click();
    const banner = () => button(p.locator('#banners'),'Продовжити гру').click();
    const key = async k => { await p.evaluate(()=>document.activeElement.blur()); await p.keyboard.press(k); };
    const pause = async answer => {
      await button(p,'Пауза').first().click(); await wait(p,true,'auto',answer); await screen('pause');
    };
    const show = async () => {
      await button(p,'Показати відповідь').click();
      // Once shown, the question is over and showing it again needs no warning.
      if (await p.evaluate(() => App.state.arena.phase !== 'resolved')) await button(p.getByRole('dialog'),'Показати в залі').click();
      await wait(p,false); await screen('question',true);
    };
    const confirm = p.getByRole('dialog',{name:'Продовжити з відповіддю в залі?'});
    const yes = button(confirm,'Продовжити й показати');
    const guard = async trigger => {
      const n = writes.length;
      await trigger(); await confirm.waitFor(); await wait(p,true); await screen('pause');
      assert.equal(writes.length,n,'no command before confirmation');
      return n;
    };
    const dismiss = async (n,which) => {
      if (which === 'click') await button(confirm,'Скасувати').click(); else await p.keyboard.press(which);
      await confirm.waitFor({state:'detached'}); await wait(p,true); await screen('pause');
      assert.equal(writes.length,n,'no command on cancellation');
    };
    const resumeBehind = async (view,trigger) => {
      const n = writes.length;
      await trigger(); await wait(p,false,view); await screen(view);
      assert.deepEqual(writes.slice(n).map(w=>w.op),['session.resume']);
      assert.equal(await confirm.count(),0,'no confirmation if the question stays off stage');
      await button(p,'Повернути з відповіддю').click();
      await p.getByRole('dialog',{name:'Повернути питання з відповіддю?'}).waitFor();
      await p.keyboard.press('Escape'); await screen(view);
      assert.equal(writes.length,n+1);
      await button(p,'Сховати відповідь').click(); await wait(p,false,view,false);
      await button(p,'Повернути питання в зал').click(); await wait(p,false,'auto',false);
      await screen('question');
    };
    await wait(p,false,'auto',false);
    await pause(false); await dock(); await wait(p,false,'auto',false); await screen('question');
    await show(); await pause(true);
    await dismiss(await guard(dock),'click');
    await dismiss(await guard(()=>key('Space')),'Escape');
    await dismiss(await guard(()=>key('Enter')),'Enter');
    await dismiss(await guard(()=>key('p')),'Escape');

    // An explicit decision only applies to the old boot, game and revision.
    const scope = await p.evaluate(()=>scopeOf(App.state));
    let n = await guard(dock); await shot(p,'01-confirm'); await yes.click();
    await wait(p,false); await screen('question',true);
    assert.deepEqual(writes.slice(n).map(w=>w.op),['session.resume']);
    for (const [k,v] of Object.entries(scope)) assert.equal(writes[n][k],v);
    await pause(true); n = await guard(dock); await wait(peer,true);
    await button(peer.locator('.hall-panel'),'Чорний').click();
    await wait(p,true,'blank'); await yes.click(); await screen('blank');
    assert.equal(writes.length,n,'stale confirmation after peer scene change');
    await resumeBehind('blank',dock);
    console.log('PASS manual resume, dock, Space, Enter, P, no command on cancel, stale peer, blackout, explicit hide');

    await show(); await pause(true); n = await guard(dock);
    const boot = await p.evaluate(()=>App.state.boot);
    assert.ok((await sim.post('/sim/reboot','')).ok);
    await p.waitForFunction(old => App.state?.boot !== old && App.state?.arena?.technical,boot);
    if (await yes.isVisible()) await yes.click();
    await wait(p,true); await screen('pause');
    assert.equal(writes.length,n,'old dialog cannot resume a restored game');
    await Promise.all([p.reload(),h.reload()]); await wait(p,true);
    assert.match(await p.locator('#banners').innerText(),
      /Відновлено останній збережений стан\. Перед продовженням звірте час і рахунок\./);
    await dismiss(await guard(banner),'click');
    await button(p.locator('.hall-panel'),'Заставка').click(); await wait(p,true,'logo');
    await resumeBehind('logo',banner);
    await shot(p,'02-resumed-without-answer');
    assert.deepEqual(errors,[]);
    console.log('PASS reboot, technical banner, stale boot, splash resume, hidden answer in public JSON and DOM');
  } finally { if (browser) await browser.close(); sim.stop(); }
}
main().catch(e => { console.error(e); process.exitCode=1; });
