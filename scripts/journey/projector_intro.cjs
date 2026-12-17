'use strict';
// Real Chromium video from a small generated public fixture. A controlled
// public projection changes the roster, disappears, and sends a new cue.
const assert = require('node:assert/strict');
const path = require('node:path');
const { execFileSync } = require('node:child_process');
const { chromium } = require('playwright');
const { observePlayback } = require('./playback_observer.cjs');
const [bin, fw] = process.argv.slice(2);
const { startSim, watch } = require(path.resolve(fw, 'tools/lamp-sim/web_sim.cjs'));
const fixture = () => ({
  name:'opening.webm', mimeType:'video/webm',
  buffer: execFileSync('ffmpeg', ['-hide_banner','-loglevel','error','-threads','1','-f','lavfi','-i','color=c=red:size=320x180:rate=25:duration=12',
    '-f','lavfi','-i','sine=frequency=440:duration=12','-c:v','libvpx','-threads','1','-b:v','150k','-c:a','libopus','-shortest','-f','webm','pipe:1'])
});
async function run() {
  const sim = await startSim(bin, fw, 'teams=2','browser');
  const browser = await chromium.launch({executablePath:process.env.BR_CHROMIUM});
  try {
    const hall = await browser.newPage({screen:{width:1920,height:1080},viewport:{width:1280,height:720},
      reducedMotion: process.env.BR_TEST_REDUCED_MOTION === '1' ? 'reduce' : 'no-preference'});
    const errors = [];
    watch(hall, errors, 'hall');
    await hall.addInitScript(observePlayback);
    await hall.addInitScript(()=>{
      const play=HTMLMediaElement.prototype.play, seen=new WeakSet();
      window.cueStarts=[];
      HTMLMediaElement.prototype.play=function(...args){
        if (this.tagName==='VIDEO' && !seen.has(this)) {
          seen.add(this);
          cueStarts.push(this.currentTime);
        }
        return Reflect.apply(play,this,args);
      };
    });
    const snapshot = {boot:10,session:4,mode:'arena',teams:[{name:'Сині',color:'#00aaff'}, {name:'Жовті',color:'#eed100'}],
      title:'Перевірка пульта',stage:{intro:{type:'video',src:'opening.webm'}},
      rev:1,view:'logo',phase:'idle'};
    let offline = false;
    const media = '.intro-scene video';
    await hall.route('**/arena/scenarios/api/v1/public*',route=>offline ? route.abort() : route.fulfill({json:snapshot}));
    const ack = () => hall.waitForRequest(req=>{
      const url=new URL(req.url());
      return url.pathname.endsWith('/public') && url.searchParams.get('rev')===String(snapshot.rev);
    }, {timeout:10000});
    const running = n => hall.waitForFunction(([sel, starts])=>{
      const v=document.querySelector(sel);
      return v?.readyState>=2 && !v.paused && v.currentTime>.4 && playbacks.length>=starts;
    }, [media, n]);
    const projection = async changes => {
      Object.assign(snapshot, changes);
      snapshot.rev++;
      await ack();
    };
    const sample = () => hall.evaluate(()=>({
      same: document.querySelector('.intro-scene video')===window.before,
      t:document.querySelector('.intro-scene video')?.currentTime,
      cues:cueStarts.slice(), ...playbackStats
    }));
    const lose = async () => {
      await hall.locator(media).evaluate(v=>{window.before=v;});
      offline = true;
      await hall.locator('#net.on').waitFor();
      await hall.locator(media).waitFor({state:'detached'});
      const stopped = await hall.evaluate(()=>[before.paused, before.hasAttribute('src')]);
      assert.deepEqual(stopped,[true,false],'stale picture and audio must stop');
    };
    await hall.goto(sim.base+'/arena/scenarios/public');
    await hall.locator('#prepareMedia').setInputFiles(fixture());
    await hall.waitForFunction(()=>document.getElementById('mediaStatus').textContent==='Підготовлено: 1');
    await hall.locator('#placeSkip').click();
    assert.equal(await hall.locator('video').count(), 0);
    await projection({view:'intro'});
    await running(1);
    await hall.locator(media).evaluate(v=>{window.before=v;});
    await projection({teams:[{name:'Орбіта',color:'#ae8c11'}, snapshot.teams[1]]});
    assert.equal((await sample()).same,true,'an unrelated roster change must not recut a playing opening clip');
    assert.equal((await sample()).starts.length,1);
    // The browser intentionally re-enters playing on a real forward seek.
    // With the previous event-count oracle this reported a false second start.
    const playingEvents = (await sample()).events;
    await hall.locator(media).evaluate(v=>{v.currentTime+=.75;});
    await hall.waitForFunction(before=>playbackStats.events>before,playingEvents);
    let current = await sample();
    assert.deepEqual([current.same,current.starts.length,current.rewinds],[true,1,0]);
    // Now a backwards jump on the same node must NOT pass the same oracle.
    await hall.locator(media).evaluate(v=>{v.currentTime=.1;});
    await hall.waitForFunction(()=>playbackStats.rewinds===1);
    await hall.waitForFunction(sel=>document.querySelector(sel).currentTime>1.2,media);
    const prior=(await sample()).t;
    await lose();
    offline = false;
    await running(2);
    current = await sample();
    assert.ok(current.cues[1]>=prior-.08,'the identical verified projection must resume instead of playing from zero');
    assert.equal(current.rewinds,1,'only the injected control rewind');
    await lose();
    snapshot.session++; snapshot.rev++; // a new show while the old projector had no connection
    offline = false;
    await running(3);
    current = await sample();
    assert.equal(current.cues[2],0,'a fresh show must not inherit a previous clip time');
    await projection({view:'blank'});
    await hall.locator(media).waitFor({state:'detached'});
    await projection({view:'intro'});
    await running(4);
    current = await sample();
    assert.equal(current.cues[3],0,'an explicit new cue in the same show starts at zero');
    assert.deepEqual([current.starts.length,current.rewinds],[4,1]);
    // Browser learns WebM duration late. Seek near the end of this known
    // 12-second fixture, allow it to finish and then reconnect.
    await hall.locator(media).evaluate(v=>{v.currentTime=11.9;});
    await hall.waitForFunction(sel=>document.querySelector(sel).ended,media);
    await lose();
    offline = false;
    await hall.waitForFunction(sel=>{
      const v=document.querySelector(sel);
      return v?.readyState>=2 && v.paused && v.currentTime>11.8;
    },media);
    current = await sample();
    assert.deepEqual([current.cues.length,current.starts.length,current.rewinds],[4,4,1],
      'an already ended clip must not reopen on a reconnect');
    await lose();
    snapshot.rev++; // with a revision gap we cannot prove it was the same cue
    offline = false;
    await running(5);
    current = await sample();
    assert.equal(current.cues[4],0,'a later unseen revision must not inherit a prior clip');
    assert.deepEqual([current.starts.length,current.rewinds],[5,1]);
    assert.deepEqual(errors,[]);
    console.log('PASS intro: stays on roster change, stable exact reconnect including ended clip; fresh cue/session/unknown revision start at zero; strict replay detection');
  } finally { await browser.close(); sim.stop(); }
}
run().catch(error=>{console.error(error);process.exitCode=1;});
