'use strict';
const assert = require('node:assert/strict');
const path = require('node:path');
const readline = require('node:readline');
const {randomBytes}=require('node:crypto');
const {chromium}=require('playwright');
const [lampBin, webRoot, helper, output]=process.argv.slice(2);
const { startSim, login, watch }=require(helper);
const fs=require('node:fs');
const baseline=process.env.BR_HOST_BASELINE==='1';
const report=[];
const metadata=()=>fs.writeFileSync(path.join(output,'web-evidence.json'),JSON.stringify({baseline,report},null,2));
const HOOKS = '/sim/', API='/arena/scenarios/api/v1/';
const QUESTION='Який мінерал описано?';
const HINT='З нього роблять деталі годинників.';
const FUTURE='Прихована третя підказка: сім за шкалою твердості.';
const NEXT='Що вимірює барометр?';
const ANSWER='Контрольна відповідь: кварц 73';
const NOTE='Лише судді: код підказки 29';
const TITLE='Єдина перевірочна гра';
const fixture={
  format:'brainring.arena',version:1,id:'single-check',title:TITLE,language:'uk',
  teams:[{name:'Сині',color:'#185fc3'},{name:'Світло'}],
  rules:{captureSeconds:60,answerSeconds:60,reveal:'onSelect'},
  blocks:[{id:'round',title:'Перевірка гри',kind:'sequence',questions:[
    {id:'checkpoint',type:'cascade',price:200,clues:[{text:QUESTION,price:200},{text:HINT,price:100},{text:FUTURE,price:50}],answer:ANSWER,notes:NOTE},
    {id:'next',type:'buzzer',price:100,text:NEXT,answer:'Наступна відповідь'}
  ]}]
};
let sim,browser,host,hall,session;const errors=[],boots=[];
const proof=randomBytes(16).toString('hex');
const button=(surface,name)=>surface.getByRole('button',{name,exact:typeof name==='string'});
const primary=()=>host.locator('#dock button.primary');
const resume=()=>button(host,'Продовжити гру');
const cue=async pattern=>{if(!baseline)await hall.locator('.question-cue .cue-message').filter({hasText:pattern}).waitFor();};
// 606 labels the existing score card rather than moving the question or
// showing the current speaker twice. The 605 comparison used a separate card.
async function respondingTeam() {
  await hall.locator('.floor',{hasText:'Сині'}).waitFor();
  if(baseline)return;
  const row=hall.locator('#screen .scores .team.on.floor');
  await row.locator('b',{hasText:/^Сині$/}).waitFor();
  await row.locator('small.role',{hasText:/^Відповідає$/i}).waitFor();
  assert.equal(await row.count(),1,'one answering score card');
  assert.equal(await hall.locator('#screen .floor').count(),1,'no second speaker banner');
  assert.equal(await hall.locator('#screen .scores .team.on').count(),1,'only the responding team is active');
  assert.equal(await row.locator('span').textContent(),'300','confirmed points on the actual answering card');
  assert.doesNotMatch(await hall.locator('#screen .question-cue').innerText(),/Відповідає|Сині/i,
    'no duplicate speaker in the clock slot');
}
const publicScene=async scene=>{
  if(!baseline)await host.getByText(new RegExp('Зал\\s*·\\s*'+scene,'iu')).first().waitFor();
};
const current=()=>host.evaluate(()=>BR.json('GET','state'));
const ready=(q,phase,boot=null)=>host.waitForFunction(([q,phase,boot])=>
  !App.busy && App.state?.arena?.q===q && App.state.arena.phase===phase &&
  (boot===null || App.state.boot!==boot),[q,phase,boot]);
const readPublic=async()=>{const r=await fetch(sim.base+API+'public');assert.equal(r.status,200);return r.json();};
const evidence=async(name)=>{
  const s=await current();
  const shown=await readPublic();
  if(!baseline){
    assert.equal(s.arena.publicView,shown.view,'host view must match public projection');
    assert.equal(s.arena.session,shown.session,'current public session');
    assert.equal(s.boot,shown.boot,'current lamp boot');
    assert.equal(s.rev,shown.rev,'same UI decision');
  }
  report.push({name,view:shown.view,boot:s.boot,rev:s.rev,session:s.arena.session,q:s.arena.q,phase:s.arena.phase,
    player:s.arena.player,clue:s.arena.clue,paused:s.arena.paused,technical:s.arena.technical,
    score:s.teams[0].score,remaining:s.arena.timer?.left,answer:s.arena.answerShown,
    publicAnswer:!!shown.question?.answer,publicNotes:!!shown.question?.notes});
  metadata();
  await Promise.all([host.screenshot({path:path.join(output,name+'-web.png')}),hall.screenshot({path:path.join(output,name+'-hall.png')})]);
};
const expectSame=async(phase,score,technical=false)=>{
  await ready(0,phase);
  const s=await current();
  assert.equal(s.arena.session,session);assert.equal(s.arena.q,0);
  assert.equal(s.arena.phase,phase);assert.equal(s.teams[0].score,score);
  assert.equal(s.arena.technical,technical);assert.equal(s.arena.paused,technical);
  assert.equal(s.arena.answerShown,false);
  return { boot:s.boot, session, q:0, phase, score, left:s.arena.timer.left, persisted:s.persist.ok };
};
async function expectSecretAbsent(){
  await hall.waitForFunction(({answer,note})=>{
    const visible=document.querySelector('#screen')?.innerText||'';
    return !visible.includes(answer)&&!visible.includes(note);
  },{answer:ANSWER,note:NOTE});
  const body=await hall.locator('#screen').textContent();
  const publicState=await readPublic();
  assert.equal(publicState.question?.answer,undefined);
  const exposed=JSON.stringify(publicState);
  assert.ok(!body.includes(ANSWER)&&!body.includes(NOTE)&&!body.includes(FUTURE),'answer leaked into hall DOM');
  assert.ok(!exposed.includes(ANSWER)&&!exposed.includes(NOTE)&&!exposed.includes(FUTURE),'answer leaked into public projection');
}
async function pair(mode) {
  const r=await fetch(sim.base+'/arena/api/v2/pair',{method:'POST',headers:{'X-BrainRing':'1','Content-Type':'application/x-www-form-urlencoded'},body:'mode='+mode+'&proof='+proof});
  return r.json();
}
async function enroll(){
  const waiting=await pair('request');
  assert.equal(waiting.res,'waiting');
  const pending=await sim.pending();
  const item=pending.pending.find(p=>String(p.code)===String(waiting.code)&&p.state==='waiting');
  assert.ok(item,'Android test-device approval request');
  assert.equal((await sim.access('approve','id='+item.id)).res,'ok');
}
async function verdictControls() {
  // A cascade adds a 3rd and 4th button. Check the actual text rectangles,
  // not merely the flex container or aria labels.
  for (const [width,height] of [[320,640],[360,740],[390,844]]) {
    await host.setViewportSize({width,height});
    await host.evaluate(()=>document.fonts.ready);
    const items=await host.locator('#dock button').evaluateAll(async buttons=>{
      await new Promise(done=>requestAnimationFrame(()=>requestAnimationFrame(()=>done())));
      return buttons.map(b=>{
        const box=b.getBoundingClientRect(),mid=document.elementFromPoint(box.x+box.width/2,box.y+box.height/2);
        const text=document.createRange();text.selectNodeContents(b);
        const clipped=Array.from(text.getClientRects()).some(r=>r.width>0&&r.height>0&&
          (r.x<box.x-1||r.right>box.right+1||r.y<box.y-1||r.bottom>box.bottom+1));
        return {text:b.innerText,width:Math.round(box.width),height:Math.round(box.height),
          hit:b.contains(mid),clipped,inside:box.y>=0&&box.bottom<=innerHeight+1&&box.x>=0&&box.right<=innerWidth+1};
      });
    });
    assert.equal(items.length,4);
    report.push({width,items});metadata();
    await host.screenshot({path:path.join(output,'01-controls-'+width+'.png')});
    if(!baseline)for(const item of items){
      assert.ok(item.width>=44&&item.height>=42&&item.hit&&item.inside&&!item.clipped,
        'unusable at '+width+'px: '+JSON.stringify(item));
    }
  }
}
async function begin(){
  sim=await startSim(lampBin,webRoot,'teams=2&n1=Сині&n2=Світло&auto=0&answer=60','browser');
  browser=await chromium.launch({executablePath:process.env.BR_CHROMIUM});
  host=await browser.newPage({viewport:{width:390,height:844},isMobile:true,hasTouch:true,reducedMotion:'reduce'});
  hall=await browser.newPage({viewport:{width:1280,height:720},reducedMotion:'reduce'});
  host.setDefaultTimeout(12000);hall.setDefaultTimeout(12000);
  watch(host,errors,'host');watch(hall,errors,'hall');
  await login(host,sim);
  await hall.goto(sim.base+'/arena/scenarios/public');
  if(await hall.locator('#placeSkip').isVisible())await hall.locator('#placeSkip').click();
  await host.locator('.game-card.add input[type=file]').setInputFiles({name:'single-checkpoint.json',mimeType:'application/json',buffer:Buffer.from(JSON.stringify(fixture))});
  const game=host.locator('.game-card',{hasText:TITLE});
  await button(game,'Грати').click();
  await ready(-1,'idle');
  session=(await current()).arena.session;
  await host.locator('#adjStep').fill('300');
  await button(host,'Додати бали: Сині').click();
  await host.waitForFunction(()=>!App.busy&&App.state.teams[0].score===300);
  await primary().click();await ready(0,'ready');
  await hall.getByText(QUESTION,{exact:false}).waitFor();
  await cue(/Слухаємо питання/i);
  await expectSecretAbsent();
  await button(host.locator('#dock'),'Наступна підказка').click();
  await host.waitForFunction(()=>!App.busy&&App.state.arena.clue===1);
  await hall.getByText(HINT,{exact:false}).waitFor();
  await host.locator('details.host-answer summary').click();
  await host.locator('details.host-answer .notes').filter({hasText:NOTE}).waitFor();
  await expectSecretAbsent();
  await host.locator('details.host-answer summary').click();
  await primary().click();await ready(0,'open');
  await cue(/Тисніть кнопки/i);
  await expectSecretAbsent();
  await evidence('00-open');
  const pressed=await (await sim.post(HOOKS+'press','team=1')).json();
  assert.equal(pressed.result,1);
  const s=await expectSame('answer',300);
  assert.ok(s.persisted);
  await respondingTeam();
  await expectSecretAbsent();await publicScene('питання');
  if(!baseline){
    const facts=host.locator('#dock .score-now');
    await facts.filter({hasText:/Сині.*300/}).waitFor();
    await facts.locator('.remaining').waitFor();
  }
  await verdictControls();
  await evidence('01-before-reveal');
  await enroll();
  return {...s, proof, port:Number(new URL(sim.base).port)};
}
async function reboot(phase,score,name){
  const pre=await expectSame(phase,score);
  assert.ok(pre.persisted);
  assert.ok((await sim.post(HOOKS+'reboot','')).ok);
  await ready(0,phase,pre.boot);
  await hall.locator('.pause',{hasText:'Технічна пауза'}).waitFor();
  await resume().first().waitFor();
  await publicScene('пауза');
  assert.ok(await resume().first().isEnabled());
  if(!baseline){
    assert.equal(await button(host,/^Продовжити( гру)?$/).count(),1);
    if(phase==='answer'){
      await host.locator('.technical-context').filter({hasText:'Сині'}).waitFor();
      await host.locator('.pause-score .answering').filter({hasText:/Сині.*300/}).waitFor();
      await button(host,'Скоригувати залишок').first().waitFor();
      assert.equal(await host.locator('.saved-time b').count(),1);
      const exposed=await host.locator('.pause-score .answering, .recovery-actions button').evaluateAll(nodes=>nodes.every(n=>{
        const r=n.getBoundingClientRect();return n.contains(document.elementFromPoint(r.x+r.width/2,r.y+r.height/2));
      }));
      assert.ok(exposed,'technical pause score, adjustment and resume must be in the first visible viewport');
    }
  }
  await expectSecretAbsent();
  const s=await expectSame(phase,score,true);
  assert.notEqual(s.boot,pre.boot);boots.push(s.boot);
  assert.ok(new Set(boots).size===boots.length);
  await evidence(name);
  return s;
}
async function afterJudge(){
  const s=await expectSame('resolved',400);
  assert.ok(s.persisted);
  await expectSecretAbsent();await cue(/Питання завершено/i);await publicScene('питання');
  await evidence('03-after-android-verdict');
  return s;
}
async function replay(body){
  const claim=await pair('claim');
  assert.match(claim.token,/^[0-9a-f]{32}$/);
  const r=await fetch(sim.base+API+'cmd',{method:'POST',headers:{'X-BrainRing':'1','X-BR-Token':claim.token,'Content-Type':'application/json'},body});
  assert.equal(r.status,200);
  const reply=await r.json();
  assert.equal(reply.duplicate,true);
  await expectSecretAbsent();
  return {...await expectSame('resolved',400,true), duplicate:true};
}
async function reveal(){
  await resume().first().click();
  await host.waitForFunction(()=>App.state?.arena?.q===0&&App.state.arena.phase==='resolved'&&!App.state.arena.paused);
  await hall.locator('.pause').waitFor({state:'detached'});
  await expectSecretAbsent();
  await expectSame('resolved',400);
  await evidence('05-resumed-still-private');
  await button(host,/^Показати відповідь( залу)?$/).first().click();
  await host.waitForFunction(()=>App.state?.arena?.answerShown===true);
  await hall.locator('#screen .answer').filter({hasText:ANSWER}).waitFor();
  const projected=await readPublic();
  assert.equal(projected.question?.answer,ANSWER);
  assert.ok(!JSON.stringify(projected).includes(NOTE));
  assert.ok(!(await hall.locator('#screen').innerText()).includes(NOTE));
  const final=await current();
  assert.equal(final.arena.session,session);assert.equal(final.arena.q,0);assert.equal(final.teams[0].score,400);
  assert.deepEqual(errors,[]);
  await publicScene('відповідь');await evidence('06-deliberate-reveal');
  return {score:400,session,q:0,answerShown:final.arena.answerShown,boots};
}
async function resumeVerified(){
  const s=await expectSame('answer',300,false);
  await respondingTeam();
  await expectSecretAbsent();await publicScene('питання');
  await evidence('02-resumed');return s;
}
async function next(){
  await primary().click();await ready(1,'ready');
  await hall.getByText(NEXT,{exact:true}).waitFor();await expectSecretAbsent();
  const s=await current();assert.equal(s.arena.session,session);assert.equal(s.teams[0].score,400);
  assert.equal(s.arena.answerShown,false);assert.deepEqual(errors,[]);
  await evidence('07-next');return {session,q:1,score:400};
}
const routes={
  begin,
  resumeVerified,next,rebootBefore:()=>reboot('answer',300,'02-before-reveal-technical'),
  afterJudge,
  rebootAfter:()=>reboot('resolved',400,'04-after-verdict-technical'),
  replay:req=>replay(req.receipt), reveal,
};
(async()=>{
  try {
    for await(const line of readline.createInterface({input:process.stdin,crlfDelay:Infinity})){
      const req=JSON.parse(line);if(req.action==='stop')break;
      try { const result=await routes[req.action](req);process.stdout.write(JSON.stringify({ok:true,result})+'\n'); }
      catch(e){console.error(e.stack);console.error(errors);if(host) console.error((await host.locator('body').innerText()).split('\n').slice(-30).join(' | '));if(browser&&host&&hall)await evidence('failure').catch(()=>{});process.stdout.write(JSON.stringify({ok:false,error:e.message})+'\n');break;}
    }
  }finally{if(browser)await browser.close();if(sim)sim.stop();}
})().catch(e=>{console.error(e.stack);process.exitCode=1;});
