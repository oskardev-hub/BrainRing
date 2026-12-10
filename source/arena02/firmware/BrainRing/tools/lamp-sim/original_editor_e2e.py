import os, subprocess,re,json,sys,urllib.request,shutil
from playwright.sync_api import sync_playwright
FW=sys.argv[1];PACK=sys.argv[2];OUT=sys.argv[3]
shutil.rmtree('/tmp/og-ed',ignore_errors=True)
sim=subprocess.Popen([os.environ.get('BR_LAMP_SIM', '/tmp/lamp-sim'),'8097',FW+'/web/operator',FW+'/web/arena','/tmp/og-ed',FW+'/web/original'],stdout=subprocess.PIPE,text=True)
code=re.search(r'code (\d+)',sim.stdout.readline()).group(1);B='http://127.0.0.1:8097'
fails=[]
def check(c,m):
    print(('ok  ' if c else 'FAIL')+' '+m)
    if not c: fails.append(m)
try:
 with sync_playwright() as pw:
  br=pw.chromium.launch(executable_path=os.environ.get('BR_CHROMIUM'));ctx=br.new_context(viewport={'width':1440,'height':900});errs=[]
  op=ctx.new_page();op.on('pageerror',lambda e:errs.append(str(e)))
  assert ctx.request.post(B+'/arena/api/v2/pair', form={'code':code}, headers={'X-BrainRing':'1'}).ok
  op.goto(B+'/arena/og')
  op.set_input_files('#hfolder', PACK)
  op.click('[data-h=play]')
  for _ in range(3):
    op.click('[data-w=next]')
  op.click('[data-w=start]')
  op.wait_for_selector('#c1 .mcell')
  hall=ctx.new_page();hall.on('pageerror',lambda e:errs.append('hall '+str(e)));hall.set_viewport_size({'width':1600,'height':900})
  hall.goto(B+'/arena/og/hall');hall.wait_for_selector('#L-title.on')
  op.click('[data-a=screen][data-s=board]');hall.wait_for_selector('#L-board.on')
  op.click('[data-a=editor]');op.wait_for_selector('.ed')
  op.fill('[data-p=title]','Моя Арена');op.wait_for_timeout(300)
  op.click('[data-ea=tab][data-k=cats]');op.click('[data-ea=cat][data-i="3"]')
  op.fill('[data-p="cats.3.name"]','ЦИФРИ');op.fill('[data-p="cats.3.qs.1.q"]','Нове питання?');op.fill('[data-p="cats.3.qs.1.a"]','Нова відповідь');op.wait_for_timeout(900)
  op.screenshot(path=OUT+'/ed-cats.png')
  check('Збережено' in op.inner_text('#edstatus'),'saved')
  hall.wait_for_timeout(800);check('ЦИФРИ' in hall.inner_text('#grid').upper(),'hall sees renamed category')
  check('Моя Арена'.upper() in hall.inner_text('#brand').upper(),'hall sees new title')
  op.click('[data-ea=addCat]');op.wait_for_timeout(300);check(op.locator('.ecat').count()==11,'category added')
  op.click('[data-ea=tab][data-k=teams]');op.fill('[data-p="teams.0.name"]','Громовці');op.click('[data-ea=addMember]');op.wait_for_timeout(200)
  op.locator('.pick input[type=text]').last.fill('Новий гравець');op.wait_for_timeout(600)
  op.screenshot(path=OUT+'/ed-teams.png')
  op.click('[data-ea=tab][data-k=cats]');op.click('[data-ea=cat][data-i="0"]');op.screenshot(path=OUT+'/ed-clues.png')
  op.click('[data-ea=back]');op.wait_for_selector('#c1 .mcell')
  check(op.locator('.mcat').nth(3).inner_text().upper()=='ЦИФРИ','operator board updated')
  op.click('.mcell[data-c="3"][data-i="1"]');hall.wait_for_timeout(700)
  check('Нове питання' in hall.inner_text('#qbody'),'hall shows edited question')
  check('Нова відповідь' in op.inner_text('.qa'),'operator shows edited answer')
  op.click('[data-a=arm]');op.wait_for_timeout(200);check(op.locator('[data-a=arm]').count()==0,'buttons still work after editor (no double handlers)')
  op.reload();op.wait_for_selector('#c1 .mcell');check(op.locator('.mcat').nth(3).inner_text().upper()=='ЦИФРИ','edits survive reload')
  check(not [e for e in errs],'no errors %s'%errs[:3])
  br.close()
finally: sim.terminate()
print('FAILED %d'%len(fails) if fails else 'ALL PASS')
raise SystemExit(bool(fails))
