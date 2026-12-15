'use strict';
// Real DOM + lamp state: pending setup rows, rejected/lost ACKs, two operators,
// strict numeric rules, live timer editing and the supported projector path.
const assert = require('node:assert/strict');
const {spawn} = require('node:child_process');
const {chromium} = require('playwright');
const [sim, webDir] = process.argv.slice(2);
const base = 'http://127.0.0.1:' + Number(process.env.BR_SIM_PORT || 18232);
const port = new URL(base).port;

(async()=>{
  const model = spawn(sim, [port, webDir], {stdio:['ignore','pipe','inherit']});
  let browser;
  try {
    const code = await new Promise((resolve,reject)=>{
      const timer = setTimeout(()=>reject(Error('Simulator did not start')),15000);
      model.once('error',reject);
      model.stdout.on('data',data=>{const match=/pairing code (\d{4})/.exec(String(data));if(match){clearTimeout(timer);resolve(match[1]);}});
    });
    browser = await chromium.launch({executablePath:process.env.BR_CHROMIUM});
    const errors=[];
    async function pair(insecure=false){
      const context=await browser.newContext();
      if(insecure)await context.addInitScript(()=>Object.defineProperty(window,'isSecureContext',{get:()=>false}));
      const page=await context.newPage();page.on('pageerror',e=>{errors.push(e.message);console.error('PAGE ERROR',e.message);});
      await page.goto(base+'/arena?all');
      for(const [i,digit] of [...code].entries())await page.locator('#code input').nth(i).fill(digit);
      await page.waitForFunction(()=>state&&!document.querySelector('#pairVeil').classList.contains('show'));
      return page;
    }
    const first=await pair(),second=await pair();
    const requestOps=[];
    first.on('request',r=>{if(r.url().endsWith('/arena/api/v2/cmd'))requestOps.push(new URLSearchParams(r.postData()).get('op'));});
    const row=(page,key)=>page.locator('[data-setup="'+key+'"]');
    const team=(page,i)=>row(page,'team:'+i);
    const name=(page,i)=>team(page,i).locator('input').first();
    const save=(page,key)=>row(page,key).getByRole('button',{name:key==='rules'?'Зберегти правила':'Зберегти',exact:true});
    async function command(page,op,click){
      const reply=page.waitForResponse(r=>r.url().endsWith('/arena/api/v2/cmd')&&new URLSearchParams(r.request().postData()).get('op')===op);
      reply.catch(()=>{});
      await click();const result=await (await reply).json();
      assert.equal(result.res,'accepted');await page.waitForFunction(()=>!busy);return result.state;
    }
    await first.locator('#arenaBtn').click();
    await command(first,'a_enter',()=>first.locator('#askYes').click());
    await second.waitForFunction(()=>state.arena?.stage==='setup');
    await name(first,0).fill('Перший чернетка');
    await name(first,1).fill('Другий чернетка');
    assert.equal(await first.locator('#actions [data-op="a_start"]').count(),0);
    const before=requestOps.length;
    await first.evaluate(()=>act('a_start'));
    assert.equal(requestOps.length,before);
    await command(first,'a_team',()=>save(first,'team:0').click());
    await first.waitForFunction(()=>state.teams[0].name==='Перший чернетка');
    assert.equal(await name(first,1).inputValue(),'Другий чернетка');
    assert.equal(await first.evaluate(()=>setupDirty),true);
    assert.equal(await save(first,'team:1').isEnabled(),true);
    console.log('PASS separate pending rows survive a successful save; Start cannot use old values');

    // Definitive rejection and a broken connection must both preserve the draft.
    let rejectOnce=true;
    await first.route('**/arena/api/v2/cmd',async route=>{
      if(rejectOnce){rejectOnce=false;await route.fulfill({status:200,contentType:'application/json',body:JSON.stringify({res:'invalid'})});}
      else await route.continue();
    });
    await save(first,'team:1').click();await first.waitForFunction(()=>!busy);
    assert.equal(await name(first,1).inputValue(),'Другий чернетка');
    assert.equal(await first.evaluate(()=>setupDirty),true);
    await first.unroute('**/arena/api/v2/cmd');
    await first.route('**/arena/api/v2/cmd',route=>route.abort('connectionfailed'));
    await save(first,'team:1').click();await first.waitForFunction(()=>!busy);
    assert.equal(await name(first,1).inputValue(),'Другий чернетка');
    await first.unroute('**/arena/api/v2/cmd');
    console.log('PASS rejected and disconnected saves preserve pending input');

    await second.waitForFunction(()=>state.teams[0].name==='Перший чернетка');
    await name(second,1).fill('Інший оператор');
    await command(second,'a_team',()=>save(second,'team:1').click());
    await first.waitForFunction(()=>state.teams[1].name==='Інший оператор');
    assert.equal(await name(first,1).inputValue(),'Другий чернетка');
    assert.equal(await save(first,'team:1').isEnabled(),false);
    await name(second,2).fill('Оновлено поруч');
    await command(second,'a_team',()=>save(second,'team:2').click());
    await first.waitForFunction(()=>document.querySelector('[data-setup="team:2"] input').value==='Оновлено поруч');
    assert.equal(await name(first,1).inputValue(),'Другий чернетка');
    await team(first,1).getByRole('button',{name:'Перечитати',exact:true}).click();
    await first.locator('#askNo').click();
    assert.equal(await name(first,1).inputValue(),'Другий чернетка');
    await team(first,1).getByRole('button',{name:'Перечитати',exact:true}).click();
    await first.locator('#askYes').click();
    assert.equal(await name(first,1).inputValue(),'Інший оператор');
    console.log('PASS two operators: conflicting draft is retained; untouched rows refresh; discard is explicit');

    await first.locator('#apanel details:not([open]) summary').evaluateAll(list=>list.forEach(x=>x.click()));
    const category=row(first,'cat:0'),price=category.locator('input[type=number]').first();
    const initialPrice=await price.inputValue();
    const invalidStart=requestOps.length;
    for(const bad of ['', '-10','12.5','2001']){
      await price.fill(bad);await save(first,'cat:0').click();
      assert.equal(await price.inputValue(),bad);
      assert.equal(requestOps.length,invalidStart);
    }
    await price.fill(initialPrice);
    const rule=key=>first.locator('[data-rule="'+key+'"]');
    const round=await rule('perRound').inputValue();
    await rule('perRound').fill('3.5');await save(first,'rules').click();
    assert.equal(requestOps.length,invalidStart);await rule('perRound').fill(round);
    const step=await rule('stakeStep').inputValue();
    await rule('stakeStep').fill('20');await save(first,'rules').click();
    assert.equal(requestOps.length,invalidStart);await rule('stakeStep').fill(step);
    console.log('PASS blank, negative, fractional and unsupported settings are not silently rounded or sent');

    // The lamp committed but the ACK is lost. A later authenticated readback
    // clears only that row, leaving another unsent draft intact.
    await name(first,0).fill('Запис без ACK');await name(first,1).fill('Залишити чернетку');
    let lost=false;
    await first.route('**/arena/api/v2/cmd',async route=>{
      await route.fetch();lost=true;await route.abort('connectionfailed');
    });
    await save(first,'team:0').click();
    await first.waitForFunction(()=>!busy&&state.teams[0].name==='Запис без ACK');
    assert.equal(lost,true);await first.unroute('**/arena/api/v2/cmd');
    assert.equal(await name(first,1).inputValue(),'Залишити чернетку');
    assert.equal(await save(first,'team:0').count(),0,'saved row hides its Save button');
    await command(first,'a_team',()=>save(first,'team:1').click());
    await first.waitForFunction(()=>!setupDirty);
    console.log('PASS lost ACK is reconciled with real readback without clearing another draft');

    await command(first,'a_start',()=>first.locator('#actions [data-op="a_start"]').click());
    await first.getByRole('button',{name:'Таймери',exact:true}).click();
    const dialog=first.locator('#stageVeil');
    await dialog.locator('[data-rule="pressSeconds"]').fill('4');
    await dialog.getByRole('button',{name:'Зберегти таймери',exact:true}).click();
    assert.equal(await dialog.isVisible(),true);
    await dialog.locator('[data-rule="pressSeconds"]').fill('17');
    const timing=await command(first,'a_rules',()=>dialog.getByRole('button',{name:'Зберегти таймери',exact:true}).click());
    assert.equal(timing.arena.rules.pressSeconds,17);
    await command(first,'a_pick',()=>first.locator('.acell:not([disabled])').first().click());
    await first.getByRole('button',{name:'Таймери',exact:true}).click();
    await dialog.locator('[data-rule="pressSeconds"]').fill('19');
    await command(first,'a_rules',()=>dialog.getByRole('button',{name:'Зберегти таймери',exact:true}).click());
    await command(first,'open',()=>first.locator('#actions [data-op="open"]').click());
    assert.equal(await first.evaluate(()=>state.total),19000);
    await first.getByRole('button',{name:'Таймери',exact:true}).click();
    await dialog.locator('[data-rule="pressSeconds"]').fill('30');
    const running=await command(first,'a_rules',()=>dialog.getByRole('button',{name:'Зберегти таймери',exact:true}).click());
    assert.equal(running.total,19000);assert.equal(running.arena.rules.pressSeconds,30);
    console.log('PASS reachable in-game timers validate input and change future starts without restarting the active timer');

    await first.locator('#actions [data-op="a_close"]').click();
    await command(first,'a_close',()=>first.locator('#askYes').click());
    await command(first,'a_next',()=>first.locator('#actions [data-op="a_next"]').click());
    const closest=await first.evaluate(()=>state.arena.cats.filter(c=>c.kind!=='auction').findIndex(c=>c.kind==='closest'&&c.block===state.arena.block));
    assert.ok(closest>=0);
    await command(first,'a_pick',()=>first.locator('.agrid .arow').nth(closest).locator('.acell:not([disabled])').first().click());
    const entries=()=>first.locator('#apanel .alist').first().locator('.aline');
    const entry=i=>entries().nth(i).locator('input');
    const entrySave=i=>entries().nth(i).getByRole('button',{name:'Записати',exact:true});
    const writesBefore=requestOps.length;
    await entry(0).fill('1.5');await entrySave(0).click();
    assert.equal(requestOps.length,writesBefore);assert.equal(await entry(0).inputValue(),'1.5');
    await entry(0).fill('12');await entry(1).fill('14');await first.locator('#aAnswer').fill('13');
    await first.getByRole('button',{name:'Підсумувати',exact:true}).click();
    assert.equal(requestOps.length,writesBefore);
    await command(first,'a_wentry',()=>entrySave(0).click());
    assert.equal(await entry(1).inputValue(),'14');assert.equal(await first.locator('#aAnswer').inputValue(),'13');
    await command(first,'a_wentry',()=>entrySave(1).click());
    await first.locator('#aAnswer').fill('13.5');await first.getByRole('button',{name:'Підсумувати',exact:true}).click();
    assert.equal(await first.evaluate(()=>state.arena.stage),'written');
    await first.locator('#aAnswer').fill('13');
    const judged=await command(first,'a_wjudge',()=>first.getByRole('button',{name:'Підсумувати',exact:true}).click());
    assert.equal(judged.arena.stage,'done');assert.equal(judged.teams[0].score,judged.teams[1].score);assert.ok(judged.teams[0].score>0);
    console.log('PASS written answers preserve other drafts, reject fractions and block a verdict until all pending entries are recorded');

    const direct=await pair(true);
    assert.equal(await direct.locator('a[href="https://brainring.local/arena"]').count(),0);
    await direct.locator('#screen').click();
    await direct.locator('#stageVeil.show').waitFor();
    assert.match(await direct.locator('#stageBody').innerText(),/Bible Arena Local[\s\S]*localhost:8742/);
    assert.doesNotMatch(await direct.locator('#stageBody').innerText(),/https:\/\/brainring/);
    assert.deepEqual(errors,[]);
    console.log('PASS HTTP projector fallback uses the shipped localhost helper, with no nonexistent HTTPS endpoint');
  }finally{if(browser)await browser.close();model.kill();}
})().catch(error=>{console.error(error);process.exitCode=1;});
