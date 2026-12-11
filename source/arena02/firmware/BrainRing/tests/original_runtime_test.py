"""Host fixture for the real Original web/worker—not an ESP or RF test."""
from pathlib import Path
import subprocess
import tempfile

here = Path(__file__).resolve().parent
runtime = here.parent / "src/runtime"
fakes = r'''
#include "OriginalShow.h"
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
void quizLog(const char *,...){}
namespace BrainRingRuntime {
ControllerCore core;
struct HostGesture {bool active=false;} hostGesture;
bool scheduledFlag=false,busyClassic=false,activeScenario=false,checkActive=false;
unsigned cue=0;
void event(uint8_t,bool,uint8_t,uint8_t action){cue=action;}
bool settingsWorkBusy(){return false;}bool wifiSettingsWorkBusy(){return false;}bool audioReadBusy(){return false;}
bool settingsWorkerAvailable(){return true;}
bool scheduleOriginalWork(){assert(!scheduledFlag);scheduledFlag=true;return true;}
bool canResizeTeams(uint8_t n){return n>=2&&n<=8;}
bool sessionRecoveryBlockedLocked(){return false;}bool operatorArenaActive(){return activeScenario;}
bool scenarioActiveLocked(){return activeScenario;}bool operatorFixedArenaActive(){return false;}
bool operatorCheckActive(){return checkActive;}bool desktopActive(){return false;}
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
  restoreOriginalProgress(90500);
}
int main(){
  core.scores[0]=23;core.waitSeconds=15;const auto baseline=core;
  assert(req("GET","state","","","").status==401);
  assert(req("POST","cmd","op=enter","","").status==401);
  assert(req("POST","cmd","op=enter","","fixture","http://different").status==403);
  assert(req("POST","cmd","op=enter","","fixture","http://lamp",false).status==403);
  busyClassic=true;
  assert(req("POST","cmd","op=enter").status==409&&!originalActiveLocked());
  busyClassic=false;activeScenario=true;
  assert(req("POST","cmd","op=enter").status==409&&!originalActiveLocked());
  activeScenario=false;
  assert(req("POST","cmd","op=enter").status==200&&originalActiveLocked()&&core.scores[0]==0);
  assert(core.live.phase==4&&core.press(0,34500)==-1);
  assert(req("POST","cmd","op=teams&n=3&n1=Dawn").status==200&&!strcmp(core.teamNames[0],"Dawn"));
  assert(req("POST","cmd","op=question&q=2&blocked=2").status==200);
  assert(core.press(0,34501)==0&&(core.falseStartBlockedMask&3)==3);
  assert(req("POST","cmd","op=arm").status==200&&cue==3);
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
  workAt(35000);
  assert(LittleFS.exists(SavePath));
  const auto old=LittleFS.slots.at(SavePath);
  const std::string more="rev="+std::to_string(game->rev)+"&score=1&d3=200";
  assert(req("POST","doc",doc,more.c_str()).status==200&&core.scores[2]==375);
  failRename=true;workAt(36000);failRename=false;
  assert(LittleFS.slots.at(SavePath)==old);
  coldStart(baseline);
  assert(originalActiveLocked()&&core.live.phase==0&&core.scores[2]==175);
  assert(strstr(game->doc,"board")&&!strstr(game->doc,"stakes"));
  assert(req("POST","doc",board,scoreQuery.c_str()).status==409&&core.scores[2]==175);
  assert(!strcmp(core.teamNames[0],"Dawn")&&game->qid==2&&core.waitSeconds==30);
  assert((core.falseStartBlockedMask&3)==3&&core.openedAt==0);
  assert(req("POST","cmd","op=question&q=3").status==200);
  assert(req("POST","cmd","op=arm").status==200);
  assert(core.press(0,34501)==1);
  core.press(1,34502);
  assert(core.live.team==1&&core.queueCount==1);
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
  assert(req("POST","cmd","op=enter").status==409); // leave previous bytes untouched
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
