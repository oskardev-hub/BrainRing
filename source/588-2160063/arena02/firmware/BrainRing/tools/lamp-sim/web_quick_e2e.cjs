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
    await pult.reload();
    await pult.waitForFunction(() => document.documentElement.dataset.season === 'snow');
    await pult.locator('[data-tab="settings"]').click();
    await theme.selectOption('auto');
    const season = await pult.evaluate(() => ['snow','snow','spring','spring','spring','summer','summer','summer','autumn','autumn','autumn','snow'][new Date().getMonth()]);
    await hall.waitForFunction(n => document.documentElement.dataset.season === n, season);
    await pult.locator('[data-tab="game"]').click();
    await pult.locator('.game-card.quick button.primary').click();
    await pult.locator('#dock button.primary').waitFor();
    await pult.locator('#dock button.primary', { hasText: 'Відкрити кнопки' }).waitFor({ timeout: 8000 });
    await pult.locator('#dock button.primary').click();
    await hall.locator('.call', { hasText: 'Тисніть' }).waitFor({ timeout: 5000 });
    await shot(hall, 'quick-02-hall-open');
    await sim.post('/sim/press', 'team=2');
    await pult.locator('#dock button.ok').waitFor({ timeout: 5000 });
    await hall.locator('.floor', { hasText: 'Сокіл' }).waitFor({ timeout: 5000 });
    await shot(pult, 'quick-03-pult-answer'); await shot(hall, 'quick-04-hall-answer');
    await pult.locator('#dock button.ok').click();
    await pult.locator('.stage-line', { hasText: 'Сокіл: +1' }).waitFor({ timeout: 5000 });
    await hall.locator('.scores .team', { hasText: 'Сокіл' }).locator('span', { hasText: '1' }).first().waitFor({ timeout: 5000 });
    // A second question nobody answers.
    await pult.locator('#dock button.primary').click(); await sleep(300);
    await pult.locator('#dock button.primary').click();
    await pult.getByRole('button', { name: 'Ніхто не відповів' }).first().click();
    await pult.getByRole('button', { name: 'Завершити гру' }).first().click();
    await pult.locator('.modal button.primary').click();
    await hall.locator('.podium .first', { hasText: 'Сокіл' }).waitFor({ timeout: 5000 });
    await shot(hall, 'quick-05-hall-winners'); await shot(pult, 'quick-06-pult-finished');
    await pult.getByRole('button', { name: 'Закрити гру' }).first().click();
    await pult.locator('.game-card.quick').waitFor({ timeout: 5000 });
    // The same lamp from a phone: one login, the home screen fits.
    const phone = await browser.newContext({ viewport: { width: 390, height: 844 }, isMobile: true, hasTouch: true });
    const pp = await phone.newPage(); watch(pp, errors, 'phone');
    await login(pp, sim);
    const overflow = await pp.evaluate(() => document.documentElement.scrollWidth - innerWidth);
    assert.ok(overflow <= 1, `phone page scrolls sideways by ${overflow}px`);
    await shot(pp, 'quick-07-phone-home');
    assert.deepEqual(errors, []);
    console.log('PASS web quick game: login, open, press, judge, finish, winners on the hall screen, phone layout');
  } finally { await browser.close(); sim.stop(); }
})().catch(e => { console.error(e); process.exit(1); });
