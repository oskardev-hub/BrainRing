'use strict';
// One computer loads a game; every other one gets its pictures through the
// lamp. Separate browser contexts stand for separate computers: they share
// nothing but the simulated lamp. Not a Wi-Fi or ESP speed test.
// node web_relay_e2e.cjs SIM_BIN FW_DIR [shots] [private game file]
const assert = require('node:assert/strict');
const { chromium } = require('playwright');
const { startSim, watch, login, shots, sleep } = require('./web_sim.cjs');
const [bin, fw, dir, gameFile] = process.argv.slice(2), shot = shots(dir);
const errors = [];
const stored = p => p.evaluate(async () => {
  const db = await Media.open();
  return new Promise(ok => { const r = db.transaction('files').objectStore('files').getAllKeys(); r.onsuccess = () => ok(r.result.filter(k => !/^(name|copy):/.test(k)).sort()); });
});
// A question picture, an answer picture, a host-only one, a team photo and a file nobody has.
const install = p => p.evaluate(async () => {
  const picture = async (seed, w) => {
    const c = document.createElement('canvas'); c.width = w; c.height = Math.round(w * .6);
    const x = c.getContext('2d'), d = x.createImageData(c.width, c.height);
    for (let i = 0; i < d.data.length; i++) d.data[i] = i % 4 === 3 ? 255 : (seed = (seed * 1103515245 + 12345) & 0x7fffffff) >> 16;
    x.putImageData(d, 0, 0);
    const blob = await new Promise(ok => c.toBlob(ok, 'image/png'));
    return { type: 'image', src: `p${w}.png`, sha256: await Media.put(new File([blob], `p${w}.png`, { type: 'image/png' })) };
  };
  const q = await picture(1, 400), a = await picture(2, 360), host = await picture(3, 200), photo = await picture(4, 90);
  const game = BRPack.newPackage('relay', 'Гра з картинками');
  game.teams = [{ name: 'Хвиля', photo }, { name: 'Сонце' }];
  game.blocks = [{ id: 'field', kind: 'board', title: 'Поле', columns: ['А'], rows: [100, 200], questions: [
    { id: 'one', col: 0, row: 0, type: 'buzzer', text: 'Що на картинці?', answer: 'Шум', price: 100,
      media: [{ ...q, show: 'question' }, { ...a, show: 'answer' }, { ...host, show: 'host' }] },
    { id: 'two', col: 0, row: 1, type: 'buzzer', text: 'Відео?', answer: 'Немає', price: 200,
      media: [{ type: 'video', src: 'absent.mp4', sha256: '0'.repeat(64), show: 'question' }] }] }];
  const r = await BR.upload(game.id, BRPack.toJsonl(game), 0);
  await loadLibrary(true); App.program = null; render();
  return { r, q: q.sha256, a: a.sha256, host: host.sha256 };
});
(async () => {
  const sim = await startSim(bin, fw, 'teams=2'), browser = await chromium.launch({ executablePath: process.env.BR_CHROMIUM || undefined, args: process.env.BR_CHROMIUM ? ['--no-sandbox'] : [] });
  const computer = async name => {
    const page = await (await browser.newContext({ viewport: { width: 1280, height: 800 } })).newPage(); watch(page, errors, name); return page;
  };
  try {
    await sim.post('/sim/slot', 'state=unconfirmed'); // no small copies on the lamp: see web_shelf_e2e.cjs
    const owner = await computer('owner'); await login(owner, sim);
    let expected, ids;
    if (gameFile) {
      await owner.evaluate(() => { const i = document.createElement('input'); i.type = 'file'; i.id = 'relayGame'; document.body.append(i); });
      await owner.locator('#relayGame').setInputFiles(gameFile);
      const imported = owner.evaluate(() => importGameFile(document.getElementById('relayGame').files[0]));
      await owner.locator('.modal .primary').click({ timeout: 6000 }).catch(() => {});
      assert.ok(await imported, 'game imported');
      expected = await stored(owner);
    } else {
      ids = await install(owner); assert.equal(ids.r.ok, true, JSON.stringify(ids.r)); expected = await stored(owner); assert.equal(expected.length, 4);
    }
    // A second pult: everything arrives without a file or a click.
    const second = await computer('second'); await login(second, sim);
    const at = Date.now();
    await second.waitForFunction(() => /Завантажуємо|надходять/.test(document.body.textContent) || Relay.done > 0, null, { timeout: 15000 });
    await shot(second, 'second-copying');
    while ((await stored(second)).length < expected.length) { assert.ok(Date.now() - at < 90000, `copied ${(await stored(second)).length} of ${expected.length}`); await sleep(100); }
    assert.deepEqual(await stored(second), expected);
    console.log(`second computer: ${expected.length} files in ${Date.now() - at} ms`);
    await sleep(900); await shot(second, 'second-ready');
    if (gameFile) { assert.deepEqual(errors, []); return; }
    // The hall of a third computer asks only for what the audience may see.
    const hall = await computer('hall'); await hall.goto(sim.base + '/arena/scenarios/public');
    await owner.locator('.program button.primary').click(); await owner.locator('.board .cell').first().click();
    const main = owner.locator('#dock button.primary'); await main.waitFor();
    await hall.locator('.media img').waitFor({ timeout: 20000 });
    const seen = await stored(hall);
    assert.ok(seen.includes(ids.q) && !seen.includes(ids.a) && !seen.includes(ids.host), 'only the shown picture reached the hall');
    await shot(hall, 'hall-question');
    // The owner's computer goes away: the second one now answers for it, and stays quiet about a file nobody has.
    await owner.context().close();
    const third = await computer('third'); await third.goto(sim.base + '/arena/scenarios');
    await third.locator('#code input').first().waitFor(); for (const [i, d] of [...sim.code].entries()) await third.locator('#code input').nth(i).fill(d);
    await third.waitForFunction(() => App.state?.arena, null, { timeout: 10000 });
    const until = Date.now() + 30000; while ((await stored(third)).length < 3) { assert.ok(Date.now() < until, 'the question on stage comes from the second computer'); await sleep(100); }
    // Nobody left: a new hall says so, and fills in by itself once a pult is back.
    await second.context().close(); await third.goto('about:blank');
    await sleep(6500); // the lamp forgets the last pieces
    const late = await computer('late'); await late.goto(sim.base + '/arena/scenarios/public');
    await late.locator('[data-relay]', { hasText: 'Відкрийте пульт' }).waitFor({ timeout: 20000 });
    await shot(late, 'hall-waiting');
    await third.goto(sim.base + '/arena/scenarios');
    await late.locator('.media img').waitFor({ timeout: 20000 });
    assert.ok(!(await stored(late)).includes(ids.a));
    assert.deepEqual(errors, []);
    console.log('web relay: ok');
  } finally { await browser.close(); sim.stop(); }
})().catch(e => { console.error(e, errors); process.exit(1); });
