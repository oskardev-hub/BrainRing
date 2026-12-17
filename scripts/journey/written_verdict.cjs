'use strict';
// node scripts/journey/written_verdict.cjs SIM_BIN FW_DIR
// Changing a provisional point value to an explicit verdict must not strand
// the operator at commit or discard another row / a newly edited value.
const assert = require('node:assert/strict');
const path = require('node:path');
const { chromium } = require('playwright');
const [bin, fw] = process.argv.slice(2);
const { startSim, login, watch } = require(path.resolve(fw, 'tools/lamp-sim/web_sim.cjs'));
const names = ['Сині', 'Сонце', 'Варта'];
const pkg = {
  format: 'brainring.arena', version: 1, id: 'written-check', title: 'Письмовий раунд',
  teams: names.map(name => ({ name })), rules: { writeSeconds: 120, wrong: 'none' },
  blocks: [{ id: 'b', title: 'Оцінювання', questions: [
    { id: 'q', type: 'written', text: 'Запишіть відповідь', price: 100 }
  ] }]
};
const button = (loc, name) => loc.getByRole('button', { name, exact: true });

async function run(browser) {
  const sim = await startSim(bin, fw, 'teams=3&auto=0', 'browser');
  const context = await browser.newContext({ viewport: { width: 1366, height: 820 }, reducedMotion: 'reduce' });
  try {
    const host = await context.newPage(), errors = [];
    watch(host, errors, 'operator');
    host.setDefaultTimeout(9000);
    await login(host, sim);
    await host.locator('#tabs [data-tab=library]').click();
    await host.locator('#tab-library input[type=file]').first().setInputFiles({
      name: 'written.json', mimeType: 'application/json', buffer: Buffer.from(JSON.stringify(pkg))
    });
    await button(host.locator('#tab-library .item', { hasText: pkg.title }), 'Грати').click();
    const at = phase => host.waitForFunction(want => !App.busy && App.state?.arena?.phase === want, phase);
    await at('idle');
    for (const phase of ['ready', 'writing', 'entry']) {
      await host.locator('#dock button.primary').click(); await at(phase);
    }
    const points = i => host.getByLabel('Бали команди ' + names[i], { exact: true });
    const mark = (i, label) => button(points(i).locator('..'), label).click();
    const waitMark = (i, value) => host.waitForFunction(([i, m]) => !App.busy &&
      App.state.arena.entries.some(e => e.team === i && e.mark === m), [i, value]);
    await points(0).fill('50'); await points(1).fill('65'); await points(2).fill('70');
    await mark(0, 'Вірно'); await waitMark(0, 'correct');
    assert.equal(await points(0).inputValue(), '', 'a confirmed correct verdict replaces the old manual draft');
    assert.equal(await points(1).inputValue(), '65', 'do not discard a different team');
    await mark(1, 'Невірно'); await waitMark(1, 'wrong');
    assert.equal(await points(1).inputValue(), '');
    await button(host, 'Зафіксувати результати').click();
    assert.equal(await host.evaluate(() => App.state.arena.phase), 'entry', 'team 3 is still editing');
    assert.equal(await points(2).inputValue(), '70');

    // A real edit made while the previous verdict is in flight has priority.
    let resume;
    const held = new Promise(resolve => { resume = resolve; });
    await host.route('**/api/v1/cmd', async route => {
      await held; await route.continue();
    }, { times: 1 });
    try {
      await Promise.all([host.waitForRequest('**/api/v1/cmd'), mark(2, 'Вірно')]);
      await points(2).fill('75');
    } finally { resume(); }
    await waitMark(2, 'correct');
    assert.equal(await points(2).inputValue(), '75', 'preserve edits made after send');
    await mark(2, '×'); await waitMark(2, 'none');
    assert.equal(await points(2).inputValue(), '', 'remove also abandons the superseded points draft');
    await button(host, 'Зафіксувати результати').click(); await at('resolved');
    assert.deepEqual(await host.evaluate(() => App.state.teams.map(t => t.score)), [100, 0, 0]);
    assert.deepEqual(errors, []);
    console.log('PASS written: correct, wrong, clear, neighbouring and in-flight drafts, one final score');
  } finally { await context.close(); sim.stop(); }
}
(async () => {
  const browser = await chromium.launch({ executablePath: process.env.BR_CHROMIUM });
  try { await run(browser); } finally { await browser.close(); }
})().catch(error => { console.error(error); process.exitCode = 1; });
