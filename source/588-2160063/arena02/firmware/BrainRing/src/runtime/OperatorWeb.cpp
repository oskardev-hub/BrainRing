// Runtime glue for the browser operator/projector API (OperatorApi.h).
// HTTP callbacks run on the async TCP task: they only try the game lock for a
// short time and answer 503 rather than delay the game loop. Cues (light/sound)
// are emitted after the lock is released, exactly as the PC UDP console does.
#include "RuntimeContext.h"
#include "OperatorApi.h"
#include "BrowserAccess.h"
#include <mbedtls/sha256.h>
#include "OperatorWeb.h"
#include "ClassicProgress.h"
#include "ScenarioRuntime.h"
#include "OriginalRuntime.h"

namespace BrainRingRuntime {
namespace {
using OperatorApi::BrowserAccess;
OperatorApi::State op;
BrowserAccess access;
SemaphoreHandle_t accessLock = nullptr;
struct Decision {
  uint8_t action = 0;
  uint32_t id = 0;
  BrowserAccess::Result result = BrowserAccess::Result::Invalid;
  BrowserAccess::Store next;
} decision;
TaskHandle_t accessWriter = nullptr;
bool accessBusy = false;

bool digest(const uint8_t *data, size_t size, uint8_t *out) {
  return mbedtls_sha256_ret(data,size,out,0)==0;
}
bool takeAccess(TickType_t delay=0) { return accessLock && xSemaphoreTake(accessLock,delay)==pdTRUE; }
void putId(uint8_t *out, uint32_t value) {
  for (unsigned i=0;i<4;++i) out[i]=uint8_t(value>>(i*8));
}
void storeAccess(void *) {
  for (;;) {
    ulTaskNotifyTake(pdTRUE,portMAX_DELAY);
    // Only this task reads the immutable proposal after it has been published.
    Preferences nvs;
    bool ok=false;
    if (nvs.begin("bropr",false)) {
      ok=nvs.putBytes("trust1",&decision.next,sizeof(decision.next))==sizeof(decision.next);
      nvs.end();
    }
    xSemaphoreTake(accessLock,portMAX_DELAY);
    if (ok) access.committed(decision.action,decision.id,decision.next);
    decision.result=ok?BrowserAccess::Result::Approved:BrowserAccess::Result::Storage;
    accessWriter=nullptr;
    accessBusy=false;
    xSemaphoreGive(accessLock);
    vTaskDelete(nullptr);
  }
}
uint32_t opBoot = 0;
uint32_t randomWord() { return esp_random(); }
void runtimeQuizEntry(ControllerCore &, uint32_t now) { enterQuiz(now); }
OperatorApi::Flags flagsLocked() {
  OperatorApi::Flags f;
  f.boot = opBoot;
  f.maintenance = suiteActive();
  f.scenariosActive=scenarioActiveLocked()||originalActiveLocked();f.scenariosSession=scenarioSessionLocked();
  f.recoveryFailed=sessionRecoveryBlockedLocked();
  f.available = !f.maintenance && !desktopActive() && !f.scenariosActive && !f.recoveryFailed;
  f.durable = classicCheckpointCurrentLocked() && operatorArenaCurrentLocked();
  f.heapFree = heap_caps_get_free_size(MALLOC_CAP_INTERNAL | MALLOC_CAP_8BIT);
  f.heapLargest = heap_caps_get_largest_free_block(MALLOC_CAP_INTERNAL | MALLOC_CAP_8BIT);
  f.heapMin = heap_caps_get_minimum_free_size(MALLOC_CAP_INTERNAL | MALLOC_CAP_8BIT);
  f.psramFree = heap_caps_get_free_size(MALLOC_CAP_SPIRAM);
  f.psramLargest = heap_caps_get_largest_free_block(MALLOC_CAP_SPIRAM);
  return f;
}
bool take() { return lock && xSemaphoreTake(lock, pdMS_TO_TICKS(30)) == pdTRUE; }
// Tournament record: what is in flash now (signature of revision + scores).
uint32_t arenaCommitted = 0;
bool arenaStoredActive = false;
uint32_t arenaSignature() {
  uint32_t h = (op.arena.rev * 2654435761u) ^ ClassicProgress::roster(core);
  for (unsigned i = 0; i < core.teamCount && i < Arena::MaxTeams; ++i) { h ^= uint32_t(core.scores[i]); h *= 16777619u; }
  return h ^ op.arena.stage;
}
} // namespace

// Called by the loop with the lock held, after inputs and timers.
void operatorArenaSync(uint32_t now) { if(originalActiveLocked())return;if(!scenarioActiveLocked())OperatorApi::arenaSync(op,core,now);scenarioSyncLocked(now); }
bool operatorFixedArenaActive(){return Arena::active(op.arena);}
bool operatorRetireFixedArenaLocked(uint32_t now){
  if(!Arena::retireForOriginal(op.arena,core,now))return false;
  op.check.end();
  op.screen=OperatorApi::Screen::Game;
  return true;
}
bool operatorArenaActive() { return Arena::active(op.arena)||scenarioActiveLocked()||originalActiveLocked(); }
bool operatorArenaSetupLocked() { return op.arena.stage == Arena::Setup; }
bool operatorArenaHostControlLocked() { return !scenarioActiveLocked()&&!originalActiveLocked()&&Arena::hostControlsGameplay(op.arena); }
bool operatorClassicActionAllowedLocked(uint8_t action) { return !scenarioActiveLocked()&&!originalActiveLocked()&&Arena::classicAllowed(op.arena, core, action); }
// The tournament never replaces the saved classic rules.
void operatorArenaClassicRules(ControllerCore &copy) { if (Arena::active(op.arena)) Arena::classicRules(op.arena, copy); }
bool operatorArenaCurrentLocked() {
  return (!Arena::active(op.arena) && !arenaStoredActive) || arenaSignature() == arenaCommitted;
}
bool operatorArenaPendingLocked(uint8_t *record, uint32_t &signature) {
  if (operatorArenaCurrentLocked()) return false;
  operatorArenaCaptureLocked(record, signature);
  return true;
}
void operatorArenaCaptureLocked(uint8_t *record, uint32_t &signature) {
  Arena::capture(op.arena, core);
  Arena::encode(op.arena, record);
  signature = arenaSignature();
}
void operatorArenaCheckpointCaptureLocked(Arena::Game &out) { out = op.arena; Arena::capture(out, core); }
void operatorArenaCheckpointRestoreLocked(const Arena::Game &value) {
  op.arena = value;
  arenaCommitted = arenaSignature();
  arenaStoredActive = Arena::active(op.arena);
}
void operatorArenaStored(uint32_t signature, bool active) { arenaCommitted = signature; arenaStoredActive = active; }
bool operatorArenaRestore(const uint8_t *record, uint32_t now) {
  if (!Arena::decode(op.arena, record, core, now)) return false;
  arenaStoredActive = Arena::active(op.arena);
  arenaCommitted = arenaSignature();
  return true;
}

void operatorBegin() {
  opBoot = esp_random() | 1;
  Preferences nvs;
  if (nvs.begin("bropr",true)) {
    BrowserAccess::Store saved;
    if (nvs.getBytesLength("trust1")==sizeof(saved) &&
        nvs.getBytes("trust1",&saved,sizeof(saved))==sizeof(saved) && saved.valid()) access.trusted=saved;
    nvs.end();
  }
  accessLock=xSemaphoreCreateMutex();
}

bool operatorAuthorizedDevice(const char *token,OperatorWeb::Peer peer,uint32_t &id) {
  id=0;
  // State reads hold this lock while they wait for the game: allow for both.
  if(!takeAccess(pdMS_TO_TICKS(60)))return false;
  const auto *device=access.authorized(token,peer.tls,millis());char proof[33]={};
  if(!device&&OperatorApi::cookieValue(peer.cookies,peer.tls,proof))device=access.credential(proof,peer.tls,digest);
  id=device?device->id:0;xSemaphoreGive(accessLock);return true;
}

bool operatorAccessRead(uint8_t index, uint8_t *frame) {
  if (!takeAccess()) return false;
  const uint32_t now=millis();
  access.expire(now);
  frame[3]=index;
  if (index==255) {
    for (const auto &p : access.pending) if (p.result==BrowserAccess::Result::Waiting) ++frame[4];
    if (const auto *p=access.waiting()) {
      putId(frame+5,p->device.id);
      frame[9]=uint8_t(p->comparison); frame[10]=uint8_t(p->comparison>>8);
      frame[11]=p->device.tls; putId(frame+12,p->device.ip);
    }
  } else if (index==254) {
    frame[4]=uint8_t(decision.result); putId(frame+5,decision.id); frame[16]=decision.action;
  } else if (index<BrowserAccess::Limit) {
    const auto &d=access.trusted.devices[index];
    putId(frame+5,d.id); frame[11]=d.tls; putId(frame+12,d.ip);
  }
  xSemaphoreGive(accessLock);
  return true;
}

bool operatorAccessDecide(uint8_t action, uint32_t id) {
  using Result=BrowserAccess::Result;
  if (action<1 || action>4 || (action==4 ? id!=0 : id==0) || !takeAccess()) return false;
  if (accessBusy) { xSemaphoreGive(accessLock); return false; }
  access.expire(millis());
  decision.action=action; decision.id=id;
  decision.result=access.proposal(action,id,decision.next);
  if (decision.result==Result::Approved) {
    if (!accessWriter && xTaskCreate(storeAccess,"br-browser",3072,nullptr,1,&accessWriter)!=pdPASS)
      decision.result=Result::Storage;
    else {
      decision.result=Result::Waiting; accessBusy=true;
      xTaskNotifyGive(accessWriter);
    }
  }
  xSemaphoreGive(accessLock);
  return true;
}

void operatorAccessUpdate(uint32_t now) {
  static uint32_t sentAt=0, sentId=0, sentEpoch=UINT32_MAX;
  static uint8_t sentCount=0;
  if (!lock || xSemaphoreTake(lock,0)!=pdTRUE) return;
  const bool ready=connected&&statusSubscribed&&!pendingAck&&!pendingReject&&!suiteActive();
  const uint32_t epoch=blePeer.epoch;
  xSemaphoreGive(lock);
  if (!ready || (epoch==sentEpoch&&uint32_t(now-sentAt)<750)) return;
  uint8_t frame[20]={0x67,4,3};
  if (!operatorAccessRead(255,frame)) return;
  const auto id=uint32_t(frame[5])|(uint32_t(frame[6])<<8)|(uint32_t(frame[7])<<16)|(uint32_t(frame[8])<<24);
  if (epoch==sentEpoch&&sentId==id&&sentCount==frame[4]&&(!id||uint32_t(now-sentAt)<3000)) return;
  ControllerCore::checksum(frame);
  if (notifyFrame(frame,sizeof(frame),epoch)) { sentEpoch=epoch; sentAt=now; sentId=id; sentCount=frame[4]; }
}

bool operatorCheckPress(uint8_t team, uint32_t now) { return op.check.press(core, team, now); }
bool operatorCheckActive() { return op.check.active(core); }
void operatorCheckEnd() { op.check.end(); }
bool operatorCheckFlash(uint32_t now, uint32_t &color) { return op.check.flash(core, now, color); }

OperatorWeb::Reply operatorWeb(OperatorWeb::Route route, const char *token, bool brHeader,
                               const char *body, char *out, size_t cap, OperatorWeb::Peer peer) {
  using namespace OperatorApi;
  OperatorWeb::Reply reply;
  Out o(out, cap);
  if (route != OperatorWeb::Route::Public && route != OperatorWeb::Route::State && !brHeader) {
    reply.status = 403; o.raw("{\"res\":\"forbidden\"}"); return reply;
  }
  const uint32_t wall=millis();
  if (route != OperatorWeb::Route::Public && route != OperatorWeb::Route::State) wirelessTouched();
  if (route==OperatorWeb::Route::Pair) {
    if (!takeAccess(pdMS_TO_TICKS(20))) { reply.status=503; o.raw("{\"res\":\"busy\"}"); return reply; }
    reply=browserPair(access,body,o,peer,wall,randomWord,digest);
    xSemaphoreGive(accessLock);
    return reply;
  }
  const bool secured=route!=OperatorWeb::Route::Public;
  if (secured&&!takeAccess(pdMS_TO_TICKS(20))) { reply.status=503; o.raw("{\"res\":\"busy\"}"); return reply; }
  if (secured&&!access.authorized(token,peer.tls,wall)) {
    xSemaphoreGive(accessLock); reply.status=401; o.raw("{\"res\":\"auth\"}"); return reply;
  }
  if (route==OperatorWeb::Route::Logout) {
    access.logout(token); reply.clearCookie=true; o.raw("{}"); xSemaphoreGive(accessLock); return reply;
  }
  if (!take()) {
    if (secured) xSemaphoreGive(accessLock);
    reply.status=503; o.raw("{\"res\":\"busy\"}"); return reply;
  }
  const uint32_t now = managedSnapshotTime(wall);
  int action = -1; uint8_t team = 0, roundToken = 0;
  switch (route) {
    case OperatorWeb::Route::Public:
      if(!originalActiveLocked())arenaSync(op, core, now);
      publicState(o, op, core, now, flagsLocked());
      break;
    case OperatorWeb::Route::State:
      if(!originalActiveLocked())arenaSync(op, core, now);
      operatorState(o, op, core, now, flagsLocked());
      break;
    default: {
      const Flags f = flagsLocked();
      char requested[24]={};field(body,"op",requested,sizeof requested);
      const bool explicitRecovery=f.recoveryFailed&&!strcmp(requested,"restart")&&!f.maintenance&&!desktopActive();
      const Outcome result = request(op, core, body, f.available||explicitRecovery, now, randomWord, runtimeQuizEntry, canResizeTeams);
      if(explicitRecovery&&result.result==Result::Accepted)sessionRecoveryResetLocked();
      if (result.result == Result::Accepted) { action = result.action; team = result.team; roundToken = result.token; }
      const bool ok = result.result == Result::Accepted || result.result == Result::Duplicate;
      o.raw("{\"ok\":"); o.boolean(ok); o.raw(",\"res\":\""); o.raw(resultName(result.result)); o.raw("\",\"state\":");
      operatorState(o, op, core, now, flagsLocked());
      o.raw("}");
    }
  }
  xSemaphoreGive(lock);
  if (secured) xSemaphoreGive(accessLock);
  // Same cue path as the UDP operator: verdict cues carry the judged team.
  if (action > 0) event((action == 6 || action == 7) && team ? team - 1 : 255, false, roundToken, uint8_t(action));
  if (o.overflow) { reply.status = 500; out[0] = 0; }
  return reply;
}
} // namespace BrainRingRuntime
