'use strict';
// Host journey with the native simulator: keyboard safety, rehearsal and live cue continuity.
// node web_director_e2e.cjs SIM_BIN FW_DIR [screens]
const assert = require('node:assert/strict');
const { chromium } = require('playwright');
const { startSim, watch, login, sleep, shots } = require('./web_sim.cjs');
const [bin, fw, dir] = process.argv.slice(2);
process.env.BR_SIM_EMBEDDED_WEB = '1';
const shot = shots(dir), errors = [];
const active = async (p, phase) => p.waitForFunction(want => !App.busy && App.state?.arena?.phase === want, phase);
const button = (scope, name) => scope.getByRole('button', {name, exact: true});
const releaseFocus = p => p.evaluate(() => document.activeElement.blur());
const sent = p => {
  const requests = [];
  p.on('request', r => { if (r.url().endsWith('/api/v1/cmd')) requests.push(r.postDataJSON()); });
  return requests;
};

async function finish(p) {
  await button(p.locator('.hall-panel'), 'Завершити гру').click();
  await p.getByRole('dialog', { name: 'Завершити гру?' }).locator('button.bad').click();
  await button(p, 'Закрити гру').waitFor();
  await p.waitForFunction(() => !App.busy && App.state.arena?.state === 'finished');
  await button(p, 'Закрити гру').click();
  await p.waitForFunction(() => !App.busy && !App.state?.arena);
}
async function checkFit(p, label) {
  const width = await p.evaluate(() => document.documentElement.scrollWidth - innerWidth);
  assert.ok(width <= 1, label + ': ' + width + 'px horizontal overflow');
}
async function prepare(p, sim) {
  const source = 'Реквізит 1', file = 'host.txt';
  const start = p.locator('.game-card.program'), fast = p.locator('.game-card.quick');
  const install = await p.evaluate(async ({ source, file }) => {
    const a = BRPack.newPackage('night-a', 'Гра для залу');
    const b = BRPack.newPackage('night-b', 'Розминка');
    a.teams = [{ name:'Промінь', color:'#167ecc' }, { name:'Крила', color:'#d94267' }];
    b.teams = [{ name:'Весна' }, { name:'Зима' }, { name:'Літо' }];
    const hash = await hashBlob(new Blob([source]));
    a.blocks[0].questions.push({ id:'host', type:'buzzer', text:'Питання до залу', answer:'Лише ведучому', price:7,
      media:[{ type:'text', show:'host', src:file, sha256: hash }] });
    b.blocks[0].questions.push({ id:'one', type:'buzzer', text:'Завдання', price:1 });
    // The same filename with different content MUST NOT fulfill the declared hash.
    await Media.put(new File(['Інша версія'], file, {type:'text/plain'}));
    const A = await BR.upload(a.id, BRPack.toJsonl(a), 0);
    const B = await BR.upload(b.id, BRPack.toJsonl(b), 0);
    await loadLibrary(true); return [A.ok, B.ok];
  }, {source, file});
  assert.deepEqual(install, [true, true]);
  const picker = p.locator('.program-pick select');
  await picker.selectOption('night-b');
  await p.locator('.file-teams', {hasText:'Весна'}).waitFor();
  await picker.selectOption('night-a');
  await start.locator('details.missing summary').click();
  assert.match(await start.innerText(), /host\.txt/);
  await start.locator('input[type=file]').setInputFiles({ name:file, mimeType:'text/plain', buffer:Buffer.from(source) });
  await start.locator('.files-note', {hasText:'всі медіафайли: 1'}).waitFor();
  assert.equal(await start.locator('.missing').count(), 0);
  await p.reload();
  await p.locator('.file-teams', {hasText:'Промінь'}).waitFor();
  assert.equal(await picker.inputValue(), 'night-a');
  await p.locator('#home-button-check button').click();
  await p.locator('#home-button-check .check-team').first().waitFor();
  await sim.post('/sim/press','team=2');
  await p.locator('#home-button-check .check-team.seen', {hasText:'Крила'}).waitFor();
  await p.locator('#home-button-check button').click();
  await p.waitForFunction(() => !App.check);
  await p.setViewportSize({width:320, height:500});
  await p.evaluate(() => { document.documentElement.style.fontSize='20px'; document.body.style.fontSize='20px'; });
  await checkFit(p, 'large text, short phone');
  await p.locator('#usePackageTeams').uncheck();
  const name = p.locator('input[data-team="0"][data-k="name"]');
  await name.focus();
  await name.press('Control+a');
  await p.keyboard.insertText('Надія з Подолу');
  await p.evaluate(() => render());
  assert.ok(await name.evaluate(e => e === document.activeElement && e.value === 'Надія з Подолу'));
  await checkFit(p, 'roster input');
  await shot(p,'short-keyboard');
  await p.locator('#usePackageTeams').check();
  await p.setViewportSize({width:390,height:844});
  await p.evaluate(() => { document.documentElement.style.fontSize=''; document.body.style.fontSize=''; });
  const count = () => p.evaluate(async () => (await BR.json('GET','history?offset=0')).games.length);
  const n = await count();
  await button(start,'Репетиція').click();
  await active(p,'idle');
  assert.deepEqual(await p.evaluate(() => [App.state.arena.rehearsal, App.state.teams.map(t=>t.name)]),
    [true, ['Промінь','Крила']], 'the displayed file roster is exactly what the lamp starts');
  await p.locator('#dock button.primary').click(); await active(p,'ready');
  const id = await p.evaluate(() => App.state.arena.session);
  await p.locator('[data-tab="library"]').click();
  await button(p.locator('#banners'),'До гри').click();
  await p.reload();
  await p.waitForFunction(() => App.state?.arena?.phase === 'ready');
  assert.equal(await p.locator('#tab-game .game-card').count(), 0, 'resume in place, no accidental new game launchers');
  assert.equal(await p.evaluate(() => App.state.arena.session), id);
  await finish(p);
  assert.equal(await count(), n, 'rehearsal does not create a match record');
  await p.locator('.file-teams', {hasText:'Промінь'}).waitFor();
  await button(fast,'Репетиція').click();
  await active(p,'ready');
  assert.ok(await p.evaluate(() => App.state.arena.rehearsal && App.state.arena.scenario === QUICK_ID));
  await finish(p);
  assert.equal(await count(), n,'quick rehearsal leaves the match archive untouched');
  console.log('PASS preparation: saved pick, file roster, preflight, exact media, large text, edit focus, replay-free reload, both rehearsals');
}

async function keyboard(p, sim) {
  const requests = sent(p);
  await p.locator('.game-card.quick button.primary').click();
  await active(p, 'ready');
  await releaseFocus(p);
  await p.keyboard.press('Space');
  await active(p, 'open');
  await sim.post('/sim/press', 'team=2');
  await active(p, 'answer');
  const ok = p.locator('#dock button.ok');
  assert.ok(await ok.isVisible());
  const before = requests.length;
  await releaseFocus(p);
  await p.keyboard.press('Space');
  await p.keyboard.press('Enter');
  await sleep(300);
  assert.equal(requests.length, before, 'a neutral key must NEVER score for the team that just buzzed');
  assert.deepEqual(await p.evaluate(() => [App.state.arena.phase, App.state.teams[1].score, window.scrollY]),
    ['answer', 0, 0], 'a neutral key does not silently scroll the host away from the timer either');
  await p.locator('#adjStep').focus();
  await p.keyboard.press('1');
  await p.keyboard.press('0');
  await p.keyboard.press('Enter');
  assert.equal(requests.length, before, 'typing a correction is not a verdict');
  await ok.focus();
  await p.evaluate(() => render());
  assert.ok(await ok.evaluate(b => document.activeElement === b), 'same answering team retains explicit focus');
  await p.keyboard.press('Enter');
  await active(p, 'resolved');
  assert.equal(await p.evaluate(() => App.state.teams[1].score), 1);
  await p.locator('#dock button.primary').click();
  await active(p, 'ready');
  await p.locator('#dock button.primary').press('Enter');
  await active(p, 'open');
  await sim.post('/sim/press', 'team=1');
  await active(p, 'answer');
  await releaseFocus(p);
  await p.keyboard.press('1');
  await active(p, 'resolved');
  assert.deepEqual(requests.filter(r => r.op === 'judge').map(r => [r.team, r.ok]), [[1, true], [0, true]],
    'Enter on a focused verdict and the documented 1 shortcut both work once');
  console.log('PASS keyboard: neutral Space / Enter, explicit verdict, rerender, editable input, two questions');
}

// The deployed lamp embeds the redirects, not the old standalone operator.
// Never let the old page or a fresh session.start fake successful continuation.
async function classicResume(browser) {
  const sim = await startSim(bin, fw, 'teams=3&n1=Леви&n2=Сокіл&n3=Ковчег&answer=90&wait=90&auto=0', 'browser');
  let ctx;
  try {
    ctx = await browser.newContext({viewport:{width:390,height:844}});
    const p = await ctx.newPage(); watch(p, errors, 'classic-host'); p.setDefaultTimeout(7000);
    const scenarios = sent(p), writes = [];
    p.on('request', r => { if (r.url().endsWith('/arena/api/v2/cmd')) writes.push(Object.fromEntries(new URLSearchParams(r.postData()))); });
    await login(p, sim);
    assert.ok(await p.evaluate(async () => {
      const {g,q,ph,tm,tk} = await Classic.state();
      return (await Classic.call('POST','cmd',{cid:Classic.cid,n:++Classic.n,op:'open',g,q,ph,tm,tk})).ok;
    }));
    await p.goto(sim.base + '/arena');
    await p.waitForURL(/\/arena\/scenarios/);
    const join = button(p,'Продовжити гру');
    await join.waitFor();
    await shot(p, 'classic-join');
    await join.click();
    const current = p.locator('#classic-current');
    const end = button(current,'Завершити гру');
    await end.click();
    await sim.post('/sim/press','team=2');
    const ok = p.locator('#dock button.ok');
    await ok.waitFor();
    const stale = p.getByRole('dialog', {name:'Завершити класичну гру?'});
    await button(stale,'Завершити').click();
    await releaseFocus(p);
    await p.keyboard.press('Space');
    await p.keyboard.press('Enter');
    await sleep(250);
    assert.deepEqual(writes.map(w=>w.op), ['open'], 'joining, stale confirmation and neutral hotkeys are read-only');
    assert.match(await current.innerText(), /Відповідає Сокіл/);
    await shot(p, 'classic-buzz');
    // A new v2 boot with an identical question/team tuple must still be rejected.
    const status = '**/arena/api/v2/state';
    let changed = false;
    await p.route(status, async route => {
      if (changed || !await p.evaluate(() => App.busy)) return route.continue();
      changed = true;
      const response=await route.fetch(), data=await response.json();
      await route.fulfill({response, json:{...data, boot:data.boot + 1}});
    });
    await ok.click();
    await p.waitForFunction(() => !App.busy);
    assert.ok(changed, 'different v2 boot injected at dispatch');
    assert.deepEqual(writes.map(w=>w.op), ['open'], 'other v2 boot rejected before POST');
    await p.unrouteAll({behavior:'wait'});
    await ok.waitFor();
    await ok.click();
    const next = p.locator('#dock button.primary', {hasText:'Наступне питання'});
    await next.waitFor();
    assert.equal(await current.locator('.score').nth(1).innerText(), '1');
    await p.reload();
    await join.click();
    await next.waitFor();
    assert.equal(await current.locator('.score').nth(1).innerText(), '1');
    await next.click();
    await p.locator('#dock button.primary', {hasText:'Відкрити кнопки'}).waitFor();
    assert.match(await current.innerText(), /питання 2/i);
    await end.click();
    await button(p.getByRole('dialog'),'Завершити').click();
    await current.locator('.standings').waitFor();
    await button(current,'До вибору гри').click();
    await p.locator('.game-card.quick').waitFor();
    assert.equal(await join.count(), 0, 'a completed game cannot be resumed');
    assert.deepEqual(writes.map(w=>w.op), ['open','correct','next','finish']);
    assert.ok(writes.every(w => ['g','ph','tm','tk','q'].every(k => /^\d+$/.test(w[k]))), 'every action binds the exact controller snapshot');
    assert.equal(scenarios.length, 0, 'no reset or scenario replacement to join the physical game');
    console.log('PASS deployed /arena redirect, Classic join, stale finish, scoped verdict, reload, next and final without session.start');
  } finally { await ctx?.close(); sim.stop(); }
}

(async () => {
  const sim = await startSim(bin, fw, 'teams=4&n1=Леви&n2=Сокіл&n3=Ковчег&n4=Світло', 'browser');
  let browser;
  try {
    browser = await chromium.launch({ executablePath: process.env.BR_CHROMIUM });
    const ctx = await browser.newContext({ viewport: { width: 390, height: 844 }, reducedMotion: 'reduce' });
    const p = await ctx.newPage(); watch(p, errors, 'host'); p.setDefaultTimeout(10000);
    await login(p, sim);
    await prepare(p, sim);
    await keyboard(p, sim);
    await classicResume(browser);
    assert.deepEqual(errors, []);
  } finally { await browser?.close(); sim.stop(); }
})().catch(e => { console.error(e.stack || e); process.exitCode = 1; });
