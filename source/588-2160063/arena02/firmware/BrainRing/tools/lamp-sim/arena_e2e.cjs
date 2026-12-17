// Full Bible Arena tournament on the lamp simulator, driven through the real
// operator pages: a PC console and a second (phone-sized) console take turns,
// the projector page follows; a reload, a lamp restart and repeated commands
// must not change the score twice; the projector never shows hidden data.
// Afterwards the classic game must work as before.
//
//   node arena_e2e.cjs <lamp-sim binary> <web dir> <screens dir>
'use strict';
const { chromium } = require('playwright');
const { spawn } = require('child_process');
const fs = require('fs');
const path = require('path');

const [sim, webDir, shots] = process.argv.slice(2);
const PORT = Number(process.env.BR_SIM_PORT || 18090), BASE = `http://127.0.0.1:${PORT}`;
fs.mkdirSync(shots, { recursive: true });
let failures = 0, shot = 0, proc = null, lastStep = 'setup';
const check = (ok, what) => { console.log(`${ok ? 'PASS' : 'FAIL'} ${what}`); if (!ok) failures++; };
const sleep = ms => new Promise(r => setTimeout(r, ms));
const post = async (p, body, headers) => fetch(BASE + p, { method: 'POST', body, headers: Object.assign({ 'Content-Type': 'application/x-www-form-urlencoded' }, headers || {}) });
const pub = async () => (await fetch(BASE + '/arena/api/v2/public')).json();
const snap = async (page, name) => { if (process.env.BR_NO_SCREENSHOTS) return; await page.waitForTimeout(450); await page.screenshot({ path: path.join(shots, String(++shot).padStart(2, '0') + '_' + name + '.png') }); };

(async () => {
  proc = spawn(sim, [String(PORT), webDir], { stdio: ['ignore', 'pipe', 'inherit'] });
  const code = await new Promise((ok, fail) => {
    proc.stdout.on('data', d => { const m = /pairing code (\d{4})/.exec(String(d)); if (m) ok(m[1]); });
    setTimeout(() => fail(new Error('simulator did not start')), 15000).unref();
  });
  const browser = await chromium.launch({ executablePath: process.env.BR_CHROMIUM });
  const pc = await (await browser.newContext({ viewport: { width: 1500, height: 960 } })).newPage();
  const phone = await (await browser.newContext({ viewport: { width: 412, height: 900 }, isMobile: true, hasTouch: true })).newPage();
  const hall = await (await browser.newContext({ viewport: { width: 1600, height: 900 } })).newPage();
  for (const p of [pc, phone, hall]) p.on('pageerror', e => check(false, 'page error: ' + e.message));

  async function pair(page) {
    await page.goto(BASE + '/arena?all');
    await page.waitForSelector('#pairVeil.show');
    for (const [i, d] of [...code].entries()) await page.locator('#code input').nth(i).fill(d);
    await page.waitForFunction(() => !document.querySelector('#pairVeil').classList.contains('show') && state);
  }
  await pair(pc); await pair(phone);
  await hall.goto(BASE + '/arena/public');
  check(true, 'PC and phone consoles paired');

  const st = page => page.evaluate(() => state);
  const headers = page => page.evaluate(() => ({
    'X-BrainRing': '1', 'X-BR-Token': localStorage.getItem('br.op.token'),
  }));
  const waitForPhase = (page, phase) =>
    page.waitForFunction(phase => state?.phase === phase, phase, { polling: 100 });
  const press = async (page, team) => {
    const reply = await post('/sim/press', 'team=' + team);
    const { result } = await reply.json();
    if (!reply.ok || result !== 1) {
      const board = await pub();
      throw Error('Lamp rejected team ' + team + ' in phase ' + board.phase + ' (' + result + ')');
    }
    await waitForPhase(page, 'answering');
  };
  let token = await pc.evaluate(() => localStorage.getItem('br.op.token'));
  const hdr = { 'X-BrainRing': '1', 'X-BR-Token': token };
  // After a lamp restart sessions are gone (by design): each console pairs again.
  async function repair(page) {
    await page.waitForFunction(() => document.querySelector('#pairVeil').classList.contains('show'), null, { timeout: 5000 });
    for (const [i, d] of [...code].entries()) await page.locator('#code input').nth(i).fill(d);
    await page.waitForFunction(() => !document.querySelector('#pairVeil').classList.contains('show') && typeof state !== 'undefined' && state && state.arena);
  }
  const api = async () => (await fetch(BASE + '/arena/api/v2/state', { headers: hdr })).json();
  const settle = async (page, before) => {
    for (let i = 0; i < 60; i++) {
      const s = await st(page);
      const a = s && s.arena ? s.arena.ar : -1, b = before && before.arena ? before.arena.ar : -1;
      if (!before || a !== b || s.phase !== before.phase || s.g !== before.g || !!s.arena !== !!before.arena) return s;
      await sleep(50);
    }
    return st(page);
  };
  // Click a console button; confirm its dialog; wait until the lamp state changed.
  async function click(page, selector) {
    const response = page.waitForResponse(r =>
      r.url() === BASE + '/arena/api/v2/cmd' && r.request().method() === 'POST');
    await page.locator(selector).first().click();
    if (await page.locator('#askVeil.show').count()) await page.click('#askYes');
    const result = await (await response).json();
    if (result.res !== 'accepted') throw Error(selector + ': lamp returned ' + result.res);
    await page.waitForFunction(() => !busy, null, { polling: 100 });
    return result.state;
  }
  const op = (page, name) => click(page, `#actions button[data-op="${name}"]:not([disabled])`);
  const panel = (page, text, scope = '#apanel') => click(page, `${scope} button:has-text("${text}")`);

  // ------------------------------------------------------------ preparation
  let s = await click(pc, '#arenaBtn');
  check(s.arena && s.arena.stage === 'setup', 'tournament mode entered from the PC console');
  await phone.waitForFunction(() => state.arena && state.arena.stage === 'setup');
  check(true, 'phone console sees the same setup');
  s = await panel(pc, '4', '#apanel .arow2');
  check(s.teams.length === 4, 'four teams, as in the stream');
  const names = ['Діти грому', 'Еклезіасти', '5.45', 'Тетелестай'], colors = ['#ffd21f', '#e2332b', '#ff8a1f', '#2f6bff'];
  for (let i = 0; i < 4; i++) {
    const row = pc.locator('#apanel .alist').first().locator('.aline').nth(i);
    await row.locator('input').first().fill(names[i]);
    await row.locator('input[type=color]').fill(colors[i]);
    const before = await st(pc);
    await row.locator('button:has-text("Зберегти")').click();
    await settle(pc, before);
  }
  s = await st(pc);
  check(s.teams.map(t => t.name).join('|') === names.join('|'), 'team names saved on the lamp (UTF-8)');
  // Short timers for the simulator run; the rest stays as in the stream.
  await pc.locator('#apanel details:not([open]) summary').evaluateAll(list => list.forEach(x => x.click()));
  const rules = pc.locator('#apanel .agrid2');
  await rules.locator('label:has-text("письмове") input').fill('5');
  await rules.locator('label:has-text("список") input').fill('5');
  s = await panel(pc, 'Зберегти правила');
  check(s.arena.rules.writeSeconds === 5 && s.arena.rules.auctionSeconds === 5 && s.arena.rules.cardPrice === 300, 'rules saved (short write/auction timers for the simulator)');
  await snap(pc, 'console_setup');
  s = await op(pc, 'a_start');
  check(s.arena.stage === 'board' && s.teams.every(t => t.score === 0), 'tournament started on the board');
  await snap(hall, 'hall_board');

  // ------------------------------------------------------------ rounds 1..9
  const scoreOf = s => s.teams.map(t => t.score);
  let q = 0, reloaded = false, rebooted = false, guardUsed = false, pastorUsed = false, bought = false, dupChecked = false;
  const hiddenLeaks = [];
  while (true) {
    s = await api();
    const A = s.arena;
    lastStep = 'question ' + (q + 1) + ', tournament stage ' + A.stage;
    if (A.stage === 'done' || A.stage === 'break') {
      if (A.stage === 'break') {
        check(true, 'break after round ' + A.rules.breakAfter);
        await snap(hall, 'hall_break');
        if (!bought) { /* second shop */ }
        await op(pc, 'a_next'); continue;
      }
      if (A.auction) break;
      await op(q % 2 ? phone : pc, 'a_next'); continue;
    }
    if (A.stage === 'stakes') break;
    if (A.stage !== 'board') throw new Error('unexpected stage ' + A.stage);
    const page = q % 2 ? phone : pc; // consoles take turns
    await page.waitForFunction(ar => state.arena && state.arena.ar === ar, A.ar);
    // Card shop after rounds 3 and 5.
    if (A.shop && !bought) {
      const before = scoreOf(s);
      const rich = s.teams.findIndex(t => t.score >= 300);
      if (rich >= 0) {
        const row = pc.locator('#apanel .alist').last().locator('.aline').nth(rich);
        const b0 = await st(pc);
        await row.locator('button:has-text("Купити картку")').click();
        await pc.click('#askYes'); s = await settle(pc, b0);
        check(s.teams[rich].score === before[rich] - 300, 'card bought for 300 points');
        const p = await pub();
        check(JSON.stringify(p).indexOf('"hand"') < 0 && JSON.stringify(p).indexOf('"deck"') < 0, 'projector does not see which card was drawn');
        bought = true;
        const hand = s.arena.teams[rich].hand;
        if (hand[0]) { // Holy Guard: block the leader for two questions
          const target = s.teams.map((t, i) => ({ t, i })).filter(x => x.i !== rich).sort((a, b) => b.t.score - a.t.score)[0].i;
          await pc.waitForSelector('#apanel button:has-text("Свята варта")');
          await row.locator('button:has-text("Свята варта")').click();
          const b1 = await st(pc);
          await pc.click(`#stageRow button:has-text("${names[target]}")`);
          s = await settle(pc, b1);
          check(s.arena.blocked.length === 0 && s.arena.guarded.includes(target + 1), 'Holy Guard announced on the board');
          await snap(hall, 'hall_card_guard');
          guardUsed = target + 1;
        } else {
          const label = hand[1] ? 'Подвоєння' : 'Пастор на арену';
          await row.locator(`button:has-text("${label}")`).click();
          const b1 = await st(pc); await pc.click('#askYes'); s = await settle(pc, b1);
          check(s.arena.event && s.arena.event.kind === 'used', 'card used: ' + label);
        }
      }
    }
    // Pick the first free cell of the current block.
    s = await click(page, '#apanel .agrid .acell:not([disabled])');
    const cur = s.arena.cur;
    q++;
    if (q === 2) await snap(hall, 'hall_question');
    if (s.arena.stage === 'live') {
      const blocked = s.arena.blocked;
      const free = [1, 2, 3, 4].filter(t => !blocked.includes(t));
      if (guardUsed && s.arena.guarded.includes(guardUsed)) check(blocked.includes(guardUsed), 'guarded team cannot answer question ' + q);
      if (cur.kind === 'ladder' && q === 1) {
        s = await op(page, 'a_hint');
        check(s.arena.cur.level === 1 && s.arena.cur.value === 300, 'ladder: second hint costs 300');
        cur.value = s.arena.cur.value;
      }
      lastStep = 'question ' + q + ', opening buttons';
      const opened = await op(page, 'open');
      if (opened.phase !== 'open') throw Error('Expected open buttons; got ' + opened.phase);
      const first = free[q % free.length], second = free[(q + 1) % free.length];
      if (q === 3) { // false start case is in the C++ test; here: wrong, then another team right
        await press(page, first);
        s = await op(page, 'wrong');
        await waitForPhase(page, 'open');
        await press(page, second);
        const before = scoreOf(await api());
        s = await op(page, 'correct');
        check(s.teams[second - 1].score - before[second - 1] === cur.value && s.teams[first - 1].score === before[first - 1], 'wrong answer: no penalty; next team scores ' + cur.value);
      } else if (q === 6 && !pastorUsed) {
        lastStep = 'question ' + q + ', team ' + first + ' presses';
        await press(page, first);
        s = await op(page, 'a_pastor');
        check(s.arena.teams[first - 1].pastorUsed && s.left > 25000, 'mentor help: 30 s to answer');
        await snap(page, 'console_pastor');
        const before = scoreOf(await api());
        s = await op(page, 'correct');
        check(s.teams[first - 1].score - before[first - 1] === cur.value, 'answer with mentor scores');
        pastorUsed = true;
      } else if (q === 9) { // nobody presses
        s = await op(page, 'a_close');
        check(s.arena.stage === 'done' && s.arena.result.code === 2, 'nobody answered: question closed without points');
      } else {
        lastStep = 'question ' + q + ', team ' + first + ' presses';
        await press(page, first);
        if (q === 2) await snap(hall, 'hall_answering');
        const before = scoreOf(await api());
        if (!dupChecked) {
          // A retry of the same command (same console id and number) must not score twice.
          const v = await page.evaluate(() => ({ g: state.g, q: state.q, ph: state.ph, tm: state.tm, tk: state.tk, cid: sessionStorage.getItem('br.op.cid'), n: Number(sessionStorage.getItem('br.op.n')) + 1 }));
          await page.evaluate(n => sessionStorage.setItem('br.op.n', String(n)), v.n);
          const body = `cid=${v.cid}&n=${v.n}&op=correct&g=${v.g}&q=${v.q}&ph=${v.ph}&tm=${v.tm}&tk=${v.tk}`;
          const r1 = await (await post('/arena/api/v2/cmd', body, hdr)).json();
          const r2 = await (await post('/arena/api/v2/cmd', body, hdr)).json();
          s = await api();
          console.log('  retry results', r1.res, r2.res);
          console.log('  delta', s.teams[first - 1].score - before[first - 1], cur.value, s.arena.result && JSON.stringify(s.arena.result));
          check(r1.res === 'accepted' && r2.res === 'duplicate' && s.teams[first - 1].score - before[first - 1] === cur.value, 'repeated verdict counted once (accepted, then duplicate)');
          const otherPage = page === pc ? phone : pc;
          const other = await otherPage.evaluate(() => {
            const n = Number(sessionStorage.getItem('br.op.n')) + 1;
            sessionStorage.setItem('br.op.n', String(n));
            return { cid: sessionStorage.getItem('br.op.cid'), n };
          });
          const stale = new URLSearchParams(body);
          stale.set('cid', other.cid);
          stale.set('n', String(other.n));
          const r3 = await (await post('/arena/api/v2/cmd', stale.toString(), await headers(otherPage))).json();
          check((r3.res === 'stale' || r3.res === 'invalid') && (await api()).teams[first - 1].score === s.teams[first - 1].score, 'same verdict from the other console is rejected (' + r3.res + ')');
          dupChecked = true;
        } else {
          s = await op(page, 'correct');
          const mult = s.arena.result && s.arena.result.teams[0] ? s.arena.result.teams[0].d / cur.value : 1;
          check(s.teams[first - 1].score - before[first - 1] === cur.value * mult, `q${q} ${cur.name}: +${cur.value * mult} to ${names[first - 1]}`);
        }
      }
    } else { // written question
      s = await op(page, 'a_wstart');
      check(s.arena.timer && s.arena.timer.kind === 'write', 'written timer started (' + cur.name + ')');
      const rows = page.locator('#apanel .alist').first().locator('.aline');
      const free = [0, 1, 2, 3].filter(i => !s.arena.blocked.includes(i + 1));
      const before = scoreOf(s);
      if (cur.kind === 'closest') {
        const answers = [120, 150, 90, 150];
        for (const i of free) {
          if (i === 2 && q % 2) { const b = await st(page); await rows.nth(i).locator('button:has-text("Пізно")').click(); await settle(page, b); continue; }
          const b = await st(page);
          await rows.nth(i).locator('input[type=number]').fill(String(answers[i]));
          await rows.nth(i).locator('button:has-text("Записати")').click(); await settle(page, b);
        }
        const pj = await pub(), p = JSON.stringify(pj);
        const leak = !!pj.arena.teams || /"entry"|"answer"|"value":(120|150|90)\b/.test(p);
        if (leak) console.log('  public:', JSON.stringify(pj.arena).slice(0, 600));
        check(!leak, 'projector does not show written answers');
        await page.waitForFunction(() => !state.arena.timer || state.arena.timer.left <= 0, null, { timeout: 15000 });
        await sleep(400);
        await page.fill('#aAnswer', '148');
        s = await panel(page, 'Підсумувати');
        const won = free.filter(i => answers[i] === 150 && !(i === 2 && q % 2));
        check(won.every(i => s.teams[i].score - before[i] === cur.value) && free.filter(i => !won.includes(i)).every(i => s.teams[i].score === before[i]), 'closest number wins; equal distance — both teams score (' + won.map(i => names[i]).join(', ') + ')');
      } else {
        for (const i of free) {
          const b = await st(page);
          await rows.nth(i).getByRole('button', { name: i % 2 ? 'Невірно' : 'Вірно', exact: true }).click(); await settle(page, b);
        }
        if (!reloaded) { // the console reconnects and sees the same marks
          await page.reload(); await page.waitForFunction(() => state && state.arena);
          const marks = await page.evaluate(() => state.arena.teams.map(t => t.entry));
          check(free.every(i => marks[i] === (i % 2 ? 4 : 3)), 'reloaded console shows the same written marks');
          reloaded = true;
        }
        if (!rebooted) {
          await post('/sim/reboot', '');
          await repair(pc); await repair(phone);
          hdr['X-BR-Token'] = token = await pc.evaluate(() => localStorage.getItem('br.op.token'));
          s = await api();
          check(s.arena && s.arena.stage === 'written' && scoreOf(s).join() === before.join(), 'lamp restart during a written question: stage and scores kept');
          check(free.every(i => s.arena.teams[i].entry === (i % 2 ? 4 : 3)), 'lamp restart also keeps every submitted mark');
          rebooted = true;
        }
        await page.waitForFunction(() => !state.arena.timer || state.arena.timer.left <= 0, null, { timeout: 15000 });
        await sleep(400);
        s = await panel(page, 'Підсумувати');
        check(free.every(i => s.teams[i].score - before[i] === (i % 2 ? 0 : cur.value)), 'sequence: only full answers score ' + cur.value);
      }
    }
    if (q === 4) await snap(hall, 'hall_result');
    if (q === 4) await snap(pc, 'console_result');
  }
  check(q === 36, 'nine rounds of four questions played (' + q + ')');

  // ------------------------------------------------------------ auction
  for (let k = 0; k < 4; k++) {
    s = await api();
    if (s.arena.stage === 'done') { await pc.waitForFunction(ar => state.arena && state.arena.ar === ar, s.arena.ar); s = await op(pc, 'a_next'); }
    const page = k % 2 ? phone : pc;
    await page.waitForFunction(ar => state.arena && state.arena.ar === ar, s.arena.ar);
    check(s.arena.stage === 'stakes', 'auction question ' + (k + 1) + ': stakes');
    const last = k === 3;
    if (last) {
      check(s.arena.hidden, 'scores hidden before the last auction question');
      const p = await pub();
      check(p.scores === undefined || p.scores === null || (Array.isArray(p.scores) && p.scores.length === 0) || JSON.stringify(p.teams || []).indexOf('"score"') < 0, 'projector shows no totals while hidden');
    }
    const rows = page.locator('#apanel .alist').first().locator('.aline');
    const stakes = s.teams.map(t => Math.max(0, Math.floor(t.score / 2 / 50) * 50));
    if (k === 0) {
      await rows.nth(0).locator('input').fill(String(stakes[0]));
      await rows.nth(1).locator('input').fill(String(stakes[1]));
      await page.locator('#actions [data-op="a_bidding"]').click();
      check((await api()).arena.stage === 'stakes', 'unrecorded stakes block the start of bidding');
    }
    for (let i = 0; i < 4; i++) {
      const b = await st(page);
      if (i === 3) await rows.nth(i).locator('button:has-text("Ва-банк")').click();
      else { await rows.nth(i).locator('input').fill(String(stakes[i])); await rows.nth(i).locator('button:has-text("Записати")').click(); }
      await settle(page, b);
      if (k === 0 && i === 0) check(await rows.nth(1).locator('input').inputValue() === String(stakes[1]), 'saving one stake preserves another pending team');
    }
    s = await api(); stakes[3] = s.teams[3].score;
    if (last) { const p = JSON.stringify(await pub()); check(p.indexOf('"stakes":null') >= 0, 'stakes hidden from the hall on the last question'); await snap(hall, 'hall_stakes_hidden'); }
    s = await op(page, 'a_bidding');
    if (k === 2) { s = await op(page, 'a_nobid'); check(s.arena.stage === 'done' && s.arena.result.code === 2, 'auction question without bids'); continue; }
    const w = k % 4;
    if (k === 0) {
      const beforeBid = await api();
      await rows.nth(w).locator('input').fill('2.5');
      await rows.nth(w).locator('button:has-text("Пропонує")').click();
      check(JSON.stringify((await api()).arena.auction.bid) === JSON.stringify(beforeBid.arena.auction.bid), 'fractional auction bid is not silently rounded');
      await page.locator('#actions [data-op="a_sold"]').click();
      check((await api()).arena.stage === 'bidding', 'a pending bid blocks Sold');
      await page.getByRole('button', {name:'Перечитати незаписані поля',exact:true}).click();
      await page.click('#askYes');
    }
    for (const [team, count] of [[(w + 1) % 4, 5], [w, 8]]) {
      const b = await st(page);
      await rows.nth(team).locator('input').fill(String(count));
      await rows.nth(team).locator('button:has-text("Пропонує")').click(); await settle(page, b);
    }
    s = await op(page, 'a_sold');
    check(s.arena.stage === 'writing' && s.arena.auction.bid.team === w + 1 && s.arena.timer.kind === 'auction', 'sold to ' + names[w] + ' for 8 answers');
    if (k === 0) await snap(hall, 'hall_auction_writing');
    const before = scoreOf(s), stake = s.arena.teams[w].stake;
    const good = k !== 1;
    s = await op(page, 'a_ajudge_' + (good ? 3 : 4));
    check(s.teams[w].score - before[w] === (good ? stake : -stake) && s.teams.every((t, i) => i === w || t.score === before[i]), `auction: ${good ? '+' : '−'}${stake}, other teams keep points`);
    if (last) {
      const p = JSON.stringify(await pub());
      check(p.indexOf('"d":') < 0, 'hidden last result: no deltas on the projector');
      hiddenLeaks.push(p);
    }
  }
  await pc.waitForFunction(ar => state.arena && state.arena.ar === ar, (await api()).arena.ar);
  await op(pc, 'a_reveal');
  await pc.waitForFunction(() => state.arena && state.arena.stage === 'final', null, { timeout: 5000 });
  s = await st(pc);
  if (!(s.arena.stage === 'final' && s.phase === 'final' && !s.arena.hidden)) console.log('  reveal state', s.arena.stage, s.phase, s.arena.hidden);
  check(s.arena.stage === 'final' && s.phase === 'final' && !s.arena.hidden, 'scores revealed: final');
  await hall.waitForFunction(() => document.querySelector('#podium') && !document.querySelector('#podium').classList.contains('hidden'), null, { timeout: 5000 }).catch(() => {});
  await hall.waitForTimeout(4500); await snap(hall, 'hall_final');
  await snap(pc, 'console_final');
  const final = scoreOf(await api());
  const ph = await phone.evaluate(() => state.teams.map(t => t.score));
  check(ph.join() === final.join(), 'phone console shows the same final score ' + final.join(' / '));

  // ------------------------------------------------------------ classic
  s = await click(pc, '#classicBtn');
  check(!s.arena, 'back to the classic game');
  await pc.waitForSelector('#actions button[data-op="open"]');
  const classicBefore = scoreOf(await api());
  s = await op(pc, 'open');
  await press(pc, 2);
  s = await op(pc, 'correct');
  console.log('  classic after correct:', s.phase, 'q', s.q, 'points', s.rules.points, 'auto', s.rules.auto, 'delta', s.teams[1].score - classicBefore[1]);
  check(s.teams[1].score - classicBefore[1] === s.rules.points && s.rules.points === 1, 'classic: rules restored (1 point); open → press → correct, +' + s.rules.points);
  if (s.phase === 'result') s = await op(pc, 'next');
  else s = await settle(pc, s);
  await pc.waitForFunction(() => state.phase === 'reading' && state.q === 2, null, { timeout: 8000 });
  check(true, 'classic: next question (q2, reading)');
  await snap(pc, 'console_classic');
  await snap(hall, 'hall_classic');

  await browser.close(); proc.kill();
  console.log(failures ? `${failures} FAILED` : 'arena e2e: all ok');
  process.exit(failures ? 1 : 0);
})().catch(e => { console.error(lastStep, e); if (proc) proc.kill(); process.exit(2); });
