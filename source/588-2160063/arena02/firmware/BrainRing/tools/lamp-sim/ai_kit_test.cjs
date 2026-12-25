'use strict';
// The AI kit's own page (proba.html): sample games to the end, isolation, errors.
//   node tools/lamp-sim/ai_kit_test.cjs FW_DIR [SCREENSHOT_DIR]
const assert = require('node:assert/strict'), fs = require('node:fs'), os = require('node:os'), path = require('node:path');
const { execFileSync } = require('node:child_process');
const { chromium } = require('playwright');
const { shots } = require('./web_sim.cjs');
(async () => {
  const [fw, out] = process.argv.slice(2), dir = fs.mkdtempSync(path.join(os.tmpdir(), 'br-kit-')), shot = shots(out);
  const zip = require(path.resolve(fw, 'web/arena/zip.js')), page = path.join(dir, 'proba.html');
  execFileSync('python3', [path.join(fw, 'tools/arena_web_build.py'), '--proba', page]);
  // proba.html is the page people open from disk, so test it from disk.
  const browser = await chromium.launch({ executablePath: process.env.BR_CHROMIUM, args: ['--autoplay-policy=document-user-activation-required'] });
  try {
    const p = await browser.newPage({ viewport: { width: 1280, height: 800 } }), errors = [];
    p.setDefaultTimeout(6000); p.on('pageerror', e => errors.push(e.message));
    await p.goto('file://' + page);
    const hall = p.frameLocator('#hall iframe'), act = name => p.locator('.ai-actions').getByRole('button', { name, exact: true }).click();
    const buzz = n => p.locator('#buzz button').nth(n - 1).click(), score = async n => Number(await p.locator('#buzz b').nth(n - 1).textContent());
    const has = (n, value) => p.locator('#buzz b').nth(n - 1).filter({ hasText: new RegExp('^' + value + '$') }).waitFor();
    const clean = async () => assert.equal(await p.locator('.ai-errors pre').textContent(), '');
    const open = () => p.locator('#state', { hasText: 'Кнопки відкрито' }).waitFor();
    const game = async name => { await p.locator('#list').getByRole('button', { name, exact: true }).click(); await p.locator('#title', { hasText: name }).waitFor(); };

    const begin = async () => { await act('Почати гру'); await act('До першого раунду'); await act('Почати раунд'); };
    await begin();
    // A visible lot names the choosing team; it glows in its own colour until a question is chosen.
    const picks = i => hall.locator(`.team.pick[data-team="${i}"]`).waitFor(); await hall.locator('#teams:not(.lot) .team.pick').waitFor();
    assert.equal(await hall.locator('.team.pick').evaluate(t => getComputedStyle(t).animationName), 'neon'); await shot(p, 'kit-chooser');
    await hall.locator('.team').nth(2).click(); await picks(3); await p.locator('.ai-actions button', { hasText: /^Обирає / }).first().click(); await picks(1);
    await act('Космос 200');
    await hall.locator('img').waitFor();
    assert.ok(await hall.locator('img').evaluate(async i => { await i.decode(); return i.naturalWidth > 0; }), 'picture from the archive');
    assert.equal(await hall.locator('.pick, .hot').count(), 0, 'nobody is lit before a press');
    await buzz(4); await hall.locator('.off', { hasText: 'Помаранчеві' }).waitFor();
    await act('Відкрити кнопки'); await buzz(2); await buzz(1); // only the first counts
    await hall.locator('#splash', { hasText: 'Блакитні' }).waitFor(); await hall.locator('#splash').waitFor({ state: 'detached' }); await hall.locator('.hot', { hasText: 'Блакитні' }).waitFor(); await shot(p, 'kit-base');
    await act('Неправильно'); await buzz(1); await act('Правильно');
    await hall.getByText('Сатурн').waitFor(); assert.equal(await score(1), 200);
    await p.locator('#add').click(); await hall.locator('em', { hasText: '300' }).waitFor(); // the host's correction reaches the page
    await p.reload(); await hall.getByText('Сатурн').waitFor(); assert.equal(await score(1), 300, 'resumed');
    await act('Назад на поле'); await hall.locator('.board .done').waitFor(); await clean();

    await game('Аукціон знань'); await act('Почати торги');
    await p.locator('.ai-fields input').first().fill('1050'); await act('Зафіксувати ставки');
    await p.getByText('Жовті: ставка від 50 до 1000').waitFor();
    await p.locator('.ai-fields input').first().fill('300'); await act('Зафіксувати ставки'); await act('Продано'); await act('Почати 30 секунд');
    await act('Закінчили раніше'); await act('Не виконали'); await hall.locator('.answer', { hasText: '-300' }).waitFor();
    assert.equal(await score(1), 700); assert.equal(await score(2), 1000); await clean();

    // Every ready kind of round in gra/: a list of answers, clues, a picture under tiles, a duel, a boss, stakes, the final by places.
    await game('Поле запитань'); await p.locator('#again').click(); await begin();
    await hall.locator('.team').first().click(); await hall.locator('.team.pick[data-team="1"]').waitFor(); await hall.locator('.board button', { hasText: '?' }).click(); await hall.getByText('Подарунок без питання!').waitFor(); await has(1, 200); await act('Назад на поле');
    for (let i = 0; i < 9; i++) { await hall.locator('.board button:not(.done)').first().click(); await act('Відкрити кнопки'); await open(); await act('Ніхто не відповів'); await act(i < 8 ? 'Назад на поле' : 'Завершити раунд'); }
    const round = async () => { await act('Наступний раунд'); await act('Почати раунд'); };
    await round(); await act('Відкрити кнопки'); await open(); await buzz(4); await act('Відкривати відповіді'); await act('Їжу 40'); await act('Немає такої'); await act('Воду 25'); await hall.locator('#splash').waitFor({ state: 'detached' }); await shot(p, 'kit-top');
    await act('Немає такої'); await act('Немає такої'); await has(4, 65); await act('Завершити раунд');
    // The wheel sets the stake; «Крадіжка» also takes it from the leader. The buttons are used only on the second question, so the later scores stay known.
    await round(); await hall.locator('.wheel').waitFor(); await shot(p, 'kit-wheel'); await act('Відкрити кнопки'); await open(); await act('Ніхто не відповів'); await act('Далі'); await act('Одразу до питання'); await act('Відкрити кнопки'); await open(); await act('Ніхто не відповів'); await act('Завершити раунд');
    await round(); await act('Відкрити кнопки'); await open(); await act('Ще підказка'); await buzz(3); await act('Правильно'); await has(3, 300); await act('Завершити раунд');
    await round(); await act('Відкрити кнопки'); await open(); for (let i = 0; i < 3; i++) await act('Відкрити ще'); await hall.getByText('Що сховано? · 200').waitFor(); assert.equal(await hall.locator('.cover i:not(.gone):not(.now)').count(), 5); await shot(p, 'kit-tiles');
    await buzz(2); await act('Неправильно'); await open(); await buzz(1); await act('Правильно'); await hall.getByText('Планета з кільцями').waitFor(); await has(1, 400); await act('Завершити раунд');
    await round(); await hall.locator('.team.off').nth(1).waitFor(); assert.equal(await hall.locator('.team.off').count(), 2, 'a duel is for two'); await act('Відкрити кнопки'); await open(); await buzz(1); await buzz(2); await act('Правильно'); await has(2, 200); await has(4, -135);
    await act('Далі'); await act('Відкрити кнопки'); await open(); await buzz(1); await act('Неправильно'); await open(); await buzz(3); await act('Неправильно'); await act('Завершити раунд');
    await round(); await hall.locator('.boss').waitFor(); await act('Відкрити кнопки'); await open(); await buzz(1); await act('Неправильно'); await has(1, 300); await open(); await buzz(2); await act('Правильно'); await hall.locator('.boss.hit').waitFor(); await shot(p, 'kit-boss');
    await act('Далі'); await act('Відкрити кнопки'); await open(); await buzz(2); await act('Правильно'); await has(2, 900); await hall.locator('.boss.dead').waitFor(); await act('Завершити раунд');
    await round(); await p.locator('.ai-fields input').nth(0).fill('5000'); await p.locator('.ai-fields input').nth(1).fill('400'); await p.locator('.ai-fields input').nth(3).fill('-50'); await act('Ставки зроблено'); await hall.getByText('Яка річка найдовша в Україні?').waitFor();
    await act('Усі відповіли'); await p.locator('.ai-fields input').nth(1).check(); await act('Порахувати'); await has(1, 0); await has(2, 1300); await has(4, -135); await shot(p, 'kit-stakes');
    await act('До фіналу'); await hall.locator('#teams').waitFor({ state: 'hidden' }); for (let i = 0; i < 4; i++) await act('Відкрити місце'); await hall.locator('h1', { hasText: 'Блакитні' }).waitFor(); await p.waitForTimeout(2200); await shot(p, 'kit-podium');
    await act('Нагородження'); await hall.locator('.people', { hasText: 'Кубок гри' }).waitFor(); await act('Завершити гру'); await clean();

    // BrainRing's own rules: introductions, dice, a card shop, the closest number, written answers, a final by places.
    await game('Арена з картками'); await act('Представити команди'); await hall.locator('.people', { hasText: 'Оля' }).waitFor(); await shot(p, 'kit-team');
    for (let i = 0; i < 3; i++) await act('Наступна команда'); await act('До кубиків');
    for (let i = 0; i < 40 && !await p.locator('.ai-actions').getByRole('button', { name: 'До магазину' }).count(); i++) { await act('Кинути'); await p.waitForTimeout(150); }
    await hall.locator('.dice b').first().waitFor(); await shot(p, 'kit-dice'); await act('До магазину');
    const card = async (who, what, target, how) => { const f = p.locator('.ai-fields select'), set = (n, v) => f.nth(n).evaluate((s, v) => { const i = [...s.options].findIndex(o => o.value === v), g = s.parentNode.querySelector('.ai-pick'); if (g) g.children[i].click(); else s.selectedIndex = i; }, v); await set(0, String(who)); await set(1, what); await set(2, String(target)); await act(how); };
    await card(1, 'x2', 0, 'Купити'); await p.getByText('Куплено: Подвоєння').waitFor(); await has(1, 200);
    await card(1, 'x2', 0, 'Купити'); await p.getByText('Більше купити не можна').waitFor(); await has(1, 200);
    await card(1, 'x2', 0, 'Використати'); await p.getByText('«Подвоєння» діє').waitFor(); await card(2, 'block', 0, 'Купити'); await p.getByText('Куплено: Тиша').waitFor(); await card(2, 'block', 3, 'Використати'); await p.getByText('«Тиша суперникові» діє').waitFor(); await shot(p, 'kit-shop');
    await card(4, 'shield', 0, 'Купити'); await p.getByText('Куплено: Щит').waitFor(); await card(4, 'shield', 0, 'Використати'); await p.getByText('«Щит» діє').waitFor(); await act('Далі до питання'); await act('Відкрити кнопки'); await open();
    await buzz(3); await buzz(4); await act('+10 секунд'); await act('Неправильно'); await has(4, 250);
    await open(); await buzz(1); await act('Правильно'); await hall.getByText('Пінгвін').waitFor(); await has(1, 600);
    await act('Далі'); await act('Далі до питання'); await act('Почати час'); await act('Усі здали');
    const nums = p.locator('.ai-fields input'); await nums.first().waitFor(); assert.equal(await nums.count(), 3, 'the blocked team sits out two questions');
    await nums.nth(0).fill('365'); await nums.nth(1).fill('367'); await nums.nth(2).fill('300'); await act('Порахувати'); await hall.locator('.chips .ok').nth(2).waitFor(); await shot(p, 'kit-number');
    assert.deepEqual([await score(1), await score(2), await score(3), await score(4)], [900, 450, 300, 350], 'a tie shares the first place, then comes the third');
    await act('Далі'); await act('Далі до питання'); await act('Почати час'); await act('Усі здали'); await p.locator('.ai-fields input').nth(2).check(); await act('Порахувати'); await has(3, 400);
    await act('Далі'); await act('Далі до питання'); await act('Відкрити кнопки'); await open(); await act('Ніхто не відповів'); await act('До фіналу');
    await act('Відкрити місце'); await hall.locator('.podium i', { hasText: /^\d$/ }).waitFor(); assert.equal(await hall.locator('.podium i', { hasText: '?' }).count(), 3); assert.equal(await hall.locator('#teams').isVisible(), false); await shot(p, 'kit-places');
    for (let i = 0; i < 3; i++) await act('Відкрити місце'); await act('Нагородження'); await hall.locator('.people', { hasText: 'Кубок' }).waitFor(); await shot(p, 'kit-prizes'); await clean();

    // The hall's own season scenes, by date, by choice, and lightly inside another theme.
    const look = () => hall.locator('html').evaluate(async h => { const c = document.getElementById('scenery'), px = () => c.toDataURL(), a = c && px(); await new Promise(r => setTimeout(r, 700));
      return { season: h.dataset.season, scene: !!c && c.width === 960, moves: !!c && px() !== a, garland: document.querySelectorAll('.garland').length, flakes: document.querySelectorAll('#fx').length }; });
    for (const [value, season, garland] of [['snow newYear', 'snow', 1], ['spring', 'spring', 0], ['summer', 'summer', 0], ['autumn', 'autumn', 0]]) {
      await game('Поле запитань'); await p.locator('#again').click(); await p.locator('#season').selectOption(value); await begin(); await hall.locator('#scenery').waitFor({ state: 'attached' });
      assert.deepEqual(await look(), { season, scene: true, moves: true, garland, flakes: 0 }); await shot(p, 'kit-season-' + season); await clean();
    }
    // The season follows the host's choice in the middle of the game, without a restart.
    await game('Поле запитань'); await p.locator('#season').selectOption('snow newYear'); await p.locator('#again').click(); await begin(); await hall.locator('.board').waitFor();
    await hall.locator('body').evaluate(b => { b.dataset.same = '1'; });
    for (const [value, garland] of [['summer', 0], ['autumn', 0], ['snow newYear', 1]]) {
      await p.locator('#season').selectOption(value); await hall.locator(`html[data-season=${value.split(' ')[0]}]`).waitFor();
      assert.equal(await hall.locator('body[data-same] .board').count(), 1, 'the same page goes on'); assert.equal((await look()).garland, garland); await clean();
    }
    await p.locator('#season').selectOption('snow newYear'); await game('Аукціон знань'); await hall.locator('#fx').waitFor(); assert.equal((await look()).scene, false); await shot(p, 'kit-season-theme');
    const now = ['snow', 'spring', 'summer', 'autumn'][Math.floor(((new Date().getMonth() + 1) % 12) / 3)];
    await p.locator('#season').selectOption(''); await game('Поле запитань'); await hall.locator('#scenery').waitFor({ state: 'attached' }); assert.equal((await look()).season, now); await clean();

    // Photos, videos and sounds from the archive: with a question, with its answer and when a team presses.
    const media = path.join(dir, 'media'); fs.cpSync(path.join(fw, 'web/ai-kit/gra'), media, { recursive: true });
    execFileSync('ffmpeg', ['-loglevel', 'error', '-f', 'lavfi', '-i', 'testsrc=size=640x360:rate=15:duration=4', '-f', 'lavfi', '-i', 'sine=duration=4', '-c:v', 'libvpx', '-c:a', 'libvorbis', path.join(media, 'media/clip.webm')]);
    execFileSync('ffmpeg', ['-loglevel', 'error', '-f', 'lavfi', '-i', 'sine=duration=1', path.join(media, 'media/beep.wav')]);
    fs.writeFileSync(path.join(media, 'vmist.js'), `const SHOW={title:'Медіа',subtitle:'',theme:'svitla',introVideo:'media/clip.webm',music:'media/beep.wav',pressSeconds:20,answerSeconds:10,press:{1:{video:'media/clip.webm',text:'Наше відео'},2:{photo:'media/planeta.svg',sound:'media/beep.wav',text:'Наше фото'}}};
      const QUESTIONS=[{topic:'Т',price:100,text:'Що на відео?',answer:'Б',options:['А','Б'],video:'media/clip.webm',keep:true,answerImage:'media/planeta.svg'}];`);
    fs.writeFileSync(path.join(media, 'game.json'), fs.readFileSync(path.join(media, 'game.json'), 'utf8').replace('gra-osnova', 'media'));
    execFileSync('python3', ['-B', path.join(fw, 'web/ai-kit/zibraty.py'), media, path.join(dir, 'media.zip'), '--prosto']);
    const plays = async where => { const v = hall.locator(where); await v.waitFor(); await p.waitForTimeout(500); return v.evaluate(x => ({ on: x.currentTime > 0.1 && x.videoWidth === 640, muted: x.muted })); };
    await p.setInputFiles('#open', path.join(dir, 'media.zip')); assert.deepEqual(await plays('#scene video'), { on: true, muted: false }, 'the opening video plays with sound');
    await begin(); await hall.locator('.board button').click(); await act('Медіа на весь екран'); assert.ok((await plays('.full video')).on); await shot(p, 'kit-video-full'); await act('Відтворити ще раз'); await p.waitForTimeout(1200);
    await act('Відкрити кнопки'); await open(); await p.waitForTimeout(200); const at = await hall.locator('#scene video').evaluate(v => ({ t: v.currentTime, paused: v.paused })); assert.ok(at.t > 1.1 && !at.paused, 'the clip goes on after the buttons open: ' + JSON.stringify(at)); await p.keyboard.press('1'); await hall.getByText('Наше відео').waitFor(); assert.ok((await plays('#splash video')).on); await shot(p, 'kit-press-video');
    await act('Неправильно'); await open(); await p.keyboard.press('2'); await hall.getByText('Наше фото').waitFor(); await shot(p, 'kit-press-photo'); await act('Правильно');
    await hall.locator('.option.right', { hasText: 'Б' }).waitFor(); await hall.locator('#scene img').waitFor(); await hall.locator('#splash').waitFor({ state: 'detached' }); await shot(p, 'kit-answer');
    await act('До фіналу'); for (let i = 0; i < 4; i++) await act('Відкрити місце'); await hall.getByText('Перемога').waitFor(); await shot(p, 'kit-final'); await clean();

    // Random hosts and players: every sample survives them.
    for (const name of ['Поле запитань', 'Арена з картками', 'Аукціон знань']) {
      await game(name); await p.locator('#again').click(); await p.locator('#probe').click();
      await p.getByText(/^Автопроба: .*помилок: 0$/).waitFor({ timeout: 40000 }); console.log(name + ': ' + await p.locator('#status').textContent());
    }

    // A hostile and clumsy page: isolated, reported, and the pult stays usable.
    const bad = await zip.write([{ name: 'x/game.json', data: '{"format":"brainring.html","version":1,"id":"bad","title":"Погана","teams":[{"name":"<b>A</b>","color":"red"}]}' },
      { name: 'x/index.html', data: `<body><img src="nema.png"><script src="a.js"></script></body>` },
      { name: 'x/a.js', data: `BR.ready(()=>{BR.host({title:'<i>T</i>',actions:[{id:'go',label:'Йти'},{id:'go',label:'Двічі'}]});BR.score(9,1);BR.score(1,'5');BR.lamp;
        let r=[];try{r.push(String(parent.document.title))}catch(e){r.push('parent closed')}try{r.push(parent.localStorage.length)}catch(e){r.push('storage closed')}
        document.body.append(r.join(', '));const i=new Image;i.src='https://example.com/leak.png';parent.postMessage({br:'fake',op:'score',data:{team:1,delta:500}},'*');setTimeout(()=>{throw Error('пізня помилка')},50)})` }]);
    await p.setInputFiles('#open', { name: 'bad.zip', mimeType: 'application/zip', buffer: Buffer.from(await bad.arrayBuffer()) });
    await hall.getByText('parent closed, storage closed').waitFor();
    await p.locator('.ai-errors', { hasText: 'пізня помилка' }).waitFor();
    const report = await p.locator('.ai-errors pre').textContent();
    for (const text of ['nema.png', 'немає команди 9', 'цілим числом', 'немає «lamp»', 'власного текстового id', 'example.com']) assert.ok(report.includes(text), text + ' in ' + report);
    assert.equal(await score(1), 0); assert.equal(await p.locator('.ai-host h2').textContent(), '<i>T</i>'); assert.equal(await p.locator('#buzz button').textContent(), '1<b>A</b>0');
    // Anything a browser game may need: modules in a cycle, a library through an import map, eval, storage, worker, WebGL.
    const rich = await zip.write([{ name: 'game.json', data: JSON.stringify({ format: 'brainring.html', version: 1, id: 'rich', title: 'Багата', teams: Array.from({ length: 32 }, (_, i) => ({ name: 'К' + (i + 1), color: '#22aa66' })) }) },
      { name: 'index.html', data: `<head><script type="importmap">{"imports":{"lib":"./vendor/lib.js","add/":"./vendor/"}}</script></head><body><h1></h1><script type="module" src="./src/main.js"></script></body>` },
      { name: 'vendor/lib.js', data: `export const lib=()=>'lib'` }, { name: 'w.js', data: `onmessage=e=>postMessage(e.data*2)` },
      { name: 'src/a.js', data: `import {b} from './b.js';export const a=()=>'a'+b();export const end='!'` }, { name: 'src/b.js', data: `import {end} from "./a.js";export const b=()=>'b'+end` },
      { name: 'src/main.js', data: `import {lib} from 'lib';import * as again from 'add/lib.js';import {a} from './a.js';
        BR.ready(async()=>{const late=await import('../vendor/lib.js');localStorage.n=Number(localStorage.getItem('n')||0)+1;const w=new Worker('w.js');const two=await new Promise(r=>{w.onmessage=e=>r(e.data);w.postMessage(21)});
        const gl=!!document.createElement('canvas').getContext('webgl');document.querySelector('h1').textContent=[lib(),again.lib(),late.lib(),a(),new Function('return 6*7')(),two,localStorage.n,BR.teams.length,typeof WebAssembly.instantiate,gl].join(' ');
        BR.host({fields:[{id:'c',label:'Так',type:'checkbox',value:true}],actions:[{id:'x',label:'Колір',color:'#8855ff'}]})})` }]);
    const richFile = { name: 'rich.zip', mimeType: 'application/zip', buffer: Buffer.from(await rich.arrayBuffer()) };
    await p.setInputFiles('#open', richFile); await hall.getByText(/^lib lib lib ab! 42 42 1 32 function/).waitFor(); await clean();
    await p.setInputFiles('#open', richFile); await hall.getByText(/ 42 42 2 32 /).waitFor(); assert.equal(await p.locator('#buzz button').count(), 32); await clean();
    // Every way to show a picture, a clip, a sound, a font or a style from the archive, and a page that reloads itself.
    const ways = path.join(dir, 'ways'); fs.mkdirSync(path.join(ways, 'media'), { recursive: true });
    const svg = fs.readFileSync(path.join(fw, 'web/ai-kit/gra/media/planeta.svg')), put = (name, data) => fs.writeFileSync(path.join(ways, name), data);
    put('media/a.svg', svg); put('media/мій файл.svg', svg); fs.copyFileSync(path.join(fw, 'backends/wled/data/icons-ui/fonts/wled122.woff2'), path.join(ways, 'media/f.woff2'));
    execFileSync('ffmpeg', ['-loglevel', 'error', '-f', 'lavfi', '-i', 'testsrc=s=160x90:d=2', '-c:v', 'libvpx', path.join(ways, 'media/v.webm')]);
    execFileSync('ffmpeg', ['-loglevel', 'error', '-f', 'lavfi', '-i', 'sine=d=2', path.join(ways, 'media/s.wav')]); execFileSync('ffmpeg', ['-loglevel', 'error', '-f', 'lavfi', '-i', 'testsrc=s=16x16', '-frames:v', '1', path.join(ways, 'media/p.png')]);
    put('game.json', '{"format":"brainring.html","version":1,"id":"ways","title":"Способи","teams":[{"name":"A","color":"#22aa66"}]}');
    put('index.html', '<!doctype html><link rel="icon" href="media/a.svg"><link rel="stylesheet" href="one.css"><style>@font-face{font-family:F;src:url(media/f.woff2)}</style><div id="z"></div><p id="out"></p><script src="g.js"></script>');
    put('one.css', '@import "two.css";'); put('two.css', '.q6{background-image:url("media/a.svg")}'); put('late.css', '.q5{background-image:url(media/a.svg)}');
    put('mod.js', 'export const x=5'); put('late.js', 'window.LATE=7'); put('inner.html', '<b>i</b><script>parent.postMessage("inner","*")</script>'); fs.copyFileSync(path.join(__dirname, 'ways_game.js'), path.join(ways, 'g.js'));
    execFileSync('python3', ['-I', '-c', 'import shutil,sys;shutil.make_archive(sys.argv[1],"zip",sys.argv[1])', ways]);
    await p.setInputFiles('#open', ways + '.zip'); const out = hall.locator('#out', { hasText: '{' }); await out.waitFor({ timeout: 15000 });
    const probes = JSON.parse(await out.textContent()); assert.ok(Object.keys(probes).length > 60); assert.deepEqual(Object.entries(probes).filter(x => x[1] !== true), []); await clean();
    await act('Знову'); await hall.getByText('reloaded').waitFor(); await clean();
    // Whatever a game puts on the ready screen stays between its edges, above the teams.
    await game('Поле запитань'); await hall.locator('#teams .team').first().waitFor();
    for (const o of [{ title: 'Що зашифровано?', text: 'Дуже довге пояснення правил. '.repeat(9), image: 'media/planeta.svg', list: ['Перша підказка про предмет', 'Друга підказка, значно довша за першу, щоб зайняти два рядки', 'Третя'].map(text => ({ text, note: '300 балів', open: true })) },
      { title: 'Слово '.repeat(40), options: ['а', 'б', 'в', 'г'].map(x => x.repeat(60)) }, { title: 'Команда', image: 'media/planeta.svg', html: '<div style="height:40vh">Своя деталь</div>' }]) {
      await hall.locator('body').evaluate((b, o) => Scena.show(o), o); await p.waitForTimeout(700);
      const box = await hall.locator('#scene').evaluate(e => { const r = e.getBoundingClientRect(), k = [...e.firstChild.children].map(x => x.getBoundingClientRect()); return { wide: Math.max(...[...e.querySelectorAll('.option')].map(x => x.scrollWidth - x.clientWidth), 0), over: Math.max(...k.map(x => x.bottom)) - r.bottom, above: r.top - Math.min(...k.map(x => x.top)) }; });
      assert.ok(box.wide < 2 && box.over < 4 && box.above < 4, JSON.stringify(box)); await shot(p, 'kit-fit-' + String(o.title).slice(0, 5).trim());
    }
    assert.ok(await hall.locator('body').evaluate(() => { BR.buttons.open(); const doubled = !!document.getElementById('br-base'); BR.buttons.close(); return !doubled; }), 'the ready show has its own signs');
    // The ready worlds and effects: the skill lists exactly what exists, each one draws, and the chooser is fair.
    await p.locator('#season').selectOption(''); await game('Поле запитань'); await hall.locator('h1').first().waitFor();
    const skill = fs.readFileSync(path.join(fw, 'web/ai-kit/SKILL.md'), 'utf8'), part = (from, to) => skill.slice(skill.indexOf(from), skill.indexOf(to));
    const named = text => [...text.matchAll(/`([a-z0-9]+)`/g)].map(m => m[1]).sort(), all = await hall.locator('body').evaluate(() => ({ worlds: Object.keys(Zahotovky.worlds).sort(), fx: Object.keys(Zahotovky.fx).sort(), kartky: [...Zahotovky.kartky].sort(), rukh: [...Zahotovky.rukhy].sort() }));
    assert.deepEqual(named(part('**Світи', '**Ефекти')).filter(n => n !== 'theme' && n !== 'back'), all.worlds); assert.deepEqual(named(part('**Ефекти', '**Картки')).filter(n => n !== 'fx'), all.fx);
    assert.deepEqual(named(part('**Картки', '**Поява')).filter(n => n !== 'kartky'), all.kartky); assert.deepEqual(named(part('**Поява', 'Як вибирати')).filter(n => n !== 'rukh'), all.rukh);
    for (const f of ['00-START.md', 'gra/vmist.js', '../arena/aigame.js']) { const t = fs.readFileSync(path.join(fw, 'web/ai-kit', f), 'utf8'); assert.ok(t.includes(String(all.worlds.length)) && t.includes(String(all.fx.length)), f); }
    const plain = await hall.locator('body').evaluate(async () => {
      const bad = [], seen = new Set();
      for (const back of Object.keys(Zahotovky.worlds)) {
        Scena.show({ title: 'Питання ' + back, options: ['А', 'Б'], right: 1, back }); const c = document.querySelector('#back.svit canvas'), d = c && c.getContext('2d').getImageData(0, 0, c.width, c.height).data; let sum = 0;
        if (d) for (let i = 0; i < d.length; i += 4001) sum = (sum * 31 + d[i]) % 1e9;
        const o = document.querySelectorAll('.option'); if (!sum || seen.has(sum) || getComputedStyle(o[0]).backgroundColor + getComputedStyle(o[0]).backgroundImage === getComputedStyle(o[1]).backgroundColor + getComputedStyle(o[1]).backgroundImage) bad.push(back); seen.add(sum);
      }
      return bad;
    });
    assert.deepEqual(plain, [], 'every world is drawn, differs from the others and shows the right answer');
    const turns = await hall.locator('body').evaluate(() => { const was = {}, got = []; for (let i = 0; i < 400; i++) got.push(Scena.turn([1, 2, 3, 4], was)); return got; });
    for (let i = 1; i < turns.length; i++) assert.notEqual(turns[i], turns[i - 1], 'nobody chooses twice in a row');
    for (const id of [1, 2, 3, 4]) assert.equal(turns.filter(t => t === id).length, 100, 'equal shares');
    await clean(); await p.reload();
    // A bare page that forgot everything about false starts: the base shows it and the team misses one question.
    const bare = path.join(dir, 'bare'); fs.mkdirSync(bare);
    fs.writeFileSync(path.join(bare, 'game.json'), JSON.stringify({ format: 'brainring.html', version: 1, id: 'bare', title: 'Проста', teams: ['Один', 'Два'].map(name => ({ name, color: '#11aa22' })) }));
    fs.writeFileSync(path.join(bare, 'index.html'), `<h1>-</h1><script>const h=document.querySelector('h1');BR.ready(()=>{h.textContent='готово';BR.host({actions:[{id:'go',label:'Далі',style:'main'}]})});BR.on('action',()=>BR.buttons.open({seconds:5}));BR.on('press',p=>{h.textContent='перша '+p.team;setTimeout(()=>BR.score(p.team,10),600)});BR.on('closed',()=>h.textContent='все');BR.on('time',()=>{})</script>`);
    require('node:child_process').execFileSync('python3', ['-B', path.join(fw, 'web/ai-kit/zibraty.py'), bare, path.join(dir, 'bare.zip'), '--prosto']);
    await p.setInputFiles('#open', path.join(dir, 'bare.zip')); await hall.getByText('готово').waitFor();
    const hit = n => p.locator('#buzz button').nth(n - 1).click(), base = hall.locator('#br-base'), go = () => p.locator('.ai-actions .primary').click();
    await hit(2); await base.getByText('Фальстарт!').waitFor(); await base.getByText('Два').waitFor(); await p.locator('.ai-note').getByText('Фальстарт: Два').waitFor(); await shot(p, 'kit-base');
    await go(); await hit(2); assert.equal(await hall.locator('h1').textContent(), 'готово', 'misses this question'); await hit(1); await hall.getByText('перша 1').waitFor(); await base.getByText('Відповідають').waitFor(); await base.getByText('+10').waitFor();
    assert.ok(await p.locator('.ai-note').isHidden()); await go(); await hit(2); await hall.getByText('перша 2').waitFor(); await go(); await base.getByText('Тисніть!').waitFor(); await base.getByText('3', { exact: true }).waitFor(); await p.locator('#pause').click(); await base.getByText('Пауза').waitFor(); await p.locator('#pause').click(); await base.getByText('Час вийшов').waitFor({ timeout: 9000 });
    // The shipped kit holds a minified list: its own builder must still read every name there.
    const shipped = path.join(dir, 'shipped'); fs.mkdirSync(shipped);
    for (const e of await zip.read(new Blob([fs.readFileSync(path.join(fw, 'web/arena/ai-kit.zip'))]))) if (!e.dir) { const to = path.join(shipped, e.name); fs.mkdirSync(path.dirname(to), { recursive: true }); fs.writeFileSync(to, Buffer.from(await (await e.blob()).arrayBuffer())); }
    const read = JSON.parse(require('node:child_process').execFileSync('python3', ['-B', '-c', "import json,sys;from pathlib import Path;sys.path.insert(0,sys.argv[1]);import zibraty as z;h=z.ready({'zahotovky.js':Path(sys.argv[1])/'gra/zahotovky.js'});print(json.dumps({k:sorted(v) for k,v in h.items()}))", shipped], { encoding: 'utf8' }));
    assert.deepEqual(read, { worlds: all.worlds, fx: all.fx, kartky: all.kartky, rukh: all.rukh });
    // A made-up name is caught before the ZIP exists.
    const made = path.join(dir, 'made'); fs.cpSync(path.join(shipped, 'gra'), made, { recursive: true });
    fs.writeFileSync(path.join(made, 'vmist.js'), fs.readFileSync(path.join(made, 'vmist.js'), 'utf8').replace("back: 'kosmos'", "back: 'space', fx: 'iskry stars'"));
    const refused = require('node:child_process').spawnSync('python3', ['-B', path.join(shipped, 'zibraty.py'), made, path.join(dir, 'made.zip'), '--prosto'], { encoding: 'utf8' });
    assert.ok(refused.status && /«space» немає/.test(refused.stdout + refused.stderr) && /«stars» немає/.test(refused.stdout + refused.stderr), refused.stdout + refused.stderr);
    const kit = fs.readFileSync(path.join(fw, 'web/arena/ai-kit.zip'));
    await p.setInputFiles('#open', { name: 'kit.zip', mimeType: 'application/zip', buffer: kit }); await p.getByText('Це набір для ШІ').waitFor();
    const names = (await zip.read(new Blob([kit]))).map(e => e.name);
    for (const n of ['AGENTS.md', 'LAMPA.md', 'DYZAIN.md', 'MOZHLYVOSTI.md', 'gra/scena.js', 'gra/pravyla.js', 'pryklady/arena/gra.js', 'proba.html', 'zibraty.py', 'gra/game.json', '00-START.md', 'SKILL.md', 'gra/zahotovky.js']) assert.ok(names.includes(n), n);
    await p.setViewportSize({ width: 390, height: 844 });
    assert.ok(await p.evaluate(() => document.documentElement.scrollWidth <= innerWidth), 'phone width'); await shot(p, 'kit-phone');
    assert.deepEqual(errors, ['пізня помилка']); console.log('ai kit: ok');
  } finally { await browser.close(); fs.rmSync(dir, { recursive: true, force: true }); }
})().catch(e => { console.error(e); process.exit(1); });
