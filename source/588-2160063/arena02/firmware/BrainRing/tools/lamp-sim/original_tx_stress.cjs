'use strict';
// Load test of R5 lamp transactions against the simulator:
//   node original_tx_stress.cjs SIM_BIN FW_DIR [ROUNDS]
// Two consoles race the same revision every round (exactly one wins, the other
// gets "stale"), the winner repeats its request (dup, never applied twice),
// some replies are dropped (the request is repeated with the same id), and a
// slow flash is simulated. The final score must equal the accepted awards.
const assert = require('node:assert/strict');
const fs = require('node:fs'), os = require('node:os'), path = require('node:path');
const {spawn} = require('node:child_process');
const {once} = require('node:events');
const {chromium} = require('playwright');

(async () => {
  const [bin, fw, roundsArg] = process.argv.slice(2);
  const rounds = Number(roundsArg) || 300;
  const temp = fs.mkdtempSync(path.join(os.tmpdir(), 'og-stress-'));
  const port = process.env.BR_OG_TEST_PORT || 18096, base = 'http://127.0.0.1:' + port;
  const sim = spawn(bin, [port, fw + '/web/operator', fw + '/web/arena', temp, fw + '/web/original']);
  let browser;
  try {
    const [line] = await once(sim.stdout, 'data');
    const [, code] = /code (\d+)/.exec(String(line));
    browser = await chromium.launch(process.env.BR_CHROMIUM ? {executablePath: process.env.BR_CHROMIUM} : {});
    const A = await browser.newContext(), B = await browser.newContext();
    const H = {'X-BrainRing': '1'};
    for (const c of [A, B]) assert((await c.request.post(base + '/arena/api/v2/pair', {form: {code}, headers: H})).ok());
    // Start a game from the console UI, then leave the raw API to the test.
    const page = await A.newPage(); page.setDefaultTimeout(9000);
    page.on('dialog', d => d.accept());
    const game = {title: 'Навантаження', cards: [], teams: [{name: 'Перша', color: '#e4d04f'}, {name: 'Друга', color: '#05a4ce'}],
      cats: [{name: 'Тест', qs: [{pts: 100, q: 'П1', a: 'В1'}]}]};
    await page.goto(base + '/arena/og');
    await page.locator('#hjson').setInputFiles({name: 'g.json', mimeType: 'application/json', buffer: Buffer.from(JSON.stringify(game))});
    await page.locator('[data-h=play]').click();
    for (let k = 0; k < 3; k++) await page.locator('[data-w=next]').click();
    await page.locator('[data-w=start]').click();
    await page.locator('[data-a=screen][data-s=board]').click();
    await page.waitForTimeout(800);
    await page.close();

    const state = async c => (await (await c.request.get(base + '/arena/og/api/state')).json()).state;
    const tx = async (c, rev, id, body, extra = '') => {
      try {
        const r = await c.request.post(base + `/arena/og/api/tx?rev=${rev}&tx=${id}&score=1&d1=10${extra}`, {data: body, headers: {...H, 'Content-Type': 'application/json'}, timeout: 4000});
        return r.ok() ? (await r.json()).res : 'http' + r.status();
      } catch (e) { return 'lost'; }
    };
    let start = (await state(A)).teams[0].score ?? 0, accepted = 0, stale = 0, dups = 0, dropped = 0;
    if (typeof start !== 'number') start = 0;
    const t0 = Date.now();
    await A.request.post(base + '/sim/storage', {form: {delay: 40}, headers: H});
    for (let i = 0; i < rounds; i++) {
      const s = await state(A);
      const doc = {...s.doc, seq: (s.doc.seq || 0) + 1};
      const body = JSON.stringify(doc), ida = 2 * i + 1, idb = 2 * i + 2;
      if (i % 25 === 7) { await A.request.post(base + '/sim/drop', {form: {n: 1}, headers: H}); dropped++; }
      const [ra, rb] = await Promise.all([tx(A, s.rev, ida, body), tx(B, s.rev, idb, body)]);
      const results = [ra, rb];
      // A dropped reply looks like a network error: repeat with the same id.
      for (const [k, id, c] of [[0, ida, A], [1, idb, B]]) if (results[k] !== 'ok' && results[k] !== 'stale') {
        const again = await tx(c, s.rev, id, body);
        results[k] = again === 'dup' ? 'ok' : again;
      }
      const wins = results.filter(r => r === 'ok').length;
      assert.equal(wins, 1, `round ${i}: exactly one console wins (${results})`);
      assert.equal(results.filter(r => r === 'stale').length, 1, `round ${i}: the other is told to reread (${results})`);
      accepted++; stale++;
      if (i % 5 === 0) { // the winner repeats its request: never applied twice
        const [c, id] = results[0] === 'ok' ? [A, ida] : [B, idb];
        assert.equal(await tx(c, s.rev, id, body), 'dup'); dups++;
      }
    }
    const end = await state(A);
    assert.equal(end.teams[0].score - start, 10 * accepted, 'score equals the accepted awards');
    for (let i = 0; i < 50 && !(end.durable && end.srev >= end.rev); i++) {
      await new Promise(r => setTimeout(r, 100));
      Object.assign(end, await state(A));
    }
    assert(end.durable && end.srev >= end.rev, 'the last revision reaches flash');
    const ms = Date.now() - t0;
    console.log(`PASS tx stress: ${rounds} contested rounds, ${accepted} applied, ${stale} stale, ${dups} dup, ${dropped} dropped replies, ${(ms / rounds).toFixed(1)} ms/round`);
  } finally {
    if (browser) await browser.close();
    sim.kill();
    fs.rmSync(temp, {recursive: true, force: true});
  }
})().catch(error => { console.error(error); process.exitCode = 1; });
