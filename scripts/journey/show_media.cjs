'use strict';
// node scripts/journey/show_media.cjs SIM_BIN FW_DIR
// No original files needed. Host and projector are DIFFERENT browser profiles.
const assert = require('node:assert/strict');
const path = require('node:path');
const { createHash } = require('node:crypto');
const { chromium } = require('playwright');
const [binary, firmware] = process.argv.slice(2);
const { startSim, login, watch } = require(path.resolve(firmware, 'tools/lamp-sim/web_sim.cjs'));
const zip = require(path.resolve(firmware, 'web/arena/zip.js'));
const hash = data => createHash('sha256').update(data).digest('hex');
async function archive(entries, name = 'show.zip') {
  const zipped = await zip.write(entries.map(([name, data]) => ({ name, data })));
  return { name, mimeType: 'application/zip', buffer: Buffer.from(await zipped.arrayBuffer()) };
}
async function prepare(page, file) {
  await page.locator('#prepareMedia').setInputFiles(file);
  await page.waitForFunction(() => !document.getElementById('prepareMedia').disabled);
  return page.locator('#mediaStatus').textContent();
}
const has = async (p, data) => p.evaluate(async h => !!(await Media.get(h)), hash(data));
const asBytes = data => Buffer.from(data);
const png = Buffer.from('iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAYAAAAfFcSJAAAADUlEQVQI12P4z8DwHwAFAAH/VscvDQAAAABJRU5ErkJggg==','base64');

const button = (p,name) => p.getByRole('button', {name, exact:true});
async function share(browser, sim, p, deck, title, hint, secret, answer, errors) {
  await p.locator('.game-card.add input[type=file]').setInputFiles(deck);
  await p.locator('.game-card',{hasText:title}).first().waitFor();
  await p.locator('#tabs button[data-tab=library]').click();
  const row=p.locator('.game-row',{hasText:title});
  await row.waitFor();
  const share=button(row,'Медіа для залу');
  assert.equal(await share.count(),1,'the separate projector should not need the private host package');
  const dialog=p.getByRole('dialog');
  await share.click();
  await button(dialog,'Скасувати').click();
  await share.click();
  await dialog.waitFor();
  assert.match(await dialog.innerText(),/питан/i);
  assert.match(await dialog.innerText(),/відповід/i);
  const ready=p.waitForEvent('download');
  await button(dialog,'Зберегти ZIP').click();
  const dl=await ready;
  const bytes=[];
  for await(const part of await dl.createReadStream()) bytes.push(part);
  const archiveBytes=Buffer.concat(bytes);
  assert.equal(dl.suggestedFilename(),'BrainRing-hall.zip');
  const files=await zip.read(new Blob([archiveBytes]));
  const name='media/'+hash(hint)+'.txt';
  assert.deepEqual(files.map(e=>e.name),[name]);
  assert.equal(await (await files[0].blob()).text(),hint.toString());
  assert.ok(!archiveBytes.includes('PRIVATE_')&&!archiveBytes.includes('game.json'));
  // Install that public-only archive in a third, clean, unauthorised browser.
  const audience=await browser.newPage({screen:{width:1680,height:1050},viewport:{width:1280,height:720}});
  watch(audience,errors,'independent');
  audience.setDefaultTimeout(6000);
  await audience.goto(sim.base+'/arena/scenarios/public');
  await audience.locator('#place').waitFor();
  const wrong=await archive([[name,secret]]);
  assert.match(await prepare(audience,wrong),/помилок: 1/);
  assert.equal(await has(audience,secret),false,'wrong digest must not be cached or aliased');
  assert.equal(await prepare(audience,{name:dl.suggestedFilename(), mimeType:'application/zip', buffer:archiveBytes}), 'Підготовлено: 1');
  assert.equal(await has(audience,answer),false);
  assert.equal(await has(audience,hint),true);
  await audience.locator('#placeSkip').click();
  await button(row,'Грати').click();
  await p.waitForFunction(()=>!App.busy && App.state?.arena?.phase==='idle');
  assert.ok(!(await audience.locator('body').innerText()).includes(hint.toString()));
  await p.locator('#dock button.primary').click();
  await audience.getByText(hint.toString(),{exact:true}).waitFor();
  const current=await audience.evaluate(()=>BR.json('GET','public'));
  assert.equal(current.question.media.length,1);
  assert.equal(current.question.media[0].sha256,hash(hint));
  assert.ok(!JSON.stringify(current).includes(hash(secret)));
  assert.ok(!JSON.stringify(current).includes(hash(answer)));
  assert.doesNotMatch(await audience.locator('body').innerText(),/PRIVATE_/);
  await audience.close();
  console.log('PASS anonymous, verified hall ZIP; shared SHA kept once, host and answer-only bytes excluded, no display before question');
}
async function main() {
  const sim = await startSim(binary, firmware, 'teams=2', 'browser');
  const browser = await chromium.launch({ executablePath: process.env.BR_CHROMIUM });
  try {
    const p = await browser.newPage();
    const hall = await browser.newPage({ screen: { width: 1680, height: 1050 }, viewport: { width: 360, height: 800 } });
    p.setDefaultTimeout(6000); hall.setDefaultTimeout(6000);
    const errors = [];
    watch(p, errors, 'host'); watch(hall, errors, 'hall');
    await login(p, sim);
    await hall.goto(sim.base + '/arena/scenarios/public');
    await hall.locator('#place').waitFor();
    await hall.evaluate(() => {
      window.statusChanges = [];
      const status = document.getElementById('mediaStatus');
      new MutationObserver(() => statusChanges.push(status.textContent)).observe(status, { childList: true, subtree: true });
    });
    const game = { title: 'Тест', logo: './Ілюстрації/LOGO.png', teams: [{name:'Сині'},{name:'Жовті'}],
      rules: { profile: 'original' }, cats: [{ name: 'Раунд', qs: [{ q: 'Запитання', a: 'Ключ', pts: 100 }] }] };
    const original = ['Подія/game.json', JSON.stringify(game)];
    const decoy = ['Ілюстрації/logo.png', 'PRIVATE_WRONG_FOLDER'];
    const extra = ['Подія/media/no.png', 'PRIVATE_UNUSED'];
    const good = ['Подія/Ілюстрації/logo.PNG', png];
    const complete = await archive([original, decoy, extra, good]);
    const input = p.locator('.game-card.add input[type=file]');
    await input.setInputFiles(complete);
    await p.locator('.game-card', {hasText: game.title}).first().waitFor();
    assert.equal(await has(p, png), true);
    assert.equal(await has(hall, png), false, 'no shared browser storage');
    assert.equal(await prepare(hall, complete), 'Підготовлено: 1');
    assert.equal(await has(hall, png), true, 'projector must import original media beside game.json');
    assert.equal(await has(hall, extra[1]), false, 'an unused media folder is not a game reference');
    assert.equal(await has(hall, decoy[1]), false, 'never fall back to the root for a wrapped game');
    assert.equal(await hall.locator('#place #prepareMedia').count(), 1, 'prepare media before full screen');
    assert.equal(await hall.locator('#place').evaluate(n => n.scrollWidth <= n.clientWidth + 1), true);
    await hall.locator('#placeSkip').click();
    assert.equal(await hall.locator('#place #prepareMedia').count(), 0, 'file picker is available after placement too');
    const broken = await archive([original, decoy]);
    assert.match(await prepare(hall, broken), /помилок: 1/);
    await input.setInputFiles(broken);
    await p.getByRole('dialog').filter({hasText:/LOGO\.png/}).getByRole('button',{name:'Зрозуміло'}).click();
    assert.equal(await has(p, decoy[1]), false, 'host must not import the wrong photo either');
    const ambiguous = await archive([original, good, ['Подія/Ілюстрації/LOGO.png', 'PRIVATE_DUPLICATE']]);
    assert.match(await prepare(hall, ambiguous), /помилок: 1/);
    assert.equal(await has(hall, 'PRIVATE_DUPLICATE'), false);

    // Export-style digest prefix, duplicate basenames, one private, no aliases.
    const secret = asBytes('PRIVATE_HOST_ONLY'), hint = asBytes('Зверніть увагу на колір.');
    const answer=asBytes('PRIVATE_ANSWER');
    const refs = [{ type: 'text', src:'host/PRIVATE_FILE.txt', sha256: hash(secret), show: 'host' },
      { type:'text', src:'secret/PRIVATE_WORD.txt',sha256:hash(hint),show:'host' },
      { type:'text', src:'answer/PRIVATE_ANSWER.txt',sha256:hash(answer),show:'answer' },
      { type: 'text', src: 'puzzle/PRIVATE_FILE.txt', sha256: hash(hint), show: 'question' }];
    const arena = { format:'brainring.arena', version:1, id:'quiz', title:'Таємниця кольору', rules:{reveal:'onSelect'},
      blocks:[{id:'one',kind:'sequence',questions:[{id:'one',type:'buzzer',text:'Що це?',answer:'PRIVATE_ANSWER',notes:'PRIVATE_NOTES',media:refs,price:100}]}] };
    const packed = data => ['quiz/media/' + hash(data).slice(0, 12) + '-PRIVATE_FILE.txt', data];
    const deck = await archive([['quiz/game.json', JSON.stringify(arena)], packed(hint), packed(secret), packed(answer),
      ['other/media/outside.txt', 'PRIVATE_OTHER']], 'quiz.brainring');
    assert.equal(await prepare(hall, deck), 'Підготовлено: 2');
    assert.equal(await has(hall, hint), true);
    for (const privateData of [secret, 'PRIVATE_OTHER']) assert.equal(await has(hall, privateData), false);
    assert.equal(await hall.evaluate(() => Media.text({src:'PRIVATE_FILE.txt'})), null);
    assert.equal(await hall.evaluate(() => statusChanges.some(s => /PRIVATE|LOGO|logo/i.test(s))), false,
      'a progress label on the projector must never advertise filenames');
    await hall.reload();
    assert.equal(await has(hall, png), true, 'no re-import after reopening the stage');
    assert.equal(await has(hall, hint), true);
    await share(browser,sim,p,deck,arena.title,hint,secret,answer,errors);
    assert.deepEqual(errors, []);
    console.log('PASS independent projector: original ZIP, folder isolation, missing/collision, privacy, reload');
  } finally { await browser.close(); sim.stop(); }
}
main().catch(e => { console.error(e); process.exitCode = 1; });
