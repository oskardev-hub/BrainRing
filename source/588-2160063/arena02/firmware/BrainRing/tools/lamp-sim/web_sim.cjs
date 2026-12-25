'use strict';
// Shared start-up for the browser tests of the one web app (web/arena):
// a fresh lamp simulator, the login and a page-error collector.
// BR_WEB_LOGIN=browser runs the same tests with the lamp's real login
// (request -> phone approves -> claim, BrowserAccess.h); default is the
// 4-digit code of lamps up to 588.
const { spawn } = require('node:child_process');
const { once } = require('node:events');
const fs = require('node:fs'), os = require('node:os'), path = require('node:path');
const sleep = ms => new Promise(r => setTimeout(r, ms));
async function startSim(bin, fw, teams, mode) {
  const browser = (mode || process.env.BR_WEB_LOGIN || 'code') === 'browser';
  const port = String(18500 + Math.floor(Math.random() * 400));
  const store = fs.mkdtempSync(path.join(os.tmpdir(), 'br-web-'));
  const web = path.join(fw, 'web');
  let proc, code = '', log = '';
  async function launch() {
    log = '';
    proc = spawn(bin, [port, path.join(web, 'operator'), path.join(web, 'arena'), store], { stdio: ['ignore', 'pipe', 'pipe'],
      env: Object.assign({ BR_SIM_LAMP_WEB: '1' }, process.env, { BR_SIM_ACCESS: browser ? 'browser' : 'code' }) });
    proc.stderr.on('data', d => { log += d; });
    code = await new Promise((ok, fail) => {
      const t = setTimeout(() => fail(Error('simulator did not start: ' + log)), 15000);
      proc.once('error', e => { clearTimeout(t); fail(e); });
      proc.once('exit', c => { clearTimeout(t); fail(Error('simulator stopped (' + c + '): ' + log)); });
      proc.stdout.on('data', d => {
        log += d; const m = /pairing code (\d{4})|login: phone approval/.exec(log);
        if (m) { clearTimeout(t); ok(m[1] || ''); }
      });
    });
  }
  await launch();
  const base = 'http://127.0.0.1:' + port;
  const post = (p, body) => fetch(base + p, { method: 'POST', body });
  // The phone owner (browser login only).
  const access = async (action, extra) => (await post('/sim/access', 'action=' + action + (extra ? '&' + extra : ''))).json();
  const pending = async () => (await fetch(base + '/sim/access')).json();
  if (teams) await post('/sim/setup', teams);
  async function coldBoot() {
    if (proc.exitCode === null && proc.signalCode === null) {
      const exited = once(proc, 'exit'); proc.kill(); await exited;
    }
    // New process, same store. In particular, the simulator cannot save or
    // carry a view, login, or controller object across this boot.
    await launch();
  }
  return { base, get code() { return code; }, browser, post, access, pending, store, coldBoot,
    log: () => log, stop: () => { proc.kill(); fs.rmSync(store, { recursive: true, force: true }); } };
}
function watch(page, errors, label) {
  page.on('pageerror', e => errors.push(`${label}: ${e.message}`));
  page.on('dialog', d => { errors.push(`${label}: unexpected dialog ${d.message()}`); d.dismiss(); });
}
// Shown comparison code -> the phone owner approves exactly that request.
async function approveShown(page, sim) {
  const shown = (await page.locator('.access-code').textContent({ timeout: 10000 })).trim();
  const list = await sim.pending();
  const request = list.pending.find(p => String(p.code) === shown && p.state === 'waiting');
  if (!request) throw Error(`no waiting request with code ${shown}: ${JSON.stringify(list)}`);
  const r = await sim.access('approve', 'id=' + request.id);
  if (r.res !== 'ok') throw Error('approve failed: ' + JSON.stringify(r));
  return request;
}
// ready: what the pult shows once signed in ('.game-card' on the home tab, '#tabs' while a game runs).
async function login(page, sim, ready = '.game-card') {
  // A host who left every section open: the scenarios press things inside them.
  await page.addInitScript(() => { try { localStorage.getItem('br.open') || localStorage.setItem('br.open', '{"show":1,"cards":1,"round":1}'); } catch (_) {} });
  await page.goto(sim.base + '/arena/scenarios');
  if (sim.browser) {
    await page.locator('#accessRequest').click({ timeout: 10000 });
    await approveShown(page, sim);
    await page.locator(ready).first().waitFor({ timeout: 10000 });
    return;
  }
  await page.locator('#code input').first().waitFor();
  for (const [i, d] of [...sim.code].entries()) await page.locator('#code input').nth(i).fill(d);
  await page.locator(ready).first().waitFor({ timeout: 10000 });
}
// The shortest real game for tests: 200 plain button questions, no content.
// The pult no longer offers it, but still runs one that is on the lamp.
const BUTTONS = { format: 'brainring.arena', version: 1, id: 'knopky', title: 'Гра на кнопках',
  rules: { captureSeconds: 0, answerSeconds: 60, falseStart: 'block', wrong: 'none' },
  blocks: [{ id: 'free', title: 'Гра на кнопках', kind: 'sequence', questions: Array.from({ length: 200 }, (_, i) => ({ id: 'k' + (i + 1), type: 'buzzer', price: 1 })) }],
  ext: { brainring: { builtin: 'buttons' } } };
async function startButtons(page, { rehearsal = false, rules = {}, twice = false } = {}) {
  await page.waitForFunction(() => App.state && App.library && !App.libraryLoading);
  await page.evaluate(async ([pkg, rehearsal, twice]) => {
    const old = (await BR.scenarios()).scenarios.find(g => g.id === pkg.id);
    const saved = old ? { ok: true, rev: old.meta.rev } : await BR.upload(pkg.id, BRPack.toJsonl(pkg), 0);
    if (!saved.ok) throw Error(JSON.stringify(saved));
    await loadLibrary(true);
    window.__started = Promise.all((twice ? [1, 2] : [1]).map(() => startScenario(pkg.id, rehearsal, saved.rev)));
  }, [{ ...BUTTONS, rules: { ...BUTTONS.rules, ...rules } }, rehearsal, twice]);
}
function shots(dir) {
  if (dir) fs.mkdirSync(dir, { recursive: true });
  return async (page, name) => { if (dir) { await sleep(+(process.env.SHOT_WAIT || 450)); await page.screenshot({ path: path.join(dir, name + '.png') }); } };
}
module.exports = { startSim, watch, login, approveShown, shots, sleep, startButtons };
