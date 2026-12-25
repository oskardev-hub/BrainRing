"""Drive the real scenario adapter and settings worker together across boots.

The classic fixture supplies in-memory flash/NVS and the task scheduler. Only
the hardware adapter, device authorization and digest primitive are stand-ins.
"""
import argparse
import ast
from pathlib import Path
import subprocess
import tempfile

here = Path(__file__).resolve().parent
runtime = here.parent / "src/runtime"
tree = ast.parse((here / "classic_recovery_runtime_test.py").read_text())
fakes = next(ast.literal_eval(n.value) for n in tree.body if isinstance(n, ast.Assign)
             and any(isinstance(t, ast.Name) and t.id == "fakes" for t in n.targets))
# The classic harness accepts ACKs only. Both ACKs and team frames now
# carry a session epoch on the same production notifyFrame signature.
assert fakes.count('bool notifyFrame(')==1
fakes = fakes.replace('bool notifyFrame(', 'bool notifyAck(')
# The adapter under test brings the real phone lane.
assert fakes.count('bool phoneWorkBusy(){return false;}')==1
fakes = fakes.replace('bool phoneWorkBusy(){return false;}', 'bool phoneWorkBusy();')
adapter = (runtime / "ScenarioRuntime.cpp").read_text()
adapter = adapter[adapter.index("uint8_t scenarioMigrateLegacyOriginal()"):]
# Hardware-only partition adapter: no inactive slot on this simulated device.
adapter = adapter[:adapter.index("class IdleSlot:")] + """
struct IdleSlot:Scenario::ShelfFlash {
 size_t size()override{return 0;}
 bool read(size_t,void*,size_t)override{return false;}
 bool write(size_t,const void*,size_t)override{return false;}
 bool erase(size_t,size_t)override{return false;}
 bool digest(size_t,size_t,uint8_t*)override{return false;}
} idleSlot;
TaskMemory::Object<Scenario::MediaShelf> shelf;
const char *shelfBlocked(bool){return "unconfirmed";}
""" + adapter[adapter.index("bool takeGame("):]
worker = "\n".join(line for line in (runtime / "SettingsRuntime.cpp").read_text().splitlines()
                   if not line.startswith("#include"))
teams = (runtime / "TeamRuntime.cpp").read_text().replace('#include "RuntimeContext.h"', '')
state = (runtime / "RuntimeState.cpp").read_text()
start = state.index("void enterQuiz(uint32_t now) {")
enter = state[start:state.index("\n}\n", start) + 3]

platform = r'''
#define BR_SCENARIO_INTEGRATION
#include "ScenarioRuntime.h"
#include "ScopedBle.h"
#include "PhoneGame.h"
#include "SettingsWork.h"
#include "../arena/MediaShelf.h"
#include "../arena/ScenarioHostGesture.h"
#include <cassert>
using TickType_t=unsigned;
constexpr int lock=1, portMAX_DELAY=0, pdTRUE=1;
using SemaphoreHandle_t=int;
bool held[5]={}, busyFlash=false;
int pdMS_TO_TICKS(int v){return v;}
int xSemaphoreCreateMutex(){static int next=2;return next++;}
int xSemaphoreTake(int m,unsigned){
  if(m==2&&busyFlash)return 0;
  assert(!held[m]&&!(m==2&&held[1]));held[m]=true;return pdTRUE;
}
void xSemaphoreGive(int m){assert(held[m]);held[m]=false;}
void vTaskDelay(int){}
uint32_t esp_random(){static uint32_t n=100;return n+=2;}
bool quizFilesystemReady(){return true;}
int mbedtls_sha256_ret(const uint8_t *p,size_t n,uint8_t *out,int){
  for(unsigned i=0;i<8;++i)ScoreJournal::put(out+4*i,SettingsRecord::crc(p,n,i),4);
  return 0;
}
'''
stubs = r'''
namespace BrainRingRuntime {
bool notifyFrame(const uint8_t *,size_t,uint32_t epoch=UINT32_MAX);
CompleteFiles &scenarioFiles=completeFiles;
int scenarioFilesLock=0,scenarioTurnLock=0;
constexpr size_t SettingsStorageReserveEntries=128;size_t nvsAvailable=500;unsigned nvsReclaims=0;
size_t settingsStorageAvailable(){return nvsAvailable;}
void settingsStorageReclaim(){++nvsReclaims;nvsAvailable=500;}
bool suiteActive(){return false;}
bool managedBusy(){return false;}
bool operatorFixedArenaActive(){return Arena::active(arena);}
bool canStartScenarioRoster(unsigned){return true;}
bool canResizeTeams(unsigned){return true;}
bool accessBusy=false;
bool operatorAuthorizedDevice(const char *,OperatorWeb::Peer,uint32_t &device){device=accessBusy?0:11;return !accessBusy;}
void wirelessTouched(){}
struct ButtonHealth {uint8_t role;bool linked,sleeping;int8_t percent;};
ButtonHealth fakeButtons[3]={{0,true,false,80},{1,false,true,-1},{0,false,false,20}};
unsigned buttonHealth(ButtonHealth *out,unsigned capacity,uint32_t){assert(capacity>=3);std::copy(fakeButtons,fakeButtons+3,out);return 3;}
uint8_t inputSourceMode(){return 2;}
bool phoneScheduled=false,phoneQueue=true;
bool schedulePhoneWork(){if(!phoneQueue)return false;assert(!phoneScheduled);phoneScheduled=true;return true;}
'''
roster = r'''
namespace BrainRingRuntime {
bool tx=true;
void teamRuntime(uint32_t);
FILE *capture=nullptr;
uint8_t expectedOwner=0;
uint32_t emitted=0;
bool notifyFrame(const uint8_t *p,size_t n,uint32_t epoch){
  if(n==4)return notifyAck(p,n,epoch);
  if(epoch!=UINT32_MAX&&epoch!=blePeer.epoch)return false;
  assert(n==20);
  if(capture){assert(fwrite(p,1,n,capture)==n);return true;}
  if(p[0]!=0x70)return true;
  uint8_t sum=0;for(unsigned i=0;i<n;++i)sum^=p[i];assert(!sum);
  uint8_t scoped[20];ScopedBle::snapshot(core,scoped,clockMs);
  assert((p[4]&0xf0)==expectedOwner&&p[12]==scoped[1]&&p[13]==(scoped[2]&7));
  assert(p[2]<4&&bool(p[4]&2)==bool(scoped[4]&(1u<<p[2])));
  emitted|=1u<<p[2];return true;
}
// Output is consumed by scripts/journey/ble_restore_replay.py. The transport
// is a file; scores, scoped status, roster, names and settings are production.
void captureFrames(const char *path){
  assert(core.remoteEnabled&&connected&&statusSubscribed);
  capture=fopen(path,"wb");assert(capture);
  uint8_t p[20];
  for(uint8_t kind:{0x46,0x47,0x53}){
    ScopedBle::config(core,kind,p,sessionRecoveryBlockedLocked());notifyFrame(p,20);
  }
  for(unsigned i=0;i<100;++i){
    if(i%5==0){
      ScopedBle::snapshot(core,p,clockMs);notifyFrame(p,20);
      core.config(0x73,p);notifyFrame(p,20);
    }
    teamRuntime(clockMs+=100);
  }
  assert(!fclose(capture));capture=nullptr;
}
void checkRoster(uint8_t owner){
  uint8_t status[20],legacy[20],scores[20];
  ScopedBle::snapshot(core,status,clockMs);
  core.config(0x53,legacy);ScopedBle::config(core,0x53,scores,sessionRecoveryBlockedLocked());
  if(owner==0xc0){
    uint8_t sum=0;for(const auto byte:scores)sum^=byte;
    assert(!sum&&!memcmp(legacy,scores,12)&&scores[12]==owner&&scores[13]==status[1]);
    assert(scores[14]==7&&scores[14]==(status[2]&7)&&!memcmp(scores+15,status+16,4));
    assert(!memcmp(scores+10,status+14,2));
  }else{
    assert(!memcmp(legacy,scores,20));
    for(unsigned i=12;i<=18;++i)assert(scores[i]==0);
  }
  // The four-team fixture receives continuous status and per-team notifications.
  // A Classic eligibility bit between paused snapshots would make a tile blink.
  bool enabled=core.remoteEnabled,dirty=core.dirty;
  if(owner!=0xc0){core.remoteEnabled=true;core.dirty=false;}
  expectedOwner=owner;emitted=0;
  static uint32_t now=0;
  for(unsigned i=0;i<100;++i)teamRuntime(now+=100);
  assert(emitted==15);core.remoteEnabled=enabled;core.dirty=dirty;
}
}
'''
cases = r'''
using namespace BrainRingRuntime;
void boot(){
  assert(!scheduled&&!held[1]&&!held[2]);work.retire();
  scenario.reset();core=ControllerCore();arena=Arena::Game();core.lamp.mode=true;clockMs=5;
  scenarioBegin();restoreClassicProgress(clockMs);restoreArenaProgress(clockMs);enterQuiz(clockMs);
}
void commit(){
  serviceSettings(true);assert(scheduled);scheduled=false;
  runSettingsWork();serviceSettings(true);assert(work.phase==SettingsWork::Idle);
  assert(scenario->storageOK);
}
Scenario::Document request(const char *cmd=nullptr){
  static unsigned n=0;
  Scenario::Request r;r.now=++clockMs;r.route=cmd?"cmd":"state";std::string body;
  if(cmd){
    const auto before=request();r.now=++clockMs;
    StaticJsonDocument<2048> d;assert(!deserializeJson(d,cmd));
    d["cid"]="host";d["n"]=++n;d["boot"]=scenario->boot;
    d["session"]=scenarioSessionLocked();d["expectedRev"]=before["rev"];
    serializeJson(d,body);r.method="POST";r.body=body.data();r.length=body.size();
  }
  auto out=scenarioWeb(r,"",true,OperatorWeb::Peer(),nullptr,nullptr);
  Scenario::Document result(64*1024);assert(!deserializeJson(result,out.text()));return result;
}
void ok(const char *cmd){auto result=request(cmd);if(result["ok"]!=true){fprintf(stderr,"rejected %s: %s\n",cmd,result["err"]|"");abort();}}
// The phone's lane exactly as SuiteUpdate drives it: ask, let the worker run, read.
struct Phone {uint8_t code,state,result;uint32_t session;};
Phone phone(uint8_t action,uint32_t session=0,uint8_t team=0,uint8_t on=0){
  uint8_t ask[7]={action};memcpy(ask+1,&session,4);ask[5]=team;ask[6]=on;
  uint8_t b[20]={};const uint8_t code=phoneGame(ask,7);phoneGameStatus(b);
  if(!code&&action){
    assert(phoneWorkBusy()&&sharedWorkBusy()&&(b[19]&PhoneGame::Working)&&phoneScheduled);
    assert(phoneGame(ask,7)==11); // one at a time
    serviceSettings(true);assert(!scheduled); // a save waits for the action
    phoneScheduled=false;runPhoneWork();assert(!phoneWorkBusy());phoneGameStatus(b);
  }
  uint32_t now=0;memcpy(&now,b+9,4);return {code,b[19],b[8],now};
}
void phoneLane(){
  const uint8_t shortAsk[3]={};assert(phoneGame(shortAsk,3)==2);
  assert(phone(PhoneGame::Report).state==PhoneGame::None&&phone(PhoneGame::Finish,5).code==12);
  ok(R"({"op":"session.start","scenario":"demo","epoch":9,"rehearsal":false})");commit();
  const uint32_t id=scenarioSessionLocked();
  auto seen=phone(PhoneGame::Report);assert(seen.state==PhoneGame::Running&&seen.session==id);
  assert(phone(PhoneGame::Finish,id+2).code==12&&scenario->game->state==Scenario::Running);
  // Teams change during a game, but not while the buttons are open.
  const unsigned teams=core.teamCount;
  assert(phone(PhoneGame::TeamActive,id,1,0).result==PhoneGame::Done&&!(core.activeMask&2));
  assert(phone(PhoneGame::TeamActive,id,1,1).result==PhoneGame::Done&&(core.activeMask&2));
  assert(phone(PhoneGame::TeamActive,id,31,1).result!=PhoneGame::Done);
  assert(phone(PhoneGame::TeamAdd,id).result==PhoneGame::Done&&core.teamCount==teams+1);
  assert(!strcmp(core.teamNames[teams],("Команда "+std::to_string(teams+1)).c_str()));
  ok(R"({"op":"next"})");ok(R"({"op":"next"})");
  assert(scenario->game->phase==Scenario::Open);
  assert(phone(PhoneGame::TeamActive,id,1,0).result==PhoneGame::Refused&&(core.activeMask&2));
  ok(R"({"op":"score.adjust","team":0,"delta":70,"q":-1})");
  // Files busy: nothing is lost, the phone simply asks again.
  phoneQueue=false;assert(phone(PhoneGame::Finish,id).code==11&&!phoneWorkBusy());phoneQueue=true;
  seen=phone(PhoneGame::Finish,id);
  assert(seen.result==PhoneGame::Done&&seen.state==PhoneGame::Saving&&core.scores[0]==70);
  assert(phone(PhoneGame::Close,id).code==11&&scenarioSessionLocked()==id); // result not in flash yet
  commit();assert(phone(PhoneGame::Report).state==PhoneGame::Finished);
  busyFlash=true;assert(phone(PhoneGame::Close,id).result==PhoneGame::Failed&&scenarioSessionLocked()==id);busyFlash=false;
  seen=phone(PhoneGame::Close,id);
  assert(seen.result==PhoneGame::Done&&seen.state==PhoneGame::None&&!seen.session&&!scenarioActiveLocked());
  assert(completeFiles.exists(Scenario::summaryPath(id))&&core.scores[0]==70);
  assert(phone(PhoneGame::Close,id).code==12);commit();
}
int main(int argc,char **argv){
  const char source[]=R"({"format":"brainring.arena","version":1,"id":"demo","title":"Round","rules":{"answerSeconds":5},"blocks":[{"id":"main","questions":[{"id":"one","price":10}]}]})";
  assert(completeFiles.write(Scenario::packagePath("demo"),source,sizeof(source)-1));
  boot();assert(scenarioTeamFlagsLocked()==0x80);
  arena.stage=Arena::Final;assert(scenarioTeamFlagsLocked()==0xa0);arena.stage=Arena::Off;
  ok(R"({"op":"session.start","scenario":"demo","epoch":10,"rehearsal":false})");
  { // Button status reaches the console without a game revision, and only then.
    assert(!request()["hardware"]["sig"].is<unsigned>());
    scenarioHardware(clockMs);auto full=request();
    auto rows=full["hardware"]["buttons"].as<JsonArray>();
    assert(full["hardware"]["input"]==2&&rows.size()==2&&rows[0][0]==0&&rows[0][1]==3&&rows[0][2]==80&&rows[1][0]==1&&rows[1][1]==2&&rows[1].size()==2);
    auto poll=[&](uint32_t sig){
      Scenario::Request r;r.now=++clockMs;r.route="state";
      const std::string query="rev="+std::to_string(full["rev"].as<unsigned>())+"&boot="+std::to_string(scenario->boot)+"&hw="+std::to_string(sig);
      r.query=query.c_str();return scenarioWeb(r,"",true,OperatorWeb::Peer(),nullptr,nullptr);
    };
    const uint32_t sig=full["hardware"]["sig"];
    assert(strstr(poll(sig).text(),"\"same\":true"));
    fakeButtons[0].linked=false;scenarioHardware(clockMs+=600);
    assert(!strstr(poll(sig).text(),"\"same\":true"));fakeButtons[0].linked=true;scenarioHardware(clockMs+=600);
    // A busy access lock is a retry, never "log in again". The hall needs no login.
    accessBusy=true;assert(poll(sig).status==503);
    Scenario::Request hall;hall.now=++clockMs;hall.route="public";
    assert(scenarioWeb(hall,"",false,OperatorWeb::Peer(),nullptr,nullptr).status==200);accessBusy=false;
  }
  { // While a save holds the files, screens and presses go on; only work that
    // needs the files itself waits. All of them got "busy" before 2160073.
    auto call=[&](const char *method,const char *route,std::string body){
      Scenario::Request r;r.now=++clockMs;r.method=method;r.route=route;r.body=&body[0];r.length=body.size();
      return scenarioWeb(r,"",true,OperatorWeb::Peer(),nullptr,nullptr);
    };
    busyFlash=true;
    assert(call("GET","state","").status==200&&call("GET","public","").status==200);
    ok(R"({"op":"score.adjust","team":0,"delta":10,"q":-1})");ok(R"({"op":"score.adjust","team":0,"delta":-10,"q":-1})");
    assert(call("GET","library","").status==503);
    assert(request(R"({"op":"session.close"})")["err"]=="busy");
    busyFlash=false;assert(request()["mode"]!="classic");
  }
  { // Spare copies go only when the files hold the newest checkpoint.
    commit();nvsAvailable=20;assert(scenarioReclaimStorage()&&nvsReclaims==1);
    assert(!scenarioReclaimStorage()&&nvsReclaims==1); // enough room: nothing to do
    nvsAvailable=20;busyFlash=true;assert(!scenarioReclaimStorage()&&nvsReclaims==1);busyFlash=false;
    nvsAvailable=500;
  }
  if(argc==3){
    ok(R"({"op":"score.adjust","team":0,"delta":600,"q":-1})");
    ok(R"({"op":"score.adjust","team":1,"delta":300,"q":-1})");
    ok(R"({"op":"score.adjust","team":2,"delta":400,"q":-1})");
    ok(R"({"op":"score.adjust","team":3,"delta":400,"q":-1})");
    ok(R"({"op":"next"})");ok(R"({"op":"next"})");
    assert(scenarioPressLocked(0,++clockMs)==1);clockMs+=1250;commit();boot();
    assert(core.scores[0]==600&&core.scores[1]==300&&core.scores[2]==400&&core.scores[3]==400);
    assert(core.live.phase==4&&core.live.scene==5&&!core.live.mask&&scenarioTeamFlagsLocked()==0xf0);
    if(core.dirty)commit();
    assert(!core.dirty);captureFrames(argv[1]);
    busyFlash=true;boot();busyFlash=false;
    assert(sessionRecoveryBlockedLocked()&&core.live.phase==7);
    serviceSettings(true);assert(!scheduled);captureFrames(argv[2]);
    return 0;
  }
  ok(R"({"op":"team.active","team":3,"on":false})");ok(R"({"op":"next"})");ok(R"({"op":"next"})");
  checkRoster(0x90);
  assert(scenarioPressLocked(0,++clockMs)==1);clockMs+=1250;commit();
  const uint32_t first=scenarioSessionLocked();
  const auto sourceFile=Scenario::sourcePath(first);
  assert(completeFiles.remove(sourceFile));
  assert(completeFiles.remove(Scenario::packagePath("demo")));
  boot();assert(scenario->active()&&!scenario->package);
  const auto untouched=fsSlots;
  serviceSettings(true);assert(!scheduled&&untouched==fsSlots);
  assert(request()["arena"]["canRecoverSource"]==true);
  assert(request(R"({"op":"session.recover"})")["err"]=="source_unavailable");
  assert(!scheduled&&untouched==fsSlots);
  assert(completeFiles.write(Scenario::packagePath("demo"),source,sizeof(source)-1));
  ok(R"({"op":"session.recover"})");
  assert(scenario->game->paused&&scenario->game->timerWasRunning&&!scenario->game->timer.running);
  assert(scenario->package&&completeFiles.size(sourceFile)==sizeof(source)-1);
  assert(request(R"({"op":"session.recover"})")["ok"]==false);
  commit();boot();
  assert(scenarioSessionLocked()==first&&scenario->game->technical&&scenario->game->paused);
  assert(core.live.phase==4&&core.live.scene==5&&core.live.mask==0);checkRoster(0xf0);
  assert(scenario->game->timer.remaining==3750&&!scenario->game->timer.running&&core.activeMask==7);
  ok(R"({"op":"session.resume"})");ok(R"({"op":"judge","q":0,"team":0,"ok":true})");
  ok(R"({"op":"session.pause"})");checkRoster(0xb0);commit();
  assert(completeFiles.remove(Scenario::packagePath("demo")));boot(); // correct even after library deletion
  assert(completeFiles.write(Scenario::packagePath("demo"),source,sizeof(source)-1));
  assert(scenario->game->technical&&core.scores[0]==10&&core.activeMask==7);
  ok(R"({"op":"session.resume"})");assert(request(R"({"op":"judge","q":0,"team":0,"ok":true})")["ok"]==false);
  assert(core.scores[0]==10);commit();

  auto &log=fsSlots.at({Scenario::journalPath(first),0});
  log.at(Scenario::Journal::Header+1)^=1;const auto intact=log;
  boot();assert(scenarioRecoveryFailedLocked()&&core.scores[0]==10);
  serviceSettings(true);assert(!scheduled&&log==intact);
  assert(request(R"({"op":"session.resume"})")["err"]=="recovery");
  ok(R"({"op":"session.start","scenario":"demo","epoch":11,"rehearsal":false,"replace":true})");
  commit();assert(core.scores[0]==0&&scenarioSessionLocked()!=first&&log==intact);

  // A temporary file-lock failure blocks migration. Polling the pult before
  // an explicit Classic restart must not latch a second, permanent fault.
  busyFlash=true;boot();busyFlash=false;
  assert(sessionRecoveryBlockedLocked()&&!scenarioActiveLocked());
  // Parked phase 7 is not a confirmed final. Never announce a synthetic 0:0.
  assert(core.live.phase==7&&scenarioTeamFlagsLocked()==0xc0);
  serviceSettings(true);assert(!scheduled);checkRoster(0xc0);
  assert(request()["persist"]["recoveryFailed"]==true);
  core.newGame(clockMs);sessionRecoveryResetLocked();scenarioSyncLocked(clockMs);commit();
  assert(scenarioCurrentLocked()&&request()["persist"]["recoveryFailed"]==false&&scenarioTeamFlagsLocked()==0x80);
  serviceSettings(true);assert(!scheduled);
  ok(R"({"op":"session.start","scenario":"demo","epoch":12,"rehearsal":false})");
  ok(R"({"op":"session.finish"})");
  assert(core.live.phase==7&&core.live.scene==7&&core.live.mask==0);checkRoster(0x90);
  ok(R"({"op":"session.close"})");assert(scenarioTeamFlagsLocked()==0x80);
  phoneLane();
  puts("PASS scenario + settings worker + BLE: restored timer/roster, one verdict, damaged log retained, transient lock recovery");
}
'''
with tempfile.TemporaryDirectory() as directory:
    source = Path(directory) / "scenario_runtime.cpp"
    source.write_text(platform + fakes + stubs + adapter + "\n" + worker
                      + "\nnamespace BrainRingRuntime {\n" + enter + "}\n" + roster + teams + cases)
    binary = source.with_suffix("")
    subprocess.run(["g++", "-std=c++17", "-O1", "-fsanitize=undefined",
                    "-fno-sanitize-recover=undefined", "-I" + str(runtime),
                    str(source), "-o", str(binary)], check=True)
    subprocess.run([str(binary)], check=True)
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--emit-wire", type=Path, help="write the two 143-frame model captures to a new directory")
    capture = parser.parse_args().emit_wire
    if capture is not None:
        capture.mkdir()
        subprocess.run([str(binary), str(capture / "current-pause.att"),
                        str(capture / "current-failure.att")], check=True)
