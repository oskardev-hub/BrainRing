// Run after export-operator-assets.py: node test/modern-operator.e2e.cjs <lamp-sim> <assets-dir>
// Exercises the packaged Chromium pages + JS shim against the real lamp sim.
// Android WebView, actual Wi-Fi/BLE and the Java socket are not emulated.
const { chromium } = require('playwright');
const { readFileSync } = require('node:fs');
const { spawn } = require('node:child_process');
const { join } = require('node:path');
const assert = require('node:assert/strict');
const [sim, assets] = process.argv.slice(2);
const port = process.env.BR_TEST_PORT || '19742';
const base = 'http://127.0.0.1:' + port;
const origin = 'https://arena-192-168-1-42.invalid';
(async () => {
  const process = spawn(sim, [port, join(assets, 'operator')]);
  let browser;
  try {
    const code = await new Promise((resolve, reject) => {
      let log='';
      const timeout=setTimeout(() => reject(new Error('Lamp simulator did not start: '+log)), 5000);
      process.once('error', e=>{clearTimeout(timeout);reject(e);});
      process.stdout.on('data', d=>{log+=d;const m=log.match(/pairing code (\d{4})/);if(m){clearTimeout(timeout);resolve(m[1]);}});
    });
    await fetch(base+'/sim/setup',{method:'POST',headers:{'Content-Type':'application/x-www-form-urlencoded'},body:'teams=3&n1=Леви&n2=Сокіл&n3=Ковчег&auto=0'});
    browser=await chromium.launch({ executablePath:global.process.env.CHROMIUM || undefined, args:['--no-sandbox'] });
    const context=await browser.newContext(), calls=[];
    await context.route(origin+'/**',route=>{
      const path=new URL(route.request().url()).pathname;
      const name={'/arena':'console.html','/arena/public':'public.html','/arena/android-local.js':'android-local.js'}[path];
      return name?route.fulfill({contentType:name.endsWith('.js')?'text/javascript':'text/html',
        headers:{'Content-Security-Policy':"default-src 'none'; script-src 'self' 'unsafe-inline'; style-src 'unsafe-inline'; img-src blob:; media-src blob:; connect-src 'none'; form-action 'none'"},
        body:readFileSync(join(assets,'operator',name),'utf8')}):route.fulfill({status:404});
    });
    await context.exposeBinding('brHarnessCall',async ({page},id,method,path,token,body)=>{
      calls.push({path,method,token,body});
      const r=await fetch(base+path,{method,body:method==='POST'?body:undefined,headers:{
        'X-BrainRing':'1','X-BR-Token':token,'Content-Type':'application/x-www-form-urlencoded'}});
      await page.evaluate(args=>window.brAndroidReply(...args),[id,r.status,Buffer.from(await r.arrayBuffer()).toString('base64')]);
    });
    await context.addInitScript(()=>{
      window.BRArenaLocal={request:(...args)=>{void window.brHarnessCall(...args);},showPublic:()=>{window.brStageRequested=true;}};
    });
    const page=await context.newPage();
    await page.goto(origin+'/arena');
    await page.locator('#pairVeil.show').waitFor();
    for(const [i,d] of [...code].entries())await page.locator('#code input').nth(i).fill(d);
    await page.waitForFunction(()=>!document.querySelector('#pairVeil').classList.contains('show'));
    await page.getByText('Леви',{exact:true}).first().waitFor();
    assert.ok(calls.some(c=>c.method==='POST'&&c.path==='/arena/api/v2/pair'&&c.body.includes('code='+code)));
    assert.ok(calls.some(c=>c.method==='GET'&&c.path==='/arena/api/v2/state'&&c.token));
    await page.locator('#screen').click();
    assert.ok(await page.evaluate(()=>window.brStageRequested));
    const audience=await context.newPage();await audience.goto(origin+'/arena/public?stage=1');
    await audience.waitForFunction(()=>!document.body.textContent.includes('Зв’язок перервано')||document.querySelector('#headline').textContent.length>0);
    await audience.waitForTimeout(350);
    assert.ok(calls.some(c=>c.method==='GET'&&c.path==='/arena/api/v2/public'&&!c.token));
    console.log('PASS packaged Android pairing, authenticated state, Android stage and unauthenticated audience polling');
  }finally{ if(browser)await browser.close();process.kill(); }
})().catch(error=>{console.error(error);process.exitCode=1;});
