#include "RuntimeContext.h"
#include "ClassicProgress.h"
#include "OriginalShow.h"
#include "OriginalCopy.h"
#ifdef ARDUINO
#include "../adapters/WebAssetPack.h"
#endif
#include "OriginalRuntime.h"
#include "OriginalProjection.h"
#include "ScenarioRuntime.h"
#include "SettingsWork.h"
#include "SettingsRecord.h"
#include "../arena/ScenarioService.h"

static_assert(BrainRingRuntime::OriginalGameMax==Show::Copy::Max,"HTTP limit and stored copy limit must agree");
namespace BrainRingRuntime {
namespace {
TaskMemory::Object<Show::State> game;
TaskMemory::Object<ControllerCore> classic;
TaskMemory::Buffer hall;
bool hallScores=false,exitQueued=false,storageError=false,recoveryFailed=false;
// R5: operation ids of recent transactions (saved with the game) and the
// revision that is known to be on flash. "Збережено" is shown only when the
// console's revision is not newer than durableRev.
Show::TxLog txlog;
uint32_t durableRev=0,scheduledRev=0,bootId=0;
// What the hall screen last reported: when, which document it drew, how many
// files it could not show, whether its game edition differs.
struct HallSeen{uint32_t at=0,seq=0;uint16_t missing=0;uint8_t edition=0,seen=0;} hallSeen;
uint32_t change=0,committed=0,scheduled=0,retryAt=0,observedGeneration=0,observedFalseStarts=0;
uint8_t observedPhase=0;
SettingsWork writes;
TaskMemory::Buffer record;
using Wire=ClassicProgress::Journal;
constexpr char SavePath[]="/brainring-og.bin", TempPath[]="/brainring-og.new";
// Text-only takeover copy of the game (see OriginalCopy.h). It never gates the
// game: a failed copy only means "no backup", and is shown to the host as such.
constexpr char CopyPath[]="/brainring-ogc.bin", CopyTemp[]="/brainring-ogc.new";
enum class Job:uint8_t {Save,CopyWrite,CopyRemove};
enum CopyState:uint8_t {CopyNone,CopyPending,CopyStored,CopyFailed};
Job running=Job::Save;
TaskMemory::Buffer copyIn;size_t copyInSize=0;
Job copyWanted=Job::Save; // Save = nothing wanted
uint8_t copyState=CopyNone;
char copyId[Show::Copy::IdSize]={};
// Schema + separate roster and ordinary restart-safe game checkpoint. No
// pointers, credentials, running clocks, callbacks or old OTA ABI are stored.
// OGS1 (R4) ends after the progress block; OGS2 (R5) adds the operation log.
constexpr size_t StateAt=8, NamesAt=StateAt+Show::RecordSize, ProgressAt=NamesAt+Show::Teams*97,
                 SaveEnd1=ProgressAt+ClassicProgress::Size, SaveSize1=SaveEnd1+4,
                 TxAt=SaveEnd1, RoundAt=TxAt+sizeof(Show::TxLog), SaveEnd=RoundAt+sizeof(Show::RoundSnapshot), SaveSize=SaveEnd+4;
bool loadBytes(File &f,char *out,size_t len) {
  uint8_t block[512];
  for(size_t at=0;at<len;) {
    const size_t n=std::min(sizeof block,len-at);if(f.read(block,n)!=n)return false;
    memcpy(out+at,block,n);at+=n;
  }
  return true;
}
bool storeBytes(const char *data,size_t len,const char *temp=TempPath,const char *dest=SavePath) {
  if(!quizFilesystemReady())return false;
  File f=LittleFS.open(temp,"w");if(!f)return false;
  uint8_t block[512];bool ok=true;
  for(size_t at=0;at<len;) {
    const size_t n=std::min(sizeof block,len-at);memcpy(block,data+at,n);
    if(f.write(block,n)!=n){ok=false;break;}at+=n;
  }
  f.flush();ok=ok&&f.size()==len;f.close();
  if(ok) {
    f=LittleFS.open(temp,"r");ok=f&&f.size()==len;
    for(size_t at=0;ok&&at<len;) {
      const size_t n=std::min(sizeof block,len-at);
      ok=f.read(block,n)==n&&!memcmp(block,data+at,n);at+=n;
    }
    f.close();
  }
  if(ok)ok=LittleFS.rename(temp,dest);
  if(!ok)LittleFS.remove(temp);
  return ok;
}
// Reads and fully validates the stored copy. Caller holds the game lock, so no
// copy job can be writing it.
TaskMemory::Buffer loadCopy(Show::Copy::View &view) {
  if(!quizFilesystemReady()||!LittleFS.exists(CopyPath))return {};
  File f=LittleFS.open(CopyPath,"r");
  const size_t n=f?f.size():0;
  if(!n||n>Show::Copy::FileMax){if(f)f.close();return {};}
  auto bytes=TaskMemory::buffer(n+1);
  const bool ok=bytes&&loadBytes(f,bytes.get(),n);
  f.close();
  if(!ok||!Show::Copy::decode(reinterpret_cast<const uint8_t*>(bytes.get()),n,view))return {};
  return bytes;
}
TaskMemory::Buffer projectDocument(const char *text,size_t length,bool &scores,uint32_t *questionId=nullptr) {
  Scenario::Document input(24*1024),projection(24*1024);
  if(deserializeJson(input,text,length,DeserializationOption::NestingLimit(16))||
     !Show::project(input,projection,scores))return {};
  if(questionId)*questionId=input["q"]["id"]|0u;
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
uint8_t startWhy=0;
bool start(uint32_t now, bool replaceLegacy) {
  // A legacy fixed Arena can remain persisted even though its UI was retired.
  // Never destroy it during the wizard's button check or without confirmation.
  startWhy=scenarioActiveLocked()?2:desktopActive()?5:
           sessionRecoveryBlockedLocked()?6:suiteActive()?7:managedBusy()?8:!canResizeTeams(Show::Teams)?9:0;
  if(startWhy)return false;
  if(operatorFixedArenaActive()&&!replaceLegacy){startWhy=3;return false;}
  if(!game)game=TaskMemory::make<Show::State>();
  if(!game){startWhy=11;return false;}
  classic=TaskMemory::make<ControllerCore>(core);if(!classic){startWhy=11;return false;}
  if(operatorFixedArenaActive()&&!operatorRetireFixedArenaLocked(now)){classic.reset();startWhy=3;return false;}
  if(operatorCheckActive())operatorCheckEnd();
  if(core.live.phase==2||core.live.phase==3||core.live.phase==6)core.complete(9,-1,now);
  *classic=core;
  Show::enter(*game,core,now);
  if(core.teamCount>Show::Teams)core.resizeTeams(Show::Teams);
  core.activeMask=(1u<<core.teamCount)-1;
  core.complete(9,-1,now);core.cueActive=false;core.refreshMask();
  game->rev=esp_random()|1;
  Show::txClear(txlog);durableRev=0;hallSeen=HallSeen();
  // A new game must never inherit the previous game's takeover copy.
  copyIn.reset();copyWanted=Job::CopyRemove;copyState=CopyNone;copyId[0]=0;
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
  copyIn.reset();copyWanted=Job::Save;copyState=CopyNone;copyId[0]=0;
  Show::txClear(txlog);durableRev=scheduledRev=0;hallSeen=HallSeen();
  hostGesture.active=false;
  invalidateTeamNames();
}
void render(OperatorApi::Out &out,uint32_t now,bool publicView) {
  if(!bootId)bootId=esp_random()|1;
  if(!originalActiveLocked()){
    out.raw("{\"active\":false,\"rev\":0,\"qid\":0,\"phase\":4,\"team\":0,\"left\":-1,\"teams\":[],\"doc\":{}}");
    return;
  }
  Show::state(out,*game,core,now,true,!publicView||hallScores,publicView?(hall?hall.get():"{}"):nullptr);
  if(!publicView&&!out.overflow&&out.len&&out.p[out.len-1]=='}'){
    --out.len;out.put(',');
    out.key("durable");out.boolean(change==committed&&!storageError);
    out.raw(",\"srev\":");out.unum(durableRev);
    out.raw(",\"boot\":");out.unum(bootId);
    out.raw(",\"hall\":");
    if(!hallSeen.seen)out.raw("null");
    else{
      out.raw("{\"age\":");out.unum(now-hallSeen.at);out.raw(",\"seq\":");out.unum(hallSeen.seq);
      out.raw(",\"m\":");out.unum(hallSeen.missing);out.raw(",\"e\":");out.unum(hallSeen.edition);out.put('}');
    }
    out.raw(",\"closing\":");out.boolean(exitQueued);
    out.raw(",\"storageError\":");out.boolean(storageError);
    // Button link and battery per paired role (operator view only).
    {
      ButtonHealth health[16];const unsigned count=buttonHealth(health,16,now);
      out.raw(",\"btn\":[");
      for(unsigned i=0;i<count;++i){
        if(i)out.put(',');
        out.raw("{\"r\":");out.num(health[i].role);out.raw(",\"l\":");out.num(health[i].linked?1:health[i].sleeping?2:0);
        out.raw(",\"b\":");out.num(health[i].percent);out.put('}');
      }
      out.put(']');
    }
    out.raw(",\"copy\":");out.num(long(copyState));
    if(copyState==CopyStored){out.raw(",\"copyId\":");out.str(copyId);}
    out.put('}');
  }
}
}
bool originalActiveLocked(){return game&&game->active;}
// USB owner command BR-REBOOT (LampPin.h): never while a button window is open
// or an answer is pending; the game itself is restored from flash in a pause.
bool usbRebootAllowed(){
  const uint8_t phase=core.live.phase;
  return phase!=2&&phase!=3&&phase!=6&&!originalWorkBusy();
}
void usbRestart(){Serial.flush();delay(200);ESP.restart();}
bool originalWorkBusy(){
#ifdef ARDUINO
  if(WebAssetPack::busy())return true;
#endif
  return writes.busy();
}
bool storeCopy() {
  if(!copyIn||!quizFilesystemReady())return false;
  // Temp file and the previous copy exist together for a moment.
  const size_t freeBytes=LittleFS.totalBytes()-LittleFS.usedBytes();
  if(freeBytes<2*copyInSize+16*1024)return false;
  return storeBytes(copyIn.get(),copyInSize,CopyTemp,CopyPath);
}
void runOriginalWork(){
#ifdef ARDUINO
  if(WebAssetPack::work())return;
#endif
  if(running==Job::CopyWrite){writes.complete(storeCopy());return;}
  if(running==Job::CopyRemove){
    const bool ready=quizFilesystemReady();
    writes.complete(ready&&(!LittleFS.exists(CopyPath)||LittleFS.remove(CopyPath)));return;
  }
  if(record){
    auto *p=reinterpret_cast<uint8_t*>(record.get());
    Wire::putNumber(p+SaveEnd,SettingsRecord::crc(p,SaveEnd));
    writes.complete(storeBytes(record.get(),SaveSize));
  }
  else {
    const bool ready=quizFilesystemReady();
    writes.complete(ready&&(!LittleFS.exists(SavePath)||LittleFS.remove(SavePath))&&
                    (!LittleFS.exists(CopyPath)||LittleFS.remove(CopyPath)));
  }
}
// Main loop, game lock held. Slow I/O is handed to the existing worker, not
// the input/timer loop or the HTTPS task.
void originalServiceLocked(uint32_t now) {
  const auto phase=writes.phase.load();
  if(phase==SettingsWork::Writing)return;
  if(phase!=SettingsWork::Idle&&running!=Job::Save) {
    // A takeover-copy job never changes the game's own durability status.
    copyState=running==Job::CopyRemove?(phase==SettingsWork::Succeeded?CopyNone:CopyFailed)
                                      :(phase==SettingsWork::Succeeded?CopyStored:CopyFailed);
    if(copyState!=CopyStored)copyId[0]=0;
    copyIn.reset();writes.retire();running=Job::Save;
  }
  else if(phase!=SettingsWork::Idle) {
    storageError=phase!=SettingsWork::Succeeded;
    if(!storageError){committed=scheduled;durableRev=scheduledRev;}
    const bool finished=exitQueued&&!record;
    writes.retire();record.reset();
    if(finished){if(storageError)exitQueued=false;else stop(now);}
    if(storageError)retryAt=now+1000;
  }
  if(!originalActiveLocked())return;
  if(core.generation!=observedGeneration||core.falseStartSeenMask!=observedFalseStarts||core.live.phase!=observedPhase){
    observedGeneration=core.generation;observedFalseStarts=core.falseStartSeenMask;observedPhase=core.live.phase;++change;
  }
  if(change==committed&&!exitQueued){
    core.dirty=false;
    if(copyWanted!=Job::Save&&!sharedWorkBusy()&&settingsWorkerAvailable()) {
      running=copyWanted;
      if(running==Job::CopyWrite&&!copyIn){running=Job::Save;copyWanted=Job::Save;copyState=CopyFailed;copyId[0]=0;return;}
      writes.begin({false,0,0});
      if(scheduleOriginalWork())copyWanted=Job::Save;
      else {writes.retire();running=Job::Save;}
    }
    return;
  }
  if(int32_t(now-retryAt)<0||sharedWorkBusy()||!settingsWorkerAvailable())return;
  if(!exitQueued){
    record=TaskMemory::buffer(SaveSize);
    if(!record){storageError=true;retryAt=now+1000;return;}
    auto *p=reinterpret_cast<uint8_t*>(record.get());
    memset(p,0,SaveSize);
    p[4]=core.teamCount;
    Show::encode(*game,p+StateAt);
    memcpy(p,"OGS3",4);
    Show::RoundSnapshot snap{};snap.capture(core,now);memcpy(p+RoundAt,&snap,sizeof snap);
    memcpy(p+NamesAt,core.teamNames,core.teamCount*97);
    ClassicProgress::capture(core).encode(p+ProgressAt,ClassicProgress::roster(core));
    memcpy(p+TxAt,&txlog,sizeof txlog);
  }
  scheduled=change;scheduledRev=game->rev;writes.begin({false,0,0});
  if(!scheduleOriginalWork()){writes.retire();record.reset();retryAt=now+300;}
  else retryAt=now+350;
}
void restoreOriginalProgress(uint32_t now) {
  if(sessionRecoveryBlockedLocked()||scenarioActiveLocked()||originalActiveLocked()||!quizFilesystemReady()||!LittleFS.exists(SavePath))return;
  File f=LittleFS.open(SavePath,"r");
  // R4 records (OGS1) are accepted so an update never discards a running game.
  const size_t stored=f?f.size():0;
  const bool v3=stored==SaveSize,v2=stored==RoundAt+4,v1=stored==SaveSize1;
  const size_t end=v3?SaveEnd:v2?RoundAt:SaveEnd1;
  auto bytes=TaskMemory::buffer(SaveSize);
  auto next=TaskMemory::make<ControllerCore>(core);
  auto show=TaskMemory::make<Show::State>();
  const uint8_t *p=reinterpret_cast<const uint8_t*>(bytes.get());
  bool valid=bytes&&next&&show&&f&&(v1||v2||v3)&&loadBytes(f,bytes.get(),stored)&&
    !memcmp(p,v3?"OGS3":v2?"OGS2":"OGS1",4)&&Wire::number(p+end)==SettingsRecord::crc(p,end)&&
    p[4]>=1&&p[4]<=Show::Teams&&canResizeTeams(p[4])&&Show::decode(*show,p+StateAt)&&show->active;
  f.close();
  ClassicProgress progress;
  TaskMemory::Buffer projection;bool disclosed=false;uint32_t questionId=0;
  if(valid) {
    show->active=false;
    // Retain the validated document while installing the mode's game rules.
    projection=projectDocument(show->doc,show->docLen,disclosed,&questionId);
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
  if(!valid){
    // An unreadable or foreign checkpoint must never lock the one game out: discard it.
    quizLog("OG checkpoint unusable; discarded");
    LittleFS.remove(SavePath);
    recoveryFailed=false;return;
  }
  // A validated Original checkpoint is newer than the leftover fixed Arena
  // checkpoint. Retire the latter only after validating the entire record.
  if(operatorFixedArenaActive()){
    if(!operatorRetireFixedArenaLocked(now)){classic.reset();return;}
    *classic=core;
  }
  progress.restore(*next,now);
  Show::applyBlocked(*show,*next);
  if(v3&&show->qid&&show->qid==questionId){
    Show::RoundSnapshot snap{};memcpy(&snap,p+RoundAt,sizeof snap);snap.restore(*next,now);
  }
  if(!show->qid){next->complete(9,-1,now);next->cueActive=false;}
  core=*next;game=std::move(show);hall=std::move(projection);hallScores=disclosed;
  Show::txClear(txlog);
  if(v3||v2){
    memcpy(&txlog,p+TxAt,sizeof txlog);
    if(txlog.next>=Show::TxSlots)Show::txClear(txlog);
  }
  durableRev=game->rev;
  {
    Show::Copy::View view;
    if(auto kept=loadCopy(view)){copyState=CopyStored;snprintf(copyId,sizeof copyId,"%s",view.id);}
  }
  observedGeneration=core.generation;observedFalseStarts=core.falseStartSeenMask;observedPhase=core.live.phase;
}

// GET game: hand the stored text copy to an authorised operator device.
// POST game?id=<gid>: replace it. The body is only validated, never interpreted,
// and nothing here is ever reachable from the audience screen.
Scenario::Response copyWeb(const Scenario::Request &in,bool post) {
  if(!post) {
    if(!lock||xSemaphoreTake(lock,pdMS_TO_TICKS(40))!=pdTRUE)return bad(503,"busy");
    Scenario::Response out;
    if(!originalActiveLocked())out=bad(409,"off");
    else if(copyWanted!=Job::Save||(writes.busy()&&running!=Job::Save))out=bad(409,"busy");
    else {
      Show::Copy::View view;
      auto bytes=loadCopy(view);
      if(!bytes)out=bad(404,"none");
      else {
        const size_t cap=view.length+128;
        auto body=TaskMemory::buffer(cap);
        if(!body)out=bad(503,"memory");
        else {
          OperatorApi::Out w(body.get(),cap);
          w.raw("{\"res\":\"ok\",\"id\":");w.str(view.id);w.raw(",\"copy\":");
          for(size_t i=0;i<view.length;++i)w.put(view.body[i]);w.put('}');
          if(w.overflow)out=bad(503,"memory");
          else{out.body=std::move(body);out.length=w.len;}
        }
      }
    }
    xSemaphoreGive(lock);return out;
  }
  char id[Show::Copy::IdSize]={};
  if(!Scenario::queryText(in.query,"id",id,sizeof id)||!Show::Copy::validId(id))return bad(400,"invalid");
  // The stored record is built before the lock is taken.
  const size_t cap=Show::Copy::Head+in.length+4;
  auto record=in.length&&in.length<=Show::Copy::Max?TaskMemory::buffer(cap):TaskMemory::Buffer();
  if(!record)return bad(in.length>Show::Copy::Max?413:400,in.length>Show::Copy::Max?"too_large":"invalid");
  Show::Copy::Res why=Show::Copy::Res::Ok;
  const size_t size=Show::Copy::encode(reinterpret_cast<uint8_t*>(record.get()),cap,id,in.body,in.length,&why);
  if(!size)return bad(why==Show::Copy::Res::TooLarge?413:400,Show::Copy::resName(why));
  if(!lock||xSemaphoreTake(lock,pdMS_TO_TICKS(40))!=pdTRUE)return bad(503,"busy");
  Scenario::Response out;
  if(!originalActiveLocked())out=bad(409,"off");
  else if(exitQueued||(writes.busy()&&running==Job::CopyWrite))out=bad(409,"busy");
  else {
    copyIn=std::move(record);copyInSize=size;copyWanted=Job::CopyWrite;
    copyState=CopyPending;snprintf(copyId,sizeof copyId,"%s",id);
    out.length=snprintf(out.fallback,sizeof out.fallback,"{\"res\":\"ok\"}");
  }
  xSemaphoreGive(lock);return out;
}

Scenario::Response originalWeb(const Scenario::Request &in,const char *token,bool marker,OperatorWeb::Peer peer,const char *origin,const char *host) {
  const bool get=!strcmp(in.method,"GET"),post=!strcmp(in.method,"POST");
  if((get||post)&&!strcmp(in.route,"game")) {
    if(post&&(!marker||!originMatches(origin,host,peer.tls)))return bad(403,"forbidden");
    if(!operatorAuthorizedDevice(token,peer))return bad(401,"auth");
    return copyWeb(in,post);
  }
  const bool pub=get&&!strcmp(in.route,"public"),state=get&&!strcmp(in.route,"state");
  const bool tx=post&&!strcmp(in.route,"tx");
  const bool doc=(post&&!strcmp(in.route,"doc"))||tx,cmd=post&&!strcmp(in.route,"cmd");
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
    if((!tx&&(!Scenario::queryNumber(in.query,"rev",rev)||
       !Scenario::queryNumber(in.query,"score",score,true)||score>1))||
       !Show::validJson(in.body,in.length))return bad(400,"invalid");
    nextHall=projectDocument(in.body,in.length,nextScores);if(!nextHall)return bad(400,"invalid");
  }
  uint32_t txid=0;
  if(cmd){char probe[16]={};if(Show::arg(in.body,"tx",probe,sizeof probe)&&(!Show::u32Arg(in.body,"tx",txid)||!txid))return bad(400,"invalid");}
  if(!lock||xSemaphoreTake(lock,pdMS_TO_TICKS(20))!=pdTRUE)return bad(503,"busy");
  Show::Res res=Show::Res::Ok;
  uint8_t actor=255,round=0,action=0;
  bool busy=false,closing=false,dup=false;
  if(pub){
    // The hall reports what it drew: seq of the document, files it could not
    // show and an edition mismatch. Only these three small numbers are kept.
    uint32_t seq=0,missing=0,edition=0;
    if(Scenario::queryNumber(in.query,"s",seq)){
      Scenario::queryNumber(in.query,"m",missing,true);Scenario::queryNumber(in.query,"e",edition,true);
      hallSeen.at=in.now;hallSeen.seq=seq;hallSeen.missing=uint16_t(missing>999?999:missing);
      hallSeen.edition=uint8_t(edition>3?3:edition);hallSeen.seen=1;
    }
  }
  if((doc||cmd)&&exitQueued){if(cmd&&!strcmp(op,"exit"))closing=true;else{busy=true;startWhy=10;}}
  else if(tx){
    if(!game){res=Show::Res::Off;}
    else{
      const auto before=core.live;
      const auto t=Show::transact(*game,core,txlog,in.query,in.body,in.length,in.now);
      res=t.res;dup=t.dup;
      if(res==Show::Res::Ok&&!dup){
        hall=std::move(nextHall);hallScores=nextScores;++change;
        round=core.live.roundToken;(void)before;
      }
    }
  }
  else if(doc){
    res=core.showHold?Show::Res::Invalid:game?Show::writeDoc(*game,rev,in.body,in.length,score?&core:nullptr,in.query):Show::Res::Off;
    if(res==Show::Res::Ok){hall=std::move(nextHall);hallScores=nextScores;++change;}
  } else if(cmd) {
    if(!strcmp(op,"enter")){
      long replace=0; Show::intArg(in.body,"replaceLegacy",replace);
      if(!originalActiveLocked()&&!start(in.now,replace==1))busy=true;
    }
    else if(!originalActiveLocked())res=Show::Res::Off;
    else if(txid&&Show::txFind(txlog,txid)){dup=true;}
    else if(!strcmp(op,"exit")){exitQueued=true;retryAt=in.now;closing=true;}
    else {
      long n=0,slots=0;
      if(!strcmp(op,"teams")&&Show::intArg(in.body,"n",n)&&n>=2&&n<=long(Show::Teams)){
        // Keep enough slots for every bound button instead of refusing the game.
        slots=n;while(slots<=long(Show::Teams)&&!canResizeTeams(uint8_t(slots)))++slots;
        if(slots>long(Show::Teams))slots=0;
      }
      if((!strcmp(op,"teams")&&(n<2||n>long(Show::Teams)||!slots))||
         ((!strcmp(op,"arm")||!strcmp(op,"again"))&&!game->qid))res=Show::Res::Invalid;
      else {
        const auto before=core.live;res=Show::command(*game,core,in.body,in.now,unsigned(slots));
        if(res==Show::Res::Ok){
          ++change;round=core.live.roundToken;
          if(!strcmp(op,"reset"))Show::txClear(txlog);
          Show::txRemember(txlog,txid,game->rev);
          if(!strcmp(op,"arm")&&core.live.phase==2)action=3;
          if(!strcmp(op,"wrong")){action=7;actor=before.team?before.team-1:255;}
          if(!strcmp(op,"teams"))core.refreshMask();
          if(!strcmp(op,"reset")){hall.reset();hallScores=false;core.complete(9,-1,in.now);core.cueActive=false;}
        }
      }
    }
  }
  OperatorApi::Out out(body.get(),ReplyMax);
  if(!pub){out.raw("{\"res\":");out.str(closing?"pending":busy?"busy":dup?"dup":Show::resName(res));if(busy&&!strcmp(op,"enter")){out.raw(",\"why\":");out.num(long(startWhy));}out.raw(",\"state\":");}
  render(out,in.now,pub);
  if(!pub)out.put('}');
  xSemaphoreGive(lock);
  if(action)event(actor,false,round,action);
  if(out.overflow)return bad(503,"memory");
  Scenario::Response result;result.status=closing?202:busy?409:res==Show::Res::Stale||res==Show::Res::Off?409:res==Show::Res::Invalid?400:200;
  result.body=std::move(body);result.length=out.len;return result;
}
}
