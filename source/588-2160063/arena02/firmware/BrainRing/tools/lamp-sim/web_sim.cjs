'use strict';
// Shared start-up for the browser tests of the one web app (web/arena):
// a fresh lamp simulator, the 4-digit login and a page-error collector.
const { spawn } = require('node:child_process');
const fs = require('node:fs'), os = require('node:os'), path = require('node:path');
const sleep = ms => new Promise(r => setTimeout(r, ms));
async function startSim(bin, fw, teams) {
  const port = String(18500 + Math.floor(Math.random() * 400));
  const store = fs.mkdtempSync(path.join(os.tmpdir(), 'br-web-'));
  const web = path.join(fw, 'web');
  const proc = spawn(bin, [port, path.join(web, 'operator'), path.join(web, 'arena'), store], { stdio: ['ignore', 'pipe', 'pipe'] });
  let log = ''; proc.stderr.on('data', d => { log += d; });
  const code = await new Promise((ok, fail) => {
    const t = setTimeout(() => fail(Error('simulator did not start: ' + log)), 15000);
    proc.stdout.on('data', d => { log += d; const m = /pairing code (\d{4})/.exec(log); if (m) { clearTimeout(t); ok(m[1]); } });
  });
  const base = 'http://127.0.0.1:' + port;
  const post = (p, body) => fetch(base + p, { method: 'POST', body });
  if (teams) await post('/sim/setup', teams);
  return { base, code, post, log: () => log, stop: () => { proc.kill(); fs.rmSync(store, { recursive: true, force: true }); } };
}
function watch(page, errors, label) {
  page.on('pageerror', e => errors.push(`${label}: ${e.message}`));
  page.on('dialog', d => { errors.push(`${label}: unexpected dialog ${d.message()}`); d.dismiss(); });
}
async function login(page, sim) {
  await page.goto(sim.base + '/arena/scenarios');
  await page.locator('#code input').first().waitFor();
  for (const [i, d] of [...sim.code].entries()) await page.locator('#code input').nth(i).fill(d);
  await page.locator('.game-card').first().waitFor({ timeout: 10000 });
}
function shots(dir) {
  if (dir) fs.mkdirSync(dir, { recursive: true });
  return async (page, name) => { if (dir) { await sleep(+(process.env.SHOT_WAIT || 450)); await page.screenshot({ path: path.join(dir, name + '.png') }); } };
}
module.exports = { startSim, watch, login, shots, sleep };
