// End-to-end scenario on the lamp simulator (real ControllerCore + OperatorApi):
// Android opens the round over its BLE command frames, the PC browser continues,
// the projector shows the same phase and score; operators disconnect and come
// back; repeated and stale verdicts never add points; the public API leaks nothing.
//
//   node e2e.cjs <lamp-sim binary> <web dir> <android driver cmd> <screens dir>
'use strict';
const { chromium } = require('playwright');
const { spawn, execFileSync } = require('child_process');
const fs = require('fs');
const path = require('path');

const [sim, webDir, driver, shots] = process.argv.slice(2);
const PORT = Number(process.env.BR_SIM_PORT || 18080), BASE = `http://127.0.0.1:${PORT}`;
fs.mkdirSync(shots, { recursive: true });
let failures = 0;
const check = (ok, what) => { console.log(`${ok ? 'PASS' : 'FAIL'} ${what}`); if (!ok) failures++; };
const sleep = ms => new Promise(r => setTimeout(r, ms));
const post = async (p, body, headers) => (await fetch(BASE + p, { method: 'POST', body, headers: Object.assign({ 'Content-Type': 'application/x-www-form-urlencoded' }, headers || {}) }));
const board = async () => (await fetch(BASE + '/sim/board')).json();
const pub = async () => (await fetch(BASE + '/arena/api/v2/public')).json();

// Android app: build the frame with the app's own MiniPacket and send it as a BLE write.
let serial = 0; // BleTransactions: host.serial increments for every written frame
const frame = (kind, team, b) => execFileSync('bash', ['-c', `${driver} ${kind} ${team} ${b.phase} ${b.team} ${b.token} ${b.generation} ${b.question} ${++serial}`]).toString().trim();
async function android(kind, team = 0) {
  const b = await board();
  const hex = frame(kind, team, b);
  const r = await (await post('/sim/android', 'hex=' + hex)).json();
  return { ok: r.ok, hex, board: b };
}

(async () => {
  const proc = spawn(sim, [String(PORT), webDir]);
  process.on('exit', () => proc.kill());
  const code = await new Promise((ok, fail) => {
    proc.stdout.on('data', d => { const m = /pairing code (\d{4})/.exec(String(d)); if (m) ok(m[1]); });
    setTimeout(() => fail(new Error('simulator did not start')), 5000);
  });
  console.log('simulator up');
  await post('/sim/setup', 'teams=5&n1=Леви&n2=Сокіл&n3=Ковчег&n4=Світло&n5=Маяк&answer=30&wait=20&max=10&auto=0&attempts=1');

  const browser = await chromium.launch({ executablePath: process.env.BR_CHROMIUM });
  const opCtx = await browser.newContext({ viewport: { width: 1600, height: 900 }, deviceScaleFactor: 2 });
  const prCtx = await browser.newContext({ viewport: { width: 1920, height: 1080 }, deviceScaleFactor: 1 });
  const op = await opCtx.newPage();
  const pr = await prCtx.newPage();
  const errors = [];
  for (const p of [op, pr]) { p.on('pageerror', e => errors.push(String(e))); p.on('console', m => { if (m.type() === 'error' && !/Failed to load resource/.test(m.text())) errors.push(m.text()); }); }
  await pr.goto(BASE + '/arena/public');
  await op.goto(BASE + '/arena?all');

  // 1. Pairing screen, wrong code rejected, right code admitted.
  await op.waitForSelector('#pairVeil.show');
  await op.waitForTimeout(700); await op.screenshot({ path: path.join(shots, '01_operator_pairing.png') });
  const wrong = String((Number(code) % 9000) + 1000 === Number(code) ? Number(code) + 1 : 1000 + (Number(code) + 1) % 9000).padStart(4, '0');
  const bad = await post('/arena/api/v2/pair', 'code=' + (code === '1234' ? '4321' : '1234'), { 'X-BrainRing': '1' });
  check(bad.status === 403, 'wrong pairing code is rejected');
  for (const [i, d] of [...code].entries()) await op.locator('#code input').nth(i).fill(d);
  await op.waitForFunction(() => !document.querySelector('#pairVeil').classList.contains('show'));
  check(true, 'operator console paired with the code shown in the app');
  await op.waitForFunction(() => document.querySelector('#phaseTitle').textContent.includes('Читання'));
  await sleep(500);
  await op.waitForTimeout(700); await op.screenshot({ path: path.join(shots, '02_operator_reading.png') });
  await pr.waitForTimeout(700); await pr.screenshot({ path: path.join(shots, '02_projector_reading.png') });

  // 2. Android opens the round (BLE frame from the app's own encoder).
  const opened = await android(0);
  check(opened.ok && (await board()).phase === 2, 'Android opens the buttons (phase OPEN on the lamp)');
  await op.waitForFunction(() => document.querySelector('#phaseTitle').textContent.includes('відкриті'));
  await sleep(1200);
  await op.waitForTimeout(700); await op.screenshot({ path: path.join(shots, '03_operator_open.png') });
  await pr.waitForTimeout(700); await pr.screenshot({ path: path.join(shots, '03_projector_open.png') });

  // 3. A radio button press: team 2 is first.
  await post('/sim/press', 'team=2');
  await post('/sim/press', 'team=4'); // later press queues
  const ans = await board();
  check(ans.phase === 3 && ans.team === 2, 'lamp arbitrates first press: team 2 answers, team 4 queued');
  await op.waitForFunction(() => document.querySelector('#phaseTitle').textContent === 'Сокіл');
  await pr.waitForFunction(() => document.querySelector('#headline').textContent === 'Сокіл');
  await sleep(2600);
  await op.waitForTimeout(700); await op.screenshot({ path: path.join(shots, '04_operator_answering.png') });
  await pr.waitForTimeout(700); await pr.screenshot({ path: path.join(shots, '04_projector_answering.png') });

  // Capture the operator's current view for a later replay.
  const before = await op.evaluate(() => ({ cid: sessionStorage.getItem('br.op.cid'), n: Number(sessionStorage.getItem('br.op.n') || 0), token: localStorage.getItem('br.op.token') }));
  const staleAndroid = await board();

  // 4. The PC continues the same round: verdict "correct".
  await op.click('button.act.ok');
  await op.waitForFunction(() => document.querySelector('#phaseTitle').textContent.includes('завершено'));
  let pubNow = await pub();
  let st = await (await fetch(BASE + '/arena/api/v2/state', { headers: { 'X-BR-Token': before.token } })).json();
  check(st.teams[1].score === 1 && st.phase === 'result', 'PC verdict: team 2 has 1 point, phase RESULT');
  check(pubNow.phase === 'result' && pubNow.tm === 2, 'projector shows the same phase and answering team');
  check(pubNow.scores === false && pubNow.teams.every(t => t.score === undefined), 'projector does not receive hidden scores');

  // 5. Replays never add points.
  const view = `g=${staleAndroid.generation}&q=${staleAndroid.question}&ph=3&tm=2&tk=${staleAndroid.token}`;
  const hdr = { 'X-BrainRing': '1', 'X-BR-Token': before.token };
  const dup = await (await post('/arena/api/v2/cmd', `cid=${before.cid}&n=${before.n + 1}&op=correct&${view}`, hdr)).json();
  check(dup.res === 'duplicate' && dup.state.teams[1].score === 1, 'same command retried (lost reply): duplicate, score unchanged');
  const stale = await (await post('/arena/api/v2/cmd', `cid=${before.cid}&n=${before.n + 2}&op=correct&${view}`, hdr)).json();
  check(stale.res === 'stale' && stale.state.teams[1].score === 1, 'new request with the old view: stale, score unchanged');
  // The app's earlier verdict, as a BLE retransmission (same serial) and as a new write (fresh serial).
  const lastFrame = frame(0, 0, { phase: 3, team: 2, token: staleAndroid.token, generation: staleAndroid.generation, question: staleAndroid.question });
  const retransmit = await (await post('/sim/android', 'hex=' + lastFrame)).json();
  const again = await (await post('/sim/android', 'hex=' + lastFrame)).json();
  const fresh = await (await post('/sim/android', 'hex=' + frame(0, 0, { phase: 3, team: 2, token: staleAndroid.token, generation: staleAndroid.generation, question: staleAndroid.question }))).json();
  st = (await (await post('/arena/api/v2/cmd', `cid=${before.cid}&n=${before.n + 3}&op=show_scores`, hdr)).json()).state;
  check(fresh.ok === false && st.teams[1].score === 1 && st.phase === 'result', 'Android sends the old verdict as a new command: lamp rejects it (stale view), score unchanged');
  check(retransmit.ok === false && again.ok === false && st.teams[1].score === 1, 'a rejected frame stays rejected when retransmitted');
  await sleep(700);
  await op.waitForTimeout(700); await op.screenshot({ path: path.join(shots, '05_operator_result.png') });
  await pr.waitForTimeout(700); await pr.screenshot({ path: path.join(shots, '05_projector_result_scores.png') });

  // 6. Both controllers drop. The game continues on the lamp.
  await post('/sim/android/link', 'on=0');
  await op.close();
  await sleep(300);
  check((await board()).phase === 4, 'lamp keeps the game with no controller connected');
  // Next question from the physical/Android side after reconnect.
  await post('/sim/android/link', 'on=1');
  const next = await android(0);
  check(next.ok && (await board()).question === 2, 'Android reconnects and moves to question 2');
  const resent = await (await post('/sim/android', 'hex=' + next.hex)).json();
  const afterResend = await board();
  check(resent.ok && afterResend.question === 2 && afterResend.phase === 0, 'BLE retransmission of an accepted frame is acknowledged and not applied twice');

  // 7. A different computer joins later: new pairing, same game, no reset.
  const op2Ctx = await browser.newContext({ viewport: { width: 1600, height: 900 }, deviceScaleFactor: 2 });
  const op2 = await op2Ctx.newPage();
  op2.on('pageerror', e => errors.push(String(e))); op2.on('console', m => { if (m.type() === 'error' && !/Failed to load resource/.test(m.text())) errors.push(m.text()); });
  await op2.goto(BASE + '/arena?all');
  await op2.waitForSelector('#pairVeil.show');
  for (const [i, d] of [...code].entries()) await op2.locator('#code input').nth(i).fill(d);
  await op2.waitForFunction(() => !document.querySelector('#pairVeil').classList.contains('show'));
  await op2.waitForFunction(() => document.querySelector('#question').textContent.includes('Питання 2'));
  const score2 = await op2.locator('.team').nth(1).locator('.sc').textContent();
  check(score2.trim() === '1', 'second PC sees question 2 and the preserved score (no reset)');

  // Wrong answer path with the queue, then overtime display.
  await op2.click('button.act.primary'); // open
  await op2.waitForFunction(() => document.querySelector('#phaseTitle').textContent.includes('відкриті'));
  await post('/sim/press', 'team=3'); await post('/sim/press', 'team=1');
  await op2.waitForFunction(() => document.querySelector('#phaseTitle').textContent === 'Ковчег');
  await op2.click('button.act.bad'); // wrong -> next in queue answers
  await op2.waitForFunction(() => document.querySelector('#phaseTitle').textContent === 'Леви');
  st = await (await fetch(BASE + '/arena/api/v2/state', { headers: { 'X-BR-Token': await op2.evaluate(() => localStorage.getItem('br.op.token')) } })).json();
  check(st.tm === 1 && st.teams[2].attempts === 1, 'wrong verdict: queued team 1 answers next, team 3 used its attempt');
  await sleep(1500);
  await op2.waitForTimeout(700); await op2.screenshot({ path: path.join(shots, '06_operator_queue_after_wrong.png') });
  await pr.waitForTimeout(700); await pr.screenshot({ path: path.join(shots, '06_projector_answering_team1.png') });
  await op2.click('button.act.ok');
  await op2.waitForFunction(() => document.querySelector('#phaseTitle').textContent.includes('завершено'));

  // 8. Lamp reboot (RAM API state lost): the operator re-pairs; game is kept.
  const oldBoot = await op2.evaluate(() => state.boot);
  await post('/sim/reboot', '');
  await op2.waitForFunction(() => document.querySelector('#pairVeil').classList.contains('show'), null, { timeout: 5000 });
  check(true, 'after lamp restart the console asks to pair again (sessions are not persisted)');
  for (const [i, d] of [...code].entries()) await op2.locator('#code input').nth(i).fill(d);
  await op2.waitForFunction(() => !document.querySelector('#pairVeil').classList.contains('show'));

  // Pairing hides the veil before the first post-boot state is applied.
  // Buttons correctly refuse to act while the old snapshot is still on screen.
  await op2.waitForFunction(boot => lastOk && state?.boot !== boot && !busy, oldBoot);
  // 9. Finish: final podium on the projector.
  check(!(await op2.locator('button.act', { hasText: 'Завершити гру' }).count()), 'finish is kept away from the verdict buttons');
  await op2.click('#finish');
  await op2.waitForFunction(() => document.querySelector('#askVeil').classList.contains('show'));
  await op2.mouse.click(20, 20); // a click outside must not close or confirm
  check(await op2.evaluate(() => document.querySelector('#askVeil').classList.contains('show')), 'confirmation dialog stays open on an outside click');
  await sleep(300);
  await op2.waitForTimeout(700); await op2.screenshot({ path: path.join(shots, '07_operator_confirm_finish.png') });
  await op2.click('#askYes');
  await pr.waitForFunction(() => !document.querySelector('#podium').classList.contains('hidden'));
  { const golds = await pr.evaluate(() => [...document.querySelectorAll('#podium .place')].map(e => e.className + ':' + e.querySelector('.blk').textContent));
    const scores = await pr.evaluate(async () => (await (await fetch('/arena/api/v2/public')).json()).teams.map(t => t.score).sort((a, b) => b - a));
    const tied = scores.filter(x => x === scores[0]).length;
    check(golds.filter(g => g.startsWith('place p1')).length === Math.min(tied, 3), 'tied winners get equal gold cards: ' + golds.join(' '));
  }
  await sleep(800);
  await op2.waitForTimeout(700); await op2.screenshot({ path: path.join(shots, '07_operator_final.png') });
  await pr.waitForTimeout(3200); await pr.screenshot({ path: path.join(shots, '07_projector_final.png') });
  pubNow = await pub();
  check(pubNow.phase === 'final' && pubNow.teams.find(t => t.i === 1).score === 1 && pubNow.teams.find(t => t.i === 2).score === 1, 'final: projector shows the authoritative scores');

  // 10. Public API never carries private fields.
  const raw = JSON.stringify(await pub());
  check(!/"(queue|attempts|falseStarts|rules|g|tk|eligible|undo|token)"/.test(raw), 'public API has no queue/attempts/rules/revision/token fields');
  const noAuth = await fetch(BASE + '/arena/api/v2/state');
  check(noAuth.status === 401, 'operator state requires pairing');
  const csrf = await post('/arena/api/v2/cmd', 'cid=x&n=1&op=restart');
  check(csrf.status === 403, 'command without the BrainRing header (cross-site form) is refused');

  // Projector: lamp mode / pause view.
  check(errors.length === 0, 'no JavaScript errors in console or projector' + (errors.length ? ': ' + errors.join(' | ') : ''));
  await browser.close();
  proc.kill();
  console.log(failures ? `E2E: ${failures} check(s) FAILED` : 'E2E: all checks passed');
  process.exit(failures ? 1 : 0);
})().catch(e => { console.error(e); process.exit(2); });
