'use strict';
// Browser test of the game editor: open a game from a file, edit a board
// question with a picture, look through cards/final/rules, save to the lamp;
// then build a new game from scratch and find it in the game list.
// Usage: node web_editor_e2e.cjs <lamp-sim binary> <firmware/BrainRing> [screenshot dir]
const assert = require('node:assert/strict');
const fs = require('node:fs'), path = require('node:path');
const { chromium } = require('playwright');
const { startSim, watch, login, shots } = require('./web_sim.cjs');
const [bin, fw, shotDir] = process.argv.slice(2);
if (!bin || !fw) { console.error('usage: web_editor_e2e.cjs <lamp-sim> <firmware/BrainRing> [shots]'); process.exit(2); }
const repo = (() => { let d = path.resolve(fw); while (!fs.existsSync(path.join(d, 'docs/arena'))) { const up = path.dirname(d); if (up === d) throw Error('docs/arena not found'); d = up; } return d; })();
// 2x2 PNG: enough for the media drop zone to make a thumbnail.
const PNG = Buffer.from('iVBORw0KGgoAAAANSUhEUgAAAAIAAAACCAIAAAD91JpzAAAAFklEQVR4nGNkYGD4z8DAwMDAxMDAAAAKEwEBxKuBDQAAAABJRU5ErkJggg==', 'base64');

const errors = [];
(async () => {
  const sim = await startSim(bin, fw);
  const browser = await chromium.launch({ executablePath: process.env.BR_CHROMIUM });
  try {
    const p = await (await browser.newContext({ viewport: { width: 1440, height: 900 } })).newPage();
    watch(p, errors, 'editor');
    const shot = shots(shotDir);
    const saved = () => p.locator('#edStatus', { hasText: /^Збережено$/ }).waitFor({ timeout: 10000 });
    await login(p, sim);
    const game = fs.readFileSync(path.join(repo, 'docs/arena/examples/bible-arena.json'));
    await p.locator('.game-card.add input[type=file]').setInputFiles({ name: 'bible-arena.json', mimeType: 'application/json', buffer: game });
    const card = p.locator('.game-card', { hasText: 'Bible Arena' }).first();
    await card.waitFor({ timeout: 10000 });
    await card.getByRole('button', { name: 'Змінити' }).click();
    await p.locator('#edTree').waitFor();
    await shot(p, '01_game');
    const logo = p.locator('.pic-field', { hasText: 'Логотип на заставці' });
    const oldLogo = await p.evaluate(() => Editor.pkg.logo);
    for (const [name, mimeType] of [['wrong.webm', 'video/webm'], ['damaged.png', 'image/png']]) {
      await logo.locator('input[type=file]').setInputFiles({ name, mimeType, buffer: Buffer.from('not an image') });
      await p.locator('.modal', { hasText: 'Не вдалося відкрити зображення' }).waitFor({ timeout: 4000 });
      await p.locator('.modal button', { hasText: 'Зрозуміло' }).click();
      assert.deepEqual(await p.evaluate(() => Editor.pkg.logo), oldLogo, 'a bad replacement must not erase the previous logo');
    }

    await p.locator('#edTree button', { hasText: 'Поле 1' }).click();
    await p.locator('.ed-cell').first().click();
    await p.locator('#edForm [aria-label="Питання"]').fill('Хто з пророків був проковтнутий великою рибою?');
    await p.locator('#edForm [aria-label="Правильна відповідь"]').fill('Йона');
    await p.locator('.drop input[type=file]').setInputFiles({ name: 'fish.png', mimeType: 'image/png', buffer: PNG });
    await p.locator('.media-list img, .media-list video, .media-list .thumb').first().waitFor({ timeout: 8000 });
    await shot(p, '02_question');
    for (const width of [320, 390, 768, 1024]) {
      await p.setViewportSize({ width, height: 844 });
      const excess = await p.evaluate(() => document.documentElement.scrollWidth - innerWidth);
      assert.ok(excess <= 1, 'editor overflow at ' + width + ': ' + excess + 'px');
      assert.ok(await p.locator('.ed-title').evaluate(n => n.clientWidth >= 120), 'editor title remains editable');
      await p.waitForFunction(() => {
        const nav = document.getElementById('edTree'), chosen = nav.querySelector('[aria-current=true]');
        if (!chosen) return false;
        const track = nav.getBoundingClientRect(), box = chosen.getBoundingClientRect();
        return box.left >= track.left && box.right <= track.right;
      }, null, { timeout: 2000 });
      if (width === 390) await shot(p, '02_question_phone');
    }
    await p.setViewportSize({ width: 1440, height: 900 });
    for (const part of ['Карти', 'Фінал', 'Правила']) { await p.locator('#edTree button', { hasText: part }).click(); await p.locator('#edForm').waitFor(); await shot(p, '03_' + part); }
    assert.equal(await p.locator('#edStatus').innerText(), 'Є незбережені зміни');
    await p.locator('#edSave').click();
    const confirm = p.locator('.modal button.primary');
    if (await confirm.isVisible().catch(() => false)) await confirm.click();
    await saved();
    await shot(p, '04_saved');

    // The edit reached the lamp: the stored package carries the new question.
    const stored = await p.evaluate(() => BR.download('scenario?id=' + encodeURIComponent('bible-arena')));
    assert.match(stored, /"text":"Хто з пророків був проковтнутий великою рибою\?","answer":"Йона"|великою рибою[^}]*Йона/);

    await p.locator('[data-tab=game]').click();
    await p.getByRole('button', { name: 'Створити нову' }).click();
    await p.locator('#edTree button', { hasText: 'Раунд 1' }).click();
    await p.getByRole('button', { name: '+ Питання' }).click();
    await p.locator('#edForm [aria-label="Питання"]').fill('Скільки днів тривав потоп?');
    await p.locator('#edForm [aria-label="Правильна відповідь"]').fill('40');
    await p.locator('#edSave').click();
    await saved();
    await p.locator('[data-tab=game]').click();
    await p.locator('.game-card', { hasText: 'Нова гра' }).first().waitFor({ timeout: 8000 });
    assert.match(await p.locator('.game-card', { hasText: 'Нова гра' }).first().innerText(), /1 питання/);
    await shot(p, '05_home');
    assert.deepEqual(errors, []);
    console.log('PASS web editor: open file, edit question with picture, cards/final/rules, save to lamp, new game from scratch');
  } finally { await browser.close(); sim.stop(); }
})().catch(e => { console.error(e); if (errors.length) console.error(errors.join('\n')); process.exit(1); });
