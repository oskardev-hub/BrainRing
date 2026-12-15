'use strict';
// One-file game package for «Покоління 12–18»:
//   node original_zip_e2e.cjs SIM_BIN FW_DIR GAME.zip [SCREENS_DIR]
// Loads the .zip on the home screen, keeps one game in the browser, saves the
// game back as .zip (media included) and reloads it elsewhere, plays one
// question with the hall open and ends the game from the operator menu.
const assert = require('node:assert/strict');
const fs = require('node:fs'), os = require('node:os'), path = require('node:path');
const {spawn} = require('node:child_process');
const {chromium} = require('playwright');

(async () => {
  const [bin, fw, zip, shots] = process.argv.slice(2).map(p => p && path.resolve(p));
  const cwd = fs.mkdtempSync(path.join(os.tmpdir(), 'og-zip-'));
  const port = process.env.BR_OG_TEST_PORT || 18099, base = 'http://127.0.0.1:' + port;
  // Firmware serves /arena as a redirect to the one game: mirror that here.
  const opWeb = path.join(cwd, 'operator'); fs.mkdirSync(opWeb);
  fs.copyFileSync(fw + '/web/operator/console-redirect.html', path.join(opWeb, 'console.html'));
  fs.copyFileSync(fw + '/web/operator/public-redirect.html', path.join(opWeb, 'public.html'));
  const sim = spawn(bin, [port, opWeb, fw + '/web/arena', cwd, fw + '/web/original'], {stdio: ['ignore', 'pipe', 'inherit']});
  let browser;
  const shot = async (page, name) => { if (shots) await page.screenshot({path: path.join(shots, name + '.png')}); };
  try {
    const code = await new Promise((ok, no) => { const t = setTimeout(() => no(Error('Simulator did not start')), 10000); sim.stdout.on('data', d => { const m = /code (\d+)/.exec(String(d)); if (m) { clearTimeout(t); ok(m[1]); } }); });
    browser = await chromium.launch(process.env.BR_CHROMIUM ? {executablePath: process.env.BR_CHROMIUM} : {});
    const ctx = await browser.newContext({viewport: {width: 1440, height: 900}, acceptDownloads: true});
    const op = await ctx.newPage(); op.setDefaultTimeout(20000);
    const errs = []; op.on('pageerror', e => errs.push(String(e)));
    op.on('dialog', d => d.accept());
    const read = async route => (await ctx.request.get(base + route)).json();
    // /arena opens the one game directly; the browser asks for access there.
    await op.goto(base + '/arena');
    await op.waitForURL(base + '/arena/og');
    await op.getByRole('button', {name: 'Запросити доступ'}).waitFor();
    await shot(op, 'og-pair');
    assert((await ctx.request.post(base + '/arena/api/v2/pair', {form: {code}, headers: {'X-BrainRing': '1'}})).ok());
    await op.locator('#retry').click();
    await op.getByText('Завантажте гру').waitFor();
    await op.waitForTimeout(900);
    await shot(op, 'og-0-empty');
    await op.locator('#hzip').setInputFiles(zip);
    await op.locator('.gcard').waitFor();
    const stats = await op.locator('.gcard .gi span').textContent();
    assert.match(stats, /10 категорій · 40 питань · 4 команди/);
    await op.waitForTimeout(900);
    await shot(op, 'og-1-home');

    // Loading the same package again does not add a second game.
    await op.locator('#hzip').setInputFiles(zip);
    await op.locator('.gcard').waitFor();
    assert.equal(await op.locator('.gcard').count(), 1);

    await op.locator('[data-h=edit]').click();
    await op.locator('.ed').waitFor();
    await op.waitForTimeout(600);
    await shot(op, 'og-2-editor');
    await op.locator('[data-ea=back]').click();
    await op.locator('.gcard').waitFor();

    // Save the game as one .zip and load it in another browser.
    const [download] = await Promise.all([op.waitForEvent('download'), op.locator('[data-h=export]').click()]);
    const saved = path.join(cwd, 'saved.zip'); await download.saveAs(saved);
    assert(fs.statSync(saved).size > fs.statSync(zip).size * 0.9, 'saved package keeps pictures and videos');
    const other = await browser.newContext(); const otherPage = await other.newPage();
    assert((await other.request.post(base + '/arena/api/v2/pair', {form: {code}, headers: {'X-BrainRing': '1'}})).ok());
    await otherPage.goto(base + '/arena/og');
    await otherPage.locator('#hzip').setInputFiles(saved);
    await otherPage.locator('.gcard').waitFor();
    assert.equal(await otherPage.locator('.gcard .gi span').textContent(), stats);
    await other.close();

    // Play: wizard, board, one question with the hall screen.
    const hall = await ctx.newPage(); hall.setDefaultTimeout(20000);
    hall.on('pageerror', e => errs.push(String(e)));
    await hall.goto(base + '/arena/og/hall');
    await op.locator('[data-h=play]').click();
    await op.locator('[data-w=next]').click();
    await op.locator('.wbtns').waitFor();
    await ctx.request.post(base + '/sim/press', {form: {team: 1}, headers: {'X-BrainRing': '1'}});
    await op.locator('[data-w=next]').click();
    await op.locator('[data-w=next]').click();
    await op.locator('[data-w=start]').click();
    await op.locator('.mcell').first().waitFor();
    await op.locator('[data-a=screen][data-s=board]').click();
    await hall.locator('#L-board.on').waitFor();
    await hall.waitForTimeout(800);
    await shot(hall, 'og-3-hall-board');
    await shot(op, 'og-4-operator-board');
    await op.locator('.mcell').nth(1).click();
    await hall.locator('#L-question.on').waitFor();
    await hall.waitForTimeout(800);
    await shot(hall, 'og-5-hall-question');
    await op.locator('[data-a=reveal]').click();
    await hall.locator('#answer.on').waitFor();
    await op.locator('[data-a=score]').click();
    await hall.locator('#L-board.on').waitFor();

    // End the game from the menu: the lamp leaves the mode.
    await op.locator('[data-a=menu-game]').click();
    await op.locator('[data-a=exitMode]').click();
    for (let i = 0; i < 40 && (await read('/arena/og/api/state')).state.active; ++i) await op.waitForTimeout(250);
    assert.equal((await read('/arena/og/api/state')).state.active, false, 'game ended on the lamp');
    if (errs.length) console.error(errs);
    assert.deepEqual(errs, []);
    console.log('PASS one-file game: hand-over from /arena, .zip load, one game kept, editor, .zip save and reload elsewhere, wizard, hall board and question, end of game');
  } finally {
    if (browser) await browser.close();
    sim.kill();
    fs.rmSync(cwd, {recursive: true, force: true});
  }
})().catch(e => { console.error(e); process.exitCode = 1; });
