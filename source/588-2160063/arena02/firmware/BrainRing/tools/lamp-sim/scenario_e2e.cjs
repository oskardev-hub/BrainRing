'use strict';
// Actual browser + actual C++ Scenario::Service, parser, engine, filesystem,
// checkpoints and journal. No JavaScript implementation of scoring rules.
const assert = require('node:assert/strict');
const { chromium } = require('playwright');
const crypto = require('node:crypto');
const { startSim, login, watch } = require('./web_sim.cjs');
const [bin, fw] = process.argv.slice(2);
const png = Buffer.from('iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAQAAAC1HAwCAAAAC0lEQVR42mP8/x8AAwMCAO+ip1sAAAAASUVORK5CYII=', 'base64');
const imageHash = crypto.createHash('sha256').update(png).digest('hex');
const pkg = {
  format: 'brainring.arena', version: 1, id: 'browser-e2e', title: 'Гра до збереження',
  teams: [{ name: 'Команда; "А"', color: '#008cff' }, { name: '=Команда Б', color: '#ffb000' }],
  rules: { captureSeconds: 0, answerSeconds: 120, writeSeconds: 120, reveal: 'onSelect', falseStart: 'ignore' },
  blocks: [{ id: 'b1', title: 'Три формати', questions: [
    { id: 'buzz', type: 'buzzer', price: 100, text: 'Публічне питання', answer: 'SECRET_ANSWER', notes: 'SECRET_NOTES ' + 'Ж'.repeat(3700), media: [{ type: 'image', src: 'question.png', sha256: imageHash }] },
    { id: 'number', type: 'numeric', text: 'Уведіть число', target: 42, awards: [50, 20] },
    { id: 'auction', type: 'auction', text: 'Аукціон', price: 100, auction: { min: 1, max: 100, stake: 'points', win: 'price+bid' } }
  ] }]
};

async function main() {
  const model = await startSim(bin, fw);
  let browser;
  try {
    browser = await chromium.launch({ executablePath: process.env.BR_CHROMIUM });
    const context = await browser.newContext({ viewport: { width: 1280, height: 900 }, reducedMotion: 'reduce' });
    const errors = [], p = await context.newPage(), base = model.base;
    watch(p, errors, 'pult'); p.setDefaultTimeout(10000);
    await login(p, model);
    const commands = [];
    p.on('request', request => { if (request.method() === 'POST' && request.url().endsWith('/api/v1/cmd')) commands.push(JSON.parse(request.postData())); });
    const tab = name => p.locator(`#tabs [data-tab="${name}"]`).click();
    const imported = value => ({ name: value.id + '.json', mimeType: 'application/json', buffer: Buffer.from(JSON.stringify(value)) });
    await tab('library');
    const board = { format: 'brainring.arena', version: 1, id: 'editor-board', title: 'Board', abilities: [{ id: 'card', title: 'Card' }], blocks: [{ id: 'b1', kind: 'board', columns: ['Одна', 'Друга'], rows: [100, 200], questions: [{ id: 'q1', col: 0, row: 0, type: 'buzzer' }] }] };
    board.blocks[0].questions.push({ id: 'q2', col: 1, row: 1, text: 'Залишити обидва питання' });
    await p.locator('#tab-library input[type=file]').first().setInputFiles(imported(board));
    await p.locator('#tab-library .item', { hasText: board.title }).getByRole('button', { name: 'Змінити' }).click();
    await p.waitForFunction(() => Editor.pkg?.id === 'editor-board' && App.tab === 'editor');
    await p.locator('#edTree button.round').first().click();
    await p.locator('#edForm .ed-cell').first().click();
    await p.getByLabel('Категорія табло', { exact: true }).selectOption('1');
    await p.getByLabel('Категорія табло', { exact: true }).selectOption('0');
    await p.getByLabel('Рядок (ціна)', { exact: true }).selectOption('1');
    await p.getByLabel('Рядок (ціна)', { exact: true }).selectOption('0');
    assert.deepEqual(await p.evaluate(() => [Editor.pkg.blocks[0].questions[0].col, Editor.pkg.blocks[0].questions[0].row]), [0, 0]);
    const col = p.getByLabel('Категорія табло', { exact: true });
    await p.getByLabel('Рядок (ціна)', { exact: true }).selectOption('1');
    await col.selectOption('1');
    await p.locator('.modal').getByRole('button', { name: 'Скасувати' }).click();
    assert.equal(await col.inputValue(), '0');
    await col.selectOption('1');
    await p.locator('.modal').getByRole('button', { name: 'Поміняти місцями', exact: true }).click();
    assert.deepEqual(await p.evaluate(() => Editor.pkg.blocks[0].questions.map(q => [q.id, q.col, q.row])), [['q1', 1, 1], ['q2', 0, 1]]);
    const selected = p.getByRole('radio', { checked: true });
    await selected.press('ArrowRight');
    assert.ok(await selected.evaluate(el => document.activeElement === el && el.tabIndex === 0));
    await selected.press('ArrowLeft');
    assert.equal(await p.evaluate(() => Editor.pkg.blocks[0].questions[0].type || 'buzzer'), 'buzzer');
    await p.locator('#edTree button', { hasText: 'Карти' }).click();
    await p.getByLabel('Видно на екрані').selectOption('1');
    assert.equal(await p.evaluate(() => Editor.pkg.abilities[0].public), false);
    await p.locator('#edTree button', { hasText: 'Гра й команди' }).click();
    await p.getByRole('button', { name: '+ Команда', exact: true }).click();
    await p.locator('#edForm').getByLabel('Команда 1', { exact: true }).fill('Я'.repeat(40));
    await p.locator('#edForm').getByLabel('Колір команди 1', { exact: true }).fill('#34c980');
    assert.deepEqual(await p.evaluate(() => Editor.pkg.teams), [{ name: 'Я'.repeat(40), color: '#34c980' }]);
    await p.getByRole('button', { name: 'Видалити команду 1', exact: true }).click();
    assert.equal(await p.evaluate(() => Editor.pkg.teams), undefined, 'empty suggested roster uses the controller roster');
    await tab('library');
    await p.locator('#tab-library input[type=file]').first().setInputFiles(imported(pkg));
    await p.getByRole('button', { name: 'Імпортувати без файлів', exact: true }).click();
    const edit = p.locator('#tab-library .item', { hasText: pkg.title }).getByRole('button', { name: 'Змінити' });
    await edit.click();
    await p.locator('.modal').getByRole('button', { name: 'Скасувати', exact: true }).click();
    assert.equal(await p.evaluate(() => Editor.pkg.id), 'editor-board');
    assert.equal(await p.evaluate(() => App.tab), 'library', 'cancelled import must not navigate away');
    await edit.click();
    await p.locator('.modal').getByRole('button', { name: 'Відкрити', exact: true }).click();
    await p.waitForFunction(() => Editor.pkg.id === 'browser-e2e' && App.tab === 'editor');

    // Save an immutable snapshot while a user continues editing.
    let release, entered;
    const held = new Promise(resolve => { entered = resolve; });
    const gate = new Promise(resolve => { release = resolve; });
    const interceptor = async route => {
      if (route.request().method() === 'PUT' && route.request().url().includes('final=1')) { entered(); await gate; }
      await route.continue();
    };
    await p.route('**/api/v1/scenario?*', interceptor);
    const revBefore = await p.evaluate(() => Editor.baseRev);
    await p.locator('#edForm').getByLabel('Опис для ведучого').fill('Сценарій перевірки');
    await p.locator('#edSave').click();
    await Promise.race([held, p.waitForTimeout(10000).then(() => { throw Error('Expected final PUT'); })]);
    await p.locator('input.ed-title').fill('Гра зі збереженими новими правками');
    release(); await p.waitForFunction(rev => !Editor.saving && Editor.baseRev !== rev, revBefore);
    assert.equal(await p.evaluate(() => Editor.dirty), true);
    assert.equal(await p.evaluate(async () => BRPack.parse(await BR.download('scenario?id=browser-e2e')).title), pkg.title);
    await p.unroute('**/api/v1/scenario?*', interceptor);
    await p.locator('#edSave').click(); await p.waitForFunction(() => !Editor.saving && !Editor.dirty);
    await tab('library');
    await p.locator('#tab-library .item', { hasText: 'Гра зі збереженими новими правками' }).getByRole('button', { name: 'Грати', exact: true }).click();
    await p.waitForFunction(() => App.state.arena && App.state.arena.phase === 'idle' && App.tab === 'game');
    const session = await p.evaluate(() => App.state.arena.session);
    const hall = await context.newPage(); watch(hall, errors, 'hall'); await hall.goto(base + '/arena/scenarios/public');
    if (await hall.locator('#placeSkip').isVisible()) await hall.locator('#placeSkip').click();
    await p.locator('#dock button.primary').click(); await p.waitForFunction(() => App.state.arena.q === 0 && App.state.arena.phase === 'ready');
    assert.equal(await p.getByRole('button', { name: '+10 с', exact: true }).count(), 0, 'a ready question has no running timer to extend');
    await p.setViewportSize({ width: 360, height: 800 });
    assert.equal(await p.evaluate(() => document.documentElement.scrollWidth <= innerWidth + 1), true, 'long host notes must wrap within a phone screen');
    await p.setViewportSize({ width: 1280, height: 900 });
    await hall.getByText('Медіафайл не підготовлено на цьому пристрої', { exact: true }).waitFor();
    assert.equal((await hall.locator('body').innerText()).includes('SECRET_'), false);
    await tab('library');
    await p.locator('#tab-library input[type=file][multiple]').setInputFiles({ name: 'question.png', mimeType: 'image/png', buffer: png });
    await p.getByText('Додано файлів: 1.', { exact: false }).waitFor();
    await hall.locator('.media img').waitFor();
    await hall.evaluate(() => { window.originalMediaNode = document.querySelector('.media img'); });
    await tab('game');
    await p.getByRole('button', { name: 'Показати відповідь', exact: true }).focus();
    await p.waitForTimeout(900);
    assert.equal(await p.evaluate(() => document.activeElement?.textContent === 'Показати відповідь'), true, 'polling must retain operator keyboard focus');
    await p.keyboard.press('Space');
    await p.getByRole('dialog', { name: 'Показати відповідь у залі?' }).getByRole('button', { name: 'Показати в залі' }).click();
    await p.waitForFunction(() => App.state.arena.answerShown && !App.busy);
    assert.equal(await p.evaluate(() => App.state.arena.phase), 'ready', 'focused control activation must not trigger the global next shortcut');
    await p.getByRole('button', { name: 'Відповідь показано', exact: true }).click(); await p.waitForFunction(() => !App.state.arena.answerShown && !App.busy);
    await p.locator('#adjStep').fill('0');
    await p.getByRole('button', { name: 'Додати бали: Команда; "А"', exact: true }).click();
    assert.equal(await p.evaluate(() => App.state.teams[0].score), 0);
    await p.locator('#adjStep').fill('100');
    await p.getByRole('button', { name: 'Додати бали: Команда; "А"', exact: true }).click();
    await hall.waitForFunction(() => document.querySelector('.scores .team span')?.textContent === '100');
    assert.equal(await hall.evaluate(() => window.originalMediaNode === document.querySelector('.media img')), true, 'score polling must preserve media elements');
    await p.locator('#dock button.primary').click(); await p.waitForFunction(() => App.state.arena.phase === 'open');
    await fetch(base + '/sim/press', { method: 'POST', body: 'team=1' });
    await p.waitForFunction(() => App.state.arena.phase === 'answer');
    await p.getByRole('button', { name: '+10 с', exact: true }).waitFor();
    await p.locator('#dock button.ok').click(); await p.waitForFunction(() => App.state.arena.phase === 'resolved');
    assert.equal(await p.evaluate(() => App.state.teams[0].score), 200);
    const verdict = commands.findLast(c => c.op === 'judge');
    const duplicate = await p.evaluate(async body => BR.json('POST', 'cmd', body), verdict);
    assert.equal(duplicate.duplicate, true);
    const stale = await p.evaluate(async body => BR.json('POST', 'cmd', Object.assign({}, body, { cid: 'stale-browser', n: 1 })), verdict);
    assert.equal(stale.err, 'stale');
    assert.equal(await p.evaluate(async () => (await BR.json('GET', 'state')).teams[0].score), 200);

    // Numeric entries survive every fresh timer snapshot and cannot be
    // committed before the operator saves the edited value.
    await p.locator('#dock button.primary').click(); await p.waitForFunction(() => App.state.arena.q === 1 && App.state.arena.phase === 'ready');
    await p.locator('#dock button.primary').click(); await p.waitForFunction(() => App.state.arena.phase === 'writing');
    const number = p.getByLabel('Число команди Команда; "А"'); await number.fill('42');
    await p.waitForTimeout(1200); assert.equal(await number.inputValue(), '42');
    const beforeCommit = commands.filter(c => c.op === 'entries.commit').length;
    await p.getByRole('button', { name: 'Зафіксувати результати', exact: true }).click();
    assert.equal(commands.filter(c => c.op === 'entries.commit').length, beforeCommit);
    await number.locator('..').getByRole('button', { name: 'Зберегти', exact: true }).click();
    await p.waitForFunction(() => App.state.arena.entries[0].value === 42 && !App.busy);
    const second = p.getByLabel('Число команди =Команда Б'); await second.fill('50');
    await second.locator('..').getByRole('button', { name: 'Зберегти', exact: true }).click();
    await p.waitForFunction(() => App.state.arena.entries[1].value === 50 && !App.busy);
    await p.locator('#dock button.primary').click(); await p.waitForFunction(() => App.state.arena.phase === 'entry');
    await p.getByRole('button', { name: 'Зафіксувати результати', exact: true }).click();
    await p.waitForFunction(() => App.state.arena.phase === 'resolved');
    assert.deepEqual(await p.evaluate(() => App.state.teams.map(t => t.score)), [250, 20]);

    await p.locator('#dock button.primary').click(); await p.waitForFunction(() => App.state.arena.q === 2 && App.state.arena.phase === 'ready');
    await p.locator('#dock button.primary').click(); await p.waitForFunction(() => App.state.arena.phase === 'bidding');
    const bid = p.getByLabel('Ставка команди Команда; "А"'); await bid.fill('10'); await p.waitForTimeout(900); assert.equal(await bid.inputValue(), '10');
    await bid.locator('..').getByRole('button', { name: 'Зберегти', exact: true }).click();
    await p.waitForFunction(() => App.state.arena.entries[0].bid === 10 && !App.busy);
    await p.getByRole('button', { name: 'Закрити ставки', exact: true }).click(); await p.waitForFunction(() => App.state.arena.phase === 'answer');
    await p.locator('#dock button.ok').click(); await p.waitForFunction(() => App.state.arena.phase === 'resolved');
    await p.locator('#dock button.primary').click();
    await p.locator('.modal').getByRole('button', { name: 'Завершити', exact: true }).click();
    await p.waitForFunction(() => App.state.arena.state === 'finished');
    await hall.locator('.podium .first').waitFor();
    await p.waitForFunction(() => App.state.persist.ok);
    await tab('history'); await p.getByRole('button', { name: 'CSV (Excel)', exact: true }).waitFor();
    const full = await p.evaluate(async id => BR.download('history?file=' + id, 4 * 1024 * 1024), session);
    assert.ok(full.includes('"award"') && full.includes('"seq"'));
    const csv = await p.evaluate(text => historyCsv(text), full);
    assert.ok(csv.includes('"Команда; ""А"""')); assert.ok(csv.includes('"\'=Команда Б"'));
    assert.equal((await p.evaluate(async () => BR.json('GET', 'state'))).arena.session, session);

    // Two uploads using one browser credential cannot mix their chunks.
    const concurrency = await p.evaluate(async () => {
      const one = await BR.json('PUT', 'scenario?id=parallel&upload=attempt1&offset=0', new TextEncoder().encode('{'));
      const two = await BR.json('PUT', 'scenario?id=parallel&upload=attempt2&offset=0', new TextEncoder().encode('{'));
      await BR.json('POST', 'scenario?upload=attempt2&cancel=1');
      const owner = await BR.json('PUT', 'scenario?id=parallel&upload=attempt1&offset=1', new TextEncoder().encode(' '));
      await BR.json('POST', 'scenario?upload=attempt1&cancel=1');
      return { one, two, owner };
    });
    assert.equal(concurrency.one.ok, true); assert.equal(concurrency.two.err, 'busy'); assert.equal(concurrency.owner.ok, true);
    assert.deepEqual(errors, []);
    console.log('PASS scenario real browser: typed editor fields, cancelled import, immutable save race, chunked Unicode import, authoritative 3-format match, local media, draft retention, duplicate/stale guards, final and full history');
  } finally {
    if (browser) await browser.close(); model.stop();
  }
}
main().catch(error => { console.error(error); process.exitCode = 1; });
