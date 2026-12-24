'use strict';
// The lamp keeps small copies of the pictures: other computers show them while
// the owner's one is off, an update erases them, any pult that has the game
// puts them back. Separate browser contexts stand for separate computers.
// Not a test of real flash, Wi-Fi or buttons.
// node web_shelf_e2e.cjs SIM_BIN FW_DIR [shots] [private game file]
const assert = require('node:assert/strict');
const { chromium } = require('playwright');
const { startSim, watch, login, shots, sleep } = require('./web_sim.cjs');
const [bin, fw, dir, gameFile] = process.argv.slice(2), shot = shots(dir);
const errors = [];
const keys = (p, kind) => p.evaluate(async kind => {
  const db = await Media.open();
  const all = await new Promise(ok => { const r = db.transaction('files').objectStore('files').getAllKeys(); r.onsuccess = () => ok(r.result); });
  return all.filter(k => kind ? k.startsWith(kind) : !k.includes(':')).map(k => k.replace(/^copy:/, '')).sort();
}, kind);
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
const saved = (p, ms = 60000) => p.locator('#shelfNote', { hasText: 'Картинки гри збережено на лампі' }).waitFor({ timeout: ms });
(async () => {
  const sim = await startSim(bin, fw, 'teams=2'), browser = await chromium.launch({ executablePath: process.env.BR_CHROMIUM || undefined, args: process.env.BR_CHROMIUM ? ['--no-sandbox'] : [] });
  const computer = async name => {
    const page = await (await browser.newContext({ viewport: { width: 1280, height: 800 } })).newPage(); watch(page, errors, name); return page;
  };
  const wait = async (what, fn, ms = 30000) => { const until = Date.now() + ms; while (!await fn()) { assert.ok(Date.now() < until, what); await sleep(100); } };
  try {
    const owner = await computer('owner'); await login(owner, sim);
    let ids, at = Date.now();
    if (gameFile) {
      await owner.evaluate(() => { const i = document.createElement('input'); i.type = 'file'; i.id = 'relayGame'; document.body.append(i); });
      await owner.locator('#relayGame').setInputFiles(gameFile);
      const imported = owner.evaluate(() => importGameFile(document.getElementById('relayGame').files[0]));
      await owner.locator('.modal .primary').click({ timeout: 4000 }).catch(() => {});
      assert.ok(await imported, 'game imported');
    } else ids = await install(owner);
    await shot(owner, 'owner-saving');
    await saved(owner); await shot(owner, 'owner-saved');
    const all = await keys(owner), shelf = await owner.evaluate(() => BR.json('GET', 'media-shelf'));
    console.log(`saved ${shelf.files.length} of ${all.length} pictures in ${Date.now() - at} ms, ${shelf.size - shelf.free} of ${shelf.size} bytes`);
    assert.deepEqual([...shelf.files].sort(), all);
    // The owner's computer is off. Another one still has every picture.
    await owner.context().close();
    const second = await computer('second'); await login(second, sim);
    await wait('copies on the second computer', async () => (await keys(second, 'copy:')).length === all.length);
    assert.deepEqual(await keys(second), [], 'no originals: nobody has them');
    await saved(second); await shot(second, 'second-ready');
    if (gameFile) { assert.deepEqual(errors, []); return; }
    const hall = await computer('hall'); await hall.goto(sim.base + '/arena/scenarios/public');
    await second.locator('.program button.primary').click(); await second.locator('.board .cell').first().click();
    await second.locator('#dock button.primary').waitFor();
    await hall.locator('.media img').waitFor({ timeout: 10000 }); await shot(hall, 'hall-copy');
    assert.deepEqual(await keys(hall, 'copy:'), [ids.q], 'the hall holds only the shown picture');
    const refused = await second.evaluate(() => BR.json('POST', 'media-shelf?set=9&from=1'));
    assert.equal(refused.why, 'game', 'nothing is written during a game');
    // An update takes the slot, the lamp restarts; the second pult restores the pictures by itself.
    await sim.post('/sim/slot', 'state=update'); await second.goto('about:blank'); await hall.context().close();
    await sim.coldBoot();
    const empty = await second.context().newPage(); watch(empty, errors, 'after update');
    await empty.goto(sim.base + '/arena/scenarios');
    await empty.locator('#code input').first().waitFor(); for (const [i, d] of [...sim.code].entries()) await empty.locator('#code input').nth(i).fill(d);
    await empty.waitForFunction(() => App.state, null, { timeout: 10000 });
    assert.equal((await empty.evaluate(() => BR.json('GET', 'media-shelf'))).files.length, 0, 'the update erased the pictures');
    for (const op of ['session.finish', 'session.close']) {
      const r = await empty.evaluate(op => BR.cmd(op, scopeOf(App.state)), op);
      assert.ok(r.ok, JSON.stringify(r));
      await empty.waitForFunction(rev => App.state.rev >= rev, r.rev);
    }
    await empty.waitForFunction(() => !App.state.arena);
    if (await empty.evaluate(() => !!App.state.arena)) { await shot(empty, 'still-playing'); throw Error('game did not close'); }
    await saved(empty); assert.deepEqual((await empty.evaluate(() => BR.json('GET', 'media-shelf'))).files.sort(), all);
    assert.deepEqual(errors, []);
    console.log('web shelf: ok');
  } finally { await browser.close(); sim.stop(); }
})().catch(e => { console.error(e, errors); process.exit(1); });
