'use strict';
// «Гра на кнопках» from first start to the winners, on the pult and the hall screen.
//   node tools/lamp-sim/web_quick_e2e.cjs SIM_BIN FW_DIR [SCREENSHOT_DIR]
const assert = require('node:assert/strict');
const { chromium } = require('playwright');
const { startSim, watch, login, shots, sleep } = require('./web_sim.cjs');
(async () => {
  const [bin, fw, out] = process.argv.slice(2);
  const sim = await startSim(bin, fw, 'teams=4&n1=Леви&n2=Сокіл&n3=Ковчег&n4=Світло');
  const browser = await chromium.launch({ executablePath: process.env.BR_CHROMIUM }), errors = [], shot = shots(out);
  try {
    const ctx = await browser.newContext({ viewport: { width: 1440, height: 900 } });
    const pult = await ctx.newPage(); watch(pult, errors, 'pult');
    await login(pult, sim);
    await pult.waitForFunction(() => App.library && !App.libraryLoading);
    const readFailures = await pult.evaluate(async () => {
      const read = BR.scenarios;
      let count = 0;
      BR.scenarios = async () => { if (++count <= 3) throw Error('offline'); return read.call(BR); };
      try {
        App.library = null; await loadLibrary(true); await sleep(100);
        return count;
      } finally { BR.scenarios = read; }
    });
    assert.equal(readFailures, 1, 'a failed library read must not trigger a render/request loop');
    await pult.locator('.game-card').getByRole('button', { name: 'Повторити' }).click();
    await pult.waitForFunction(() => App.library && !App.libraryLoading);
    // The installed 588 Android app still opens /arena/og: it must land on the new pages.
    for (const [from, to] of [['/arena/og', '/arena/scenarios"'], ['/arena/og/hall', '/arena/scenarios/public"']]) assert.ok((await (await fetch(sim.base + from)).text()).includes('url=' + to), from + ' redirects');
    await shot(pult, 'quick-01-home');
    const hall = await ctx.newPage(); watch(hall, errors, 'hall');
    await hall.setViewportSize({ width: 1920, height: 1080 });
    await hall.goto(sim.base + '/arena/scenarios/public');
    await pult.locator('.game-card.quick button.ghost').click();
    await pult.locator('#quick-rules').waitFor();
    await pult.locator('#still').check();
    await hall.waitForFunction(() => document.documentElement.hasAttribute('data-still'));
    const theme = pult.locator('#theme');
    for (const name of ['spring', 'summer', 'autumn', 'classic', 'snow']) {
      await theme.selectOption(name);
      await hall.waitForFunction(n => (document.documentElement.dataset.season || 'classic') === n, name);
      await hall.waitForFunction(n => document.querySelectorAll('#scenery').length === (n === 'classic' ? 0 : 1), name);
    }
    await pult.locator('#still').uncheck();
    await hall.waitForFunction(() => !document.documentElement.hasAttribute('data-still'));
    await shot(pult, 'quick-theme');
    await pult.waitForFunction(() => App.library && !App.libraryLoading);
    assert.ok(await pult.evaluate(() => saveQuickRules({...quickRules(), answerSeconds:20})));
    await pult.waitForFunction(() => !App.libraryLoading);
    const second = await browser.newContext();
    const peer = await second.newPage();
    await login(peer, sim);
    await peer.waitForFunction(() => App.library && !App.libraryLoading);
    assert.equal(await peer.evaluate(() => quickRules().answerSeconds),20);
    assert.ok(await peer.evaluate(() => saveQuickRules({...quickRules(), wrong:1})));
    assert.equal(await pult.evaluate(() => saveQuickRules({...quickRules(), answerSeconds:30})),false);
    const stored = await peer.evaluate(async () => BRPack.fromJsonl(await BR.download('scenario?id=knopky')).rules);
    assert.equal(stored.answerSeconds,20);
    assert.equal(stored.wrong,1);
    await second.close();
    await pult.reload();
    await pult.waitForFunction(() => document.documentElement.dataset.season === 'snow');
    await pult.locator('[data-tab="settings"]').click();
    await theme.selectOption('auto');
    const season = await pult.evaluate(() => ['snow','snow','spring','spring','spring','summer','summer','summer','autumn','autumn','autumn','snow'][new Date().getMonth()]);
    await hall.waitForFunction(n => document.documentElement.dataset.season === n, season);
    await pult.locator('[data-tab="game"]').click();
    // The raised buzzer is a real target of the same accessible Play button.
    const buzzer = await pult.locator('.game-card.quick').evaluate(card => {
      const r = card.getBoundingClientRect(), x = r.x + r.width * .82, y = r.y + r.height * .48;
      return { x, y, play: document.elementFromPoint(x, y) === card.querySelector('.primary') };
    });
    assert.ok(buzzer.play);
    await pult.mouse.click(buzzer.x, buzzer.y);
    await pult.locator('#dock button.primary').waitFor();
    // A second controller can replace the game while a confirmation remains open.
    const previousSession = await pult.evaluate(() => App.state.arena.session);
    await pult.locator('.hall-panel').getByRole('button', { name: 'Завершити гру', exact: true }).click();
    const staleDialog = pult.getByRole('dialog', { name: 'Завершити гру?' });
    await staleDialog.waitFor();
    const replacement = await browser.newContext();
    const replacementPage = await replacement.newPage();
    await login(replacementPage, sim, '#tabs');
    assert.ok(await replacementPage.evaluate(async () => {
      const result = await act('session.start', { scenario: QUICK_ID, replace: true, rehearsal: false, epoch: Math.floor(Date.now()/1000) });
      if (!result.ok) return false;
      return (await act('next')).ok;
    }), 'second controller replaces the current game');
    await pult.waitForFunction(old => App.state?.arena?.session && App.state.arena.session !== old, previousSession);
    const currentSession = await pult.evaluate(() => App.state.arena.session);
    await staleDialog.getByRole('button',{name:'Завершити гру',exact:true}).click();
    await pult.waitForFunction(() => [...document.querySelectorAll('.toast')].some(t => t.textContent === ERR.stale));
    const active = await pult.evaluate(async () => { await poll(true); return [App.state.arena.session,App.state.arena.state]; });
    assert.deepEqual(active,[currentSession,'running'],'old dialog cannot finish the replacement');
    await replacement.close();
    await pult.locator('#dock button.primary', { hasText: 'Відкрити кнопки' }).waitFor({ timeout: 8000 });
    await pult.locator('#dock button.primary').click();
    await hall.locator('.call', { hasText: 'Тисніть' }).waitFor({ timeout: 5000 });
    await shot(hall, 'quick-02-hall-open');
    await sim.post('/sim/press', 'team=2');
    await pult.locator('#dock button.ok').waitFor({ timeout: 5000 });
    const actor = hall.locator('.scores .team.floor',{hasText:'Сокіл'});
    await actor.locator('.role',{hasText:'Відповідає'}).waitFor({timeout:5000});
    assert.equal(await hall.locator('.floor-card').count(),0,'do not repeat the answering team above its public score');
    const oldSize=hall.viewportSize();
    for(const [width,height] of [[1920,1080],[320,640]]) {
      await hall.setViewportSize({width,height});
      const {x,width:w}=await hall.locator('.timer').boundingBox();
      assert.ok(Math.abs(x+w/2-width/2)<1,'centred digits at '+width);
      assert.ok(await actor.isVisible());
    }
    await hall.setViewportSize(oldSize);
    await pult.waitForFunction(() => document.querySelector('.stage-line').getBoundingClientRect().top >= document.querySelector('header').getBoundingClientRect().bottom, null, { timeout: 2500 });
    await pult.locator('.toast').first().waitFor({ state: 'detached', timeout: 6000 });
    await shot(pult, 'quick-03-pult-answer'); await shot(hall, 'quick-04-hall-answer');
    await pult.locator('#dock button.ok').click();
    await pult.locator('.stage-line', { hasText: 'Сокіл: +1' }).waitFor({ timeout: 5000 });
    await hall.locator('.scores .team', { hasText: 'Сокіл' }).locator('span', { hasText: '1' }).first().waitFor({ timeout: 5000 });
    // A second question nobody answers.
    await pult.locator('#dock button.primary').click(); await sleep(300);
    await pult.locator('#dock button.primary').click();
    await pult.getByRole('button', { name: 'Ніхто не відповів' }).first().click();
    await pult.getByRole('button', { name: 'Завершити гру' }).first().click();
    await pult.getByRole('dialog',{name:'Завершити гру?'}).locator('button.bad').click();
    await hall.locator('.podium .first', { hasText: 'Сокіл' }).waitFor({ timeout: 5000 });
    assert.deepEqual(await pult.locator('.standings tbody tr td:first-child').allTextContents(), ['1','2','2','2'], 'equal scores share one place on the pult');
    assert.deepEqual(await hall.locator('.podium .block').allTextContents().then(a => a.sort()), ['1','2','2','2'], 'the hall agrees with the controller');
    assert.equal(await pult.locator('.team .adj button, .journal button, #adjStep').count(), 0, 'finished games cannot be edited');
    assert.equal(await pult.getByRole('button', { name: 'Закрити гру' }).count(), 1);
    // The first place appears last. Presence in the DOM alone can still
    // capture an empty winner's spot during the podium entrance.
    await hall.waitForFunction(() => {
      const winner = document.querySelector('.podium .first');
      return winner && getComputedStyle(winner).opacity === '1' &&
        winner.getAnimations().every(animation => animation.playState === 'finished');
    }, null, {timeout: 6000});
    await shot(hall, 'quick-05-hall-winners'); await shot(pult, 'quick-06-pult-finished');
    await pult.getByRole('button', { name: 'Закрити гру' }).first().click();
    await pult.locator('.game-card.quick').waitFor({ timeout: 5000 });
    // The same lamp from a phone: one login, the home screen fits.
    const phone = await browser.newContext({ viewport: { width: 390, height: 844 }, isMobile: true, hasTouch: true });
    const pp = await phone.newPage(); watch(pp, errors, 'phone');
    await login(pp, sim);
    assert.ok(await pp.locator('#openPublic').isVisible(), 'the mobile host can open the hall');
    const overflow = await pp.evaluate(() => document.documentElement.scrollWidth - innerWidth);
    assert.ok(overflow <= 1, `phone page scrolls sideways by ${overflow}px`);
    await shot(pp, 'quick-07-phone-home');
    for (const width of [320,360,412,768,1024]) {
      await pp.setViewportSize({ width, height: 800 });
      assert.ok(await pp.evaluate(() => document.documentElement.scrollWidth <= innerWidth + 1), 'home overflow at ' + width);
      assert.ok(await pp.locator('.game-card.quick button.primary').evaluate(b => b.offsetHeight >= 44));
    }
    const collision = await pp.evaluate(async () => {
      const pkg = BRPack.newPackage(BRPack.slug('Кнопки'), 'Кнопки');
      pkg.blocks[0].questions.push({id:'q1',type:'buzzer',price:10});
      const lib = await loadLibrary(true);
      const r = await BR.upload(pkg.id, BRPack.toJsonl(pkg), lib.scenarios.find(x => x.id === pkg.id)?.meta.rev || 0);
      if (!r.ok) throw Error(JSON.stringify(r));
      await loadLibrary(true);
      return [userGames().some(g=>g.id===pkg.id),await saveQuickRules(quickRules()),
        (await BR.scenarios()).scenarios.find(g=>g.id===pkg.id).meta.rev===r.rev];
    });
    assert.deepEqual(collision,[true,false,true]);
    assert.deepEqual(errors, []);
    console.log('PASS web quick game: login, open, press, judge, finish, winners on the hall screen, phone layout');
  } finally { await browser.close(); sim.stop(); }
})().catch(e => { console.error(e); process.exit(1); });
