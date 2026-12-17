'use strict';
// The lamp's real browser login, end to end: request -> code shown on both
// screens -> the phone owner allows or refuses -> claim -> HttpOnly cookie.
// Runs the firmware's own BrowserAccess.h inside the lamp simulator
// (BR_SIM_ACCESS=browser); the phone owner is the /sim/access hook.
//   node tools/lamp-sim/web_login_e2e.cjs SIM_BIN FW_DIR [SCREENSHOT_DIR]
// Covers: refusal and a new request, approval, two computers asking at once,
// waiting past the 3-minute limit, a failed save on the lamp, lamp restart
// (no new approval), revocation from the phone, a full request queue, sign-out.
const assert = require('node:assert/strict');
const { chromium } = require('playwright');
const { startSim, watch, login, approveShown, shots, sleep } = require('./web_sim.cjs');
(async () => {
  const [bin, fw, out] = process.argv.slice(2);
  const sim = await startSim(bin, fw, 'teams=3&n1=Леви&n2=Сокіл&n3=Ковчег', 'browser');
  const browser = await chromium.launch({ executablePath: process.env.BR_CHROMIUM }), errors = [], shot = shots(out);
  const open = async label => {
    const ctx = await browser.newContext({ viewport: { width: 1280, height: 800 } });
    const page = await ctx.newPage(); watch(page, errors, label);
    await page.goto(sim.base + '/arena/scenarios');
    return { ctx, page };
  };
  const status = page => page.locator('.access-status');
  const request = async page => { await page.locator('#accessRequest').click({ timeout: 10000 }); return (await page.locator('.access-code').textContent({ timeout: 5000 })).trim(); };
  try {
    // ---- 1. A fresh computer: no 4-digit field, only «Запросити доступ».
    const a = await open('A');
    await a.page.locator('#accessRequest').waitFor({ timeout: 10000 });
    assert.equal(await a.page.locator('#code input').count(), 0, 'no legacy code field on a current lamp');
    await shot(a.page, 'login-01-request');
    const first = await request(a.page);
    assert.match(first, /^\d{4}$/, 'a 4-digit comparison code');
    await status(a.page).filter({ hasText: 'Чекаємо на підтвердження' }).waitFor();
    await shot(a.page, 'login-02-waiting');

    // ---- 2. The phone owner refuses: the computer says so and can ask again.
    assert.equal((await sim.access('deny')).res, 'denied');
    await status(a.page).filter({ hasText: 'Доступ відхилено на телефоні.' }).waitFor({ timeout: 5000 });
    await a.page.locator('#accessRequest').waitFor();
    await shot(a.page, 'login-03-denied');

    // ---- 3. A new request, the lamp fails to save the approval, the owner retries.
    const second = await request(a.page);
    const before = await sim.pending();
    const req = before.pending.find(p => String(p.code) === second && p.state === 'waiting');
    assert.ok(req, 'the new request is waiting on the lamp');
    assert.equal((await sim.access('approve', `id=${req.id}&fail=1`)).res, 'storage');
    await sleep(2000);
    assert.equal(await a.page.locator('.access-code').textContent(), second, 'still waiting after a failed save');
    assert.equal((await sim.access('approve', `id=${req.id}`)).res, 'ok');
    await a.page.locator('.game-card').first().waitFor({ timeout: 8000 });
    const quickLinks = a.page.getByRole('navigation', { name: 'Перевірка перед грою' });
    assert.equal(await quickLinks.isVisible(), false, 'desktop keeps original layout');
    await a.page.setViewportSize({ width: 360, height: 800 });
    await quickLinks.waitFor({ state: 'visible' });
    assert.equal(await a.page.evaluate(() => document.documentElement.scrollWidth <= innerWidth), true, 'mobile home has no horizontal overflow');
    await shot(a.page, 'login-05-mobile-setup');
    assert.equal(await quickLinks.evaluate(el => {
      const [a,b]=el.querySelectorAll('button'), first=a.getBoundingClientRect(), second=b.getBoundingClientRect();
      return first.height>=44 && second.height>=44 && first.top===second.top && first.right<=second.left;
    }), true, 'two framed mobile setup items in one row');
    assert.equal(await a.page.evaluate(() => {
      setConn(false);
      const conn=document.getElementById('conn'), label=conn.querySelector('.label');
      const result=label.textContent.includes('Немає') && getComputedStyle(label).display!=='none' && document.documentElement.scrollWidth<=innerWidth;
      setConn(true);return result;
    }), true, 'text explains offline status without mobile overflow');
    const decline = a.page.evaluate(() => ask('Замінити гру?', 'Поточну гру буде закрито.', 'Замінити', { danger: true }));
    const dangerCancel=a.page.getByRole('dialog',{name:'Замінити гру?'}).getByRole('button',{name:'Скасувати'});
    await dangerCancel.waitFor();
    assert.equal(await dangerCancel.evaluate(el=>document.activeElement===el),true,'destructive confirmation initially focuses cancellation');
    await a.page.keyboard.press('Enter');
    assert.equal(await decline,false,'second Enter cannot accidentally confirm a destructive action');

    for (const [name, target] of [['Перевірка кнопок', 'home-button-check'], ['Екран залу та звук', 'home-hall-check']]) {
      const jump = quickLinks.getByRole('button', { name, exact: true });
      await jump.focus();
      await jump.press('Enter');
      assert.equal(await a.page.evaluate(() => document.activeElement.id), target, 'shortcut focuses the existing panel without starting a check');
    }
    assert.equal(await a.page.evaluate(() => location.hash), '#game', 'setup shortcuts preserve the active tab');
    await a.page.setViewportSize({ width: 1280, height: 800 });
    const cookies = await a.ctx.cookies();
    const cookie = cookies.find(c => c.name === 'br_web_http');
    assert.ok(cookie && cookie.httpOnly && cookie.sameSite === 'Strict', 'the lamp sets an HttpOnly, SameSite=Strict cookie');
    assert.equal(await a.page.evaluate(() => document.cookie.includes('br_web_http')), false, 'page scripts cannot read the credential');
    assert.equal(await a.page.evaluate(() => sessionStorage.getItem('br.access.proof')), null, 'the pending secret is gone after sign-in');

    // ---- 4. Two computers ask at the same time: different codes, each decided on its own.
    const b = await open('B'), c = await open('C');
    const [codeB, codeC] = await Promise.all([request(b.page), request(c.page)]);
    assert.notEqual(codeB, codeC, 'simultaneous requests get different codes');
    const both = await sim.pending();
    const idOf = code => both.pending.find(p => String(p.code) === code && p.state === 'waiting').id;
    assert.equal((await sim.access('approve', 'id=' + idOf(codeC))).res, 'ok');
    assert.equal((await sim.access('deny', 'id=' + idOf(codeB))).res, 'denied');
    await c.page.locator('.game-card').first().waitFor({ timeout: 8000 });
    await status(b.page).filter({ hasText: 'Доступ відхилено на телефоні.' }).waitFor({ timeout: 5000 });

    // ---- 5. Nobody answers for more than 3 minutes: the request expires.
    const codeB2 = await request(b.page);
    assert.match(codeB2, /^\d{4}$/);
    await sim.access('age', 'ms=181000');
    await status(b.page).filter({ hasText: 'Запит більше не діє' }).waitFor({ timeout: 6000 });
    await b.page.locator('#accessRequest').waitFor();
    await shot(b.page, 'login-04-expired');
    // A late "allow" for the expired request changes nothing.
    assert.equal((await sim.access('approve', 'id=' + idOf(codeB))).res, 'expired');

    // ---- 6. Lamp restart: approved computers continue without a new approval.
    await sim.post('/sim/reboot', '');
    await sleep(2500);
    assert.equal(await a.page.locator('#pairing:not(.hidden)').count(), 0, 'A is not sent back to the login screen');
    await a.page.reload();
    await a.page.locator('.game-card').first().waitFor({ timeout: 8000 });
    assert.equal(await a.page.locator('#accessRequest').count(), 0);
    // Start a game from A: real commands work after the restart.
    await a.page.locator('.game-card.quick button.primary').click();
    await a.page.locator('#dock button.primary').waitFor({ timeout: 8000 });
    await c.page.locator('#dock button.primary').waitFor({ timeout: 8000 });
    // A request that was waiting when the lamp restarted is gone: the computer asks again.
    await b.page.locator('#accessRequest').click();
    await b.page.locator('.access-code').waitFor();
    await sim.post('/sim/reboot', '');
    await status(b.page).filter({ hasText: 'Запит більше не діє' }).waitFor({ timeout: 6000 });
    await b.page.locator('#accessRequest').waitFor();

    // ---- 7. The phone owner revokes C: C goes back to the login screen by itself.
    const listed = await sim.pending();
    assert.equal(listed.trusted.length, 2, 'A and C are trusted');
    const cId = idOf(codeC);
    assert.ok(listed.trusted.includes(cId));
    assert.equal((await sim.access('revoke', 'id=' + cId)).res, 'ok');
    await c.page.locator('#accessRequest').waitFor({ timeout: 8000 });
    assert.equal(await c.page.locator('#dock').count(), 0, 'revoked host must not retain a visible game dock');
    assert.ok(await c.page.evaluate(() => !App.keys.primary && !App.lastOk), 'no live keyboard binding after revocation');
    assert.ok(await c.page.evaluate(() => App.state === null && !Object.keys(App.questionCache).length && !App.questionPending.size), 'clear game and private answers on revocation');
    assert.equal(await a.page.locator('#pairing:not(.hidden)').count(), 0, 'revoking C leaves A signed in');

    // ---- 8. Too many waiting requests: the fifth gets a clear message, not a silent failure.
    const proofs = [1, 2, 3, 4].map(n => String(n).repeat(32));
    for (const proof of proofs) {
      const r = await fetch(sim.base + '/arena/api/v2/pair', { method: 'POST', headers: { 'X-BrainRing': '1' }, body: 'mode=request&proof=' + proof });
      assert.equal(r.status, 200);
    }
    await b.page.locator('#accessRequest').click();
    await status(b.page).filter({ hasText: 'Забагато запитів' }).waitFor({ timeout: 5000 });
    await shot(b.page, 'login-05-full');
    for (let i = 0; i < 4; i++) await sim.access('deny');

    // ---- 9. Sign out on A: the next visit asks for permission again.
    await a.page.evaluate(() => showTab('settings'));
    await a.page.getByRole('button', { name: 'Вийти з пульта' }).click();
    await a.page.locator('.modal button.primary').click();
    await a.page.locator('#accessRequest').waitFor({ timeout: 8000 });
    assert.equal((await a.ctx.cookies()).some(x => x.name === 'br_web_http' && x.value), false, 'the cookie is cleared');

    // ---- 10. The same flow through the helper every other test uses.
    const d = await browser.newContext({ viewport: { width: 1280, height: 800 } });
    const dp = await d.newPage(); watch(dp, errors, 'D');
    await login(dp, sim, '#tabs');
    void approveShown;

    assert.deepEqual(errors, []);
    console.log('PASS web_login_e2e: refuse, retry, failed save, approve, two at once, expiry, lamp restart, revoke, full queue, sign-out');
  } catch (e) {
    console.error('FAIL web_login_e2e:', e && e.stack || e, '\n--- page errors:', errors, '\n--- sim log:', sim.log().slice(-2000));
    process.exitCode = 1;
  } finally {
    await browser.close(); sim.stop();
  }
})();
