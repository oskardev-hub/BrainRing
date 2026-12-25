'use strict';
// Browser test: Misha's original Bible Arena (game.json + pictures in a ZIP)
// is imported on the laptop, then played with the show scenes on the hall
// screen: team presentation, dice, board, a card, answer, final reveal, prizes.
// Usage: node web_bible_e2e.cjs <lamp-sim binary> <firmware/BrainRing> [screenshot dir]
const assert = require('node:assert/strict');
const fs = require('node:fs'), path = require('node:path'), zlib = require('node:zlib');
const { chromium } = require('playwright');
const { startSim, watch, login, shots, sleep } = require('./web_sim.cjs');
const [bin, fw, shotDir] = process.argv.slice(2);
if (!bin || !fw) { console.error('usage: web_bible_e2e.cjs <lamp-sim> <firmware/BrainRing> [shots]'); process.exit(2); }
const repo = (() => { let d = path.resolve(fw); while (!fs.existsSync(path.join(d, 'docs/arena'))) { const up = path.dirname(d); if (up === d) throw Error('docs/arena not found'); d = up; } return d; })();
const BRZip = require(path.resolve(fw, 'web/arena/zip.js'));

// A small solid-colour PNG, so the scenes have real pictures to show.
function png(w, h, rgb) {
  const crcT = Array.from({ length: 256 }, (_, n) => { let c = n; for (let k = 0; k < 8; k++) c = c & 1 ? 0xedb88320 ^ (c >>> 1) : c >>> 1; return c >>> 0; });
  const crc = b => { let c = -1; for (const x of b) c = crcT[(c ^ x) & 255] ^ (c >>> 8); return (c ^ -1) >>> 0; };
  const chunk = (type, data) => { const len = Buffer.alloc(4); len.writeUInt32BE(data.length); const td = Buffer.concat([Buffer.from(type), data]); const c = Buffer.alloc(4); c.writeUInt32BE(crc(td)); return Buffer.concat([len, td, c]); };
  const ihdr = Buffer.alloc(13); ihdr.writeUInt32BE(w, 0); ihdr.writeUInt32BE(h, 4); ihdr[8] = 8; ihdr[9] = 2;
  const row = Buffer.concat([Buffer.from([0]), Buffer.alloc(w * 3).map((_, i) => rgb[i % 3])]);
  return Buffer.concat([Buffer.from([137, 80, 78, 71, 13, 10, 26, 10]), chunk('IHDR', ihdr), chunk('IDAT', zlib.deflateSync(Buffer.concat(Array(h).fill(row)))), chunk('IEND', Buffer.alloc(0))]);
}
async function originalZip() {
  const game = fs.readFileSync(path.join(repo, 'docs/arena/examples/bible-arena.original.json'));
  const pics = [...new Set(game.toString().match(/[\w-]+\.(?:png|jpg)/g))];
  const files = [{ name: 'BibleArena/game.json', data: game }];
  pics.forEach((p, i) => files.push({ name: 'BibleArena/' + p, data: png(160, 120, [40 + i * 30 % 200, 90, 200 - i * 20 % 150]) }));
  return { buffer: Buffer.from(await (await BRZip.write(files)).arrayBuffer()), pictures: pics.length };
}

const errors = [];
(async () => {
  const sim = await startSim(bin, fw, 'teams=4');
  const browser = await chromium.launch({ executablePath: process.env.BR_CHROMIUM });
  try {
    const ctx = await browser.newContext({ viewport: { width: 1440, height: 900 } });
    const pult = await ctx.newPage(); watch(pult, errors, 'pult');
    const shot = shots(shotDir);
    await login(pult, sim);
    const zip = await originalZip();
    await pult.locator('.game-card.add input[type=file]').setInputFiles({ name: 'BibleArena.zip', mimeType: 'application/zip', buffer: zip.buffer });
    // This fixture lists five clips but only ships photos. Never silently
    // resolve those clips to similarly named files from a different event.
    const missing = pult.getByRole('dialog', {name:'У ZIP бракує відео'});
    await missing.getByRole('button', {name:'Продовжити без відео'}).click();
    const card = pult.locator('.game-card', { hasText: 'Bible Arena' }).first();
    await card.waitFor({ timeout: 15000 });
    await shot(pult, '01_imported');

    const hall = await ctx.newPage(); watch(hall, errors, 'hall');
    await hall.setViewportSize({ width: +(process.env.HALL_W || 1920), height: +(process.env.HALL_H || 1080) });
    await hall.goto(sim.base + '/arena/scenarios/public');
    const skip = hall.locator('#place button', { hasText: 'Залишити у вікні' });
    if (await skip.isVisible().catch(() => false)) await skip.click();

    await card.locator('button.primary').click();
    const panel = pult.locator('.hall-panel');
    await panel.waitFor({ timeout: 10000 });
    await hall.locator('.splash-title', { hasText: 'Bible Arena' }).waitFor({ timeout: 8000 });
    await shot(hall, '02_hall_splash');

    await panel.locator('select').first().selectOption({ index: 0 });
    await panel.getByRole('button', { name: 'Представити' }).click();
    await hall.locator('.team-scene').waitFor({ timeout: 8000 });
    assert.ok(await hall.locator('.team-scene img').count() > 0, 'team photo from the ZIP is shown');
    await shot(hall, '03_hall_team');

    await panel.getByRole('button', { name: /Кубики/ }).click();
    await hall.locator('.dice-scene .dice > *').first().waitFor({ timeout: 8000 });
    assert.equal(await hall.locator('.dice-scene .dice > *').count(), 2);
    await shot(hall, '04_hall_dice');

    await pult.locator('#dock button.primary').click();
    await pult.locator('.arena-board .cell').first().waitFor({ timeout: 8000 });
    await hall.locator('.team-scene, .dice-scene').first().waitFor({ state: 'detached', timeout: 8000 });
    await hall.locator('.board .cell').first().waitFor({ timeout: 8000 });
    await shot(hall, '05_hall_board');
    await pult.locator('.arena-board .cell').first().click();
    await pult.locator('details.host-answer summary').waitFor();
    await hall.locator('.q-wrap').waitFor();
    await shot(pult, '05_pult_selected');
    await pult.locator('details.host-answer summary').click();
    assert.equal(await hall.locator('.answer').count(), 0, 'host disclosure is private');
    const current = () => hall.evaluate(() => BR.json('GET', 'public'));
    assert.equal((await current()).question.answer, undefined);
    const reveal = pult.getByRole('button', { name: 'Показати відповідь', exact: true });
    await reveal.click();
    const warning = pult.getByRole('dialog', { name: 'Показати відповідь у залі?' });
    await warning.waitFor({ timeout: 3000 });
    await pult.keyboard.press('Enter');
    assert.equal((await current()).question.answer, undefined, 'Enter cancels an early reveal by default');
    await reveal.click();
    await warning.getByRole('button', { name: 'Показати в залі' }).click();
    await hall.locator('.answer').waitFor({ timeout: 3000 });
    await pult.getByRole('button', { name: 'Відповідь показано', exact: true }).click();
    await hall.locator('.answer').waitFor({ state: 'detached', timeout: 3000 });

    // An answer shown to the hall ends the question. Replay the cell for the rest.
    const cell = pult.getByRole('button', { name: /^Пророки · 100/ });
    await pult.locator('#dock button', { hasText: 'Назад на поле' }).click(); await cell.click();
    await pult.getByRole('dialog').getByRole('button', { name: 'Зіграти повторно' }).click(); await pult.waitForFunction(() => App.state.arena.phase === 'ready');

    // A card with clues: nobody answered, so the dock offers the next clue and
    // the board instead of the same buttons alone; one press goes back.
    const at = phase => pult.waitForFunction(x => App.state.arena.phase === x && !App.busy, phase);
    const dock = name => pult.locator('#dock button', { hasText: name });
    assert.equal(await pult.getByRole('button', { name: 'Назад на поле' }).count(), 1, 'one way back, in the dock');
    await dock('Назад на поле').click();
    if (await pult.getByRole('dialog').count()) await pult.getByRole('dialog').getByRole('button', { name: 'На поле' }).click();
    await at('idle');
    await pult.getByRole('button', { name: /^Хто я\? · \? · питання 1/ }).click(); await at('ready');
    await dock('Відкрити кнопки').click(); await at('open');
    await dock('Ніхто не відповів').click(); await at('ready');
    await pult.locator('#dock button.primary', { hasText: 'Наступна підказка' }).waitFor({ timeout: 3000 });
    assert.equal(await dock('Відкрити кнопки ще раз').count(), 1);
    await dock('Назад на поле').click(); await at('idle');
    assert.equal(await pult.getByRole('dialog').count(), 0, 'nothing to confirm after nobody answered');
    await pult.getByRole('button', { name: /^Притчі · 100/ }).click(); await at('ready');

    const cards = pult.locator('div.panel', { has: pult.locator('h2', { hasText: 'Карти' }) });
    await cards.locator('select').first().selectOption({ index: 1 });
    const shield = cards.locator('.card-item', { hasText: 'Щит' });
    await shield.getByRole('button', { name: 'Видати' }).click();
    await shield.getByRole('button', { name: 'Зіграти' }).waitFor({ timeout: 5000 });
    await shield.getByRole('button', { name: 'Зіграти' }).click();
    await sleep(600);

    await pult.locator('#dock button.primary', { hasText: 'Відкрити кнопки' }).click();
    await pult.locator('#dock button.primary', { hasText: 'Відкрити кнопки' }).waitFor({ state: 'detached', timeout: 5000 });
    await sim.post('/sim/press', 'team=2'); // blocked by the shield: ignored
    await sim.post('/sim/press', 'team=1');
    await pult.locator('#dock button.ok').waitFor({ timeout: 8000 });
    await shot(hall, '06_hall_answer');
    await pult.locator('#dock button.ok').click();
    await sleep(800);

    await pult.getByRole('button', { name: 'Завершити гру' }).first().click();
    await pult.getByRole('dialog',{name:'Завершити гру?'}).getByRole('button',{name:/^Завершити( гру)?$/}).click();
    await panel.getByRole('button', { name: /Оголосити наступну команду/ }).click();
    await hall.locator('.final-row:not(.hidden)').first().waitFor({ timeout: 8000 });
    for (let i = 0; i < 3; i++) { await panel.getByRole('button', { name: /Оголосити наступну команду/ }).click(); await sleep(500); }
    await hall.locator('.final-row.first').waitFor({ timeout: 8000 });
    assert.equal(await hall.locator('.final-row:not(.hidden)').count(), 4, 'all four places revealed');
    assert.match(await hall.locator('.final-row.first').innerText(), /Команда 1/, 'team 1 answered and won');
    assert.equal(await panel.getByRole('button', { name: 'Оголосити наступну команду' }).count(), 0, 'no out-of-range reveal action');
    await shot(hall, '07_hall_final');

    await panel.getByRole('button', { name: /Призи/ }).click();
    await hall.locator('.prizes .prize').first().waitFor({ timeout: 8000 });
    await shot(hall, '08_hall_prizes');
    assert.deepEqual(errors, []);
    console.log(`PASS web Bible Arena: original ZIP with ${zip.pictures} pictures imported, team, dice, card, answer, final reveal, prizes`);
  } catch (e) { if (shotDir) for (const pg of browser.contexts()[0]?.pages() || []) await pg.screenshot({ path: path.join(shotDir, 'fail-' + pg.url().split('/').pop() + '.png') }).catch(() => {}); throw e; } finally { await browser.close(); sim.stop(); }
})().catch(e => { console.error(e); if (errors.length) console.error(errors.join('\n')); process.exit(1); });
