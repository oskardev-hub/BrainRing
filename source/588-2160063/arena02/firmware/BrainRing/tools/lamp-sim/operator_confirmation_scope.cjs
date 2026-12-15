'use strict';
const assert = require('node:assert/strict');
const { spawn } = require('node:child_process');
const { chromium } = require('playwright');

const [sim, webDir] = process.argv.slice(2);
const port = Number(process.env.BR_SIM_PORT || 18198);
const base = 'http://127.0.0.1:' + port;

async function run() {
  const model = spawn(sim, [String(port), webDir], { stdio: ['ignore', 'pipe', 'inherit'] });
  let browser;
  try {
    const code = await new Promise((resolve, reject) => {
      const timeout = setTimeout(() => reject(Error('Simulator did not start')), 15000);
      model.once('error', reject);
      model.stdout.on('data', data => {
        const match = /pairing code (\d{4})/.exec(String(data));
        if (match) { clearTimeout(timeout); resolve(match[1]); }
      });
    });
    browser = await chromium.launch({ executablePath: process.env.BR_CHROMIUM });

    async function pair() {
      const page = await (await browser.newContext()).newPage();
      await page.goto(base + '/arena?all');
      for (const [i, digit] of [...code].entries()) await page.locator('#code input').nth(i).fill(digit);
      await page.waitForFunction(() => !document.querySelector('#pairVeil').classList.contains('show') && state?.q === 1);
      return page;
    }

    const first = await pair();
    const second = await pair();
    const firstRequests = [];
    first.on('request', request => {
      if (request.url().endsWith('/arena/api/v2/cmd')) {
        firstRequests.push(new URLSearchParams(request.postData()).get('op'));
      }
    });
    async function command(page, click, op) {
      const reply = page.waitForResponse(response =>
        response.url().endsWith('/arena/api/v2/cmd') &&
        new URLSearchParams(response.request().postData()).get('op') === op);
      await click();
      assert.equal((await (await reply).json()).res, 'accepted');
      await page.waitForFunction(() => !busy);
    }
    const ask = page => page.locator('#askYes');
    const skip = page => page.locator('#actions button[data-op="skip"]');
    const classicQuestion = q => first.waitForFunction(q => state.q === q && state.phase === 'reading', q);

    await skip(first).click();
    await skip(second).click();
    await command(second, () => ask(second).click(), 'skip');
    await classicQuestion(2);
    await ask(first).click();
    await first.getByText(/Стан гри змінився, дію не виконано/).waitFor({state:'visible'});
    assert.equal(await first.evaluate(() => state.q), 2);
    assert.deepEqual(firstRequests, []);

    await skip(first).click();
    await command(first, () => ask(first).click(), 'skip');
    await classicQuestion(3);
    assert.deepEqual(firstRequests, ['skip']);
    console.log('PASS classic: previous question confirmation sent nothing, new confirmation applied once');
    await first.locator('#toast.show').waitFor({state:'hidden'});

    await first.locator('#arenaBtn').click();
    await command(first, () => ask(first).click(), 'a_enter');
    await first.waitForFunction(() => state.arena?.stage === 'setup');
    await second.waitForFunction(() => state.arena?.stage === 'setup');
    await first.locator('#classicBtn').click();
    await command(second, () => second.locator('#actions button[data-op="a_start"]').click(), 'a_start');
    await first.waitForFunction(() => state.arena?.stage === 'board');
    await ask(first).click();
    await first.getByText(/Стан гри змінився, дію не виконано/).waitFor({state:'visible'});
    assert.equal(await first.evaluate(() => state.arena.stage), 'board');
    assert.deepEqual(firstRequests, ['skip', 'a_enter']);

    await first.locator('#classicBtn').click();
    await command(first, () => ask(first).click(), 'a_exit');
    await first.waitForFunction(() => !state.arena);
    assert.deepEqual(firstRequests, ['skip', 'a_enter', 'a_exit']);
    console.log('PASS tournament: previous stage confirmation sent nothing, new confirmation applied once');
  } finally {
    if (browser) await browser.close();
    model.kill();
  }
}

run().catch(error => { console.error(error); process.exitCode = 1; });
