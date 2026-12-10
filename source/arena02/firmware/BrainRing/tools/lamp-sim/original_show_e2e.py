import os, subprocess, time, re, json, sys, urllib.request, shutil
from playwright.sync_api import sync_playwright
FW=sys.argv[1]; PACK=sys.argv[2]; OUT=sys.argv[3]
store='/tmp/og-store2'; shutil.rmtree(store,ignore_errors=True)
sim=subprocess.Popen([os.environ.get('BR_LAMP_SIM', '/tmp/lamp-sim'),'8098',FW+'/web/operator',FW+'/web/arena',store,FW+'/web/original'],stdout=subprocess.PIPE,text=True)
code=re.search(r'code (\d+)',sim.stdout.readline()).group(1)
B='http://127.0.0.1:8098'
def post(p,b=''): return json.loads(urllib.request.urlopen(urllib.request.Request(B+p,data=b.encode(),method='POST')).read() or b'{}')
def board(): return json.loads(urllib.request.urlopen(B+'/sim/board').read())
fails=[]
def check(c,m):
    print(('ok  ' if c else 'FAIL')+' '+m)
    if not c: fails.append(m)
try:
 with sync_playwright() as pw:
  br=pw.chromium.launch(executable_path=os.environ.get('BR_CHROMIUM')); ctx=br.new_context(viewport={'width':1440,'height':900})
  errs=[]
  op=ctx.new_page(); op.on('pageerror',lambda e:errs.append('op:'+str(e))); op.on('console',lambda m: errs.append('opc:'+m.text) if m.type=='error' else None)
  op.add_init_script("document.addEventListener('securitypolicyviolation',e=>console.error('CSPV '+e.sample+' @'+e.sourceFile+':'+e.lineNumber+' '+(e.target&&e.target.outerHTML||'').slice(0,160)))")
  assert ctx.request.post(B+'/arena/api/v2/pair', form={'code':code}, headers={'X-BrainRing':'1'}).ok
  op.goto(B+'/arena/og')
  op.set_input_files('#hfolder', PACK)
  op.click('[data-h=play]')
  for _ in range(3):
    op.click('[data-w=next]')
  op.click('[data-w=start]')
  op.wait_for_selector('#c1 .mcell')
  hall=ctx.new_page(); hall.on('pageerror',lambda e:errs.append('hall:'+str(e)))
  hall.set_viewport_size({'width':1600,'height':900})
  hall.goto(B+'/arena/og/hall'); hall.wait_for_selector('#L-title.on'); hall.wait_for_timeout(500)
  hall.screenshot(path=OUT+'/h-title.png')
  check(board()['phase']==0,'lamp in mode')
  op.click('[data-a=screen][data-s=board]'); hall.wait_for_selector('#L-board.on'); hall.wait_for_timeout(600)
  check(hall.locator('#grid .tile').count()==20,'hall board 5x4')
  hall.screenshot(path=OUT+'/h-board.png')
  op.click('.mcell[data-c="3"][data-i="1"]'); hall.wait_for_selector('#L-question.on'); hall.wait_for_timeout(500)
  check('родоводі' in hall.inner_text('#qbody'),'hall question')
  post('/sim/press','team=1'); hall.wait_for_timeout(500)
  check('фальстарт' in hall.inner_text('#strip-q').lower(),'false start tag in hall')
  op.click('[data-a=arm]'); op.wait_for_timeout(400); check(board()['phase']==2,'arm opens buttons')
  hall.wait_for_timeout(1200); hall.screenshot(path=OUT+'/h-timer.png')
  check(post('/sim/press','team=1')['result']==-1,'false starter locked')
  post('/sim/press','team=2'); hall.wait_for_timeout(1700)
  check('ТЕТЕЛЕСТАЙ' in hall.inner_text('#qfoot'),'hall buzz shows team')
  hall.screenshot(path=OUT+'/h-buzz.png'); op.screenshot(path=OUT+'/o-question.png')
  op.keyboard.press('Enter'); hall.wait_for_timeout(700)
  check('on' in hall.get_attribute('#answer','class'),'hall answer shown')
  check(op.locator('.chip.on').count()==1,'answer preselected')
  hall.screenshot(path=OUT+'/h-answer.png'); op.screenshot(path=OUT+'/o-answer.png')
  op.keyboard.press('Enter'); op.wait_for_timeout(700)
  check(board()['scores'][1]==200,'score 200 for team 2')
  check(hall.is_visible('#L-board.on'),'hall back to board')
  # double
  op.click('[data-a=menu-card][data-t="1"]'); op.click('.cardopt[data-n="3"]'); hall.wait_for_timeout(1200)
  check('ДІТИ' in hall.inner_text('#over').upper(),'hall card overlay with team')
  hall.screenshot(path=OUT+'/h-card.png')
  op.keyboard.press('Escape'); op.wait_for_timeout(300)
  op.click('.mcell[data-c="4"][data-i="0"]'); op.wait_for_timeout(300); op.click('[data-a=arm]'); post('/sim/press','team=1'); op.wait_for_timeout(500)
  op.keyboard.press('Enter'); op.wait_for_timeout(400); op.keyboard.press('Enter'); op.wait_for_timeout(600)
  check(board()['scores'][0]==200,'double: 100 -> 200')
  # guard
  op.click('[data-a=menu-card][data-t="3"]'); op.click('.cardopt[data-n="2"]'); op.click('[data-a=card][data-target="4"]'); op.wait_for_timeout(300); op.keyboard.press('Escape')
  for k,(c,i) in enumerate([(4,1),(4,2),(4,3)]):
    op.click(f'.mcell[data-c="{c}"][data-i="{i}"]'); op.wait_for_timeout(300); op.click('[data-a=arm]'); op.wait_for_timeout(200)
    r=post('/sim/press','team=4')['result']; check(r==(-1 if k<2 else 1),'guard question %d -> %d'%(k+1,r))
    op.click('[data-a=back] >> nth=0'); op.wait_for_timeout(300)
  # shop
  op.click('[data-a=shop][data-t="2"]'); op.wait_for_timeout(500); check(board()['scores'][1]==-100,'shop -300')
  # chart
  op.click('[data-a=scores]'); hall.wait_for_timeout(2600); check(hall.locator('#L-chart .v').first.inner_text()=='200','hall chart')
  hall.screenshot(path=OUT+'/h-chart.png'); op.click('[data-a=scores]')
  # auction
  op.click('[data-a=page][data-p="1"]'); op.wait_for_timeout(300)
  op.click('.mcell[data-c="9"][data-i="0"]'); hall.wait_for_timeout(800); check('АУКЦІОН' in hall.inner_text('#over').upper(),'auction intro'); hall.screenshot(path=OUT+'/h-auction.png')
  op.click('.mcell[data-c="9"][data-i="0"]'); op.wait_for_timeout(300)
  op.fill('[data-bet="1"]','150'); op.dispatch_event('[data-bet="1"]','change'); hall.wait_for_timeout(800)
  check('прийнято' in hall.inner_text('#L-stakes'),'hall stake accepted')
  op.click('[data-a=startQuestion]'); op.wait_for_timeout(400); op.click('[data-a=reveal]'); op.wait_for_timeout(300)
  op.click('[data-a=res][data-t="1"][data-v="1"]'); op.click('[data-a=score]'); op.wait_for_timeout(600)
  check(board()['scores'][0]==350,'auction +150')
  # present
  op.click('[data-a=menu-present]'); op.click('[data-a=presentAll]'); hall.wait_for_timeout(900); hall.screenshot(path=OUT+'/h-teams.png')
  op.click('[data-a=present][data-t="2"]'); hall.wait_for_timeout(900); hall.screenshot(path=OUT+'/h-team.png')
  # finale
  op.click('[data-a=finale]'); op.click('[data-a=finaleRun]'); hall.wait_for_timeout(14500)
  check('ДІТИ' in hall.inner_text('#winner').upper(),'finale winner')
  hall.screenshot(path=OUT+'/h-finale.png')
  op.click('[data-a=screen][data-s=board]'); op.wait_for_timeout(500); op.screenshot(path=OUT+'/o-board.png')
  used=op.evaluate('1')
  post('/sim/reboot'); op.close()
  op2=ctx.new_page(); op2.on('pageerror',lambda e:errs.append('op2:'+str(e)))
  assert ctx.request.post(B+'/arena/api/v2/pair', form={'code':code}, headers={'X-BrainRing':'1'}).ok
  op2.goto(B+'/arena/og'); op2.wait_for_selector('#c1 .mcell')
  op2.wait_for_selector('#c1 .mcell'); op2.wait_for_timeout(600)
  check(op2.locator('.mcell.used').count()==1,'restored round 2 used cells')
  op2.click('[data-a=page][data-p="0"]'); op2.wait_for_timeout(300)
  check(op2.locator('.mcell.used').count()==5,'restored round 1 used cells: %d'%op2.locator('.mcell.used').count())
  check(board()['scores'][:4]==[350,-100,0,0],'scores kept %s'%board()['scores'])
  print('\n'.join(e[:300] for e in errs if 'CSPV' in e)); check(not [e for e in errs if 'favicon' not in e and '401' not in e],'no errors: '+' | '.join(e[:200] for e in errs[:3]))
  br.close()
finally: sim.terminate()
print('FAILED %d'%len(fails) if fails else 'ALL PASS')
raise SystemExit(bool(fails))
