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
    // A few words grow into a full brief, visible at once, copied and put into the ZIP.
    await pult.getByRole('button', { name: 'Зробити зі ШІ' }).click();
    const prompt = () => pult.locator('.request').inputValue(), plain = await prompt();
    await pult.locator('#idea').fill('Прикольна гра про море, пару рівнів і бос');
    const brief = await prompt(); assert.ok(brief.length > 1800 && brief.includes('Прикольна гра про море') && /- Рівні: /.test(brief) && /- Бос: /.test(brief) && !plain.includes('- Бос: '));
    for (const need of ['SKILL.md', 'zibraty.py gra', 'Не створюй і не публікуй сайт', 'Команди: A, B, C, D']) assert.ok(brief.includes(need), need);
    const [kit] = await Promise.all([pult.waitForEvent('download'), pult.getByRole('button', { name: 'Скачати файл для ШІ' }).click()]);
    assert.equal(kit.suggestedFilename(), 'BrainRing-dlia-SHI.zip');
    // The kit as downloaded: complete, and its packer builds the sample with the season scenes inside.
    const kitDir = path.join(sim.store, 'kit'); fs.mkdirSync(kitDir); execFileSync('python3', ['-I', '-m', 'zipfile', '-e', await kit.path(), kitDir]);
    for (const name of ['00-START.md', 'SKILL.md', 'gra/zahotovky.js', 'AGENTS.md', 'proba.html', 'gra/sezon.js', 'pryklady/arena/gra.js']) assert.ok(fs.existsSync(path.join(kitDir, name)), name);
    assert.match(execFileSync('python3', ['-B', path.join(kitDir, 'zibraty.py'), path.join(kitDir, 'pryklady/aukcion'), path.join(sim.store, 'from-kit.zip'), '--prosto'], { encoding: 'utf8' }), /файлів: 7/);
    assert.ok(fs.readFileSync(path.join(kitDir, '00-START.md'), 'utf8').includes(brief));
    await pult.evaluate(() => document.addEventListener('copy', () => { window.copied = document.activeElement.value; }));
    await pult.locator('.steps .now', { hasText: 'Киньте його в ChatGPT' }).waitFor();
    // Plain http has no navigator.clipboard: the older way must copy the same text.
    assert.equal(await pult.evaluate(async () => { Object.defineProperty(navigator, 'clipboard', { value: undefined, configurable: true }); window.copied = ''; return await AiGame.copy() && window.copied; }), brief);
    // The downloaded player got its runtime from the lamp and works from disk.
    const alone = await ctx.newPage(); watch(alone, errors, 'proba'); await alone.goto('file://' + path.join(kitDir, 'proba.html')); await alone.setInputFiles('#open', path.join(sim.store, 'from-kit.zip')); await alone.frameLocator('#hall iframe').locator('h1').first().waitFor(); await alone.close();
    const KOLESO = path.join(__dirname, 'games/koleso');
    const make = (name, from = name) => { const file = path.join(sim.store, name + '.zip'); execFileSync('python3', ['-B', path.join(fw, 'web/ai-kit/zibraty.py'), path.resolve(fw, 'web/ai-kit', from), file, '--prosto']); return file; };
    const openGame = file => pult.locator('.home input[type=file]').first().setInputFiles(file);
    const row = title => pult.locator('#ai-games .item', { hasText: title });
    const act = (name, exact = true) => pult.locator('.ai-actions').getByRole('button', { name, exact }).click();
    const press = n => sim.post('/sim/press', 'team=' + n);
    const phase = name => pult.waitForFunction(n => App.state.arena?.phase === n, name);
    // The lamp's own light and sound cue: 3 is «correct», 4 is «wrong».
    const cue = async n => { for (let i = 0; i < 30; i++) { if (await pult.evaluate(async () => (await (await fetch('/arena/scenarios/api/v1/public')).json()).signal) === n) return; await sleep(100); } assert.fail('no lamp cue ' + n); };
    const score = (team, value) => pult.waitForFunction(([t, v]) => App.state.teams[t - 1].score === v, [team, value]);
    let hall = pult.frameLocator('.ai-stage iframe');
    const clean = async () => assert.equal(await pult.locator('.ai-errors pre').textContent(), '');

    // A chat may answer with the whole kit or with a ZIP inside a ZIP: the game is found, the untouched kit is refused.
    const wrap = (name, dir) => { const file = path.join(sim.store, name + '.zip'); execFileSync('python3', ['-I', '-c', 'import shutil,sys;shutil.make_archive(sys.argv[1][:-4],"zip",sys.argv[2])', file, dir]); return file; };
    await openGame(wrap('untouched', kitDir)); await pult.getByText('Це набір для ШІ').first().waitFor(); await pult.locator('.modal button').last().click();
    const meta = path.join(kitDir, 'gra/game.json'), sample = fs.readFileSync(meta, 'utf8');
    fs.writeFileSync(meta, sample.replace('gra-osnova', 'morska').replace('"Поле запитань"', '"Морська гра"'));
    await openGame(wrap('whole-kit', kitDir)); await row('Морська гра').waitFor(); fs.writeFileSync(meta, sample);
    const boxed = path.join(sim.store, 'boxed'); fs.mkdirSync(boxed); fs.copyFileSync(make('koleso', KOLESO), path.join(boxed, 'gra.zip')); fs.writeFileSync(path.join(boxed, 'README.md'), 'Як грати');
    const listed = await pult.locator('#ai-games .item').count(); await openGame(wrap('boxed-game', boxed)); await pult.waitForFunction(n => document.querySelectorAll('#ai-games .item').length === n + 1, listed);
    await openGame(make('gra')); await row('Поле запитань').getByRole('button', { name: 'Грати' }).click();
    await hall.locator('h1', { hasText: 'Поле запитань' }).waitFor();
    await act('Почати гру'); await act('До першого раунду'); await act('Почати раунд'); await act('Космос 200'); await act('Відкрити кнопки'); await phase('open');
    await press(2); await press(1); await hall.locator('.hot', { hasText: 'Блакитні' }).waitFor(); assert.equal(await hall.locator('html').getAttribute('data-season'), await pult.locator('html').getAttribute('data-season'), 'the season chosen on the pult'); await hall.locator('#scenery').waitFor({ state: 'attached' }); await shot(pult, 'ai-01-reply');
    for (const season of ['summer', 'snow', 'autumn']) { await pult.getByLabel('Сезон гри й пульта').selectOption(season); await hall.locator(`html[data-season=${season}]`).waitFor(); }
    assert.equal(await pult.locator('html').getAttribute('data-season'), 'autumn'); await shot(pult, 'ai-season-live');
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
    hall = popup.frameLocator('#hall iframe'); await hall.getByText('120').first().waitFor(); await popup.setViewportSize({ width: 1280, height: 720 });
    // F11 fills the screen without requestFullscreen: the button goes away and comes back.
    const screen = (width, height) => popup.evaluate(([width, height]) => { for (const [k, v] of [['screen', { width, height }], ['outerWidth', innerWidth], ['outerHeight', innerHeight]]) Object.defineProperty(window, k, { value: v, configurable: true }); dispatchEvent(new Event('resize')); }, [width, height]);
    const full = popup.getByRole('button', { name: 'На весь екран' }); await screen(1920, 1080); await full.waitFor(); await screen(1280, 720); await full.waitFor({ state: 'hidden' }); await shot(popup, 'ai-02-hall');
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
    await openGame(make('koleso', KOLESO)); await row('Колесо').getByRole('button', { name: 'Репетиція' }).click(); await pult.getByRole('button', { name: 'Почати з нуля' }).click();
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
    const file = path.join(sim.store, 'order.zip'); execFileSync('python3', ['-B', path.join(fw, 'web/ai-kit/zibraty.py'), dir, file, '--prosto']);
    await openGame(file); await row('Порядок').getByRole('button', { name: 'Грати' }).click(); await fresh(); await score(1, 70); await score(3, 70);
    await act('Усі'); await phase('open'); await press(3); await press(1); await press(2); await hall.getByText('all 3,1,2').waitFor();
    await act('Довго'); await phase('open'); await hall.getByText(/^time/).waitFor(); await clean(); await act('Кінець');
    await finish();

    // Full control: a page may hear every key, the lamp's host button and every contact.
    const own = path.join(sim.store, 'keys'); fs.mkdirSync(own);
    fs.writeFileSync(path.join(own, 'game.json'), JSON.stringify({ format: 'brainring.html', version: 1, id: 'keys', title: 'Клавіші', teams: ['Один', 'Два'].map(name => ({ name, color: '#11aa22' })) }));
    fs.writeFileSync(path.join(own, 'index.html'), `<h1>-</h1><p></p><script>const h=document.querySelector('h1'),p=document.querySelector('p');BR.ready(()=>{h.textContent='готово';BR.host({actions:[{id:'go',label:'Далі',style:'main'},{id:'own',label:'Мої клавіші'},{id:'pts',label:'Бали'},{id:'end',label:'Кінець'}]})});
      BR.on('action',a=>{if(a.id==='end')BR.finish();if(a.id==='pts')BR.score(2,50);if(a.id==='own')BR.keys(['Enter','host']);if(a.id==='go')p.textContent+='D'});BR.on('key',k=>h.textContent=k.key+(k.hold?' hold':''));BR.on('tap',t=>h.textContent='tap '+t.team);BR.on('falseStart',()=>p.textContent+='F');BR.save(1)</script>`);
    const keysZip = path.join(sim.store, 'keys.zip'); execFileSync('python3', ['-B', path.join(fw, 'web/ai-kit/zibraty.py'), own, keysZip, '--prosto']);
    await openGame(keysZip); await pult.locator('[data-team="0"][data-k="name"]').fill('Мої Сови');
    await row('Клавіші').getByRole('button', { name: 'Грати' }).click(); await fresh(); await hall.getByText('готово').waitFor();
    assert.equal(await pult.evaluate(() => App.state.teams[0].name), 'Мої Сови', 'names typed on the home page play');
    const done = text => hall.locator('p').filter({ hasText: new RegExp('^' + text + '$') }).waitFor(), hostButton = long => sim.post('/sim/host', 'long=' + long);
    await pult.locator('body').press('Enter'); await done('D'); await hall.getByText('Enter').waitFor(); // heard, and the usual action too
    await hostButton(0); await done('DD'); await hall.getByText('host').waitFor();
    assert.ok(['idle', 'ready'].includes(await pult.evaluate(() => App.state.arena.phase)), 'the host button does not move the lamp behind the page');
    // The base is the same in every game: a false start is on the screen, on the pult and on the phone by itself.
    await phase('ready'); await press(2); await hall.locator('#br-base').getByText('Фальстарт!').waitFor(); await pult.locator('.ai-note').getByText('Фальстарт: ').waitFor();
    await done('DDF'); await hall.locator('p').evaluate(p => p.textContent = 'DD');
    // The phone's remote: the same panel comes through the lamp, and its choice is pressed on the page.
    const phone = (method, path, body) => pult.evaluate(a => BR.json(...a), [method, path, body && JSON.stringify(body)]), sheet = await phone('GET', 'panel'), revised = async n => { while ((await phone('GET', 'state')).panel <= n) await sleep(50); }, before = await phone('GET', 'state');
    assert.deepEqual(sheet.actions.map(a => a.label), ['Далі', 'Мої клавіші', 'Бали', 'Кінець']); assert.equal(sheet.actions[0].style, 'primary'); assert.ok(sheet.seasons.length > 3);
    await phone('POST', 'panel', { v: sheet.v - 1, id: 'end' }); await revised(before.panel); // a stale panel presses nothing, yet is answered
    const again = await phone('GET', 'panel'); await phone('POST', 'panel', { v: again.v, id: 'go' }); await done('DDD');
    await revised(before.panel + 1); const look = await phone('GET', 'panel'), theme = look.season;
    await phone('POST', 'panel', { v: look.v, season: 'summer' }); await pult.waitForFunction(() => document.getElementById('theme').value === 'summer'); await pult.evaluate(v => { const t = document.getElementById('theme'); t.value = v; t.dispatchEvent(new Event('change')); }, theme);
    // A lost connection is the lamp's link, not an error of the game: the same
    // command goes again, and one that did arrive is not carried out twice.
    let lost = 0; const cmd = '**/arena/scenarios/api/v1/cmd';
    await pult.route(cmd, async route => { if (++lost > 3) return route.continue(); if (lost > 1) await route.fetch(); await route.abort('connectionreset'); });
    await act('Бали'); await score(2, 50); await sleep(1500); await score(2, 50); assert.ok(lost > 3, 'the reply was lost'); await pult.unroute(cmd); await clean();
    await pult.route(cmd, async route => { await sleep(700); await route.continue(); });
    await act('Бали'); await pult.locator('.ai-game .side').getByRole('button', { name: 'Пауза' }).click(); await pult.waitForFunction(() => App.state.arena.paused); await score(2, 100); // waits for its turn
    await pult.locator('.ai-game .side').getByRole('button', { name: 'Продовжити' }).click(); await pult.waitForFunction(() => !App.state.arena.paused); await pult.unroute(cmd);
    await act('Мої клавіші'); await pult.waitForFunction(() => AiGame.run.own.length); await pult.locator('.ai-actions .primary').focus();
    await pult.keyboard.press('Enter'); await hall.getByText('Enter').waitFor(); await hostButton(1); await hall.getByText('host hold').waitFor();
    await press(2); await hall.getByText('tap 2').waitFor(); await press(1); await hall.getByText('tap 1').waitFor(); const heard = await pult.evaluate(() => AiGame.tapped); await press(1); await pult.waitForFunction(n => AiGame.tapped > n, heard);
    await pult.keyboard.press('F2'); await hall.getByText('F2').waitFor(); assert.match(await hall.locator('p').textContent(), /^DDDF*$/, 'own keys no longer press the main action');
    await hall.locator('h1').click(); await hall.locator('body').evaluate(async () => { while (!document.hasFocus()) await new Promise(r => setTimeout(r, 20)); }); await pult.keyboard.press('ArrowRight'); await hall.getByText('ArrowRight').waitFor(); await clean(); await act('Кінець');
    await finish();
    assert.deepEqual(errors, []); console.log('ai game on the lamp: ok');
  } catch (e) { for (const c of browser.contexts()) for (const p of c.pages()) { await shot(p, 'ai-fail').catch(() => {}); console.error((await p.locator('#toasts, .ai-errors, .ai-host, #conn').allTextContents().catch(() => [])).join(' | ')); } throw e; }
  finally { await browser.close(); sim.stop(); }
})().catch(e => { console.error(e); process.exit(1); });
