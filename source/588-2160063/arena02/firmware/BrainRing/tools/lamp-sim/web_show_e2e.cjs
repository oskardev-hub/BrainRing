'use strict';
// Exercise both presentation orders, using two independent hosts, the actual
// offline hall and a generated test clip. This is not a projector/ESP test.
// node web_show_e2e.cjs SIM_BIN FW_DIR [shots]
const assert = require('node:assert/strict');
const { execFileSync } = require('node:child_process');
const { chromium } = require('playwright');
const { startSim, watch, login, shots, sleep } = require('./web_sim.cjs');
const [bin, fw, dir] = process.argv.slice(2), shot = shots(dir);
const errors = [], writes = [];
const button = (p,name) => p.getByRole('button',{name,exact:true});
const view = (p,name,team) => p.waitForFunction(([name,i]) => !App.busy && App.state?.arena?.view === name &&
  (i == null || App.state.arena.stage?.team?.index === i), [name,team]);
const stage = (p,name) => p.locator('body[data-view="'+name+'"]').waitFor({state:'attached'});
const readOnly = async (label,fn) => {
  const before = writes.length;
  await fn();
  await sleep(300);
  assert.equal(writes.length,before,label + ': reading the stage is not a new cue');
};
async function fit(p, label) {
  const layout = await p.evaluate(() => ({width:innerWidth, content:document.documentElement.scrollWidth,
    visible:document.querySelector('.curtain h1').getBoundingClientRect().top < innerHeight}));
  assert.ok(layout.content <= layout.width + 1 && layout.visible, label + ': ' + JSON.stringify(layout));
}
async function install(p) {
  const clip = execFileSync('ffmpeg', ['-hide_banner','-loglevel','error','-f','lavfi','-i',
    'color=c=0x164ea8:size=192x108:rate=10:duration=25','-c:v','libvpx','-f','webm','pipe:1']);
  const result = await p.evaluate(async data => {
    const file = new File([Uint8Array.from(atob(data), c => c.charCodeAt(0))], 'team.webm', { type: 'video/webm' });
    const video = { type:'video', src:file.name, sha256:await Media.put(file) };
    const game = BRPack.newPackage('show', 'Вечір запитань');
    game.intro = video;
    game.rules = { captureSeconds:30, answerSeconds:5, attempts:1, queue:true, correct:'price', wrong:'none', falseStart:'block' };
    game.teams = [{ name:'Хвиля', video },{ name:'Сонце' },{ name:'Срібні вітрила' }];
    game.blocks = [{id:'intro',kind:'info',title:'Знайомство з командами',text:'Зустріч у суботу'},
      {id:'field',kind:'board',title:'Поле 1',columns:['Міста'],rows:[100,200],questions:[
        {id:'first',col:0,row:0,type:'buzzer',text:'Питання для всіх',answer:'ЛИШЕ_ДЛЯ_ПУЛЬТА',price:100},
        {id:'second',col:0,row:1,type:'buzzer',text:'Яке місто є столицею України?',answer:'ДУЖЕ_ПРИВАТНО',price:200}]}];
    const installed = await BR.upload(game.id,BRPack.toJsonl(game),0);
    await loadLibrary(true);
    return installed;
  }, clip.toString('base64'));
  assert.equal(result.ok,true, JSON.stringify(result));
}
async function rounds(p,other,h,sim) {
  const phase = (page, name) => page.waitForFunction(want =>
    App.state?.arena?.phase === want && !App.busy, name);
  const first = p.locator('.board .cell').first(), second = p.locator('.board .cell').nth(1);
  const next = p.locator('#dock button.primary');
  const score = () => p.evaluate(() => App.state.teams.map(t => t.score));
  const announce = p.locator('.arena-stagehead');
  const hallScores = async scores => {
    const rev = await p.evaluate(() => App.state.rev);
    const state = await h.evaluate(() => BR.json('GET','public'));
    assert.equal(state.rev, rev, 'hall projection is the committed game state');
    assert.deepEqual(state.teams.map(t => t.score),scores);
    await h.waitForFunction(want => {
      const cards = [...document.querySelectorAll('.scores .team')];
      return cards.length === want.length && cards.every((card,i) => Number(card.children[1].textContent) === want[i]);
    },scores);
  };
  const award = async team => {
    await phase(p,'ready');
    await next.click(); await phase(p,'open');
    await sim.post('/sim/press', 'team=' + team);
    await phase(p,'answer');
    await p.locator('#dock button.ok').click(); await phase(p,'resolved');
  };
  await p.setViewportSize({width:390,height:844});
  await p.evaluate(() => { document.documentElement.style.fontSize=''; document.body.style.fontSize=''; });
  await award(1);
  assert.deepEqual(await score(),[100,0,0]);
  assert.match(await announce.innerText(), /Хвиля: \+100/);
  await hallScores([100,0,0]);
  await p.locator('.last-receipt').click();
  await phase(other,'resolved');
  await other.locator('#dock button.primary').click();
  await phase(p,'idle');
  await readOnly('stale correction after the other host changed the question', async () => {
    await button(p.getByRole('dialog'),'Зняти бали').click();
  });
  assert.deepEqual(await score(),[100,0,0]);
  await h.locator('.board .cell').first().waitFor();
  await first.click();
  await button(p.getByRole('dialog'),'Зіграти повторно').click();
  await phase(p,'ready');
  await next.click(); await phase(p,'open');
  await button(p,'Ніхто не відповів').click(); await phase(p,'resolved');
  assert.deepEqual(await score(),[100,0,0]);
  assert.doesNotMatch(await announce.innerText(), /\+100/, 'a replay with no answer cannot announce the previous award');
  await hallScores([100,0,0]);
  await h.locator('.q-wrap').waitFor();
  assert.equal(await h.locator('.scores .team .delta').count(), 0, 'no repeated +100 in the hall');
  assert.doesNotMatch(await h.locator('body').innerText(),/ЛИШЕ_ДЛЯ_ПУЛЬТА/);
  assert.equal(await p.locator('.last-receipt').count(),0, 'no shortcut to cancel a previous play');
  await next.click(); await second.click();
  await phase(p,'ready');
  const hint = p.locator('.host-answer summary');
  await hint.waitFor();
  const show = button(p.locator('.question-tools'),'Показати відповідь');
  const rect = await hint.evaluate(b => b.getBoundingClientRect().top);
  assert.ok(rect < (await show.boundingBox()).y && rect < 590, 'the private reading control precedes public reveal on a phone');
  await hint.click();
  assert.ok(await p.locator('.host-answer .answer').isVisible());
  assert.doesNotMatch(await h.locator('body').innerText(),/ДУЖЕ_ПРИВАТНО/);
  await award(2);
  assert.equal(await announce.locator('.clock').count(),0,'no red stopped clock after verdict');
  assert.deepEqual(await score(),[100,200,0]);
  await phase(other,'resolved');
  await hallScores([100,200,0]);
  const correction = p.locator('.last-receipt');
  await correction.click();
  const dialog = p.getByRole('dialog');
  assert.match(await dialog.innerText(),/Сонце/);
  await p.keyboard.press('Enter'); // destructive dialog defaults to Cancel
  assert.deepEqual(await score(),[100,200,0]);
  await correction.click();
  await button(dialog,'Зняти бали').click();
  await p.waitForFunction(() => !App.busy && App.state.teams[1].score === 0);
  assert.deepEqual(await score(),[100,0,0]);
  assert.equal(await correction.count(),0);
  assert.equal(await p.evaluate(() => App.state.arena.status[1] & 3),1,'score correction is not a reset or replay');
  await hallScores([100,0,0]);
  await p.reload(); await phase(p,'resolved');
  assert.deepEqual(await score(),[100,0,0]);
  assert.equal(await correction.count(),0);
  console.log('PASS board: fresh awards only, explicit scoped correction, no duplicate, replay, private first, clock dismissed, reload');
}
async function awards(p,other,h,sim) {
  const panel = p.locator('.hall-panel');
  const setup = async () => {
    await button(panel,'Завершити гру').click();
    const confirm = p.getByRole('dialog',{name:'Завершити гру?'});
    const staged = confirm.getByRole('checkbox',{name:'Оголошувати місця по черзі'});
    assert.ok(await staged.isChecked(), 'a show with an opening and board begins with concealed standings');
    return {staged, ok:button(confirm,'Завершити гру')};
  };
  // A second host changes the scene between staging and commit. Never
  // overwrite that action by finishing from an obsolete snapshot.
  const first = await setup();
  const n = writes.length;
  await p.route('**/api/v1/cmd', async route => {
    const response = await route.fetch();
    await other.evaluate(() => poll(true)); await view(other,'final');
    await button(other.locator('.hall-panel'),'Чорний').click(); await view(other,'blank');
    await route.fulfill({response});
  }, {times:1});
  await first.ok.click();
  await view(p,'blank');
  assert.equal(await p.evaluate(()=>App.state.arena.state),'running');
  assert.ok(!writes.slice(n).some(w=>w.op==='session.finish'), 'no finish after a stale stage');
  await button(panel,'Гра').click(); await view(p,'auto');
  // Losing the second POST cannot generate another finish by itself.
  const partial = await setup();
  const beforeLoss = writes.length;
  await p.route('**/api/v1/cmd', route => route.request().postDataJSON().op === 'session.finish'
    ? route.abort('failed') : route.continue(), {times:2});
  await partial.ok.click();
  await view(p,'final');
  await p.waitForFunction(()=>!App.busy && App.rev >= 0);
  assert.match(await p.locator('#finish-pending').innerText(), /Гру ще не завершено/);
  await readOnly('lost finish acknowledgement', async () => {
    await p.reload(); await view(p,'final');
    await p.evaluate(()=>document.activeElement.blur()); await p.keyboard.press('Space');
  });
  assert.deepEqual(writes.slice(beforeLoss).map(w=>w.op),['view','session.finish']);
  await button(p.locator('#finish-pending'),'Повернутися до гри').click();
  await view(p,'auto');
  assert.equal(await p.evaluate(()=>App.state.arena.state),'running');
  const again = await setup();
  const start = writes.length;
  await again.ok.click();
  const state = async shown => {
    await p.waitForFunction(value => !App.busy && App.state?.arena?.state === 'finished' &&
      App.state.arena.stage.final.shown === value && App.state.persist?.ok, shown);
    await stage(h,'final');
    await h.waitForFunction(n => document.querySelectorAll('.final-row:not(.hidden)').length === n, shown);
    const data = await h.evaluate(() => BR.json('GET','public'));
    assert.equal(data.view,'final');
    assert.equal(data.ranking,undefined);
    assert.ok(data.teams.every(t => !('score' in t)));
    assert.equal(data.stage.final.shown,shown);
    assert.deepEqual(data.stage.final.ranking.map(r=>[r.team,r.place,r.score]),[[0,1,100],[1,2,0],[2,2,0]].slice(3-shown));
    assert.equal(await p.locator('.standings tbody tr').count(),3);
    assert.equal(await p.evaluate(async () => (await BR.json('GET','history?offset=0')).games.length),1,
      'reveal/reboot must not create another game');
  };
  await state(0);
  assert.deepEqual(writes.slice(start).map(w=>w.op), ['view','session.finish']);
  await shot(p,'03-finish-host');
  await shot(h,'04-finish-hall');
  await readOnly('cancel revealing all results',async () => {
    await button(panel,'Підсумки').click();
    await p.getByRole('dialog',{name:'Показати всі місця одразу?'}).waitFor();
    await p.keyboard.press('Enter');
  });
  await button(panel,'Оголосити наступну команду').click(); await state(1);
  const [boot,session] = await p.evaluate(()=>[App.state.boot,App.state.arena.session]);
  assert.ok((await sim.post('/sim/reboot','')).ok);
  await Promise.all([p.reload(),h.reload()]);
  await p.waitForFunction(old=>App.state?.boot && App.state.boot !== old,boot);
  assert.equal(await p.evaluate(()=>App.state.arena.session),session);
  await state(1);
  await button(panel,'Оголосити наступну команду').click(); await state(2);
  await button(panel,'Оголосити наступну команду').click(); await state(3);
  await shot(h,'05-finish-places');
  await button(p.locator('#dock'),'Закрити гру').click();
  await p.locator('.game-card.program button.primary').click();
  await p.waitForFunction(()=>App.state.arena || document.querySelector('.modal'));
  if (await p.getByRole('dialog').isVisible()) await button(p,'Почати з нуля').click();
  await view(p,'auto');
  const direct = await setup();
  await direct.staged.uncheck(); await direct.ok.click();
  await p.waitForFunction(()=>!App.busy && App.state.arena?.state==='finished');
  await stage(h,'results');
  assert.equal((await h.evaluate(()=>BR.json('GET','public'))).ranking.length,3);
  console.log('PASS final: matching revision, guarded shortcut, 0→1, reboot at 1, 2→3, tied places, one archive record, explicit all-at-once');
}
(async () => {
  const sim = await startSim(bin,fw,'teams=3','browser');
  let browser;
  try {
    browser = await chromium.launch({executablePath:process.env.BR_CHROMIUM});
    const host = async ctx => {
      const p = await ctx.newPage(); watch(p,errors,'host'); p.setDefaultTimeout(8000);
      p.on('request', r => { if (r.url().endsWith('/api/v1/cmd')) writes.push(r.postDataJSON()); });
      return p;
    };
    const ctx = await browser.newContext({viewport:{width:1440,height:900}, reducedMotion:'reduce'});
    const p = await host(ctx); await login(p,sim); await install(p);
    const h = await ctx.newPage(); watch(h,errors,'hall'); h.setDefaultTimeout(8000);
    await h.goto(sim.base + '/arena/scenarios/public'); await h.locator('#screen').waitFor();
    const dismiss = h.locator('#place button',{hasText:'Залишити у вікні'});
    if (await dismiss.isVisible()) await dismiss.click(); else await h.mouse.click(600,300);
    await p.locator('.game-card.program button.primary').click();
    const c = p.locator('.curtain');
    await c.waitFor();
    await view(p,'auto');
    const supports = await p.evaluate(() => App.state.arena.stage.lineupSupported === true);
    if (process.env.BR_EXPECT_LINEUP === '1') assert.ok(supports, 'new lamp must advertise the complete feature');
    await shot(p,'01-opening');
    await readOnly('rules',async () => {
      await button(c,'Правила').click();
      const rules = p.getByRole('dialog');
      assert.match(await rules.innerText(),/30 с/);
      assert.match(await rules.innerText(),/5 с/);
      await button(rules,'Зрозуміло').click();
    });
    await button(c,'Інтро').click();
    await view(p,'intro');
    await h.locator('video').first().waitFor();
    await button(c,'Представити').click();
    await view(p,'team',0);
    await h.waitForFunction(() => document.querySelector('.team-scene video')?.currentTime > .4);
    await h.evaluate(() => window.keep = document.querySelector('.team-scene video'));
    const other = await host(await browser.newContext({viewport:{width:390,height:844}, reducedMotion:'reduce'}));
    await readOnly('host re-entry',async () => {
      await p.locator('[data-tab=library]').click();
      await p.locator('[data-tab=game]').click();
      await p.reload(); await view(p,'team',0);
      await login(other,sim,'.curtain'); await view(other,'team',0);
      await p.evaluate(() => document.activeElement.blur());
      await p.keyboard.press('Space'); await p.keyboard.press('Enter');
      await fit(other,'team phone');
    });
    assert.ok(await h.evaluate(() => window.keep === document.querySelector('.team-scene video') &&
      window.keep.currentTime > .4 && !window.keep.paused), 'no restart after reload, second host or tab change');
    assert.match(await other.locator('#tvLine').innerText(), /На іншому пристрої/,
      'a remote host cannot conclude that the hall failed from an absent BroadcastChannel');
    await shot(other,'02-second-host');
    await button(other,'Далі: Сонце').click();
    await view(other,'team',1); await view(p,'team',1);
    await button(p,'Далі: Срібні вітрила').click();
    await view(p,'team',2); await view(other,'team',2);
    assert.equal(await c.getByRole('button',{ name:/Далі: Хвиля/ }).count(),0,'end does not loop to team 1');
    const group = button(c,'Показати всі команди'), still = button(c,'Лише картка');
    if (supports) {
      await group.click(); await view(p,'lineup'); await stage(h,'lineup');
      await c.locator('select[aria-label="Яку команду представити"]').selectOption('0');
      await still.click(); await view(p,'card',0); await stage(h,'card');
      assert.equal(await h.locator('video').count(),0);
      await p.reload(); await view(p,'card',0);
      await button(p,'Далі: Сонце').click(); await view(p,'card',1); await view(other,'card',1);
      await button(other,'Далі: Срібні вітрила').click(); await view(p,'card',2);
      await p.setViewportSize({width:320,height:540});
      await p.evaluate(() => { document.documentElement.style.fontSize='20px'; document.body.style.fontSize='20px'; });
      await fit(p,'large text, last card');
      await button(c,'Правила').click();
      const dialog = p.getByRole('dialog');
      assert.ok(await dialog.evaluate(d => d.scrollWidth <= d.clientWidth &&
        d.firstElementChild.getBoundingClientRect().height <= innerHeight), 'rules fit a small visual viewport');
      await p.keyboard.press('Escape');
      await group.click(); await view(p,'lineup'); await stage(h,'lineup');
      await fit(p,'large text, lineup');
      assert.equal(await h.locator('video').count(),0);
    } else {
      assert.equal(await group.count(),0); assert.equal(await still.count(),0);
      assert.ok(!writes.some(w => ['card','lineup'].includes(w.view)), 'old lamp receives supported commands only');
    }
    await button(c,'Кубики').click(); await view(p,'dice');
    const values = await p.evaluate(() => App.state.arena.stage.dice.values);
    assert.ok((await c.locator('h1').innerText()).includes(values.join(' + ')));
    await p.locator('#dock button.primary').click();
    await p.locator('.arena-board .cell').first().waitFor(); await h.locator('.board .cell').first().waitFor();
    assert.equal(await p.locator('.curtain').count(),0);
    await p.locator('.arena-board .cell').first().click();
    await h.locator('.q-wrap').waitFor();
    assert.doesNotMatch(await h.locator('body').innerText(),/ЛИШЕ_ДЛЯ_ПУЛЬТА/);
    await rounds(p,other,h,sim);
    await awards(p,other,h,sim);
    assert.deepEqual(errors,[]);
    console.log('PASS real WebM, intro, two hosts, tab/reload continuity, rules, dice, board' +
      (supports ? ', cards, lineup and large text' : ', safe legacy fallback'));
  } catch (e) {
    for (const [i, page] of (browser?.contexts() || []).flatMap(c=>c.pages()).entries()) {
      await shot(page,'error-'+i).catch(()=>{});
      console.error(i, (await page.locator('body').innerText().catch(()=>'' )).slice(0,380));
    }
    console.error(errors); throw e;
  } finally { await browser?.close(); sim.stop(); }
})().catch(e => { console.error(e.stack || e); process.exitCode=1; });
