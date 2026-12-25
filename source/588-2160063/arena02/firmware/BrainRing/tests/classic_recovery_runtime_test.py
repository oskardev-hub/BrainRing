"""Exercise the real runtime storage worker with interrupted NVS/FS writes."""
from pathlib import Path
import subprocess
import tempfile


runtime = Path(__file__).resolve().parents[1] / "src/runtime"
implementation = (runtime / "SettingsRuntime.cpp").read_text()
implementation = "\n".join(line for line in implementation.splitlines() if not line.startswith("#include"))
# The real power-on quiz entry (RuntimeState.cpp), appended inside the runtime namespace.
state = (runtime / "RuntimeState.cpp").read_text()
start = state.index("void enterQuiz(uint32_t now) {")
end = state.index("\n}\n", start) + 3
enter_quiz = state[start:end]
implementation += "\nnamespace BrainRingRuntime {\n" + enter_quiz + "}\n"

fakes = r'''
#include "ClassicProgress.h"
#include "SessionProgress.h"
#include "SessionNvs.h"
#include "../arena/ScenarioCheckpoint.h"
#include "ArenaTournament.h"
#include "../../../WirelessCommon/DiagnosticEvent.h"
#include "SettingsReplicas.h"
#include "SettingsWork.h"
#include "TaskMemory.h"
#include "BlePeer.h"
#include <cassert>
#include <cstdio>
#include <map>
#include <string>
#include <vector>

using Slots = std::map<std::pair<std::string, int>, std::vector<uint8_t>>;
Slots nvsSlots, fsSlots;
bool failNvs = false;
bool failFiles = false;

struct Backend {
  Slots &slots;
  const char *name;
  bool &fail;
  size_t readSize(int slot) { const auto it=slots.find({name,slot}); return it==slots.end()?0:it->second.size(); }
  bool read(int slot, uint8_t *data, size_t size) {
    const auto it = slots.find({name, slot});
    if (it == slots.end() || it->second.size() != size) return false;
    memcpy(data, it->second.data(), size);
    return true;
  }
  bool write(int slot, const uint8_t *data, size_t size) {
    slots[{name, slot}] = std::vector<uint8_t>(data, data + (fail ? size / 2 : size));
    return !fail;
  }
};

struct SettingsNvs : Backend {
  explicit SettingsNvs(const char *ns) : Backend{nvsSlots, ns, failNvs} {}
};
struct SettingsFiles : Backend {
  explicit SettingsFiles(const char *prefix) : Backend{fsSlots, prefix, failFiles} {}
  bool exists(int slot) {return slots.count({name,slot})!=0;}
};

struct CompleteFiles:Scenario::Files {
  size_t size(const std::string &p)override{auto i=fsSlots.find({p,0});return i==fsSlots.end()?Scenario::Missing:i->second.size();}
  bool read(const std::string &p,size_t at,void *out,size_t n)override{auto i=fsSlots.find({p,0});if(i==fsSlots.end()||at>i->second.size()||n>i->second.size()-at)return false;memcpy(out,i->second.data()+at,n);return true;}
  bool write(const std::string &p,const void *data,size_t n,bool append=false)override{auto &v=fsSlots[{p,0}];if(!append)v.clear();const auto *s=static_cast<const uint8_t*>(data);v.insert(v.end(),s,s+(failFiles?n/2:n));return !failFiles;}
  bool replace(const std::string &a,const std::string &b)override{auto i=fsSlots.find({a,0});if(i==fsSlots.end()||failFiles)return false;fsSlots[{b,0}]=i->second;fsSlots.erase(i);return true;}
  bool truncate(const std::string &p,size_t n)override{if(size(p)==Scenario::Missing||n>size(p))return false;fsSlots[{p,0}].resize(n);return true;}
  bool remove(const std::string &p)override{return fsSlots.erase({p,0})!=0;}
  std::vector<std::string> list(const std::string &)override{return {};}
  size_t free()override{return 512*1024;}
  bool readReplica(const std::string &p,void *out,size_t n)override{auto i=nvsSlots.find({p,0});if(i==nvsSlots.end()||i->second.size()!=n)return false;memcpy(out,i->second.data(),n);return true;}
  bool writeReplica(const std::string &p,const void *data,size_t n)override{const auto *s=static_cast<const uint8_t*>(data);nvsSlots[{p,0}]=std::vector<uint8_t>(s,s+(failNvs?n/2:n));return !failNvs;}
} completeFiles;

#ifndef BR_SCENARIO_INTEGRATION
constexpr int lock = 0, portMAX_DELAY = 0;
void xSemaphoreTake(int, int) {}
void xSemaphoreGive(int) {}
#endif
void quizLog(const char *, ...) {}
void quizDiag(uint8_t,uint32_t,uint32_t,int32_t,int32_t,int32_t) {}
uint32_t clockMs = 100;
uint32_t millis() { return clockMs; }

namespace BrainRingRuntime {
ControllerCore core;
DurableClassicReceipt durableClassicReceipt;
BlePeer blePeer;
std::atomic<uint8_t> settingsState{0};
bool connected = true, statusSubscribed = true, pendingAck = false;
uint16_t pendingSequence = 0;
uint32_t pendingAckEpoch = 0;
bool scheduled = false, legacyDesktop = false;
std::vector<uint16_t> acknowledged;

bool desktopActive() { return legacyDesktop; }
bool originalMode=false;
unsigned originalServiceCalls=0;
bool originalActiveLocked(){return originalMode;}
bool originalWorkBusy(){return false;}bool phoneWorkBusy(){return false;}
void originalServiceLocked(uint32_t){++originalServiceCalls;}
bool wifiSettingsWorkBusy() { return false; }
bool audioReadBusy() { return false; }
bool settingsWorkerAvailable() { return true; }
bool scheduleSettingsWork() { assert(!scheduled); scheduled = true; return true; }
void desktopPersistentSettings(ControllerCore &) {}
bool saveExtraTeams(const ControllerCore &) { return true; }
Arena::Game arena;
bool operatorArenaActive() { return Arena::active(arena); }
void operatorArenaSync(uint32_t now) { Arena::sync(arena,core,now); }
bool arenaDirty = false;
bool operatorArenaPendingLocked(uint8_t *, uint32_t &) { return arenaDirty; }
void operatorArenaCaptureLocked(uint8_t *data, uint32_t &signature) { Arena::capture(arena, core); Arena::encode(arena, data); signature=arena.rev; }
void operatorArenaClassicRules(ControllerCore &copy) { Arena::classicRules(arena,copy); }
void operatorArenaStored(uint32_t, bool) { arenaDirty=false; }
bool operatorArenaRestore(const uint8_t *data, uint32_t now) {
  return Arena::decode(arena, data, core, now);
}
#ifndef BR_SCENARIO_INTEGRATION
bool scenarioCurrentLocked(){return true;}
bool journalFault=false;
bool scenarioRecoveryFailedLocked(){return journalFault;}
void scenarioStoredLocked(const Scenario::Game &,bool){}
void scenarioClassicRulesLocked(ControllerCore &){}
void scenarioCaptureLocked(Scenario::Game &game,Scenario::CommandLedger &ledger,uint32_t){game=Scenario::Game();ledger=Scenario::CommandLedger();}
bool scenarioSave(const uint8_t *classic,const ControllerCore &,const Scenario::Game &game,const Scenario::CommandLedger &ledger){Scenario::CheckpointStore store(completeFiles);return store.save(classic,game,ledger);}
bool scenarioLoad(uint8_t *record,bool &exists){Scenario::CheckpointStore store(completeFiles);exists=store.exists();return store.load(record);}
bool scenarioRestoreLocked(const Scenario::Game &,const Scenario::CommandLedger &,uint32_t){return true;}
#endif

std::vector<uint16_t> refused;
bool notifyFrame(const uint8_t *p, size_t n, uint32_t epoch) {
  if (epoch == blePeer.epoch && n == 5 && p[0] == 0x45 && p[4] == 2) { // storage failed
    refused.push_back(uint16_t(p[2]) | (uint16_t(p[3]) << 8));
    return true;
  }
  assert(epoch == blePeer.epoch && n == 4 && p[0] == 0x41);
  acknowledged.push_back(uint16_t(p[2]) | (uint16_t(p[3]) << 8));
  return true;
}
}
'''

faults = r'''
// Inject allocation failure at the restore boundary, not into the test's map,
// legacy fixtures, or the independent storage worker tests.
namespace TestMemory {
using namespace TaskMemory;
bool failComplete=false;
TaskMemory::Buffer buffer(size_t n){
  if(failComplete&&n==Scenario::Checkpoint::Size)return nullptr;
  return TaskMemory::buffer(n);
}
}
#define TaskMemory TestMemory
'''
scenarios = r'''
#undef TaskMemory
using namespace BrainRingRuntime;

static void stepStorage() {
  assert(scheduled);
  scheduled = false;
  runSettingsWork();
}

static ClassicProgress persisted(const ControllerCore &) {
  Scenario::CheckpointStore storage(completeFiles);
  std::vector<uint8_t> payload(Scenario::Checkpoint::Size);
  ControllerCore restored;
  ClassicProgress value;
  Arena::Game savedArena;
  assert(storage.load(payload.data()));
  Scenario::Game game;Scenario::CommandLedger ledger;
  assert(Scenario::Checkpoint::decode(payload.data(), restored, value, savedArena,game,ledger,clockMs));
  return value;
}

// Exact old encoding, independent of the new score width and history size.
static void legacyPayload(const ClassicProgress &p, uint32_t roster, uint8_t *out, bool v2) {
  const size_t size = v2 ? ClassicProgress::V2Size : ClassicProgress::LegacySize;
  memset(out, 0, size); memcpy(out, v2 ? "BCP2" : "BCP1", 4);
  out[4]=uint8_t(p.question); out[5]=uint8_t(p.question>>8);
  out[6]=p.phase; out[7]=p.scene; out[8]=p.team; out[9]=p.count;
  ClassicProgress::Journal::putNumber(out+10,roster);
  ClassicProgress::Journal::putNumber(out+14,p.seen);
  ClassicProgress::Journal::putNumber(out+18,p.blocked);
  for(unsigned i=0;i<ControllerCore::TEAMS;++i) {
    out[22+2*i]=uint8_t(p.scores[i]); out[23+2*i]=uint8_t(uint32_t(p.scores[i])>>8);
    out[22+2*ControllerCore::TEAMS+i]=p.attempts[i];
  }
  if(v2)p.receipt.encode(out+ClassicProgress::LegacySize);
}

static void acknowledge(uint16_t seq) {
  pendingAck = true;
  pendingAckEpoch = blePeer.epoch;
  pendingSequence = seq;
}

int main() {
  assert(blePeer.connect(1) == 1);
  restoreClassicProgress(clockMs);
  core.autoAdvance = false;
  core.attemptLimit = 2;
  core.wrongPenalty = 1;
  core.answerSeconds = 5;

  // Opening and capturing an answer do not write a running timer to flash.
  assert(core.button(false, 110) == 3 && core.press(0, 120) == 1);
  serviceSettings(true);
  assert(!scheduled && nvsSlots.empty() && fsSlots.empty());

  assert(core.button(false, 130) == 6);
  uint8_t request[64] = {};
  request[28] = 1; request[31] = 1; request[32] = 5;
  durableClassicReceipt.record(7, 9, request);
  assert(!classicReceiptCurrentLocked());
  acknowledge(11);
  serviceSettings(true);
  assert(scheduled && pendingAck && acknowledged.empty());
  assert(!classicCheckpointCurrentLocked());
  stepStorage();
  assert(acknowledged.empty());
  serviceSettings(true);
  assert(acknowledged.size() == 1 && acknowledged.back() == 11 && !pendingAck);
  assert(classicCheckpointCurrentLocked());
  auto first = persisted(core);
  assert(first.question == 1 && first.phase == 4 && first.scores[0] == 1);
  assert(first.history.count == 1 && first.history.entries[0].reason == ScoreJournal::Correct);
  assert(first.receipt.matches(durableClassicReceipt) && classicReceiptCurrentLocked());

  // Sharing the physical core with the Original show must not publish its
  // temporary score/rules/roster into the classic checkpoint.
  const auto oldScore=core.scores[0];
  originalMode=true;
  core.scores[0]=1000;core.dirty=true;
  serviceSettings(true);
  assert(!scheduled&&originalServiceCalls==1&&persisted(core).matches(first));
  core.scores[0]=oldScore;core.dirty=false;
  originalMode=false;

  // Simulate power loss leaving both copies of the inactive slot truncated.
  assert(core.button(false, 140) == 1 && core.button(false, 150) == 3);
  assert(core.press(1, 160) == 1 && core.button(true, 170) == 7);
  request[28] = 2;
  durableClassicReceipt.record(7, 10, request);
  acknowledge(12);
  serviceSettings(true);
  failNvs = failFiles = true;
  stepStorage();
  serviceSettings(true);
  assert(acknowledged.size() == 1 && pendingAck);
  assert(persisted(core).matches(first));
  assert(!classicReceiptCurrentLocked());
  serviceSettings(true);
  assert(!scheduled && pendingAck && refused.empty());
  // The phone hears about a save that keeps failing before it gives up on the
  // link, once; the lamp goes on retrying.
  const auto failedAt = clockMs;
  while (clockMs < failedAt + 9000) {
    clockMs += 500;
    serviceSettings(true);
    if (scheduled) stepStorage(), serviceSettings(true);
    assert(clockMs >= failedAt + 7900 || refused.empty());
  }
  assert(refused.size() == 1 && refused[0] == 12 && !pendingAck);
  assert(acknowledged.size() == 1 && persisted(core).matches(first));
  acknowledge(12);

  // The retry can commit with either backend. An interrupted connection
  // does not send the old confirmation to a replacement BLE session.
  clockMs += 1000;
  failFiles = false;
  serviceSettings(true);
  assert(scheduled);
  assert(blePeer.disconnect(1) && blePeer.connect(1) == 1);
  stepStorage();
  serviceSettings(true);
  assert(acknowledged.size() == 1);
  const auto retry = persisted(core);
  assert(retry.question == 2 && retry.phase == 0 && retry.scores[0] == 1 &&
         retry.scores[1] == -1 && retry.attempts[1] == 1);

  core = ControllerCore();
  core.lamp.mode = true;
  clockMs += 8000;
  restoreClassicProgress(clockMs);
  assert(core.lamp.mode && core.live.phase == 0 && core.question == 2);
  assert(core.live.team == 0 && !core.queueCount && core.openedAt == 0 && core.wonAt == 0);
  assert(core.scores[0] == 1 && core.scores[1] == -1 && core.attempts[1] == 1);
  assert(consumeClassicRecovery() && !consumeClassicRecovery());
  assert(durableClassicReceipt.valid() && durableClassicReceipt.sequence == 10);
  assert(core.scoreJournal.count == 2 && core.scoreJournal.entries[1].reason == ScoreJournal::Wrong);
  core.lamp.mode = false;
  assert(core.undoLastScore(clockMs) && core.scores[1] == 0);
  serviceSettings(true); stepStorage(); serviceSettings(true);
  core = ControllerCore(); restoreClassicProgress(clockMs);
  assert(core.scores[1] == 0 && core.scoreJournal.count == 3 &&
         core.scoreJournal.entries[2].reason == ScoreJournal::Compensation);
  assert(!core.undoLastScore(clockMs));
  // Power-on (RuntimeSetup): boot state is lamp mode, then the quiz is entered
  // without any button: the saved game (question, scores, journal) resumes.
  {
    const ControllerCore saved = core;
    core.lamp.mode = true;
    enterQuiz(clockMs);
    assert(!core.lamp.mode && core.question == saved.question && core.live.phase == saved.live.phase);
    for (int i = 0; i < 4; i++) assert(core.scores[i] == saved.scores[i]);
    assert(core.scoreJournal.count == saved.scoreJournal.count);
    puts("PASS power-on resumes the saved classic game without a button press");
  }
  assert(classicReceiptCurrentLocked());

  // New recovery owns its complete roster; it cannot mix an independently
  // written display name with the last committed score.
  core = ControllerCore();
  strcpy(core.teamNames[0], "Different team");
  restoreClassicProgress(clockMs);
  assert(core.scores[0] == 1 && core.question == 2 && consumeClassicRecovery());
  assert(strcmp(core.teamNames[0], "Different team"));

  ControllerCore result;
  first.restore(result, clockMs);
  assert(result.live.phase == 4 && result.question == 1 && result.scores[0] == 1);
  assert(result.button(false, clockMs + 1) == 1);
  assert(result.question == 2 && result.scores[0] == 1);
  result.finishGame(clockMs);
  const auto finished = ClassicProgress::capture(result);
  uint8_t encoded[ClassicProgress::Size];
  finished.encode(encoded, ClassicProgress::roster(result));
  ControllerCore show;
  ClassicProgress board;
  assert(board.decode(encoded, show));
  board.restore(show, clockMs);
  assert(show.live.phase == 7 && show.live.team == 1 && show.scores[0] == 1);
  assert(ClassicProgress::capture(show).matches(finished));

  nvsSlots.clear(); fsSlots.clear(); failNvs = failFiles = false;
  SettingsNvs legacyNvs("brgame1");
  uint8_t oldPayload[ClassicProgress::LegacySize];
  legacyPayload(finished, ClassicProgress::roster(show), oldPayload, false);
  assert(ClassicProgress::LegacyJournal::save(legacyNvs, oldPayload));
  // A 530 save must not be reported as the current result when a newer
  // checkpoint is inaccessible, or when both of the 532 replicas are torn.
  TestMemory::failComplete=true;
  core = ControllerCore();restoreClassicProgress(clockMs);
  assert(sessionRecoveryBlockedLocked() && core.scores[0]==0);
  core.dirty=true;serviceSettings(true);assert(!scheduled);
  TestMemory::failComplete=false;
  for (bool file : {true,false}) {
    auto &slots=file?fsSlots:nvsSlots;
    const auto key=std::make_pair(std::string(file?"/brainring-session-":"brsession1"),1);
    slots[key]={1,2,3};
    core=ControllerCore();restoreClassicProgress(clockMs);
    assert(sessionRecoveryBlockedLocked() && core.scores[0]==0);
    serviceSettings(true);assert(!scheduled && slots.at(key).size()==3);
    slots.erase(key);
  }
  core = ControllerCore();
  restoreClassicProgress(clockMs);
  assert(!sessionRecoveryBlockedLocked() && core.scores[0] == 1 && core.live.phase == 7);
  journalFault=true;serviceSettings(true);assert(!scheduled);journalFault=false;
  puts("PASS blocked stale fallback on allocation failure and torn 532 saves; failed journal not auto-saved");
  assert(!durableClassicReceipt.valid());
  request[28] = 6;
  durableClassicReceipt.record(3, 1, request);
  serviceSettings(true); stepStorage(); serviceSettings(true);
  assert(persisted(core).receipt.sequence == 1);
  uint8_t oldRecord[ClassicProgress::LegacyJournal::SIZE];
  assert(legacyNvs.read(0, oldRecord, sizeof(oldRecord))); // prior slot survives migration
  nvsSlots.clear(); fsSlots.clear();
  uint8_t v2[ClassicProgress::V2Size];
  legacyPayload(finished, ClassicProgress::roster(show), v2, true);
  DurableClassicReceipt oldReceipt; oldReceipt.record(7, 12, request);
  oldReceipt.encode(v2 + ClassicProgress::LegacySize);
  assert(ClassicProgress::V2Journal::save(legacyNvs, v2));
  core = ControllerCore(); restoreClassicProgress(clockMs);
  assert(core.scores[0] == 1 && core.scoreJournal.count == 0 &&
         durableClassicReceipt.sequence == 12);
  // Arena owns a valid final result even if its independently replicated
  // classic checkpoint is missing, torn, stale or belongs to another roster.
  for (int classicMode = 0; classicMode < 4; ++classicMode) {
    nvsSlots.clear(); fsSlots.clear();
    core = ControllerCore();
    arena = Arena::Game();
    arena.stage = Arena::Final;
    arena.teams = core.teamCount;
    core.changeScore(1, 250, ScoreJournal::Correct);
    core.finishGame(clockMs);
    uint8_t arenaRecord[Arena::RecordSize];
    Arena::capture(arena, core);
    Arena::encode(arena, arenaRecord);
    SettingsNvs arenaNvs("brarena1");
    SettingsFiles arenaFiles("/brainring-arena-");
    SettingsReplicas<Arena::RecordSize, SettingsNvs, SettingsFiles> copies(arenaNvs, arenaFiles);
    assert(ArenaJournal::save(copies, arenaRecord));
    if (classicMode != 0) {
      if (classicMode == 2) core.scores[1] = 100;
      if (classicMode == 3) strcpy(core.teamNames[1], "Renamed team");
      const auto classic = ClassicProgress::capture(core);
      classic.encode(encoded, ClassicProgress::roster(core));
      failNvs = failFiles = classicMode == 1;
      assert(ClassicProgress::Journal::save(legacyNvs, encoded) == (classicMode != 1));
      failNvs = failFiles = false;
    }
    // RuntimeSetup's production order, then actual quiz entry.
    arena = Arena::Game();
    core = ControllerCore();
    core.lamp.mode = true;
    restoreClassicProgress(clockMs);
    restoreArenaProgress(clockMs);
    assert(arena.stage == Arena::Final && core.scores[1] == 250);
    enterQuiz(clockMs);
    assert(!core.lamp.mode && core.live.phase == 7 && core.scores[1] == 250);
    assert(core.setLampMode(true, clockMs));
    enterQuiz(clockMs);
    assert(!core.lamp.mode && core.live.phase == 7 && core.scores[1] == 250);
  }
  // The new indicator-only command has the same durable ACK semantics as
  // other settings. Neither a write failure nor retry may touch the match.
  uint8_t indicators[20];core.config(0x74,indicators);
  indicators[3]=2;indicators[4]=81;indicators[17]=uint8_t(400);indicators[18]=400>>8;
  ControllerCore::checksum(indicators);
  const auto savedScore=core.scores[1];const auto savedPhase=core.live.phase;
  const auto oldAcks=acknowledged.size();
  assert(core.accept(indicators,20,clockMs));acknowledge(400);
  serviceSettings(true);assert(scheduled&&pendingAck&&acknowledged.size()==oldAcks);
  failNvs=failFiles=true;stepStorage();serviceSettings(true);
  assert(pendingAck&&acknowledged.size()==oldAcks&&core.scores[1]==savedScore&&core.live.phase==savedPhase);
  failNvs=failFiles=false;clockMs+=1000;serviceSettings(true);stepStorage();serviceSettings(true);
  assert(!pendingAck&&acknowledged.size()==oldAcks+1&&acknowledged.back()==400);
  core=ControllerCore();arena=Arena::Game();restoreClassicProgress(clockMs);
  assert(core.indicatorEffect==2&&core.indicatorSpeed==81&&core.indicatorBrightness==100);
  assert(core.scores[1]==savedScore&&core.live.phase==savedPhase);
  puts("PASS independent indicator settings: delayed durable ACK, failed-write retry, cold restore and untouched Arena final");
  puts("PASS Arena final is preserved across boot with a missing, torn, stale or roster-incompatible classic journal");
  puts("PASS durable receipt, journal compensation, BCP1/BCP2 migration");
  puts("PASS live classic checkpoint: delayed ACK, torn writes, replica recovery, reconnect, nonrunning timer and roster validation");
}
'''

with tempfile.TemporaryDirectory() as directory:
    source = Path(directory) / "classic_recovery.cpp"
    binary = Path(directory) / "classic_recovery"
    source.write_text(fakes + faults + implementation + scenarios)
    subprocess.run(
        ["g++", "-std=c++11", "-O1", "-fsanitize=undefined", "-I" + str(runtime),
         str(source), "-o", str(binary)], check=True
    )
    subprocess.run([str(binary)], check=True)
