'use strict';
// node web_host_flow_e2e.cjs /path/to/lamp /path/to/firmware/BrainRing [screenshots]
// The host's evening as reported on 24.12.2026: a mouse on the pult, Space for
// the main action, dice in the middle of a question, a lamp busy with a save
// at the moment a question is chosen, and the hall frame following the lights.
const assert = require('node:assert/strict');
const { chromium } = require('playwright');
const { startSim, login, watch, shots, sleep } = require('./web_sim.cjs');
const [bin, fw, out] = process.argv.slice(2);
const shot = shots(out);

async function main() {
  const sim = await startSim(bin, fw, 'teams=4');
  const browser = await chromium.launch({ executablePath: process.env.BR_CHROMIUM });
  const errors = [], commands = [];
  try {
    const p = await browser.newPage({ viewport: { width: 1440, height: 900 }, locale: 'uk-UA' });
    const h = await browser.newPage({ viewport: { width: 1280, height: 720 }, locale: 'uk-UA' });
    watch(p, errors, 'pult'); watch(h, errors, 'hall'); p.setDefaultTimeout(10000); h.setDefaultTimeout(10000);
    await login(p, sim);
    p.on('request', r => { if (r.url().endsWith('/api/v1/cmd')) commands.push(r.postDataJSON()); });
    await h.goto(sim.base + '/arena/scenarios/public');
    if (await h.locator('#placeSkip').isVisible()) await h.locator('#placeSkip').click();
    await p.evaluate(async () => {
      const g = BRPack.newPackage('evening', 'Вечір');
      g.teams = ['Сонце', 'Хвиля', 'Вітер', 'Зоря'].map((name, i) => ({ name, color: ['#ff9a1f', '#168bff', '#28d17c', '#c44dff'][i] }));
      g.rules = { captureSeconds: 0, answerSeconds: 60, correct: 'price', wrong: 'none', reveal: 'onSelect', falseStart: 'ignore' };
      g.blocks = [{ id: 'f', kind: 'board', title: 'Поле', columns: ['Міста', 'Річки', 'Моря'], rows: [100, 200, 300],
        questions: Array.from({ length: 9 }, (_, i) => ({ id: 'q' + i, col: i % 3, row: Math.floor(i / 3), type: 'buzzer', text: 'ТЕКСТ ' + i, answer: 'ВІДПОВІДЬ ' + i })) }];
      const r = await BR.upload(g.id, BRPack.toJsonl(g), 0); if (!r.ok) throw Error(JSON.stringify(r));
      await loadLibrary(true);
    });
    await p.locator('.game-card', { hasText: 'Вечір' }).locator('button.primary').first().click();
    await p.locator('.board button.cell').last().waitFor();
    const dock = p.locator('#dock button.primary');
    const phase = (name, q) => p.waitForFunction(([name, q]) => !App.busy && App.state.arena.phase === name && (q === undefined || App.state.arena.q === q), [name, q]);
    const cell = async i => { await p.locator('.board button.cell').nth(i).click(); await phase('ready', i); };
    const hallView = view => h.waitForFunction(view => document.body.dataset.view === view, view);

    // 1. The lamp is saving and refuses the read four times, then drops one.
    let refused = 0;
    await p.route('**/api/v1/question?*', route => ++refused <= 4 ?
      route.fulfill({ status: 503, contentType: 'application/json', body: '{"ok":false,"err":"busy"}' }) : refused === 5 ? route.abort() : route.continue());
    await cell(0);
    await p.locator('.qtext', { hasText: 'ТЕКСТ 0' }).waitFor();
    assert.equal(refused, 6); assert.equal(await p.getByRole('button', { name: 'Повторити' }).count(), 0, 'the host is not asked to retry');
    await p.unroute('**/api/v1/question?*');

    // 2. The answer is on the pult at once, never in the hall; folding lasts for this question.
    const answer = p.locator('details.host-answer .answer');
    assert.ok(await answer.isVisible());
    assert.ok(!(await h.locator('body').innerText()).includes('ВІДПОВІДЬ'));
    await shot(p, 'question');
    await p.locator('details.host-answer summary').click(); assert.ok(!await answer.isVisible());
    await sleep(700); assert.ok(!await answer.isVisible(), 'a poll does not unfold it');

    // 3. Dice, then the buttons: the question is back and the dice stay gone.
    const dice = p.getByRole('button', { name: '🎲 Кубики' });
    await dice.click(); await hallView('dice');
    // A score correction redraws the scene, but the same dice do not fall again.
    await p.locator('.score-panel button').filter({ hasText: '+' }).first().click();
    await h.waitForFunction(() => document.querySelector('.dice-scene.settled'));
    await dock.click(); await phase('open'); await hallView('question');
    await shot(h, 'hall-open');
    await dice.click(); await hallView('dice');
    await p.getByRole('button', { name: 'Ніхто не відповів' }).click(); await phase('resolved'); await hallView('question');
    assert.equal(commands.filter(c => c.op === 'dice.roll').length, 2);

    // 4. Space is the button labelled «Пробіл», whatever the mouse pressed last.
    await p.keyboard.press('Space'); await phase('idle', -1); await hallView('board');
    await cell(1);
    assert.ok(await answer.isVisible(), 'open again for the next question');
    await dock.click(); await phase('open');
    await p.getByRole('button', { name: 'Показати відповідь', exact: true }).click();
    await p.getByRole('dialog').getByRole('button', { name: 'Показати в залі' }).click();
    await phase('resolved'); await h.getByText('ВІДПОВІДЬ 1').waitFor();
    const before = commands.length;
    await p.keyboard.press('Space'); await phase('idle', -1); await hallView('board');
    assert.deepEqual(commands.slice(before).map(c => c.op), ['block'], 'Space returns to the board and does not hide the answer');
    // A button reached with Tab still belongs to the keyboard user.
    await cell(2); await p.locator('[data-focus$=":text"]').focus(); await p.keyboard.press('Space');
    await p.waitForFunction(() => !App.busy && App.state.arena.textShown === false);
    assert.equal(await p.evaluate(() => App.state.arena.phase), 'ready');

    // 5. Hidden text stays hidden for the next questions until switched back on.
    const back = async () => { await p.locator('.question-tools').getByRole('button', { name: 'Назад на поле' }).click(); await phase('idle', -1); };
    await back(); await cell(3); await hallView('question');
    assert.equal(await p.evaluate(() => App.state.arena.textShown), false);
    assert.ok(!(await h.locator('#screen').innerText()).includes('ТЕКСТ 3'));
    await dock.click(); await phase('open');
    assert.equal(await p.evaluate(() => App.state.arena.textShown), false);
    await p.getByRole('button', { name: 'Ніхто не відповів' }).click(); await phase('resolved');
    await p.locator('[data-focus$=":text"]').click(); await p.waitForFunction(() => !App.busy && App.state.arena.textShown);
    await p.keyboard.press('Space'); await phase('idle', -1);
    await cell(4); await h.getByText('ТЕКСТ 4').waitFor();

    // 6. The frame runs the lamp's reading effect: the brightest point of the
    // canvas is where the lamp's own clock puts the dot.
    const state = () => h.evaluate(async () => {
      const c = document.querySelector('.stage-light.on'), row = c.getContext('2d').getImageData(0, 0, c.width, 1).data;
      return { alpha: Array.from({ length: c.width }, (_, i) => row[i * 4 + 3]), want: StageLight.soften(StageLight.pixels(StageLight.light, StageLight.lamp(performance.now()), c.width), 6).map(v => Math.max(...v)),
        fx: StageLight.light.fx, scene: StageLight.light.scene, color: [...row.slice(0, 4)], query: StageLight.query() };
    });
    const center = v => { const t = v.reduce((a, b) => a + b, 0); return v.reduce((a, b, i) => a + b * i, 0) / t; };
    await h.waitForFunction(() => document.querySelector('.stage-light.on') && StageLight.light?.scene === 0);
    const places = [];
    for (let i = 0; i < 8; i++) { const s = await state(); assert.equal(s.fx, 10); places.push(center(s.alpha)); assert.ok(Math.abs(center(s.alpha) - center(s.want)) < 3, 'drawn frame is on the lamp clock'); await sleep(350); }
    assert.ok(Math.max(...places) - Math.min(...places) > 10, 'the dot moves: ' + places.map(Math.round));
    // Lamp clock in the browser against the simulator's own answer.
    const drift = await h.evaluate(async () => {
      let best = [1e9, 0];
      for (let i = 0; i < 5; i++) { const a = performance.now(), r = await BR.json('GET', 'public'), b = performance.now(); if (b - a < best[0]) best = [b - a, r.light.at - StageLight.lamp((a + b) / 2)]; }
      return best;
    });
    assert.ok(Math.abs(drift[1]) < 60, 'clock difference, ms: ' + drift);
    await shot(h, 'hall-reading');
    await dock.click(); await phase('open'); await h.waitForFunction(() => StageLight.light.fx === 9);
    await h.waitForFunction(() => { const c = document.querySelector('.stage-light'), d = c.getContext('2d').getImageData(0, 0, c.width, 1).data; for (let i = 0; i < c.width; i++) if (d[i * 4 + 3] < 110) return false; return true; }); // the rainbow fills the frame
    await shot(h, 'hall-rainbow');
    await sim.post('/sim/press', 'team=2'); await phase('answer'); await h.waitForFunction(() => StageLight.light.scene === 2);
    await h.waitForFunction(() => { const c = document.querySelector('.stage-light'), d = c.getContext('2d').getImageData(0, 0, 1, 1).data; return d[2] > 200 && d[0] < 60; });
    await shot(h, 'hall-answer');
    await p.locator('#dock button.ok').click();
    await h.waitForFunction(() => { const d = document.querySelector('.stage-light').getContext('2d').getImageData(0, 0, 1, 1).data; return d[1] > 200 && d[0] < 40 && d[2] < 120; });
    await phase('idle', -1); // returns to the board by itself after a verdict

    // The clocks of both screens on a slow network: the same second as the lamp.
    await cell(6); await dock.click(); await phase('open');
    for (const page of [p, h]) await page.route('**/api/v1/{state,public}**', async route => { await sleep(150); const r = await route.fetch(); await sleep(150); await route.fulfill({ response: r }); });
    await sim.post('/sim/press', 'team=1'); await phase('answer'); await h.waitForFunction(() => document.body.dataset.view === 'question' && document.querySelector('.timer[data-running="1"]'));
    for (const [page, name] of [[p, 'pult'], [h, 'hall']]) {
      const gap = await page.evaluate(async () => {
        const e = document.querySelector('.timer[data-running="1"]'), at = performance.now(), r = await BR.json('GET', 'public'), b = performance.now();
        const from = e.dataset.at ? Number(e.dataset.at) : null;
        return from === null ? null : (Number(e.dataset.left) - ((at + b) / 2 - from)) - r.timer.left;
      });
      if (gap !== null) assert.ok(Math.abs(gap) < 110, name + ' timer differs from the lamp, ms: ' + gap);
    }
    for (const page of [p, h]) await page.unrouteAll({ behavior: 'ignoreErrors' });
    await p.locator('#dock button.ok').click(); await phase('idle', -1);

    // 7. An effect changed in the app reaches the hall without a new question;
    // one the browser cannot compute is shown from the lamp's real colours.
    await sim.post('/sim/effect', 'scene=0&fx=66');
    await h.waitForFunction(() => StageLight.light.fx === 66 && StageLight.query().includes('&px=1'));
    await h.waitForFunction(() => { const c = document.querySelector('.stage-light'), d = c.getContext('2d').getImageData(0, 0, c.width, 1).data; let red = 0, dark = 0;
      for (let i = 0; i < c.width; i++) d[i * 4 + 3] > 50 && d[i * 4] > 200 ? red++ : d[i * 4 + 3] < 30 && dark++; return red >= 2 && dark > 60; });
    // Blackout is black: no frame.
    await p.locator('.hall-panel').getByRole('button', { name: 'Чорний', exact: true }).click(); await hallView('blank');
    await h.waitForFunction(() => !document.querySelector('.stage-light.on'));
    assert.deepEqual(errors, []);
    console.log('PASS host flow: question survives a busy lamp, answer ready, dice end with play, Space keeps its label, text choice for the game, hall frame on the lamp clock');
  } finally { await browser.close(); sim.stop(); }
}
main().catch(e => { console.error(e); process.exitCode = 1; });
