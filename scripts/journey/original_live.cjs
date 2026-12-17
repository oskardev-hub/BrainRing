'use strict';
// node scripts/journey/original_live.cjs SIM_BIN FW_DIR PRIVATE_ORIGINAL_ZIP [original|tournament]
// Two independent profiles: fresh host via phone approval and a projector
// without host credentials. No fixture, screenshots or game data are exported.
const assert = require('node:assert/strict');
const fs = require('node:fs');
const os = require('node:os');
const path = require('node:path');
const { createHash } = require('node:crypto');
const { chromium } = require('playwright');
const { observePlayback } = require('./playback_observer.cjs');
const [binary, firmware, source, choice] = process.argv.slice(2);
if (!binary || !firmware || !source || choice && !['original', 'tournament'].includes(choice)) {
  console.error('Specify the lamp simulator, firmware root, local original ZIP and optionally a rules profile.');
  process.exit(2);
}
// Errors from fs, Playwright and assert can include absolute paths, the
// chosen filename, or the actual question. Keep only a stable diagnostic.
function diagnostic(error) {
  const line = /original_live[.]cjs:(\d+):/.exec(error.stack)?.[1];
  const kind = ['TimeoutError','AssertionError','TypeError','SyntaxError'].includes(error.name) ? error.name : 'Error';
  const operation = /^(?:locator|page|browser|download)[.]\w+(?=:)/.exec(error.message)?.[0];
  const code = ['ENOENT','EACCES','ENOSPC','EPERM'].includes(error.code) ? error.code : '';
  return [kind, operation, code, line && 'line ' + line].filter(Boolean).join(' ');
}
const { startSim, login, watch } = require(path.resolve(firmware, 'tools/lamp-sim/web_sim.cjs'));
const zip = require(path.resolve(firmware, 'web/arena/zip.js'));
const digest = bytes => createHash('sha256').update(bytes).digest('hex');
const button = (p, name) => p.getByRole('button', { name, exact: typeof name === 'string' });
const primary = p => p.locator('#dock button.primary');
const current = p => p.evaluate(() => BR.json('GET', 'state'));
const hallState = p => p.evaluate(() => BR.json('GET', 'public'));
const history = p => p.evaluate(async () => (await BR.json('GET', 'history?offset=0')).games);
const phase = (p, q, phase) => p.waitForFunction(([q, phase]) =>
  !App.busy && App.state?.arena?.q === q && App.state.arena.phase === phase, [q, phase]);
const match = p => p.locator('.game-card:not(.quick):not(.add):not(.muted-card)').first();

async function fixture(directory) {
  const bytes = fs.readFileSync(source);
  assert.equal(digest(bytes), 'dc0904c7873990f29f336859d08e7048cdb6fa7da8d25d887bbb335b32680bde',
    'expected the verified private portable original, not a demo');
  const entries = await zip.read(new Blob([bytes]));
  const game = JSON.parse(await (await zip.gameEntry(entries).blob()).text());
  assert.equal(game.rules.profile, 'original');
  const assets = await Promise.all(entries.filter(e => /\.(mp4|png|jpg)$/i.test(e.name)).map(async e => {
    const data = await e.blob();
    return { name: 'Гра/' + e.name, data, sha: digest(new Uint8Array(await data.arrayBuffer())) };
  }));
  assert.equal(new Set(assets.map(f => f.sha)).size, 28);
  // Same game and original media. Only the rules choice changes. A surrounding
  // directory exercises archives as people actually send them from a laptop.
  game.rules.profile = 'tournament';
  // Match the real file picker. Playwright serialises buffer uploads as
  // ~50 MB of base64 JS before a single input event, even on a blank page.
  const tournament = path.join(directory, 'show.zip');
  if (choice !== 'original') {
    const nested = await zip.write([{name:'Гра/game.json', data: JSON.stringify(game)}, ...assets]);
    fs.writeFileSync(tournament, new Uint8Array(await nested.arrayBuffer()), { flag:'wx', mode:0o600 });
  }
  return { hashes: assets.map(a => a.sha).sort(), original: source, tournament };
}

async function importShow(p, hall, f, profile) {
  const file = f[profile];
  const add = p.locator('.game-card.add input[type=file]');
  await add.setInputFiles(file);
  await match(p).waitFor({timeout: 60000});
  const scenario = await p.evaluate(async () => {
    const games = (await BR.scenarios()).scenarios;
    const g = games.find(g => g.meta?.questions === 40);
    const pkg = BRPack.parse(await BR.scenario(g.id, {rev:g.meta.rev}));
    const refs = gameMediaRefs(pkg);
    let found = 0;
    for (const m of refs) if (await Media.resolve(m)) found++;
    return { hashes: refs.map(m => m.sha256), found, teams: pkg.teams.length,
      questions: pkg.blocks.flatMap(b => (b.questions || []).map(q => ({
        type:q.type, price:q.price ?? b.rows?.[q.row], clues:q.clues?.map(c => c.price),
        image:q.media?.[0]?.sha256, each:q.auction?.judge === 'each'
      }))) };
  });
  assert.equal(scenario.teams, 4);
  assert.equal(scenario.questions.length, 40);
  assert.equal(scenario.questions.filter(q => q.type === 'written').length, profile === 'original' ? 0 : 8);
  assert.deepEqual(scenario.hashes.sort(), f.hashes);
  assert.equal(scenario.found, 28);
  assert.equal(await hall.evaluate(async h => !!(await Media.get(h)), scenario.hashes[0]), false);
  // A separate projector is not automatically fed the host's media store.
  let projector=file;
  if (profile==='tournament') {
    await p.locator('#tabs [data-tab=library]').click();
    await button(p.locator('.game-row'),'Медіа для залу').click();
    const pending=p.waitForEvent('download',{timeout:60000});
    await button(p.getByRole('dialog'),'Зберегти ZIP').click();
    const dl=await pending;
    try {
      assert.equal(dl.suggestedFilename(), 'BrainRing-hall.zip');
      projector=path.join(path.dirname(f.tournament), 'BrainRing-hall.zip');
      await dl.saveAs(projector);
    } finally { await dl.delete(); }
    const list=await zip.read(new Blob([fs.readFileSync(projector)]));
    assert.equal(list.length,28);
    assert.ok(list.every(e=>/^media\/[0-9a-f]{64}\.(jpg|png|mp4)$/.test(e.name)), 'only anonymous public media, never a manifest');
    assert.deepEqual(list.map(e=>e.name.slice(6,70)).sort(),scenario.hashes);
    await p.locator('#tabs [data-tab=game]').click();
    console.log('PASS nested game → projector-only ZIP, all 28 SHA identifiers and no scenario');
  }
  await hall.locator('#prepareMedia').setInputFiles(projector);
  await hall.waitForFunction(() => !document.querySelector('#prepareMedia').disabled, null, {timeout:60000});
  assert.equal(await hall.locator('#mediaStatus').textContent(), 'Підготовлено: 28');
  const decoded = await hall.evaluate(async refs => {
    let images = 0, videos = 0;
    for (const sha of refs) {
      const blob = await Media.get(sha);
      if (!blob || !blob.size) throw Error('projector missing referenced bytes');
      if (blob.type === 'video/mp4') { videos++; continue; }
      const img = new Image(); img.src = URL.createObjectURL(blob);
      try { await img.decode(); if (img.naturalWidth && img.naturalHeight) images++; }
      finally { URL.revokeObjectURL(img.src); }
    }
    return { images, videos };
  }, scenario.hashes);
  assert.deepEqual(decoded, { images:23, videos:5 });
  assert.equal(await hall.evaluate(() => window.playbacks.length), 0);
  await hall.locator('#placeSkip').click();
  await hall.reload();
  await hall.waitForFunction(() => document.body.classList.contains('placed'));
  assert.equal(await hall.evaluate(() => window.playbacks.length), 0);
  assert.equal(await hall.evaluate(async h => !!(await Media.get(h)), scenario.hashes[0]), true);
  console.log(profile, 'PASS host + separate hall: 28 original media, 23 images decoded, reload without re-import');
  return scenario.questions;
}

async function playable(hall, minimum, selector) {
  await hall.waitForFunction(([n, sel]) => {
    const v = document.querySelector(sel);
    return playbacks.length >= n && v?.videoWidth > 0 && v.readyState >= 2 && !v.paused &&
      v.currentTime > 0.2 && Number.isFinite(v.duration) && v.duration > 1 && !v.error;
  }, [minimum, selector]);
  assert.deepEqual(await hall.evaluate(() => [playbacks.length, playbackStats.rewinds]), [minimum, 0],
    'no unrequested video element or backward jump');
}
async function noRewind(hall, selector) {
  // A second operator adding a missing file is not a new video cue.
  await hall.evaluate(sel=>{window.currentClip=document.querySelector(sel); window.at=currentClip.currentTime;},selector);
  await hall.locator('#prepareMedia').setInputFiles({name:'offstage.txt',mimeType:'text/plain',buffer:Buffer.from('unused')});
  await hall.waitForFunction(()=>!document.getElementById('prepareMedia').disabled);
  await hall.waitForFunction(()=>!currentClip.isConnected || currentClip.currentTime>at+.4);
  assert.equal(await hall.evaluate(sel=>document.querySelector(sel)===currentClip,selector),true,
    'an unrelated successful file import must not rewind the current video');
}
async function introduce(p, hall) {
  const show = p.locator('.hall-panel');
  await hall.locator('.splash-title').waitFor();
  await hall.waitForFunction(() => document.querySelector('.brand-logo img')?.naturalWidth > 0);
  assert.equal(await hall.evaluate(() => playbacks.length), 0, 'idle must not auto-start an intro');
  await button(show, /Інтро/).click();
  await playable(hall, 1, '.intro-scene video');
  await noRewind(hall,'.intro-scene video');
  const select = show.locator('select[aria-label="Яку команду представити"]');
  for (let i = 0; i < 4; i++) {
    await select.selectOption(String(i));
    await button(show, 'Представити').click();
    await playable(hall, i + 2, '.team-scene video');
    if (i===1) await noRewind(hall,'.team-scene video');
    assert.equal((await hallState(hall)).stage.team.index, i);
  }
  assert.equal(await hall.evaluate(() => new Set(playbacks).size), 5);
  assert.equal(await p.locator('video').count(), 0, 'the pult must never play a second copy');
  const stills = await button(show, 'Лише картка').count();
  if (process.env.BR_EXPECT_LINEUP === '1') assert.equal(stills, 1, 'integrated lamp must support cards and lineup');
  if (stills) {
    await button(show,'Показати всі команди').click();
    await hall.locator('body[data-view=lineup]').waitFor({state:'attached'});
    for (let i=0; i<4; i++) {
      await select.selectOption(String(i));
      await button(show,'Лише картка').click();
      await hall.waitForFunction(async i=>{const s=await BR.json('GET','public');return (s.stage?.view==='card'||s.view==='card') && s.stage?.team?.index===i;},i);
      await hall.locator('body[data-view=card]').waitFor({state:'attached'});
      assert.equal(await hall.locator('video').count(),0);
    }
    await button(show,'Показати всі команди').click();
    await hall.locator('body[data-view=lineup]').waitFor({state:'attached'});
    assert.equal(await hall.evaluate(()=>playbacks.length),5);
    console.log('PASS 4 cards without clips + lineup after both opening styles');
  } else if (!await show.locator('.curtain').count()) await button(show, 'Гра').click();
  await hall.locator('video').waitFor({state:'detached'});
  assert.deepEqual(await hall.evaluate(() => [playbacks.length, playbackStats.rewinds]), [5, 0]);
  console.log('PASS explicit intro + 4 team clips: metadata, decoded video frames and advancing time, no host copy');
}
async function finish(p, fromDock = false) {
  if (fromDock) await primary(p).click();
  else await button(p.locator('.hall-panel'), 'Завершити гру').click();
  await button(p.getByRole('dialog',{name:'Завершити гру?'}), /^Завершити( гру)?$/).click();
  await p.waitForFunction(() => !App.busy && App.state.arena.state === 'finished');
}
async function rehearse(p, hall, sim, direct) {
  await button(match(p),'Репетиція').click();
  await phase(p, -1, 'idle');
  assert.equal((await current(p)).arena.rehearsal, true);
  await primary(p).click();
  await p.locator('[data-focus$=":board-cell:4"]').click();
  await phase(p, 4, 'ready');
  await primary(p).click();
  await phase(p, 4, 'open');
  await sim.post('/sim/press','team=1');
  await phase(p, 4, 'answer');
  await p.locator('#dock button.ok').click();
  await phase(p, 4, 'resolved');
  assert.equal((await current(p)).teams[0].score,100);
  await finish(p);
  if (direct) {
    await p.reload();
    await p.waitForFunction(()=>App.state?.arena?.state==='finished');
    assert.equal((await history(p)).length,0);
    assert.equal(await hall.evaluate(()=>playbacks.length),0);
    await button(p.locator('#dock'),'Почати гру з нуля').click();
    console.log('PASS rehearse, finish, reload, direct same-game transfer offered');
    return;
  }
  const hasStagedPodium = (await current(p)).arena.view === 'final';
  await button(p.locator('#dock'),'Закрити гру').click();
  if (hasStagedPodium) {
    // In a rehearsal we finish without announcing the podium. The ordinary
    // host choice still asks before discarding the remaining presentation.
    const close = p.getByRole('dialog', {name:'Закрити гру до кінця оголошення?'});
    await close.waitFor();
    assert.equal((await current(p)).arena.state, 'finished');
    await button(close, 'Закрити без оголошення').click();
  }
  await match(p).waitFor();
  assert.equal((await history(p)).length, 0, 'rehearsal must never enter the results list');
  await p.reload();
  await match(p).waitFor();
  assert.equal(await hall.evaluate(() => playbacks.length), 0);
  console.log('PASS rehearsal: score a buzzer, close, reopen trusted browser, zero history');
}
async function restart(p,hall,sim,q,boundary=false) {
  await button(p, 'Пауза').first().click();
  await p.waitForFunction(() => !App.busy && App.state.arena.paused);
  const before = await current(p);
  if (!boundary) assert.ok(before.arena.timer.left > 0);
  assert.ok((await sim.post('/sim/reboot','')).ok);
  await Promise.all([p.reload(),hall.reload()]);
  await p.waitForFunction(boot=>App.state?.arena?.technical && App.state.boot!==boot,before.boot);
  const after = await current(p);
  assert.equal(after.arena.session, before.arena.session);
  assert.equal(after.arena.q, q);
  assert.equal(after.arena.phase, before.arena.phase);
  assert.deepEqual(after.teams.map(t=>t.score), before.teams.map(t=>t.score));
  assert.deepEqual(after.arena.status, before.arena.status);
  assert.equal(after.arena.timer?.left, before.arena.timer?.left);
  assert.ok(!after.arena.timer?.running);
  await hall.locator('.pause').waitFor();
  await primary(p).click();
  await p.waitForFunction(idle => !App.busy && !App.state.arena.paused && (idle || App.state.arena.timer.running),boundary);
  console.log('PASS pause + simulated lamp reboot + both windows reloaded: question', q+1, 'scores and ms preserved');
}
async function mark(p,team,correct) {
  const rows = p.locator('#tab-game table tr:has(td)');
  await button(rows.nth(team), correct ? 'Вірно':'Невірно').click();
  await p.waitForFunction(([team,mark]) => !App.busy && App.state.arena.entries.some(e=>e.team===team&&e.mark===mark),
    [team,correct ? 'correct':'wrong']);
}
async function bid(p,team,value) {
  const input=p.locator('input[aria-label^="Ставка команди"]').nth(team);
  await input.fill(String(value));
  await button(input.locator('..'),'Зберегти').click();
  await p.waitForFunction(([team,bid]) => !App.busy && App.state.arena.entries.some(e=>e.team===team&&e.bid===bid),[team,value]);
}
async function judge(p,hall,sim,q,source,scores) {
  const player = q % 4;
  if (source.type === 'written') {
    await phase(p,q,'writing');
    await primary(p).click();
    await phase(p,q,'entry');
    for (let i=0;i<4;i++) await mark(p,i,player===i);
    await button(p,'Зафіксувати результати').click();
    scores[player]+=source.price;
  } else if (source.type === 'auction') {
    await phase(p,q,'bidding');
    const amount=source.each ? 131 : 150;
    await bid(p,0,amount); await bid(p,1,50);
    const hidden=await hallState(hall);
    assert.ok(!hidden.bid && !hidden.bids,'no advance bid disclosure');
    if(q===36) await restart(p,hall,sim,q);
    await button(p,'Закрити ставки').click();
    if(source.each) {
      await phase(p,q,'entry');
      await mark(p,0,true); await mark(p,1,false);
      await button(p,'Зафіксувати результати').click();
      scores[1]-=50;
    } else {
      await phase(p,q,'answer');
      assert.equal((await current(p)).arena.player,0);
      await p.locator('#dock button.ok').click();
    }
    scores[0]+=amount;
  } else {
    await phase(p,q,'open');
    if (q===24) {
      await restart(p,hall,sim,q);
      await hall.waitForFunction(() => document.querySelector('.media img')?.naturalWidth > 0);
    }
    const press=await sim.post('/sim/press','team='+(player+1));
    assert.equal((await press.json()).result,1);
    await phase(p,q,'answer');
    await p.waitForFunction(t=>App.state?.arena?.player===t&&!App.busy,player);
    await p.locator('#dock button.ok').click();
    scores[player]+=source.clues ? source.clues[1] : source.price;
  }
  await phase(p,q,'resolved');
  const now=await current(p);
  assert.deepEqual(now.teams.map(t=>t.score),scores,'verdict and score #'+(q+1));
  assert.equal(now.arena.played,q+1);
}
async function play(p,hall,sim,questions,direct) {
  const scores=[0,0,0,0];
  if(!direct) await button(match(p),'Грати').click();
  // Closing a rehearsal explicitly preserves its scoreboard on classic.
  // It must be cleared deliberately, never carried into the real show.
  await button(p.getByRole('dialog',{name:'Почати гру з нуля?'}),'Почати з нуля').click();
  await phase(p,-1,'idle');
  const live=await current(p);
  assert.deepEqual(live.teams.map(t=>t.score),scores);
  assert.ok(!live.arena.rehearsal);
  await introduce(p,hall);
  await primary(p).click();
  for (let q=0;q<40;q++) {
    const source=questions[q];
    if (q<36) await p.locator('[data-focus$=":board-cell:'+q+'"]').click();
    else await primary(p).click();
    await phase(p,q,'ready');
    const projected=await hallState(hall);
    assert.equal(projected.question?.index,q);
    assert.ok(!('answer' in projected.question) && !('notes' in projected.question), 'private answer #'+(q+1));
    if (source.type === 'auction' && (await current(p)).arena.questionSealed === true) {
      assert.equal(projected.question.sealed,true,'original auction hides the selected question');
      assert.ok(!projected.question.text && !projected.question.media?.length && !projected.question.clues?.length,
        'no early public question, question assets or clues');
      assert.equal(await p.locator('details.host-answer').count(),0,'no early reveal on the updated pult');
      await hall.getByRole('heading',{name:'Готуємо ставки',exact:true}).waitFor();
    } else {
      await p.locator('details.host-answer summary').click();
      assert.equal(await p.locator('details.host-answer').evaluate(n=>n.open),true);
    }
    if (source.clues) {
      assert.equal(projected.question.clues.length,1);
      await button(p.locator('#dock'),'Наступна підказка').click();
      await p.waitForFunction(()=>!App.busy&&App.state.arena.clue===1);
      assert.equal((await hallState(hall)).question.clues.length,2);
    }
    if (source.image) {
      assert.equal(projected.question.media[0].sha256,source.image);
      await hall.waitForFunction(async hash=>{
        const img=document.querySelector('.media img');
        if(!img?.naturalWidth || !img.src.startsWith('blob:'))return false;
        try { return await hashBlob(await (await fetch(img.src)).blob())===hash; } catch { return false; }
      },source.image,{polling:120});
    }
    await primary(p).click();
    await judge(p,hall,sim,q,source,scores);
    if (q===19 || q===35) {
      await restart(p,hall,sim,q,true);
      const next=primary(p);
      assert.match(await next.innerText(),/Далі: /, 'completed board needs the next unlocked round, not a blind return');
      await next.click();
      await phase(p,-1,'idle');
      assert.equal((await current(p)).arena.block,q===19?2:3);
      console.log('PASS next round unlocked after',q+1,'questions');
    } else if (q<36) {
      await primary(p).click(); await phase(p,-1,'idle');
    }
  }
  await finish(p,true);
  const panel=p.locator('.hall-panel');
  await button(panel,/Оголосити наступну команду/).click();
  for (let i=1;i<4;i++) {
    await hall.waitForFunction(n=>document.querySelectorAll('.final-row:not(.hidden)').length===n,i);
    await button(panel,/Оголосити наступну команду/).click();
  }
  await hall.waitForFunction(()=>document.querySelectorAll('.final-row:not(.hidden)').length===4);
  await button(panel,/Призи/).click();
  await hall.waitForFunction(()=>[...document.querySelectorAll('.prizes .prize img')].filter(i=>i.naturalWidth>0).length===2);
  const games=await history(p);
  assert.equal(games.length,1); assert.equal(games[0].summary.played,40);
  assert.deepEqual(games[0].summary.teams.map(t=>t.score),scores);
  console.log('PASS full 40-question show, 12 on-stage question images, podium, both prizes, one saved final:', scores.join('/'));
}
async function run(browser, f, profile) {
  const sim = await startSim(binary, firmware, 'teams=4','browser');
  const p = await browser.newPage({ viewport:{width:1440,height:900}, reducedMotion:'reduce' });
  const hall = await browser.newPage({ screen:{width:1920,height:1080}, viewport:{width:1280,height:720}, reducedMotion:'reduce' });
  try {
    const errors=[];
    p.setDefaultTimeout(10000); hall.setDefaultTimeout(10000);
    watch(p,errors,'host'); watch(hall,errors,'hall');
    await hall.addInitScript(observePlayback);
    hall.on('request', req=>{
      const u=new URL(req.url());
      if (u.origin!==sim.base || u.pathname.includes('/api/') && !u.pathname.endsWith('/public')) errors.push('non-public hall request');
    });
    await login(p,sim);
    await hall.goto(sim.base+'/arena/scenarios/public');
    const questions=await importShow(p,hall,f,profile);
    await rehearse(p,hall,sim,profile==='original');
    await play(p,hall,sim,questions,profile==='original');
    assert.equal(errors.length,0,'unexpected browser errors or private request');
    console.log(profile,'PASS independent browsers, private ZIP bytes never written to the repo');
  }catch(e){
    // Keep questions, answers, team names and media off build logs.
    const report=await p.evaluate(()=>{const a=App.state?.arena;return {q:a?.q, phase:a?.phase, block:a?.block,
      view:a?.view,played:a?.played,paused:a?.paused,modal:!!document.querySelector('.modal'),timerLeft:a?.timer?.left,timerRunning:a?.timer?.running,busy:App.busy,latestPlayer:a?.player,hasVerdict:!!document.querySelector('#dock button.ok:not(:disabled)')};}).catch(()=>({}));
    console.error(profile, report, diagnostic(e));
    process.exitCode=1;
  } finally { await p.close(); await hall.close(); sim.stop(); }
}
(async()=>{
  const directory=fs.mkdtempSync(path.join(os.tmpdir(), 'brainring-live-'));
  try {
    if (process.platform !== 'win32') assert.equal(fs.statSync(directory).mode & 0o777, 0o700);
    const f=await fixture(directory);
    const browser=await chromium.launch({executablePath:process.env.BR_CHROMIUM});
    try{for(const profile of choice?[choice]:['original','tournament']) await run(browser,f,profile);}
    finally{await browser.close();}
  } finally { fs.rmSync(directory, { recursive:true, force:true }); }
})().catch(e=>{console.error(diagnostic(e));process.exitCode=1;});
