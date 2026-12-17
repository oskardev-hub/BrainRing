'use strict';
// Synthetic audio-only MOV exercises the same no-visual-track path as an
// unsupported video codec with a playable AAC track. No personal media used.
const assert = require('node:assert/strict');
const path = require('node:path');
const { createHash } = require('node:crypto');
const { execFileSync } = require('node:child_process');
const { chromium } = require('playwright');
const [bin, fw, shotDir] = process.argv.slice(2);
const { startSim, login, watch, shots } = require(path.resolve(fw,'tools/lamp-sim/web_sim.cjs'));
const zip = require(path.resolve(fw,'web/arena/zip.js'));
const button = (p,name)=>p.getByRole('button',{name,exact:true});
const tag = '.team-video video';
const shot=shots(shotDir);
const hash = data => createHash('sha256').update(data).digest('hex');

async function fixture() {
  const ffmpeg=args=>execFileSync('ffmpeg',['-hide_banner','-loglevel','error','-threads','1',...args]);
  const audio=ffmpeg(['-f','lavfi','-i','sine=440:duration=8','-c:a','aac','-movflags','frag_keyframe+empty_moov','-f','mov','pipe:1']);
  const good=ffmpeg(['-f','lavfi','-i','color=c=blue:s=320x180:r=25:d=8','-f','lavfi','-i','sine=550:duration=8',
    '-c:v','libvpx','-threads','1','-c:a','libopus','-shortest','-f','webm','pipe:1']);
  const clip=(name,data)=>({src:name,sha256:hash(data),type:'video'});
  const intro=clip('audio.mov',audio), valid=clip('good.webm',good);
  const game={format:'brainring.arena',version:1,id:'frame-test',title:'Медіа перевірка',intro,rules:{reveal:'onSelect'},
    teams:[{name:'Орбіта',video:intro},{name:'Промінь',video:valid}],
    blocks:[{id:'open',kind:'info',title:'Відкриття'},{id:'one',kind:'sequence',questions:[
      {id:'q',type:'buzzer',text:'Демонстраційне питання',answer:'HOST_PRIVATE_TEST',price:100,media:[{...intro,show:'question'}]},
      {id:'q2',type:'buzzer',text:'Наступне питання',answer:'HOST_PRIVATE_TEST',price:200,media:[{...valid,show:'question'}]}]}]};
  const files=[{name:'game.json',data:JSON.stringify(game)},{name:'media/'+intro.sha256+'.mov',data:audio},
    {name:'media/'+valid.sha256+'.webm',data:good}];
  return {valid,archive:{name:'frames.brainring',mimeType:'application/zip',buffer:Buffer.from(await (await zip.write(files)).arrayBuffer())}};
}
function inspectPlayback() {
  window.samples=[];
  const record = (v, event) => {
    const sample={event,playing:!v.paused, muted:v.muted,width:v.videoWidth,t:v.currentTime,ready:v.readyState};
    samples.push(sample);
  };
  document.addEventListener('pointerdown',event=>{
    const v=document.querySelector('video');
    if (v && event.target.closest?.('.sound-gate')) record(v,'sound control clicked');
  },true);
  const originalPlay=HTMLMediaElement.prototype.play;
  HTMLMediaElement.prototype.play=function(...args){
    if (this.tagName==='VIDEO') record(this,'play call');
    return Reflect.apply(originalPlay,this,args);
  };
  for (const e of ['playing','timeupdate','volumechange','pause','loadeddata','error'])
    document.addEventListener(e,event=>{if(event.target.tagName==='VIDEO')record(event.target,e);},true);
}
async function hallPage(ctx,sim,archive,errors,place=true) {
  const h=await ctx.newPage();watch(h,errors,'hall');
  await h.addInitScript(inspectPlayback);
  await h.goto(sim.base+'/arena/scenarios/public');
  await h.locator('#prepareMedia').setInputFiles(archive);
  await h.waitForFunction(()=>document.getElementById('mediaStatus').textContent==='Підготовлено: 2');
  if (place) await h.locator('#placeSkip').click();
  else await h.locator('#placeSkip').evaluate(n=>n.click());
  return h;
}
async function sceneFallback(h, message) {
  await h.locator('.scene-video-notice').getByText(message,{exact:true}).waitFor({timeout:10000});
  assert.equal(await h.locator('video').count(),0,'a rejected audio track must be torn down');
  const stats=await h.evaluate(()=>samples.slice());
  assert.ok(stats.some(e=>e.playing&&e.ready>=2&&e.t>0&&e.width===0),'exercise real audio timeline, not a corrupt file that never played');
  assert.ok(!stats.some(e=>e.playing&&e.width===0&&!e.muted),'the audio-only route must never become audible');
}
async function run() {
  const sim=await startSim(bin,fw,'teams=2','browser');
  const browser=await chromium.launch({executablePath:process.env.BR_CHROMIUM});
  try{
    const errors=[], dims={screen:{width:1920,height:1080},viewport:{width:1280,height:720}};
    const host=await browser.newContext(dims), remote=await browser.newContext(dims);
    const p=await host.newPage();watch(p,errors,'pult');await login(p,sim);
    const {valid,archive}=await fixture();
    const l=await hallPage(host,sim,archive,errors,false), r=await hallPage(remote,sim,archive,errors);
    await p.locator('.game-card.add input[type=file]').setInputFiles(archive);
    await button(p.locator('.game-card',{hasText:'Медіа перевірка'}),'Грати').click();
    const show=p.locator('.hall-panel');
    await show.locator('select[aria-label="Яку команду представити"]').selectOption('0');
    await button(show,'Представити').click();
    await l.locator(tag).waitFor({state:'attached'});
    // Real pointer input and the old sound gate must not bypass frame proof.
    // Force the existing sound-check message just before letting this tab hear
    // anything; the physical click still goes through the real listener.
    await l.evaluate(()=>{
      // CDP evaluates setup as a user gesture on some Chromium versions.
      // Force the site's no-gesture branch, without touching playback state
      // or the browser's decoder, then really click the rendered control.
      Object.defineProperty(navigator,'userActivation',{configurable:true,value:{hasBeenActive:false}});
      const chan=new BroadcastChannel('brainring-scenarios');
      chan.postMessage({soundCheck:'probe'});chan.close();
    });
    const gate=l.getByRole('button',{name:'Увімкнути звук'});
    await gate.waitFor({timeout:1500});
    const hit=await gate.boundingBox();
    assert.ok(hit, 'the sound control is reachable while decoding');
    // Its visual pulse never finishes, so use the real stable center rather
    // than asking Playwright to wait for the animation to end.
    await l.mouse.click(hit.x+hit.width/2,hit.y+hit.height/2);
    await l.evaluate(()=>{delete navigator.userActivation;});
    await Promise.all([l,r].map(h=>sceneFallback(h,'Відео недоступне. Показуємо команду.')));
    assert.ok(await l.evaluate(()=>samples.some(e=>e.event==='sound control clicked' && e.width===0 && e.muted)),
      'exercise the real sound handler before visual decoding');
    await p.locator('#tvLine').getByText(/MP4 \(H.264\)/).waitFor();
    assert.match(await p.locator('#tvLine').innerText(),/Лише картка/);
    const card = button(show,'Показати картку');
    await card.waitFor();
    if (shotDir) await p.locator('.toast').first().waitFor({state:'hidden'});
    await shot(r,'verified-team-fallback'); await shot(p,'operator-format-help');
    await card.click();
    await r.locator('body[data-view=card]').waitFor({state:'attached'});

    // A delayed download is not proof of a bad file. Keep the card visible
    // and prove that actual decode restores picture and then allows audio.
    await l.evaluate(sha=>{
      const from=Media.url.bind(Media);
      Media.url=async ref=>{
        if(ref.sha256===sha) {
          Media.url=from; // delay only the presentation, not the next question
          await new Promise(resolve=>{window.releaseMedia=resolve;});
        }
        return from(ref);
      };
    },valid.sha256);
    await show.locator('select[aria-label="Яку команду представити"]').selectOption('1');
    await button(show,'Представити').click();
    await l.waitForFunction(()=>window.releaseMedia);
    await r.waitForFunction(sel=>{const v=document.querySelector(sel);return v?.videoWidth>0 && v.currentTime>.5 && !v.paused;},tag);
    await l.waitForTimeout(1300);
    assert.equal(await l.locator('.scene-video-notice:visible').count(),0);
    assert.equal(await l.locator(tag).count(),0);
    await l.evaluate(()=>window.releaseMedia());
    await l.waitForFunction(sel=>{const v=document.querySelector(sel);return v?.videoWidth>0 && v.currentTime>.4 && !v.paused && !v.muted;},tag);
    assert.equal(await l.locator('.team-scene.has-video').count(),1);
    await p.locator('#tvLine').getByText(/▶ /).waitFor();
    await button(show,'Інтро').click();
    await Promise.all([l,r].map(h=>sceneFallback(h,'Відео недоступне. Показуємо заставку.')));
    // Continue from the same show into two video questions. The first file
    // has playable sound but no picture. Never let it give the answer away.
    await Promise.all([l,r].map(h=>h.evaluate(()=>{samples.length=0;})));
    await p.locator('#dock button.primary').first().click();
    await p.waitForFunction(()=>App.state.arena.block===1&&!App.busy,null,{timeout:5000});
    if(await p.evaluate(()=>App.state.arena.q<0)) await p.locator('#dock button.primary').first().click();
    await Promise.all([l,r].map(h=>sceneFallback(h,'Відео недоступне. Ведучий продовжить гру.')));
    await p.locator('.toast').getByText(/У вікні залу не вдалося показати відео/).waitFor({timeout:2000});
    await shot(r,'verified-question-fallback');
    for(const h of [l,r]) assert.doesNotMatch(await h.locator('#screen').innerText(),/HOST_PRIVATE_TEST/);
    await p.locator('#dock button.primary').first().click();
    await r.locator('.mini-floor').waitFor({timeout:5000});
    await sim.post('/sim/press','team=2');
    await p.locator('#dock button.ok').click({timeout:6000});
    await p.waitForFunction(()=>App.state.arena.phase==='resolved'&&!App.busy);
    await p.locator('#dock button.primary').first().click();
    await Promise.all([l,r].map(h=>h.waitForFunction(()=>{
      const v=document.querySelector('.media video');
      return v?.videoWidth>0 && v.currentTime>.3 && !v.paused && !v.muted && v.controls;
    },null,{timeout:6000})));
    const preview=p.locator('#tab-game .media video').first();
    // Native player keys must not fire a second command into the game.
    await preview.focus();await p.keyboard.press('Space');
    await p.waitForFunction(()=>!document.querySelector('#tab-game .media video').paused);
    const phase=()=>p.evaluate(async()=>(await BR.json('GET','state')).arena.phase);
    assert.equal(await phase(),'ready','playing the host preview must not open contestant buttons');
    await p.locator('#dock button.primary').first().click();
    await r.locator('.mini-floor').waitFor({timeout:5000});
    await sim.post('/sim/press','team=1');
    await p.locator('#dock button.ok').waitFor();
    await preview.focus();await p.keyboard.press('1');
    assert.equal(await phase(),'answer','a focused media player must not score for a team');
    await p.locator('#dock button.ok').click({timeout:6000});
    await p.waitForFunction(()=>App.state.arena.phase==='resolved'&&!App.busy);
    console.log('PASS video questions: silent unsupported-track fallback in both halls, next clip with frames and audio, player keys isolated from game actions');
    assert.deepEqual(errors,[]);
    console.log('PASS audio-only MOV: no unmuted playback even on sound click, team/intro fallbacks, local guidance; valid delayed video keeps picture and audio');
  }finally{await browser.close(); sim.stop();}
}
run().catch(error=>{console.error(error);process.exitCode=1;});
