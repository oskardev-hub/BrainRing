"""Host fixture for the real Original web/worker—not an ESP or RF test."""
from pathlib import Path
import subprocess
import tempfile

here = Path(__file__).resolve().parent
runtime = here.parent / "src/runtime"
fakes = r'''
#include "OriginalShow.h"
#include "OriginalCopy.h"
#include "OriginalRuntime.h"
#include "OriginalProjection.h"
#include "ScenarioRuntime.h"
#include "ClassicProgress.h"
#include "ScenarioService.h"
#include "SettingsWork.h"
#include <cassert>
#include <map>
#include <vector>
#include <string>
using Bytes=std::vector<uint8_t>;
bool failWrite=false,failRename=false,failRemove=false;
struct File {
  Bytes *bytes=nullptr;size_t offset=0;
  explicit operator bool()const{return bytes!=nullptr;}
  size_t size()const{return bytes?bytes->size():0;}
  size_t read(uint8_t *p,size_t n){n=std::min(n,bytes->size()-offset);memcpy(p,bytes->data()+offset,n);offset+=n;return n;}
  size_t write(const uint8_t *p,size_t n){if(failWrite)return 0;bytes->insert(bytes->end(),p,p+n);offset+=n;return n;}
  void close(){}void flush(){}
};
struct FileSystem {
  std::map<std::string,Bytes> slots;
  File open(const char *name,const char *mode){
    if(*mode=='w'){slots[name].clear();return File{&slots[name]};}
    auto f=slots.find(name);return f==slots.end()?File{}:File{&f->second};
  }
  bool exists(const char *name){return slots.count(name);}
  size_t totalBytes(){return 512*1024;}
  size_t usedBytes(){size_t n=0;for(auto &s:slots)n+=s.second.size();return n;}
  bool remove(const char *name){return !failRemove&&slots.erase(name);}
  bool rename(const char *src,const char *dst){
    if(failRename||!slots.count(src))return false;
    slots[dst]=std::move(slots[src]);slots.erase(src);return true;
  }
} LittleFS;
bool quizFilesystemReady(){return true;}
int lock=1;
int xSemaphoreTake(int,int){return 1;}void xSemaphoreGive(int){}
constexpr int pdTRUE=1;
int pdMS_TO_TICKS(int n){return n;}
uint32_t esp_random(){return 7321;}
struct SerialStub{void flush(){}} Serial;void delay(unsigned){}
int restarts=0;struct EspStub{void restart(){++restarts;}} ESP;
void quizLog(const char *,...){}
namespace BrainRingRuntime {
ControllerCore core;
struct HostGesture {bool active=false;} hostGesture;
bool scheduledFlag=false,busyClassic=false,activeScenario=false,checkActive=false;
Arena::Game oldArena;
unsigned cue=0;
void event(uint8_t,bool,uint8_t,uint8_t action){cue=action;}
struct ButtonHealth {uint8_t role;bool linked,sleeping;int8_t percent;};
unsigned buttonHealth(ButtonHealth *out,unsigned,uint32_t){out[0]={0,true,false,87};out[1]={1,false,true,-1};return 2;}
bool settingsWorkBusy(){return false;}bool wifiSettingsWorkBusy(){return false;}bool audioReadBusy(){return false;}
bool settingsWorkerAvailable(){return true;}
bool scheduleOriginalWork(){assert(!scheduledFlag);scheduledFlag=true;return true;}
bool canResizeTeams(uint8_t n){return n>=2&&n<=8;}
bool sessionRecoveryBlockedLocked(){return false;}bool operatorArenaActive(){return activeScenario||Arena::active(oldArena);}
bool scenarioActiveLocked(){return activeScenario;}bool operatorFixedArenaActive(){return Arena::active(oldArena);}
bool operatorRetireFixedArenaLocked(uint32_t now){return Arena::retireForOriginal(oldArena,core,now);}
bool operatorCheckActive(){return checkActive;}void operatorCheckEnd(){checkActive=false;}bool desktopActive(){return false;}
bool suiteActive(){return false;}bool managedBusy(){return false;}
bool classicCheckpointCurrentLocked(){return !busyClassic;}
bool operatorArenaCurrentLocked(){return !busyClassic;}
uint32_t operatorAuthorizedDevice(const char *token,OperatorWeb::Peer){return token&&!strcmp(token,"fixture")?5:0;}
void invalidateTeamNames(){}
}
'''
impl = "\n".join(line for line in (runtime / "OriginalRuntime.cpp").read_text().splitlines()
                 if not line.startswith("#include"))
cases = r'''
using namespace BrainRingRuntime;
Scenario::Response req(const char *method,const char *route,const char *body="",const char *query="",
                       const char *auth="fixture",const char *origin="http://lamp",bool marker=true){
  Scenario::Request request;request.method=method;request.route=route;request.body=body;
  request.length=strlen(body);request.query=query;request.now=34500;
  return originalWeb(request,auth,marker,{false,0,nullptr},origin,"lamp");
}
void workAt(uint32_t now){
  originalServiceLocked(now);
  assert(scheduledFlag);scheduledFlag=false;runOriginalWork();
  originalServiceLocked(now);
}
void coldStart(const ControllerCore &initial){
  core=initial;game.reset();classic.reset();hall.reset();hallScores=exitQueued=storageError=recoveryFailed=false;
  change=committed=scheduled=retryAt=observedGeneration=observedFalseStarts=0;observedPhase=0;
  copyState=CopyNone;copyId[0]=0;copyWanted=Job::Save;copyIn.reset();running=Job::Save;
  restoreOriginalProgress(90500);
}
void copyJob(uint32_t now){assert(scheduledFlag);scheduledFlag=false;runOriginalWork();originalServiceLocked(now);}
int main(){
  core.scores[0]=23;core.waitSeconds=15;const auto baseline=core;
  assert(req("GET","state","","","").status==401);
  assert(req("POST","cmd","op=enter","","").status==401);
  assert(req("POST","cmd","op=enter","","fixture","http://different").status==403);
  assert(req("POST","cmd","op=enter","","fixture","http://lamp",false).status==403);
  Arena::saveClassic(oldArena,core);oldArena.stage=Arena::Board;
  activeScenario=true;
  assert(req("POST","cmd","op=enter&replaceLegacy=1").status==409&&!originalActiveLocked()&&Arena::active(oldArena));
  activeScenario=false;
  const auto conflict=req("POST","cmd","op=enter");
  assert(conflict.status==409&&strstr(conflict.text(),"\"why\":3")&&Arena::active(oldArena)&&!originalActiveLocked());
  // 576 intentionally allows the single game to start despite a pending
  // obsolete Classic checkpoint; an active competing scenario still blocks.
  activeScenario=false;busyClassic=true;checkActive=true;
  assert(req("POST","cmd","op=enter&replaceLegacy=1").status==200&&originalActiveLocked()&&core.scores[0]==0&&!checkActive&&!Arena::active(oldArena));
  busyClassic=false;
  assert(core.live.phase==4&&core.press(0,34500)==-1);
  assert(req("POST","cmd","op=teams&n=3&n1=Dawn").status==200&&!strcmp(core.teamNames[0],"Dawn"));
  assert(req("POST","cmd","op=question&q=2&blocked=2").status==200);
  assert(core.press(0,34501)==0&&(core.falseStartBlockedMask&3)==3);
  assert(req("POST","cmd","op=arm&qid=1").status==409&&core.live.phase==0);
  assert(usbRebootAllowed());
  assert(req("POST","cmd","op=arm&qid=2").status==200&&cue==3);
  // R5: USB "apply PIN" reboot waits while the buttons are open.
  assert(core.live.phase==2&&!usbRebootAllowed());
  assert(req("POST","cmd","op=stop&qid=1").status==409&&core.live.phase==2);
  assert(req("POST","cmd","op=again&qid=1&t=1").status==409);
  assert(core.press(0,34502)==-1&&core.press(1,34502)==-1&&core.press(2,34502)==1);
  assert(req("POST","cmd","op=score&d3=100").status==200&&core.scores[2]==100);
  const std::string rev="rev="+std::to_string(game->rev);
  const char *doc=R"({"v":2,"screen":"stakes","bets":{"1":51729},"award":{"1":71391}})";
  assert(req("POST","doc",doc,rev.c_str()).status==200);
  assert(req("POST","doc",doc,rev.c_str()).status==409);
  const auto audience=req("GET","public","","","");
  assert(audience.status==200&&strstr(audience.text(),"\"bets\":{\"1\":1}"));
  assert(!strstr(audience.text(),"51729")&&!strstr(audience.text(),"71391")&&!strstr(audience.text(),"\"score\""));
  const std::string scoreRev="rev="+std::to_string(game->rev)+"&score=1";
  const char *board=R"({"v":2,"screen":"board","scores":true,"hist":{"0":{"3":75}}})";
  assert(req("POST","doc",board,(scoreRev+"&d1=10&d3=oops").c_str()).status==400);
  assert(req("POST","doc",board,(scoreRev+"&d3=75&d3=75").c_str()).status==400);
  assert(req("POST","doc",board,(scoreRev+"&d3=75&d8=1").c_str()).status==400);
  assert(core.scores[0]==0&&core.scores[2]==100&&strstr(game->doc,"stakes"));
  const auto scoreQuery=scoreRev+"&d3=75";
  assert(req("POST","doc",board,scoreQuery.c_str()).status==200);
  assert(req("POST","doc",board,scoreQuery.c_str()).status==409&&core.scores[2]==175);
  assert(strstr(req("GET","public","","","").text(),"\"score\":175"));
  assert(strstr(req("GET","state").text(),"\"btn\":[{\"r\":0,\"l\":1,\"b\":87},{\"r\":1,\"l\":2,\"b\":-1}]"));
  assert(!strstr(req("GET","public","","","").text(),"\"btn\""));
  workAt(35000);
  assert(LittleFS.exists(SavePath));
  const auto old=LittleFS.slots.at(SavePath);
  const std::string more="rev="+std::to_string(game->rev)+"&score=1&d3=200";
  assert(req("POST","doc",doc,more.c_str()).status==200&&core.scores[2]==375);
  failRename=true;workAt(36000);failRename=false;
  assert(LittleFS.slots.at(SavePath)==old);
  Arena::saveClassic(oldArena,baseline);oldArena.stage=Arena::Board;
  coldStart(baseline);
  assert(originalActiveLocked()&&!Arena::active(oldArena)&&core.live.phase==0&&core.scores[2]==175);
  assert(strstr(game->doc,"board")&&!strstr(game->doc,"stakes"));
  assert(req("POST","doc",board,scoreQuery.c_str()).status==409&&core.scores[2]==175);
  assert(!strcmp(core.teamNames[0],"Dawn")&&game->qid==2&&core.waitSeconds==30);
  assert((core.falseStartBlockedMask&3)==3&&core.openedAt==0);
  assert(req("POST","cmd","op=question&q=3").status==200);
  assert(req("POST","cmd","op=arm").status==200);
  assert(core.press(0,34501)==1);
  core.press(1,34502);
  assert(core.live.team==1&&core.queueCount==1);
  // Only an active document matching the saved physical question resumes.
  const std::string activeRev="rev="+std::to_string(game->rev);
  assert(req("POST","doc",R"({"v":2,"screen":"question","q":{"id":3,"c":0,"i":0}})",activeRev.c_str()).status==200);
  workAt(35000);workAt(36000);coldStart(baseline);
  assert(core.showHold && core.live.phase==3 && core.live.team==1 && core.queueCount==1);
  assert(req("POST","cmd","op=resume&qid=3").status==200);
  const std::string wrong="op=wrong&g="+std::to_string(core.generation);
  assert(req("POST","cmd",wrong.c_str()).status==200&&core.live.team==2);
  assert(req("POST","cmd",wrong.c_str()).status==409&&core.live.team==2&&core.attempts[1]==0);
  assert(req("POST","cmd","op=exit").status==202&&originalActiveLocked());
  failRemove=true;workAt(35000);failRemove=false;
  assert(originalActiveLocked()&&LittleFS.exists(SavePath));
  assert(req("POST","cmd","op=exit").status==202&&originalActiveLocked());
  workAt(36000);
  assert(!originalActiveLocked()&&!LittleFS.exists(SavePath)&&core.scores[0]==23&&core.teamCount==4);
  assert(core.waitSeconds==15&&!strcmp(core.teamNames[0],baseline.teamNames[0]));
  coldStart(baseline);
  assert(!originalActiveLocked()&&core.scores[0]==23);
  LittleFS.slots[SavePath]=old;LittleFS.slots[SavePath][100]^=1;
  coldStart(baseline);
  assert(!originalActiveLocked()&&core.scores[0]==23);
  assert(!LittleFS.exists(SavePath)); // corrupt checkpoint is discarded by current runtime
  assert(req("POST","cmd","op=enter").status==200&&originalActiveLocked());

  // Takeover copy: opaque, authenticated, validated, durable, never public.
  {
    const char *copyDoc=R"({"v":1,"title":"Test","teams":[{"name":"A"}],"cats":[{"name":"C","qs":[{"pts":10,"q":"Secret question","a":"Secret answer"}]}]})";
    {const int none=req("GET","game").status;assert(none==404||none==409);} // 409 while the old copy's removal is queued
    assert(req("GET","game","","","").status==401);
    assert(req("POST","game",copyDoc,"id=g1abc","").status==401);
    assert(req("POST","game",copyDoc,"id=g1abc","fixture","http://different").status==403);
    assert(req("POST","game",copyDoc,"id=g1abc","fixture","http://lamp",false).status==403);
    assert(req("POST","game",copyDoc,"id=G!").status==400);
    assert(req("POST","game",copyDoc,"").status==400);
    assert(req("POST","game","{broken","id=g1abc").status==400);
    assert(req("POST","game","","id=g1abc").status==400);
    const std::string huge="{\"x\":\""+std::string(Show::Copy::Max,'a')+"\"}";
    assert(req("POST","game",huge.c_str(),"id=g1abc").status==413);
    assert(!LittleFS.exists(CopyPath));
    assert(req("POST","game",copyDoc,"id=g1abc").status==200);
    assert(strstr(req("GET","state").text(),"\"copy\":1"));
    assert(req("GET","game").status==409); // write in flight: never serve half a copy
    workAt(100000);copyJob(100001);
    assert(LittleFS.exists(CopyPath)&&!LittleFS.exists(CopyTemp));
    assert(strstr(req("GET","state").text(),"\"copy\":2,\"copyId\":\"g1abc\""));
    const auto got=req("GET","game");
    assert(got.status==200&&strstr(got.text(),"\"id\":\"g1abc\"")&&strstr(got.text(),"Secret answer")&&got.length==strlen(got.text()));
    const auto seen=req("GET","public","","","");
    assert(!strstr(seen.text(),"Secret")&&!strstr(seen.text(),"g1abc"));
    // A reboot keeps the copy; a damaged copy is ignored, not trusted.
    const auto stored=LittleFS.slots.at(CopyPath);
    coldStart(baseline);
    assert(originalActiveLocked()&&strstr(req("GET","state").text(),"\"copyId\":\"g1abc\"")&&req("GET","game").status==200);
    LittleFS.slots[CopyPath][60]^=1;
    assert(req("GET","game").status==404);
    LittleFS.slots[CopyPath]=stored;
    // A failed write leaves the previous copy and reports it.
    assert(req("POST","game",copyDoc,"id=g2new").status==200);
    failRename=true;workAt(110000);failRename=false;
    assert(LittleFS.slots.at(CopyPath)==stored&&strstr(req("GET","state").text(),"\"copy\":3"));
    assert(req("POST","game",copyDoc,"id=g2new").status==200);
    workAt(120000);
    assert(strstr(req("GET","game").text(),"\"id\":\"g2new\""));
    // Leaving the game, or starting another, drops the old copy.
    assert(req("POST","cmd","op=exit").status==202);
    workAt(130000);
    assert(!originalActiveLocked()&&!LittleFS.exists(CopyPath)&&req("GET","game").status==409);
    assert(req("POST","cmd","op=enter").status==200);
    assert(req("GET","game").status==404||req("GET","game").status==409);
  }
  puts("PASS Original runtime authorization, audience, buzzer, atomic score, checkpoint and Classic restore");
}
'''
with tempfile.TemporaryDirectory() as directory:
    source = Path(directory) / "original_runtime.cpp"
    binary = Path(directory) / "original_runtime"
    source.write_text(fakes + impl + cases)
    subprocess.run(["g++", "-std=c++17", "-O1", "-fsanitize=undefined", "-I" + str(runtime),
                    "-I" + str(runtime.parent / "arena"), str(source), "-o", str(binary)], check=True)
    subprocess.run([str(binary)], check=True)
