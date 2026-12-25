'use strict';
// What the host sees of the paired buttons, hotkeys after a mouse click and
// the verdict on the hall screen. Real console and hall, simulated lamp.
// Usage: node web_buttons_e2e.cjs SIM_BIN FW_DIR [shots]
const assert = require('node:assert/strict');
const { chromium } = require('playwright');
const { startSim, watch, login, shots, startButtons } = require('./web_sim.cjs');
const [bin, fw, out] = process.argv.slice(2);
const shot = shots(out);
(async () => {
  const sim = await startSim(bin, fw), errors = [];
  const browser = await chromium.launch();
  try {
    const ctx = await browser.newContext({ viewport: { width: 1366, height: 768 } });
    const pult = await ctx.newPage(); watch(pult, errors, 'pult');
    const hardware = rows => sim.post('/sim/hardware', 'input=2&rows=' + rows);
    await hardware('0:3:80,1:3:9,2:2:55,32:3:60');
    await login(pult, sim);
    await pult.waitForFunction(() => App.library && !App.libraryLoading);
    const ready = pult.locator('.readiness .btn-state');
    await ready.first().waitFor();
    assert.deepEqual((await ready.allTextContents()).slice(0, 4),
      ['кнопка · 80%', 'кнопка · 9% — зарядіть', 'кнопка спить — прокинеться сама або від натискання', 'без кнопки']);
    assert.match(await pult.locator('.readiness').innerText(), /Кнопка ведучого на зв’язку/);
    await shot(pult, '01-ready');
    await startButtons(pult);
    await pult.locator('#dock button.primary', { hasText: 'Відкрити кнопки' }).waitFor();
    const hall = await ctx.newPage(); watch(hall, errors, 'hall');
    await hall.setViewportSize({ width: 1920, height: 1080 });
    await hall.goto(sim.base + '/arena/scenarios/public');
    // A lost button reaches the host although the game itself did not change,
    // and the screen is not rebuilt for it.
    const rows = pult.locator('.teams .btn-state');
    await pult.evaluate(() => { window.kept = document.querySelector('.stage-line'); });
    await hardware('0:1,1:3:40,2:3:55,32:3:60');
    await pult.waitForFunction(() => document.querySelector('.teams .btn-state')?.textContent === 'кнопка не на зв’язку');
    assert.equal(await rows.nth(1).textContent(), 'кнопка · 40%');
    assert.ok(await pult.evaluate(() => window.kept.isConnected), 'a button status does not rebuild the stage');
    // Click with the mouse, then judge from the keyboard: the focus stays on a button.
    await pult.locator('#dock button.primary').click();
    await hall.locator('.call', { hasText: 'Тисніть' }).waitFor();
    await sim.post('/sim/press', 'team=2');
    await pult.locator('#dock button.ok').waitFor();
    await shot(pult, '02-answer'); await shot(hall, '02-hall-answer');
    await pult.locator('#tab-game button').first().focus();
    await pult.keyboard.press('1');
    const won = hall.locator('.scores .team.won');
    await won.locator('.role', { hasText: 'Вірно +1' }).waitFor({ timeout: 5000 });
    assert.equal(await won.count(), 1); assert.equal(await hall.locator('.floor').count(), 0);
    await shot(pult, '03-resolved'); await shot(hall, '03-hall-won');
    await pult.setViewportSize({ width: 390, height: 844 }); await shot(pult, '04-phone');
    await pult.setViewportSize({ width: 1366, height: 768 });
    await pult.locator('#dock button.primary').first().click();
    await won.waitFor({ state: 'detached' });
    // A busy lamp is asked again for reads and uploads, not for unknown outcomes.
    const tries = await pult.evaluate(async () => {
      const real = BR.request, seen = [];
      BR.request = async function (method, path, ...rest) {
        seen.push(method + ' ' + path.split('?')[0]);
        if (seen.length < 3) return new Response('{"ok":false,"err":"busy"}', { status: 503 });
        return real.call(this, method, path, ...rest);
      };
      try { await BR.download('scenario?id=' + QUICK_ID); return seen.length; } finally { BR.request = real; }
    });
    assert.ok(tries >= 3, 'busy reads are repeated');
    assert.deepEqual(errors, []);
    console.log('PASS web buttons: live link and charge, no rebuild, digits after a click, verdict in the hall, busy reads');
  } finally { await browser.close(); sim.stop(); }
})().catch(e => { console.error(e); process.exitCode = 1; });
