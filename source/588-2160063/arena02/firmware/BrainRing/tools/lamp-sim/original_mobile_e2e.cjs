// Responsive desk, local navigation, live buzzer and exact score preview.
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
  const port = process.env.BR_OG_TEST_PORT || '18971';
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
    const game = {title:'Bible Arena', cards:[], teams:['Оріон','Аврора','Альфа','Вектор'].map((name,i)=>({name,color:['#ffc34b','#65d8cc','#b6a1ff','#ff7979'][i]})),
      cats:['Міста','Пророки','Притчі','Імена','Події','Царі','Історія','Природа','Книги','Числа'].map(name=>({name,qs:[100,200,300,400].map(pts=>({pts,q:'У якому місті народився Ісус Христос?',a:'Вифлеєм'}))}))};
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
    for (const [i,v] of [450,600,250,400].entries()){
      op.once('dialog',d=>d.accept(String(v)));
      await op.locator('[data-a=adjustBy]').nth(i).click();
      await op.waitForFunction(([i,v])=>+document.querySelectorAll('.tcard .sc')[i].innerText===v,[i,v]);
    }
    if (process.env.BR_SHOTS) await op.screenshot({path:path.join(process.env.BR_SHOTS,'desk.png')});
    await op.setViewportSize({width:412,height:855});
    await op.locator('.more').click(); await op.locator('[data-a=results]').waitFor(); await op.locator('.more').click();
    await op.locator('[data-panel-id="3"]').click(); await op.locator('.tcard').first().waitFor();
    await op.locator('[data-panel-id="1"]').click();
    assert(await op.evaluate(()=> document.documentElement.scrollWidth <= innerWidth));
    if (process.env.BR_SHOTS) await op.screenshot({path:path.join(process.env.BR_SHOTS,'field.png')});
    await op.locator('.mcell').first().click();
    await op.locator('[data-a=arm]').click();
    await post('/sim/press',{team:2});
    await op.locator('[data-a=wrong]').waitFor();
    if (process.env.BR_SHOTS) await op.screenshot({path:path.join(process.env.BR_SHOTS,'phone.png')});
    await op.locator('[data-a=reveal]').click();
    await op.locator('.forecast').waitFor();
    assert.equal(await op.locator('.forecast').innerText(),'600 +100 → 700');
    if (process.env.BR_SHOTS) await op.screenshot({path:path.join(process.env.BR_SHOTS,'scores.png')});
    await op.locator('[data-a=score]').click();
    await op.locator('.mcell.used').waitFor();
    assert.deepEqual(await scores(),[450,700,250,400]);
    assert.deepEqual(errors,[]);
    console.log('mobile pass');
  } finally {
    if (browser) await browser.close();
    sim.kill();
  }
})().catch(e => { console.error(e); process.exit(1); });
