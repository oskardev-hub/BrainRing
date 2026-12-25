'use strict';
// Browser test of team videos, from the editor to the hall screen:
//  * editor: two teams get different videos, the third none; a broken file is refused
//    with a plain message; name and length are shown; one video replaced, one removed;
//  * pult + hall: present, pause, continue, restart, skip, next team; the pult never
//    plays the sound itself; the hall window is closed and reopened and continues;
//    a missing file and a damaged file show the team photo and a message on the pult,
//    then recover in place when restored; a late intro can't play over the next scene;
//    the sound check reports the hall's permission;
//  * the game file (.brainring) carries the videos to another computer (a fresh
//    browser profile) and plays there; nothing is fetched from the internet.
// Needs ffmpeg (WebM test clips). Usage: node web_team_video_e2e.cjs <lamp-sim> <firmware/BrainRing> [shots]
const assert = require('node:assert/strict');
const fs = require('node:fs'), os = require('node:os'), path = require('node:path');
const { execFileSync } = require('node:child_process');
const { chromium } = require('playwright');
const { startSim, watch, login, shots, sleep } = require('./web_sim.cjs');
const [bin, fw, shotDir] = process.argv.slice(2);
if (!bin || !fw) { console.error('usage: web_team_video_e2e.cjs <lamp-sim> <firmware/BrainRing> [shots]'); process.exit(2); }

const tmp = fs.mkdtempSync(path.join(os.tmpdir(), 'br-tv-'));
function clip(name, seconds, color, freq) {
  const out = path.join(tmp, name);
  execFileSync('ffmpeg', ['-hide_banner', '-loglevel', 'error', '-y', '-f', 'lavfi', '-i', `color=c=${color}:size=320x180:rate=25:duration=${seconds}`,
    '-f', 'lavfi', '-i', `sine=frequency=${freq}:duration=${seconds}`, '-c:v', 'libvpx', '-b:v', '150k', '-c:a', 'libopus', '-shortest', out]);
  return { name, mimeType: 'video/webm', buffer: fs.readFileSync(out) };
}
const errors = [], external = [];
async function context(browser) {
  const ctx = await browser.newContext({ viewport: { width: 1440, height: 900 }, acceptDownloads: true });
  // Offline proof: everything comes from the lamp (127.0.0.1) or this computer.
  await ctx.route('**/*', route => { const u = new URL(route.request().url()); if (['127.0.0.1', 'localhost'].includes(u.hostname) || u.protocol === 'blob:' || u.protocol === 'data:') return route.continue(); external.push(u.href); return route.abort(); });
  return ctx;
}
async function openHall(ctx, sim, place) {
  const hall = await ctx.newPage(); watch(hall, errors, 'hall');
  await hall.setViewportSize({ width: 1280, height: 720 });
  await hall.goto(sim.base + '/arena/scenarios/public');
  await hall.locator('#screen').waitFor();
  if (place) await clickHall(hall);
  return hall;
}
// The host's one click on the hall window (placement button when shown, else the picture).
async function clickHall(hall) {
  const skip = hall.locator('#place button', { hasText: 'Залишити у вікні' });
  if (await skip.isVisible().catch(() => false)) await skip.click(); else await hall.mouse.click(640, 360);
}
// On the finished test tab, delay one real local WebM lookup past the scene
// change. A detached video can still play sound even if it never becomes visible.
async function checkLateIntro(hall, hash) {
  await hall.evaluate(() => {
    const load = Media.url.bind(Media), play = HTMLMediaElement.prototype.play, revoke = URL.revokeObjectURL;
    window.late = { played: false, released: false };
    Media.url = async ref => {
      late.url = await load(ref);
      await new Promise(resolve => { late.release = resolve; });
      return late.url;
    };
    HTMLMediaElement.prototype.play = function () {
      if (this.src === late.url) late.played = true;
      return play.call(this);
    };
    URL.revokeObjectURL = url => { if (url === late.url) late.released = true; revoke(url); };
  });
  const snapshot = { boot: 100, session: 1, mode: 'arena', teams: [], rev: 1, view: 'intro', stage: { intro: { type: 'video', sha256: hash } } };
  await hall.route('**/arena/scenarios/api/v1/public*', route => route.fulfill({ json: snapshot }));
  await hall.waitForFunction(() => late.url && late.release, null, { timeout: 8000 });
  snapshot.view = 'blank'; snapshot.rev++;
  await hall.locator('body[data-view=blank]').waitFor({ state: 'attached', timeout: 8000 });
  await hall.evaluate(() => late.release());
  await hall.waitForFunction(() => late.played || late.released, null, { timeout: 3000 });
  assert.deepEqual(await hall.evaluate(() => [late.played, late.released]), [false, true], 'discard a late intro without playing it');
}
const hallVideo = hall => hall.evaluate(() => { const v = document.querySelector('.team-scene.has-video video'); return v ? { paused: v.paused, time: v.currentTime, duration: v.duration, muted: v.muted } : null; });
const tvLine = pult => pult.locator('#tvLine').innerText();
async function until(fn, what, ms = 8000) { const end = Date.now() + ms; let last; while (Date.now() < end) { last = await fn(); if (last) return last; await sleep(150); } throw Error('timeout: ' + what + ' (last ' + JSON.stringify(last) + ')'); }

(async () => {
  const lions = clip('lions.webm', 6, 'red', 440), tigers = clip('tigers.webm', 4, 'blue', 660), lions2 = clip('lions-2.webm', 5, 'green', 550);
  const broken = { name: 'broken.webm', mimeType: 'video/webm', buffer: Buffer.from('this is not a video'.repeat(50)) };
  const audioOnly = { name: 'only-sound.webm', mimeType: 'video/webm', buffer: execFileSync('ffmpeg',
    ['-hide_banner', '-loglevel', 'error', '-f', 'lavfi', '-i', 'sine=frequency=440:duration=1', '-c:a', 'libopus', '-f', 'webm', '-']) };
  const sim = await startSim(bin, fw, 'teams=3');
  const browser = await chromium.launch({ executablePath: process.env.BR_CHROMIUM });
  const shot = shots(shotDir);
  try {
    const ctx = await context(browser);
    const pult = await ctx.newPage(); watch(pult, errors, 'pult');
    await login(pult, sim);
    // Both aliases must survive a repeated import without rewriting the payload.
    await pult.evaluate(async () => {
      const data = new Uint8Array([4, 9, 5]);
      const first = await Media.put(new File([data], 'one.webm', { type: 'video/webm' }));
      const original = IDBObjectStore.prototype.put;
      let writes = 0;
      try {
        IDBObjectStore.prototype.put = function(value, key) {
          if (key === first) writes++;
          return original.call(this, value, key);
        };
        await Media.put(new File([data], 'two.webm', { type: 'video/webm' }));
      } finally { IDBObjectStore.prototype.put = original; }
      if (writes || !(await Media.resolve({src:'one.webm'})) || !(await Media.resolve({src:'two.webm'}))) throw Error('Repeated media import');
    });

    // ---- editor: a game with three teams, two videos, one broken file refused
    await pult.getByRole('button', { name: 'Створити вручну' }).first().click();
    await pult.locator('#edTree button', { hasText: 'Раунд 1' }).click();
    await pult.getByRole('button', { name: '+ Питання' }).click();
    await pult.locator('#edForm [aria-label="Питання"]').fill('Скільки днів тривав потоп?');
    await pult.locator('#edForm [aria-label="Правильна відповідь"]').fill('40');
    await pult.locator('#edTree button', { hasText: 'Гра й команди' }).click();
    for (let i = 0; i < 3; i++) await pult.getByRole('button', { name: '+ Команда' }).click();
    const team = i => pult.locator('.team-edit').nth(i);
    for (let i = 0; i < 3; i++) assert.match(await team(i).locator('.video-field').innerText(), /Завантажити відео/, 'visible upload action on every team card');
    // Real, distinct PNG fixtures: an empty hero box or initials are not evidence
    // that a missing clip successfully fell back to the correct team's picture.
    for (const i of [0, 1]) {
      const png = await pult.evaluate(i => {
        const canvas = document.createElement('canvas');
        canvas.width = 256 + i; canvas.height = 256;
        const ctx = canvas.getContext('2d');
        ctx.fillStyle = ['#164ea8', '#087077'][i]; ctx.fillRect(0, 0, canvas.width, 256);
        ctx.fillStyle = 'white'; ctx.font = 'bold 120px sans-serif'; ctx.textAlign = 'center';
        ctx.fillText(String(i + 1), 128, 168);
        return canvas.toDataURL().split(',')[1];
      }, i);
      await team(i).locator('.pic-field input[type=file]').first().setInputFiles({
        name: 'team' + i + '.png', mimeType: 'image/png', buffer: Buffer.from(png, 'base64')
      });
      await pult.waitForFunction(i => !Editor.mediaBusy && !!Editor.pkg.teams[i].photo?.sha256, i, { timeout: 4000 });
    }
    const checkPhoto = i => hall.waitForFunction(i => {
      const image = document.querySelector('.team-scene:not(.has-video) .hero img');
      return image && image.complete && image.naturalWidth === 256 + i;
    }, i, { timeout: 5000 });
    // Delay a real local file read. A save or export cannot silently lose
    // the host's just-selected clip while the browser is still decoding it.
    await pult.evaluate(() => {
      const decode = Editor.storeVideo;
      Editor.storeVideo = async function (file) {
        await new Promise(resolve => { window.resumeLocalRead = resolve; });
        Editor.storeVideo = decode;
        return this.storeVideo(file);
      };
      const revoke = URL.revokeObjectURL.bind(URL);
      window.cleaned = new Set();
      URL.revokeObjectURL = u => { cleaned.add(u); revoke(u); };
    });
    await team(0).locator('.video-field input[type=file]').setInputFiles(lions);
    await pult.waitForFunction(() => window.resumeLocalRead);
    assert.ok(await pult.locator('#edSave').isDisabled(), 'cannot save an incomplete attachment');
    assert.ok(await pult.getByRole('button', { name: 'Зберегти файл гри', exact: true }).isDisabled());
    await pult.evaluate(() => resumeLocalRead());
    await team(0).locator('.video-field', { hasText: 'lions.webm · 0:06' }).waitFor({ timeout: 10000 });
    assert.ok(await pult.locator('#edSave').isEnabled());
    const previewButton = team(0).getByRole('button', { name: /Перегляд відео/ });
    await previewButton.press('Enter');
    await pult.waitForFunction(() => document.querySelector('.video-field video')?.paused === false);
    assert.ok(await team(0).locator('video').evaluate(v => v.muted));
    const oldUrl = await team(0).locator('video').evaluate(v => v.src);
    await pult.locator('#edTree button', { hasText: 'Правила' }).click();
    assert.ok(await pult.evaluate(u => cleaned.has(u), oldUrl), 'leaving a form releases the clip');
    await pult.locator('#edTree button', { hasText: 'Гра й команди' }).click();
    await team(0).locator('.video-field', { hasText: 'lions.webm · 0:06' }).waitFor({ timeout: 10000 });
    await team(1).locator('.video-field input[type=file]').setInputFiles(tigers);
    await team(1).locator('.video-field', { hasText: 'tigers.webm · 0:04' }).waitFor({ timeout: 10000 });
    await team(2).locator('.video-field input[type=file]').setInputFiles(broken);
    await pult.locator('.modal', { hasText: 'Відео не відтворюється' }).waitFor({ timeout: 10000 });
    await shot(pult, '01_editor_broken_refused');
    await pult.locator('.modal button', { hasText: 'Зрозуміло' }).click();
    assert.match(await team(2).locator('.video-field').innerText(), /Завантажити відео/, 'broken file not attached');
    await team(2).locator('.video-field input[type=file]').setInputFiles(audioOnly);
    await pult.locator('.modal', { hasText: 'Відео не відтворюється' }).waitFor({ timeout: 12000 });
    await pult.locator('.modal button', { hasText: 'Зрозуміло' }).click();
    assert.equal(await pult.evaluate(() => !!Editor.pkg.teams[2].video), false, 'an audio stream is not a team video');
    await shot(pult, '02_editor_videos');
    await pult.locator('#edSave').click();
    await pult.locator('#edStatus', { hasText: /^Збережено$/ }).waitFor({ timeout: 10000 });

    // ---- sound check before the game: hall closed, then open (no click yet), then clicked
    await pult.locator('[data-tab=game]').click();
    await pult.locator('#hallSound button').click();
    await pult.locator('#hallSound', { hasText: 'немає відповіді в цьому браузері' }).waitFor({ timeout: 5000 });
    let hall = await openHall(ctx, sim, false);
    await pult.locator('#hallSound button').click();
    const before = await until(async () => { const t = await pult.locator('#hallSound').innerText(); return /працює|клацніть/.test(t) && t; }, 'sound check answer');
    await clickHall(hall); // one click on the hall window
    await pult.locator('#hallSound button').click();
    await pult.locator('#hallSound', { hasText: 'працює' }).waitFor({ timeout: 5000 });

    // ---- start and present team 1
    const card = pult.locator('.game-card', { hasText: 'Нова гра' }).first();
    await card.locator('button.primary').click();
    const panel = pult.locator('.hall-panel'); await panel.waitFor({ timeout: 10000 });
    await panel.locator('select').first().selectOption({ index: 0 });
    await panel.getByRole('button', { name: 'Представити' }).click();
    await until(async () => { const v = await hallVideo(hall); return v && !v.paused && v.time > 0.4 && v; }, 'team 1 video plays');
    await until(async () => /▶ lions\.webm · 0:0\d \/ 0:06/.test(await tvLine(pult)), 'pult shows the playing video');
    assert.equal(await pult.evaluate(() => [...document.querySelectorAll('video,audio')].filter(m => !m.paused).length), 0, 'no sound on the pult');
    await shot(hall, '03_hall_video');
    await shot(pult, '04_pult_video');

    await pult.locator('#tvToggle').click();
    const paused = await until(async () => { const v = await hallVideo(hall); return v && v.paused && v; }, 'pause');
    await sleep(800);
    assert.ok(Math.abs((await hallVideo(hall)).time - paused.time) < 0.05, 'stays paused');
    await until(async () => /Пауза/.test(await tvLine(pult)), 'pult shows pause');
    await pult.locator('#tvToggle').click();
    await until(async () => { const v = await hallVideo(hall); return v && !v.paused && v.time > paused.time + 0.2; }, 'continue');
    await pult.getByRole('button', { name: '↺ Спочатку' }).click();
    await until(async () => { const v = await hallVideo(hall); return v && !v.paused && v.time < 1; }, 'restart');

    // Same team and session, but an obsolete boot: a stale host must not
    // be able to skip the current clip.
    await pult.evaluate(() => {
      const s = App.state;
      BR.channel.postMessage({ tv: { cmd: 'skip', boot: s.boot + 1, session: s.arena.session, team: s.arena.stage.team.index } });
    });
    await sleep(250);
    assert.equal((await hallVideo(hall))?.paused, false, 'a previous boot cannot control this clip');
    // Halt local playback on a lost hall link and resume the same team
    // without counting the outage as elapsed video time.
    const projection = '**/arena/scenarios/api/v1/public*';
    await hall.route(projection, route => route.abort('failed'));
    await hall.locator('#net.on').waitFor({ timeout: 7500 });
    assert.equal(await hall.locator('.team-video video').count(), 0, 'no video left on a stale screen');
    await until(async () => /відновлює зв’язок/.test(await tvLine(pult)), 'host sees the outage');
    assert.equal(await pult.locator('#tvToggle').isVisible(), false);
    const savedAt = await hall.evaluate(() => JSON.parse(localStorage.getItem('br.tv')).time);
    await shot(hall, '04_hall_reconnecting');
    await sleep(1600);
    await hall.unroute(projection);
    const resumed = await until(async () => { const v = await hallVideo(hall); return v && !v.paused && v; }, 'resume after outage');
    assert.ok(resumed.time >= savedAt - .25 && resumed.time < savedAt + 1, 'resume from last confirmed frame');
    await pult.getByRole('button', { name: '↺ Спочатку' }).click();
    await until(async () => { const v = await hallVideo(hall); return v && !v.paused && v.time < 1; }, 'restart after reconnect');

    // ---- close and reopen the hall window: it continues the same video
    await sleep(1200);
    const was = (await hallVideo(hall)).time;
    await hall.close();
    await sleep(500);
    hall = await openHall(ctx, sim, true);
    const again = await until(async () => { const v = await hallVideo(hall); return v && !v.paused && v; }, 'reopened hall plays');
    assert.ok(again.time >= was - 0.3, `reopened hall continues (${again.time} >= ${was})`);

    // ---- skip, then next team (other video), then the team without video
    await pult.getByRole('button', { name: '⏭ Пропустити' }).click();
    await checkPhoto(0);
    await until(async () => /пропущено/.test(await tvLine(pult)), 'skip message');
    await shot(hall, '05_hall_skipped_photo');
    // Hold team 2's local lookup until the host has skipped its presentation.
    await hall.evaluate(() => {
      const load = Media.url.bind(Media);
      Media.url = async ref => {
        Media.url = load;
        await new Promise(resolve => { window.finishLookup = resolve; });
        return load(ref);
      };
    });
    await panel.getByRole('button', { name: /Далі: Команда 2/ }).click();
    await hall.waitForFunction(() => !!window.finishLookup, null, { timeout: 5000 });
    await until(async () => /завантажується/.test(await tvLine(pult)), 'team 2 loading');
    await pult.getByRole('button', { name: '⏭ Пропустити' }).click();
    await until(async () => /пропущено/.test(await tvLine(pult)), 'skip before lookup resolves');
    await hall.evaluate(() => finishLookup());
    await hall.waitForFunction(() => document.querySelector('.team-video video')?.readyState >= 1, null, { timeout: 5000 });
    assert.equal(await hallVideo(hall), null, 'late load must not replace the team photo');
    assert.equal(await hall.locator('.team-video video').evaluate(v => v.paused), true, 'late load must stay silent');
    await pult.getByRole('button', { name: '↺ Спочатку' }).click();
    await until(async () => { const v = await hallVideo(hall); return v && !v.paused && Math.round(v.duration) === 4; }, 'team 2 video plays');
    await until(async () => /tigers\.webm/.test(await tvLine(pult)), 'pult shows team 2 video');
    await panel.getByRole('button', { name: /Далі: Команда 3/ }).click();
    await hall.locator('.team-scene:not(.has-video) .hero-mark').waitFor({ timeout: 5000 });
    await until(async () => /немає відео/.test(await tvLine(pult)), 'no-video message');

    // ---- a missing and a damaged file: photo on the hall, plain message on the pult, game goes on
    const shaOf = i => pult.evaluate(async i => { const pkg = BRPack.fromJsonl(await BR.download('scenario?id=' + encodeURIComponent(App.state.arena.scenario), 96 * 1024)); return pkg.teams[i].video.sha256; }, i);
    const [sha1, sha2] = [await shaOf(0), await shaOf(1)];
    await pult.evaluate(async ([a, b]) => { const db = await Media.open(); await new Promise(ok => { const t = db.transaction('files', 'readwrite'); t.objectStore('files').delete(a); t.objectStore('files').put(new Blob(['damaged'], { type: 'video/webm' }), b); t.oncomplete = ok; }); }, [sha1, sha2]);
    await hall.evaluate(() => BR.channel && BR.channel.postMessage({ media: Date.now() }));
    await panel.locator('select').first().selectOption({ index: 0 });
    await panel.getByRole('button', { name: 'Представити' }).click();
    await until(async () => /Файлу відео немає/.test(await tvLine(pult)), 'missing-file message');
    await checkPhoto(0);
    await shot(pult, '06_pult_missing');
    // Recover in the current presentation. No switching teams or reopening windows.
    await hall.locator('#prepareMedia').setInputFiles(lions);
    await hall.locator('#mediaStatus', { hasText: 'Підготовлено: 1' }).waitFor({ state: 'attached' });
    await until(async () => { const v = await hallVideo(hall); return v && !v.paused && v.time > .1; }, 'missing clip restored on hall');
    await until(async () => /▶ lions\.webm/.test(await tvLine(pult)), 'pult sees recovered video');
    await panel.getByRole('button', { name: /Далі: Команда 2/ }).click();
    await until(async () => /пошкоджено|не відтворює/.test(await tvLine(pult)), 'damaged-file message');
    await checkPhoto(1);
    // Repair a damaged clip from the other tab (BroadcastChannel path).
    await pult.evaluate(async data => prepareMediaFiles([new File([data], 'tigers.webm', { type: 'video/webm' })]), new Uint8Array(tigers.buffer));
    await until(async () => { const v = await hallVideo(hall); return v && !v.paused && v.time > .1; }, 'damaged clip restored from pult');
    await until(async () => /▶ tigers\.webm/.test(await tvLine(pult)), 'pult sees repaired video');
    await pult.locator('#dock button.primary').click(); // the game goes on
    await hall.locator('.team-scene').waitFor({ state: 'detached', timeout: 8000 });

    // ---- editor again: replace team 1 video, remove team 2 video; export the game file
    await pult.locator('[data-tab=library]').click().catch(() => {});
    await pult.evaluate(() => showTab('library'));
    const libCard = pult.locator('.item, .game-card', { hasText: 'Нова гра' }).first();
    await libCard.getByRole('button', { name: 'Змінити' }).click();
    await pult.locator('#edTree button', { hasText: 'Гра й команди' }).click();
    await team(0).locator('.video-field input[type=file]').setInputFiles(lions2);
    await team(0).locator('.video-field', { hasText: 'lions-2.webm · 0:05' }).waitFor({ timeout: 10000 });
    await team(1).locator('.video-field button', { hasText: 'Видалити' }).click();
    assert.match(await team(1).locator('.video-field').innerText(), /Завантажити відео/);
    await pult.locator('#edSave').click();
    const confirm = pult.locator('.modal button.primary');
    if (await confirm.isVisible().catch(() => false)) await confirm.click();
    await pult.locator('#edStatus', { hasText: /^Збережено$/ }).waitFor({ timeout: 10000 });
    await pult.evaluate(() => showTab('library'));
    const [download] = await Promise.all([pult.waitForEvent('download'), pult.locator('.item, .game-card', { hasText: 'Нова гра' }).first().getByRole('button', { name: 'Файл гри' }).click()]);
    // (headless Chromium may name blob downloads "download"; the browser's own name is checked in the app)
    const file = path.join(tmp, 'exported.brainring'); await download.saveAs(file);
    assert.equal(fs.readFileSync(file).subarray(0, 2).toString(), 'PK', 'a ZIP game file');
    assert.ok(fs.statSync(file).size > lions2.buffer.length, 'the game file carries the video');

    // ---- another computer: fresh browser profile, open the game file, play the video
    const ctx2 = await context(browser);
    const pult2 = await ctx2.newPage(); watch(pult2, errors, 'pult2');
    // A game is running on the lamp, so the second computer lands on the game tab.
    await login(pult2, sim, '#tabs');
    await pult2.evaluate(() => showTab('library'));

    // Missing media must be called out before the lamp gets any import request.
    const incomplete = pult2.evaluate(async encoded => {
      const entries = await BRZip.read(new Blob([Uint8Array.from(atob(encoded), c => c.charCodeAt(0))]));
      const game = entries.find(entry => entry.name === 'game.json');
      const archive = await BRZip.write([{ name: 'game.json', data: await game.blob() }]);
      return importGameFile(new File([archive], 'incomplete.brainring'));
    }, fs.readFileSync(file).toString('base64'));
    const warning = pult2.locator('.modal').filter({ hasText: 'Не всі медіа доступні' });
    await warning.waitFor();
    await warning.getByRole('button', { name: 'Скасувати' }).click();
    assert.equal(await incomplete, false, 'cancel incomplete import before saving');
    await pult2.locator('input[type=file][accept*=".brainring"]').first().setInputFiles(file);
    // The existing game is on the same lamp. IndexedDB import can finish at
    // different times; actually observe its confirmation and final upload.
    const replace = pult2.getByRole('dialog', { name: 'Оновити гру на лампі?', exact: true });
    await replace.waitFor();
    const savedImport = pult2.waitForResponse(r => {
      const u = new URL(r.url());
      return r.request().method() === 'PUT' && u.pathname.endsWith('/scenario') && u.searchParams.get('final') === '1';
    });
    await replace.getByRole('button', { name: 'Замінити', exact: true }).click();
    const imported = await savedImport;
    assert.ok(imported.ok() && (await imported.json()).ok, 'the fresh pult committed its replacement package');
    const hall2 = await openHall(ctx2, sim, true);
    await pult2.evaluate(() => showTab('library'));
    await pult2.locator('.game-row', { hasText: 'Нова гра' }).first().getByRole('button', { name: 'Грати' }).click();
    await pult2.locator('.modal', { hasText: 'Замінити поточну гру?' }).waitFor({ timeout: 8000 });
    await pult2.locator('.modal button', { hasText: 'Закрити й почати' }).click();
    const panel2 = pult2.locator('.hall-panel'); await panel2.waitFor({ timeout: 10000 });
    await panel2.locator('select').first().selectOption({ index: 0 });
    await panel2.getByRole('button', { name: 'Представити' }).click();
    await until(async () => { const v = await hallVideo(hall2); return v && !v.paused && Math.round(v.duration) === 5; }, 'replaced video plays on the other computer');
    await shot(hall2, '07_other_computer_video');
    await panel2.getByRole('button', { name: /Далі: Команда 2/ }).click();
    await until(async () => /немає відео/.test(await pult2.locator('#tvLine').innerText()), 'removed video stays removed');

    await checkLateIntro(hall, sha1);
    assert.deepEqual(external, [], 'no internet requests');
    assert.deepEqual(errors, []);
    console.log(`PASS web team video: editor upload/refuse/replace/remove, present/pause/continue/restart/skip/next, hall reopen continues, missing+damaged file fall back to photo, sound check (before a click: ${before.split('\n')[1]}), .brainring to a fresh profile, offline`);
  } catch (e) { if (shotDir) for (const c of browser.contexts()) for (const pg of c.pages()) await pg.screenshot({ path: path.join(shotDir, 'fail-' + Math.random().toString(36).slice(2, 6) + '.png') }).catch(() => {}); throw e; } finally { await browser.close(); sim.stop(); fs.rmSync(tmp, { recursive: true, force: true }); }
})().catch(e => { console.error(e); if (errors.length) console.error(errors.join('\n')); process.exit(1); });
