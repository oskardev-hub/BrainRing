// Host Chromium + real Tournament API model. Delays public requests without a lamp or router.
// Playwright must be installed. Usage: node network_e2e.cjs <lamp-sim> <web-directory>
'use strict';
const assert=require('node:assert/strict');
const { spawn }=require('node:child_process');
const { chromium }=require('playwright');
const [sim,web]=process.argv.slice(2);
const port=18161,base='http://127.0.0.1:'+port;
const model=spawn(sim,[String(port),web]);
process.on('exit',()=>model.kill());
(async()=>{
 await new Promise((resolve,reject)=>{
  const timer=setTimeout(()=>reject(Error('sim did not start')),5000);
  model.stdout.on('data',d=>{if(String(d).includes('pairing code')){clearTimeout(timer);resolve();}});
  model.once('error',reject);
 });
 const direct=await fetch(base+'/arena/api/v2/public');
 assert.equal(direct.status,200);assert.equal((await direct.json()).v,2);
 const browser=await chromium.launch(process.env.BR_CHROMIUM?{executablePath:process.env.BR_CHROMIUM}:{});
 try{
  const page=await browser.newPage();
  let mode='hang',concurrent=0,maxConcurrent=0;const mutations=[];
  page.on('request',r=>{if(r.method()!=='GET'||/api\/v2\/(pair|cmd)/.test(r.url()))mutations.push(r.url());});
  await page.route('**/arena/api/v2/public',async route=>{
   if(mode==='hang'){
    concurrent++;maxConcurrent=Math.max(maxConcurrent,concurrent);
    await new Promise(resolve=>setTimeout(resolve,3200));concurrent--;
    await route.abort().catch(()=>{});
   }else if(mode==='busy'){
    await route.fulfill({status:503,body:'{}'});
   }else await route.continue();
  });
  await page.goto(base+'/arena/public');
  await page.getByText(/Лампа не відповідає/).waitFor({state:'visible',timeout:5000});
  mode='ok';
  await page.waitForFunction(()=>document.querySelector('#veil').classList.contains('off'));
  assert.equal(maxConcurrent,1);
  mode='busy';
  await page.getByText(/Лампа зайнята/).waitFor({state:'visible',timeout:8000});
  mode='ok';
  await page.waitForFunction(()=>document.querySelector('#veil').classList.contains('off'));
  assert.deepEqual(mutations,[]);
  console.log('PASS HTTP public: no login, hung request timeout, single poll, stale hide, HTTP 503 and recovery');
 }finally{await browser.close();}
})().catch(e=>{console.error(e);process.exitCode=1;}).finally(()=>model.kill());
