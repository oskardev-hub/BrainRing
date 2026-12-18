'use strict';
// Real pult and native lamp simulator. Controlled HTTP fixtures below are
// limited to save-status changes, link loss and the hall capacity checks.
// Usage: node web_live_e2e.cjs SIM_BIN FW_DIR [shots]
const assert = require('node:assert/strict');
const { chromium } = require('playwright');
const { startSim, watch, login, sleep, shots } = require('./web_sim.cjs');
const [bin, fw, out] = process.argv.slice(2);
const shot = shots(out);

async function checkWidth(page, selector) {
  for (const width of [320, 360, 412, 768, 1024, 1280]) {
    await page.setViewportSize({ width, height: 800 });
    await page.locator(selector).first().waitFor();
    const extra = await page.evaluate(() => document.documentElement.scrollWidth - innerWidth);
    assert.ok(extra <= 1, selector + ': ' + extra + 'px horizontal overflow at ' + width);
  }
  await page.setViewportSize({ width: 390, height: 844 });
}
async function testPult(p, sim) {
  const posts = [], starts = [];
  p.on('request', r => {
    if (!r.url().endsWith('/api/v1/cmd')) return;
    const cmd = r.postDataJSON(); posts.push(cmd.op); if (cmd.op === 'session.start') starts.push(cmd);
  });
  await login(p, sim);
  await p.waitForFunction(() => App.library && !App.libraryLoading);
  await p.locator('#home-button-check button').click();
  await p.locator('#home-button-check .check-team').first().waitFor({ timeout: 4000 });
  await sim.post('/sim/press', 'team=2');
  await p.locator('#home-button-check .check-team.seen').waitFor({ timeout: 4000 });
  assert.ok(await p.locator('#home-button-check .check-team').nth(1).evaluate(n => n.classList.contains('seen')));
  assert.equal(await p.evaluate(() => App.state.teams[1].score), 0, 'preflight is not a round');
  await shot(p, 'live-preflight');
  await p.locator('#home-button-check button').click();
  await p.locator('#home-button-check .check-team').first().waitFor({ state: 'detached' });
  const name = p.locator('[data-team="1"][data-k="name"]');
  await name.fill('Крила над Дніпром');
  assert.equal(await p.locator('#usePackageTeams').isChecked(), false, 'changes opt into the local roster');
  await p.evaluate(() => render());
  assert.ok(await name.evaluate(n => n === document.activeElement), 'draft keeps focus across a background update');
  await p.locator('#usePackageTeams').check();
  await p.evaluate(() => Promise.all([startQuick(), startQuick()]));
  await p.locator('#dock button.primary', { hasText: 'Відкрити кнопки' }).waitFor();
  assert.deepEqual(posts, ['session.start', 'next'], 'double start issues a single session and selects exactly one question');
  assert.equal(starts[0].scenarioRev, await p.evaluate(() => App.library.scenarios.find(g => g.id === QUICK_ID).meta.rev), 'start uses the rules revision just checked');
  assert.equal(await p.evaluate(() => App.state.teams[1].name), 'Крила над Дніпром', 'button-only game keeps local teams');
  await checkWidth(p, '.stage-line');

  // The save result can change while the game revision stays constant.
  await p.evaluate(async () => {
    clearTimeout(App.pollTimer);
    if (App.polling) await App.polling;
    clearTimeout(App.pollTimer);
    window.realJSON = BR.json;
    window.polls = [];
    BR.json = async function (method, route, ...args) {
      if (!route.startsWith('state')) return realJSON.call(this, method, route, ...args);
      polls.push(route);
      return { ...App.state, status: 200, persist: { ...App.state.persist, ...window.save } };
    };
  });
  const save = (ok, pending) => p.evaluate(async value => {
    window.save = value;
    await poll(true); clearTimeout(App.pollTimer);
    return [polls.at(-1), document.querySelector('#banners').textContent];
  }, { ok, pending });
  assert.equal((await save(false, true))[1], '', 'pending writes are not failures');
  const failed = await save(false, false);
  assert.match(failed[0], /&persist=2/);
  assert.match(failed[1], /не змогла зберегти/);
  const recovered = await save(true, false);
  assert.match(recovered[0], /&persist=0/);
  assert.equal(recovered[1], '');
  assert.match((await save(true, false))[0], /&persist=1/);
  await p.evaluate(async () => { BR.json = realJSON; await poll(true); });

  await p.locator('#dock button.primary').click();
  await p.locator('#dock button', { hasText: 'Ніхто не відповів' }).waitFor();
  await p.getByRole('button', { name: 'Пауза', exact: true }).first().click();
  await p.locator('#dock button', { hasText: 'Продовжити' }).waitFor();
  assert.equal(await p.locator('#adjStep,.team .adj button,.controls button').count(), 0, 'no scoring or skipping while paused');
  assert.equal(await p.locator('#dock button').count(), 1);
  await shot(p, 'live-phone-pause');
  await p.locator('#dock button.primary').click();
  await p.locator('#dock button', { hasText: 'Ніхто не відповів' }).waitFor();
  await sim.post('/sim/press', 'team=2');
  await p.locator('#dock button.ok').waitFor();
  await checkWidth(p, '#dock button.ok');
  await p.locator('.toast').first().waitFor({ state: 'detached' });
  const box = await p.locator('#dock button.ok').boundingBox();
  assert.ok(box.y >= 0 && box.y + box.height <= 844 && box.height >= 44);
  const fourth = await p.locator('.score-panel .team').nth(3).boundingBox();
  assert.ok(fourth.y + fourth.height <= (await p.locator('#dock').boundingBox()).y, 'no team hidden behind verdicts at 390px');
  await shot(p, 'live-phone-answer');

  const state = '**/arena/scenarios/api/v1/state*';
  await p.route(state, route => route.abort('failed'));
  await p.locator('#recovery').waitFor({ timeout: 7000 });
  assert.ok(await p.locator('#dock').evaluate(n => n.inert));
  assert.ok(await p.locator('#tab-game').evaluate(n => n.inert));
  const count = posts.length;
  await p.keyboard.press('1');
  await p.evaluate(() => App.keys.ok());
  assert.equal(posts.length, count, 'offline command is never sent');
  await shot(p, 'live-phone-disconnected');
  const next = p.waitForRequest(r => r.url().includes('/api/v1/state'), { timeout: 3000 });
  await p.unroute(state);
  assert.equal(new URL((await next).url()).search, '', 'recovery must ask for the full state');
  await p.locator('#recovery').waitFor({ state: 'hidden' });
  await p.locator('#dock button.ok').click();
  await p.waitForFunction(() => App.state.teams[1].score === 1);
  assert.equal(posts.filter(op => op === 'judge').length, 1);
  // Replace a library game between two chunk reads, keeping the size
  // constant. The session must still see its original immutable copy.
  const race = await p.evaluate(async rev => {
    const id = QUICK_ID, scope = scopeOf(App.state);
    const original = await BR.scenario(id, scope);
    const changed = original.replace('Гра на кнопках', 'Гра На кнопках');
    if (changed === original || new TextEncoder().encode(original).length <= 8192) throw Error('not multi-chunk');
    const first = await BR.request('GET', 'scenario?id=' + id + '&base=' + rev + '&offset=0');
    const offset = (await first.arrayBuffer()).byteLength;
    const saved = await BR.upload(id, changed, rev);
    if (!saved.ok) throw Error('replace library: ' + JSON.stringify(saved));
    const second = await BR.request('GET', 'scenario?id=' + id + '&base=' + rev + '&offset=' + offset);
    const stale = await BR.cmd('session.start', { scenario: id, scenarioRev: rev, replace: true, rehearsal: false, epoch: Math.floor(Date.now() / 1000), ...scope });
    const now = await BR.json('GET', 'state');
    return [first.status, second.status, (await BR.scenario(id, scope)) === original, stale.status, stale.err,
      now.arena.session === scope.session, now.teams[1].score];
  }, starts[0].scenarioRev);
  assert.deepEqual(race, [200, 409, true, 409, 'conflict', true, 1], 'parallel edits must not mix chunks or replace a match');
  await p.route(state, route => route.fulfill({ status: 409, json: { ok: false, err: 'other_mode_active' } }));
  await p.evaluate(() => poll(true));
  assert.match(await p.locator('#recovery').innerText(), /інша гра/);
  assert.equal(await p.locator('#conn').getAttribute('data-connection'), 'waiting');
  assert.ok(await p.locator('#dock').evaluate(n => n.inert));
  await p.unroute(state);
  await p.evaluate(() => poll(true));
  assert.equal(await p.locator('#conn').getAttribute('data-connection'), 'online');
  await p.locator('.hall-panel').getByRole('button', { name: 'Чорний', exact: true }).click();
  await p.waitForFunction(() => App.state.arena.view === 'blank');
  await p.locator('.hall-panel').getByRole('button', { name: 'Завершити гру', exact: true }).click();
  assert.match(await p.locator('.modal').innerText(), /Екран залу не зміниться/);
  await p.locator('.modal button.bad').click();
  await p.waitForFunction(() => App.state.arena.state === 'finished');
  const hall = await p.evaluate(() => BR.json('GET', 'public'));
  assert.equal(hall.view, 'blank', 'an intentional blackout must survive finishing the game');
  assert.ok(!hall.question && !hall.ranking, 'no question or podium while blacked out');
}

async function testHall(hall, sim) {
  let snapshot = { rev: 0, boot: 42, mode: 'lamp', session: 0, quiet: true, view: 'logo', teams: [] };
  let classic = 0;
  const legacy = { v: 2, boot: 71, live: true, phase: 'answering', screen: 'game', scores: true, tm: 3, q: 2, total: 30000, left: 15000,
    teams: [{ i: 1, name: 'Перша', color: '#ff5555', score: 10 }, { i: 3, name: 'Третя', color: '#55bbff', score: 57 }] };
  await hall.route('**/arena/api/v2/public', route => route.fulfill({ json: legacy }));
  hall.on('request', r => { if (r.url().endsWith('/arena/api/v2/public')) classic++; });
  await hall.route('**/arena/scenarios/api/v1/public*', route => route.fulfill({ json: snapshot }));
  await hall.goto(sim.base + '/arena/scenarios/public');
  await hall.locator('#place').waitFor({ timeout: 4000 });
  assert.equal(await hall.locator('#place #theme, #place #still').count(), 0);
  await hall.locator('#placeSkip').focus();
  await hall.keyboard.press('Tab');
  assert.equal(await hall.evaluate(() => document.activeElement.id), 'prepareMedia', 'focus stays inside placement help');
  await shot(hall, 'live-projector-setup');
  await hall.keyboard.press('Escape');
  await hall.locator('#place').waitFor({ state: 'hidden' });
  await hall.locator('body[data-view=logo]').waitFor({ state: 'attached' });
  await sleep(500);
  assert.equal(classic, 0, 'quiet mode must not request a second projection');

  // Native /v2/public owns all classic roster and score visibility. An
  // inactive team creates a hole in the 1-based hardware numbering.
  snapshot = { ...snapshot, quiet: false, mode: 'classic', rev: 1, teams: [] };
  await hall.locator('.floor', { hasText: 'Третя' }).waitFor({ timeout: 3000 });
  assert.match(await hall.locator('.scores').innerText(), /57/);
  assert.equal(await hall.locator('.scores .team.floor',{hasText:'Третя'}).count(),1);
  assert.equal(await hall.locator('.floor-card').count(),0);
  const clock=await hall.locator('.timer').boundingBox();
  const width=await hall.evaluate(()=>innerWidth);
  assert.ok(Math.abs(clock.x+clock.width/2-width/2)<1,'Classic compatibility feed uses the same clock slot');
  legacy.scores = false;
  snapshot = { same: true, rev: 1, boot: 42 };
  await hall.locator('.scores').waitFor({ state: 'detached', timeout: 3000 });
  assert.doesNotMatch(await hall.locator('#screen').innerText(), /57|Перша/);
  assert.equal(await hall.locator('.floor-card',{hasText:'Третя'}).count(),1,'with hidden totals show only a fallback');
  const hidden=await hall.locator('.timer').boundingBox();
  assert.equal(hidden.x+hidden.width/2,clock.x+clock.width/2,'hiding scores retains horizontal centre');
  legacy.phase = 'overtime';
  await hall.locator('.floor', { hasText: 'Час вийшов' }).waitFor({ timeout: 3000 });
  legacy.phase = 'result';
  await hall.locator('h1', { hasText: 'Питання завершено' }).waitFor({ timeout: 3000 });
  legacy.phase = 'final'; legacy.scores = true;
  await hall.locator('.podium .first', { hasText: 'Третя' }).waitFor({ timeout: 3000 });
  legacy.live = false;
  await hall.locator('.podium').waitFor({ state: 'detached', timeout: 3000 });
  assert.doesNotMatch(await hall.locator('#screen').innerText(), /Третя/);

  const teams = Array.from({ length: 32 }, (_, i) => ({ name: 'Команда ' + (i + 1), color: '#2595ff', score: 1000 - i, active: true }));
  const checkStage = async () => {
    const overlaps = await hall.evaluate(() => {
      const selectors = ['.top', '.cat', '.q-row', '.answer', '.row-floor', '.scores'];
      const boxes = selectors.map(s => {
        const { top, bottom } = document.querySelector(s).getBoundingClientRect();
        return { s, top: Math.round(top), bottom: Math.round(bottom) };
      });
      return boxes.filter((b, i) => b.top < 0 || b.bottom > innerHeight || (i && b.top < boxes[i - 1].bottom));
    });
    assert.deepEqual(overlaps, [], 'question, timer, answer and scoreboard must not overlap');
  };
  snapshot = { rev: 2, boot: 42, mode: 'arena', session: 20, title: 'Великий турнір', view: 'question', phase: 'answer', team: 1,
    block: 0, teams: teams.slice(0, 4), scenario: { blocks: [{ title: 'Міста' }] }, timer: { left: 14000, total: 30000, running: true },
    question: { index: 3, price: 200, title: 'Міста України',
      text: 'Уявіть, що ви вирушили з друзями в подорож Україною. В одному з міст ви побачили площу Ринок, ратушу та старовинні кам’яниці. Далі піднялися на оглядовий майданчик у парку «Високий Замок», а ввечері завітали до театру опери та балету імені Соломії Крушельницької. Яке місто ви відвідали? Назвіть його, а також впізнайте одну зі згаданих пам’яток.',
      answer: 'Львів. Зараховується одна з названих у питанні пам’яток, наприклад площа Ринок або оперний театр.' } };
  await hall.locator('.row-floor').waitFor({ timeout: 3000 });
  await shot(hall, 'live-hall-full-question');
  await checkStage();
  await hall.setViewportSize({ width: 1024, height: 768 });
  await hall.evaluate(() => new Promise(requestAnimationFrame));
  await checkStage();
  snapshot = { ...snapshot, rev: 3, question: { ...snapshot.question, text: snapshot.question.text.repeat(7) } };
  await hall.locator('.q-wrap.paged').waitFor({ timeout: 4000 });
  await hall.keyboard.press('PageDown');
  assert.ok(await hall.locator('.q-wrap').evaluate(n => n.scrollTop > 0));
  await hall.keyboard.press('PageUp');
  assert.ok(await hall.locator('.q-wrap').evaluate(n => n.scrollTop <= 1));
  await hall.setViewportSize({ width: 1280, height: 720 });
  snapshot = { rev: 4, boot: 42, mode: 'arena', session: 20, title: 'Великий турнір', view: 'board', phase: 'idle',
    teams: teams.slice(0, 4), block: 0, scenario: { blocks: [{ kind: 'board', columns: ['Таємниця'], rows: [null] }] },
    cells: [[0, 0, 0, null, false, '?', true]] };
  await hall.locator('.board .cell').waitFor();
  assert.equal(await hall.locator('.board .cell').innerText(), '?');
  snapshot = { ...snapshot, rev: 5, view: 'results', teams, ranking: teams.map((_, i) => i) };
  await hall.locator('.final-list.compact .final-row').last().waitFor();
  assert.equal(await hall.locator('.final-row').count(), 32);
  await shot(hall, 'live-hall-32');
  for (const [width, height] of [[1280, 720], [1024, 768], [1920, 1080]]) {
    await hall.setViewportSize({ width, height });
    const clipped = await hall.locator('.final-row').evaluateAll(rows => rows.filter(row => {
      const b = row.getBoundingClientRect(); return b.top < 0 || b.left < 0 || b.bottom > innerHeight || b.right > innerWidth;
    }).length);
    assert.equal(clipped, 0, 'all 32 teams visible at ' + width);
  }
  await checkWidth(hall, '.final-row');
}
(async () => {
  const sim = await startSim(bin, fw, 'teams=4&n1=Леви&n2=Сокіл&n3=Ковчег&n4=Світло');
  let browser;
  try {
    browser = await chromium.launch({ executablePath: process.env.BR_CHROMIUM });
    const p = await browser.newPage({ viewport: { width: 390, height: 844 }, isMobile: true, hasTouch: true, reducedMotion: 'reduce' });
    const errors = []; watch(p, errors, 'pult');
    await testPult(p, sim);
    const hall = await browser.newPage({ viewport: { width: 1280, height: 720 }, screen: { width: 1920, height: 1080 }, reducedMotion: 'reduce' });
    watch(hall, errors, 'hall');
    await testHall(hall, sim);
    assert.deepEqual(errors, []);
    console.log('PASS live pult: preflight, double-start, draft, pause, save, disconnect, other mode, revision race; hall focus, quiet, hidden price and 32-team layout');
  } finally { if (browser) await browser.close(); sim.stop(); }
})().catch(e => { console.error(e); process.exitCode = 1; });
