#include "RuntimeContext.h"
#include "ClassicProgress.h"
#include "OriginalShow.h"
#ifdef ARDUINO
#include "../adapters/WebAssetPack.h"
#endif
#include "OriginalRuntime.h"
#include "OriginalProjection.h"
#include "ScenarioRuntime.h"
#include "SettingsWork.h"
#include "SettingsRecord.h"
#include "../arena/ScenarioService.h"

namespace BrainRingRuntime {
namespace {
TaskMemory::Object<Show::State> game;
TaskMemory::Object<ControllerCore> classic;
TaskMemory::Buffer hall;
bool hallScores=false,exitQueued=false,storageError=false,recoveryFailed=false;
uint32_t change=0,committed=0,scheduled=0,retryAt=0,observedGeneration=0,observedFalseStarts=0;
uint8_t observedPhase=0;
SettingsWork writes;
TaskMemory::Buffer record;
using Wire=ClassicProgress::Journal;
constexpr char SavePath[]="/brainring-og.bin", TempPath[]="/brainring-og.new";
// Schema + separate roster and ordinary restart-safe game checkpoint. No
// pointers, credentials, running clocks, callbacks or old OTA ABI are stored.
constexpr size_t StateAt=8, NamesAt=StateAt+Show::RecordSize, ProgressAt=NamesAt+Show::Teams*97,
                 SaveEnd=ProgressAt+ClassicProgress::Size, SaveSize=SaveEnd+4;
bool loadBytes(File &f,char *out,size_t len) {
  uint8_t block[512];
  for(size_t at=0;at<len;) {
    const size_t n=std::min(sizeof block,len-at);if(f.read(block,n)!=n)return false;
    memcpy(out+at,block,n);at+=n;
  }
  return true;
}
bool storeBytes(const char *data,size_t len) {
  if(!quizFilesystemReady())return false;
  File f=LittleFS.open(TempPath,"w");if(!f)return false;
  uint8_t block[512];bool ok=true;
  for(size_t at=0;at<len;) {
    const size_t n=std::min(sizeof block,len-at);memcpy(block,data+at,n);
    if(f.write(block,n)!=n){ok=false;break;}at+=n;
  }
  f.flush();ok=ok&&f.size()==len;f.close();
  if(ok) {
    f=LittleFS.open(TempPath,"r");ok=f&&f.size()==len;
    for(size_t at=0;ok&&at<len;) {
      const size_t n=std::min(sizeof block,len-at);
      ok=f.read(block,n)==n&&!memcmp(block,data+at,n);at+=n;
    }
    f.close();
  }
  if(ok)ok=LittleFS.rename(TempPath,SavePath);
  if(!ok)LittleFS.remove(TempPath);
  return ok;
}
TaskMemory::Buffer projectDocument(const char *text,size_t length,bool &scores) {
  Scenario::Document input(24*1024),projection(24*1024);
  if(deserializeJson(input,text,length,DeserializationOption::NestingLimit(16))||
     !Show::project(input,projection,scores))return {};
  const size_t n=measureJson(projection);
  if(n>Show::DocMax)return {};
  auto output=TaskMemory::buffer(n+1);
  if(output)serializeJson(projection,output.get(),n+1);
  return output;
}

constexpr size_t ReplyMax=Show::DocMax+2200;
bool originMatches(const char *origin,const char *host,bool tls) {
  if(!origin||!*origin)return true; // a native app must still hold its device credential
  const char *prefix=tls?"https://":"http://";
  return host&&*host&&!strncmp(origin,prefix,strlen(prefix))&&!strcmp(origin+strlen(prefix),host);
}
Scenario::Response bad(int status,const char *reason) {
  Scenario::Response out;out.status=status;
  out.length=snprintf(out.fallback,sizeof(out.fallback),"{\"res\":\"%s\"}",reason);
  return out;
}
bool start(uint32_t now) {
  if(recoveryFailed||scenarioActiveLocked()||operatorFixedArenaActive()||operatorCheckActive()||desktopActive()||
     sessionRecoveryBlockedLocked()||suiteActive()||managedBusy()||!classicCheckpointCurrentLocked()||!operatorArenaCurrentLocked()||
     core.live.phase==2||core.live.phase==3||core.live.phase==6||!canResizeTeams(Show::Teams))return false;
  if(!game)game=TaskMemory::make<Show::State>();
  if(!game)return false;
  classic=TaskMemory::make<ControllerCore>(core);if(!classic)return false;
  Show::enter(*game,core,now);
  if(core.teamCount>Show::Teams)core.resizeTeams(Show::Teams);
  core.activeMask=(1u<<core.teamCount)-1;
  core.complete(9,-1,now);core.cueActive=false;core.refreshMask();
  game->rev=esp_random()|1;
  ++change;retryAt=now;storageError=false;
  return true;
}
void stop(uint32_t now) {
  const uint32_t g=core.generation+1;
  const uint8_t tok=core.live.roundToken+1;
  const bool enabled=core.remoteEnabled, sequenceValid=core.sequenceValid;
  const uint16_t sequence=core.lastSequence;
  const uint16_t inputRound=core.inputRound;
  core=*classic;
  core.remoteEnabled=enabled;core.sequenceValid=sequenceValid;core.lastSequence=sequence;
  core.generation=g;core.live.roundToken=tok;
  core.inputRound=inputRound;core.inputBoundary(now);
  classic.reset();game.reset();hall.reset();hallScores=false;exitQueued=false;storageError=false;
  hostGesture.active=false;
  invalidateTeamNames();
}
void render(OperatorApi::Out &out,uint32_t now,bool publicView) {
  if(!originalActiveLocked()){
    out.raw("{\"active\":false,\"rev\":0,\"qid\":0,\"phase\":4,\"team\":0,\"left\":-1,\"teams\":[],\"doc\":{}}");
    return;
  }
  Show::state(out,*game,core,now,true,!publicView||hallScores,publicView?(hall?hall.get():"{}"):nullptr);
  if(!publicView&&!out.overflow&&out.len&&out.p[out.len-1]=='}'){
    --out.len;out.put(',');
    out.key("durable");out.boolean(change==committed&&!storageError);
    out.raw(",\"closing\":");out.boolean(exitQueued);
    out.raw(",\"storageError\":");out.boolean(storageError);out.put('}');
  }
}
}
bool originalActiveLocked(){return game&&game->active;}
bool originalWorkBusy(){
#ifdef ARDUINO
  if(WebAssetPack::busy())return true;
#endif
  return writes.busy();
}
void runOriginalWork(){
#ifdef ARDUINO
  if(WebAssetPack::work())return;
#endif
  if(record){
    auto *p=reinterpret_cast<uint8_t*>(record.get());
    Wire::putNumber(p+SaveEnd,SettingsRecord::crc(p,SaveEnd));
    writes.complete(storeBytes(record.get(),SaveSize));
  }
  else {const bool ready=quizFilesystemReady();writes.complete(ready&&(!LittleFS.exists(SavePath)||LittleFS.remove(SavePath)));}
}
// Main loop, game lock held. Slow I/O is handed to the existing worker, not
// the input/timer loop or the HTTPS task.
void originalServiceLocked(uint32_t now) {
  const auto phase=writes.phase.load();
  if(phase==SettingsWork::Writing)return;
  if(phase!=SettingsWork::Idle) {
    storageError=phase!=SettingsWork::Succeeded;
    if(!storageError)committed=scheduled;
    const bool finished=exitQueued&&!record;
    writes.retire();record.reset();
    if(finished){if(storageError)exitQueued=false;else stop(now);}
    if(storageError)retryAt=now+1000;
  }
  if(!originalActiveLocked())return;
  if(core.generation!=observedGeneration||core.falseStartSeenMask!=observedFalseStarts||core.live.phase!=observedPhase){
    observedGeneration=core.generation;observedFalseStarts=core.falseStartSeenMask;observedPhase=core.live.phase;++change;
  }
  if(change==committed&&!exitQueued){core.dirty=false;return;}
  if(int32_t(now-retryAt)<0||sharedWorkBusy()||!settingsWorkerAvailable())return;
  if(!exitQueued){
    record=TaskMemory::buffer(SaveSize);
    if(!record){storageError=true;retryAt=now+1000;return;}
    auto *p=reinterpret_cast<uint8_t*>(record.get());
    memset(p,0,SaveSize);
    memcpy(p,"OGS1",4);p[4]=core.teamCount;
    Show::encode(*game,p+StateAt);
    memcpy(p+NamesAt,core.teamNames,core.teamCount*97);
    ClassicProgress::capture(core).encode(p+ProgressAt,ClassicProgress::roster(core));
  }
  scheduled=change;writes.begin({false,0,0});
  if(!scheduleOriginalWork()){writes.retire();record.reset();retryAt=now+300;}
  else retryAt=now+350;
}
void restoreOriginalProgress(uint32_t now) {
  if(sessionRecoveryBlockedLocked()||operatorArenaActive()||!quizFilesystemReady()||!LittleFS.exists(SavePath))return;
  File f=LittleFS.open(SavePath,"r");
  auto bytes=TaskMemory::buffer(SaveSize);
  auto next=TaskMemory::make<ControllerCore>(core);
  auto show=TaskMemory::make<Show::State>();
  const uint8_t *p=reinterpret_cast<const uint8_t*>(bytes.get());
  bool valid=bytes&&next&&show&&f&&f.size()==SaveSize&&loadBytes(f,bytes.get(),SaveSize)&&
    !memcmp(p,"OGS1",4)&&Wire::number(p+SaveEnd)==SettingsRecord::crc(p,SaveEnd)&&
    p[4]>=1&&p[4]<=Show::Teams&&canResizeTeams(p[4])&&Show::decode(*show,p+StateAt)&&show->active;
  f.close();
  ClassicProgress progress;
  TaskMemory::Buffer projection;bool disclosed=false;
  if(valid) {
    show->active=false;
    // Retain the validated document while installing the mode's game rules.
    projection=projectDocument(show->doc,show->docLen,disclosed);
    // Restore the exact validated record after the temporary enter resets it.
    Show::enter(*show,*next,now);
    valid=Show::decode(*show,p+StateAt)&&bool(projection);
    next->teamCount=p[4];
    next->activeMask=(1u<<next->teamCount)-1;
    for(unsigned i=0;valid&&i<next->teamCount;++i){
      const char *name=reinterpret_cast<const char*>(p+NamesAt+i*97);
      const size_t length=strnlen(name,97);
      valid=length&&length<97&&ControllerCore::validName(name,length);
      if(valid)memcpy(next->teamNames[i],name,97);
    }
    valid=valid&&progress.decode(p+ProgressAt,*next);
  }
  if(valid){
    classic=TaskMemory::make<ControllerCore>(core);valid=bool(classic);
  }
  if(!valid){recoveryFailed=true;quizLog("OG checkpoint unavailable; Classic unchanged");return;}
  progress.restore(*next,now);
  Show::applyBlocked(*show,*next);
  if(!show->qid){next->complete(9,-1,now);next->cueActive=false;}
  core=*next;game=std::move(show);hall=std::move(projection);hallScores=disclosed;
  observedGeneration=core.generation;observedFalseStarts=core.falseStartSeenMask;observedPhase=core.live.phase;
}

Scenario::Response originalWeb(const Scenario::Request &in,const char *token,bool marker,OperatorWeb::Peer peer,const char *origin,const char *host) {
  const bool get=!strcmp(in.method,"GET"),post=!strcmp(in.method,"POST");
  const bool pub=get&&!strcmp(in.route,"public"),state=get&&!strcmp(in.route,"state");
  const bool doc=post&&!strcmp(in.route,"doc"),cmd=post&&!strcmp(in.route,"cmd");
  if(!pub&&!state&&!doc&&!cmd)return bad(404,"not_found");
  if(post&&(!marker||!originMatches(origin,host,peer.tls)))return bad(403,"forbidden");
  if(!pub&&!operatorAuthorizedDevice(token,peer))return bad(401,"auth");
  if(in.length>(doc?OriginalDocMax:cmd?OriginalCmdMax:0))return bad(413,"too_large");
  auto body=TaskMemory::buffer(ReplyMax);if(!body)return bad(503,"memory");
  TaskMemory::Buffer nextHall;
  bool nextScores=false;
  uint32_t rev=0, score=0;
  char op[16]={};
  if(cmd&&(!in.length||strlen(in.body)!=in.length||!Show::arg(in.body,"op",op,sizeof(op))))return bad(400,"invalid");
  if(doc){
    if(!Scenario::queryNumber(in.query,"rev",rev)||
       !Scenario::queryNumber(in.query,"score",score,true)||score>1||
       !Show::validJson(in.body,in.length))return bad(400,"invalid");
    nextHall=projectDocument(in.body,in.length,nextScores);if(!nextHall)return bad(400,"invalid");
  }
  if(!lock||xSemaphoreTake(lock,pdMS_TO_TICKS(20))!=pdTRUE)return bad(503,"busy");
  Show::Res res=Show::Res::Ok;
  uint8_t actor=255,round=0,action=0;
  bool busy=false,closing=false;
  if((doc||cmd)&&exitQueued){if(cmd&&!strcmp(op,"exit"))closing=true;else busy=true;}
  else if(doc){
    res=game?Show::writeDoc(*game,rev,in.body,in.length,score?&core:nullptr,in.query):Show::Res::Off;
    if(res==Show::Res::Ok){hall=std::move(nextHall);hallScores=nextScores;++change;}
  } else if(cmd) {
    if(!strcmp(op,"enter")){if(!originalActiveLocked()&&!start(in.now))busy=true;}
    else if(!originalActiveLocked())res=Show::Res::Off;
    else if(!strcmp(op,"exit")){exitQueued=true;retryAt=in.now;closing=true;}
    else {
      long n=0;
      if((!strcmp(op,"teams")&&(!Show::intArg(in.body,"n",n)||n<2||n>Show::Teams||!canResizeTeams(uint8_t(n))))||
         ((!strcmp(op,"arm")||!strcmp(op,"again"))&&!game->qid))res=Show::Res::Invalid;
      else {
        const auto before=core.live;res=Show::command(*game,core,in.body,in.now);
        if(res==Show::Res::Ok){
          ++change;round=core.live.roundToken;
          if(!strcmp(op,"arm")&&core.live.phase==2)action=3;
          if(!strcmp(op,"wrong")){action=7;actor=before.team?before.team-1:255;}
          if(!strcmp(op,"teams")){core.activeMask=(1u<<core.teamCount)-1;core.refreshMask();}
          if(!strcmp(op,"reset")){hall.reset();hallScores=false;core.complete(9,-1,in.now);core.cueActive=false;}
        }
      }
    }
  }
  OperatorApi::Out out(body.get(),ReplyMax);
  if(!pub){out.raw("{\"res\":");out.str(closing?"pending":busy?"busy":Show::resName(res));out.raw(",\"state\":");}
  render(out,in.now,pub);
  if(!pub)out.put('}');
  xSemaphoreGive(lock);
  if(action)event(actor,false,round,action);
  if(out.overflow)return bad(503,"memory");
  Scenario::Response result;result.status=closing?202:busy?409:res==Show::Res::Stale||res==Show::Res::Off?409:res==Show::Res::Invalid?400:200;
  result.body=std::move(body);result.length=out.len;return result;
}
}
