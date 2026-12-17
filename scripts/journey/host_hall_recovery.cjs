'use strict';
// node scripts/journey/host_hall_recovery.cjs SIM_BIN FW_DIR [SCREENSHOT_DIR]
// Real C++ lamp service, HTTP, browser approval, IndexedDB and downloads.
// Only the unavailable hardware, power cycle and link drop use test seams.
const assert = require('node:assert/strict');
const path = require('node:path');
const { createHash } = require('node:crypto');
const { chromium } = require('playwright');
const [binary, firmware, output] = process.argv.slice(2);
const { startSim, login, watch, shots } = require(path.resolve(firmware, 'tools/lamp-sim/web_sim.cjs'));
const zip = require(path.resolve(firmware, 'web/arena/zip.js'));
const shot = shots(output);
const button = (page, name) => page.getByRole('button', { name, exact: true });
const tab = (p, name) => p.locator('#tabs [data-tab=' + name + ']').click();
const idle = p => p.waitForFunction(() => App.state && !App.busy && App.rev === App.state.rev);
const phase = (p, q, expected) => p.waitForFunction(([q, phase]) =>
  !App.busy && App.state?.arena?.q === q && App.state.arena.phase === phase, [q, expected]);
const current = p => p.evaluate(() => BR.json('GET', 'state'));
const projection = async (sim, classic = false) => {
  const r = await fetch(sim.base + (classic ? '/arena/api/v2/public' : '/arena/scenarios/api/v1/public'));
  assert.equal(r.status, 200);
  return r.json();
};
const press = async (sim, team) => (await (await sim.post('/sim/press', 'team=' + team)).json()).result;
const input = p => p.locator('.game-card.add input[type=file]');
const download = async (page, action) => {
  const [file] = await Promise.all([page.waitForEvent('download'), action.click()]);
  return (await file.createReadStream()).toArray().then(chunks => Buffer.concat(chunks));
};

async function classic(sim, p, hall) {
  // Team numbers in API v2 are physical slots, NOT array offsets.
  await idle(p);
  assert.ok(await p.evaluate(async () => (await act('team.active', { team: 1, on: false })).ok));
  assert.deepEqual((await projection(sim)).teams, [], 'v1 cannot disclose the classic roster');
  const command = op => p.evaluate(async op => {
    const { g, q, ph, tm, tk } = await Classic.state();
    return (await Classic.call('POST', 'cmd', { cid: Classic.cid, n: ++Classic.n, op, g, q, ph, tm, tk })).res;
  }, op);
  assert.equal(await command('open'), 'accepted');
  await hall.locator('.call').waitFor();
  assert.equal(await press(sim, 3), 1);
  const answering = await projection(sim, true);
  assert.deepEqual(answering.teams.map(t => t.i), [1, 3]);
  assert.equal(answering.tm, 3);
  assert.equal(answering.phase, 'answering');
  assert.ok(answering.teams.every(t => !('score' in t)));
  await hall.locator('.floor', { hasText: 'Світанок' }).waitFor();
  assert.equal(await hall.locator('.scores').count(), 0, 'names must not reveal totals');
  await shot(hall, 'classic-third-team');
  assert.equal(await command('correct'), 'accepted');
  assert.equal((await projection(sim, true)).phase, 'result');
  await hall.locator('.floor').waitFor({ state: 'detached' });
  assert.equal(await command('finish'), 'accepted');
  await hall.locator('.podium .first', { hasText: 'Світанок' }).waitFor();
  assert.equal(await hall.locator('.podium .step').count(), 2, 'inactive team has no place');
  await p.waitForFunction(async () => (await BR.json('GET', 'state')).rev === App.rev);
  console.log('PASS Classic v2: physical slots 1 & 3, hidden scores, actual answering and final phases');
}

const digest = bytes => createHash('sha256').update(bytes).digest('hex');
const title = 'Кубок друзів';
const stage = p => p.locator('.game-card', { hasText: title });
const hint = 'Зверніть увагу на колір неба.';
const note = 'Для судді: прийняти обидва варіанти';
const answerMedia = 'Пояснення: світло розсіюється.';
const game = {
  format: 'brainring.arena', version: 1, id: 'together', title, language: 'uk',
  teams: [{ name: 'Леви' }, { name: 'Резерв' }, { name: 'Світло' }, { name: 'Крила' }],
  rules: { reveal: 'onSelect', captureSeconds: 30, answerSeconds: 30 },
  blocks: [{ id: 'round', title: 'Спостереження', kind: 'sequence', questions: [
    { id: 'one', type: 'buzzer', price: 100, text: 'Якого кольору ясне небо?', answer: 'Блакитне',
      notes: 'Уточнити за потреби', media: [
        { type: 'text', show: 'question', src: 'team/hint.txt' },
        { type: 'text', show: 'answer', src: 'answer.txt' },
        { type: 'text', show: 'host', src: 'judge/hint.txt', sha256: digest(note) }
      ] },
    { id: 'two', type: 'buzzer', price: 100, text: 'Що світить удень?', answer: 'Сонце' },
    { id: 'three', type: 'buzzer', price: 100, text: 'Час на роздуми закінчується.', rules: { captureSeconds: 2 } }
  ] }]
};
async function prepareHall(hall) {
  const bytes = Buffer.from(await (await zip.write([
    { name: 'media/damaged.txt', data: 'damaged item' },
    { name: 'media/ready.txt', data: 'ready item' }
  ])).arrayBuffer());
  bytes[bytes.indexOf('damaged item')] = 116;
  await hall.locator('#prepareMedia').setInputFiles({ name: 'assets.zip', mimeType: 'application/zip', buffer: bytes });
  await hall.waitForFunction(() => !document.querySelector('#prepareMedia').disabled);
  assert.equal(await hall.locator('#mediaStatus').textContent(), 'Підготовлено: 1; помилок: 1');
  assert.equal(await hall.evaluate(() => Media.text({ src: 'damaged.txt' })), null);
  assert.equal(await hall.evaluate(() => Media.text({ src: 'ready.txt' })), 'ready item');
  // A loose file may have a completely different local name from the author's
  // path. The exact digest takes precedence over any stale name alias.
  const loose = { name: 'renamed.txt', mimeType: 'text/plain', buffer: Buffer.from('projector copy') };
  await hall.locator('#prepareMedia').setInputFiles(loose);
  await hall.waitForFunction(() => !document.querySelector('#prepareMedia').disabled);
  const read = sha256 => hall.evaluate(sha256 => Media.text({ src: 'assets/ready.txt', sha256 }), sha256);
  assert.equal(await read(digest(loose.buffer)), 'projector copy');
  assert.equal(await read(digest('unavailable')), null);
  console.log('PASS projector preparation: skip damaged entry, preserve next item and match a loose file by digest');
}
async function importAndExport(p) {
  const entries = [
    { name: 'quiz/game.json', data: JSON.stringify(game) },
    { name: 'quiz/media/judge/hint.txt', data: note },
    { name: 'quiz/media/' + digest(answerMedia).slice(0, 12) + '-answer.txt', data: answerMedia },
    { name: 'quiz/media/team/hint.txt', data: hint }
  ];
  const archive = async list => Buffer.from(await (await zip.write(list)).arrayBuffer());
  const bytes = await archive(entries);
  const corrupted = Buffer.from(bytes);
  corrupted[corrupted.indexOf('100')] = 57;
  const file = { name: 'together.brainring', mimeType: 'application/zip' };
  await input(p).setInputFiles({ ...file, buffer: corrupted });
  const failed = p.getByRole('dialog').filter({ hasText: 'game.json' });
  await button(failed, 'Зрозуміло').click();
  assert.equal((await p.evaluate(() => BR.scenarios())).scenarios.length, 0, 'corrupt game never reaches the lamp');
  // Same basename, different audiences, public copy missing: no fallback
  // to the judge's private file, not even through a global alias on disk.
  await input(p).setInputFiles({ ...file, buffer: await archive(entries.slice(0, -1)) });
  await button(p.getByRole('dialog').filter({ hasText: 'team/hint.txt' }), 'Зрозуміло').click();
  assert.equal(await p.evaluate(() => Media.resolve({ src: 'team/hint.txt' })), null);
  assert.equal((await p.evaluate(() => BR.scenarios())).scenarios.length, 0);
  await input(p).setInputFiles({ ...file, buffer: bytes });
  await stage(p).waitFor();
  await tab(p, 'library');
  const bytesOut = await download(p, button(p.locator('.game-row', { hasText: title }), 'Файл гри'));
  await tab(p, 'game');
  const exported = await zip.read(new Blob([bytesOut]));
  const manifest = JSON.parse(await (await exported.find(e => e.name === 'game.json').blob()).text());
  assert.deepEqual(manifest.blocks[0].questions[0].media.map(m => m.sha256), [hint, answerMedia, note].map(digest));
  assert.equal(exported.length, 4);
  return { ...file, buffer: bytesOut };
}

async function play(sim, p, hall, peer) {
  const next = p.locator('#dock button.primary');
  // A classic result is present. Quick start and a file both need a
  // deliberate replacement, even when the scenario API has no arena.
  const old = await current(p);
  assert.equal(old.teams[2].score, 1);
  const replace = p.getByRole('dialog', { name: 'Почати гру з нуля?' });
  const starts = [];
  p.on('request', r => {
    if (r.url().endsWith('/api/v1/cmd') && r.postDataJSON().op === 'session.start') starts.push(r.postDataJSON());
  });
  await button(p.locator('.game-card.quick'), 'Грати').click();
  await replace.waitFor({ timeout: 4000 });
  assert.match(await replace.innerText(), /обнулиться/);
  await button(replace, 'Скасувати').click();
  assert.equal(starts.length, 0);
  assert.equal((await current(p)).teams[2].score, 1);
  await button(stage(p), 'Грати').click();
  await replace.waitFor();
  const revision = old.rev;
  assert.ok(await peer.evaluate(async () => (await act('team.rename', { team: 0, name: 'Нова назва' })).ok));
  await p.waitForFunction(rev => App.state.rev !== rev, revision);
  await button(replace, 'Почати з нуля').click();
  await p.waitForFunction(() => !App.starting);
  assert.equal(starts.length, 0, 'stale confirmation must not replace another state');
  assert.equal((await current(p)).teams[2].score, 1);
  await button(stage(p), 'Грати').click();
  await button(replace, 'Почати з нуля').click();
  await phase(p, -1, 'idle');
  assert.equal(starts.length, 1);
  assert.equal(starts[0].replace, true);
  const session = (await current(p)).arena.session;
  // A withdrawn team retains its own ledger, but is never a ranked winner.
  await p.locator('#adjStep').fill('350');
  await button(p, 'Додати бали: Резерв').click();
  await p.waitForFunction(() => !App.busy && App.state.teams[1].score === 350);
  await tab(p, 'settings');
  await p.locator('#settings-content .team-row input[type=checkbox]').nth(1).uncheck();
  await p.waitForFunction(() => !App.busy && !App.state.teams[1].active);
  await tab(p, 'game');
  await next.click();
  await phase(p, 0, 'ready');
  await hall.getByText(hint, { exact: true }).waitFor();
  await p.locator('details.host-answer summary').click();
  await p.getByText(note, { exact: true }).waitFor();
  const before = await projection(sim);
  assert.deepEqual(before.question.media.map(m => m.sha256), [digest(hint)]);
  assert.ok(!JSON.stringify(before).includes(digest(note)));
  assert.doesNotMatch(JSON.stringify(before), /Блакитне|Уточнити|private\.txt|answer\.txt/);
  await shot(hall, 'question-before-reveal');

  // A second operator is still deciding whether to publish the answer when
  // its link drops. No action in this dialog can affect the following question.
  await phase(peer, 0, 'ready');
  await button(peer, 'Показати відповідь').click();
  const prompt = peer.getByRole('dialog', { name: 'Показати відповідь у залі?' });
  await prompt.waitFor();
  const sent = [];
  peer.on('request', req => { if (req.url().endsWith('/api/v1/cmd')) sent.push(req.postDataJSON().op); });
  await peer.context().setOffline(true);
  await next.click();
  await phase(p, 0, 'open');
  assert.equal(await press(sim, 2), -1);
  assert.equal(await press(sim, 1), 1);
  await phase(p, 0, 'answer');
  await hall.locator('.floor', { hasText: 'Леви' }).waitFor();
  await button(p.locator('#dock'), '+10 с').click();
  await p.waitForFunction(() => !App.busy && App.state.arena.timer.total === 40000);
  await peer.locator('#recovery').waitFor();
  await button(p.locator('.stage'), 'Пауза').click();
  await hall.locator('.pause').waitFor();
  await idle(p);
  const paused = await current(p);
  assert.ok(paused.arena.timer.left > 0 && paused.arena.timer.left < 39500);
  assert.equal(paused.arena.timer.running, false);
  assert.equal(await press(sim, 3), -1);
  assert.ok((await sim.post('/sim/reboot', '')).ok);
  await Promise.all([p.reload(), hall.reload()]);
  await p.waitForFunction(boot => App.state?.arena?.technical && App.state.boot !== boot, paused.boot);
  await hall.locator('.pause', { hasText: 'Технічна пауза' }).waitFor();
  const restored = await current(p);
  assert.equal(restored.arena.session, session);
  assert.equal(restored.arena.player, 0);
  assert.equal(restored.arena.timer.left, paused.arena.timer.left, 'clock frozen across restart');
  assert.equal(restored.arena.timer.running, false);
  await shot(p, 'technical-pause');
  await button(p.locator('#banners'), 'Продовжити гру').click();
  await hall.locator('.floor', { hasText: 'Леви' }).waitFor();
  await hall.getByText(hint, { exact: true }).waitFor();
  await p.waitForFunction(() => !App.busy && App.state.arena.timer.running);
  await hall.waitForFunction(left => Number(document.querySelector('.timer')?.textContent) < Math.ceil(left / 1000), paused.arena.timer.left);
  const request = p.waitForRequest(r => r.url().endsWith('/api/v1/cmd') && r.postDataJSON().op === 'judge');
  await p.locator('#dock button.ok').click();
  await phase(p, 0, 'resolved');
  const verdict = (await request).postDataJSON();
  const duplicate = await p.evaluate(receipt => BR.json('POST', 'cmd', receipt), verdict);
  assert.equal(duplicate.duplicate, true);
  assert.deepEqual((await current(p)).teams.map(t => t.score), [100, 350, 0, 0]);
  await button(p, 'Показати відповідь').click();
  await hall.getByText(answerMedia, { exact: true }).waitFor();
  assert.doesNotMatch(await hall.locator('#screen').innerText(), /Для судді|Уточнити/);
  await next.click();
  await phase(p, 1, 'ready');
  await hall.getByText('Що світить удень?', { exact: true }).waitFor();
  await peer.context().setOffline(false);
  await phase(peer, 1, 'ready');
  if (await prompt.isVisible()) await button(prompt, 'Показати в залі').click();
  assert.deepEqual(sent, [], 'stale confirmation must not send a reveal');
  assert.doesNotMatch(JSON.stringify(await projection(sim)), /Блакитне|Сонце|answer\.txt|private\.txt/);
  assert.equal(await hall.locator('.answer,.media-text').count(), 0);
  // Now the phone takes over. The first answer must not be lost or replayed.
  await peer.locator('#dock button.primary').click();
  await phase(peer, 1, 'open');
  // Persist an unrelated display change while the timer is ticking. Saving a
  // raw millis anchor instead of the remaining duration would gift time here.
  await peer.waitForFunction(async () => (await BR.json('GET', 'state')).arena.timer.left < 28000, null, { polling: 200 });
  const live = await current(peer);
  const committed = peer.waitForRequest(r => r.url().endsWith('/api/v1/cmd') && r.postDataJSON().op === 'reveal');
  await button(peer, 'Текст показано').click();
  await peer.waitForFunction(() => !App.busy && !App.state.arena.textShown);
  const after = await current(peer);
  assert.ok(after.arena.timer.running);
  assert.ok((await sim.post('/sim/reboot', '')).ok);
  await Promise.all([p, peer].map(page => page.waitForFunction(boot =>
    App.state?.boot !== boot && App.state?.arena?.technical, live.boot)));
  const frozen = await current(p);
  assert.equal(frozen.arena.session, session);
  assert.equal(frozen.arena.q, 1);
  assert.ok(frozen.arena.timer.left <= live.arena.timer.left && frozen.arena.timer.left >= after.arena.timer.left,
    'checkpoint must freeze the remaining duration at the last committed command');
  const replay = await peer.evaluate(receipt => BR.json('POST', 'cmd', receipt), (await committed).postDataJSON());
  assert.equal(replay.duplicate, true, 'a committed receipt survives the reboot with its game');
  assert.equal((await current(peer)).arena.technical, true);
  await button(peer.locator('#banners'), 'Продовжити гру').click();
  await peer.waitForFunction(() => !App.busy && App.state.arena.timer.running);
  assert.equal(await press(sim, 3), 1);
  await phase(peer, 1, 'answer');
  await hall.locator('.floor', { hasText: 'Світло' }).waitFor();

  // The controller accepted the verdict in RAM but reported a failed save.
  // A power cut loses it. The old receipt must not silently score on restart.
  const answer = await current(peer);
  assert.ok(answer.persist.ok && answer.arena.player === 2);
  assert.ok((await sim.post('/sim/storage', 'fail=1')).ok);
  const unsaved = peer.waitForRequest(r => r.url().endsWith('/api/v1/cmd') && r.postDataJSON().op === 'judge');
  await peer.locator('#dock button.ok').click();
  await phase(peer, 1, 'resolved');
  await Promise.all([p, peer].map(page => page.locator('#banners .bad').waitFor()));
  assert.equal((await current(peer)).teams[2].score, 100);
  assert.ok((await sim.post('/sim/reboot', '')).ok);
  await Promise.all([p, peer].map(page => page.waitForFunction(boot =>
    App.state?.boot !== boot && App.state?.arena?.technical, answer.boot)));
  const cold = await current(peer);
  assert.equal(cold.arena.session, session);
  assert.equal(cold.arena.phase, 'answer');
  assert.equal(cold.arena.player, 2);
  assert.equal(cold.teams[2].score, 0);
  const rejected = await peer.evaluate(receipt => BR.json('POST', 'cmd', receipt), (await unsaved).postDataJSON());
  assert.equal(rejected.err, 'stale');
  assert.ok((await sim.post('/sim/storage', 'fail=0')).ok);
  await peer.waitForFunction(() => App.state.persist.ok);
  await button(peer.locator('#banners'), 'Продовжити гру').click();
  await peer.waitForFunction(() => !App.busy && !App.state.arena.paused);
  await peer.locator('#dock button.ok').click();
  await phase(p, 1, 'resolved');
  assert.deepEqual((await current(p)).teams.map(t => t.score), [100, 350, 100, 0]);
  await next.click();
  await phase(p, 2, 'ready');
  await next.click();
  await phase(p, 2, 'open');
  await phase(p, 2, 'resolved'); // native deadline, nobody pressed
  assert.equal(await press(sim, 4), -1, 'no late buzz');
  assert.deepEqual((await current(p)).teams.map(t => t.score), [100, 350, 100, 0]);
  console.log('PASS hidden answer, stale reveal dialog, clock +10, reboot, media, saved vs. lost receipts, host transfer, timeout');
  return session;
}

async function finish(p) {
  await button(p.locator('.hall-panel'), 'Завершити гру').click();
  await p.getByRole('dialog', { name: 'Завершити гру?' }).locator('button.bad').click();
  await p.locator('.standings').waitFor();
  await idle(p);
}
async function closeGame(p) {
  await button(p.locator('#dock'), 'Закрити гру').click();
  await stage(p).waitFor();
  await idle(p);
}
async function results(sim, p, hall, session, peer) {
  // The presenting operator should not have to tell a co-host to reopen
  // History. The already visible panel must follow the saved result.
  await tab(peer, 'history');
  await peer.locator('#tab-history .empty').waitFor();
  const panel = p.locator('.hall-panel');
  await button(panel, 'Представити').click();
  await hall.locator('.team-scene', { hasText: 'Леви' }).waitFor();
  await finish(p); // automatic results must replace the presentation
  await peer.waitForFunction(() => App.state?.arena?.state === 'finished' && App.state.persist.ok);
  await peer.locator('#tab-history .item', { hasText: title }).waitFor({ timeout: 5000 });
  assert.ok(await peer.evaluate(() => document.documentElement.scrollWidth <= innerWidth + 1),
    'history must fit the 360px operator screen');
  await shot(peer, 'history-phone');
  await tab(peer, 'game');
  await hall.locator('.podium .first').first().waitFor();
  assert.deepEqual(await hall.locator('.podium .first .name').allTextContents(), ['Леви', 'Світло']);
  assert.deepEqual(await p.locator('.standings tbody tr').evaluateAll(rows =>
    rows.map(r => Array.from(r.cells, c => c.textContent))), [
    ['1', 'Леви', '100'], ['1', 'Світло', '100'], ['3', 'Крила', '0']
  ]);
  await shot(hall, 'tied-winners');
  const ranked = [[0, 1, 100], [2, 1, 100], [3, 3, 0]];
  for (const [label, count] of [['Оголосити наступну команду', 1], ['Оголосити наступну команду', 2],
    ['Сховати місце', 1], ['Оголосити наступну команду', 2], ['Оголосити наступну команду', 3]]) {
    await button(panel, label).click();
    await hall.waitForFunction(n => document.querySelectorAll('.final-row:not(.hidden)').length === n, count);
    await idle(p);
    const state = await projection(sim);
    assert.ok(!state.ranking && state.teams.every(t => !('score' in t)), 'no full scores during reveal');
    assert.equal(state.stage.final.shown, count);
    assert.deepEqual(state.stage.final.ranking.map(r => [r.team, r.place, r.score]), ranked.slice(-count));
  }
  await closeGame(p);
  assert.deepEqual((await projection(sim)).teams, [], 'classic public roster is not on the scenario API');
  await tab(p, 'history');
  const row = p.locator('#tab-history .item', { hasText: title });
  await row.waitFor();
  const bytes = await download(p, button(row, 'JSONL'));
  const [summary, ...events] = bytes.toString().trim().split('\n').map(line => JSON.parse(line));
  assert.equal(summary.session, session);
  assert.equal(summary.played, 3);
  assert.deepEqual(summary.teams.map(t => [t.active, t.score]), [[true, 100], [false, 350], [true, 100], [true, 0]]);
  assert.deepEqual(events.map(e => [e.kind, e.team, e.delta, e.q]), [
    ['adjust', 1, 350, -1], ['award', 0, 100, 0], ['award', 2, 100, 1]
  ]);
  const csv = (await download(p, button(row, 'CSV (Excel)'))).toString();
  await shot(p, 'history');
  assert.deepEqual(await row.locator('.pill').allTextContents(), ['1. Леви — 100', '1. Світло — 100', '3. Крила — 0']);
  assert.equal(await row.locator('.pill.accent').count(), 2);
  assert.match(await row.innerText(), /Резерв — 350 · поза заліком/);
  assert.deepEqual(csv.replace(/^\uFEFF/, '').split('\r\n'), [
    '"Команда";"Бали";"Місце"', '"Леви";"100";"1"', '"Світло";"100";"1"', '"Крила";"0";"3"',
    '"Резерв";"350";"поза заліком"', '',
    '"seq";"дія";"команда";"бали";"питання";"скасовано"',
    '"1";"Корекція";"Резерв";"350";"";""', '"2";"Нараховано";"Леви";"100";"1";""',
    '"3";"Нараховано";"Світло";"100";"2";""'
  ]);
  console.log('PASS team scene, finish, podium, partial final, hidden scores, history and Excel agree with the lamp');
}

async function relocate(sim, peer, file, errors) {
  // The second browser shares neither the laptop's storage nor its window.
  assert.equal(await peer.evaluate(() => Media.resolve({ src: 'hint.txt' })), null);
  await input(peer).setInputFiles(file);
  const replace = peer.getByRole('dialog', { name: 'Оновити гру на лампі?' });
  await button(replace, 'Замінити').click();
  await peer.getByText('Гру «' + title + '» додано на лампу').waitFor();
  await button(stage(peer), 'Репетиція').click();
  const confirm = peer.getByRole('dialog', { name: 'Почати репетицію з нуля?' });
  await button(confirm, 'Почати з нуля').click();
  await phase(peer, -1, 'idle');
  const rehearsal = await current(peer);
  assert.ok(rehearsal.arena.rehearsal);
  assert.deepEqual(rehearsal.teams.map(t => t.score), [0, 0, 0, 0]);
  const hall = await peer.context().newPage();
  watch(hall, errors, 'new hall');
  await hall.setViewportSize({ width: 1200, height: 800 });
  await hall.goto(sim.base + '/arena/scenarios/public');
  if (await hall.locator('#placeSkip').isVisible()) await hall.locator('#placeSkip').click();
  await peer.locator('#dock button.primary').click();
  await phase(peer, 0, 'ready');
  await hall.getByText(hint, { exact: true }).waitFor();
  await peer.locator('details.host-answer summary').click();
  await peer.getByText(note, { exact: true }).waitFor();
  assert.doesNotMatch(await hall.locator('#screen').innerText(), /Для судді|розсіюється|Блакитне/);
  await peer.locator('#toasts .toast').first().waitFor({ state: 'detached' });
  const layout = await peer.evaluate(() => {
    const box = document.querySelector('#dock button.primary').getBoundingClientRect();
    return { overflow: document.documentElement.scrollWidth - innerWidth, height: box.height,
      visible: box.left >= 0 && box.right <= innerWidth + 1 && box.top >= 0 && box.bottom <= innerHeight + 1 };
  });
  assert.ok(layout.overflow <= 1 && layout.visible && layout.height >= 44,
    'phone next action must be fully visible: ' + JSON.stringify(layout));
  await shot(peer, 'rehearsal-phone');
  await finish(peer);
  await closeGame(peer);
  await tab(peer, 'history');
  await peer.locator('#tab-history .item').first().waitFor();
  assert.equal(await peer.locator('#tab-history .item').count(), 1, 'rehearsal must not change real history');
  console.log('PASS exported game with local media on a clean browser; rehearsal does not add another result');
}

async function main() {
  const sim = await startSim(binary, firmware, 'teams=3&n1=Маяк&n2=Резерв&n3=Світанок&auto=0&answer=60', 'browser');
  let browser;
  const errors = [];
  try {
    browser = await chromium.launch({ executablePath: process.env.BR_CHROMIUM });
    const ctx = await browser.newContext({ viewport: { width: 1366, height: 820 }, reducedMotion: 'reduce' });
    ctx.setDefaultTimeout(10000);
    const p = await ctx.newPage(), hall = await ctx.newPage();
    watch(p, errors, 'host'); watch(hall, errors, 'hall');
    await login(p, sim);
    await hall.setViewportSize({ width: 1280, height: 720 });
    await hall.goto(sim.base + '/arena/scenarios/public');
    if (await hall.locator('#placeSkip').isVisible()) await hall.locator('#placeSkip').click();
    await prepareHall(hall);
    await classic(sim, p, hall);
    const file = await importAndExport(p);
    const phone = await browser.newContext({ viewport: { width: 360, height: 800 }, isMobile: true, hasTouch: true, reducedMotion: 'reduce' });
    phone.setDefaultTimeout(10000);
    const peer = await phone.newPage();
    watch(peer, errors, 'phone');
    await login(peer, sim);
    const session = await play(sim, p, hall, peer);
    await results(sim, p, hall, session, peer);
    await relocate(sim, peer, file, errors);
    assert.deepEqual(errors, []);
  } catch (error) {
    console.error('Page errors:', errors);
    if (browser && output) for (const [i, pg] of browser.contexts().flatMap(c => c.pages()).entries()) {
      await shot(pg, 'failure-' + i).catch(() => {});
    }
    throw error;
  } finally {
    if (browser) await browser.close();
    sim.stop();
  }
}
main().catch(error => { console.error(error); process.exitCode = 1; });
