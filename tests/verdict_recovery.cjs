'use strict';
// node tests/verdict_recovery.cjs SIM_BIN FW_DIR
// A failed POST looks identical to the host whether it never arrived or the
// lamp already scored. Only a fresh lamp state can tell these cases apart.
const assert = require('node:assert/strict');
const path = require('node:path');
const { chromium } = require('playwright');
const [bin, fw] = process.argv.slice(2);
const { startSim, watch, login } = require(path.resolve(fw, 'tools/lamp-sim/web_sim.cjs'));

(async () => {
  const sim = await startSim(bin, fw, 'teams=2&n1=Леви&n2=Сокіл', 'browser');
  let browser;
  try {
    browser = await chromium.launch({ executablePath: process.env.BR_CHROMIUM });
    const ctx = await browser.newContext();
    const pult = await ctx.newPage(), hall = await ctx.newPage(), errors = [];
    watch(pult, errors, 'pult'); watch(hall, errors, 'hall');
    pult.setDefaultTimeout(8000); hall.setDefaultTimeout(8000);
    await login(pult, sim);
    await hall.goto(sim.base + '/arena/scenarios/public');
    await pult.locator('.game-card.quick button.primary').click();
    const open = pult.locator('#dock button.primary', { hasText: 'Відкрити кнопки' });
    await open.click();
    await hall.locator('.call', { hasText: 'Тисніть' }).waitFor();
    assert.equal((await (await sim.post('/sim/press', 'team=2')).json()).result, 1);
    const correct = pult.locator('#dock button.ok');
    await correct.waitFor();
    await hall.locator('.floor', { hasText: 'Сокіл' }).waitFor();

    const verdicts = [];
    let applied = false;
    await pult.route('**/api/v1/cmd', async route => {
      const body = route.request().postDataJSON();
      if (body.op !== 'judge') return route.continue();
      verdicts.push(body);
      if (verdicts.length === 2) {
        // Forward the real request to the lamp and drop only its response.
        const response = await route.fetch();
        applied = response.ok() && (await response.json()).ok;
      }
      return route.abort('failed');
    });
    const attempt = async () => {
      const failed = pult.waitForEvent('requestfailed', req => req.url().endsWith('/api/v1/cmd'));
      await correct.click();
      await failed;
    };
    await attempt();
    await pult.waitForFunction(() => !App.busy && App.lastOk > 0);
    assert.equal(verdicts.length, 1, 'no automatic replay after losing the request');
    assert.deepEqual(await pult.evaluate(() => [App.state.arena.phase, App.state.teams[1].score]),
      ['answer', 0], 'the same team is still answering, with no phantom award');
    await pult.locator('.toast', { hasText: 'Не вдалося підтвердити дію' }).first().waitFor();

    // Hold a real poll from before the verdict. Deliver it *after* the command
    // reply was lost. All newer polls fail until we reconnect. An old 'same'
    // reply cannot be used to unlock the previous question for a new click.
    await pult.evaluate(() => {
      const fetchNow = window.fetch.bind(window);
      window.fetch = async (url, options) => {
        if (!String(url).includes('/api/v1/state')) return fetchNow(url, options);
        if (window.releaseOldPoll) {
          window.freshPollFailed = true;
          throw new TypeError('simulated offline');
        }
        const old = await fetchNow(url, options);
        await new Promise(resolve => { window.releaseOldPoll = resolve; });
        return old;
      };
      window.reconnect = () => { window.fetch = fetchNow; };
    });
    await pult.waitForFunction(() => window.releaseOldPoll !== undefined);
    // The host explicitly retries only after the lamp has confirmed no award.
    await attempt();
    // Wait until the command has invalidated the old revision and queued a fresh GET.
    // The last successful read timestamp survives transient transport errors.
    await pult.waitForFunction(() => App.busy && App.rev < 0 && App.pollAgain);
    await pult.evaluate(() => window.releaseOldPoll());
    await pult.waitForFunction(() => window.freshPollFailed && !App.busy);
    assert.equal(await pult.evaluate(() => document.getElementById('dock').inert), true);
    assert.equal(applied, true, 'the lamp accepted the second verdict');
    assert.notEqual(verdicts[0].n, verdicts[1].n, 'an explicit user action gets a new number');
    // Try the same verdict again while only stale information is available.
    await pult.evaluate(async () => { if (App.keys.ok) await App.keys.ok(); });
    assert.equal(verdicts.length, 2, 'an old poll cannot re-enable judging without new lamp state');
    await pult.evaluate(() => window.reconnect());
    await pult.locator('.stage-line', { hasText: 'Сокіл: +1' }).waitFor();
    await hall.locator('.scores .team', { hasText: 'Сокіл' }).locator('span', { hasText: /^1$/ }).first().waitFor();
    await pult.reload();
    await pult.waitForFunction(() => App.state?.arena?.phase === 'resolved' && !App.busy);
    await pult.locator('#dock button.primary').click();
    await open.waitFor();
    const scores = await pult.evaluate(async () => (await BR.json('GET', 'state')).teams.slice(0, 2).map(t => t.score));
    assert.deepEqual(scores, [0, 1], 'exactly one point remains after reload and advancing');
    assert.equal(verdicts.length, 2, 'only the two explicit clicks sent verdicts');
    assert.deepEqual(errors, []);
    console.log('PASS lost verdict request, lost acknowledgement, explicit retry, hall and lamp agree after reload');
  } finally {
    sim.stop();
    if (browser) await browser.close();
  }
})().catch(error => { console.error(error); process.exitCode = 1; });
