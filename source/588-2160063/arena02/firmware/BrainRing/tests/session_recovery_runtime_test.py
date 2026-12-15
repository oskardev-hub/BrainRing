"""Tournament commit boundaries through the real settings worker (UBSan)."""
from pathlib import Path
import ast
import subprocess
import tempfile

here=Path(__file__).resolve().parent
runtime=here.parent/'src/runtime'
fixture_tree=ast.parse((here/'classic_recovery_runtime_test.py').read_text())
fakes=next(ast.literal_eval(n.value) for n in fixture_tree.body
           if isinstance(n,ast.Assign) and any(isinstance(t,ast.Name) and t.id=='fakes' for t in n.targets))
implementation='\n'.join(line for line in (runtime/'SettingsRuntime.cpp').read_text().splitlines()
                         if not line.startswith('#include'))
cases=r'''
using namespace BrainRingRuntime;
uint32_t randomWord(){return 7;}
void commit(){
  serviceSettings(true);assert(scheduled);scheduled=false;runSettingsWork();serviceSettings(true);
}
void boot(){
  work.retire();scheduled=false;pendingAck=false;core=ControllerCore();arena=Arena::Game();
  core.lamp.mode=true;restoreClassicProgress(clockMs);restoreArenaProgress(clockMs);
  core.lamp.mode=false;
}
void command(Arena::Op op,const Arena::Args &a=Arena::Args()){
  assert(Arena::command(arena,core,op,a,clockMs,randomWord)==Arena::Res::Accepted);
  ++arena.rev;arenaDirty=true;
}
int main(){
  blePeer.connect(1);restoreClassicProgress(clockMs);core.lamp.mode=false;
  command(Arena::Op::Enter);command(Arena::Op::Start);
  Arena::Args pick;pick.cat=1;pick.cell=0;command(Arena::Op::Pick,pick);
  commit();
  assert(core.scores[0]==0&&arena.stage==Arena::Live);
  // A verdict is deliberately NOT synchronised by the fake ingress. The
  // production worker must close/award the Arena operation before snapshot.
  assert(core.button(false,++clockMs)==3);assert(core.press(0,++clockMs)==1);
  assert(core.button(false,++clockMs)==6);
  assert(core.scores[0]==0&&arena.stage==Arena::Live);
  serviceSettings(true);assert(scheduled&&core.scores[0]==100&&arena.stage==Arena::Done);
  failNvs=failFiles=true;scheduled=false;runSettingsWork();serviceSettings(true);
  assert(work.phase==SettingsWork::Idle);
  boot();assert(core.scores[0]==0&&core.scoreJournal.count==0&&arena.stage==Arena::Live);
  // Previous complete generation is playable; no stale+100 undo survives.
  assert(!core.undoLastScore(++clockMs));
  failNvs=false;failFiles=true;clockMs+=2000;
  assert(core.button(false,++clockMs)==3);assert(core.press(0,++clockMs)==1);
  assert(core.button(false,++clockMs)==6);commit();
  boot();assert(core.scores[0]==100&&arena.stage==Arena::Done);
  assert(core.scoreJournal.count==1&&core.scoreJournal.entries[0].delta==100);
  // The real name-packet path must retain the journal. Only the settings dirty
  // bit changes; snapshot still includes fresh Arena roster and all scores.
  uint8_t rename[20]={0x4e,4};rename[2]=0;rename[3]=0;rename[4]=6;
  memcpy(rename+5,"Renamed",6);rename[17]=20;ControllerCore::checksum(rename);
  core.remoteEnabled=true;
  assert(core.accept(rename,sizeof(rename),++clockMs));
  assert(!strcmp(core.teamNames[0],"Rename")&&core.scoreJournal.count==1);
  failFiles=false;commit();boot();
  assert(!strcmp(core.teamNames[0],"Rename")&&core.scores[0]==100&&arena.stage==Arena::Done);
  assert(core.scoreJournal.count==1&&core.undoLastScore(++clockMs)&&core.scores[0]==0);
  puts("PASS real worker: unsynchronised BLE verdict, interrupted full commit, NVS-only reboot, rename+Arena+undo");
}
'''
with tempfile.TemporaryDirectory() as directory:
    source=Path(directory)/'session_runtime.cpp';binary=Path(directory)/'session_runtime'
    source.write_text(fakes+implementation+cases)
    subprocess.run(['g++','-std=c++17','-O1','-fsanitize=undefined','-I'+str(runtime),str(source),'-o',str(binary)],check=True)
    subprocess.run([str(binary)],check=True)
