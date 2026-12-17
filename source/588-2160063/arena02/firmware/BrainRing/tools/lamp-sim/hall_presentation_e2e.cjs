'use strict';
// node hall_presentation_e2e.cjs SIM_BIN FW_DIR [shots] [older_FW_DIR]
// Real command path, indexed media and two generations of hall JS.
// HALL_REFERENCE=1 captures the same synthetic scenes on an older lamp.
const assert = require('node:assert/strict'), path = require('node:path');
const { chromium } = require('playwright');
const { startSim, watch, login, shots } = require('./web_sim.cjs');
const [bin, fw, out, older] = process.argv.slice(2);
const reference = process.env.HALL_REFERENCE === '1';
const shot = shots(out);
const teams = ['Соколи', 'Промінь', 'Варта', 'Обрій'].map((name, i) => ({
  name, color: ['#ff646c', '#3ec4ff', '#ffd05a', '#48e8ad'][i],
  photo: { type: 'image', src: 'stage.png' },
  video: { type: 'video', src: 'clip' + i + '.mp4' }
}));
const pkg = {
  format: 'brainring.arena', id: 'hall', version: 1, title: 'BrainRing', teams,
  rules: { captureSeconds: 90, answerSeconds: 30, reveal: 'onSelect' },
  blocks: [{ id: 'first', title: 'Поле 1', kind: 'board',
    columns: ['Хто я?', 'Міста України', 'Що на фото?', 'Сила слова', 'Винаходи'],
    rows: [100, 200, 300, 400],
    questions: Array.from({ length: 20 }, (_, i) => ({
      id: 'q' + i, type: 'buzzer', col: i % 5, row: Math.floor(i / 5),
      text: i === 2 ? '' : 'У якому місті України розташовані площа Ринок і Високий Замок?',
      answer: 'Львів', notes: 'PRIVATE_NOTE',
      ...(i % 5 ? {} : { label: '?', hidePrice: true }),
      media: i === 2 ? [{ type: 'image', src: 'stage.png', show: 'question' }] : [
        { type: 'text', src: 'answer.txt', show: 'answer' },
        { type: 'text', src: 'judge.txt', show: 'host' }]
    }))
  }]
};
const fit = async (p, selectors, sizes, y = true) => {
  const saved = p.viewportSize();
  for (const [width,height] of sizes) {
    await p.setViewportSize({width,height});
    const errors = await p.evaluate(async ([selectors,checkY]) => {
      await new Promise(requestAnimationFrame);
      const bad = [];
      if (document.documentElement.scrollWidth > innerWidth + 1) bad.push('width');
      for (const node of document.querySelectorAll(selectors)) {
        const r = node.getBoundingClientRect();
        if (r.left < -1 || r.right > innerWidth + 1 || !r.width || checkY && (r.top < -1 || r.bottom > innerHeight + 1))
          bad.push([node.className, r.x, r.y, r.width, r.height]);
      }
      return bad;
    }, [selectors, y]);
    assert.deepEqual(errors, [], selectors + ' @' + width + ': ' + JSON.stringify(errors.slice(0, 4)));
  }
  await p.setViewportSize(saved);
};
const projector = [[1024,768],[1280,720],[1920,1080]];
const mobile = [[320,640],[360,780],[412,915],[768,1024]];
// Switching players must not move the existing names, totals, question or
// clock. During a pause the public view intentionally hides the clock and text.
async function anchors(h, compare, label, paused = false) {
  const saved = h.viewportSize(), result = [];
  for (const [width,height] of [[1600,900],[1024,768],[320,640]]) {
    await h.setViewportSize({width,height});
    const frame = await h.evaluate(async () => {
      await new Promise(requestAnimationFrame);
      const rects = selector => [...document.querySelectorAll(selector)].map(el => {
        const {x,y,width,height} = el.getBoundingClientRect(); return [x,y,width,height];
      });
      // A centred container is not enough: the old caption was in the
      // left column, and padding moved the digits on a confirmed press.
      const digits = document.querySelector('.question-cue .timer');
      const text = document.createRange();
      if (digits) text.selectNodeContents(digits);
      const number = text.getBoundingClientRect();
      const cues = [...document.querySelectorAll('.mini-floor,.clock-caption')].map(el => {
        text.selectNodeContents(el);
        const r = el.getBoundingClientRect();
        return { centre: r.x + r.width / 2, bottom: r.bottom, lines: text.getClientRects().length,
          label: el.textContent };
      });
      return { rail: rects('.scores,.team,.team b,.team span'), live: rects('.clock,.timer,.q-row'),
        digitY: number.y + number.height / 2, cues };
    });
    assert.equal(frame.rail.length,13);
    assert.equal(frame.live.length,paused ? 0 : 3);
    if (!paused) {
      const [,[x,y,w,dh],timer] = frame.live;
      assert.ok(Math.abs(x+w/2-width/2)<1,'clock at screen centre');
      assert.deepEqual(timer,[x,y,w,dh]);
      assert.equal(frame.cues.length,1,'one phase cue');
      const [cue] = frame.cues;
      assert.equal(cue.label,['open','reopened'].includes(label) ? 'Тисніть кнопки!' : 'На відповідь');
      assert.equal(cue.lines,1,'one line @'+width);
      assert.ok(Math.abs(cue.centre-width/2)<1 && cue.bottom<=frame.digitY,
        'phase centred above the digits @'+width);
    }
    if (compare) {
      const prior = compare[result.length];
      assert.deepEqual(frame.rail,prior.rail,label+' score positions @'+width);
      if (!paused) {
        assert.deepEqual(frame.live,prior.live,label+' clock and question @'+width);
        assert.ok(Math.abs(frame.digitY-prior.digitY)<=1,label+' numeral baseline @'+width);
      }
    }
    if (width===320) await shot(h,'phone-'+label);
    result.push(frame);
  }
  await h.setViewportSize(saved);
  return result;
}
async function open(page, sim) {
  await page.goto(sim.base + '/arena/scenarios/public');
  if (await page.locator('#placeSkip').isVisible()) await page.locator('#placeSkip').click();
}
(async () => {
  const sim = await startSim(bin, fw, 'teams=4');
  const browser = await chromium.launch({ executablePath: process.env.BR_CHROMIUM });
  try {
    const errors = [];
    const ctx = await browser.newContext({ viewport: { width: 1600, height: 900 }, reducedMotion: 'reduce' });
    await ctx.addInitScript(() => {
      localStorage.setItem('brainring.theme.v1', 'snow');
      sessionStorage.setItem('br.hall.placed', '1');
    });
    const p = await ctx.newPage(), h = await ctx.newPage();
    watch(p, errors, 'host'); watch(h, errors, 'hall');
    p.setDefaultTimeout(7000); h.setDefaultTimeout(7000);
    await login(p, sim);
    const upload = await p.evaluate(game => BR.upload(game.id, JSON.stringify(game)), pkg);
    assert.ok(upload.ok, JSON.stringify(upload));
    const cmd = async (op, args = {}) => {
      const reply = await p.evaluate(async ([op,args]) => {
        const s = await BR.json('GET', 'state');
        return BR.cmd(op, { ...args, session: s.arena?.session || 0, boot: s.boot, expectedRev: s.rev });
      }, [op,args]);
      assert.ok(reply.ok, op + ': ' + JSON.stringify(reply));
    };
    const current = () => h.evaluate(() => BR.json('GET', 'public'));
    const scene = async (view, params = {}) => cmd('view', { view, ...params });
    const seen = async (view, page = h) => page.locator('body[data-view=' + view + ']').waitFor({state:'attached'});
    await cmd('session.start', { scenario: pkg.id, epoch: 1200, rehearsal: false });
    await open(h, sim);
    const png = await h.evaluate(() => {
      // A deterministic local test pattern, never a production team photo.
      const c = document.createElement('canvas'); c.width = 1200; c.height = 675;
      const g = c.getContext('2d');
      g.fillStyle = '#122d50'; g.fillRect(0,0,c.width,c.height);
      for (let i=0; i<5; i++) {
        g.fillStyle = ['#ffd05a','#5fceff','#fff','#f97e63','#42d5ac'][i];
        g.beginPath(); g.arc(180+i*210,338,88,0,2*Math.PI); g.fill();
      }
      return c.toDataURL('image/png').split(',')[1];
    });
    const files = [
      {name: 'stage.png', mimeType:'image/png', buffer:Buffer.from(png,'base64')},
      {name: 'answer.txt', mimeType:'text/plain', buffer:Buffer.from('Площа Ринок')},
    ];
    await h.locator('#prepareMedia').setInputFiles(files);
    await h.locator('#mediaStatus', {hasText:'Підготовлено: 2'}).waitFor({state:'attached'});
    const support = await p.evaluate(async () => (await BR.json('GET','state')).arena.stage.lineupSupported === true);
    assert.equal(support,!reference);
    if (support) {
      let old;
      if (older) {
        old = await ctx.newPage(); watch(old,errors,'legacy');
        await old.route('**/arena/scenarios/public.js', route => route.fulfill({path:path.join(older,'web/arena/public.js'),contentType:'application/javascript'}));
        await old.route('**/arena/scenarios/public.css', route => route.fulfill({path:path.join(older,'web/arena/public.css'),contentType:'text/css'}));
        await open(old,sim);
      }
      await scene('card', {team:1}); await seen('card');
      await h.locator('.team-hero img').waitFor();
      assert.equal(await h.locator('video').count(),0);
      assert.equal((await current()).stage.team.video,undefined);
      if (old) { await seen('logo',old); assert.doesNotMatch(await old.locator('#screen').innerText(),/Промінь|PRIVATE_NOTE/); }
      await scene('lineup'); await seen('lineup');
      await h.locator('.cast img').nth(3).waitFor();
      assert.deepEqual(await h.locator('.cast b').allTextContents(),teams.map(t=>t.name));
      assert.doesNotMatch(JSON.stringify(await current()),/clip\d|PRIVATE_NOTE|"score"/);
      await fit(h,'.cast,.cast b',projector);
      await fit(h,'.cast,.cast b',mobile,false);
      await shot(h,'00-lineup');
      if (old) { await seen('logo',old); await old.close(); }
      await scene('auto');
    }
    for (const [team,delta] of [[0,400],[1,450],[2,400],[3,250]]) await cmd('score.adjust',{team,delta,q:-1});
    await seen('board');
    await h.waitForFunction(() => document.querySelector('.scores .team span')?.textContent === '400');
    if (!reference) {
      await fit(h,'.board,.col,.cell,.team',projector);
      await fit(h,'.board,.col,.cell,.team',mobile,false);
    }
    await shot(h,'01-board');
    await cmd('select',{q:1}); await seen('question');
    await cmd('next'); await h.locator('.mini-floor').waitFor();
    await shot(h,'02-question');
    let openLayout;
    if (!reference) {
      openLayout = await anchors(h,null,'open');
      assert.equal((await sim.post('/sim/press','team=3')).status,200);
      await h.locator('.scores .team.floor',{hasText:'Варта'}).waitFor();
      assert.equal(await h.locator('.floor').count(),1,'no duplicate player banner');
      assert.equal(await h.locator('.floor .role').textContent(),'Відповідає');
      assert.equal(await h.locator('.lead b').innerText(),'Промінь');
      await shot(h,'02a-speaker');
      await anchors(h,openLayout,'speaker');
      assert.equal(await h.locator('.new-turn').count(),0,'reduced motion');
      await cmd('session.pause'); await seen('pause');
      await anchors(h,openLayout,'pause',true);
      assert.equal(await h.locator('.floor,.question-cue,.answer').count(),0);
      await cmd('session.resume'); await h.locator('.floor',{hasText:'Варта'}).waitFor();
      await anchors(h,openLayout,'resume');
      await cmd('judge',{team:2,q:1,ok:false}); await h.locator('.mini-floor').waitFor();
      await anchors(h,openLayout,'reopened');
    }
    assert.equal((await sim.post('/sim/press','team=2')).status,200);
    await h.locator('.floor',{hasText:'Промінь'}).waitFor();
    await shot(h,'03-floor');
    if (!reference) {
      await anchors(h,openLayout,'leader');
      assert.equal(await h.locator('.lead.floor .role').getAttribute('aria-label'),'Промінь відповідає, лідер');
      assert.equal(await h.locator('.floor .role').count(),1);
      await fit(h,'.cat,.q-row,.row-floor,.clock,.team',projector);
      await fit(h,'.q,.floor,.team',mobile,false);
    }
    await cmd('judge',{team:1,q:1,ok:true});
    await h.locator('.floor').waitFor({state:'detached'});
    if (!reference) assert.equal(await h.locator('.timer').count(),0,'no stale timer after a verdict');
    if (!reference) {
      await h.locator('.closed').waitFor();
      assert.doesNotMatch(await h.locator('#screen').innerText(),/Львів|PRIVATE_NOTE/);
      assert.doesNotMatch(JSON.stringify(await current()), /Львів|answer\.txt|PRIVATE_NOTE|judge\.txt/);
    }
    await cmd('reveal',{answer:true});
    await h.locator('.answer').waitFor(); await h.locator('.media-text').waitFor();
    if (!reference) {
      for (const view of ['blank','logo','board','scores','team','card','lineup']) {
        await scene(view,{team:1}); await seen(view);
        const pub = await current();
        assert.ok(!pub.question,view);
        assert.doesNotMatch(JSON.stringify(pub), /Львів|answer\.txt|PRIVATE_NOTE|judge\.txt/);
        assert.equal(await h.locator('.answer,.media-text').count(),0);
        if (view === 'blank') {
          await h.mouse.move(40,40);
          assert.equal(await h.locator('#screen').innerText(),'');
          assert.equal(await h.locator('#fullscreen:visible,.media-setup:visible,.sound-gate:visible').count(),0);
          // Blackout is an explicit stage cue. A Wi-Fi outage must not
          // spontaneously project a bright logo while e.g. giving awards.
          const feed = '**/arena/scenarios/api/v1/public*';
          await h.route(feed,route=>route.abort('failed'));
          await h.locator('#net.on').waitFor({state:'attached',timeout:9000});
          await shot(h,'blackout-offline');
          assert.equal(await h.locator('#screen').innerText(),'','blackout stays black while reconnecting');
          assert.equal(await h.locator('#screen > *').count(),0);
          await h.unroute(feed);
          await h.locator('#net.on').waitFor({state:'detached'});
          assert.equal(await h.locator('#screen > *').count(),0);
        }
        await scene('auto'); await h.locator('.answer',{hasText:'Львів'}).waitFor();
      }
      await cmd('session.pause'); await seen('pause');
      assert.ok(!(await current()).question);
      await cmd('session.resume'); await h.locator('.answer',{hasText:'Львів'}).waitFor();
    }
    await scene('scores'); await seen('scores');
    if (!reference) {
      assert.deepEqual(await h.locator('.rank-place').allTextContents(),['1','2','2','4']);
      assert.deepEqual(await h.locator('.rank-score').allTextContents(),['550','400','400','250']);
      await fit(h,'.rank-row,.rank-score',projector);
      await fit(h,'.rank-row,.rank-score',mobile,false);
    }
    await shot(h,'04-rank');
    await scene('auto'); await cmd('select',{q:2});
    await h.locator('.media img').waitFor();
    await shot(h,'05-media');
    if (!reference) {
      const picture = await h.locator('.media img').boundingBox();
      assert.ok(picture.height >= 450,'visual clue should use at least half a 900px display');
      await h.evaluate(() => { window.saved = document.querySelector('.media img'); });
      await cmd('score.adjust',{team:3,delta:100,q:2});
      await h.waitForFunction(() => document.querySelectorAll('.scores .team span')[3].textContent === '350');
      assert.ok(await h.evaluate(() => window.saved === document.querySelector('.media img') && window.saved.isConnected));
      await cmd('session.finish'); await cmd('final.next'); await seen('final');
      assert.equal(await h.locator('.final-row:not(.hidden)').count(),1);
      assert.doesNotMatch(await h.locator('#screen').innerText(),/Промінь|Соколи|Варта|550/);
      await cmd('final.prev'); await h.locator('.final-row:not(.hidden)').first().waitFor({state:'detached'});
      assert.doesNotMatch(await h.locator('#screen').innerText(),/Обрій|350/);
      await capacity(h);
    }
    assert.deepEqual(errors,[]);
    console.log('PASS hall: '+(reference?'reference snapshots':'presentation routes, no background answers, score ties, blank, media, projector and phone'));
  } finally { await browser.close();sim.stop(); }
})().catch(e=>{console.error(e);process.exitCode=1;});

async function capacity(h) {
  // Controlled public snapshots for large fields, partial data and animation replay.
  const long = ['Мандрівники Чорного моря','Дослідники зоряного неба','Охоронці Карпатських гір','Відважні капітани Дніпра'];
  const teams = Array.from({ length:32 }, (_,i)=>({ name:long[i%4]+' '+(i+1),color:pkg.teams[i%4].color,active:true,score:1220-25*i }));
  let state={mode:'arena',boot:91,session:97,rev:1,title:'BrainRing',view:'scores',teams:teams.slice(0,12)};
  await h.route('**/arena/scenarios/api/v1/public*',route=>route.fulfill({json:state}));
  await h.reload();
  await h.locator('.rank-row').nth(11).waitFor();
  await fit(h,'.rank-row,.rank-score',projector);
  await fit(h,'.rank-row,.rank-score',mobile,false);
  await shot(h,'06-rank-12');
  state={...state,rev:2,teams};
  await h.locator('.rank-row').nth(31).waitFor();
  await fit(h,'.rank-row,.rank-score',projector);
  const cut = await h.locator('.rank-row b').evaluateAll(ns => ns.filter(n => n.scrollHeight > n.clientHeight + 1).map(n => n.textContent));
  assert.deepEqual(cut, [], 'repeated name prefixes must retain their distinguishing suffixes');
  await shot(h,'rank-32');
  state={...state,rev:3,teams:teams.map(({score,...other})=>other)};
  await h.locator('.score-hold').waitFor();
  assert.doesNotMatch(await h.locator('#screen').innerText(),/Мандрівники|Дослідники|1220|undefined|NaN/);
  await shot(h,'07-private');
  const tie = teams.slice(0,4).map((t,i)=>({team:i,score:i<2?400:50,place:i<2?1:3}));
  state={...state,rev:4,view:'final',stage:{final:{shown:3,total:4,ranking:tie.slice(-3)}}};
  await h.locator('.final-row:not(.hidden)').nth(2).waitFor();
  assert.equal(await h.locator('.final-row.first,.confetti').count(),0,'no crown before last reveal');
  state={...state,rev:5,stage:{final:{shown:4,total:4,ranking:tie}}};
  await h.locator('.final-row.first').nth(1).waitFor();
  assert.deepEqual(await h.locator('.final-row .place').allTextContents(),['1','1','3','3']);
  // Ordinary motion: two confirmed speakers, no flash on score, refresh or
  // return from pause. These fixtures deliberately change rev each time.
  await h.emulateMedia({reducedMotion:'no-preference'});
  await h.evaluate(() => {
    window.turns = [];
    document.addEventListener('animationstart', e => {
      if (e.animationName === 'team-pulse') window.turns.push(e.target.querySelector('b').textContent);
    });
  });
  const field = pkg.teams.map((t,i)=>({name:t.name,color:t.color,score:400-i*10}));
  const live = { mode:'arena',boot:91,session:97,view:'question',phase:'answer',team:1,
    teams:field,question:{index:2,text:'Питання'},timer:{total:30000,left:28000,running:true} };
  state={...live,rev:6};
  await h.waitForFunction(()=>window.turns.length===1);
  field[2].score=310;
  state={...live,rev:7};
  await h.locator('.scores .team span',{hasText:'310'}).waitFor();
  state={...live,rev:8,view:'pause',technical:true,question:undefined};
  await h.locator('.pause',{hasText:'Технічна пауза'}).waitFor();
  await fit(h,'.pause,.pause+.sub',mobile);
  assert.equal(await h.locator('.pause').evaluate(n=>getComputedStyle(n).animationName),'none',
    'technical pause stays readable without blinking');
  assert.equal(await h.locator('.floor,.answer,.timer').count(),0);
  state={...live,rev:9};
  await h.locator('.floor',{hasText:'Промінь'}).waitFor();
  state={...live,rev:10,team:2};
  await h.locator('.floor',{hasText:'Варта'}).waitFor();
  await h.waitForFunction(()=>window.turns.includes('Варта'));
  assert.deepEqual(await h.evaluate(()=>window.turns),['Промінь','Варта']);
  await h.emulateMedia({reducedMotion:'reduce'});
  state={...live,rev:11,teams,team:31};
  await h.locator('.scores.compact .floor .role',{hasText:'Відповідає'}).waitFor();
  await fit(h,'.question-cue,.scores.compact .role,.scores.compact .team',projector);
  state={...live,rev:12,teams:field.map(({score,...t})=>t)};
  await h.locator('.question-cue .floor',{hasText:'Промінь'}).waitFor();
  assert.equal(await h.locator('.scores,.lead').count(),0,'no ranking invented for hidden scores');
  state={...live,rev:13,phase:'entry',team:-1,timer:{running:false,total:30000,left:0}};
  await h.locator('.step-name',{hasText:'Очікуємо на оцінку'}).waitFor();
  assert.equal(await h.locator('.timer,.time-up').count(),0,'no stale timer while judging entries');
  state={...live,rev:14,timer:{running:false,total:86400000,left:86400000}};
  const longClock=h.locator('.clock.linear .timer',{hasText:'1440:00'});
  await longClock.waitFor();
  const wide=h.viewportSize();
  await h.setViewportSize({width:320,height:640});
  assert.ok(await longClock.evaluate(n=>n.scrollWidth<=n.clientWidth+1),'long timer fits the fixed clock');
  state={...live,rev:15,phase:'open',team:-1,buzzer:false,question:{...live.question,price:100}};
  await h.locator('.mini-floor',{hasText:'Хто відповідає?'}).waitFor();
  assert.equal(await h.locator('.cat').evaluate(n=>getComputedStyle(n,'::before').content),'none',
    'a standalone price should not be prefixed by an empty category');
  state={...live,rev:16,timer:{total:30000,left:0,running:false}};
  await h.locator('.time-up',{hasText:'Час вийшов'}).waitFor();
  assert.equal(await h.locator('.clock-caption:visible,.mini-floor:visible').count(),0);
  assert.equal(await h.locator('.scores .floor .role').textContent(),'Відповідає',
    'the clock cannot decide the verdict');
  state={...live,rev:17,phase:'open',team:-1,timer:null};
  await h.locator('.mini-floor',{hasText:'Тисніть кнопки!'}).waitFor();
  assert.equal(await h.locator('.timer,.time-up').count(),0,'unlimited capture');
  await h.setViewportSize(wide);
}
