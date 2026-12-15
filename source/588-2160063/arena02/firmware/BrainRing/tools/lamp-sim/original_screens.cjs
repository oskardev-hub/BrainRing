'use strict';
// Visual check of «Покоління 12–18» at several screen sizes:
//   node original_screens.cjs SIM_BIN FW_DIR GAME.zip SCREENS_DIR
// Plays one question of the game with the console at desktop, laptop, tablet
// and phone sizes and the hall at Full HD and 720p, and fails if any page has
// horizontal overflow, a script error, or a control that is cut off.
const assert = require('node:assert/strict');
const fs = require('node:fs'), os = require('node:os'), path = require('node:path');
const {spawn} = require('node:child_process');
const {chromium} = require('playwright');

(async () => {
  const [bin, fw, zip, shots] = process.argv.slice(2).map(p => p && path.resolve(p));
  fs.mkdirSync(shots, {recursive: true});
  const cwd = fs.mkdtempSync(path.join(os.tmpdir(), 'og-screens-'));
  const port = process.env.BR_OG_TEST_PORT || 18097, base = 'http://127.0.0.1:' + port;
  const opWeb = path.join(cwd, 'operator'); fs.mkdirSync(opWeb);
  fs.copyFileSync(fw + '/web/operator/console-redirect.html', path.join(opWeb, 'console.html'));
  fs.copyFileSync(fw + '/web/operator/public-redirect.html', path.join(opWeb, 'public.html'));
  const sim = spawn(bin, [port, opWeb, fw + '/web/arena', cwd, fw + '/web/original'], {stdio: ['ignore', 'pipe', 'inherit']});
  let browser;
  const errs = [], problems = [];
  try {
    const code = await new Promise((ok, no) => { const t = setTimeout(() => no(Error('Simulator did not start')), 10000); sim.stdout.on('data', d => { const m = /code (\d+)/.exec(String(d)); if (m) { clearTimeout(t); ok(m[1]); } }); });
    browser = await chromium.launch(process.env.BR_CHROMIUM ? {executablePath: process.env.BR_CHROMIUM} : {});
    const ctx = await browser.newContext({viewport: {width: 1920, height: 1080}});
    const page = async () => { const p = await ctx.newPage(); p.setDefaultTimeout(20000); p.on('pageerror', e => errs.push(String(e))); p.on('dialog', d => d.accept()); return p; };
    assert((await ctx.request.post(base + '/arena/api/v2/pair', {form: {code}, headers: {'X-BrainRing': '1'}})).ok());
    const op = await page();
    await op.goto(base + '/arena/og');
    await op.locator('#hzip').setInputFiles(zip);
    await op.locator('.gcard').waitFor();
    const hall = await page();
    await hall.goto(base + '/arena/og/hall');
    await op.locator('[data-h=play]').click();
    await op.locator('[data-w=next]').click();
    await op.locator('[data-w=next]').click();
    await op.locator('[data-w=next]').click();
    await op.locator('[data-w=start]').click();
    await op.locator('[data-a=screen][data-s=board]').click();
    await hall.locator('#L-board.on').waitFor();

    // Layout checks: nothing wider than the screen, every visible button inside it.
    const audit = async (p, label) => {
      const r = await p.evaluate(() => {
        const W = document.documentElement.clientWidth, out = [];
        if (document.documentElement.scrollWidth > W + 1) out.push('horizontal scroll ' + document.documentElement.scrollWidth + '>' + W);
        for (const b of document.querySelectorAll('button, .mcell')) {
          const s = b.getBoundingClientRect();
          if (!s.width || getComputedStyle(b).visibility === 'hidden') continue;
          if (b.closest('.menu,[hidden]')) continue;
          if (s.left < -1 || s.right > W + 1) out.push('cut off: ' + (b.textContent || '').trim().slice(0, 30));
        }
        return out;
      });
      for (const x of r) problems.push(label + ': ' + x);
    };
    const sizes = [['desktop', 1920, 1080], ['laptop', 1366, 768], ['tablet', 820, 1180], ['phone', 412, 915], ['small-phone', 360, 740]];
    for (const [name, width, height] of sizes) {
      await op.setViewportSize({width, height});
      await op.waitForTimeout(500);
      await audit(op, 'board ' + name);
      await op.screenshot({path: path.join(shots, `console-board-${name}.png`)});
    }
    await op.setViewportSize({width: 1366, height: 768});
    await op.locator('#c0 [data-a=cell][data-c="0"][data-i="0"]').click().catch(async () => op.locator('[data-a=cell]').first().click());
    await hall.locator('#L-question.on').waitFor();
    for (const [name, width, height] of sizes) {
      await op.setViewportSize({width, height});
      await op.waitForTimeout(500);
      await audit(op, 'question ' + name);
      await op.screenshot({path: path.join(shots, `console-question-${name}.png`)});
    }
    for (const [name, width, height] of [['1080p', 1920, 1080], ['720p', 1280, 720], ['4x3', 1024, 768]]) {
      await hall.setViewportSize({width, height});
      await hall.waitForTimeout(700);
      await audit(hall, 'hall question ' + name);
      await hall.screenshot({path: path.join(shots, `hall-question-${name}.png`)});
    }
    await op.setViewportSize({width: 1366, height: 768});
    await op.locator('[data-a=arm]').click().catch(() => {});
    await ctx.request.post(base + '/sim/press', {form: {team: 2}, headers: {'X-BrainRing': '1'}});
    await op.waitForTimeout(800);
    await op.screenshot({path: path.join(shots, 'console-answering-laptop.png')});
    await hall.setViewportSize({width: 1920, height: 1080});
    await hall.waitForTimeout(500);
    await hall.screenshot({path: path.join(shots, 'hall-answering-1080p.png')});
    await op.locator('[data-a=reveal]').click();
    await hall.locator('#answer.on').waitFor();
    await hall.waitForTimeout(500);
    await hall.screenshot({path: path.join(shots, 'hall-answer-1080p.png')});
    await op.screenshot({path: path.join(shots, 'console-reveal-laptop.png')});
    await op.locator('[data-a=score]').first().click();
    await hall.locator('#L-board.on').waitFor();
    await op.locator('[data-a=scores]').click().catch(() => {});
    await hall.waitForTimeout(900);
    await hall.screenshot({path: path.join(shots, 'hall-scores-1080p.png')});
    await op.locator('[data-a=menu-game]').click();
    await op.waitForTimeout(300);
    await op.screenshot({path: path.join(shots, 'console-game-menu-laptop.png')});
    assert.deepEqual(errs, []);
    assert.deepEqual(problems, []);
    console.log('PASS screens: ' + fs.readdirSync(shots).length + ' screenshots, no overflow or cut-off controls');
  } finally {
    if (browser) await browser.close();
    sim.kill();
    fs.rmSync(cwd, {recursive: true, force: true});
  }
})().catch(error => { console.error(error); process.exitCode = 1; });
