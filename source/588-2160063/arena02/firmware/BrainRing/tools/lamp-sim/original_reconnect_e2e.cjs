// Chromium exercises the APK's Original Show page and the actual native JS
// bridge. The Java/socket boundary is replaced with a local C++ lamp simulator.
const assert = require('node:assert/strict');
const fs = require('node:fs');
const os = require('node:os');
const path = require('node:path');
const {spawn} = require('node:child_process');
const {once} = require('node:events');
let chromium;
try { ({chromium} = require('playwright-core')); } catch { ({chromium} = require('playwright')); }
async function within(promise,label) {
  let timer;
  try {
    return await Promise.race([promise,new Promise((_,reject)=>{timer=setTimeout(()=>reject(Error(label+' timed out')),6500);})]);
  } finally { clearTimeout(timer); }
}

(async () => {
  const [bin, fw] = process.argv.slice(2).map(p => path.resolve(p));
  const temp = fs.mkdtempSync(path.join(os.tmpdir(), 'og-reconnect-'));
  const port = process.env.BR_OG_TEST_PORT || '18779';
  const base = 'http://127.0.0.1:' + port;
  const sim = spawn(bin, [port, fw+'/web/operator', fw+'/web/arena', temp, fw+'/web/original']);
  let browser;
  try {
    const [line] = await once(sim.stdout, 'data');
    const [, code] = /code (\d+)/.exec(String(line));
    browser = await chromium.launch({executablePath:process.env.BR_CHROMIUM});
    const ctx = await browser.newContext({viewport:{width:1440,height:900}});
    const op = await ctx.newPage(), hall = await ctx.newPage();
    op.setDefaultTimeout(6500); hall.setDefaultTimeout(6500);
    const errors = [];
    for (const p of [op,hall]) p.on('pageerror',e => errors.push(e.message));
    const post = (route, form) => ctx.request.post(base+route,{form,headers:{'X-BrainRing':'1'}});
    const state = async () => (await (await ctx.request.get(base+'/arena/og/api/state')).json()).state;
    assert((await post('/arena/api/v2/pair',{code})).ok());
    let offline = false, dropScore = '', fault, signalFault, lastWrong;
    const faults = [];
    const watch = type => {
      dropScore = type;
      fault = new Promise(resolve => { signalFault = resolve; });
    };
    await op.exposeBinding('simBridge',async ({page},id,method,route,type,encoded) => {
      const data = Buffer.from(encoded,'base64');
      const answer = (status, body='') => page.evaluate(({id,status,body}) => window.brAndroidReply(id,status,body), {id,status,body});
      if (offline) return answer(0);
      const isScore = method === 'POST' && (/\/(?:doc|tx)\?.*&score=1(?:&|$)/.test(route) || (route.endsWith('/cmd') && /^op=score&/.test(data.toString())));
      const phase = isScore && dropScore;
      if (method === 'POST' && route.endsWith('/cmd') && /^op=wrong&/.test(data.toString())) lastWrong = {route,data,type};
      if (phase === 'before') {
        faults.push({route,data,type}); dropScore = ''; offline = true; signalFault();
        return answer(0);
      }
      const response = await ctx.request.fetch(base+route,{
        method, ...(method === 'POST' ? {data} : {}),
        headers:{'X-BrainRing':'1','Content-Type':type}
      });
      if (phase === 'after') {
        assert(response.ok());
        faults.push({route,data,type}); dropScore = ''; offline = true; signalFault();
        return answer(0);
      }
      return answer(response.status(),(await response.body()).toString('base64'));
    });
    await op.addInitScript(() => {
      window.BRArenaLocal = {
        requestBytes(id,method,route,token,type,encoded){void window.simBridge(id,method,route,type,encoded);},
        showPublic(){},
      };
    });
    const adapter = path.resolve(fw,'../../android/assets/operator-android-local.js');
    await op.route(base+'/arena/android-local.js',route=>route.fulfill({path:adapter,contentType:'text/javascript'}));
    await op.route(base+'/arena/og',async route=>{
      const html=fs.readFileSync(fw+'/web/original/index.html','utf8');
      const body=html.replace('<script src="/arena/og/app.js">','<script src="/arena/android-local.js"></script><script src="/arena/og/app.js">');
      await route.fulfill({contentType:'text/html',body});
    });
    await hall.route(base+'/arena/og/api/public',route=>offline?route.abort():route.continue());

    const game={
      title:'Відновлення матчу',cards:[],teams:[{name:'Перша',color:'#e4d04f'},{name:'Друга',color:'#05a4ce'}],
      cats:[{name:'Тест',qs:[{pts:200,q:'Перше питання',a:'Перша відповідь'},{pts:150,q:'Друге питання',a:'Друга відповідь'}]}],
    };
    await op.goto(base+'/arena/og');
    const folder=await op.locator('#hfolder').getAttribute('webkitdirectory');
    assert.equal(folder,null,'native WebView uses file picker');
    await op.locator('#hjson').setInputFiles({name:'game.json',mimeType:'application/json',buffer:Buffer.from(JSON.stringify(game))});
    await op.locator('[data-h=play]').click();
    await op.locator('[data-w=next]').click();
    await op.locator('.wbtns').waitFor();
    await post('/sim/press',{team:1});
    await op.locator('.wbtn.ok').waitFor();
    await op.locator('[data-w=next]').click();
    await hall.goto(base+'/arena/og/hall');
    await op.locator('.wstat.ok').waitFor();
    await op.locator('[data-w=next]').click();
    await op.locator('[data-w=start]').click();
    await hall.locator('#L-title.on').waitFor();
    await op.locator('[data-a=screen][data-s=board]').click();
    await hall.locator('#L-board.on').waitFor();
    await op.locator('[data-a=toggleScores]').click();

    async function answer(q, team, early, wrongTeam) {
      await op.locator('.mcell').nth(q).click();
      await hall.locator('#L-question.on').waitFor();
      if (early) {
        await post('/sim/press',{team:early});
        await hall.locator('#strip-q .tag').waitFor();
      }
      await op.locator('[data-a=arm]').click();
      await hall.getByText('Тисніть кнопки!').waitFor();
      if (wrongTeam) {
        await post('/sim/press',{team:wrongTeam});
        await post('/sim/press',{team});
        await hall.locator('.hall-answering-name').getByText(game.teams[wrongTeam-1].name,{exact:true}).waitFor();
        await op.locator('[data-a=wrong]').click();
        await hall.locator('.hall-answering-name').getByText(game.teams[team-1].name,{exact:true}).waitFor();
        assert(lastWrong, 'wrong-answer command was bound to the then-current generation');
        await ctx.request.post(base+lastWrong.route,{data:lastWrong.data,headers:{'X-BrainRing':'1','Content-Type':lastWrong.type}});
        assert.equal((await state()).team,team,'wrong-answer replay cannot judge the new team');
      } else {
        await post('/sim/press',{team});
        await hall.locator('.hall-answering-name').waitFor();
      }
      await op.locator('[data-a=reveal]').click();
      await hall.locator('#answer.on').waitFor();
    }
    await answer(0,2,1);
    // The transport drops its response after the lamp accepted the score.
    // During the outage, Chromium can still display the old answer.
    watch('after');
    await op.locator('[data-a=score]').click();
    await within(fault, 'expected score request');
    await op.bringToFront();
    const after = await state();
    assert.equal(after.teams[1].score,200);
    if (process.env.BR_EXPECT_SPLIT) {
      assert.equal(after.doc.screen,'question');
      offline = false;
      await op.locator('[data-a=score]').click();
      await hall.locator('#L-board.on').waitFor();
      assert.equal((await state()).teams[1].score,400);
      console.log('REPRODUCED 536: lost acknowledgement leaves the question open; repeating the real operator action gives 400 instead of 200');
      return;
    }
    assert.equal(after.doc.screen,'board','the lamp must retain the score and corresponding board transition together');
    assert.equal(after.doc.hist['0']['2'],200);
    const click = op.locator('[data-a=score]');
    if (await click.count()) await click.click();
    offline = false;
    await hall.locator('#L-board.on').waitFor();
    await op.locator('[data-a=score]').waitFor({state:'detached'});
    await hall.locator('#strip-b .team').nth(1).getByText('200',{exact:true}).waitFor();
    const sent = faults[0];
    await ctx.request.post(base+sent.route,{data:sent.data,headers:{'X-BrainRing':'1','Content-Type':sent.type}});
    assert.equal((await state()).teams[1].score,200,'same score request cannot apply twice');

    await answer(1,1,0,2);
    // The link can also fail before the request reached the lamp. Nothing is
    // applied during the outage. R5: the console repeats the SAME operation id
    // when the link returns (or the operator presses again after it gave up);
    // either way the award is applied exactly once.
    watch('before');
    await op.locator('[data-a=score]').click();
    await within(fault, 'expected score request');
    assert.equal((await state()).teams[0].score,0);
    assert.equal((await state()).doc.screen,'question');
    await op.locator('#lamptxt').getByText('Немає зв’язку з лампою',{exact:true}).waitFor();
    offline = false;
    await op.waitForFunction(() => document.querySelector('#dot')?.classList.contains('on'));
    const again = op.locator('[data-a=score]');
    if (await again.count()) await again.click().catch(() => {});
    await hall.locator('#L-board.on').waitFor();
    const final = await state();
    assert.deepEqual(final.teams.map(t=>t.score),[150,200]);
    assert.equal(final.doc.hist['1']['1'],150);
    await op.reload();
    await op.locator('.mcell.used').first().waitFor();
    await op.locator('[data-a=finale]').click();
    await hall.locator('#L-finale.on').waitFor();
    await op.locator('[data-a=finaleRun]').click();
    await hall.locator('#winner.on').waitFor({timeout:20000});
    assert.match(await hall.locator('#winner').textContent(),/Друга/);
    assert.deepEqual(errors,[]);
    console.log('PASS Android JS bridge and separate hall on C++ simulator: post-commit lost response, replay, pre-send outage, guarded queued verdict, one score per question, reload and final winner');
  } finally {
    if (browser) await browser.close();
    sim.kill();
    fs.rmSync(temp,{recursive:true,force:true});
  }
})().catch(error=>{console.error(error);process.exitCode=1;});
