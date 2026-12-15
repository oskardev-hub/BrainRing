'use strict';
const assert=require('node:assert/strict'),fs=require('node:fs'),os=require('node:os'),path=require('node:path');
const {spawn}=require('node:child_process'),{once}=require('node:events'),{chromium}=require('playwright');
(async()=>{
 const [bin,fw]=process.argv.slice(2).map(p=>path.resolve(p)),dir=fs.mkdtempSync(path.join(os.tmpdir(),'br-legacy-'));
 const base='http://127.0.0.1:18997',sim=spawn(bin,['18997',fw+'/web/operator',fw+'/web/arena',dir,fw+'/web/original']);
 let browser;
 try{
  const [first]=await once(sim.stdout,'data'),code=/code (\d+)/.exec(String(first))[1];
  browser=await chromium.launch();
  const ctx=await browser.newContext({viewport:{width:1366,height:768}}),op=await ctx.newPage();
  op.setDefaultTimeout(10000);const errors=[];op.on('pageerror',e=>errors.push(e.message));
  await op.goto(base+'/arena/og');await op.getByRole('button',{name:'Запросити доступ'}).waitFor();
  assert((await ctx.request.post(base+'/arena/api/v2/pair',{form:{code},headers:{'X-BrainRing':'1'}})).ok());
  await op.locator('#retry').click();
  const game={title:'Bible Arena Generation 12-18',cards:[],teams:Array.from({length:4},(_,i)=>({name:'Команда '+(i+1),color:['#e4d04f','#05a4ce','#d95968','#52b788'][i]})),cats:Array.from({length:10},(_,i)=>({name:'Категорія '+(i+1),qs:Array.from({length:4},(_,q)=>({pts:(q+1)*100,q:'Питання '+(i*4+q+1),a:'Відповідь '+(i*4+q+1)}))}))};
  const folder=path.join(dir,'pack');fs.mkdirSync(folder);fs.writeFileSync(path.join(folder,'game.json'),JSON.stringify(game));
  await op.locator('#hfolder').setInputFiles(folder);await op.locator('.gcard').waitFor();
  let rejected=0,confirmed=0,dialogCount=0,legacy=true;
  await op.route('**/arena/og/api/cmd',async route=>{
   const body=new URLSearchParams(route.request().postData()||'');
   if(legacy&&body.get('op')==='enter'){
    if(body.get('replaceLegacy')==='1'){legacy=false;confirmed++;return route.continue();}
    rejected++;
    const state=(await(await ctx.request.get(base+'/arena/og/api/state')).json()).state;
    return route.fulfill({status:409,contentType:'application/json',body:JSON.stringify({res:'busy',why:3,state})});
   }
   return route.continue();
  });
  op.on('dialog',d=>{dialogCount++;assert.match(d.message(),/старий турнір/);d.accept();});
  await op.locator('[data-h=play]').click();
  await op.locator('[data-w=next]').click();
  await op.getByText('Збережено старий турнір.',{exact:false}).waitFor();
  assert.equal(confirmed,0,'button test must never retire legacy mode');
  await op.locator('[data-w=next]').click();
  await op.locator('.wsteps li').nth(1).getByText('пропущено',{exact:false}).waitFor();
  const hall=await ctx.newPage();await hall.goto(base+'/arena/og/hall');
  await op.locator('[data-w=next]').click();
  assert.match(await op.locator('.wsum').innerText(),/40/);
  await op.locator('[data-w=start]').click();
  await op.locator('.mcell').first().waitFor();await hall.locator('#L-title.on').waitFor();
  assert.equal(confirmed,1);assert.equal(dialogCount,1);assert.equal(rejected,2);
  assert.equal((await(await ctx.request.get(base+'/arena/og/api/state')).json()).state.active,true);
  await op.locator('[data-a=screen][data-s=board]').click();await hall.locator('#L-board.on').waitFor();
  await op.locator('.mcell').first().click();await hall.locator('#L-question.on').waitFor();
  assert.equal(await hall.locator('#answer').textContent(),'');
  await op.locator('[data-a=arm]').click();await hall.getByText('Тисніть кнопки!').waitFor();
  await ctx.request.post(base+'/sim/press',{form:{team:2},headers:{'X-BrainRing':'1'}});
  await hall.locator('.hall-answering-name').getByText('Команда 2',{exact:true}).waitFor();
  assert.deepEqual(errors,[]);
  console.log('PASS legacy-conflict wizard: 4 teams, 10 categories, 40 questions, no destructive test step, confirmed retirement, live question and hall');
 }finally{if(browser)await browser.close();sim.kill();fs.rmSync(dir,{recursive:true,force:true});}
})().catch(e=>{console.error(e);process.exitCode=1;});
