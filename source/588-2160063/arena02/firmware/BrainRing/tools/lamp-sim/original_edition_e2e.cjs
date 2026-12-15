// Two editions of one game with the SAME library id (START_HERE §2: an equal id
// does not prove equal content). The laptop runs edition 1; the phone and a
// separate hall computer imported edition 2. Both must be told, and the phone
// can take the running edition's text from the lamp without losing its media.
//   node original_edition_e2e.cjs <lamp-sim> <firmware dir>
const assert = require('node:assert/strict');
const fs = require('node:fs');
const os = require('node:os');
const path = require('node:path');
const {spawn} = require('node:child_process');
const {once} = require('node:events');
let chromium;
try { ({chromium} = require('playwright-core')); } catch { ({chromium} = require('playwright')); }

(async () => {
  const [bin, fw] = process.argv.slice(2).map(p => path.resolve(p));
  const temp = fs.mkdtempSync(path.join(os.tmpdir(), 'og-edition-'));
  const port = process.env.BR_OG_TEST_PORT || '18795';
  const base = 'http://127.0.0.1:' + port;
  const sim = spawn(bin, [port, fw + '/web/operator', fw + '/web/arena', temp, fw + '/web/original']);
  let browser;
  try {
    const [line] = await once(sim.stdout, 'data');
    const [, code] = /code (\d+)/.exec(String(line));
    browser = await chromium.launch({executablePath: process.env.BR_CHROMIUM || undefined});
    const errors = [];
    const device = async (name, viewport = {width: 1440, height: 900}) => {
      const ctx = await browser.newContext({viewport});
      const page = await ctx.newPage(); page.setDefaultTimeout(9000);
      page.on('pageerror', e => errors.push(name + ': ' + e.message));
      page.on('dialog', d => d.accept());
      return {ctx, page, post: (route, form) => ctx.request.post(base + route, {form, headers: {'X-BrainRing': '1'}}),
        state: async () => (await (await ctx.request.get(base + '/arena/og/api/state')).json()).state};
    };
    const edition = answer => ({
      libraryId: 'gedition', title: 'Редакції', cards: [],
      teams: [{name: 'Перша', color: '#e4d04f'}, {name: 'Друга', color: '#05a4ce'}],
      cats: [{name: 'Тест', qs: [{pts: 100, q: 'Столиця України?', a: answer}]}],
    });
    const load = async (page, game) => {
      await page.goto(base + '/arena/og');
      await page.locator('#hjson').setInputFiles({name: 'game.json', mimeType: 'application/json', buffer: Buffer.from(JSON.stringify(game))});
      await page.locator('[data-h=play]').waitFor();
    };
    const A = await device('laptop'), B = await device('phone', {width: 412, height: 915}), H = await device('hall-pc');
    // Before the evening: the hall computer and the phone got edition 2 of the
    // file (importing needs a paired console page); the laptop has edition 1.
    for (const D of [H, B]) {
      assert((await D.post('/arena/api/v2/pair', {code})).ok());
      await load(D.page, edition('Київ — місто-герой'));
    }
    assert((await A.post('/arena/api/v2/pair', {code})).ok());
    await load(A.page, edition('Київ'));
    await A.page.locator('[data-h=play]').click();
    for (let k = 0; k < 3; k++) await A.page.locator('[data-w=next]').click();
    await A.page.locator('[data-w=start]').click();
    await A.page.locator('[data-a=screen][data-s=board]').click();
    await A.page.locator('#linkstatus', {hasText: 'Збережено'}).waitFor();
    const s = await A.state();
    assert.match(s.doc.gh, /^[0-9a-f]{8}$/, 'the lamp document names the edition');
    for (let i = 0; i < 40 && (await A.state()).copy !== 2; i++) await A.page.waitForTimeout(200);

    await H.page.goto(base + '/arena/og/hall');
    await A.page.locator('#hallstatus.warn', {hasText: 'інша редакція'}).waitFor({timeout: 9000});

    // Phone with edition 2 joins as a second console.
    await B.page.goto(base + '/arena/og');
    await B.page.locator('#linkstatus', {hasText: 'інша редакція гри'}).waitFor();
    await B.page.locator('.more').click().catch(() => {});
    await B.page.locator('[data-a=menu-game]').click();
    await B.page.locator('[data-a=takeLampEdition]').click();
    await B.page.waitForFunction(() => /Збережено/.test(document.querySelector('#linkstatus')?.textContent) && !/редакція/.test(document.querySelector('#linkstatus').textContent));
    // The phone now shows the running edition's answer.
    await A.page.locator('#c1 [data-a=cell][data-c="0"][data-i="0"]').click();
    await B.page.waitForFunction(() => document.body.innerText.split('\n').some(line => line.trim() === 'Київ'));
    assert.doesNotMatch(await B.page.locator('body').innerText(), /фото й відео на цьому пристрої немає/, 'a game without media is not reported as missing photos');
    assert.equal(await B.page.getByText('Київ — місто-герой').count(), 0);
    assert.deepEqual(errors, []);
    console.log('PASS editions: same id, different content detected on hall and second console; phone takes the running edition from the lamp');
  } finally {
    if (browser) await browser.close();
    sim.kill();
    fs.rmSync(temp, {recursive: true, force: true});
  }
})().catch(error => { console.error(error); process.exitCode = 1; });
