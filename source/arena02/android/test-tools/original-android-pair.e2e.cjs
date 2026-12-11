const assert = require('node:assert/strict');
const fs = require('node:fs');
const path = require('node:path');
const {chromium} = require('playwright-core');

const android = path.resolve(__dirname, '..');
const original = path.resolve(android, '../firmware/BrainRing/web/original');
const prefix = 'http://localhost:18753';
(async () => {
  const browser = await chromium.launch({executablePath:process.env.BR_CHROMIUM});
  try {
    const page = await browser.newPage();
    page.setDefaultTimeout(4500);
    const errors = [];
    page.on('pageerror', error => errors.push(error.message));
    let proof = '', approved = false, permitted = false, prompts = 0;
    await page.exposeBinding('testLamp', async ({page}, id, method, route, body) => {
      let reply = {res:'invalid'}, status = 400;
      if (method === 'POST' && route === '/arena/api/v2/pair') {
        const params = new URLSearchParams(body);
        switch (params.get('mode')) {
          case 'request':
            assert.match(params.get('proof'), /^[0-9a-f]{32}$/);
            proof = params.get('proof');
            status = 200; reply = {res:'waiting',code:4621};
            break;
          case 'claim':
            assert.equal(params.get('proof'),proof);
            status = 200;
            if (approved) {
              permitted = true;
              reply = {res:'ok',token:'a'.repeat(32)};
            } else reply = {res:'waiting',code:4621};
            break;
          case 'session':
            [status, reply] = permitted ? [200,{res:'ok',token:'a'.repeat(32)}] : [401,{res:'auth'}];
            break;
        }
      } else if (method === 'GET' && route === '/arena/og/api/state') {
        [status, reply] = permitted ? [200, {state:{active:false,teams:[],rev:0}}] : [401,{res:'auth'}];
      }
      const encoded = Buffer.from(JSON.stringify(reply)).toString('base64');
      await page.evaluate(({id,status,encoded})=>window.brAndroidReply(id,status,encoded),{id,status,encoded});
    });
    await page.exposeBinding('testApprovalPanel', () => { prompts++; approved = true; });
    await page.addInitScript(() => {
      window.BRArenaLocal = {
        request(id,method,route,token,body){ void window.testLamp(id,method,route,body); },
        requestBytes(id,method,route,token,type,encoded){ void window.testLamp(id,method,route,atob(encoded)); },
        showApproval(){ void window.testApprovalPanel(); },
      };
    });
    await page.route(prefix+'/**',async route=>{
      const name = new URL(route.request().url()).pathname.split('/').pop();
      if (name === 'og') {
        const raw = fs.readFileSync(path.join(original,'index.html'),'utf8');
        return route.fulfill({contentType:'text/html',body:raw.replace('<script src="/arena/og/app.js">','<script src="/arena/android-local.js"></script><script src="/arena/og/app.js">')});
      }
      if (name === 'android-local.js') return route.fulfill({path:path.join(android,'assets/operator-android-local.js')});
      if (name === 'app.css' || name === 'app.js') return route.fulfill({path:path.join(original,name)});
      return route.fulfill({status:404,body:''});
    });
    await page.goto(prefix+'/arena/og');
    await page.getByRole('button',{name:'Запросити доступ'}).click();
    await page.getByText('4621',{exact:true}).waitFor();
    assert.equal(permitted,false);
    await page.getByRole('button',{name:'Відкрити підтвердження'}).click();
    await page.getByRole('heading',{name:'Мої ігри'}).waitFor();
    assert.equal(prompts,1);
    assert.deepEqual(errors,[]);
    console.log('PASS native Original Show: empty cookie, proof request, comparison code, explicit approval and library');
  } finally { await browser.close(); }
})().catch(error=>{console.error(error);process.exitCode=1;});
