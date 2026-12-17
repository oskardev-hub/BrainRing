'use strict';
// Blind auction parity. Synthetic media and three separate browser profiles.
// node web_sealed_auction_e2e.cjs SIM_BIN FW_DIR [screens]
const assert=require('node:assert/strict');
const {chromium}=require('playwright');
const {startSim,watch,login,shots}=require('./web_sim.cjs');
const [bin,fw,dir]=process.argv.slice(2), shot=shots(dir);
const button=(p,name)=>p.getByRole('button',{name,exact:true});
const pubText='SEALED_PUBLIC_QUESTION';
const pubMedia='SEALED_PUBLIC_MEDIA';
const priv='HOST_ONLY_ANSWER';
const fixture={format:'brainring.arena',version:1,id:'blind-fixture',title:'Репетиція аукціону',
  rules:{reveal:'onSelect',answerSeconds:120},
  teams:[{name:'Сонце'},{name:'Хвиля'},{name:'Вітрила'}],
  blocks:[{id:'round',kind:'sequence',title:'Послідовність',hidden:true,questions:[
    {id:'each',type:'auction',price:100,title:'SEALED_TITLE',text:pubText+'1',answer:priv+'1',
      notes:priv+'-NOTE',media:[{type:'text',src:pubMedia+'.txt',show:'question'}],
      auction:{min:1,max:100,stake:'points',win:'bid',judge:'each'}},
    {id:'winner',type:'auction',price:100,text:pubText+'2',answer:priv+'2',rules:{reveal:'manual'},
      auction:{min:1,max:100,stake:'points',win:'bid'}},
    {id:'open-custom',type:'auction',price:100,text:'OPEN_CUSTOM_EACH',answer:priv+'3',
      auction:{min:1,max:100,stake:'points',win:'bid',judge:'each',blind:false}}
  ]}]};
async function main(){
  const sim=await startSim(bin,fw,'teams=3','browser');
  const errors=[], writes=[];
  let browser;
  try {
    browser=await chromium.launch({executablePath:process.env.BR_CHROMIUM});
    const open=async(role,w,h)=>{
      const p=await browser.newPage({viewport:{width:w,height:h},screen:{width:1920,height:1080},
        reducedMotion:'reduce'}); watch(p,errors,role); p.setDefaultTimeout(10000);return p;
    };
    const A=await open('host-laptop',1440,900), B=await open('host-phone',360,760), H=await open('hall',1280,720);
    await login(A,sim);await login(B,sim);
    await H.goto(sim.base+'/arena/scenarios/public');
    await H.locator('#screen').waitFor();
    if(await H.locator('#placeSkip').isVisible())await H.locator('#placeSkip').click();
    const prepareMedia=p=>p.evaluate(async name=>Media.put(new File(['Synthetic stage text'],name+'.txt',{type:'text/plain'})),pubMedia);
    const [hash,hallHash]=await Promise.all([prepareMedia(A),prepareMedia(H),prepareMedia(B)]);
    assert.equal(hash,hallHash);
    fixture.blocks[0].questions[0].media[0].sha256=hash;
    const saved=await A.evaluate(f=>BR.upload(f.id,BRPack.toJsonl(f),0),fixture);
    assert.ok(saved.ok,JSON.stringify(saved));
    await A.reload();
    await A.locator('.game-card.program button.primary').click();
    const phase=(p,q,ph)=>p.waitForFunction(([n,phase])=>!App.busy&&App.state?.arena?.q===n&&App.state.arena.phase===phase,[q,ph]);
    const next=p=>p.locator('#dock button.primary').click();
    const read=p=>p.evaluate(()=>App.state);
    const publicState=()=>H.evaluate(()=>BR.json('GET','public'));
    const checkSealed=async(q,ph)=>{
      await Promise.all([A,B].map(p=>phase(p,q,ph)));
      for(const p of [A,B]){
        assert.equal((await read(p)).arena.questionSealed,true);
        await p.locator('.sealed-auction-note').getByText('Спочатку закрийте ставки',{exact:true}).waitFor();
        assert.equal(await button(p,'Показати текст').count(),0);
        assert.equal(await button(p,'Текст показано').count(),0);
        assert.equal(await button(p,'Показати відповідь').count(),0);
        assert.equal(await p.locator('.host-answer').count(),0);
        const html=await p.locator('#tab-game').innerHTML();
        for(const term of [pubText,pubMedia,priv,'SEALED_TITLE','Synthetic stage text'])
          assert.ok(!html.includes(term),'a sealed question leaked in host DOM');
      }
      const hall=await publicState();
      assert.notEqual(hall.questionSealed,true);
      assert.notEqual(hall.arena?.questionSealed,true);
      assert.equal(hall.question?.sealed,true);
      for(const term of [pubText,pubMedia,priv,'SEALED_TITLE'])
        assert.ok(!JSON.stringify(hall).includes(term),'a sealed question leaked in public JSON');
      await H.getByRole('heading',{name:ph==='ready'?'Готуємо ставки':'Ставки',exact:true}).waitFor();
      assert.ok(!(await H.locator('#screen').innerText()).includes(pubText));
    };
    const seenBid=(p,team,value)=>p.waitForFunction(([i,v])=>!App.busy&&App.state?.arena?.entries.some(e=>e.team===i&&e.bid===v),[team,value]);
    const bid=async(p,team,value)=>{
      const input=p.getByLabel('Ставка команди '+fixture.teams[team].name);
      await input.fill(String(value));
      await button(input.locator('..'),'Зберегти').click();
      await seenBid(p,team,value);
    };
    const score=()=>A.evaluate(()=>App.state.teams.map(t=>t.score));
    const seed=async team=>A.evaluate(t=>act('score.adjust',{team:t,delta:50,q:App.state.arena.q}),team);
    for(const p of [A,B]) p.on('request',r=>{
      if(r.method()==='POST'&&r.url().endsWith('/api/v1/cmd')) writes.push(r.postDataJSON().op);
    });

    await phase(A,-1,'idle');assert.ok((await seed(0)).ok&&(await seed(1)).ok);
    await next(A);await checkSealed(0,'ready');
    // Authorised private GET still contains the data used to configure the
    // bid form. It does not enter the sealed host DOM or projector payload.
    for(const p of [A,B]) await p.waitForFunction(()=>{
      const s=App.state,key=scopeKey(s)+':'+s.arena.q;
      return App.questionCache[key]?.auction?.judge==='each';
    });
    const oldWire=await B.evaluate(()=>BR.cmd('reveal',{...scopeOf(App.state),text:true,answer:true}));
    assert.equal(oldWire.ok,false,'legacy command must not bypass the authoritative seal');
    assert.equal(oldWire.err,'bad_phase'); assert.equal(oldWire.status,409);
    await next(A);await checkSealed(0,'bidding');
    await bid(A,0,10);await checkSealed(0,'bidding');
    assert.equal(await B.getByLabel('При нічиї грає',{exact:true}).count(),0);
    await shot(B,'each-sealed-phone');await shot(H,'each-sealed-hall');
    await bid(B,1,10);
    await button(B,'Закрити ставки').click();
    await phase(A,0,'entry');
    assert.notEqual((await read(A)).arena.questionSealed,true);
    await A.getByText(pubText+'1',{exact:true}).waitFor();
    await H.getByText(pubText+'1',{exact:true}).waitFor();
    assert.equal((await publicState()).question?.text,pubText+'1');
    assert.equal((await publicState()).question?.answer,undefined);
    assert.ok(await A.locator('.host-answer').count());
    for(const [team,name,label,mark] of [[0,'Сонце','Вірно','correct'],[1,'Хвиля','Невірно','wrong']]){
      await button(A.getByRole('row').filter({hasText:name}),label).click();
      await A.waitForFunction(([t,m])=>!App.busy&&App.state.arena.entries.some(e=>e.team===t&&e.mark===m),[team,mark]);
    }
    await button(A,'Зафіксувати результати').click();await phase(A,0,'resolved');
    assert.deepEqual(await score(),[60,40,0]);
    await shot(H,'each-ready-hall-after-close');
    console.log('PASS blind each: private cached rules only, no text/media/answer in DOM or public, bids close reveals auto question, both verdicts and scores');

    await next(A);await checkSealed(1,'ready');await next(A);await checkSealed(1,'bidding');
    await B.getByLabel('При нічиї грає',{exact:true}).waitFor();
    await bid(A,0,10);await seenBid(B,0,10);
    await bid(B,1,12);await seenBid(A,1,12);
    await button(A,'Закрити ставки').click();await phase(B,1,'answer');
    assert.notEqual((await read(B)).arena.questionSealed,true);
    await B.getByText(pubText+'2',{exact:true}).waitFor();
    assert.equal((await publicState()).question?.text,undefined,'manual reveal remains manual after close');
    await button(B,'Показати текст').click();
    await H.getByText(pubText+'2',{exact:true}).waitFor();
    assert.equal((await publicState()).question?.answer,undefined);
    await B.locator('#dock button.ok').click();await phase(B,1,'resolved');
    assert.deepEqual(await B.evaluate(()=>App.state.teams.map(t=>t.score)),[60,52,0]);
    console.log('PASS blind winner: tie control remains available, no automatic text under manual policy, explicit reveal and winner points');

    await next(B);await phase(A,2,'ready');
    assert.notEqual((await read(A)).arena.questionSealed,true,'explicit custom open auction is not sealed');
    await H.getByText('OPEN_CUSTOM_EACH',{exact:true}).waitFor();
    assert.equal(await B.locator('.sealed-auction-note').count(),0);
    assert.ok(writes.includes('bids.close'));
    assert.deepEqual(errors,[]);
    console.log('PASS intentionally open custom each keeps its prior reveal policy');
  }catch(e){
    if(browser)for(const [i,p] of browser.contexts().flatMap(c=>c.pages()).entries()) await shot(p,'failure-'+i).catch(()=>{});
    throw e;
  }finally{if(browser)await browser.close();sim.stop();}
}
main().catch(e=>{console.error(e.stack||e);process.exitCode=1;});
