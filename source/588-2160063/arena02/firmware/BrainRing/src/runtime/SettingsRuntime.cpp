#include <memory>
#include <new>
#include "../../../WirelessCommon/DiagnosticEvent.h"
#include "RuntimeContext.h"
#include "SettingsWork.h"
#include "TaskMemory.h"
#include "ClassicProgress.h"
#include "ArenaTournament.h"
#include "OperatorWeb.h"
#include "SessionProgress.h"
#include "SessionNvs.h"
#include "ScenarioRuntime.h"
#include "OriginalRuntime.h"
#include "../arena/ScenarioCheckpoint.h"

namespace BrainRingRuntime {
namespace {
SettingsWork work;
// The loop owns the snapshot until the work ticket is published.
TaskMemory::Object<ControllerCore> saved;
TaskMemory::Object<Scenario::Game> pendingScenario;
TaskMemory::Object<Scenario::CommandLedger> pendingScenarioLedger;
ClassicProgress committedGame, pendingGame;
uint32_t committedRoster = 0, pendingRoster = 0, retryGameAt = 0;
bool gameStored = false, recoverGame = false, gameRetry = false;
// The phone repeats an unanswered command twice (4 s each) and then drops the
// link. A save that keeps failing is reported to it before that; the lamp
// itself goes on retrying. A success is still announced only once verified.
constexpr uint32_t SaveVerdictMs = 8000;
uint32_t failedSince = 0;
void saveFailed() {
  gameRetry = true;
  retryGameAt = millis() + 1000;
  if (!failedSince) failedSince = millis() | 1;
}
bool sessionRestored = false, sessionNeedsMigration = false;
std::atomic<bool> completeRecoveryInvalid{false};
bool writeConfig = false, writeGame = false, writeArena = false;
// Bible Arena tournament record, captured under the lock, written by the worker.
uint8_t pendingArena[Arena::RecordSize];
uint32_t pendingArenaSignature = 0;
using ArenaJournal = SettingsJournal<Arena::RecordSize>;

bool sendResult(const SettingsWork::Ack &key, bool ok) {
  if (!key.present) return true;
  xSemaphoreTake(lock, portMAX_DELAY);
  bool current = connected && blePeer.current(key.epoch) &&
                 key.matches(pendingAck, pendingSequence, pendingAckEpoch);
  if (current && !statusSubscribed) {
    pendingAck = false;
    current = false;
  }
  xSemaphoreGive(lock);
  if (!current) return true;

  uint8_t frame[5] = {uint8_t(ok ? 0x41 : 0x45), 4, uint8_t(key.sequence), uint8_t(key.sequence >> 8), 2};
  if (!notifyFrame(frame, ok ? 4 : 5, key.epoch)) return false;
  xSemaphoreTake(lock, portMAX_DELAY);
  if (key.matches(pendingAck, pendingSequence, pendingAckEpoch)) pendingAck = false;
  xSemaphoreGive(lock);
  return true;
}

bool storeSession() {
  auto memory = TaskMemory::internalBuffer(SessionProgress::Size);
  if (!memory || !saved) return false;
  auto *record = reinterpret_cast<uint8_t *>(memory.get());
  SessionProgress::encode(*saved, pendingGame, pendingArena, record);
  // A verified byte write is insufficient if the session cannot be decoded.
  // Validate the complete commit before publishing a durable receipt.
  auto checked = TaskMemory::make<ControllerCore>();
  auto arena = TaskMemory::make<Arena::Game>();
  ClassicProgress progress;
  if (!checked || !arena || !SessionProgress::decode(record, *checked, progress, *arena, 0)) return false;
  checked.reset(); arena.reset();
  const bool ok = pendingScenario && pendingScenarioLedger &&
    scenarioSave(record,*saved,*pendingScenario,*pendingScenarioLedger);
  quizLog("SESSION complete record=%s",ok?"PASS":"FAIL");
  quizDiag(BrDiag::Storage,0,work.ack.sequence,ok,0,0);
  return ok;
}

bool restoreSession(uint32_t now) {
  // 533 adds the generic engine and command receipts to the same durable
  // generation. The 532 session remains a read-only migration source.
  {
    auto data=TaskMemory::buffer(Scenario::Checkpoint::Size);
    auto next=TaskMemory::make<ControllerCore>(core);auto arena=TaskMemory::make<Arena::Game>();
    auto scenario=TaskMemory::make<Scenario::Game>();Scenario::CommandLedger ledger;
    // Failure to inspect the newest format is not evidence that it is absent.
    // Never replace an unread checkpoint with a stale migration snapshot.
    if(!data||!next||!arena||!scenario){
      completeRecoveryInvalid=true;quizLog("SESSION 533 recovery: no scratch space");return false;
    }
    bool exists=true;
    if(scenarioLoad(reinterpret_cast<uint8_t*>(data.get()),exists)){
      ClassicProgress recovered;const auto *record=reinterpret_cast<const uint8_t*>(data.get());
      if(!Scenario::Checkpoint::decode(record,*next,recovered,*arena,*scenario,ledger,now)){completeRecoveryInvalid=true;return false;}
      const bool bootLamp=core.lamp.mode;core=*next;core.lamp.mode=bootLamp;
      durableClassicReceipt=recovered.receipt;
      if(!operatorArenaRestore(record+Scenario::Checkpoint::CoreOffset+SessionProgress::ArenaOffset,now)||
          !scenarioRestoreLocked(*scenario,ledger,now)){completeRecoveryInvalid=true;return false;}
      committedGame=ClassicProgress::capture(core,durableClassicReceipt);committedRoster=ClassicProgress::roster(core);
      sessionRestored=gameStored=true;settingsState=1;
      quizLog("SESSION 533 recovery: scenario=%lu phase=%u",static_cast<unsigned long>(scenario->sessionId),unsigned(core.live.phase));return true;
    }
    if(exists){completeRecoveryInvalid=true;quizLog("SESSION 533 recovery: no valid complete replica");return false;}
  }
  SettingsNvs nvs("brsession1");
  SettingsFiles files("/brainring-session-");
  if (!nvs.readSize(0) && !nvs.readSize(1) && !files.exists(0) && !files.exists(1)) return false;
  auto memory = TaskMemory::internalBuffer(SessionProgress::Size);
  auto next = TaskMemory::make<ControllerCore>(core);
  auto arena = TaskMemory::make<Arena::Game>();
  if (!memory || !next || !arena) {completeRecoveryInvalid=true;return false;}
  auto *record = reinterpret_cast<uint8_t *>(memory.get());
  SessionNvs<SettingsNvs> compressed(nvs);
  SessionStorage<SessionNvs<SettingsNvs>, SettingsFiles> storage(compressed, files);
  ClassicProgress recovered;
  if (!storage.load(record) || !SessionProgress::decode(record, *next, recovered, *arena, now)) {
    completeRecoveryInvalid=true;
    quizLog("SESSION recovery: incompatible record");
    return false;
  }
  // Publish only after settings, roster, classic history and Arena all validate.
  const bool bootLamp = core.lamp.mode;
  core = *next;
  core.lamp.mode = bootLamp;
  durableClassicReceipt = recovered.receipt;
  if (!operatorArenaRestore(record + SessionProgress::ArenaOffset, now)) {completeRecoveryInvalid=true;return false;}
  committedGame = ClassicProgress::capture(core, durableClassicReceipt);
  committedRoster = ClassicProgress::roster(core);
  sessionRestored = gameStored = sessionNeedsMigration = true;
  settingsState = 1;
  quizLog("SESSION recovery: question=%u phase=%u", unsigned(core.question), unsigned(core.live.phase));
  return true;
}
}

void restoreClassicProgress(uint32_t now) {
  completeRecoveryInvalid=false;
  durableClassicReceipt = DurableClassicReceipt();
  const ClassicProgress fresh = ClassicProgress::capture(core, durableClassicReceipt);
  gameStored = recoverGame = sessionRestored = sessionNeedsMigration = false;
  committedGame = fresh;
  committedRoster = ClassicProgress::roster(core);
  if (restoreSession(now)) {
    recoverGame = !fresh.matches(committedGame);
    return;
  }
  if(completeRecoveryInvalid){
    // Preserve the broken replicas for diagnosis/export. Falling back to an
    // older tournament would present stale scores as the current result.
    core.parkAfterFailedRecovery(now);
    committedGame=ClassicProgress::capture(core,durableClassicReceipt);committedRoster=ClassicProgress::roster(core);
    recoverGame=true;settingsState=3;return;
  }
  uint8_t data[ClassicProgress::Size];
  SettingsNvs nvs("brgame1");
  SettingsFiles files("/brainring-game-");
  ClassicProgressBackend<SettingsNvs> primary(nvs);
  ClassicProgressBackend<SettingsFiles> secondary(files);
  SettingsReplicas<ClassicProgress::Size, decltype(primary), decltype(secondary)> replicas(primary, secondary);
  ClassicProgress recovered;
  if (!ClassicProgress::Journal::load(replicas, data)) return;
  if (!recovered.decode(data, core)) {
    quizLog("CLASSIC recovery: incompatible roster or record");
    return;
  }
  recovered.restore(core, now);
  durableClassicReceipt = recovered.receipt;
  committedGame = recovered;
  gameStored = sessionNeedsMigration = true;
  recoverGame = !fresh.matches(recovered);
  quizLog("CLASSIC recovery: question=%u phase=%u", unsigned(recovered.question), unsigned(recovered.phase));
}

// Legacy 530 migration only. New sessions have already restored the full
// configuration, roster, game and Arena as one generation above.
void restoreArenaProgress(uint32_t now) {
  if (sessionRestored||completeRecoveryInvalid) return;
  SettingsNvs nvs("brarena1");
  SettingsFiles files("/brainring-arena-");
  SettingsReplicas<Arena::RecordSize, SettingsNvs, SettingsFiles> replicas(nvs, files);
  auto storage=TaskMemory::internalBuffer(Arena::RecordSize);
  if(!storage){quizLog("ARENA recovery: no internal scratch space");return;}
  auto *data=reinterpret_cast<uint8_t*>(storage.get());
  if (!ArenaJournal::load(replicas, data)) {
    using Legacy = SettingsJournal<Arena::LegacyRecordSize>;
    auto old = TaskMemory::internalBuffer(Arena::LegacyRecordSize);
    if (!old) return;
    SettingsReplicas<Arena::LegacyRecordSize, SettingsNvs, SettingsFiles> legacy(nvs, files);
    if (!Legacy::load(legacy, reinterpret_cast<uint8_t *>(old.get())) ||
        !Arena::migrateLegacy(reinterpret_cast<uint8_t *>(old.get()), data)) return;
  }
  const ClassicProgress before = ClassicProgress::capture(core, durableClassicReceipt);
  const bool ok = operatorArenaRestore(data, now);
  if (ok) {
    // 530 could leave two independently valid but inconsistent generations.
    // Preserve its authoritative Arena score; do not retain an undo journal
    // based on another total (which could turn a zero score into a negative).
    if (memcmp(before.scores, core.scores, sizeof(before.scores))) {
      core.scoreJournal.clear();
      durableClassicReceipt = DurableClassicReceipt();
      quizLog("SESSION migration: discarded inconsistent legacy score history");
    }
    committedGame = ClassicProgress::capture(core, durableClassicReceipt);
    committedRoster = ClassicProgress::roster(core);
    sessionNeedsMigration = gameStored = true;
    recoverGame = true;
  }
  quizLog("ARENA recovery: %s", ok ? (operatorArenaActive() ? "tournament restored" : "template restored") : "incompatible roster or record");
}

bool consumeClassicRecovery() {
  const bool resume = recoverGame && ClassicProgress::capture(core, durableClassicReceipt).matches(committedGame);
  recoverGame = false;
  return resume;
}

bool classicCheckpointCurrentLocked() {
  return !completeRecoveryInvalid&&(!work.busy() || !writeGame) && !sessionNeedsMigration && !core.dirty &&
         scenarioCurrentLocked() &&
         ClassicProgress::roster(core) == committedRoster &&
         ClassicProgress::capture(core, durableClassicReceipt).matches(committedGame);
}

bool classicReceiptCurrentLocked() {
  return durableClassicReceipt.matches(committedGame.receipt);
}

bool settingsWorkBusy() { return work.busy(); }
bool sessionRecoveryBlockedLocked(){return completeRecoveryInvalid.load();}
void sessionRecoveryResetLocked(){completeRecoveryInvalid=false;sessionNeedsMigration=true;core.dirty=true;}

void runSettingsWork() {
  const bool ok = storeSession();
  saved.reset();
  // Publish only after writes and read-back checks finish.
  work.complete(ok);
}

void serviceSettings(bool allowSave) {
  if(completeRecoveryInvalid){sendResult({pendingAck,pendingSequence,pendingAckEpoch},false);return;}
  if (wifiSettingsWorkBusy() || audioReadBusy() || phoneWorkBusy()) return;
  const auto phase = work.phase.load();
  if (phase == SettingsWork::Writing) return;
  if (phase != SettingsWork::Idle) {
    const bool ok = phase == SettingsWork::Succeeded;
    if(pendingScenario){xSemaphoreTake(lock,portMAX_DELAY);scenarioStoredLocked(*pendingScenario,ok);xSemaphoreGive(lock);}
    if (writeConfig) settingsState = ok ? 2 : 3;
    if (writeGame) {
      if (!ok) {
        xSemaphoreTake(lock, portMAX_DELAY);
        if (writeConfig) core.dirty = true;
        xSemaphoreGive(lock);
        // Keep the command pending until a verified write. The live game may
        // advance through physical inputs while the worker retries.
        saveFailed();
        work.retire();
        pendingScenario.reset();pendingScenarioLedger.reset();
        quizLog("CLASSIC checkpoint failed; retry scheduled");
        return;
      }
      xSemaphoreTake(lock, portMAX_DELAY);
      committedGame = pendingGame;
      committedRoster = pendingRoster;
      xSemaphoreGive(lock);
      gameStored = true;
      sessionNeedsMigration = false;
      gameRetry = false;
      failedSince = 0;
    }
    if (writeArena && ok) {
      Arena::Game stored; memcpy(&stored, pendingArena, sizeof stored);
      xSemaphoreTake(lock, portMAX_DELAY);
      operatorArenaStored(pendingArenaSignature, Arena::active(stored));
      xSemaphoreGive(lock);
    }
    if (sendResult(work.ack, ok)) {work.retire();pendingScenario.reset();pendingScenarioLedger.reset();}
    return;
  }

  xSemaphoreTake(lock, portMAX_DELAY);
  // Never overwrite the last good checkpoint with a fault placeholder.
  // A damaged journal also stays parked until explicit replacement.
  if (scenarioRecoveryFailedLocked()) {
    const SettingsWork::Ack key{pendingAck,pendingSequence,pendingAckEpoch};
    xSemaphoreGive(lock);sendResult(key,false);return;
  }
  if(originalActiveLocked()){
    originalServiceLocked(millis());
    const SettingsWork::Ack key{pendingAck,pendingSequence,pendingAckEpoch};
    xSemaphoreGive(lock);sendResult(key,true);return;
  }
  if (allowSave) operatorArenaSync(millis());
  const SettingsWork::Ack key{pendingAck, pendingSequence, pendingAckEpoch};
  const bool dirty = core.dirty || (key.present && settingsState.load() == 3);
  const bool classic = !desktopActive();
  if (!allowSave && classic && !classicCheckpointCurrentLocked()) {
    xSemaphoreGive(lock);
    return;
  }
  ClassicProgress current;
  bool changed = false;
  uint32_t rosterId = committedRoster;
  if (classic && allowSave) {
    current = ClassicProgress::capture(core, durableClassicReceipt);
    changed = !current.matches(committedGame);
    if (changed || (dirty && gameStored)) rosterId = ClassicProgress::roster(core);
    changed = changed || rosterId != committedRoster;
  }

  uint32_t arenaSignature = 0;
  const bool arena = allowSave && operatorArenaPendingLocked(pendingArena, arenaSignature);
  const bool scenarioChanged=allowSave&&!scenarioCurrentLocked();

  if (allowSave && classic && (dirty || changed || arena || scenarioChanged || sessionNeedsMigration)) {
    if (!settingsWorkerAvailable() || (gameRetry && int32_t(millis() - retryGameAt) < 0)) {
      xSemaphoreGive(lock);
      if (gameRetry && failedSince && int32_t(millis() - failedSince) >= int32_t(SaveVerdictMs)) sendResult(key, false);
      return;
    }
    // Capture all fields under the same lock, even a label-only edit. No
    // independent config/score/Arena record is written after this point.
    writeConfig = dirty;
    writeGame = writeArena = true;
    saved = TaskMemory::make<ControllerCore>(core);
    pendingScenario=TaskMemory::make<Scenario::Game>();pendingScenarioLedger=TaskMemory::make<Scenario::CommandLedger>();
    if (!saved || !pendingScenario || !pendingScenarioLedger) {
      saved.reset();pendingScenario.reset();pendingScenarioLedger.reset();
      settingsState = 3;
      saveFailed(); // RAM is short for now: retry at the same calm pace
      xSemaphoreGive(lock);
      return;
    }
    desktopPersistentSettings(*saved);
    operatorArenaClassicRules(*saved);
    scenarioClassicRulesLocked(*saved);
    scenarioCaptureLocked(*pendingScenario,*pendingScenarioLedger,millis());
    operatorArenaCaptureLocked(pendingArena, pendingArenaSignature);
    pendingGame = current;
    pendingRoster = ClassicProgress::roster(core);
    core.dirty = false;
    work.begin(key);
    xSemaphoreGive(lock);
    if (!scheduleSettingsWork()) { saved.reset(); work.complete(false); }
    return;
  }
  xSemaphoreGive(lock);
  // In update mode, new commands are restricted to the read-only startup query.
  sendResult(key, allowSave || !dirty);
}
}
