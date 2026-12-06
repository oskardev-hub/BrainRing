#pragma once
static const char ARENA_PUBLIC_PAGE[] PROGMEM = R"ARENAHTML(<!doctype html>
<html lang="uk">
<head>
<meta charset="utf-8">
<meta name="viewport" content="width=device-width, initial-scale=1">
<title>BrainRing Arena | Екран гри</title>
<style>
*{box-sizing:border-box}body{margin:0;background:#0b1020;color:#edf3ff;font:18px system-ui,sans-serif;min-height:100vh;display:flex;flex-direction:column;padding:clamp(20px,4vw,70px)}
header{display:flex;justify-content:space-between;align-items:center;gap:20px}header strong{letter-spacing:.12em}button{background:#1c2840;color:inherit;border:1px solid #475671;border-radius:12px;padding:12px 18px;font:inherit;cursor:pointer}
main{flex:1;display:grid;align-content:center;text-align:center;gap:18px}#phase{font-size:clamp(28px,5vw,76px);margin:0}#timer{font-size:clamp(64px,15vw,220px);font-variant-numeric:tabular-nums;font-weight:750;line-height:1;color:#7cc7ff}#question,#team{font-size:clamp(20px,3vw,50px);color:#b9c9e3}#scores{display:grid;grid-template-columns:repeat(auto-fit,minmax(140px,1fr));gap:12px;max-height:52vh;overflow:auto}.score{padding:16px;border:1px solid #354563;border-radius:14px;background:#16213a}.score b{display:block;font-size:36px;margin-top:8px}footer{color:#a9b6d0;font-size:15px;margin-top:20px}
</style>
</head>
<body>
<header><strong>BRAINRING ARENA</strong><button id="fullscreen" type="button">На весь екран</button></header>
<main><div id="question"></div><h1 id="phase">Підключення…</h1><div id="timer"></div><div id="team"></div><div id="scores"></div></main>
<footer id="status" role="status">Публічний екран · очікування контролера</footer>
<script>
function decodePublic(text) {
  if (!/^[0-9a-f]{256}$/.test(text)) throw Error('frame');
  const bytes = Uint8Array.from(text.match(/../g), x => parseInt(x,16));
  const pages = [bytes.subarray(0,64), bytes.subarray(64)];
  const views = pages.map(p => new DataView(p.buffer,p.byteOffset,p.byteLength));
  for (let i=0;i<2;i++) {
    const p=pages[i], v=views[i];
    if (String.fromCharCode(...p.subarray(0,8))!=='BRPUB001' ||
        p[8]!==2 || p[9]!==1 || p[10]!==i || (p[11]&~3) ||
        v.getUint32(12,true)!==1 || !v.getUint32(16,true) ||
        p.reduce((a,b)=>a^b,0)) throw Error('header');
  }
  const p=pages[0], q=pages[1], v=views[0];
  for(let i=11;i<=30;i++) if(p[i]!==q[i]) throw Error('mixed pages');
  const active=!!(p[11]&1), revealed=!!(p[11]&2);
  if (revealed && (!active || p[26]!==7)) throw Error('disclosure');
  if (!revealed && pages.some(x=>x.subarray(31,63).some(Boolean))) throw Error('hidden scores');
  if ((!active && p.subarray(20,63).some(Boolean)) ||
      (active && (!p[30] || p[30]>32 || p[27]>p[30]))) throw Error('state');
  const scores=revealed?Array.from({length:p[30]},(_,i)=>views[i>>4].getInt16(31+2*(i%16),true)):[];
  return {active,revealed,boot:v.getUint32(16,true),revision:v.getUint32(20,true),
    question:v.getUint16(24,true),phase:p[26],team:p[27],
    remainingMs:v.getUint16(28,true)*100,scores};
}
// UI follows the authoritative snapshot; no local scoring or game mutations.
const byId=id=>document.getElementById(id);
const phases={0:'Читання питання',2:'Час!',3:'Відповідь',4:'Підсумок питання',6:'Час вичерпано',7:'Підсумок гри'};
function blank(message) {
  byId('phase').textContent=message;
  for(const id of ['question','timer','team']) byId(id).textContent='';
  byId('scores').replaceChildren();
}
function render(s) {
  byId('status').textContent='Публічний екран · зв’язок з контролером';
  if(!s.active){blank('Очікування гри');return;}
  byId('question').textContent='Питання '+s.question;
  byId('phase').textContent=phases[s.phase]||'Гра триває';
  byId('timer').textContent=(s.phase===2||s.phase===3)&&s.remainingMs?Math.ceil(s.remainingMs/1000):'';
  byId('team').textContent=s.team?'Команда '+s.team:'';
  const scores=byId('scores');
  scores.replaceChildren(...s.scores.map((n,i)=>{
    const card=document.createElement('div');card.className='score';
    card.append('Команда '+(i+1));const b=document.createElement('b');b.textContent=n;card.append(b);return card;
  }));
}
let previous=null;
async function poll(){
  const controller=new AbortController(), timeout=setTimeout(()=>controller.abort(),1000);
  try {
    const response=await fetch('/arena/api/v1/public',{cache:'no-store',signal:controller.signal});
    if(!response.ok)throw Error('offline');
    const state=decodePublic(await response.text());
    if(previous&&state.active&&previous.active&&state.boot===previous.boot&&
       ((state.revision-previous.revision)|0)<0)throw Error('stale');
    previous=state;render(state);
  }catch(e){
    previous=null;blank('Зв’язок втрачено');
    byId('status').textContent='Очікування відновлення зв’язку';
  }finally{clearTimeout(timeout);setTimeout(poll,250);}
}
byId('fullscreen').addEventListener('click',async()=>{
  try{if(document.fullscreenElement)await document.exitFullscreen();else await document.documentElement.requestFullscreen();}catch(e){}
});
poll();
</script>
</body>
</html>)ARENAHTML";
