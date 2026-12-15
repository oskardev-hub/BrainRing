// A second paired device that never had the game file takes over a running game
// from the text copy kept on the lamp. Photos/videos are not part of the copy and
// an unpaired audience screen can never read it.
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
  const temp = fs.mkdtempSync(path.join(os.tmpdir(), 'og-takeover-'));
  const port = process.env.BR_OG_TEST_PORT || '18783';
  const base = 'http://127.0.0.1:' + port;
  const sim = spawn(bin, [port, fw + '/web/operator', fw + '/web/arena', temp, fw + '/web/original']);
  let browser;
  try {
    const [line] = await once(sim.stdout, 'data');
    const [, code] = /code (\d+)/.exec(String(line));
    browser = await chromium.launch({executablePath: process.env.BR_CHROMIUM || undefined});
    const errors = [];
    const device = async name => {
      const ctx = await browser.newContext({viewport: {width: 1440, height: 900}});
      const page = await ctx.newPage(); page.setDefaultTimeout(8000);
      page.on('pageerror', e => errors.push(name + ': ' + e.message));
      return {ctx, page, name,
        post: (route, form) => ctx.request.post(base + route, {form, headers: {'X-BrainRing': '1'}}),
        get: async route => ctx.request.get(base + route)};
    };
    const A = await device('A'), B = await device('B'), C = await device('C');
    const game = {
      title: 'Резервна гра', cards: [], teams: [{name: 'Перша', color: '#e4d04f'}, {name: 'Друга', color: '#05a4ce'}],
      cats: [{name: 'Тест', qs: [{pts: 200, q: 'Перше питання', a: 'Таємна перша відповідь'}, {pts: 150, q: 'Друге питання', a: 'Таємна друга відповідь'}]}],
    };
    assert((await A.post('/arena/api/v2/pair', {code})).ok());
    await A.page.goto(base + '/arena/og');
    await A.page.locator('#hjson').setInputFiles({name: 'game.json', mimeType: 'application/json', buffer: Buffer.from(JSON.stringify(game))});
    await A.page.locator('[data-h=play]').click();
    await A.page.locator('[data-w=next]').click();
    await A.page.locator('.wbtns').waitFor();
    await A.post('/sim/press', {team: 1});
    await A.page.locator('.wbtn.ok').waitFor();
    await A.page.locator('[data-w=next]').click();
    const hallA = await A.ctx.newPage(); hallA.setDefaultTimeout(8000);
    await hallA.goto(base + '/arena/og/hall');
    await A.page.locator('.wstat.ok').waitFor();
    await A.page.locator('[data-w=next]').click();
    await A.page.locator('[data-w=start]').click();
    await A.page.locator('[data-a=screen][data-s=board]').click();
    await A.page.locator('.mcell').first().click();

    // The first device hands the lamp its copy by itself.
    const state = async dev => (await (await dev.get('/arena/og/api/state')).json()).state;
    for (let i = 0; i < 40 && (await state(A)).copy !== 2; i++) await A.page.waitForTimeout(250);
    let s = await state(A);
    assert.equal(s.copy, 2, 'copy stored on lamp');
    assert.match(s.copyId, /^g[a-z0-9]+$/);
    const copy = await (await A.get('/arena/og/api/game')).json();
    assert.equal(copy.res, 'ok'); assert.equal(copy.copy.title, 'Резервна гра');
    assert.equal(copy.id, s.copyId);

    // The audience can read neither the copy nor the answers.
    const anon = await fetch(base + '/arena/og/api/game');
    assert.equal(anon.status, 401);
    const pub = await (await fetch(base + '/arena/og/api/public')).text();
    assert(!pub.includes('Таємна') && !pub.includes('Перше питання') && !pub.includes('"copy'), 'public state does not carry the copy');

    // Device B: paired, but has never seen the game file.
    assert((await B.post('/arena/api/v2/pair', {code})).ok());
    await B.page.goto(base + '/arena/og');
    await B.page.locator('.partial').waitFor();
    await B.page.locator('#c1 .mcell').first().waitFor();
    assert.match(await B.page.locator('.top .t').innerText(), /Резервна гра/);
    // B can run the game: it sees the open question and its answer.
    await B.page.getByText('Перше питання').first().waitFor();
    // ...and so does the hall in the same browser (it takes the text from the lamp, too).
    const hallB = await B.ctx.newPage(); hallB.setDefaultTimeout(8000);
    await hallB.goto(base + '/arena/og/hall');
    await hallB.locator('#L-question.on, #L-board.on').first().waitFor();

    // An unpaired screen shows no game and no answers.
    await C.page.goto(base + '/arena/og/hall');
    await C.page.getByText('Гри немає в цьому браузері').waitFor();
    assert(!(await C.page.content()).includes('Таємна'));

    // The copy survives a lamp restart and is dropped when the game ends.
    assert((await C.post('/sim/reboot', {})).ok());
    assert((await A.post('/arena/api/v2/pair', {code})).ok()); // the simulator forgets paired devices on reboot
    s = await state(A);
    assert.equal(s.copy, 2, 'copy survives reboot');
    assert.equal((await A.get('/arena/og/api/game')).status(), 200);
    assert((await A.post('/arena/og/api/cmd', {op: 'exit'})).ok());
    assert.equal((await A.get('/arena/og/api/game')).status(), 409);
    assert.deepEqual(errors, [], 'no page errors');
    console.log('PASS Original takeover from the lamp copy');
  } finally {
    if (browser) await browser.close();
    sim.kill();
  }
})().catch(e => { console.error(e); process.exit(1); });
