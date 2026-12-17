'use strict';
// A phone approval must work in the same tab even when temporary storage
// is full. Credentials never leave the disposable simulator/browser pair.
// node scripts/journey/approval_storage.cjs SIM_BIN FW_DIR
const assert = require('node:assert/strict');
const path = require('node:path');
const { chromium } = require('playwright');
const [bin, fw] = process.argv.slice(2);
const { startSim, watch, approveShown } = require(path.resolve(fw, 'tools/lamp-sim/web_sim.cjs'));

async function fillStorage(page) {
  // Cap the fixture at 8 MiB. Exercise real Chromium quota enforcement rather
  // than modifying the app's proof API or discarding its network responses.
  const full = await page.evaluate(() => {
    let size = 0, index = 0, lastError = '';
    for (let n = 256 * 1024; n >= 1; n /= 2) {
      const chunk = '1'.repeat(n);
      while (size < 8 * 1024 * 1024) {
        try {
          sessionStorage.setItem('qa' + index, chunk);
          size += n; index++;
        } catch (e) { lastError = e.name; break; }
      }
    }
    return lastError === 'QuotaExceededError' && size < 8 * 1024 * 1024;
  });
  assert.ok(full, 'fixture must have filled the temporary tab storage');
}
async function run(browser, mode) {
  const sim = await startSim(bin, fw, null, 'browser');
  const context = await browser.newContext();
  try {
    const page = await context.newPage(), errors = [];
    page.setDefaultTimeout(9000);
    watch(page, errors, mode);
    if (mode === 'unavailable') {
      // Model a browser that disallows the tab storage API while still
      // allowing same-site cookies. No change to auth endpoints or cookies.
      await page.addInitScript(() => Object.defineProperty(window, 'sessionStorage', {
        get() { throw new DOMException('Storage unavailable', 'SecurityError'); }
      }));
    }
    await page.goto(sim.base + '/arena/scenarios');
    const request = page.locator('#accessRequest');
    await request.waitFor();
    if (mode === 'full') await fillStorage(page);
    await request.click();
    await page.locator('.access-code').waitFor();
    if (mode === 'normal') {
      // A working storage implementation should retain its existing reload behavior.
      await page.reload();
      await page.locator('.access-code').waitFor();
    } else if (mode === 'unavailable') {
      // A refused attempt must not sign in or contaminate a subsequent retry.
      assert.equal((await sim.access('deny')).res, 'denied');
      await page.locator('.access-status').filter({ hasText: 'Доступ відхилено' }).waitFor();
      assert.equal(await page.locator('.game-card:visible').count(), 0);
      await request.click();
    }
    await approveShown(page, sim);
    await page.locator('.game-card:visible,#accessRequest:visible').first().waitFor();
    assert.ok(await page.locator('.game-card').first().isVisible(), mode + ': approved tab returned to login');
    assert.ok(await page.evaluate(() => !Access.proof()), mode + ': pending request was not cleared');
    await page.reload();
    await page.locator('.game-card').first().waitFor();
    assert.deepEqual(errors, []);
    console.log('PASS browser approval: ' + mode);
  } finally { await context.close(); sim.stop(); }
}
(async () => {
  const browser = await chromium.launch({ executablePath: process.env.BR_CHROMIUM });
  try { for (const mode of ['normal', 'full', 'unavailable']) await run(browser, mode); }
  finally { await browser.close(); }
})().catch(error => { console.error(error.message); process.exitCode = 1; });
