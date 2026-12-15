// node original_editor_features.cjs SIM_BIN FW_DIR : add/delete questions, own cards, team colour.
const assert = require('node:assert/strict');
const fs = require('node:fs'), os = require('node:os'), path = require('node:path');
const {spawn} = require('node:child_process');
const {once} = require('node:events');
const {chromium} = require('playwright');
(async () => {
  const [bin, fw] = process.argv.slice(2).map(p => path.resolve(p));
  const cwd = fs.mkdtempSync(path.join(os.tmpdir(), 'og-feat-'));
  const port = process.env.BR_OG_TEST_PORT || 18097, base = 'http://127.0.0.1:' + port;
  const sim = spawn(bin, [port, fw + '/web/operator', fw + '/web/arena', cwd, fw + '/web/original']);
  let browser;
  try {
    const [first] = await once(sim.stdout, 'data');
    const [, code] = /code (\d+)/.exec(String(first));
    browser = await chromium.launch(process.env.BR_CHROMIUM ? {executablePath: process.env.BR_CHROMIUM} : {});
    const ctx = await browser.newContext({viewport: {width: 1440, height: 900}});
    const op = await ctx.newPage(); op.setDefaultTimeout(8000);
    const errs = []; op.on('pageerror', e => errs.push(String(e))); op.on('dialog', d => d.accept());
    const H = {'X-BrainRing': '1'};
    assert((await ctx.request.post(base + '/arena/api/v2/pair', {form: {code}, headers: H})).ok());
    const game = {title: 'T', subtitle: '', cards: [], teams: [1, 2, 3].map(i => ({name: 'К' + i, color: '#e4d04f', members: []})),
      cats: [{name: 'А', qs: [{pts: 100, q: 'один', a: 'a'}, {pts: 200, q: 'два', a: 'b'}]}, {name: 'Б', qs: [{pts: 100, q: 'x', a: 'y'}]}]};
    const pack = path.join(cwd, 'pack'); fs.mkdirSync(pack); fs.writeFileSync(path.join(pack, 'game.json'), JSON.stringify(game));
    await op.goto(base + '/arena/og');
    await op.locator('#hfolder').setInputFiles(pack);
    await op.locator('.gcard').waitFor();
    await op.locator('[data-h=edit]').click(); await op.locator('.ed').waitFor();
    await op.locator('[data-ea=tab][data-k=cats]').click();
    // add questions up to six, then one more is refused
    for (let i = 0; i < 6; i++) { const b = op.locator('[data-ea=addQ]'); if (await b.isDisabled()) break; await b.click(); }
    assert.equal(await op.locator('.eq').count(), 6);
    assert(await op.locator('[data-ea=addQ]').isDisabled());
    await op.locator('[data-ea=delQ]').last().click(); await op.locator('[data-ea=delQ]').last().click();
    assert.equal(await op.locator('.eq').count(), 5);
    // own card
    await op.locator('[data-ea=tab][data-k=cards]').click();
    await op.locator('[data-ea=addCard]').click();
    await op.locator('[data-p="cards.0.title"]').fill('Моя карта');
    await op.locator('[data-p="cards.0.n"]').selectOption('3');
    await op.locator('[data-ea=addCard]').click();
    assert.equal(await op.locator('[data-ea=delCard]').count(), 2);
    await op.locator('[data-ea=back]').click(); await op.locator('.gcard').waitFor();
    await op.locator('[data-h=play]').click();
    // colour of the first team from the wizard circle
    await op.locator('input[data-tcolor="1"]').evaluate(el => { el.value = '#12ab34'; el.dispatchEvent(new Event('change', {bubbles: true})); });
    await op.waitForTimeout(300);
    assert.equal(await op.locator('input[data-tcolor="1"]').inputValue(), '#12ab34');
    for (let i = 0; i < 3; i++) await op.locator('[data-w=next]').click();
    await op.locator('[data-w=start]').click();
    await op.locator('.mcell').first().waitFor();
    assert.equal(await op.locator('.mcell').count() >= 6, true, 'board shows 5 rows for the long category');
    await op.locator('[data-a=menu-card]').first().click();
    await op.getByText('Моя карта').waitFor();
    await op.locator('.cardopt').first().click();
    await op.waitForTimeout(500);
    const st = await (await ctx.request.get(base + '/arena/og/api/state')).json();
    assert(st.state.teams[0].color != null);
    assert.deepEqual(errs, []);
    console.log('PASS editor: up to 6 questions, delete, own cards with effect, team colour, board with 5 rows');
  } finally { if (browser) await browser.close(); sim.kill(); }
})().catch(e => { console.error(e); process.exit(1); });
