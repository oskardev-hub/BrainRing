'use strict';
const assert=require('node:assert/strict'),{spawn}=require('node:child_process'),{chromium}=require('playwright');
const [sim,pages]=process.argv.slice(2),port=String(process.env.BR_SIM_PORT||18210),base='http://127.0.0.1:'+port;
(async()=>{
 const model=spawn(sim,[port,pages],{stdio:['ignore','pipe','inherit']});let browser;
 try{
  const code=await new Promise((resolve,reject)=>{let log='';const timeout=setTimeout(()=>reject(Error('Simulator did not start')),10000);model.once('error',reject);model.stdout.on('data',data=>{log+=data;const m=/pairing code (\d{4})/.exec(log);if(m){clearTimeout(timeout);resolve(m[1]);}});});
  browser=await chromium.launch({executablePath:process.env.BR_CHROMIUM});const page=await browser.newPage(),commands=[];
  page.on('request',r=>{if(r.url().endsWith('/arena/api/v2/cmd'))commands.push(new URLSearchParams(r.postData()).get('op'));});
  await page.goto(base+'/arena?all');for(const [i,d] of [...code].entries())await page.locator('#code input').nth(i).fill(d);
  await page.waitForFunction(()=>state?.available);
  await page.evaluate(()=>{void stageDialog('Projector',el('p','Choose a screen'),[['Done',1,'go']]);});
  await page.keyboard.press('Space');await page.waitForFunction(()=>!document.getElementById('stageVeil').classList.contains('show'));
  assert.deepEqual(commands,[]);assert.equal(await page.evaluate(()=>state.phase),'reading');
  await page.locator('#arenaBtn').click();await page.locator('#askYes').click();await page.waitForFunction(()=>state.arena?.stage==='setup');
  assert.deepEqual(commands,['a_enter']);
  await page.locator('#apanel details summary').first().click();await page.locator('#apanel select').first().focus();await page.keyboard.press('Space');await page.keyboard.press('Escape');
  assert.equal(await page.evaluate(()=>state.arena.stage),'setup');assert.deepEqual(commands,['a_enter']);
  await page.evaluate(()=>{void stageDialog('Projector',el('p','Choose a screen'),[['Done',1,'go']]);});
  await page.keyboard.press('Enter');await page.waitForFunction(()=>!document.getElementById('stageVeil').classList.contains('show'));
  assert.equal(await page.evaluate(()=>state.arena.stage),'setup');assert.deepEqual(commands,['a_enter']);
  const start=page.locator('#actions [data-op="a_start"]');await start.focus();await page.keyboard.press('Enter');await page.waitForFunction(()=>state.arena?.stage==='board');
  assert.deepEqual(commands,['a_enter','a_start'],'focused action button is executed once by its native click');
  console.log('PASS actual browser keyboard: stage modal and category select cannot dispatch game actions; focused Start executes exactly once');
 }finally{if(browser)await browser.close();model.kill();}
})().catch(error=>{console.error(error);process.exitCode=1;});
