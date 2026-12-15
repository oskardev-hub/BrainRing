// Hall screen end to end: Bible Arena Local (localhost helper) in front of the
// lamp simulator, the console's «Екран для залу» button with mocked screen
// layouts (Chrome's Window Management API cannot see real monitors in CI),
// permission denial and the manual fallback, then the broadcast features:
// "waiting for signal", button check, score/splash views and picture media.
//
//   node stage_e2e.cjs <lamp-sim> <web dir> <bible-arena-local> <screens dir>
//
// What this does NOT prove: that a real Chrome on a real Mac/Windows with a
// real projector puts the window on that projector. The screen list is mocked.
'use strict';
const { chromium } = require('playwright');
const { spawn } = require('child_process');
const fs = require('fs');
const os = require('os');
const path = require('path');

const [sim, webDir, helper, shots] = process.argv.slice(2);
const LAMP = 18081, LOCAL = 18742;
const LAMP_URL = `http://127.0.0.1:${LAMP}`, BASE = `http://localhost:${LOCAL}`;
fs.mkdirSync(shots, { recursive: true });
let failures = 0;
const check = (ok, what) => { console.log(`${ok ? 'PASS' : 'FAIL'} ${what}`); if (!ok) failures++; };
const sleep = ms => new Promise(r => setTimeout(r, ms));
const post = (p, body) => fetch(LAMP_URL + p, { method: 'POST', body, headers: { 'Content-Type': 'application/x-www-form-urlencoded' } });
const board = async () => (await fetch(LAMP_URL + '/sim/board')).json();
const pub = async () => (await fetch(BASE + '/arena/api/v2/public')).json();

const LAPTOP = { label: 'Built-in Retina Display', left: 0, top: 0, width: 1440, height: 900, isPrimary: true };
const DELL = { label: 'DELL U2720Q', left: 1440, top: 0, width: 2560, height: 1440 };
const EPSON = { label: 'EPSON PJ', left: 4000, top: 0, width: 1920, height: 1080 };
const TWO = [LAPTOP, Object.assign({}, EPSON, { left: 1440 })];

// Stands in for Chrome's screen list and permission; records window.open calls.
function mock({ screens, perm, blockFirst, insecure, unsupported }) {
  window.__opened = [];
  if (insecure) Object.defineProperty(window, 'isSecureContext', { get: () => false });
  const realOpen = window.open.bind(window); let block = !!blockFirst;
  window.open = (u, n, f) => { window.__opened.push({ u, n, f }); if (block) { block = false; return null; } return realOpen(u, n, f); };
  if (unsupported) { delete Window.prototype.getScreenDetails; delete window.getScreenDetails; return; }
  const list = screens.map(s => Object.assign({ availLeft: s.left, availTop: s.top + (s.isPrimary ? 25 : 0), availWidth: s.width, availHeight: s.height - (s.isPrimary ? 25 : 0), isPrimary: false }, s));
  window.getScreenDetails = async () => {
    if (perm === 'prompt-deny') throw new DOMException('Permission denied.', 'NotAllowedError');
    const d = new EventTarget(); d.screens = list; d.currentScreen = list[0]; return d;
  };
  const q = navigator.permissions.query.bind(navigator.permissions);
  navigator.permissions.query = async d => d && d.name === 'window-management' ? { state: perm === 'denied' ? 'denied' : perm === 'granted' ? 'granted' : 'prompt' } : q(d);
}

(async () => {
  const cfg = fs.mkdtempSync(path.join(os.tmpdir(), 'bal-'));
  const lamp = spawn(sim, [String(LAMP), webDir]);
  const code = await new Promise((ok, fail) => {
    lamp.stdout.on('data', d => { const m = /pairing code (\d{4})/.exec(String(d)); if (m) ok(m[1]); });
    setTimeout(() => fail(new Error('simulator did not start')), 5000);
  });
  const local = spawn(helper, ['-port', String(LOCAL), '-no-browser', '-dev-loopback-lamp', '-lamp', `127.0.0.1:${LAMP}`],
    { env: Object.assign({}, process.env, { HOME: cfg, XDG_CONFIG_HOME: cfg }) });
  process.on('exit', () => { lamp.kill(); local.kill(); });
  for (let i = 0; i < 50; i++) { try { if ((await fetch(BASE + '/local/status')).ok) break; } catch (e) {} await sleep(100); }
  await post('/sim/setup', 'teams=4&n1=Леви&n2=Сокіл&n3=Ковчег&n4=Світло&answer=30&wait=20&max=10&auto=0&attempts=1&s1=1200&s2=800&s3=1500&s4=800');
  const status = await (await fetch(BASE + '/local/status')).json();
  check(status.lamp === `127.0.0.1:${LAMP}`, 'Bible Arena Local serves on localhost and forwards to the lamp');

  const browser = await chromium.launch({ executablePath: process.env.BR_CHROMIUM });
  const errors = [];
  const watch = p => { p.on('pageerror', e => errors.push(String(e))); p.on('console', m => { if (m.type() === 'error' && !/Failed to load resource/.test(m.text())) errors.push(m.text()); }); };
  async function consoleWith(opts) {
    const ctx = await browser.newContext({ viewport: { width: 1600, height: 900 }, screen: { width: 1920, height: 1080 }, deviceScaleFactor: 1 });
    await ctx.addInitScript(mock, opts);
    const page = await ctx.newPage(); watch(page);
    ctx.on('page', watch);
    await page.goto(BASE + '/arena?all');
    await page.waitForSelector('#pairVeil.show');
    for (const [i, d] of [...code].entries()) await page.locator('#code input').nth(i).fill(d);
    await page.waitForFunction(() => !document.querySelector('#pairVeil').classList.contains('show'));
    await page.waitForFunction(() => document.querySelector('#phaseTitle').textContent.length > 0 && !/Підключення/.test(document.querySelector('#phaseTitle').textContent));
    return { ctx, page };
  }
  const opened = page => page.evaluate(() => window.__opened);
  const dialog = page => page.evaluate(() => document.querySelector('#stageVeil').classList.contains('show') ? document.querySelector('#stageTitle').textContent : '');

  // 1. Two screens, permission already granted: one click, board on the projector.
  const A = await consoleWith({ screens: TWO, perm: 'granted' });
  check(await A.page.evaluate(() => window.isSecureContext), 'console via http://localhost is a secure context (no certificate)');
  const popupP = A.ctx.waitForEvent('page');
  await A.page.click('#screen');
  const stage = await popupP; await stage.waitForLoadState();
  let o = await opened(A.page);
  check(o.length === 1 && /left=1440,top=0,width=1920,height=1080/.test(o[0].f) && /fullscreen/.test(o[0].f) && o[0].u === '/arena/public?stage=1',
    '«Екран для залу» with 2 screens opens the board at the projector bounds, full screen: ' + (o[0] && o[0].f));
  check(!(await dialog(A.page)), 'no dialog, no second tab to open by hand');
  check(/EPSON/.test(await A.page.textContent('#stageInfo')), 'console says where the board went');
  check(await stage.evaluate(() => document.body.classList.contains('stagewin')), 'projector window is in stage mode');
  // Chrome may ignore the fullscreen feature: then one clear button is shown.
  check(await stage.evaluate(() => [innerWidth, innerHeight].join('x')) === '1920x1080', 'the window got the projector size');
  // As if Chrome ignored the fullscreen feature: a window smaller than the 1920x1080 projector.
  // (Headless Chromium shrinks `screen` with the viewport, so the real projector size is pinned.)
  await stage.setViewportSize({ width: 1600, height: 900 });
  await stage.evaluate(() => { for (const [k, v] of [['width', 1920], ['height', 1080]]) Object.defineProperty(screen, k, { get: () => v }); dispatchEvent(new Event('resize')); });
  const needsClick = await stage.waitForFunction(() => getComputedStyle(document.querySelector('#gofull')).display !== 'none', null, { timeout: 3000 }).then(() => true, () => false);
  check(needsClick, 'not yet full screen: a big «На весь екран» button is shown on the projector');
  await stage.waitForTimeout(400); await stage.screenshot({ path: path.join(shots, '20_stage_fullscreen_button.png') });
  // Headless Chromium refuses full screen to popup windows ("not granted"), real Chrome
  // allows it after this click. Here: the click must request full screen of the page.
  await stage.evaluate(() => { const real = Element.prototype.requestFullscreen; window.__fs = 0;
    Element.prototype.requestFullscreen = function () { window.__fs++; return real.call(this).catch(() => {}); }; });
  await stage.click('#gofullBtn');
  check(await stage.evaluate(() => window.__fs) === 1, 'the «На весь екран» click requests full screen (headless popups cannot complete it)');
  {
    const tab = await A.ctx.newPage();
    await tab.goto(BASE + '/arena/public?stage=1');
    await tab.evaluate(() => { for (const [k, v] of [['width', 1920], ['height', 1080]]) Object.defineProperty(screen, k, { get: () => v }); dispatchEvent(new Event('resize')); });
    await tab.click('#gofullBtn');
    await tab.waitForFunction(() => !!document.fullscreenElement, null, { timeout: 3000 }).catch(() => {});
    check(await tab.evaluate(() => !!document.fullscreenElement && getComputedStyle(document.querySelector('#gofull')).display === 'none'),
      'in a normal window the same button really enters full screen and disappears');
    await tab.evaluate(async () => { if (document.fullscreenElement) await document.exitFullscreen(); });
    await tab.close();
  }
  await stage.evaluate(async () => { if (document.fullscreenElement) await document.exitFullscreen(); });
  // Some headless Chromium builds also keep the containing browser window
  // full-screen after a document exits. Reset it before changing the viewport.
  const cdp = await A.ctx.newCDPSession(stage);
  const { windowId } = await cdp.send('Browser.getWindowForTarget');
  await cdp.send('Browser.setWindowBounds', { windowId, bounds: { windowState: 'normal' } });
  await cdp.detach();
  await stage.setViewportSize({ width: 1920, height: 1080 });
  await A.page.waitForTimeout(300); await A.page.screenshot({ path: path.join(shots, '21_console_stage_opened.png') });

  // 2. «Чекаємо сигналу» while the host prepares: no frozen seconds, timer starts only on «open».
  await stage.waitForFunction(() => document.querySelector('#headline').textContent === 'Чекаємо сигналу');
  const rd = await stage.evaluate(() => ({ timer: document.querySelector('#timer').classList.contains('hidden'), wait: !document.querySelector('#waitsig').classList.contains('hidden') }));
  check(rd.timer && rd.wait, 'reading: projector shows «Чекаємо сигналу», no digits');
  await stage.waitForTimeout(500); await stage.screenshot({ path: path.join(shots, '22_projector_waiting_signal.png') });
  await sleep(1500);
  check((await pub()).total === 0 && (await board()).phase === 0, 'time passes in reading: the lamp timer has not started');

  // 3. Button check between questions: presses are shown, nothing is counted.
  const before = await board();
  await A.page.click('#check');
  await A.page.waitForFunction(() => document.querySelector('#phaseTitle').textContent === 'Перевірка кнопок');
  await post('/sim/press', 'team=1'); await post('/sim/press', 'team=3'); await post('/sim/press', 'team=3');
  const during = await board();
  check(during.phase === 0 && during.question === before.question && during.falseStarts === before.falseStarts &&
        JSON.stringify(during.scores) === JSON.stringify(before.scores) && during.queue === 0,
        'button check: presses change no score, false start, queue, question or phase');
  await stage.waitForFunction(() => document.querySelectorAll('#chk .ck.seen').length === 2);
  check(await stage.evaluate(() => !document.querySelector('#checkView').classList.contains('off')), 'projector shows the check with the teams that pressed');
  await A.page.waitForFunction(() => /Натиснули: 2/.test(document.querySelector('#whoName').textContent));
  await A.page.waitForTimeout(300); await A.page.screenshot({ path: path.join(shots, '23_console_button_check.png') });
  await stage.waitForTimeout(300); await stage.screenshot({ path: path.join(shots, '23_projector_button_check.png') });
  await A.page.keyboard.press('Space'); // «Завершити перевірку»
  await A.page.waitForFunction(() => document.querySelector('#phaseTitle').textContent.includes('Читання'));
  const after = await board();
  check(after.phase === 0 && after.question === before.question && after.generation === before.generation, 'check ended: the same question is back, untouched');
  await post('/sim/press', 'team=2');
  check(((await board()).falseStarts & 2) !== 0, 'after the check an early press is a false start again (rule kept)');

  // 4. Score board and splash: one press there, one press back; the timer keeps running.
  // A focused button owns Space for keyboard accessibility. Return focus to
  // the page before exercising the global game shortcut.
  await A.page.evaluate(() => document.activeElement?.blur());
  await A.page.keyboard.press('Space'); // open
  await A.page.waitForFunction(() => document.querySelector('#phaseTitle').textContent.includes('відкриті'));
  const t0 = (await pub()).left;
  await A.page.click('#views [data-v="scores"]');
  await stage.waitForFunction(() => !document.querySelector('#scoresView').classList.contains('off'));
  await stage.waitForTimeout(900); await stage.screenshot({ path: path.join(shots, '24_projector_scores.png') });
  const s1 = await pub();
  check(s1.screen === 'scores' && s1.phase === 'open' && s1.left < t0, 'score board in the hall: question still open, timer still running');
  await A.page.click('#views [data-v="scores"]'); // the same button again: back
  await stage.waitForFunction(() => document.querySelector('#scoresView').classList.contains('off'));
  check((await pub()).screen === 'game' && (await pub()).phase === 'open', 'one press back: the same game screen');
  await A.page.click('#views [data-v="splash"]');
  await stage.waitForFunction(() => !document.querySelector('#splashView').classList.contains('off'));
  await stage.waitForTimeout(600); await stage.screenshot({ path: path.join(shots, '25_projector_splash.png') });
  const s2 = await pub();
  check(s2.phase === 'open' && s2.left < s1.left && s2.left > 0, 'splash does not close the question or stop the timer');
  await A.page.click('#views [data-v="game"]');
  await stage.waitForFunction(() => document.querySelector('#splashView').classList.contains('off'));
  check((await board()).phase === 2, 'back to the running question');
  await A.page.waitForTimeout(300); await A.page.screenshot({ path: path.join(shots, '26_console_open_views.png') });

  // 5. Picture question (a long vertical profile): as large as possible, never cropped.
  const shotPage = await browser.newPage({ viewport: { width: 540, height: 1170 } });
  await shotPage.setContent(`<body style="margin:0;font:22px system-ui;background:#fafafa;color:#111">
    <div style="display:flex;align-items:center;gap:22px;padding:30px 26px"><div style="width:120px;height:120px;border-radius:50%;background:linear-gradient(135deg,#f7b733,#fc4a1a)"></div>
    <div><b style="font-size:30px">@shepherd_of_bethlehem</b><div style="color:#555;margin-top:6px">412 дописів · 3000 підписників</div></div></div>
    <div style="padding:0 26px 18px;line-height:1.45"><b>Пастух · музикант · цар</b><br>Підказка 1: наймолодший із восьми братів.<br>Підказка 2: пращ і п’ять гладеньких каменів.<br>Підказка 3: грав на арфі для царя.</div>
    <div style="display:grid;grid-template-columns:repeat(3,1fr);gap:4px">${Array.from({ length: 12 }, (_, i) => `<div style="aspect-ratio:1;background:hsl(${i * 30},60%,${55 + (i % 3) * 8}%)"></div>`).join('')}</div>
    <div style="padding:20px 26px;line-height:1.45">Остання підказка внизу: «Господь — мій пастир».</div></body>`);
  const img = path.join(cfg, 'biblegram_profile.png');
  await shotPage.screenshot({ path: img, fullPage: true }); await shotPage.close();
  await A.page.setInputFiles('#mediaFile', img);
  await A.page.click('#thumbs button');
  await stage.waitForFunction(() => document.body.classList.contains('media') && document.querySelector('#mediabox img') && document.querySelector('#mediabox img').complete);
  await stage.waitForTimeout(700);
  const m = await stage.evaluate(() => {
    const box = document.querySelector('#mediabox').getBoundingClientRect(), im = document.querySelector('#mediabox img');
    const k = Math.min(box.width / im.naturalWidth, box.height / im.naturalHeight);
    return { boxH: box.height, vh: innerHeight, fit: getComputedStyle(im).objectFit, shownW: im.naturalWidth * k, shownH: im.naturalHeight * k };
  });
  check(m.fit === 'contain' && m.boxH >= 0.9 * m.vh && m.shownH <= m.boxH + 1 && m.shownH >= 0.9 * m.vh,
    `vertical profile fills ${Math.round(m.shownH / m.vh * 100)}% of the screen height, whole image (contain, not cropped)`);
  await stage.screenshot({ path: path.join(shots, '27_projector_biblegram_whole.png') });
  await A.page.click('#fit [data-f="top"]');
  await stage.waitForTimeout(800);
  const z = await stage.evaluate(() => { const im = document.querySelector('#mediabox img'), b = document.querySelector('#mediabox').getBoundingClientRect(); return { w: im.getBoundingClientRect().width, bw: b.width }; });
  check(Math.abs(z.w - z.bw) < 2, '«Верх» enlarges the profile to the full width (bigger text for the back rows)');
  await stage.screenshot({ path: path.join(shots, '28_projector_biblegram_top.png') });
  await A.page.click('#fit [data-f="whole"]');
  // Reloading the projector window restores the picture from the console.
  await stage.reload();
  await stage.waitForFunction(() => document.body.classList.contains('media'), null, { timeout: 4000 }).catch(() => {});
  check(await stage.evaluate(() => document.body.classList.contains('media')), 'projector window reloaded: the picture comes back from the console');
  const leak = JSON.stringify(await pub());
  check(!/biblegram|shepherd|png/i.test(leak), 'media never goes through the lamp API');
  await A.page.waitForTimeout(300); await A.page.screenshot({ path: path.join(shots, '29_console_media.png') });
  await A.page.click('#mediaHide');
  await stage.waitForFunction(() => !document.body.classList.contains('media'));
  check(true, 'media hidden with one click');
  await A.ctx.close();

  // 6. Three screens: choose once, remembered next time.
  const B = await consoleWith({ screens: [LAPTOP, DELL, EPSON], perm: 'prompt' });
  await B.page.click('#screen');
  await B.page.waitForFunction(() => document.querySelectorAll('#stageBody .list button').length === 2);
  check(/На якому екрані/.test(await dialog(B.page)), 'several external screens: the operator chooses');
  await B.page.waitForTimeout(300); await B.page.screenshot({ path: path.join(shots, '30_console_choose_screen.png') });
  let pop = B.ctx.waitForEvent('page');
  await B.page.click('#stageBody .list button:has-text("EPSON PJ")');
  const boardB = await pop;
  o = await opened(B.page);
  check(/left=4000,top=0,width=1920,height=1080/.test(o[0].f), 'board opened on the chosen projector');
  await B.page.click('#screen');
  await B.page.waitForFunction(() => !stageBusy);
  o = await opened(B.page);
  check(o.length === 1 && !boardB.isClosed() && !(await dialog(B.page)), 'the choice is remembered and the live board is reused');
  await B.ctx.close();

  // 7. Permission denied (asked before, or refused now): manual fallback with guidance.
  for (const perm of ['denied', 'prompt-deny']) {
    const C = await consoleWith({ screens: TWO, perm });
    pop = C.ctx.waitForEvent('page');
    await C.page.click('#screen');
    await pop;
    await C.page.waitForFunction(() => document.querySelector('#stageVeil').classList.contains('show'));
    o = await opened(C.page);
    const txt = await C.page.textContent('#stageVeil');
    check(/не дозволив/.test(await dialog(C.page)) && /Перетягніть/.test(txt) && /width=1280/.test(o[0].f),
      `permission ${perm}: the board still opens (here) and the dialog says how to move it or allow it`);
    if (perm === 'denied') { await C.page.waitForTimeout(300); await C.page.screenshot({ path: path.join(shots, '31_console_permission_denied.png') }); }
    await C.ctx.close();
  }

  // 8. Only one screen / mirrored; console opened from the lamp address; no API.
  for (const [opts, re, name] of [[{ screens: [LAPTOP], perm: 'granted' }, /лише один екран/, 'single screen'],
                                  [{ screens: TWO, perm: 'granted', insecure: true }, /відкрито через HTTP/, 'console opened from http://<lamp> (insecure)'],
                                  [{ unsupported: true }, /не вміє розміщувати/, 'browser without window placement']]) {
    const D = await consoleWith(opts);
    pop = D.ctx.waitForEvent('page');
    await D.page.click('#screen');
    await pop;
    await D.page.waitForFunction(() => document.querySelector('#stageVeil').classList.contains('show'));
    check(re.test(await dialog(D.page)), `${name}: manual fallback with the right explanation`);
    if (name === 'single screen') { await D.page.waitForTimeout(300); await D.page.screenshot({ path: path.join(shots, '32_console_single_screen.png') }); }
    await D.ctx.close();
  }

  // 9. Chrome blocks the window after the permission prompt: one more click opens it.
  const E = await consoleWith({ screens: TWO, perm: 'prompt', blockFirst: true });
  await E.page.click('#screen');
  await E.page.waitForFunction(() => document.querySelector('#stageVeil').classList.contains('show'));
  check(/Відкрити табло на «EPSON PJ»/.test(await dialog(E.page)), 'popup blocked after the prompt: a button asks for one more click');
  pop = E.ctx.waitForEvent('page');
  await E.page.click('#stageRow .go');
  await pop;
  o = await opened(E.page);
  check(o.length === 2 && /left=1440/.test(o[1].f), 'the second click opens the board on the projector');
  await E.ctx.close();

  check(errors.length === 0, 'no JavaScript errors' + (errors.length ? ': ' + errors.join(' | ') : ''));
  await browser.close();
  console.log(failures ? `STAGE E2E: ${failures} check(s) FAILED` : 'STAGE E2E: all checks passed');
  process.exit(failures ? 1 : 0);
})().catch(e => { console.error(e); process.exit(2); });
