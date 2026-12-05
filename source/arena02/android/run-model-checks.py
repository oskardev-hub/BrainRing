from pathlib import Path
import subprocess,re,os,json
r=Path(__file__).resolve().parent;b=r/'build/model-classes';b.mkdir(parents=True,exist_ok=True);jar=Path(os.environ.get('BR_TEST_DEPS',str(r/'test-deps')))/'android-all-15-robolectric-12650502.jar';src=r/'src/com/quizbuzzer/kolyademo'
cpjar=os.pathsep.join(['/home/ubuntu/projects/keyora-pocket/tools/json.jar',str(jar)])
files=[p for p in src.glob('*.java') if not re.search(r'import android\.(app|widget|view|graphics|media|net)',p.read_text()) and p.stem not in ['SoundImport','UiSpacing','GameRepository'] and 'MainActivity' not in p.read_text()]
fakes=list((r/'test-ble-fakes').rglob('*.java'));tests=list((r/'test').glob('*.java'))
fixtures=r/'build/model-protocols';fixtures.mkdir(exist_ok=True)
for name in ['WirelessScreen','TeamExtension']:
 text=(src/(name+'.java')).read_text();start=text.index('static boolean response');pos=text.index('{',start);level=1;end=pos+1
 while level:
  if text[end]=='{':level+=1
  elif text[end]=='}':level-=1
  end+=1
 target=fixtures/(name+'.java');target.write_text('package com.quizbuzzer.kolyademo; final class '+name+'{'+text[start:end]+'}');files.append(target)
subprocess.run(['java','com.sun.tools.javac.Main','-encoding','UTF-8','-cp',cpjar,'-d',str(b),*map(str,fakes+files+tests)],check=True)
fact_fixture=fixtures/'managed-facts.hex'
fact_bin=fixtures/'managed-fact-fixture'
subprocess.run(['g++','-std=c++11','-O2',str(r.parent/'firmware/BrainRing/tests/managed_fact_fixture.cpp'),'-o',str(fact_bin)],check=True)
fact_fixture.write_bytes(subprocess.check_output([str(fact_bin)]))
round_commands=fixtures/'managed-round-commands.hex'
round_acks=fixtures/'managed-round-acks.hex'
round_exec=fixtures/'managed-round-executor'
round_java=['java','-cp',str(b)+os.pathsep+cpjar,'com.quizbuzzer.kolyademo.RoundWireTest']
round_commands.write_bytes(subprocess.check_output(round_java+['emit']))
assert round_commands.read_bytes()==(r.parent/'contracts/managed-round-golden.hex').read_bytes()
subprocess.run(['g++','-std=c++11','-O2',str(r.parent/'firmware/BrainRing/tests/managed_round_executor_test.cpp'),'-o',str(round_exec)],check=True)
round_acks.write_bytes(subprocess.check_output([str(round_exec),str(round_commands)]))
results=[]
for p in tests:
 s=p.read_text()
 if 'static void main' not in s or p.stem=='LightFrames':continue
 pkg=re.search(r'package\s+([\w.]+)\s*;',s);name=(pkg[1]+'.' if pkg else '')+p.stem
 q=subprocess.run(['java','-cp',str(b)+os.pathsep+cpjar,name]+([str(r.parent/'contracts/managed-v2-golden.hex')] if p.stem=='ManagedWireTest' else [str(fact_fixture)] if p.stem=='HardwareFactStreamTest' else [str(round_acks)] if p.stem=='RoundWireTest' else []),capture_output=True,text=True)
 print(name,'EXIT',q.returncode,flush=True);print(q.stdout[-1200:],flush=True)
 if q.returncode:print(q.stderr[-3000:],flush=True)
 results.append({'test':name,'exit':q.returncode})
(r/'build/model-results.json').write_text(json.dumps(results,indent=2));assert all(x['exit']==0 for x in results)
print('ALL_MODEL_PROGRAMS_PASSED',len(results),flush=True)
