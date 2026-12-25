#include "RuntimeContext.h"
#include "ScenarioRuntime.h"
#include "OriginalRuntime.h"
#include "../arena/ScenarioService.h"
#include "../arena/MediaShelf.h"
#include "../../../WirelessCommon/OtaFlash.h"
#include "../arena/ScenarioHostGesture.h"
#include "SessionNvs.h"
#include "SettingsWork.h"
#include "PhoneGame.h"
#include "SettingsNvs.h"
#include <mbedtls/sha256.h>
#include <unistd.h>

namespace BrainRingRuntime {
namespace {
class ScenarioFiles:public Scenario::Files {
public:
  bool exists(const std::string &path)override {return quizFilesystemReady()&&LittleFS.exists(path.c_str());}
  size_t size(const std::string &path)override {
    if(!quizFilesystemReady())return Scenario::Missing;File f=LittleFS.open(path.c_str(),"r");if(!f)return Scenario::Missing;const size_t n=f.size();f.close();return n;
  }
  bool read(const std::string &path,size_t offset,void *out,size_t bytes)override {
    if(!quizFilesystemReady())return false;File f=LittleFS.open(path.c_str(),"r");if(!f||offset>f.size()||bytes>f.size()-offset||!f.seek(offset)){f.close();return false;}
    // PSRAM owns the large objects, but flash I/O uses a small internal buffer.
    uint8_t chunk[512];size_t done=0;bool ok=true;
    while(done<bytes){size_t n=std::min(sizeof chunk,bytes-done);if(f.read(chunk,n)!=n){ok=false;break;}memcpy(static_cast<uint8_t*>(out)+done,chunk,n);done+=n;}
    f.close();return ok;
  }
  bool write(const std::string &path,const void *data,size_t bytes,bool append=false)override {
    if(!quizFilesystemReady())return false;File f=LittleFS.open(path.c_str(),append?"a":"w");if(!f)return false;
    const size_t expected=f.size()+bytes;uint8_t chunk[512];size_t done=0;bool ok=true;
    while(done<bytes){size_t n=std::min(sizeof chunk,bytes-done);memcpy(chunk,static_cast<const uint8_t*>(data)+done,n);if(f.write(chunk,n)!=n){ok=false;break;}done+=n;}
    f.flush();ok=ok&&f.size()==expected;f.close();return ok;
  }
  bool replace(const std::string &from,const std::string &to)override{return quizFilesystemReady()&&LittleFS.rename(from.c_str(),to.c_str());}
  bool truncate(const std::string &path,size_t n)override{return quizFilesystemReady()&&::truncate((std::string("/littlefs")+path).c_str(),n)==0;}
  bool remove(const std::string &path)override{return quizFilesystemReady()&&LittleFS.remove(path.c_str());}
  std::vector<std::string> list(const std::string &prefix)override {
    std::vector<std::string> out;if(!quizFilesystemReady())return out;File root=LittleFS.open("/");
    for(File f=root.openNextFile();f;f=root.openNextFile()){std::string name=f.name();if(name.empty()||name[0]!='/')name='/'+name;if(!f.isDirectory()&&name.rfind(prefix,0)==0)out.push_back(name);f.close();}root.close();return out;
  }
  size_t free()override{return quizFilesystemReady()?LittleFS.totalBytes()-LittleFS.usedBytes():0;}
  int replicaSlot(const std::string &path){if(path==Scenario::CheckpointStore::path(0))return 0;if(path==Scenario::CheckpointStore::path(1))return 1;return -1;}
  bool hasReplica(const std::string &path)override{const int slot=replicaSlot(path);if(slot<0)return false;SettingsNvs backend("brsession2");return backend.readSize(slot)!=0;}
  bool readReplica(const std::string &path,void *out,size_t n)override {
    const int slot=replicaSlot(path);if(slot<0)return false;SettingsNvs backend("brsession2");
    const size_t stored=backend.readSize(slot);if(!stored||stored>6500)return false;
    auto buffer=TaskMemory::internalBuffer(stored);if(!buffer||!backend.read(slot,reinterpret_cast<uint8_t*>(buffer.get()),stored))return false;
    return SessionNvs<SettingsNvs>::unpack(reinterpret_cast<uint8_t*>(buffer.get()),stored,static_cast<uint8_t*>(out),n);
  }
  bool writeReplica(const std::string &path,const void *data,size_t n)override {
    const int slot=replicaSlot(path);if(slot<0)return false;
    auto buffer=TaskMemory::buffer(n+(n+126)/127+8);if(!buffer)return false;
    const size_t packed=SessionNvs<SettingsNvs>::pack(static_cast<const uint8_t*>(data),n,reinterpret_cast<uint8_t*>(buffer.get()));
    // Large scenario journals remain in the verified FS slots. A bounded NVS
    // replica must never starve Bluetooth/flash's internal allocation budget.
    if(packed>6500)return false;
    // The replica is optional; never let it fill NVS needed by OTA/settings.
    // Without room the older copy goes too: it is worth less than a pairing.
    if(!settingsStorageHeadroom(packed)){
      if(hasReplica(path))settingsStorageErase("brsession2",slot?"slot1":"slot0");
      if(!settingsStorageHeadroom(packed))return false;
    }
    auto internal=TaskMemory::internalBuffer(packed);if(!internal)return false;
    memcpy(internal.get(),buffer.get(),packed);buffer.reset();SettingsNvs backend("brsession2");
    return backend.write(slot,reinterpret_cast<uint8_t*>(internal.get()),packed);
  }
} scenarioFiles;
SemaphoreHandle_t scenarioFilesLock=nullptr;
// Web requests take turns here. A save holds only the files lock, for as long
// as the flash needs; screens and presses must not wait for it.
SemaphoreHandle_t scenarioTurnLock=nullptr;
} // namespace
// Once per boot, before any game starts: keep the score of a game the retired
// «Покоління» mode of 588 left unfinished (see arena/LegacyOriginal.h).
uint8_t scenarioMigrateLegacyOriginal(){return Scenario::LegacyOriginal::migrate(scenarioFiles);}
namespace {
TaskMemory::Object<Scenario::Service> scenario;
TaskMemory::Object<Scenario::MediaRelay> relay; // guarded by relayLock only: a copy never waits for flash
SemaphoreHandle_t relayLock{};
// Pictures can only use the slot that no firmware needs any more.
class IdleSlot:public Scenario::ShelfFlash {
  const esp_partition_t *part=nullptr;
public:
  size_t size()override{if(!part)part=esp_ota_get_next_update_partition(nullptr);return part?part->size:0;}
  bool usable(){const auto *running=esp_ota_get_running_partition();return size()&&running&&running->address!=part->address;}
  bool read(size_t at,void *out,size_t n)override{
    // PSRAM keeps the large objects; flash I/O uses a small internal buffer.
    uint8_t block[512];for(size_t done=0;done<n;){const size_t len=std::min(sizeof block,n-done);if(!usable()||esp_partition_read(part,at+done,block,len)!=ESP_OK)return false;memcpy(static_cast<uint8_t*>(out)+done,block,len);done+=len;}return true;
  }
  bool write(size_t at,const void *data,size_t n)override{
    uint8_t block[512];for(size_t done=0;done<n;){const size_t len=std::min(sizeof block,n-done);memcpy(block,static_cast<const uint8_t*>(data)+done,len);if(!usable()||esp_partition_write(part,at+done,block,len)!=ESP_OK)return false;done+=len;}return true;
  }
  bool erase(size_t at,size_t n)override{const bool ok=usable()&&esp_partition_erase_range(part,at,n)==ESP_OK;vTaskDelay(1);return ok;}
  bool digest(size_t at,size_t n,uint8_t *out)override{
    if(!usable())return false;mbedtls_sha256_context ctx;mbedtls_sha256_init(&ctx);mbedtls_sha256_starts_ret(&ctx,0);uint8_t block[512];bool ok=true;
    for(size_t done=0;done<n&&ok;){const size_t len=std::min(sizeof block,n-done);ok=esp_partition_read(part,at+done,block,len)==ESP_OK;if(ok)mbedtls_sha256_update_ret(&ctx,block,len);done+=len;}
    mbedtls_sha256_finish_ret(&ctx,out);mbedtls_sha256_free(&ctx);return ok;
  }
} idleSlot;
TaskMemory::Object<Scenario::MediaShelf> shelf; // guarded by relayLock
const char *shelfBlocked(bool write){
  // Until the running firmware is confirmed the slot holds the way back.
  if(!managedBootHealthy()||!idleSlot.usable())return "unconfirmed";
  if(managedReserved())return managedSlotForPictures()?"wait":"update";
  if(!write)return nullptr;
  if(!lock||xSemaphoreTake(lock,pdMS_TO_TICKS(20))!=pdTRUE)return "game";
  const bool busy=(scenario&&scenario->active())||(core.live.phase!=0&&core.live.phase!=7)||originalActiveLocked()||desktopActive()||suiteActive();
  xSemaphoreGive(lock);return busy?"game":nullptr;
}
bool takeGame(void *){return lock&&xSemaphoreTake(lock,pdMS_TO_TICKS(30))==pdTRUE;}
void releaseGame(void *){xSemaphoreGive(lock);}
bool unavailable(void *){return suiteActive()||managedBusy()||desktopActive()||operatorFixedArenaActive()||originalActiveLocked();}
Scenario::HardwareStatus hardwareNow; // guarded by the game lock
bool resizeAllowed(void *,unsigned count,bool starting){
  return starting?canStartScenarioRoster(count):canResizeTeams(count);
}
bool sha(const uint8_t *in,size_t n,uint8_t *out){return mbedtls_sha256_ret(in,n,out,0)==0;}
uint32_t randomSession(){return esp_random();}
struct FilesGuard {
  bool held=false;decltype(scenarioFilesLock) gate;
  explicit FilesGuard(TickType_t wait=0,decltype(scenarioFilesLock) use=scenarioFilesLock):gate(use){held=gate&&xSemaphoreTake(gate,wait)==pdTRUE;}
  ~FilesGuard(){if(held)xSemaphoreGive(gate);}
};
Scenario::HostGesture scenarioHost;
uint32_t pageHostAt=0;bool pageHostDown=false;
int cueFor(Scenario::Result result,uint8_t phase,bool hold) {
  if(result!=Scenario::Accepted)return -1;
  return phase==Scenario::Answer?(hold?7:6):phase==Scenario::Ready?1:phase==Scenario::Open?4:2;
}
bool canRecord(uint32_t now) {
  if(!scenario||!scenario->game||scenario->recoveryFailed)return false;
  if(scenario->room()||scenario->game->state!=Scenario::Running)return true;
  auto &g=*scenario->game;
  if(!g.paused){g.timerWasRunning=g.timer.running;g.consultWasRunning=g.consult.running;Scenario::timerFreeze(g.timer,now);Scenario::timerFreeze(g.consult,now);g.paused=g.technical=true;Scenario::touch(g,core);Scenario::project(g,core,now);}
  return false;
}
bool sameOrigin(const char *origin,const char *host,bool tls) {
  if(!origin||!*origin)return true; // native transports do not send Origin
  if(!host||!*host)return false;
  const std::string expected=std::string(tls?"https://":"http://")+host;
  return expected==origin;
}
}
void scenarioBegin() {
  if(!scenarioFilesLock)scenarioFilesLock=xSemaphoreCreateMutex();
  if(!scenarioTurnLock)scenarioTurnLock=xSemaphoreCreateMutex();
  if(!relayLock)relayLock=xSemaphoreCreateMutex();
  if(!relay)relay=TaskMemory::make<Scenario::MediaRelay>();
  if(!shelf)shelf=TaskMemory::make<Scenario::MediaShelf>(idleSlot,shelfBlocked);
  if(!scenario){scenario=TaskMemory::make<Scenario::Service>(scenarioFiles,core,esp_random()|1u);if(scenario){scenario->bindClassicHall();scenario->acquire=takeGame;scenario->release=releaseGame;scenario->busy=unavailable;scenario->quiet=[](void *){return originalActiveLocked();};scenario->teamsAllowed=resizeAllowed;scenario->devices=[](void *,Scenario::HardwareStatus &out){out=hardwareNow;};scenario->hash=sha;scenario->random=randomSession;}}
}
// Radio sessions belong to the loop task; web tasks only see this copy.
void scenarioHardware(uint32_t now) {
  static uint32_t last=0;static ButtonHealth buttons[BrainRadio::BUTTON_CAPACITY];
  if(last&&uint32_t(now-last)<500)return;
  last=now|1;
  Scenario::HardwareStatus next;next.input=inputSourceMode();
  const unsigned count=buttonHealth(buttons,BrainRadio::BUTTON_CAPACITY,now);
  for(unsigned i=0;i<count;++i)next.add(buttons[i].role,buttons[i].linked,buttons[i].sleeping,buttons[i].percent);
  xSemaphoreTake(lock,portMAX_DELAY);hardwareNow=next;xSemaphoreGive(lock);
}
bool scenarioActiveLocked(){return scenario&&scenario->active();}
// BLE 0x70 byte 4 (Android TeamRosterState): 0x80 says the high nibble
// is authoritative. 80=Classic, A0=fixed tournament, 90=Scenario,
// B0=paused Scenario, F0=technical pause, C0=checkpoint unreadable
// (parked, not a final result). Legacy lamps leave it zero.
uint8_t scenarioTeamFlagsLocked(){
  if(sessionRecoveryBlockedLocked())return TeamRecoveryBlocked;
  if(!scenarioActiveLocked())return operatorFixedArenaActive()?0xa0:0x80;
  const auto &g=*scenario->game;
  if(g.state!=Scenario::Running||!g.paused)return 0x90;
  return g.technical?0xf0:0xb0;
}
uint32_t scenarioSessionLocked(){return scenarioActiveLocked()?scenario->game->sessionId:0;}
bool scenarioCurrentLocked(){return !scenario||scenario->current();}
bool scenarioRecoveryFailedLocked(){
  // A missing question file still permits an explicit score-only finish.
  // Until then, never save this temporary fault over the good checkpoint.
  return scenarioActiveLocked()&&(scenario->recoveryFailed||
         (scenario->game->state==Scenario::Running&&!scenario->package));
}
void scenarioSyncLocked(uint32_t now){if(scenario)scenario->sync(now);}
void scenarioClassicRulesLocked(ControllerCore &copy){if(scenarioActiveLocked())Scenario::restoreClassic(*scenario->game,copy);}
int scenarioPressLocked(unsigned t,uint32_t now) {
  if(!scenarioActiveLocked()||!scenario->package||!canRecord(now))return -1;
  scenario->tap(uint8_t(t));
  return Scenario::press(*scenario->game,core,*scenario->package,t,now);
}
int scenarioTickLocked(uint32_t now) {
  if(!scenarioActiveLocked()||!scenario->package||!canRecord(now))return 0;
  const auto phase=scenario->game->phase;
  const bool changed=Scenario::tick(*scenario->game,core,*scenario->package,now);
  return changed?(phase==Scenario::Answer?5:3):0;
}
namespace {
int applyHostIntent(Scenario::HostGesture::Intent intent,uint32_t now) {
  if(intent==Scenario::HostGesture::None||!scenarioActiveLocked()||!scenario->package||!canRecord(now))return -1;
  auto &g=*scenario->game;const auto phase=g.phase;const bool held=intent==Scenario::HostGesture::Hold;
  const auto result=Scenario::host(g,core,*scenario->package,held,now);
  if(result==Scenario::Accepted)scenarioHost.accepted(g,now,phase);
  return cueFor(result,phase,held);
}
}
int scenarioHostTapLocked(uint32_t now) {
  if(scenario&&scenario->tap(32))return -1;
  if(!scenarioActiveLocked()||!scenario->package||!scenarioHost.begin(*scenario->game,core,now))return -1;
  return applyHostIntent(scenarioHost.release(*scenario->game,core,now),now);
}
void scenarioCancelHostLocked(){scenarioHost.cancel();pageHostDown=false;}
int scenarioHostPollLocked(uint32_t now) {
  if(!scenarioActiveLocked()||!scenario->package){scenarioHost.cancel();return -1;}
  return applyHostIntent(scenarioHost.poll(*scenario->game,core,now),now);
}
int scenarioHostEdgeLocked(bool down,uint32_t now) {
  if(!scenarioActiveLocked()||!scenario->package){scenarioHost.cancel();return -1;}
  if(scenario->pageGame()){ // the page decides; the engine must not open or judge
    scenarioHost.cancel();
    if(down)pageHostAt=now;else if(pageHostDown)scenario->tap(uint32_t(now-pageHostAt)>=800?33:32);
    pageHostDown=down;return -1;
  }
  if(down){scenarioHost.begin(*scenario->game,core,now);return -1;}
  return applyHostIntent(scenarioHost.release(*scenario->game,core,now),now);
}
void scenarioCaptureLocked(Scenario::Game &g,Scenario::CommandLedger &ledger,uint32_t now) {
  if(!scenario||!scenario->game){g=Scenario::Game();ledger=Scenario::CommandLedger();return;}
  g=*scenario->game;ledger=scenario->ledger;Scenario::prepareCheckpoint(g,now);
}
void scenarioStoredLocked(const Scenario::Game &g,bool ok){if(scenario)scenario->stored(g,ok);}
bool scenarioSave(const uint8_t *classic,const ControllerCore &captured,const Scenario::Game &g,const Scenario::CommandLedger &ledger) {
  FilesGuard guard(pdMS_TO_TICKS(2000));return guard.held&&scenario&&scenario->save(classic,captured,g,ledger);
}
bool scenarioLoad(uint8_t *record,bool &exists) {
  // Only permit legacy migration after verified absence, not an I/O outage.
  FilesGuard guard(pdMS_TO_TICKS(2000));if(!guard.held){exists=true;return false;}
  Scenario::CheckpointStore storage(scenarioFiles);exists=!quizFilesystemReady()||storage.exists();
  return storage.load(record); // NVS can still supply a good checkpoint.
}
bool scenarioReclaimStorage() {
  if(settingsStorageAvailable()>=SettingsStorageReserveEntries)return false;
  FilesGuard guard(pdMS_TO_TICKS(2000));if(!guard.held)return false;
  Scenario::CheckpointStore storage(scenarioFiles);if(!storage.filesHoldLatest())return false;
  const size_t before=settingsStorageAvailable();settingsStorageReclaim();const size_t after=settingsStorageAvailable();
  quizLog("SETTINGS NVS reclaim available=%u->%u",unsigned(before),unsigned(after));
  return after>before;
}
bool scenarioRestoreLocked(const Scenario::Game &g,const Scenario::CommandLedger &ledger,uint32_t now) {
  FilesGuard guard(pdMS_TO_TICKS(2000));return guard.held&&scenario&&scenario->restore(g,ledger,now);
}
// Buttons can be pressed right now: pictures must leave the air to them.
struct Play {bool running,open;};
static Play playState() {
  static std::atomic<uint8_t> last{0};
  if(lock&&xSemaphoreTake(lock,pdMS_TO_TICKS(5))==pdTRUE){
    const bool running=scenario&&scenario->game&&scenario->game->state==Scenario::Running&&!scenario->game->paused;
    last=uint8_t(running?scenario->game->phase==Scenario::Open?3:1:0);
    xSemaphoreGive(lock);
  }
  const uint8_t now=last;return {(now&1)!=0,(now&2)!=0};
}
// A request that is already allowed: from a signed-in screen or the paired phone.
static Scenario::Response answer(Scenario::Request &request,bool hall) {
  if(!scenario)return Scenario::error("memory",503);
  // The state of the game lives in memory under the game lock.
  if(!strcmp(request.route,"panel")||(!strcmp(request.method,"GET")&&(hall||!strcmp(request.route,"state")))){
    xSemaphoreTake(lock,portMAX_DELAY);request.recoveryBlocked=sessionRecoveryBlockedLocked();xSemaphoreGive(lock);
    return scenario->handle(request);
  }
  FilesGuard turn(pdMS_TO_TICKS(20),scenarioTurnLock);if(!turn.held)return Scenario::error("busy",503);
  if(!strcmp(request.route,"cmd")){
    request.files=false;
    xSemaphoreTake(lock,portMAX_DELAY);request.recoveryBlocked=sessionRecoveryBlockedLocked();xSemaphoreGive(lock);
    auto quick=scenario->handle(request);if(quick.status!=Scenario::NeedsFiles)return quick;
    request.files=true;
  }
  FilesGuard files(pdMS_TO_TICKS(20));if(!files.held)return Scenario::error("busy",503);
  xSemaphoreTake(lock,portMAX_DELAY);
  request.recoveryBlocked=sessionRecoveryBlockedLocked();
  const uint32_t oldSession=scenario->game?scenario->game->sessionId:0;
  xSemaphoreGive(lock);
  auto result=scenario->handle(request);
  if(request.recoveryBlocked&&result.status==200){xSemaphoreTake(lock,portMAX_DELAY);if(scenario->active()&&scenario->game->sessionId!=oldSession&&!scenario->recoveryFailed)sessionRecoveryResetLocked();xSemaphoreGive(lock);}
  return result;
}
Scenario::Response scenarioWeb(const Scenario::Request &original,const char *token,bool brHeader,OperatorWeb::Peer peer,const char *origin,const char *host) {
  Scenario::Request request=original;
  if(strcmp(request.method,"GET")&&(!brHeader||!sameOrigin(origin,host,peer.tls)))return Scenario::error("forbidden",403);
  const bool hall=!strcmp(request.route,"public")&&!strcmp(request.method,"GET"); // needs no login

  const bool media=!strncmp(request.route,"media",5);
  if(!hall&&!(media&&!strcmp(request.method,"GET")&&(!strcmp(request.route,"media")||!strcmp(request.route,"media-copy")))&&!operatorAuthorizedDevice(token,peer,request.device))return Scenario::error("busy",503);
  if(!media&&(strcmp(request.method,"GET")||!strcmp(request.route,"hello")))wirelessTouched(); // the host is here
  if(media||!strcmp(request.route,"state")){
    const Play play=playState();const bool hot=play.open;
    if(!relay||!relayLock||xSemaphoreTake(relayLock,media?pdMS_TO_TICKS(50):0)!=pdTRUE){if(media)return Scenario::error("busy",503);}
    else {
      Scenario::Response reply;
      if(media)reply=Scenario::MediaShelf::owns(request)?shelf?shelf->handle(request,play.running):Scenario::error("memory",503):relay->handle(request,hot,play.running);else request.relayWanted=request.device&&relay->pending(request.now,hot);
      xSemaphoreGive(relayLock);if(media)return reply;
    }
  }
  return answer(request,hall);
}

// One phone action at a time (PhoneGame.h). Closing a game writes its history
// to flash, so the shared worker does it and the loop only reports progress.
static PhoneGame::Ask phoneAsk;
static std::atomic<bool> phoneWorking{false};
static std::atomic<uint8_t> phoneResult{PhoneGame::Done};
bool phoneWorkBusy(){return phoneWorking.load();}
void runPhoneWork(){
  static uint32_t number=0;
  static const char *const names[]={"","session.finish","session.close","team.active","team.add"};
  uint8_t result=PhoneGame::Failed;
  // A press may move the revision between the snapshot and the command.
  for(unsigned attempt=0;attempt<4;++attempt){
    uint32_t boot=0,rev=0;unsigned teams=0;bool same=false;
    xSemaphoreTake(lock,portMAX_DELAY);
    if(scenario&&scenarioSessionLocked()==phoneAsk.session){scenario->sync(millis());same=true;boot=scenario->boot;rev=scenario->game->rev;teams=core.teamCount;}
    xSemaphoreGive(lock);
    if(!same){result=phoneAsk.action==PhoneGame::Close?PhoneGame::Done:PhoneGame::Refused;break;}
    char body[240];
    int n=snprintf(body,sizeof body,"{\"cid\":\"ble%08lx\",\"n\":%lu,\"op\":\"%s\",\"boot\":%lu,\"session\":%lu,\"expectedRev\":%lu",
      (unsigned long)boot,(unsigned long)++number,names[phoneAsk.action],(unsigned long)boot,(unsigned long)phoneAsk.session,(unsigned long)rev);
    if(phoneAsk.action==PhoneGame::TeamActive)n+=snprintf(body+n,sizeof body-n,",\"team\":%u,\"on\":%s",unsigned(phoneAsk.team),phoneAsk.on?"true":"false");
    if(phoneAsk.action==PhoneGame::TeamAdd)n+=snprintf(body+n,sizeof body-n,",\"name\":\"Команда %u\"",teams+1);
    n+=snprintf(body+n,sizeof body-n,"}");
    Scenario::Request request;request.method="POST";request.route="cmd";request.body=body;request.length=size_t(n);
    request.device=0x42524c45;request.now=millis();
    const auto reply=answer(request,false);
    if(reply.status==200){result=PhoneGame::Done;break;}
    result=reply.status==409&&!strstr(reply.text(),"\"storage\"")?PhoneGame::Refused:PhoneGame::Failed;
    if(!strstr(reply.text(),"\"stale\"")&&!strstr(reply.text(),"\"busy\""))break;
    vTaskDelay(pdMS_TO_TICKS(30));
  }
  phoneResult=result;phoneWorking=false;
}
uint8_t phoneGame(const uint8_t *payload,unsigned length){
  PhoneGame::Ask ask;
  if(!PhoneGame::decode(payload,length,ask))return 2;
  if(ask.action==PhoneGame::Report)return 0;
  if(sharedWorkBusy())return 11;
  xSemaphoreTake(lock,portMAX_DELAY);
  const bool same=scenarioSessionLocked()==ask.session,blocked=sessionRecoveryBlockedLocked()||originalActiveLocked();
  // Close only a result that is already safe in flash.
  const bool early=ask.action==PhoneGame::Close&&same&&!scenarioCurrentLocked();
  xSemaphoreGive(lock);
  if(!same||blocked)return 12;
  if(early)return 11;
  phoneAsk=ask;phoneResult=PhoneGame::Done;phoneWorking=true;
  if(schedulePhoneWork())return 0;
  phoneWorking=false;return 11;
}
void phoneGameStatus(uint8_t *b){
  xSemaphoreTake(lock,portMAX_DELAY);
  const uint32_t session=scenarioSessionLocked();
  uint8_t state=PhoneGame::None;
  if(originalActiveLocked()||sessionRecoveryBlockedLocked()||(session&&scenario->recoveryFailed))state=PhoneGame::Unavailable;
  else if(session)state=scenario->game->state==Scenario::Running?PhoneGame::Running:scenarioCurrentLocked()?PhoneGame::Finished:PhoneGame::Saving;
  xSemaphoreGive(lock);
  b[8]=phoneResult.load();memcpy(b+9,&session,4);b[19]=state|(phoneWorking.load()?PhoneGame::Working:0);
}
} // namespace BrainRingRuntime
