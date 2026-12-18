'use strict';
// Real question import, operator input, native C++ lamp, separate audience.
// A tie consumes the occupied ranks even when the tied players get no points.
// node scripts/journey/numeric_scoring.cjs SIM_BIN FW_DIR
const assert = require('node:assert/strict');
const path = require('node:path');
const { chromium } = require('playwright');
const [bin, fw] = process.argv.slice(2);
const { startSim, login, watch } = require(path.resolve(fw, 'tools/lamp-sim/web_sim.cjs'));
const names = ['Сині', 'Сонце', 'Варта'];
const rounds = [
  // Reload before scoring these close neighbours and save without editing.
  // If the host rounds its own draft or the lamp loses a digit, a tie can appear.
  { resave: true, target: 0.3, values: [0.3, 0.3000000000000001, 0.3000000000000002], scores: [300, 200, 100] },
  { resave: true, target: 0.30000000001, values: [0.3, 0.30000000001, 0.30000000003], scores: [200, 300, 100] },
  { resave: true, target: 1e13, values: [1e13, 1e13+1, 1e13+100], scores: [300, 200, 100] },
  { tie: 'all', target: 0.2, values: [0.1, 0.3, 0.300001], scores: [300, 300, 100] },
  { tie: 'none', target: 0.2, values: [0.1, 0.3, 0.300001], scores: [0, 0, 100] },
  { tie: 'all', target: 0.2, values: [0.3, 0.300001, 0.1], scores: [300, 100, 300] },
  { tie: 'none', target: 0.2, values: [0.300001, 0.1, 0.2], scores: [100, 200, 300] },
  { target: 0.1234567, values: [0.1, 0.3, 0.4], scores: [300, 200, 100] },
  { target: 4e-7, values: [0.1, 0.3, 0.4], scores: [300, 200, 100] },
  { target: 2, answer: '', values: [1, 4, 5], scores: [300, 200, 100] },
  { target: 0, answer: 'Нуль', values: [1, 2, 3], scores: [300, 200, 100] }
];
const pkg = {
  format: 'brainring.arena', version: 1, id: 'score-check', title: 'Точний рахунок',
  teams: names.map(name => ({ name })), rules: { writeSeconds: 120 },
  blocks: [{ id: 'b', title: 'Числа', questions: rounds.map((sample, i) => ({
    id: 'x' + i, type: 'numeric', text: 'Відповідь з дробом №' + (i + 1),
    target: sample.target, answer: sample.answer, awards: [300, 200, 100], rules: { numericTie: sample.tie }
  })) }]
};
const button = (loc, name) => loc.getByRole('button', { name, exact: true });

async function run(browser) {
  const sim = await startSim(bin, fw, 'teams=3&auto=0', 'browser');
  const context = await browser.newContext({ viewport: { width: 1366, height: 820 }, reducedMotion: 'reduce' });
  try {
    const page = await context.newPage(), hall = await context.newPage(), errors = [];
    watch(page, errors, 'operator'); watch(hall, errors, 'audience');
    page.setDefaultTimeout(10000); hall.setDefaultTimeout(10000);
    await login(page, sim);
    await page.locator('#tabs [data-tab=library]').click();
    await page.locator('#tab-library input[type=file]').first().setInputFiles({
      name: 'decimal.json', mimeType: 'application/json', buffer: Buffer.from(JSON.stringify(pkg))
    });
    await button(page.locator('#tab-library .item', { hasText: pkg.title }), 'Грати').click();
    const at = phase => page.waitForFunction(want => !App.busy && App.state?.arena?.phase === want, phase);
    await at('idle');
    await hall.goto(sim.base + '/arena/scenarios/public');
    if (await hall.locator('#placeSkip').isVisible()) await hall.locator('#placeSkip').click();
    let expected = [0, 0, 0];
    for (const [q, sample] of rounds.entries()) {
      for (const next of ['ready', 'writing']) {
        await page.locator('#dock button.primary').click(); await at(next);
      }
      assert.equal(await page.evaluate(() => App.state.arena.q), q);
      await hall.getByText(pkg.blocks[0].questions[q].text, { exact: true }).waitFor();
      assert.equal(await hall.locator('.answer').count(), 0, 'answer hidden during entry');
      for (const [i, value] of sample.values.entries()) {
        const input = page.getByLabel('Число команди ' + names[i], { exact: true });
        await input.fill(String(value));
        await button(input.locator('..'), 'Зберегти').click();
        await page.waitForFunction(({ i, value }) => !App.busy &&
          App.state.arena.entries.some(e => e.team === i && e.value === value), { i, value });
      }
      if (sample.resave) {
        await page.reload(); await at('writing');
        for (const [i, value] of sample.values.entries()) {
          const input = page.getByLabel('Число команди ' + names[i], { exact: true });
          assert.equal(Number(await input.inputValue()), value, 'retained individual value post-reload');
          const sent = page.waitForRequest('**/api/v1/cmd');
          await button(input.locator('..'), 'Зберегти').click();
          assert.equal((await sent).postDataJSON().value, value);
          await at('writing');
        }
        const hidden = await hall.evaluate(async () => (await BR.json('GET', 'public')).question);
        assert.ok(!('values' in hidden || 'answer' in hidden || 'target' in hidden));
      }
      await page.locator('#dock button.primary').click(); await at('entry');
      await button(page, 'Зафіксувати результати').click(); await at('resolved');
      expected = expected.map((score, i) => score + sample.scores[i]);
      assert.deepEqual(await page.evaluate(() => App.state.teams.map(t => t.score)), expected, 'round ' + q);
      await hall.waitForFunction(scores => {
        const visible = [...document.querySelectorAll('.scores .team span')].map(el => Number(el.textContent));
        return JSON.stringify(visible) === JSON.stringify(scores);
      }, expected);
      assert.equal(await hall.locator('.answer').count(), 0, 'points are not a reveal');
      if (sample.resave) {
        const values = sample.values.map((value, i) => names[i] + ': ' + value).join(' · ');
        await hall.getByText(values, { exact: true }).waitFor();
      }
      await button(page, 'Показати відповідь').first().click();
      await page.waitForFunction(() => App.state.arena.answerShown && !App.busy);
      const answer = await hall.locator('.answer').evaluate(el => el.lastChild.textContent);
      assert.ok(answer);
      if (sample.answer) assert.equal(answer, sample.answer);
      else assert.equal(Number(answer), sample.target, 'operator and audience must agree on the exact target');
    }
    assert.deepEqual(errors, []);
    console.log('PASS operator + native lamp + hall: precision through reload, decimal ties, no-tie control and explicit reveals', expected);
  } finally { await context.close(); sim.stop(); }
}
(async () => {
  const browser = await chromium.launch({ executablePath: process.env.BR_CHROMIUM });
  try { await run(browser); } finally { await browser.close(); }
})().catch(error => { console.error(error); process.exitCode = 1; });
