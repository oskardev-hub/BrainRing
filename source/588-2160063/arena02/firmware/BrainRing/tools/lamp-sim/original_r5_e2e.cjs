// R5 consistency on the C++ lamp simulator with real Chromium consoles:
//  * opening a cell is ONE transaction (document + lamp question) - a lost
//    reply is repeated with the same operation id, the cell is used once;
//  * two consoles open different cells at the same time: exactly one wins,
//    the other shows the lamp state, the hall shows the winner;
//  * auction with a doubling card and a lost reply: 600 + 200 = 800 once;
//  * "Збережено" follows the lamp's flash, a failing flash is called out;
//  * a reboot before the flash write tells the host which action to repeat;
//  * the hall reports what it shows: connected, edition mismatch, gone.
//   node original_r5_e2e.cjs <lamp-sim> <firmware dir>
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
  const temp = fs.mkdtempSync(path.join(os.tmpdir(), 'og-r5-'));
  const port = process.env.BR_OG_TEST_PORT || '18791';
  const base = 'http://127.0.0.1:' + port;
  const sim = spawn(bin, [port, fw + '/web/operator', fw + '/web/arena', temp, fw + '/web/original']);
  let browser;
  const shots = process.env.BR_SHOTS;
  try {
    const [line] = await once(sim.stdout, 'data');
    const [, code] = /code (\d+)/.exec(String(line));
    browser = await chromium.launch({executablePath: process.env.BR_CHROMIUM || undefined});
    const errors = [];
    const device = async (name, viewport = {width: 1440, height: 900}) => {
      const ctx = await browser.newContext({viewport});
      const page = await ctx.newPage(); page.setDefaultTimeout(9000);
      page.on('pageerror', e => errors.push(name + ': ' + e.message));
      page.on('dialog', d => d.accept());
      return {ctx, page, name,
        post: (route, form) => ctx.request.post(base + route, {form, headers: {'X-BrainRing': '1'}}),
        state: async () => (await (await ctx.request.get(base + '/arena/og/api/state')).json()).state};
    };
    const A = await device('laptop'), B = await device('phone', {width: 412, height: 915});
    const sim_ = (route, form) => A.post(route, form);
    const game = {
      title: 'R5 перевірка', cards: [{n: 3, icon: '⚡', title: 'Подвійне Благословення', desc: '×2'}],
      teams: [{name: 'Аврора', color: '#2ec4b6'}, {name: 'Оріон', color: '#ffbe0b'}],
      cats: [
        {name: 'Міста', qs: [{pts: 100, q: 'Питання 1', a: 'В1'}, {pts: 200, q: 'Питання 2', a: 'В2'}, {pts: 300, q: 'Питання 3', a: 'В3'}]},
        {name: 'Аукціон', auction: true, mystery: true, qs: [{pts: 200, q: 'Аукціонне питання', a: 'ВА'}]},
      ],
    };
    assert((await A.post('/arena/api/v2/pair', {code})).ok());
    await A.page.goto(base + '/arena/og');
    await A.page.locator('#hjson').setInputFiles({name: 'game.json', mimeType: 'application/json', buffer: Buffer.from(JSON.stringify(game))});
    await A.page.locator('[data-h=play]').click();
    await A.page.locator('[data-w=next]').click();
    await A.page.locator('.wbtns').waitFor();
    await sim_('/sim/press', {team: 1});
    await A.page.locator('.wbtn.ok').waitFor();
    await A.page.locator('[data-w=next]').click();
    const hall = await A.ctx.newPage(); hall.setDefaultTimeout(9000);
    hall.on('pageerror', e => errors.push('hall: ' + e.message));
    await hall.goto(base + '/arena/og/hall');
    await A.page.locator('.wstat.ok').waitFor();
    await A.page.locator('[data-w=next]').click();
    await A.page.locator('[data-w=start]').click();
    await A.page.locator('[data-a=screen][data-s=board]').click();
    await hall.locator('#L-board.on').waitFor();

    // --- hall confirmation and the saved indicator
    await A.page.locator('#hallstatus.ok', {hasText: 'Зал ✓'}).waitFor();
    await A.page.locator('#linkstatus', {hasText: '✓ Збережено'}).waitFor();
    if (shots) await A.page.screenshot({path: path.join(shots, 'r5_desktop_board.png')});

    // --- 1. opening a cell is one transaction; the reply is lost
    await sim_('/sim/drop', {n: 1});
    await A.page.locator('#c1 [data-a=cell][data-c="0"][data-i="0"]').click();
    await hall.locator('#L-question.on').waitFor();
    let s = await A.state();
    assert.equal(s.doc.screen, 'question');
    assert.equal(s.qid, s.doc.q.id, 'lamp question and document question are the same step');
    assert.deepEqual(s.doc.used, [0], 'the cell is used exactly once');
    assert.equal(s.doc.q.c, 0); assert.equal(s.doc.q.i, 0);
    // Answer it: Аврора 100.
    await A.page.locator('[data-a=arm]').click();
    await sim_('/sim/press', {team: 1});
    await A.page.locator('[data-a=reveal]').click();
    await A.page.locator('[data-a=score]').click();
    await hall.locator('#L-board.on').waitFor();
    for (let i = 0; i < 30 && (await A.state()).teams[0].score !== 100; i++) await A.page.waitForTimeout(100);
    assert.deepEqual((await A.state()).teams.map(t => t.score), [100, 0]);

    // --- 2. a second console (phone) joins; both open different cells at once
    assert((await B.post('/arena/api/v2/pair', {code})).ok());
    await B.page.goto(base + '/arena/og');
    await B.page.locator('#c1 .mcell').first().waitFor();
    // Same lamp revision on both before the race.
    await B.page.waitForFunction(() => document.querySelector('#linkstatus')?.textContent.includes('Збережено'));
    const before = await A.state();
    await Promise.all([
      A.page.locator('#c1 [data-a=cell][data-c="0"][data-i="1"]').click(),
      B.page.locator('#c1 [data-a=cell][data-c="0"][data-i="2"]').click(),
    ]);
    await A.page.waitForTimeout(1500);
    s = await A.state();
    assert.equal(s.doc.screen, 'question');
    assert.equal(s.rev, before.rev + 1, 'exactly one of the two transactions was applied');
    assert.equal(s.qid, s.doc.q.id);
    const winner = s.doc.q.i;
    assert([1, 2].includes(winner));
    assert.equal(s.doc.used.filter(x => x === 1 || x === 2).length, 1, 'only the winning cell is used');
    assert.equal(s.doc.q.c, 0);
    // Both consoles and the hall converge on the winner.
    for (const page of [A.page, B.page]) {
      for (let i = 0; i < 30; i++) {
        const text = await page.locator('body').innerText();
        if (text.includes('Питання ' + (winner + 1))) break;
        await page.waitForTimeout(150);
      }
      assert.match(await page.locator('body').innerText(), new RegExp('Питання ' + (winner + 1)));
    }
    if (shots) await B.page.screenshot({path: path.join(shots, 'r5_phone_question.png')});
    // R6: pause the open timer from the phone, test a button and resume on desktop.
    await A.page.locator('[data-a=arm]').click();
    await B.page.waitForTimeout(450);
    await B.page.locator('[data-a=hold]').click();
    await A.page.locator('[data-a=resume]').waitFor();
    const paused=await A.state();
    assert(paused.hold && paused.phase===2);
    await sim_('/sim/press',{team:2});
    await A.page.waitForTimeout(700);
    const checked=await A.state();
    assert.equal(checked.left,paused.left);
    assert.equal(checked.tested,2);
    assert.equal(checked.team,0);
    await A.page.locator('[data-a=resume]').click();
    await B.page.locator('[data-a=hold]').waitFor();
    assert.equal((await A.state()).qid,paused.qid);
    // Close it without points from the phone.
    await B.page.locator('[data-a=back]').first().click();
    await hall.locator('#L-board.on').waitFor();

    // --- 3. auction with doubling and a lost reply: Аврора 600 + 200 = 800, once
    await sim_('/sim/score', {team: 1, score: 600}).catch(() => {});
    s = await A.state();
    if (s.teams[0].score !== 600) {
      // Fixture: the host corrects the score to 600 through the console.
      await A.page.evaluate(() => { window.prompt = () => '500'; });
      await A.page.locator('[data-a=adjustBy][data-t="1"]').click();
      for (let i = 0; i < 30 && (await A.state()).teams[0].score !== 600; i++) await A.page.waitForTimeout(100);
    }
    assert.equal((await A.state()).teams[0].score, 600);
    // Аврора plays the doubling card.
    await A.page.locator('[data-a=menu-card][data-t="1"]').first().click();
    await A.page.locator('[data-a=card][data-n="3"]').first().click();
    for (let i = 0; i < 30 && !(await A.state()).doc.fx.double.includes(1); i++) await A.page.waitForTimeout(100);
    assert.deepEqual((await A.state()).doc.fx.double, [1]);
    await A.page.locator('[data-a=close]').first().click().catch(() => {});
    // Auction: reveal the category, open the cell, stakes 200 / 100.
    await A.page.locator('#c1 [data-a=cell][data-c="1"][data-i="0"]').click();      // reveals the auction category
    await A.page.waitForTimeout(400);
    await A.page.locator('[data-a=close]').first().click().catch(() => {});
    await A.page.locator('#c1 [data-a=cell][data-c="1"][data-i="0"]').click();      // opens the stakes
    await A.page.locator('[data-bet="1"]').fill('200');
    await A.page.locator('[data-bet="2"]').fill('0');
    await A.page.locator('[data-bet="1"]').fill('610');
    await A.page.locator('[data-a=startQuestion]').click();
    await A.page.waitForTimeout(500);
    assert.equal((await A.state()).doc.screen,'stakes');
    await A.page.locator('[data-bet="1"]').fill('200');
    await A.page.waitForTimeout(500);
    await A.page.locator('[data-a=startQuestion]').click();
    await hall.locator('#L-question.on').waitFor();
    await A.page.locator('[data-a=arm]').click();
    await sim_('/sim/press', {team: 1});
    await A.page.locator('[data-a=reveal]').click();
    await A.page.locator('[data-a=res][data-t="1"][data-v="1"]').click();
    assert((await A.state()).written);
    await A.page.waitForTimeout(400);
    await sim_('/sim/drop', {n: 1});                          // the award's reply is lost
    await A.page.locator('[data-a=score]').click();
    await hall.locator('#L-board.on').waitFor();
    for (let i = 0; i < 40 && (await A.state()).teams[0].score !== 800; i++) await A.page.waitForTimeout(100);
    s = await A.state();
    assert.deepEqual(s.teams.map(t => t.score), [800, 0], 'single stake, no multiplier');
    assert.deepEqual(s.doc.fx.double, [1], 'no card on auction');
    await A.page.locator('#linkstatus', {hasText: '✓ Збережено'}).waitFor();

    // --- 4. flash: slow write, then a failing write
    await sim_('/sim/storage', {delay: 4000});
    await A.page.locator('[data-a=adjust][data-t="2"][data-v="50"]').first().click();
    await A.page.locator('#linkstatus', {hasText: 'Зберігаємо на лампі'}).waitFor();
    if (shots) await A.page.screenshot({path: path.join(shots, 'r5_desktop_saving.png')});
    await A.page.locator('#linkstatus', {hasText: '✓ Збережено'}).waitFor({timeout: 9000});
    await sim_('/sim/storage', {delay: 0, fail: 1});
    await A.page.locator('[data-a=adjust][data-t="2"][data-v="50"]').first().click();
    await A.page.locator('#linkstatus', {hasText: 'Лампа не може зберегти гру'}).waitFor();
    await sim_('/sim/storage', {delay: 0, fail: 0});
    await A.page.locator('#linkstatus', {hasText: '✓ Збережено'}).waitFor({timeout: 9000});
    assert.equal((await A.state()).teams[1].score, 100);

    // --- 5. reboot before the write reached flash: the host is told what to repeat
    await sim_('/sim/storage', {delay: 60000});
    await A.page.locator('[data-a=adjust][data-t="1"][data-v="100"]').first().click();
    for (let i = 0; i < 30 && (await A.state()).teams[0].score !== 900; i++) await A.page.waitForTimeout(100);
    await sim_('/sim/reboot', {});
    await sim_('/sim/storage', {delay: 0});
    assert((await A.post('/arena/api/v2/pair', {code})).ok());      // the simulator forgets pairings on reboot
    await A.page.locator('.lostnote', {hasText: 'поправка · Аврора +100'}).waitFor({timeout: 15000});
    assert.equal((await A.state()).teams[0].score, 800, 'the unsaved action is gone, nothing invented');
    if (shots) await A.page.screenshot({path: path.join(shots, 'r5_desktop_lost_action.png')});
    await A.page.locator('[data-a=dismissLost]').click();

    // --- 6. hall edition mismatch and a closed hall
    await hall.reload();
    await hall.locator('#L-board.on').waitFor();
    await A.page.locator('#hallstatus.ok').waitFor({timeout: 9000});
    await hall.evaluate(() => new Promise(done => {
      const open = indexedDB.open('brainring-original');
      open.onsuccess = () => {
        const db = open.result, tx = db.transaction('games', 'readwrite'), store = tx.objectStore('games');
        store.getAll().onsuccess = e => { for (const rec of e.target.result) { rec.game.cats[0].qs[0].a = 'Інша відповідь'; store.put(rec); } };
        tx.oncomplete = () => done();
      };
    }));
    await hall.reload();
    await A.page.locator('#hallstatus.warn', {hasText: 'інша редакція'}).waitFor({timeout: 9000});
    if (shots) await A.page.screenshot({path: path.join(shots, 'r5_desktop_hall_edition.png')});
    await hall.close();
    await A.page.locator('#hallstatus.off', {hasText: 'Зал не підключено'}).waitFor({timeout: 12000});

    assert.deepEqual(errors, []);
    console.log('PASS R6: atomic cell opening with lost reply, two consoles race, pause and single auction, flash indicator (slow/fail), reboot lost-action note, hall confirmation/edition/absence');
  } finally {
    if (browser) await browser.close();
    sim.kill();
    fs.rmSync(temp, {recursive: true, force: true});
  }
})().catch(error => { console.error(error); process.exitCode = 1; });
