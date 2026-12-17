'use strict';
// Separate pult and hall on the real native lamp runtime, one short synthetic
// video assigned to both the intro and a team. No media/private files in Git.
const assert = require('node:assert/strict');
const path = require('node:path');
const { createHash } = require('node:crypto');
const { execFileSync } = require('node:child_process');
const { chromium } = require('playwright');
const { observePlayback } = require('./playback_observer.cjs');
const [bin, fw] = process.argv.slice(2);
const { startSim, login, watch } = require(path.resolve(fw,'tools/lamp-sim/web_sim.cjs'));
const zip = require(path.resolve(fw,'web/arena/zip.js'));
const button = (p,name)=>p.getByRole('button',{name,exact:true});
const current = p=>p.evaluate(()=>BR.json('GET','state'));
const publicNow = p=>p.evaluate(()=>BR.json('GET','public'));
const intro = '.intro-scene video', team = '.team-video video';
const decoded = (p,sel,minimum) => p.waitForFunction(([s,n])=>{
  const v=document.querySelector(s);
  return v?.videoWidth>0 && !v.paused && v.currentTime>.4 && playbacks.length>=n;
},[sel,minimum]);
function time(p, sel) { return p.locator(sel).evaluate(v=>v.currentTime); }
function plays(p) { return p.evaluate(()=>playbackStats.starts.length); }
function show(p) { return p.locator('.hall-panel'); }
function cue(state) {
  const n=state.stage?.cueId;
  assert.ok(Number.isInteger(n)&&n>0,'the lamp must publish an explicit cue identity');
  return n;
}
async function fixture() {
  const buffer=execFileSync('ffmpeg',['-hide_banner','-loglevel','error','-threads','1','-f','lavfi','-i',
    'color=c=blue:s=320x180:r=25:d=28','-f','lavfi','-i','sine=frequency=440:duration=28',
    '-c:v','libvpx','-threads','1','-b:v','135k','-c:a','libopus','-shortest','-f','webm','pipe:1']);
  const sha256=createHash('sha256').update(buffer).digest('hex');
  const clip={src:'opening.webm',type:'video',sha256};
  const game={format:'brainring.arena',version:1,id:'cue-test',title:'Перевірка виступу',
    intro:clip,teams:[{name:'Орбіта',color:'#245ee3',video:clip},{name:'Промінь'}],
    blocks:[{id:'open',kind:'info',title:'Відкриття'},{id:'one',kind:'sequence',questions:[
      {id:'q',type:'buzzer',price:100,text:'Демонстраційне питання',answer:'HOST_ONLY_CUE_TEST'}]}]};
  const blob=await zip.write([{name:'game.json',data:JSON.stringify(game)},
    {name:'media/'+sha256+'.webm',data:buffer}]);
  return { name:'cue.brainring', mimeType:'application/zip', buffer:Buffer.from(await blob.arrayBuffer()) };
}
async function rename(p,index,name) {
  const r=await p.evaluate(([team,name])=>actionFor(App.state)('team.rename',{team,name}),[index,name]);
  assert.ok(r.ok);
}
async function leaveSilently(h, selector) {
  await h.locator(selector).waitFor({state:'detached'});
  assert.deepEqual(await h.evaluate(()=>[clipBefore.paused,clipBefore.hasAttribute('src')]),[true,false]);
}
async function useLegacyCommand(h, boot, session, team, old, active) {
  const status=await h.evaluate(([boot,session,team,old,active])=>new Promise((resolve,reject)=>{
    const channel=new BroadcastChannel('brainring-scenarios');
    const timeout=setTimeout(()=>{channel.close();reject(Error('team status was not returned'));},5000);
    channel.onmessage=event=>{
      const data=event.data.tvStatus;
      if (data?.cueId!==active) return;
      clearTimeout(timeout);channel.close();resolve(data.state);
    };
    channel.postMessage({tv:{cmd:'skip',boot,session,team,cueId:old}});
  }),[boot,session,team,old,active]);
  assert.equal(status,'playing','an old command for the same team cannot skip its newer cue');
}
async function run(){
  const sim=await startSim(bin,fw,'teams=2','browser');
  const browser=await chromium.launch({executablePath:process.env.BR_CHROMIUM});
  try {
    const errors=[];
    const p=await browser.newPage({viewport:{width:1400,height:900}});
    const h=await browser.newPage({screen:{width:1920,height:1080},viewport:{width:1280,height:720}});
    watch(p,errors,'pult'); watch(h,errors,'hall');
    await h.addInitScript(observePlayback);
    let offline=false;
    await h.route('**/arena/scenarios/api/v1/public*',route=>offline?route.abort():route.continue());
    await login(p,sim);
    const archive=await fixture();
    await p.locator('.game-card.add input[type=file]').setInputFiles(archive);
    const game=p.locator('.game-card',{hasText:'Перевірка виступу'});
    await game.waitFor();
    await h.goto(sim.base+'/arena/scenarios/public');
    await h.locator('#prepareMedia').setInputFiles(archive);
    await h.waitForFunction(()=>document.getElementById('mediaStatus').textContent==='Підготовлено: 1');
    await h.locator('#placeSkip').click();
    await button(game,'Грати').click();
    await button(show(p),'Інтро').waitFor();
    assert.equal(await plays(h),0,'the info block is a still, not a playback cue');
    await button(show(p),'Інтро').click();
    await decoded(h,intro,1);
    const first=await publicNow(h), firstId=cue(first);
    assert.equal(cue((await current(p)).arena),firstId);
    assert.ok(!JSON.stringify(first).includes('HOST_ONLY_CUE_TEST'));
    await h.locator(intro).evaluate(v=>{window.clipBefore=v;});
    await h.emulateMedia({reducedMotion:'reduce'});
    await h.setViewportSize({width:1024,height:768});
    assert.equal(await h.locator(intro).evaluate(v=>v===clipBefore && !v.paused),true);
    const prior=await time(h,intro);
    offline=true;
    await h.locator('#net.on').waitFor();
    await leaveSilently(h,intro);
    await rename(p,1,'Ракета');
    offline=false;
    await decoded(h,intro,2);
    const resumed=await publicNow(h);
    assert.equal(cue(resumed),firstId);
    assert.ok(resumed.rev>first.rev);
    assert.ok((await h.evaluate(()=>playbackStats.starts[1]))>=prior-.08,'same cue can recover across a changed public revision');
    await h.locator(intro).evaluate(v=>{window.clipBefore=v;});
    const pausedAt=await time(h,intro);
    await button(show(p).locator('.cue-head'),'Пауза').click();
    await h.locator('body[data-view=pause]').waitFor({state:'attached'});
    await leaveSilently(h,intro);
    const paused=await publicNow(h);
    assert.equal(paused.stage?.cueId,undefined);
    assert.equal(paused.stage?.intro,undefined);
    await p.locator('#dock button.primary').click();
    await decoded(h,intro,3);
    assert.equal(cue(await publicNow(h)),firstId);
    assert.ok((await h.evaluate(()=>playbackStats.starts[2]))>=pausedAt-.08,'ordinary pause resumes that cue');
    await button(show(p),'Повторити інтро').click();
    await decoded(h,intro,4);
    assert.notEqual(cue(await publicNow(h)),firstId);
    assert.ok((await h.evaluate(()=>playbackStats.starts[3]))<pausedAt*.5,'an explicit repeat begins at the start');
    await h.locator(intro).evaluate(v=>{window.clipBefore=v;});
    await button(show(p),'Чорний').click();
    await h.locator('body[data-view=blank]').waitFor({state:'attached'});
    await leaveSilently(h,intro);
    assert.equal((await publicNow(h)).stage?.cueId,undefined);
    await show(p).locator('select[aria-label="Яку команду представити"]').selectOption('0');
    await button(show(p),'Представити').click();
    await decoded(h,team,5);
    const stage=await publicNow(h), teamId=cue(stage);
    await h.locator(team).evaluate(v=>{window.clipBefore=v;});
    await rename(p,0,'Змінена команда');
    await h.locator('.team-title h1').getByText('Змінена команда',{exact:true}).waitFor();
    assert.equal(await h.locator(team).evaluate(v=>v===clipBefore && !v.paused),true);
    assert.equal(await plays(h),5);
    await button(show(p),'↺ Спочатку').click();
    await decoded(h,team,6);
    const replay=await publicNow(h), next=cue(replay);
    assert.notEqual(next,teamId);
    assert.equal(replay.stage.team.index,stage.stage.team.index);
    await useLegacyCommand(h,replay.boot,replay.session,replay.stage.team.index,teamId,next);
    assert.equal(await h.locator(team).evaluate(v=>!v.paused),true);
    // A real process restart loads the saved game under a new boot identifier.
    const boot=(await current(p)).boot;
    await sim.coldBoot();
    // The C++ simulator only persists the game, not browser trust, to its
    // restricted temporary store. Reapprove this test pult after cold boot.
    await login(p,sim,'#tabs');
    await p.waitForFunction(before=>App.state?.boot!==before && App.state?.arena?.technical,boot,{timeout:10000});
    await h.locator('body[data-view=pause]').waitFor({state:'attached'});
    assert.equal((await publicNow(h)).stage?.team?.video,undefined);
    await p.locator('#dock button.primary').click();
    await p.waitForFunction(()=>!App.busy&&!App.state?.arena?.paused);
    assert.equal((await publicNow(h)).stage?.cueId,undefined);
    assert.equal(await h.locator('video').count(),0,'a reboot may not autoplay the saved scene');
    await show(p).locator('select[aria-label="Яку команду представити"]').selectOption('0');
    await button(show(p),'Представити').click();
    await decoded(h,team,7);
    assert.notEqual((await publicNow(h)).boot,boot);
    assert.equal(await h.evaluate(()=>playbackStats.rewinds),0);
    assert.equal(await plays(h),7);
    assert.deepEqual(errors,[]);
    console.log('PASS real lamp: stable cue over revision/appearance, exact pause resume, explicit intro/team repeats, stale channel ignored, blackout/reboot silent');
  }finally{ await browser.close(); sim.stop(); }
}
run().catch(error=>{console.error(error);process.exitCode=1;});
