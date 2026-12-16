'use strict';
// Real browser pages against lamp-sim: persistence, ownership and display readiness.
const assert=require('node:assert/strict'),{spawn}=require('node:child_process'),{chromium}=require('playwright');
const [sim,pages]=process.argv.slice(2),port=String(process.env.BR_SIM_PORT||18209),base='http://127.0.0.1:'+port;
(async()=>{
 const model=spawn(sim,[port,pages],{stdio:['ignore','pipe','inherit']});let browser;
 try{
  const code=await new Promise((resolve,reject)=>{let log='';const deadline=setTimeout(()=>reject(Error('Simulator did not start: '+log)),10000);model.once('error',e=>{clearTimeout(deadline);reject(e);});model.stdout.on('data',d=>{log+=d;const match=/pairing code (\d{4})/.exec(log);if(match){clearTimeout(deadline);resolve(match[1]);}});});
  browser=await chromium.launch({executablePath:process.env.BR_CHROMIUM});const context=await browser.newContext(),first=await context.newPage(),errors=[];
  context.on('page',page=>page.on('pageerror',error=>errors.push(error.message)));first.on('pageerror',error=>errors.push(error.message));
  await first.goto(base+'/arena?all');for(const [i,d] of [...code].entries())await first.locator('#code input').nth(i).fill(d);
  await first.waitForFunction(()=>state?.available&&!media.loading);
  const audience=await context.newPage();await audience.goto(base+'/arena/public?stage=1');await audience.waitForFunction(()=>s?.live);
  await first.locator('#mediaFile').setInputFiles({name:'question.png',mimeType:'image/png',buffer:Buffer.from('iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAQAAAC1HAwCAAAAC0lEQVR42mP8/x8AAwMCAO+ip1sAAAAASUVORK5CYII=','base64')});
  await first.waitForFunction(()=>media.saved&&media.list.length===1);
  await first.locator('#thumbs button').click();await audience.locator('#mediabox img').waitFor({state:'visible'});
  await first.waitForFunction(()=>document.getElementById('mediaStatus').textContent.startsWith('На табло: question.png'));
  const second=await context.newPage();await second.goto(base+'/arena?all');await second.waitForFunction(()=>state?.available&&!media.loading&&media.list.length===1);
  await second.waitForFunction(()=>document.getElementById('mediaStatus').textContent.includes('інша вкладка'));
  assert.equal(await audience.locator('#mediabox img').count(),1,'a passive controller never hides current media');
  await second.locator('#thumbs button').click();await second.waitForFunction(()=>media.stage?.owner===media.owner&&media.stage.ready);
  await first.waitForFunction(()=>!media.owns);assert.ok(await first.locator('#mediaHide').isDisabled());
  await second.reload();await second.waitForFunction(()=>state?.available&&!media.loading&&media.list.length===1);
  await audience.waitForFunction(()=>!document.body.classList.contains('media'));
  assert.equal(await second.evaluate(()=>media.shown),null,'reload restores files without showing an old question');
  await second.locator('#thumbs button').click();await second.waitForFunction(()=>media.stage?.owner===media.owner&&media.stage.ready);
  await second.locator('#actions [data-op="skip"]').click();await second.locator('#askYes').click();
  await second.waitForFunction(()=>state.q===2);await audience.waitForFunction(()=>s.q===2&&!document.body.classList.contains('media'));
  await second.waitForFunction(()=>media.shown===null&&!media.owns);
  await second.locator('#thumbs button').click();await second.waitForFunction(()=>media.stage?.ready&&media.owns);
  await second.locator('#views [data-v="scores"]').click();await audience.waitForFunction(()=>s.screen==='scores'&&!document.body.classList.contains('media'));
  // A stale controller must never replace the list with its old snapshot.
  await second.locator('#mediaFile').setInputFiles({name:'next.png',mimeType:'image/png',buffer:Buffer.from('png')});
  await second.waitForFunction(()=>media.saved&&media.list.length===2);
  await first.evaluate(()=>document.querySelector('#fit [data-f="top"]').click());
  await first.waitForFunction(async()=> (await mediaStore('load')).fit==='top');
  assert.equal(await second.evaluate(async()=> (await mediaStore('load')).files.length),2);
  await first.evaluate(()=>{media.loading=true;document.querySelector('#fit [data-f="mid"]').click();media.loading=false;});
  assert.equal(await second.evaluate(async()=> (await mediaStore('load')).fit),'top');
  await second.locator('#mediaClear').click();await second.locator('#askYes').click();await second.waitForFunction(()=>media.saved&&media.list.length===0);
  await second.reload();await second.waitForFunction(()=>!media.loading);assert.equal(await second.locator('#thumbs button').count(),0);
  assert.deepEqual(errors,[]);console.log('PASS real browser media: persisted local files, ready display, passive tab isolation, explicit takeover, safe reload, question/screen reset and clear');
 }finally{if(browser)await browser.close();model.kill();}
})().catch(error=>{console.error(error);process.exitCode=1;});
