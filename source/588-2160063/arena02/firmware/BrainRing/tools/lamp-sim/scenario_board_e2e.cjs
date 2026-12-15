'use strict';
// Real controller + browser regression for the board -> question -> answer ->
// same-board flow. Simulator radio presses exercise Scenario::press directly;
// no browser-side substitute for the scoring engine is used.
const assert = require('node:assert/strict');
const { spawn } = require('node:child_process');
const { chromium } = require('playwright');
const fs = require('node:fs/promises');
const os = require('node:os');
const path = require('node:path');
const [sim, pages] = process.argv.slice(2);
const port = String(process.env.BR_SIM_PORT || 18336), base = 'http://127.0.0.1:' + port;
const pkg = {
  format: 'brainring.arena', version: 1, id: 'board-flow', title: 'BIBLE ARENA — перевірка поля',
  teams: [
    { name: 'Діти грому', color: '#25b9ff' }, { name: 'ТЕТЕЛЕСТАЙ', color: '#a988ff' },
    { name: 'Екклезіасти', color: '#ffc568' }, { name: '5.45', color: '#63d4a1' }
  ],
  rules: { captureSeconds: 0, answerSeconds: 120, reveal: 'onSelect', falseStart: 'ignore' },
  blocks: [0, 1].map(page => ({
    id: 'board' + (page + 1), kind: 'board', title: 'Поле ' + (page + 1),
    columns: page ? ['МАШИНА ЧАСУ', 'ЗАШИФРОВАНИЙ КАДР', 'BIBLEGRAM', 'МАСТЕРШЕФ', 'ФІНАЛ'] : ['ХТО Я?', 'БІБЛІЙНИЙ ПАЗЛ', 'ЧОРНИЙ ЯЩИК', 'ЧИСЛА', 'ХТО ЦЕ СКАЗАВ'],
    rows: [100, 200, 300, 400],
    questions: Array.from({ length: 20 }, (_, i) => ({
      id: 'q' + (page * 20 + i + 1), col: i % 5, row: Math.floor(i / 5), type: 'buzzer',
      text: 'Питання з поля ' + (page + 1) + ', клітинка ' + (i + 1), answer: 'SECRET_ANSWER_' + i,
      notes: 'SECRET_HOST_NOTES ' + 'Довгі нотатки ведучого. '.repeat(20),
      ...(i % 5 === 0 ? { ext: { original_question: { board_cell_label: '?', hide_points: true }, private: 'SECRET_EXTENSION' } } : {})
    }))
  }))
};

async function main() {
  const storage = await fs.mkdtemp(path.join(os.tmpdir(), 'scenario-board-e2e-'));
  const model = spawn(sim, [port, pages, path.join(pages, 'scenarios'), storage], { stdio: ['ignore', 'pipe', 'pipe'] });
  let browser, p, log = '';
  model.stderr.on('data', d => { log += d; });
  try {
    const code = await new Promise((resolve, reject) => {
      const timer = setTimeout(() => reject(Error('Simulator start failed: ' + log)), 10000);
      model.once('error', reject); model.once('exit', n => reject(Error('Simulator exited: ' + n + ' ' + log)));
      model.stdout.on('data', d => { log += d; const m = /pairing code (\d{4})/.exec(log); if (m) { clearTimeout(timer); resolve(m[1]); } });
    });
    browser = await chromium.launch({ executablePath: process.env.BR_CHROMIUM });
    const context = await browser.newContext({ viewport: { width: 1440, height: 1000 }, reducedMotion: 'reduce' });
    const errors = [];
    context.on('page', page => page.on('pageerror', error => errors.push(error.message)));
    p = await context.newPage(); p.setDefaultTimeout(15000);
    await p.goto(base + '/arena?all');
    await p.waitForSelector('#pairVeil.show');
    for (const [i, digit] of [...code].entries()) await p.locator('#code input').nth(i).fill(digit);
    await p.waitForFunction(() => typeof state !== 'undefined' && state && state.available);
    await p.goto(base + '/arena/scenarios');
    await p.waitForFunction(() => typeof App !== 'undefined' && App.state);
    const commands = [];
    p.on('request', request => { if (request.method() === 'POST' && request.url().endsWith('/api/v1/cmd')) commands.push(JSON.parse(request.postData())); });
    const tab = name => p.locator(`#tabs [data-tab="${name}"]`).click();
    await tab('library');
    await p.locator('#tab-library input[type=file]').first().setInputFiles({ name: 'board-flow.json', mimeType: 'application/json', buffer: Buffer.from(JSON.stringify(pkg)) });
    await p.waitForFunction(() => Editor.pkg?.id === 'board-flow' && App.tab === 'editor');
    await p.locator('#edSave').click();
    await p.waitForFunction(() => !Editor.saving && !Editor.dirty);
    await tab('library'); await p.getByRole('button', { name: 'Почати гру', exact: true }).click();
    await p.waitForFunction(() => App.state.arena?.phase === 'idle' && App.tab === 'game');
    await p.locator('.board button.cell').last().waitFor();
    assert.equal(await p.locator('.board button.cell').count(), 20);
    assert.equal(await p.locator('.board .col').count(), 5);
    assert.equal(await p.locator('.board-page').count(), 2);
    assert.equal(await p.locator('#dock button.primary').count(), 0, 'idle board must wait for a deliberate cell choice');
    assert.equal(await p.locator('#dock').count(), 0, 'idle board must not cover the team strip with an empty dock');
    await p.waitForFunction(() => document.querySelector('.board button.cell')?.textContent === '?');
    const hall = await context.newPage(); await hall.goto(base + '/arena/scenarios/public');
    await hall.waitForFunction(() => document.querySelector('.board .cell')?.textContent === '?');
    assert.equal((await hall.locator('body').innerText()).includes('SECRET_'), false);

    // An unopened selection returns without consuming the cell or moving to
    // another question. No engine "next" command represents this action.
    await p.locator('.board button.cell').nth(0).click();
    await p.waitForFunction(() => App.state.arena.q === 0 && App.state.arena.phase === 'ready' && !App.busy);
    await p.locator('details.host-answer > summary').waitFor();
    assert.equal(await p.locator('details.host-answer').evaluate(node => node.open), false);
    assert.equal(await p.locator('details.host-answer .answer').isVisible(), false);
    assert.equal((await hall.locator('body').innerText()).includes('SECRET_'), false);
    const beforeUntouchedBack = commands.length;
    await p.locator('.question-tools').getByRole('button', { name: 'Назад на поле', exact: true }).click();
    await p.waitForFunction(() => App.state.arena.q === -1 && !App.busy);
    assert.equal(await p.evaluate(() => App.state.arena.status[0] & 3), 0);
    assert.deepEqual(commands.slice(beforeUntouchedBack).map(c => c.op), ['unselect']);

    // An active question requires confirmation. A concurrent physical press
    // invalidates the confirmation rather than closing another state.
    await p.locator('.board button.cell').nth(1).click();
    await p.waitForFunction(() => App.state.arena.q === 1 && !App.busy);
    await p.locator('#dock button.primary').click();
    await p.waitForFunction(() => App.state.arena.phase === 'open' && !App.busy);
    await p.locator('.question-tools').getByRole('button', { name: 'Назад на поле', exact: true }).click();
    await p.locator('.modal').getByRole('button', { name: 'Скасувати', exact: true }).click();
    assert.equal(await p.evaluate(() => App.state.arena.phase), 'open');
    await p.locator('.question-tools').getByRole('button', { name: 'Назад на поле', exact: true }).click();
    await fetch(base + '/sim/press', { method: 'POST', body: 'team=1' });
    await p.waitForFunction(() => App.state.arena.phase === 'answer');
    await p.locator('.modal').getByRole('button', { name: 'На поле', exact: true }).click();
    await p.waitForFunction(() => !App.busy);
    assert.equal(await p.evaluate(() => App.state.arena.phase), 'answer', 'stale close prompt must leave a new responder untouched');
    const beforeClose = commands.length;
    await p.locator('.question-tools').getByRole('button', { name: 'Назад на поле', exact: true }).click();
    await p.locator('.modal').getByRole('button', { name: 'На поле', exact: true }).click();
    await p.waitForFunction(() => App.state.arena.q === -1 && !App.busy);
    assert.deepEqual(commands.slice(beforeClose).map(c => c.op), ['question.close', 'block']);
    assert.equal(await p.evaluate(() => App.state.arena.block), 0);
    assert.equal(await p.evaluate(() => App.state.arena.status[1] & 3), 1);

    // Host-only answer disclosure is separate from the audience's explicit
    // reveal. It remains open across ordinary controller polling.
    await p.locator('.board button.cell').nth(2).click();
    await p.waitForFunction(() => App.state.arena.q === 2 && !App.busy);
    await p.locator('details.host-answer > summary').focus();
    await p.keyboard.press('Space');
    await p.waitForTimeout(900);
    assert.equal(await p.locator('details.host-answer').evaluate(node => node.open), true);
    assert.equal(await p.evaluate(() => App.state.arena.phase), 'ready', 'Space on a disclosure must not trigger the global next action');
    assert.equal((await hall.locator('body').innerText()).includes('SECRET_'), false);
    await p.getByRole('button', { name: 'Показати відповідь', exact: true }).click();
    await hall.getByText('SECRET_ANSWER_2', { exact: false }).waitFor();
    assert.equal((await hall.locator('body').innerText()).includes('SECRET_HOST'), false);
    await p.getByRole('button', { name: 'Відповідь показано', exact: true }).click();
    await hall.waitForFunction(() => !document.body.innerText.includes('SECRET_ANSWER_2'));
    await p.locator('#dock button.primary').click();
    await p.waitForFunction(() => App.state.arena.phase === 'open' && !App.busy);
    await fetch(base + '/sim/press', { method: 'POST', body: 'team=1' });
    await p.waitForFunction(() => App.state.arena.phase === 'answer' && !App.busy);
    await p.locator('#dock button.ok').click();
    await p.waitForFunction(() => App.state.arena.phase === 'resolved' && !App.busy);
    assert.equal(await p.evaluate(() => App.state.teams[0].score), 100);
    const beforeResolvedBack = commands.length;
    await p.locator('#dock button.primary').click();
    await p.waitForFunction(() => App.state.arena.q === -1 && !App.busy);
    assert.deepEqual(commands.slice(beforeResolvedBack).map(c => c.op), ['block']);
    assert.equal(await p.evaluate(() => App.state.arena.block), 0);
    assert.equal(await p.evaluate(() => App.state.arena.status[2] & 3), 1);
    await p.locator('body').click({ position: { x: 2, y: 200 } });
    await p.keyboard.press('Space');
    await p.waitForTimeout(400);
    assert.equal(await p.evaluate(() => App.state.arena.q), -1, 'the board must not retain the previous question shortcut');

    await p.locator('.board-page').nth(1).click();
    await p.waitForFunction(() => App.state.arena.block === 1 && App.state.arena.q === -1 && !App.busy);
    assert.equal(await p.locator('.board button.cell').count(), 20);
    assert.match(await p.locator('.board-page[aria-current="page"]').innerText(), /Поле 2/);
    await p.setViewportSize({ width: 412, height: 915 });
    assert.equal(await p.evaluate(() => document.documentElement.scrollWidth <= innerWidth + 1), true, 'board layout must not overflow the Pixel-sized viewport');
    assert.ok(await p.locator('.board button.cell').first().evaluate(node => node.getBoundingClientRect().height) >= 44, 'touch cells must remain usable');
    await p.locator('.board button.cell').nth(2).click();
    await p.waitForFunction(() => App.state.arena.q === 22 && !App.busy);
    await p.locator('details.host-answer > summary').click();
    assert.equal(await p.evaluate(() => document.documentElement.scrollWidth <= innerWidth + 1), true, 'expanded host notes must wrap on phone');
    await p.locator('.question-tools').getByRole('button', { name: 'Назад на поле', exact: true }).click();
    await p.waitForFunction(() => App.state.arena.q === -1 && !App.busy);
    assert.deepEqual(errors, []);
    console.log('PASS board UI: two 5x4 fields, deliberate cell choice, ready unselect, guarded active close, stale confirmation protection, same-board result return, answer privacy, local disclosure retention, Pixel-sized wrapping');
  } catch (error) {
    if (p) console.error('Browser state:', await p.evaluate(() => ({ url: location.href, tab: typeof App === 'undefined' ? null : App.tab, state: typeof App === 'undefined' ? null : App.state?.arena, text: document.body.innerText.slice(-4000) })).catch(() => null));
    throw error;
  } finally {
    if (browser) await browser.close(); model.kill(); await fs.rm(storage, { recursive: true, force: true });
  }
}
main().catch(error => { console.error(error); process.exitCode = 1; });
