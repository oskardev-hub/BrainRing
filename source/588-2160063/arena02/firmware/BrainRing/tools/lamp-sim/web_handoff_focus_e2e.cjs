'use strict';
// node web_handoff_focus_e2e.cjs /path/to/lamp /path/to/firmware/BrainRing [screenshots]
// Real browser login + native simulator. No hardware or recorded state mocks.
const assert = require('node:assert/strict');
const { chromium } = require('playwright');
const { startSim, login, watch, shots } = require('./web_sim.cjs');
const [bin, fw, out] = process.argv.slice(2);
const shot = shots(out), btn = (page, name) => page.getByRole('button', { name, exact:true });
const sizes = [[390,844], [360,740], [320,640]];
const ready = (page, phase) => page.waitForFunction(phase =>
  !App.busy && App.state?.arena?.phase === phase && !App.state.arena.paused, phase);
const signal = (page, label) => page.waitForFunction(label =>
  document.querySelector('.hall-signal')?.innerText === 'Зал · ' + label, label);
const primary = page => page.locator('#dock button.primary').click();

async function loadGame(p) {
  const result = await p.evaluate(async () => {
    const g = BRPack.newPackage('handover', 'Вечір інтелектуальних ігор');
    g.teams = ['Сонце','Сині','Вітрила','Ковчег'].map(name => ({name}));
    g.rules = {captureSeconds:30,answerSeconds:30,attempts:1,correct:'price',wrong:'none',falseStart:'block'};
    g.blocks = [
      {id:'act',kind:'info',title:'Знайомство з командами',text:'Раді вітати вас у залі!'},
      {id:'field',kind:'board',title:'Перше поле',columns:['Міста','Річки','Моря'],rows:[300,200],questions:[
        {id:'q0',col:0,row:0,type:'buzzer',price:300,text:'Назвіть столицю України.',answer:'Київ'},
        {id:'q1',col:1,row:1,type:'cascade',price:200,text:'Про яку річку йдеться?',
          clues:[{price:200,text:'Впадає в Чорне море.'},{price:100,text:'Протікає через Черкаси.'},{price:50,text:'Протікає через Київ.'}],
          answer:'Дніпро',notes:'Службова нотатка.'},
        {id:'q2',col:2,row:0,type:'buzzer',price:300,text:'Яке море омиває Одесу?',answer:'Чорне'}]}
    ];
    const uploaded = await BR.upload(g.id, BRPack.toJsonl(g), 0);
    await loadLibrary(true);
    return uploaded;
  });
  assert.ok(result.ok, JSON.stringify(result));
}

// Hit boxes are large enough, unclipped, visible and not masked by a sticky control.
async function onScreen(p, selector, minWidth = 0) {
  const boxes = await p.locator(selector).evaluateAll(nodes => nodes.map(n => {
    const r = n.getBoundingClientRect();
    const hit = document.elementFromPoint(r.x + r.width / 2, r.y + r.height / 2);
    return {name:n.innerText, width:r.width, height:r.height, covered:!n.contains(hit),
      clipped:r.left < -.5 || r.top < -.5 || r.right > innerWidth + .5 || r.bottom > innerHeight + .5 ||
        n.scrollWidth > n.clientWidth + 1 || n.scrollHeight > n.clientHeight + 1};
  }));
  assert.ok(boxes.length, selector);
  for (const box of boxes) {
    assert.ok(!box.clipped && !box.covered && box.width >= minWidth && (!minWidth || box.height >= 44),
      JSON.stringify({selector, box, size:p.viewportSize()}));
  }
}

async function main() {
  const sim = await startSim(bin, fw, 'teams=4', 'browser');
  const browser = await chromium.launch({executablePath:process.env.BR_CHROMIUM});
  const errors = [], commands = [];
  try {
    async function open(width, height, mobile) {
      const p = await browser.newPage({viewport:{width,height},isMobile:mobile,hasTouch:mobile,
        locale:'uk-UA',reducedMotion:'reduce'});
      watch(p, errors, mobile ? 'operator' : 'hall');
      p.setDefaultTimeout(10000);
      return p;
    }
    const p = await open(390,844,true), h = await open(1280,720,false);
    await login(p, sim);
    await h.goto(sim.base + '/arena/scenarios/public');
    await h.locator('#screen').waitFor();
    if (await h.locator('#placeSkip').isVisible()) await h.locator('#placeSkip').click();
    p.on('request', r => { if (r.url().endsWith('/api/v1/cmd')) commands.push(r.postDataJSON().op); });
    const hall = async (view, answer = false) => {
      await h.waitForFunction(([v,a]) => document.body.dataset.view === v &&
        document.querySelector('#screen').innerText.includes('Дніпро') === a, [view,answer]);
      const pub = await h.evaluate(() => BR.json('GET','public'));
      assert.equal(pub.question?.answer, answer ? 'Дніпро' : undefined);
      assert.doesNotMatch(JSON.stringify(pub), /Службова нотатка|Протікає через Київ/);
      assert.doesNotMatch(await h.locator('#screen').innerText(), /Службова нотатка|Протікає через Київ/);
    };
    await loadGame(p);
    await p.locator('.game-card.program button.primary').click(); await ready(p,'idle');
    await p.locator('.curtain').waitFor(); await signal(p,'вступ'); await shot(p,'opening');
    assert.equal(await btn(p,'Інтро').count(),0);
    const beforeRules = commands.length;
    await btn(p,'Правила').click();
    await p.getByRole('dialog').waitFor();
    await btn(p.getByRole('dialog'),'Зрозуміло').click();
    assert.equal(commands.length,beforeRules);
    await hall('intro');
    // A confirmed scene change gets one short entrance. No loop on a
    // redraw, and no animation when the OS disables motion.
    await p.emulateMedia({reducedMotion:'no-preference'});
    await p.waitForFunction(() => !document.documentElement.hasAttribute('data-still'));
    await p.evaluate(() => {
      window.shifts = [];
      document.addEventListener('animationstart', e => {
        if (e.animationName === 'cue-arrival') window.shifts.push(e.target.tagName);
      });
    });
    await btn(p,'Лише картка').click(); await hall('card'); await signal(p,'картка команди');
    await p.waitForFunction(() => !App.busy && App.state.arena.view === 'card' && shifts.length);
    await p.evaluate(() => { render(); return new Promise(done => requestAnimationFrame(() => requestAnimationFrame(done))); });
    assert.deepEqual(await p.evaluate(() => shifts), ['H1']);
    await p.emulateMedia({reducedMotion:'reduce'});
    await p.waitForFunction(() => document.documentElement.hasAttribute('data-still'));
    await btn(p,'Показати всі команди').click(); await hall('lineup'); await signal(p,'усі команди');
    await p.waitForFunction(() => !App.busy && App.state.arena.view === 'lineup');
    assert.deepEqual(await p.evaluate(() => shifts), ['H1']);
    await primary(p); await p.locator('.arena-board .cell').first().waitFor();
    const buzz = async index => {
      await p.locator('.arena-board .cell').nth(index).click(); await ready(p,'ready');
      if (index) {
        await btn(p.locator('#dock'),'Наступна підказка').click();
        await p.waitForFunction(() => !App.busy && App.state.arena.clue === 1);
      }
      await primary(p); await ready(p,'open');
      assert.ok((await sim.post('/sim/press','team=2')).ok);
      await ready(p,'answer');
    };
    await buzz(0); await p.locator('#dock button.ok').click(); await ready(p,'resolved');
    await primary(p); await ready(p,'idle');
    await buzz(2); await hall('question'); await signal(p,'питання');
    for (const [width,height] of sizes) {
      await p.setViewportSize({width,height});
      await onScreen(p,'#dock button',44);
      await onScreen(p,'#dock button.big',100);
      await onScreen(p,'#dock .score-now, .hall-signal');
      assert.match(await p.locator('#dock .score-now').innerText(), /Сині\s+300 балів/);
      await shot(p,'answer-' + width);
    }
    assert.ok(await p.locator('.host-answer .notes, .host-answer .answer').first().isVisible()); await hall('question');
    await btn(p,'Пауза').first().click();
    await p.waitForFunction(() => App.state.arena.paused && !App.busy);
    await hall('pause'); await signal(p,'пауза');
    const checkpoint = await p.evaluate(() => App.state);
    assert.ok((await sim.post('/sim/reboot','')).ok);
    await p.waitForFunction(b => App.state?.boot !== b && App.state?.arena?.technical && !App.busy, checkpoint.boot);
    await hall('pause'); await signal(p,'пауза');
    await p.evaluate(() => window.scrollTo(0,document.body.scrollHeight));
    await p.reload(); await signal(p,'пауза');
    await p.waitForFunction(() => document.querySelector('.host-answer'));
    const check = await p.evaluate(() => App.state);
    assert.equal(check.arena.timer.left, checkpoint.arena.timer.left);
    assert.equal(check.arena.q,1); assert.equal(check.arena.player,1);
    assert.deepEqual(check.teams.map(t => t.score), [0,300,0,0]);
    assert.equal(await p.getByRole('button',{name:/^Продовжити/}).count(),1);
    assert.match(await p.locator('.technical-context').innerText(), /Відповідає: Сині/);
    for (const [width,height] of sizes.slice().reverse()) {
      await p.setViewportSize({width,height});
      await onScreen(p,'.technical-pause .pause-score>div, .technical-context, .saved-time');
      await onScreen(p,'.technical-pause button',44);
      await shot(p,'technical-' + width);
    }
    await shot(h,'hall-technical');
    const statePath = '**/api/v1/state*';
    await p.route(statePath, route => route.abort());
    await signal(p,'стан невідомий');
    assert.equal(await p.locator('#dock').evaluate(e => e.inert), true);
    await p.unroute(statePath); await signal(p,'пауза');
    await btn(p.locator('#banners'),'Продовжити гру').click();
    await ready(p,'answer'); await signal(p,'питання'); await hall('question');

    // Delay transport, not the lamp. No optimistic score and no sibling key repeat.
    let release;
    const pending = new Promise(resolve => { release = resolve; });
    await p.route('**/api/v1/cmd', async route => { await pending; await route.continue(); }, {times:1});
    await p.locator('#dock button.ok').click();
    try {
      await p.waitForFunction(() => App.busy && document.body.classList.contains('command-pending'));
      await p.keyboard.press('1');
      assert.match(await p.locator('#dock .score-now').innerText(), /300 балів/);
      assert.equal(await p.locator('.last-receipt').count(),0);
      await hall('question'); assert.equal(await p.locator('#conn').getAttribute('data-connection'),'online'); await onScreen(p,'#conn'); await shot(p,'pending');
    } finally { release(); }
    await ready(p,'resolved'); await signal(p,'питання'); await hall('question');
    assert.equal(await p.evaluate(() => App.state.teams[1].score),400);
    assert.equal(await p.locator('.pause-score .answering strong').innerText(),'400');
    assert.equal(commands.filter(op => op === 'judge').length,2);
    // A committed award used to push the explicit reveal below the dock.
    // Keep both exits visible without scrolling, also on a short laptop.
    const reveal = btn(p,'Показати відповідь');
    assert.equal(await reveal.count(),1);
    await reveal.focus(); // hold for manual review through the reboot
    for (const [width,height] of [[320,568],[390,844],[1280,720]]) {
      await p.setViewportSize({width,height});
      await onScreen(p,'[data-focus$=":reveal"]',100);
      await onScreen(p,'#dock button.primary',100);
      await onScreen(p,'.hall-signal, .pause-score .answering strong, .qtext');
      await shot(p,'resolved-' + width);
    }
    await p.setViewportSize({width:390,height:844});
    await hall('question');
    await shot(p,'resolved');

    const boot = await p.evaluate(() => App.state.boot);
    assert.ok((await sim.post('/sim/reboot','')).ok);
    await p.waitForFunction(b => App.state?.boot !== b && App.state?.arena?.technical && !App.busy,boot);
    await signal(p,'пауза'); await hall('pause');
    await btn(p.locator('#banners'),'Продовжити гру').click(); await ready(p,'resolved');
    assert.equal(await p.locator('#dock button.ok').count(),0);
    assert.equal(await p.evaluate(() => App.state.teams[1].score),400);
    await signal(p,'питання'); await hall('question');
    await onScreen(p,'[data-focus$=":reveal"]',100);
    await reveal.focus();
    await p.keyboard.press('Enter');
    await signal(p,'відповідь'); await hall('question',true);
    assert.equal(await p.evaluate(() => document.activeElement.textContent),'Відповідь показано');
    assert.equal(commands.filter(op => op === 'reveal').length,1);
    assert.equal(await p.evaluate(() => App.state.teams[1].score),400);
    await shot(p,'shown'); await shot(h,'hall-shown');
    await btn(p.locator('.hall-panel'),'Чорний').click();
    await signal(p,'чорний екран'); await hall('blank');
    await btn(p,'Сховати відповідь').click();
    await p.waitForFunction(() => !App.busy && !App.state.arena.answerShown);
    await btn(p,'Повернути питання в зал').click(); await signal(p,'питання'); await hall('question');
    await primary(p); await ready(p,'idle'); await hall('board'); await signal(p,'поле');
    assert.equal(await p.evaluate(() => App.state.teams[1].score),400);
    await btn(p.locator('.hall-panel'),'Завершити гру').click();
    await btn(p.getByRole('dialog'),'Завершити гру').click();
    await p.waitForFunction(() => !App.busy && App.state.arena.state === 'finished');
    await hall('final'); await signal(p,'оголошення місць');
    const panel = p.locator('.hall-panel');
    for (const [width,height] of sizes) {
      await p.setViewportSize({width,height});
      await onScreen(p,'.order-of-show .reveal-cue, .order-of-show .reveal-count');
      await onScreen(p,'.order-of-show button.primary',140);
      assert.equal(await p.locator('#dock .primary').count(),0);
      await shot(p,'final-' + width);
    }
    const count = commands.length;
    await btn(p.locator('#dock'),'Закрити гру').click();
    await btn(p.getByRole('dialog'),'Скасувати').click();
    assert.equal(commands.length,count);
    for (let i=1;i<=4;i++) {
      await btn(panel,'Оголосити наступну команду').click();
      await p.waitForFunction(n => !App.busy && App.state.arena.stage.final.shown === n,i);
      await h.waitForFunction(n => document.querySelectorAll('.final-row:not(.hidden)').length === n,i);
      const ranking = await h.evaluate(async () => (await BR.json('GET','public')).stage.final.ranking);
      assert.equal(ranking.length,i);
      assert.equal(ranking.some(team => team.score === 400), i === 4);
    }
    assert.equal(await btn(panel,'Оголосити наступну команду').count(),0);
    await btn(p.locator('#dock'),'Закрити гру').click();
    await p.waitForFunction(() => !App.busy && App.state.mode === 'classic');
    assert.deepEqual(errors,[]);
    console.log('PASS 320/360/390 cascade: recovery before and after award, stale signal, delayed verdict once, hidden note, explicit reveal, blackout and back');
  } finally { await browser.close(); sim.stop(); }
}
main().catch(e => { console.error(e); process.exitCode = 1; });
