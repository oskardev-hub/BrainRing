'use strict';
// Long game on the simulator: the pult (laptop), the hall screen and a phone
// pult are open at once and poll the lamp the whole time. Many questions with
// button presses, right and wrong verdicts, «Ніхто не відповів», a lamp restart
// in the middle of an open question and a hall reload. At the end the lamp's
// score must equal the verdicts that the pult confirmed: no lost or doubled points.
// Prints latency (median / p95 / max / count) for commands and for press -> pult.
//   node tools/lamp-sim/web_long_run.cjs SIM_BIN FW_DIR [ROUNDS]
// Simulator timing only (loopback, no Wi‑Fi, no ESP32 CPU): not a hardware measurement.
const assert = require('node:assert/strict');
const { chromium } = require('playwright');
const { startSim, watch, login, sleep } = require('./web_sim.cjs');
const stats = list => {
  const s = [...list].sort((a, b) => a - b), at = p => s[Math.min(s.length - 1, Math.floor(p * s.length))];
  return s.length ? `median ${at(0.5).toFixed(0)} ms, p95 ${at(0.95).toFixed(0)} ms, max ${s[s.length - 1].toFixed(0)} ms, count ${s.length}` : 'none';
};
(async () => {
  const [bin, fw, roundsArg] = process.argv.slice(2);
  const rounds = Math.max(10, Math.min(198, Number(roundsArg || process.env.BR_LONG_ROUNDS || 120)));
  const names = ['Леви', 'Сокіл', 'Ковчег', 'Світло'];
  // The real lamp login (phone approval): it survives a lamp restart, the old 4-digit code does not.
  const sim = await startSim(bin, fw, 'teams=4&' + names.map((n, i) => `n${i + 1}=${n}`).join('&'), 'browser');
  const browser = await chromium.launch({ executablePath: process.env.BR_CHROMIUM }), errors = [];
  const started = Date.now(); let where = 'start', pultRef = null;
  try {
    const ctx = await browser.newContext({ viewport: { width: 1440, height: 900 } });
    const pult = await ctx.newPage(); watch(pult, errors, 'pult');
    await login(pult, sim);
    let hall = await ctx.newPage(); watch(hall, errors, 'hall');
    await hall.goto(sim.base + '/arena/scenarios/public');
    const phoneCtx = await browser.newContext({ viewport: { width: 390, height: 844 }, isMobile: true, hasTouch: true });
    const phone = await phoneCtx.newPage(); watch(phone, errors, 'phone');
    await login(phone, sim);
    // Every command the pult sends: round-trip time and result.
    await pult.evaluate(() => {
      window.__cmd = [];
      const original = BR.cmd.bind(BR);
      BR.cmd = async (op, args) => { const t = performance.now(); const r = await original(op, args); window.__cmd.push({ op, ms: performance.now() - t, ok: !!r.ok, err: r.err || '' }); return r; };
    });
    await pult.locator('.game-card.quick button.primary').click();
    await pult.locator('#dock button.primary', { hasText: 'Відкрити кнопки' }).waitFor({ timeout: 8000 });

    const expected = [0, 0, 0, 0], pressToPult = [], pressToHall = [];
    let rng = 12345; const rand = n => { rng = (rng * 1103515245 + 12345) & 0x7fffffff; return (rng >>> 16) % n; };
    let restarted = false, hallReloaded = false, nobody = 0, wrong = 0;
    const primary = pult.locator('#dock button.primary');
    // The pult ignores a click while the previous command is still in flight (body.command-pending).
    const idle = () => pult.waitForFunction(() => !document.body.classList.contains('command-pending') && !App.busy, null, { timeout: 8000 });
    pultRef = pult;
    for (let round = 1; round <= rounds; round++) {
      where = 'round ' + round;
      // Next question until the buttons can be opened.
      for (let guard = 0; guard < 6; guard++) {
        await idle();
        if (await pult.evaluate(() => App.state.arena.phase === 'open')) break;
        const label = (await primary.textContent({ timeout: 8000 })).trim();
        if (label.startsWith('Відкрити кнопки')) { await idle(); await primary.click(); break; }
        await idle(); await primary.click(); await sleep(60);
      }
      await hall.locator('.call', { hasText: 'Тисніть' }).waitFor({ timeout: 8000 });
      if (round === Math.floor(rounds / 2) && !restarted) {
        // Power cut while the buttons are open: the lamp comes back with the game.
        const saved = await pult.evaluate(() => ({ boot: App.state.boot, session: App.state.arena.session, q: App.state.arena.q }));
        assert.ok((await sim.post('/sim/reboot', '')).ok);
        await Promise.all([pult, phone].map(page => page.waitForFunction(saved =>
          App.state?.boot !== saved.boot && App.state?.arena?.session === saved.session &&
          App.state.arena.q === saved.q && App.state.arena.technical && App.state.arena.paused,
        saved, { timeout: 8000 })));
        await hall.locator('.pause').waitFor({ timeout: 8000 });
        assert.equal((await (await sim.post('/sim/press', 'team=1')).json()).result, -1);
        await pult.locator('#banners button.primary').click();
        await pult.waitForFunction(() => !App.busy && !App.state.arena.paused && App.state.arena.phase === 'open', null, { timeout: 8000 });
        await hall.locator('.call', { hasText: 'Тисніть' }).waitFor({ timeout: 8000 });
        restarted = true;
      }
      if (round === Math.floor(rounds / 3) && !hallReloaded) { await hall.reload(); hallReloaded = true; }
      if (rand(10) === 0) { // nobody presses
        await idle(); await pult.getByRole('button', { name: 'Ніхто не відповів' }).first().click({ timeout: 8000 });
        nobody++; await sleep(40); continue;
      }
      const team = rand(4);
      const t0 = Date.now(); // before the press request: includes the radio-to-HTTP hop of the simulator
      const pressed = await (await sim.post('/sim/press', 'team=' + (team + 1))).json();
      if (pressed.result !== 1) throw Error(`press of ${names[team]} not taken (${JSON.stringify(pressed)}), lamp state ` + JSON.stringify(await pult.evaluate(() => { const a = App.state.arena; return { phase: a.phase, q: a.q, timer: a.timer, rules: a.rules, teams: App.state.teams.map(t => [t.name, t.eligible, t.active, t.blocked]) }; })));
      // Measured inside each page (10 ms checks) on the shared wall clock.
      const [atPult, atHall] = await Promise.all([
        pult.waitForFunction(n => { const w = document.querySelector('#dock .who'); return w && w.textContent.includes(n) && Date.now(); }, names[team], { polling: 10, timeout: 8000 }).then(h => h.jsonValue()),
        hall.waitForFunction(n => { const f = document.querySelector('.floor'); return f && f.textContent.includes(n) && Date.now(); }, names[team], { polling: 10, timeout: 8000 }).then(h => h.jsonValue())
      ]);
      pressToPult.push(atPult - t0); pressToHall.push(atHall - t0);
      if (rand(5) === 0) {
        await idle(); await pult.locator('#dock button.bad').click(); wrong++;
        // Default quick rules: no penalty, the question stays open for the others.
        await pult.locator('#dock .who', { hasText: names[team] }).waitFor({ state: 'detached', timeout: 8000 });
        await idle(); await pult.getByRole('button', { name: 'Ніхто не відповів' }).first().click({ timeout: 8000 });
      } else {
        await idle(); await pult.locator('#dock button.ok').click();
        expected[team]++;
      }
      await sleep(40);
    }
    // The lamp cannot write its flash for one question: the host is told, the game goes on,
    // and the warning disappears once a save succeeds again.
    where = 'storage fault';
    await sim.post('/sim/storage', 'fail=1');
    for (let guard = 0; guard < 6; guard++) {
      await idle();
      if (await pult.evaluate(() => App.state.arena.phase === 'open')) break;
      await primary.click(); await sleep(60);
    }
    await pult.locator('.banner.bad', { hasText: 'не змогла зберегти' }).waitFor({ timeout: 8000 });
    assert.equal((await (await sim.post('/sim/press', 'team=3')).json()).result, 1);
    await pult.locator('#dock button.ok').waitFor({ timeout: 8000 });
    await idle(); await pult.locator('#dock button.ok').click(); expected[2]++;
    await sim.post('/sim/storage', 'fail=0');
    await idle(); await primary.click(); // next question: a successful save
    await pult.locator('.banner.bad', { hasText: 'не змогла зберегти' }).waitFor({ state: 'detached', timeout: 8000 });

    // Laptop and phone judge the same answer at the same moment: one point, never two.
    where = 'double verdict';
    for (let guard = 0; guard < 6; guard++) {
      await idle();
      if (await pult.evaluate(() => App.state.arena.phase === 'open')) break;
      await primary.click(); await sleep(60);
    }
    const before = await (await sim.post('/sim/press', 'team=2')).json();
    assert.equal(before.result, 1);
    await pult.locator('#dock button.ok').waitFor({ timeout: 8000 });
    await phone.waitForFunction(() => App.state && App.state.arena.phase === 'answer', null, { timeout: 8000 });
    const both = await Promise.all([pult, phone].map(page => page.evaluate(() => {
      const a = App.state.arena; return BR.cmd('judge', Object.assign({ q: a.q, team: a.player, ok: true }, scopeOf(App.state)));
    })));
    assert.equal(both.filter(r => r.ok).length, 1, 'exactly one of the two verdicts is accepted: ' + JSON.stringify(both));
    const refused = both.find(r => !r.ok);
    assert.ok(['stale', 'conflict', 'phase', 'busy'].includes(refused.err) || /stale|conflict/.test(JSON.stringify(refused)), 'the second verdict is refused as out of date: ' + JSON.stringify(refused));
    expected[1]++;
    await sleep(800);
    // Two extra questions exercise persistence and concurrent judging. Verify
    // the controller directly, independently of each client's cached state.
    const live = await pult.evaluate(() => BR.json('GET', 'state'));
    assert.equal(live.arena.q, rounds + 1, 'all questions reached in order');
    const lamp = live.teams.map(t => t.score);
    assert.deepEqual(await pult.evaluate(() => App.state.teams.slice(0, 4).map(t => t.score)), expected);
    assert.deepEqual(lamp.slice(0, 4), expected, 'lamp score equals the confirmed verdicts');
    const hallScores = await hall.evaluate(() => [...document.querySelectorAll('.scores .team')].map(e => ({
      name: e.textContent, score: e.querySelector('span')?.textContent
    })));
    for (const [i, n] of names.entries()) assert.ok(hallScores.some(t => t.name.includes(n) && t.score === String(expected[i])), `hall shows ${n} ${expected[i]}`);
    const phoneScores = await phone.evaluate(() => App.state && App.state.teams.map(t => t.score));
    assert.deepEqual(phoneScores.slice(0, 4), expected, 'phone pult shows the same score');
    const cmds = await pult.evaluate(() => window.__cmd);
    const failed = cmds.filter(c => !c.ok && c.op !== 'judge');
    assert.equal(failed.length, 0, 'every pult command accepted: ' + JSON.stringify(failed.slice(0, 5)));
    assert.deepEqual(errors, []);
    const minutes = ((Date.now() - started) / 60000).toFixed(1);
    console.log(`PASS web_long_run: ${rounds} regular + 2 fault scenarios in ${minutes} min, ${cmds.length} commands, ${wrong} wrong answers, ${nobody} without presses, lamp restart mid-question, hall reload, failed flash writes, double verdict; score ${expected.join('/')} matches on lamp, hall and phone`);
    console.log('  command round-trip: ' + stats(cmds.map(c => c.ms)));
    console.log('  press -> pult shows team: ' + stats(pressToPult));
    console.log('  press -> hall shows team: ' + stats(pressToHall));
    console.log('  (adaptive polling during open capture; simulator only)');
  } catch (e) {
    let dock = ''; try { dock = pultRef ? await pultRef.evaluate(() => document.getElementById('dock').innerText + ' | phase=' + (App.state && App.state.arena && App.state.arena.phase) + ' cmds=' + JSON.stringify((window.__cmd || []).slice(-6)) + ' lastOkAgo=' + (Date.now() - App.lastOk) + ' rev=' + App.rev + ' stateRev=' + (App.state && App.state.rev) + ' polling=' + !!App.polling + ' toasts=' + [...document.querySelectorAll('.toast')].map(t => t.textContent).join(';')) : ''; } catch (x) { /* closed */ }
    try { const fresh = await pultRef.evaluate(async () => { const r = await BR.json('GET', 'state'); return { rev: r.rev, phase: r.arena && r.arena.phase, player: r.arena && r.arena.player }; }); dock += ' LAMP NOW ' + JSON.stringify(fresh); } catch (x) { /* closed */ }
    console.error('FAIL web_long_run at ' + where + ' dock: ' + dock + '\n', e && e.stack || e, '\n--- page errors:', errors, '\n--- sim log:', sim.log().slice(-2000));
    process.exitCode = 1;
  } finally {
    await browser.close(); sim.stop();
  }
})();
