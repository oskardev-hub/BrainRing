'use strict';
const assert = require('node:assert/strict');
const { spawn } = require('node:child_process');
const { chromium } = require('playwright');

const [sim, webDir] = process.argv.slice(2);
const port = Number(process.env.BR_SIM_PORT || 18092);
const base = 'http://127.0.0.1:' + port;

async function run() {
  const model = spawn(sim, [String(port), webDir], { stdio: ['ignore', 'pipe', 'inherit'] });
  let browser;
  try {
    const code = await new Promise((resolve, reject) => {
      const timeout = setTimeout(() => reject(Error('Simulator did not start')), 15000);
      model.once('error', reject);
      model.stdout.on('data', data => {
        const match = /pairing code (\d{4})/.exec(String(data));
        if (match) { clearTimeout(timeout); resolve(match[1]); }
      });
    });
    const configured = await fetch(base + '/sim/setup', {
      method: 'POST', body: 'teams=4&auto=0',
      headers: { 'Content-Type': 'application/x-www-form-urlencoded' },
    });
    assert.equal(configured.status, 200);
    browser = await chromium.launch({ executablePath: process.env.BR_CHROMIUM });
    const page = await browser.newPage();
    const phase = name => page.waitForFunction(name => state?.phase === name, name, { polling: 100 });

    await page.goto(base + '/arena?all');
    for (const [i, digit] of [...code].entries()) await page.locator('#code input').nth(i).fill(digit);
    await page.waitForSelector('#pairVeil:not(.show)', { state: 'hidden' });
    await phase('reading');

    // Hold one real GET reply until after the lamp accepts Open. Then give the
    // page the older reading snapshot while it is still expecting that poll.
    await page.evaluate(() => {
      const originalFetch = window.fetch;
      window.fetch = async (url, options) => {
        if (!String(url).endsWith('/arena/api/v2/state')) return originalFetch(url, options);
        window.fetch = originalFetch;
        const reply = await originalFetch(url, options);
        const oldState = await reply.json();
        return { status: reply.status, json: () => new Promise(resolve => {
          window.releaseOperatorPoll = () => resolve(oldState);
          window.heldOperatorPhase = oldState.phase;
        }) };
      };
    });
    await page.waitForFunction(() => !!window.releaseOperatorPoll);
    assert.equal(await page.evaluate(() => window.heldOperatorPhase), 'reading');
    const opened = page.waitForResponse(r => r.url().endsWith('/arena/api/v2/cmd'));
    await page.locator('#actions button[data-op="open"]').evaluate(button => button.click());
    assert.equal((await (await opened).json()).res, 'accepted');
    await phase('open');
    const observed = await page.evaluate(async () => {
      window.releaseOperatorPoll();
      while (statePolling) await new Promise(resolve => setTimeout(resolve, 10));
      return state.phase;
    });
    assert.equal(observed, 'open', 'Late GET must not replace a confirmed command state');

    const radio = await fetch(base + '/sim/press', {
      method: 'POST',
      body: 'team=1',
      headers: { 'Content-Type': 'application/x-www-form-urlencoded' },
    });
    assert.equal((await radio.json()).result, 1);
    await phase('answering');
    console.log('PASS delayed operator poll, immediate open and radio press');

    // Conversely, a verdict's old POST snapshot must not overwrite a fresh
    // GET when another authorized operator already moved to the next question.
    const firstQuestion = await page.evaluate(() => state.q);
    await page.evaluate(() => {
      const originalFetch = window.fetch;
      window.fetch = async (url, options) => {
        if (!String(url).endsWith('/arena/api/v2/cmd')) return originalFetch(url, options);
        window.fetch = originalFetch;
        const reply = await originalFetch(url, options);
        const snapshot = await reply.json();
        return {status: reply.status, json: () => new Promise(resolve => {
          window.releaseVerdict = () => resolve(snapshot);
          window.heldVerdict = snapshot;
        })};
      };
    });
    await page.locator('#actions button[data-op="correct"]').click();
    await page.waitForFunction(() => !!window.releaseVerdict);
    assert.equal(await page.evaluate(() => window.heldVerdict.res), 'accepted');
    await phase('result');
    const advanced = await page.evaluate(async () => {
      const {g, q, ph, tm, tk} = state;
      return (await call('POST', 'cmd', form({cid:'secondoperator', n:1, op:'next', g, q, ph, tm, tk}))).res;
    });
    assert.equal(advanced, 'accepted');
    await page.waitForFunction(question => state.q === question && state.phase === 'reading', firstQuestion + 1);
    const afterVerdict = await page.evaluate(async () => {
      window.releaseVerdict();
      while (busy) await new Promise(resolve => setTimeout(resolve, 10));
      return {q: state.q, phase: state.phase};
    });

    // The lamp receives Open, but its reply body never finishes during a
    // brief link loss. Polls recover independently. Do not replay this
    // uncertain command and let the host act immediately after recovery.
    await page.waitForFunction(question => state.q === question && state.phase === 'reading', firstQuestion + 1);
    await page.evaluate(() => {
      const originalFetch = window.fetch;
      window.openRequests = [];
      window.fetch = async (url, options) => {
        if (!String(url).endsWith('/arena/api/v2/cmd')) return originalFetch(url, options);
        const body = new URLSearchParams(options.body);
        if (body.get('op') !== 'open') return originalFetch(url, options);
        window.openRequests.push(options.body);
        const reply = await originalFetch(url, options);
        const snapshot = await reply.json();
        window.heldOpen = snapshot;
        if (window.openRequests.length > 1) return {status: reply.status, json: async () => snapshot};
        return {status: reply.status, json: () => new Promise((resolve, reject) => {
          const abort = () => reject(new DOMException('Response interrupted', 'AbortError'));
          if (options.signal?.aborted) abort();
          else options.signal?.addEventListener('abort', abort, {once:true});
        })};
      };
    });
    await page.locator('#actions button[data-op="open"]').click();
    await phase('open');
    assert.equal(await page.evaluate(() => window.heldOpen?.res), 'accepted');
    const recovered = await page.waitForFunction(() => !busy, {}, {timeout: 6500})
      .then(() => true, error => { if (error.name === 'TimeoutError') return false; throw error; });
    if (recovered) {
      assert.equal(await page.evaluate(() => window.openRequests.length), 1);
      const uncertain = page.getByText(/Не вдалося підтвердити дію/);
      assert.ok(await uncertain.isVisible(), 'The operator can distinguish an unknown outcome');
      const response = await fetch(base + '/sim/press', {
        method:'POST', body:'team=2', headers:{'Content-Type':'application/x-www-form-urlencoded'},
      });
      assert.equal((await response.json()).result, 1);
      await phase('answering');
      await page.locator('#actions button[data-op="correct"]').click();
      await phase('result');
      assert.equal(await page.evaluate(() => state.teams[1].score), 1);

      // A structured rejection known to precede execution is safe to retry.
      await page.evaluate(() => {
        const originalFetch = window.fetch;
        window.nextRequests = [];
        window.fetch = async (url, options) => {
          if (String(url).endsWith('/arena/api/v2/cmd') && new URLSearchParams(options.body).get('op') === 'next') {
            window.nextRequests.push(options.body);
            if (window.nextRequests.length === 1) return new Response('{"res":"busy"}', {status:503});
          }
          return originalFetch(url, options);
        };
      });
      await page.locator('#actions button[data-op="next"]').click();
      await page.waitForFunction(question => state.q === question && state.phase === 'reading', firstQuestion + 2);
      const requests = await page.evaluate(() => window.nextRequests);
      assert.equal(requests.length, 2);
      assert.equal(requests[0], requests[1], 'Retry must keep the same command, view, cid and n');
    }
    console.log('Late verdict after next question:', JSON.stringify(afterVerdict));
    console.log('Lost Open reply unlocked console:', recovered);
    assert.deepEqual(afterVerdict, {q:firstQuestion + 1, phase:'reading'}, 'Late POST must not undo a newer confirmed GET');
    assert.equal(recovered, true, 'Loss of the POST response must not keep the operator blocked');
    console.log('PASS both reply orders, uncertain POST recovery without replay, next team score');
  } finally {
    if (browser) await browser.close();
    model.kill();
  }
}

run().catch(error => { console.error(error); process.exitCode = 1; });

