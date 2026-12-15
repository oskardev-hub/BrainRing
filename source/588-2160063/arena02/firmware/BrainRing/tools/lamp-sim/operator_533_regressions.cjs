'use strict';
const assert = require('node:assert/strict');
const { spawn } = require('node:child_process');
const { chromium } = require('playwright');
const [sim, pages] = process.argv.slice(2), port = String(process.env.BR_SIM_PORT || 18334), base = 'http://127.0.0.1:' + port;
async function post(path, data = '') { const r = await fetch(base + path, { method: 'POST', body: data }); assert.equal(r.status, 200); return r.json(); }

(async () => {
  const model = spawn(sim, [port, pages], { stdio: ['ignore', 'pipe', 'inherit'] }); let browser;
  try {
    const code = await new Promise((resolve, reject) => {
      const timer = setTimeout(() => reject(Error('sim start timeout')), 10000);
      model.once('error', reject);
      model.stdout.on('data', data => { const m = /pairing code (\d{4})/.exec(String(data)); if (m) { clearTimeout(timer); resolve(m[1]); } });
    });
    await post('/sim/setup', 'teams=2&auto=0&fsblock=1&fspoint=1&s1=70000&s2=65000');
    browser = await chromium.launch({ executablePath: process.env.BR_CHROMIUM });
    const context = await browser.newContext({ viewport: { width: 1280, height: 900 }, reducedMotion: 'reduce' });
    const errors = []; context.on('page', p => p.on('pageerror', error => errors.push(error.message)));
    const p = await context.newPage(); await p.goto(base + '/arena?all');
    for (const [i, digit] of [...code].entries()) await p.locator('#code input').nth(i).fill(digit);
    await p.waitForFunction(() => state && state.available);
    await post('/sim/press', 'team=1'); await post('/sim/press', 'team=2');
    await p.waitForFunction(() => state.openError === 'no-eligible-teams');
    assert.equal(await p.locator('#actions [data-op="open"]').count(), 0);
    assert.ok((await p.locator('#phaseHint').innerText()).includes('Повторіть'));
    const before = await p.evaluate(() => ({ q: state.q, scores: state.teams.map(t => t.score) }));
    await p.locator('#actions [data-op="retry"]').click(); await p.locator('#askYes').click();
    await p.waitForFunction(() => !state.openError && state.falseStarts === 0 && !busy);
    assert.deepEqual(await p.evaluate(() => ({ q: state.q, scores: state.teams.map(t => t.score) })), before);
    assert.equal(await p.locator('#actions [data-op="open"]').count(), 1);

    await post('/sim/setup', 'teams=32&auto=0&fsblock=0&fspoint=0&s1=70000&s32=70000');
    await p.waitForFunction(() => state.teams.length === 32 && state.teams[0].score === 70000);
    const hall = await context.newPage(); await hall.goto(base + '/arena/public'); await hall.waitForFunction(() => s && s.teams.length === 32);
    await p.locator('#actions [data-op="open"]').click(); await p.waitForFunction(() => state.phase === 'open');
    await post('/sim/press', 'team=1'); await p.waitForFunction(() => state.phase === 'answering');
    await p.locator('#actions [data-op="correct"]').click(); await p.waitForFunction(() => state.phase === 'result');
    await p.locator('#finish').click(); await p.locator('#askYes').click();
    await p.waitForFunction(() => state.phase === 'final'); await hall.waitForFunction(() => s.phase === 'final');
    assert.equal(await hall.locator('#podium.many .rest .row').count(), 32, 'every team must remain in the final table');
    const score = hall.locator('#podium .rest .row').filter({ has: hall.locator('.nm', { hasText: /^Команда 1$/ }) }).locator('.sc');
    assert.equal(await score.innerText(), '70001');
    await p.locator('#undo').click(); await p.waitForFunction(() => state.phase === 'final' && state.teams[0].score === 70000);
    await hall.waitForFunction(() => [...document.querySelectorAll('#podium .rest .row')].find(row => row.querySelector('.nm').textContent === 'Команда 1')?.querySelector('.sc').textContent === '70000');
    assert.equal(await hall.locator('#podium.many .rest .row').count(), 32);
    await post('/sim/reboot');
    const recovered = await (await fetch(base + '/sim/board')).json(); assert.equal(recovered.scores[0], 70000, 'simulator reboot must preserve int32 scores');
    assert.deepEqual(errors, []);
    console.log('PASS operator 533: explicit same-question retry preserves score, all-blocked action is clear, 32-team final rerenders corrected score, int32 simulated reboot');
  } finally { if (browser) await browser.close(); model.kill(); }
})().catch(error => { console.error(error); process.exitCode = 1; });
