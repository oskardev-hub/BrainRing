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
    const game = JSON.parse(fs.readFileSync(path.join(__dirname,"r6_demo.json")));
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


    const click=sel=>A.page.locator(sel).first().click();
    await click('[data-a=cell][data-c="0"][data-i="0"]');
    await click('[data-a=arm]');
    await sim_('/sim/press',{team:1});
    await click('#c2 [data-a=pastor]');
    await A.page.waitForTimeout(500);
    let st=await A.state();
    assert(st.left>15000 && st.doc.cards.pastor.includes(1));
    await click('[data-a=close]');
    await click('[data-a=wrong]');
    await A.page.waitForTimeout(500);
    await click('[data-a=hold]');
    await A.page.locator('[data-a=resume]').waitFor();
    await sim_('/sim/press',{team:4});
    await A.page.waitForTimeout(800);
    assert.equal((await A.state()).tested,8);
    if(shots) await A.page.screenshot({path:path.join(shots,'pause.png')});
    await click('[data-a=resume]');
    await A.page.locator('[data-a=hold]').waitFor();
    await click('[data-a=back]');
    await click('[data-a=cell][data-c="1"][data-i="0"]');
    await click('[data-a=arm]');
    await sim_('/sim/press',{team:2});
    st=await A.state();
    assert(st.written && st.phase===2 && !st.team);
    assert.deepEqual(errors,[]);
    console.log("PASS R6 live demo: mentor, hold, diagnostics, written round");
  } finally { if(browser)await browser.close();sim.kill(); }
})().catch(e=>{console.error(e);process.exitCode=1;});
