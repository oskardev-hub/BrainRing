// Smoke test for keyboard operation after button check and stored classic scores.
const {chromium}=require('playwright');
const {spawn}=require('node:child_process');
const assert=require('node:assert/strict');
const port=Number(process.env.BR_SIM_PORT || 21995), base='http://127.0.0.1:'+port;
const [sim, webDir] = process.argv.slice(2);
const model=spawn(sim,[String(port),webDir]);
process.on('exit',()=>model.kill());
async function post(path,body=''){
 const r=await fetch(base+path,{method:'POST',headers:{'Content-Type':'application/x-www-form-urlencoded','X-BrainRing':'1'},body});
 assert.equal(r.status,200);
 return r.json();
}
async function get(path){const r=await fetch(base+path);assert.equal(r.status,200);return r.json();}
(async()=>{
 const code=await new Promise((resolve,reject)=>{
  const t=setTimeout(()=>reject(Error('model start timeout')),45000);
  model.stdout.on('data',d=>{const v=/pairing code (\d+)/.exec(String(d));if(v){clearTimeout(t);resolve(v[1]);}});
 });
 // Wait times over 120 s are invalid in the controller settings codec.
 await post('/sim/setup','teams=4&answer=120&wait=120&auto=0');
 const browser=await chromium.launch({executablePath:process.env.BR_CHROMIUM});
 try{
  const ctx=await browser.newContext({reducedMotion:'reduce',viewport:{width:1280,height:720}});
  const p=await ctx.newPage(), hall=await ctx.newPage();
  p.setDefaultTimeout(60000);hall.setDefaultTimeout(60000);
  async function pair(){
   await p.waitForSelector('#pairVeil.show');
   for(const [i,digit] of [...code].entries())await p.locator('#code input').nth(i).fill(digit);
   await p.waitForFunction(()=>document.querySelector('#pairVeil:not(.show)')&&typeof state!=='undefined'&&state?.v===2);
  }
  await p.goto(base+'/arena?all');await pair();await hall.goto(base+'/arena/public/');
  await hall.waitForSelector('#veil.off');
  await p.getByRole('button',{name:/Перевірка кнопок/}).evaluate(e=>e.click());
  await p.waitForFunction(()=>document.querySelector('#phaseTitle').textContent==='Перевірка кнопок');
  const checked=await get('/sim/board');
  assert.deepEqual(checked.scores,[0,0,0,0]);
  assert.equal((await post('/sim/press','team=1')).result,'check');
  assert.deepEqual((await get('/sim/board')).scores,[0,0,0,0]);
  await p.bringToFront();
  await p.keyboard.press('Space');
  await p.waitForFunction(()=>state.phase==='reading'&&!state.check&&!busy, null, {polling:100});
  await p.keyboard.press('Space');
  await p.waitForFunction(()=>state.phase==='open');
  assert.equal((await post('/sim/press','team=1')).result,1);
  await p.waitForFunction(()=>state.phase==='answering');
  const verdict=p.waitForResponse(r=>r.url().endsWith('/arena/api/v2/cmd'));
  await p.keyboard.press('Enter');
  assert.equal((await (await verdict).json()).res,'accepted');
  await p.waitForFunction(()=>state.phase==='result',null,{polling:100});
  const scored=await get('/sim/board');assert.equal(scored.scores[0],1);
  await p.getByRole('button',{name:'Рахунок',exact:true}).evaluate(e=>e.click());
  await hall.waitForFunction(()=>!document.querySelector('#scoresView').classList.contains('off'));
  await p.getByRole('button',{name:'Заставка',exact:true}).evaluate(e=>e.click());
  await hall.waitForFunction(()=>!document.querySelector('#splashView').classList.contains('off'));
  await p.getByRole('button',{name:'Гра',exact:true}).evaluate(e=>e.click());
  await hall.waitForFunction(()=>document.querySelector('#splashView').classList.contains('off'));
  console.log('PASS classic browser: button check, question, first press, verdict, score and all audience views');
  await post('/sim/reboot');
  await pair();
  const restored=await get('/sim/board');
  assert.deepEqual(restored.scores,scored.scores);
  assert.deepEqual(await p.evaluate(()=>[state.rules.wait,state.rules.answer,state.rules.auto]),[120,120,false]);
  await hall.waitForSelector('#veil.off');
  console.log('PASS simulated lamp reboot: a new console session sees the same stored score');
 } finally {await browser.close();}
})().finally(()=>model.kill()).catch(err=>{console.error(err);process.exitCode=1;});
