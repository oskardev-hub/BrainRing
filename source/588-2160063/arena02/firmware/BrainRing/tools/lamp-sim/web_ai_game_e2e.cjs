'use strict';
// An AI-made HTML game on the real pult: the lamp engine catches the buttons
// and owns the score.   node tools/lamp-sim/web_ai_game_e2e.cjs SIM_BIN FW_DIR [SCREENSHOT_DIR]
const assert = require('node:assert/strict'), path = require('node:path'), { execFileSync } = require('node:child_process'), fs = require('node:fs');
const { chromium } = require('playwright');
const { startSim, watch, login, shots, sleep } = require('./web_sim.cjs');
(async () => {
  const [bin, fw, out] = process.argv.slice(2), sim = await startSim(bin, fw, 'teams=4&n1=A&n2=B&n3=C&n4=D');
  const browser = await chromium.launch({ executablePath: process.env.BR_CHROMIUM }), errors = [], shot = shots(out);
  try {
    // The simulator must enforce the same policy as the lamp.
    const policy = /Policy\[\]="([^"]+)"/.exec(fs.readFileSync(path.join(fw, 'src/adapters/ScenarioHttp.h'), 'utf8'))[1];
    assert.equal((await fetch(sim.base + '/arena/scenarios')).headers.get('content-security-policy'), policy);
    const ctx = await browser.newContext({ viewport: { width: 1440, height: 900 }, acceptDownloads: true }), pult = await ctx.newPage(); watch(pult, errors, 'pult'); pult.setDefaultTimeout(8000);
    await login(pult, sim); await pult.waitForFunction(() => App.library && !App.libraryLoading);
    const [kit] = await Promise.all([pult.waitForEvent('download'), pult.getByRole('button', { name: 'Скачати набір для ШІ' }).click()]);
    assert.equal(kit.suggestedFilename(), 'BrainRing-dlia-SHI.zip');
    // The kit as downloaded: complete, and its packer builds the sample with the season scenes inside.
    const kitDir = path.join(sim.store, 'kit'); fs.mkdirSync(kitDir); execFileSync('python3', ['-I', '-m', 'zipfile', '-e', await kit.path(), kitDir]);
    for (const name of ['AGENTS.md', 'proba.html', 'gra/sezon.js', 'pryklady/velyka/gra.js']) assert.ok(fs.existsSync(path.join(kitDir, name)), name);
    assert.match(execFileSync('python3', ['-B', path.join(kitDir, 'zibraty.py'), path.join(kitDir, 'pryklady/koleso'), path.join(sim.store, 'from-kit.zip')], { encoding: 'utf8' }), /файлів: 6/);
    // The downloaded player got its runtime from the lamp and works from disk.
    const alone = await ctx.newPage(); watch(alone, errors, 'proba'); await alone.goto('file://' + path.join(kitDir, 'proba.html')); await alone.setInputFiles('#open', path.join(sim.store, 'from-kit.zip')); await alone.frameLocator('#hall iframe').locator('h1').first().waitFor(); await alone.close();
    const make = (name, from = name) => { const file = path.join(sim.store, name + '.zip'); execFileSync('python3', ['-B', path.join(fw, 'web/ai-kit/zibraty.py'), path.join(fw, 'web/ai-kit', from), file]); return file; };
    const openGame = file => pult.locator('.game-card input[type=file]').setInputFiles(file);
    const row = title => pult.locator('#ai-games .item', { hasText: title });
    const act = (name, exact = true) => pult.locator('.ai-actions').getByRole('button', { name, exact }).click();
    const press = n => sim.post('/sim/press', 'team=' + n);
    const phase = name => pult.waitForFunction(n => App.state.arena?.phase === n, name);
    // The lamp's own light and sound cue: 3 is «correct», 4 is «wrong».
    const cue = async n => { for (let i = 0; i < 30; i++) { if (await pult.evaluate(async () => (await (await fetch('/arena/scenarios/api/v1/public')).json()).signal) === n) return; await sleep(100); } assert.fail('no lamp cue ' + n); };
    const score = (team, value) => pult.waitForFunction(([t, v]) => App.state.teams[t - 1].score === v, [team, value]);
    let hall = pult.frameLocator('.ai-stage iframe');
    const clean = async () => assert.equal(await pult.locator('.ai-errors pre').textContent(), '');

    await openGame(make('gra')); await row('Поле запитань').getByRole('button', { name: 'Грати' }).click();
    await hall.locator('h1', { hasText: 'Поле запитань' }).waitFor();
    await act('Почати гру'); await act('Космос 200'); await act('Відкрити кнопки'); await phase('open');
    await press(2); await press(1); await hall.locator('.hot', { hasText: 'Блакитні' }).waitFor(); assert.equal(await hall.locator('html').getAttribute('data-season'), await pult.locator('html').getAttribute('data-season'), 'the season chosen on the pult'); await hall.locator('#scenery').waitFor({ state: 'attached' }); await shot(pult, 'ai-01-reply');
    await act('Неправильно'); await phase('open');
    await press(2); await sleep(500); assert.equal(await pult.evaluate(() => App.state.arena.phase), 'open', 'the team that was wrong stays out');
    await press(1); await hall.locator('.hot', { hasText: 'Жовті' }).waitFor(); await act('Правильно'); await cue(3); await score(1, 200); await hall.locator('em', { hasText: '200' }).waitFor();
    await act('Назад на поле'); await phase('ready');
    // A press before the buttons open is a false start.
    await act('Числа 100'); await press(3); await hall.locator('.off', { hasText: 'Червоні' }).waitFor();
    await act('Відкрити кнопки'); await phase('open'); await press(3); await sleep(400); assert.equal(await pult.evaluate(() => App.state.arena.phase), 'open');
    // Pause freezes the lamp, and the pult keeps working next to the page.
    await pult.locator('.ai-game .side').getByRole('button', { name: 'Пауза' }).click(); await hall.locator('body.paused').waitFor(); await press(4); await sleep(300);
    await pult.locator('.ai-game .side').getByRole('button', { name: 'Продовжити' }).click(); await phase('open');
    await press(4); await hall.locator('.hot', { hasText: 'Помаранчеві' }).waitFor(); await act('Правильно'); await score(4, 100);
    await pult.locator('.ai-game .side input').fill('-50'); await pult.locator('.ai-game .side').getByRole('button', { name: 'Додати' }).click(); await score(1, 150); await hall.locator('em', { hasText: '150' }).waitFor();
    await clean();

    // The hall gets its own window and goes on from the saved step.
    const [popup] = await Promise.all([pult.waitForEvent('popup'), pult.locator('#openPublic').click()]); watch(popup, errors, 'hall');
    hall = popup.frameLocator('#hall iframe'); await hall.getByText('120').first().waitFor(); await popup.setViewportSize({ width: 1280, height: 720 }); await shot(popup, 'ai-02-hall');
    await act('Назад на поле'); await hall.locator('.board .done').nth(1).waitFor();
    await popup.close(); hall = pult.frameLocator('.ai-stage iframe'); await hall.locator('.board .done').nth(1).waitFor();
    // A reloaded pult and a restarted lamp both continue the same game.
    await pult.reload(); await hall.locator('.board .done').nth(1).waitFor(); await hall.locator('em', { hasText: '150' }).waitFor();
    await sim.coldBoot(); await login(pult, sim, '#tabs');
    await pult.locator('.ai-stage iframe').waitFor(); const resume = pult.locator('.ai-game .side').getByRole('button', { name: 'Продовжити' });
    await resume.click(); await pult.waitForFunction(() => App.state.arena.paused === false); await hall.locator('.board .done').nth(1).waitFor();
    await act('Числа 200'); await act('Відкрити кнопки'); await phase('open'); await press(2); await act('Правильно'); await score(2, 200); await clean();
    // Another browser does not run a second copy of the rules.
    const other = await browser.newContext(), peer = await other.newPage(); await login(peer, sim, '#tabs'); await peer.getByText('Гру веде інший пульт').waitFor(); await other.close();
    // The usual question about the old score, when the lamp still holds one.
    const fresh = async () => { const b = pult.getByRole('button', { name: 'Почати з нуля' }); await b.or(pult.locator('.ai-stage')).first().waitFor(); if (await b.count()) await b.click(); };
    const finish = async () => {
      await pult.locator('.ai-game .side').getByRole('button', { name: 'Завершити гру' }).click(); await pult.locator('.modal input[type=checkbox]').uncheck().catch(() => {});
      await pult.locator('.modal').getByRole('button', { name: 'Завершити гру' }).click(); await pult.waitForFunction(() => App.state.arena?.state === 'finished');
      await pult.evaluate(() => act('session.close')); await pult.waitForFunction(() => App.state.mode !== 'arena'); await row('Поле запитань').waitFor();
    };
    await finish();

    // Elimination, stealing and starting scores. «all» collects the whole order.
    await openGame(make('koleso', 'pryklady/koleso')); await row('Колесо').getByRole('button', { name: 'Репетиція' }).click(); await pult.getByRole('button', { name: 'Почати з нуля' }).click();
    await act('Крутити колесо'); await act('Відкрити кнопки'); await phase('open'); await press(1); await act('Неправильно'); await cue(4); await act('Дозволити крадіжку'); await phase('open');
    await press(1); await press(3); await hall.locator('.hot', { hasText: 'Червоні' }).waitFor(); await act('Правильно');
    await pult.waitForFunction(() => App.state.teams[2].score > 0 && App.state.teams[2].score === -App.state.teams[0].score);
    for (let i = 0; i < 2; i++) { await act('Далі'); await act('Крутити колесо'); await act('Відкрити кнопки'); await phase('open'); await act('Ніхто не відповів'); }
    await act('Далі'); await act('Оголосити'); await act('Далі'); await act('Крутити колесо'); await act('Відкрити кнопки'); await phase('open');
    assert.equal(await pult.evaluate(() => App.state.teams[0].active), false); await press(1); await press(2); await hall.locator('.hot', { hasText: 'Блакитні' }).waitFor(); await clean(); await shot(pult, 'ai-03-wheel');
    await finish();

    const dir = path.join(sim.store, 'order'); fs.mkdirSync(dir);
    fs.writeFileSync(path.join(dir, 'game.json'), JSON.stringify({ format: 'brainring.html', version: 1, id: 'order', title: 'Порядок', teams: ['Один', 'Два', 'Три'].map(name => ({ name, color: '#11aa22', score: 70 })) }));
    fs.writeFileSync(path.join(dir, 'index.html'), `<h1>-</h1><script>const h=document.querySelector('h1');BR.ready(()=>{h.textContent='готово';BR.host({actions:[{id:'all',label:'Усі'},{id:'short',label:'Довго'},{id:'end',label:'Кінець'}]})});
      BR.on('action',a=>a.id==='end'?BR.finish():BR.buttons.open(a.id==='all'?{all:true}:{seconds:1,all:true}));BR.on('press',p=>h.textContent+=' '+p.team+':'+p.place);BR.on('closed',c=>h.textContent=c.reason+' '+c.order);BR.save(1)</script>`);
    const file = path.join(sim.store, 'order.zip'); execFileSync('python3', ['-B', path.join(fw, 'web/ai-kit/zibraty.py'), dir, file]);
    await openGame(file); await row('Порядок').getByRole('button', { name: 'Грати' }).click(); await fresh(); await score(1, 70); await score(3, 70);
    await act('Усі'); await phase('open'); await press(3); await press(1); await press(2); await hall.getByText('all 3,1,2').waitFor();
    await act('Довго'); await phase('open'); await hall.getByText(/^time/).waitFor(); await clean(); await act('Кінець');
    await finish();
    assert.deepEqual(errors, []); console.log('ai game on the lamp: ok');
  } catch (e) { for (const c of browser.contexts()) for (const p of c.pages()) { await shot(p, 'ai-fail').catch(() => {}); console.error((await p.locator('#toasts, .ai-errors, .ai-host, #conn').allTextContents().catch(() => [])).join(' | ')); } throw e; }
  finally { await browser.close(); sim.stop(); }
})().catch(e => { console.error(e); process.exit(1); });
