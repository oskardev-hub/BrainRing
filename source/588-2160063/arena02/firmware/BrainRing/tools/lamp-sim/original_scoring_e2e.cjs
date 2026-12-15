// Operator score tools of the Original console: arbitrary correction, undo of the
// last award, and the results protocol (table + CSV).
const assert = require('node:assert/strict');
const fs = require('node:fs');
const os = require('node:os');
const path = require('node:path');
const {spawn} = require('node:child_process');
const {once} = require('node:events');
let chromium;
try { ({chromium} = require('playwright-core')); } catch { ({chromium} = require('playwright')); }

(async () => {
  const [bin, fw] = process.argv.slice(2).map(p => path.resolve(p));
  const temp = fs.mkdtempSync(path.join(os.tmpdir(), 'og-scoring-'));
  const port = process.env.BR_OG_TEST_PORT || '18784';
  const base = 'http://127.0.0.1:' + port;
  const sim = spawn(bin, [port, fw + '/web/operator', fw + '/web/arena', temp, fw + '/web/original']);
  let browser;
  try {
    const [line] = await once(sim.stdout, 'data');
    const [, code] = /code (\d+)/.exec(String(line));
    browser = await chromium.launch({executablePath: process.env.BR_CHROMIUM || undefined});
    const ctx = await browser.newContext({viewport: {width: 1440, height: 900}, acceptDownloads: true});
    const op = await ctx.newPage(); op.setDefaultTimeout(8000);
    const errors = []; op.on('pageerror', e => errors.push(e.message));
    const post = (route, form) => ctx.request.post(base + route, {form, headers: {'X-BrainRing': '1'}});
    const scores = async () => (await (await ctx.request.get(base + '/arena/og/api/state')).json()).state.teams.map(t => t.score);
    const game = {
      title: 'Рахунок', cards: [], teams: [{name: 'Перша', color: '#e4d04f'}, {name: 'Друга', color: '#05a4ce'}],
      cats: [{name: 'Тест', qs: [{pts: 200, q: 'Перше питання', a: 'А1'}, {pts: 150, q: 'Друге питання', a: 'А2'}]}],
    };
    assert((await post('/arena/api/v2/pair', {code})).ok());
    await op.goto(base + '/arena/og');
    await op.locator('#hjson').setInputFiles({name: 'game.json', mimeType: 'application/json', buffer: Buffer.from(JSON.stringify(game))});
    await op.locator('[data-h=play]').click();
    await op.locator('[data-w=next]').click();
    await op.locator('.wbtns').waitFor();
    await post('/sim/press', {team: 1});
    await op.locator('.wbtn.ok').waitFor();
    // Button health from the lamp is visible during the button check.
    assert.match(await op.locator('.wbtn.ok em').innerText(), /✓ працює · 🔋90%/);
    assert.match(await op.locator('.wbtn:not(.ok) em').first().innerText(), /на зв’язку · 🔋90% — натисніть/);
    await post('/sim/buttons', {role: 1, link: 0});
    await op.locator('.wbtn:not(.ok) em', {hasText: 'немає зв’язку'}).waitFor();
    await post('/sim/buttons', {role: 1, link: 1});
    await op.locator('[data-w=next]').click();
    const hall = await ctx.newPage(); await hall.goto(base + '/arena/og/hall');
    await op.locator('.wstat.ok').waitFor();
    await op.locator('[data-w=next]').click();
    await op.locator('[data-w=start]').click();
    await op.locator('[data-a=screen][data-s=board]').click();

    // During the game a lost or nearly empty button is called out.
    await op.locator('.tcard .bt').first().waitFor();
    assert.match(await op.locator('.tcard .bt').first().innerText(), /🔋 90%/);
    assert.equal(await op.locator('#btnwarn').innerText(), '');
    await post('/sim/buttons', {role: 1, link: 0});
    await op.locator('#btnwarn', {hasText: 'кнопка «Друга»: немає зв’язку'}).waitFor();
    await post('/sim/buttons', {role: 1, link: 1});
    await post('/sim/buttons', {role: 0, percent: 8});
    await op.locator('#btnwarn', {hasText: 'кнопка «Перша»: заряд 8%'}).waitFor();
    await post('/sim/buttons', {role: 0, percent: 90});
    await op.waitForFunction(() => document.querySelector('#btnwarn').textContent === '');

    // Play the first question: team 2 answers, 200 points.
    await op.locator('.mcell').nth(0).click();
    await op.locator('[data-a=arm]').click();
    await post('/sim/press', {team: 2});
    await op.locator('[data-a=reveal]').click();
    await op.locator('[data-a=score]').click();
    await op.locator('#c1 .mcell.used').waitFor();
    assert.deepEqual(await scores(), [0, 200]);
    // The last award can be taken back; the cell becomes playable again.
    op.once('dialog', d => d.accept());
    await op.locator('[data-a=undo]').click();
    await op.locator('#c1 .mcell.used').waitFor({state: 'detached'});
    assert.deepEqual(await scores(), [0, 0]);
    assert.equal(await op.locator('[data-a=undo]').count(), 0, 'one undo only');

    // Replay and award again, then correct by an arbitrary amount.
    await op.locator('.mcell').nth(0).click();
    await op.locator('[data-a=arm]').click();
    await post('/sim/press', {team: 1});
    await op.locator('[data-a=reveal]').click();
    await op.locator('[data-a=score]').click();
    await op.locator('#c1 .mcell.used').waitFor();
    assert.deepEqual(await scores(), [200, 0]);
    op.once('dialog', d => d.accept('75'));
    await op.locator('[data-a=adjustBy][data-t="2"]').click();
    for (let i = 0; i < 40 && (await scores())[1] !== 75; i++) await op.waitForTimeout(100);
    op.once('dialog', d => d.accept('-25'));
    await op.locator('[data-a=adjustBy][data-t="1"]').click();
    for (let i = 0; i < 40 && (await scores())[0] !== 175; i++) await op.waitForTimeout(100);
    assert.deepEqual(await scores(), [175, 75]);
    op.once('dialog', d => d.accept('abc'));
    await op.locator('[data-a=adjustBy][data-t="1"]').click();
    await op.waitForTimeout(400);
    assert.deepEqual(await scores(), [175, 75], 'invalid amount is refused');

    // Results: standings, the played question, and what was not a question.
    await op.locator('[data-a=results]').click();
    const rows = await op.locator('.rtab tbody tr').allInnerTexts();
    assert.match(rows[0], /Перша\D+175\D+200\D+−25/, rows[0]);
    assert.match(rows[1], /Друга\D+75\D+0\D+\+75/, rows[1]);
    assert.match(await op.locator('.rlist').innerText(), /Перша \+200/);
    const [download] = await Promise.all([op.waitForEvent('download'), op.locator('[data-a=exportResults]').click()]);
    const csv = fs.readFileSync(await download.path(), 'utf8');
    assert(csv.startsWith('﻿"Місце";"Команда"'), 'CSV has BOM and header');
    assert(csv.includes('"Перша";175;200;-25'), csv);
    assert(csv.includes('"Тест";200;"Перше питання";"Перша";200'), csv);
    await op.locator('.menu.results [data-a=closeMenu]').last().click();
    op.once('dialog', d => d.accept());
    await op.locator('[data-a=undo]').click();
    await op.locator('[data-a=undo]').waitFor({state:'detached'});
    assert.deepEqual(await scores(), [200, 75]);
    assert.equal(await op.locator('#c1 .mcell.used').count(), 1);
    op.once('dialog', d => d.accept('125'));
    await op.locator('[data-a=adjustBy][data-t="2"]').click();
    await op.locator('[data-a=undo]').waitFor();
    await op.locator('[data-a=results]').click();
    assert.deepEqual(await op.locator('.rtab tbody tr td:first-child').allTextContents(), ['1', '1']);
    assert.deepEqual(errors, [], 'no page errors');
    console.log('PASS Original scoring tools: custom amount, undo, results protocol');
  } finally {
    if (browser) await browser.close();
    sim.kill();
  }
})().catch(e => { console.error(e); process.exit(1); });
