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

const scenario = {
  format:'brainring.arena', version:1, id:'editor-guard', title:'Медіараунд',
  teams:[{name:'Промінь', members:[
    {name:'Аня',photo:{type:'image',src:'media/one.png'}},
    {name:'Леся',photo:{type:'image',src:'media/two.png'},ext:{seat:2}}]}],
  final:{prizes:[{place:1,title:'Кубок'},{place:3,title:'Бронза',image:{type:'image',src:'media/medal.jpg'}}]},
  blocks:[
    { id:'board', title:'Медіаполе', kind:'board', columns:['Портрети','Числа'], rows:[100,200], questions:[
      { id:'photo', col:0, row:0, media:[{type:'image',src:'media/portrait.jpg'}] },
      { id:'number', col:1, row:1, type:'numeric', target:0, price:775, ext:{kept:true} }
    ] },
    { id:'quiz', title:'Бліц', questions:Array.from({length:10},(_,i)=>({id:'q'+i, text:'Запитання '+(i+1),...(i?{price:i*5}:{})})) },
    { id:'info', title:'Вступ', questions:[{id:'intro',type:'info',text:'Розминка'}] },
    { id:'bid', title:'Торги', questions:[{id:'lot',type:'auction',text:'Лот',auction:{judge:'each',step:1}},
      {id:'lot2',type:'auction',text:'Інший лот'}] }
  ]
};
async function exerciseEditor(p, shot) {
  const errors = [];
  const expect = (ok, note) => { if (!ok) errors.push(note); };
  await p.locator('.game-card.add input[type=file]').setInputFiles({
    name:'studio.json', mimeType:'application/json', buffer:Buffer.from(JSON.stringify(scenario))
  });
  const card = p.locator('.game-card', {hasText:scenario.title}).first();
  await card.getByRole('button', {name:'Змінити'}).click();
  const round = title => p.locator('#edTree button', {hasText:title}).click();
  const kind = label => p.locator('#edForm [aria-label="Вигляд"]').selectOption({label});
  const read = i => p.evaluate(i => Editor.pkg.blocks[i], i);
  const dialog = p.getByRole('dialog');
  await p.locator('.team-more summary').first().click();
  const members = p.locator('.team-more').first();
  const bulk = members.locator('textarea');
  if (await bulk.count()) {
    await bulk.fill('Леся');
  } else {
    await members.getByRole('button',{name:'Видалити учасника 1',exact:true}).click();
    if (await dialog.isVisible()) await p.locator('.modal button.bad').click();
  }
  const roster = await p.evaluate(()=>Editor.pkg.teams[0].members);
  expect(roster.length===1 && roster[0].photo.src==='media/two.png' && roster[0].ext?.seat===2,
    'removing the first member reassigned the wrong photo');
  await round('Карти');
  await p.getByRole('button',{name:'+ Карта',exact:true}).click();
  assert.equal(await p.evaluate(()=>Editor.pkg.abilities[0].id),'card1');
  await p.getByRole('button',{name:'Видалити карту',exact:true}).click();
  expect(!('abilities' in await p.evaluate(()=>Editor.pkg)), 'removing the only added card left an empty record');
  await round('Фінал і призи');
  await p.getByRole('button',{name:'+ за 2 місце', exact:true}).click();
  const places = ()=>p.evaluate(()=>Editor.pkg.final.prizes.map(v=>v.place));
  expect(JSON.stringify((await places()).sort())==='[1,2,3]','new prize reused an occupied place');
  // The winner may take several prizes, and a prize can move to another place.
  await p.getByRole('button',{name:'+ за 1 місце', exact:true}).click();
  assert.deepEqual(await places(),[1,1,2,3]);
  await p.getByLabel('За яке місце', {exact:true}).nth(1).selectOption('2');
  assert.deepEqual(await places(),[1,2,2,3]);
  await p.getByLabel('За яке місце', {exact:true}).nth(1).selectOption('1');
  assert.deepEqual(await places(),[1,1,2,3]);
  await p.getByRole('button',{name:'Видалити приз 1', exact:true}).nth(1).click();
  if (await dialog.isVisible()) await p.locator('.modal button.bad').click();
  assert.deepEqual(await places(),[1,2,3]);
  // Second and third places may have several prizes too.
  for (const n of [2,3]) await p.getByRole('button',{name:`+ за ${n} місце`, exact:true}).click();
  assert.deepEqual(await places(),[1,2,2,3,3]);
  for (const n of [2,3]) {
    await p.getByRole('button',{name:'Видалити приз '+n, exact:true}).nth(1).click();
    if (await dialog.isVisible()) await p.locator('.modal button.bad').click();
  }
  assert.deepEqual(await places(),[1,2,3]);
  await p.getByRole('button',{name:'Видалити приз 1', exact:true}).click();
  if (await dialog.isVisible()) await p.locator('.modal button.bad').click();
  const bronze = await p.evaluate(()=>Editor.pkg.final.prizes.find(v=>v.title==='Бронза'));
  expect(bronze.place===3 && bronze.image.src==='media/medal.jpg','deleting a prize reassigned the remaining prizes');
  await round('Торги');
  await p.locator('.q-row').first().click();
  const policy = p.getByLabel('Хто відповідає', {exact:true});
  if (await policy.count()) {
    expect(await policy.locator('option:checked').innerText()==='Кожна команда зі ставкою', 'auction profile is hidden');
    await policy.selectOption({label:'Лише лідер торгів'});
    expect(((await read(3)).questions[0].auction.judge||'best')==='best','highest-bid policy did not apply');
    await policy.selectOption({label:'Кожна команда зі ставкою'});
    await policy.evaluate(node=>node.scrollIntoView({block:'center',behavior:'instant'}));
    await shot(p,'09_auction_policy');
  } else errors.push('no control for individual vs single-winner auction');
  await round('Торги');
  await p.locator('.q-row').nth(1).click();
  expect(!('auction' in (await read(3)).questions[1]), 'viewing an unconfigured auction changed its data');
  await policy.selectOption({label:'Кожна команда зі ставкою'});
  expect((await read(3)).questions[1].auction?.judge==='each', 'default lot did not accept a new policy');
  await policy.selectOption({label:'Лише лідер торгів'});
  const minBid = p.getByLabel('Найменша ставка', {exact:true});
  await minBid.fill('20');
  expect((await read(3)).questions[1].auction?.min===20,'default lot dropped a numeric setting');
  await minBid.clear();
  expect(await p.evaluate(()=>{
    const pkg=structuredClone(Editor.pkg);pkg.blocks[3].questions[0].auction.judge='unexpected';
    return BRPack.validate(pkg).errors.some(msg=>msg.includes('аукціон'));
  }), 'invalid auction judge passed validation');
  await round('Медіаполе');
  await p.locator('.ed-cell').last().click();
  const awards = p.locator('#edForm label',{hasText:'Бали за 1-ше'}).locator('input');
  for (const typo of ['300, х, 100','300, ,100','300, 200, 100, 50, 5']) {
    await awards.fill(typo); await awards.blur();
    expect(await p.evaluate(()=>BRPack.validate(Editor.pkg).errors.length>0), 'invalid prize shifted a place: '+typo);
  }
  await p.locator('#edSave').click();
  await p.locator('.modal', {hasText:'Спершу виправте помилки'}).waitFor({timeout:4000});
  await p.keyboard.press('Escape');
  await awards.fill('300, 200, 100'); await awards.blur();
  await round('Медіаполе');
  await shot(p, '06_media_board');
  await kind('Питання по черзі');
  const seq = await read(0);
  expect(seq.questions[0].price === 100 && seq.questions[1].price === 775, 'board → sequence changed point values');
  await kind('Поле з темами й цінами');
  const back = await read(0);
  expect(back.questions[1].price === 775, 'sequence → board discarded the custom price');
  expect((back.questions[0].price ?? back.rows[0]) === 100, 'row price lost on return');
  await round('Бліц');
  await kind('Поле з темами й цінами');
  const board = await read(1);
  expect(board.questions.every((q,i)=>q.price===i*5), 'conversion silently removed per-question scores');
  expect(board.questions.every(q=>q.col>=0 && q.col<board.columns.length && q.row>=0 && q.row<board.rows.length),
    'conversion hid questions outside the initial 3×3 grid');
  await kind('Питання по черзі');
  expect((await read(1)).questions[0].price===0,'an unpriced sequence question acquired a row price');
  await kind('Поле з темами й цінами');
  await round('Вступ');
  await kind('Поле з темами й цінами');
  if (await dialog.isVisible()) await p.keyboard.press('Escape');
  expect(((await read(2)).kind || 'sequence')==='sequence', 'an intro became an invalid board cell');
  await round('Медіаполе');
  for(const label of ['Прибрати тему 1','Прибрати рядок 2']){
    await p.getByRole('button',{name:label,exact:true}).click();
    const guarded = await dialog.isVisible();
    expect(guarded, label+': no confirmation');
    if(guarded) {
      await shot(p, label.endsWith('1')?'07_media_delete':'08_numeric_delete');
      await p.getByRole('button',{name:'Скасувати'}).click();
    }
    expect((await read(0)).questions.length===2,label+': lost a question');
  }
  await kind('Заставка');
  if (await dialog.isVisible()) await p.keyboard.press('Escape');
  expect((await read(0)).kind === 'board', 'refused conversion changed the board anyway');
  assert.deepEqual(errors, []);
  await p.locator('.ed-cell').first().click();
  await p.getByRole('button',{name:'Очистити клітинку'}).click();
  await p.getByRole('button',{name:'Скасувати'}).click();
  assert.equal((await read(0)).questions[0].media[0].src,'media/portrait.jpg');
  await round('Медіаполе');
  await p.locator('#edSave').click();
  await p.locator('#edStatus',{hasText:/^Збережено$/}).waitFor({timeout:10000});
  const saved = await p.evaluate(async id=>BRPack.fromJsonl(await BR.download('scenario?id='+id)),scenario.id);
  assert.equal(saved.blocks[0].questions[0].media[0].src,'media/portrait.jpg');
  assert.equal(saved.blocks[0].questions[1].target,0);
  assert.deepEqual(saved.blocks[0].questions[1].awards,[300,200,100]);
  assert.deepEqual(saved.teams[0].members,[scenario.teams[0].members[1]]);
  assert.equal(saved.final.prizes.find(v=>v.title==='Бронза').place,3);
  assert.deepEqual(saved.blocks[3].questions[0].auction,{judge:'each',step:1});
  assert.deepEqual(saved.blocks[3].questions[1],scenario.blocks[3].questions[1]);
  assert.equal(saved.blocks[0].questions[1].ext.kept,true);
  assert.equal(saved.blocks[0].questions[1].price,775);
  assert.deepEqual(saved.blocks[1].questions.map(q=>q.price),scenario.blocks[1].questions.map(q=>q.price??0));
  await p.getByRole('button',{name:'Прибрати тему 1',exact:true}).click();
  await p.locator('.modal button.bad').click();
  assert.deepEqual((await read(0)).questions.map(q=>[q.id,q.col,q.row]),[['number',0,1]]);
  console.log('PASS editor: guarded media-only deletion, board/sequence prices, photo identity, sparse prize places, auction judges, invalid numeric awards blocked, save and reload');
}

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
    const oversized={title:'Довга тема',cats:[{name:'Тема',qs:Array.from({length:17},(_,i)=>({q:'Питання '+i}))}]};
    const library = () => p.evaluate(async()=> (await BR.scenarios()).scenarios.map(g=>g.id));
    const before = await library();
    await p.locator('.game-card.add input[type=file]').setInputFiles({
      name:'game.json',mimeType:'application/json',buffer:Buffer.from(JSON.stringify(oversized))
    });
    await p.locator('.modal',{hasText:'дозволено до 16'}).waitFor({timeout:4000});
    await p.keyboard.press('Escape');
    assert.deepEqual(await library(),before,'oversized original left a partial game on the lamp');
    console.log('PASS original upload refuses silent loss of the seventeenth question');
    // The controller accepts a complete JSON package directly
    // as well as question-by-question JSONL. Keep both readable on this pult.
    const legacy = {format:'brainring.arena', version:1, id:'plain-json', title:'Архівна вікторина',
      blocks:[{id:'round',title:'Розминка',questions:[{id:'q0',price:75,text:'Скільки буде 2 + 2?',answer:'4'}]}]};
    const receipt = await p.evaluate(pkg => BR.upload(pkg.id,JSON.stringify(pkg,null,2),0),legacy);
    assert.equal(receipt.ok,true,JSON.stringify(receipt));
    await p.locator('[data-tab=library]').click();
    const storedJSON = p.locator('.game-row',{hasText:legacy.title});
    await storedJSON.getByRole('button',{name:'Змінити', exact:true}).click();
    await p.locator('#edTree:visible, .modal:visible').first().waitFor({timeout:4000});
    assert.equal(await p.locator('.modal:visible').allTextContents().then(t=>t.join('')), '', 'valid JSON failed to open');
    await p.locator('#edTree button',{hasText:'Карти'}).click();
    assert.deepEqual(await p.evaluate(()=>Editor.pkg),legacy,'view-only visit unexpectedly rewrote the package');
    await p.locator('[data-tab=library]').click();
    const [download] = await Promise.all([p.waitForEvent('download',{timeout:4000}),
      storedJSON.getByRole('button',{name:'Файл гри',exact:true}).click()]);
    assert.equal(await download.failure(),null);
    assert.match(download.suggestedFilename(),/\.brainring$/);
    const zip = require(path.resolve(fw,'web/arena/zip.js'));
    const archive = await zip.read(new Blob([fs.readFileSync(await download.path())]));
    assert.deepEqual(JSON.parse(await (await zip.gameEntry(archive).blob()).text()),legacy);
    await storedJSON.getByRole('button',{name:'Медіа для залу',exact:true}).click();
    await p.locator('.modal',{hasText:'Немає медіа для ZIP'}).waitFor({timeout:3000});
    await p.keyboard.press('Escape');
    await p.locator('[data-tab=game]').click();
    console.log('PASS editor: plain JSON already on lamp can be edited, exported and inspected for audience media');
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
    await p.getByRole('button', { name: 'Створити вручну' }).click();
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
    await exerciseEditor(p,shot);
    assert.deepEqual(errors, []);
    console.log('PASS web editor: open file, edit question with picture, cards/final/rules, save to lamp, new game from scratch');
  } finally { await browser.close(); sim.stop(); }
})().catch(e => { console.error(e); if (errors.length) console.error(errors.join('\n')); process.exit(1); });
