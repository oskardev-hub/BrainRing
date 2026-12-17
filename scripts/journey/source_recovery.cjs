'use strict';
// Real lamp service (SHA-256), browser approval, pult and hall. Only corrupt
// the simulator's own per-run copy; no physical hardware or live storage.
const assert = require('node:assert/strict');
const fs = require('node:fs');
const path = require('node:path');
const { chromium } = require('playwright');
const [bin, fw, out] = process.argv.slice(2);
const { startSim, login, watch, shots } = require(path.resolve(fw, 'tools/lamp-sim/web_sim.cjs'));
const shot = shots(out);
const api = '/arena/scenarios/api/v1/';
const state = p => p.evaluate(() => BR.json('GET', 'state'));
const idle = p => p.waitForFunction(() => !App.busy && App.state?.rev === App.rev);
const operate = async (p, op, args) => {
  await idle(p);
  const result = await p.evaluate(([op, args]) => act(op, args), [op, args]);
  assert.equal(result.ok, true, JSON.stringify(result));
};
const fixture = {
  format: 'brainring.arena', version: 1, id: 'rescue', title: 'Гра із залом',
  rules: { answerSeconds: 30, captureSeconds: 30 },
  blocks: [{ id: 'a', questions: [{ id: 'first', text: 'Хто написав «Кобзар»?',
    price: 100, answer: 'Тарас Шевченко', notes: 'Тільки для ведучого' }] }]
};
const original = JSON.stringify(fixture);
const different = original.replace('"price":100', '"price":101');
const upload = (p, text) => p.evaluate(async text => {
  const row = (await BR.scenarios()).scenarios.find(s => s.id === 'rescue');
  return BR.upload('rescue', text, row?.meta?.rev || 0);
}, text);

(async () => {
  const sim = await startSim(bin, fw, 'teams=2&n1=Леви&n2=Маяк', 'browser');
  let browser;
  try {
    browser = await chromium.launch({ executablePath: process.env.BR_CHROMIUM });
    const ctx = await browser.newContext({ viewport: { width: 390, height: 844 } });
    const p = await ctx.newPage(), hall = await ctx.newPage(), errors = [];
    watch(p, errors, 'host'); watch(hall, errors, 'hall');
    p.setDefaultTimeout(10000); hall.setDefaultTimeout(10000);
    await login(p, sim);
    await hall.goto(sim.base + '/arena/scenarios/public');
    assert.ok((await upload(p, original)).ok);
    await operate(p, 'session.start', { scenario: 'rescue', epoch: 99, rehearsal: false });
    await operate(p, 'score.adjust', { team: 0, delta: 7, q: -1 });
    await operate(p, 'next');
    await operate(p, 'next');
    assert.equal((await (await sim.post('/sim/press', 'team=2')).json()).result, 1);
    await p.waitForFunction(() => App.state?.arena?.phase === 'answer');
    await operate(p, 'session.pause');
    const before = await state(p), id = before.arena.session;
    assert.ok(before.arena.timer.left > 0);
    const src = path.join(sim.store, 'sg-' + id + '.src');
    const log = path.join(sim.store, 'sg-' + id + '.log');
    const history = fs.readFileSync(log);
    assert.equal(fs.readFileSync(src, 'utf8'), original);
    assert.ok((await upload(p, different)).ok);
    fs.writeFileSync(src, 'damaged');
    assert.ok((await sim.post('/sim/reboot', '')).ok);
    await p.waitForFunction(old => App.state?.boot !== old && App.state?.arena?.packageMissing, before.boot);
    const broken = await state(p);
    assert.ok(broken.arena.canRecoverSource);
    assert.equal(broken.arena.session, id);
    assert.equal(broken.teams[0].score, 7);
    const retry = p.getByRole('button', { name: 'Відновити питання', exact: true });
    await retry.waitFor();
    await hall.locator('.pause').waitFor();
    const visible = await (await fetch(sim.base + api + 'public')).text();
    assert.doesNotMatch(visible, /canRecoverSource|Шевченко|Тільки для ведучого/);
    await shot(p, 'same-score-source-missing');
    const click = async () => {
      const response = p.waitForResponse(r => r.url().endsWith(api + 'cmd') && r.request().postDataJSON().op === 'session.recover');
      await retry.click();
      const res = await response;
      await idle(p);
      return [await res.json(), res.request().postDataJSON()];
    };
    const [rejected] = await click();
    assert.equal(rejected.err, 'source_unavailable');
    const unavailable = p.locator('#toasts .bad', { hasText: 'Інша версія не підійде.' });
    assert.equal(await unavailable.count(), 1);
    assert.equal((await state(p)).rev, broken.rev);
    assert.equal(fs.readFileSync(src, 'utf8'), 'damaged');
    assert.deepEqual(fs.readFileSync(log), history);
    assert.ok((await upload(p, original)).ok);
    const [ok, receipt] = await click();assert.ok(ok.ok);
    const restored = await state(p);
    assert.equal(restored.arena.session, id);assert.equal(restored.arena.q, 0);
    assert.equal(restored.arena.player, 1);assert.equal(restored.arena.timer.left, before.arena.timer.left);
    assert.equal(restored.arena.timer.running, false);assert.equal(restored.arena.technical, true);
    assert.equal(restored.teams[0].score, 7);assert.equal(restored.teams[1].score, 0);
    assert.equal(fs.readFileSync(src, 'utf8'), original);assert.deepEqual(fs.readFileSync(log), history);
    const replay = body => p.evaluate(body => BR.json('POST', 'cmd', body), body);
    assert.equal((await replay(receipt)).duplicate, true);
    assert.equal((await replay({ ...receipt, cid: 'late-host' })).err, 'stale');
    assert.equal((await state(p)).rev, restored.rev);
    assert.equal(await unavailable.count(), 0, 'previous failed attempt must not contradict a confirmed recovery');
    await shot(p, 'same-team-frozen-clock');
    assert.ok((await sim.post('/sim/reboot', '')).ok);
    await p.waitForFunction(old => App.state?.boot !== old && App.state?.arena?.technical, restored.boot);
    assert.equal((await state(p)).arena.timer.left, before.arena.timer.left);
    await operate(p, 'session.resume');
    await operate(p, 'judge', { q: 0, team: 1, ok: true });
    assert.deepEqual((await state(p)).teams.map(t => t.score), [7, 100]);
    assert.deepEqual(errors, []);
    console.log('PASS Chromium + C++/SHA-256: changed price refused, original restored from host, exact pause across 2 boots, stale/duplicate retry fenced, one verdict');
  } finally {
    if (browser) await browser.close();
    sim.stop();
  }
})().catch(e => { console.error(e); process.exitCode = 1; });
