'use strict';
// A delayed lamp acknowledgement must only clear edits that were sent.
const assert = require('node:assert/strict');
const { chromium } = require('playwright');
const [bin,fw] = process.argv.slice(2);
const { startSim, login, watch } = require('./web_sim.cjs');
async function test() {
  const sim = await startSim(bin,fw,'teams=4','browser');
  const browser = await chromium.launch({executablePath: process.env.BR_CHROMIUM});
  const p = await browser.newPage({viewport:{width:1280,height:720},reducedMotion:'reduce'});
  const errors = [];
  watch(p,errors,'settings');
  p.setDefaultTimeout(8500);
  const tab = t => p.locator('#tabs [data-tab='+t+']').click();
  const row = p.locator('#settings-content .team-row').first();
  const name = row.getByLabel('Назва команди 1', { exact: true });
  const color = row.getByLabel('Колір команди 1', { exact: true });
  const save = () => row.getByRole('button', { name: 'Зберегти' }).click();
  const sync = (n,c) => p.waitForFunction(([n,c]) => !App.busy &&
    App.state.teams[0].name===n && (!c || App.state.teams[0].color.toLowerCase()===c),[n,c]);
  try {
    await login(p,sim);
    await p.locator('.game-card.quick button.primary').first().click();
    await p.waitForFunction(() => App.state?.mode==='arena' && !App.busy);
    await tab('settings');
    await name.waitFor();
    await p.waitForFunction(()=>!App.libraryLoading);
    // A co-host changes this team's colour just after our rename reaches
    // the lamp. Saving both fields must not blindly overwrite the newer colour.
    const peer = await browser.newPage({reducedMotion:'reduce'});
    watch(peer, errors, 'co-host');
    await login(peer,sim,'#tabs');
    await name.fill('Нічні');
    await color.fill('#ffcc88');
    const peerCommand = (op,args={}) => peer.evaluate(async ([op,args]) => {
      const s = await BR.json('GET','state');
      return BR.cmd(op,{...args,boot:s.boot,session:s.arena.session,expectedRev:s.rev});
    },[op,args]);
    let other;
    await p.route('**/api/v1/cmd', async route => {
      const response = await route.fetch({timeout:5000});
      other = await peerCommand('team.color',{team:0,color:'#9933aa'});
      await route.fulfill({response});
    }, {times:1});
    await save();
    await sync('Нічні');
    await p.waitForFunction(()=>!App.busy && /Колір не надіслано|Збережено/.test(document.getElementById('toasts').innerText));
    assert.ok(other?.ok,JSON.stringify(other));
    await tab('game'); await tab('settings');
    await p.waitForFunction(()=>!App.libraryLoading);
    const actual = await p.evaluate(async () => (await BR.json('GET','state')).teams[0].color.toLowerCase());
    console.log('co-host colour vs submitted draft:', actual, await color.inputValue());
    assert.equal(actual,'#9933aa','co-host colour must not be overwritten by the second half of an old save');
    assert.equal(await color.inputValue(),'#ffcc88','local colour is still available for an explicit save');
    assert.equal(await color.evaluate(input=>input.classList.contains('conflict')),true);
    await save();
    await sync('Нічні','#ffcc88');

    await name.fill('Обрані');
    await color.fill('#ac4e39');
    let release;
    const held = new Promise(resolve=>{release=resolve;});
    await p.route('**/api/v1/cmd', async route=>{await held;await route.continue();},{times:1});
    try {
      await Promise.all([p.waitForRequest('**/api/v1/cmd'),save()]);
      await name.fill('Вільні');
      await color.fill('#33abde');
    } finally {release();}
    await sync('Обрані','#ac4e39');
    await tab('game'); await tab('settings');
    await p.waitForFunction(()=>!App.libraryLoading);
    console.log('after delayed save and tab switch:',await name.inputValue(),await color.inputValue());
    assert.equal(await name.inputValue(),'Вільні','a later team name edit must survive the previous save');
    assert.equal(await color.inputValue(),'#33abde','a later team colour edit must survive the previous save');
    await save();
    await sync('Вільні','#33abde');
    assert.equal(await p.evaluate(()=>[...App.drafts.keys()].some(k=>k.startsWith('team.0.'))),false);
    // A focused input cannot pin live-game actions over a remote pause.
    await name.fill('Зорі');
    assert.ok((await peerCommand('session.pause')).ok);
    await p.waitForFunction(() => App.state.arena.paused);
    assert.equal(await name.count(),0,'hide the stale roster while paused');
    assert.ok((await peerCommand('session.resume')).ok);
    await p.waitForFunction(() => !App.state.arena.paused);
    assert.equal(await name.inputValue(),'Зорі','a pause in the same match keeps the new draft');
    assert.equal(await p.evaluate(() => App.state.teams[0].name),'Вільні','do not auto-send the new draft');
    await peer.close();
    assert.deepEqual(errors,[]);
    console.log('PASS delayed team save: peer colour conflict, later edits, explicit second save, remote pause');
  } finally {await browser.close();sim.stop();}
}
test().catch(e=>{console.error(e);process.exitCode=1;});
