#include <memory>
#include <new>
#include "../../../WirelessCommon/DiagnosticEvent.h"
#include "RuntimeContext.h"
#include "SettingsWork.h"
#include "TaskMemory.h"
#include "ClassicProgress.h"
#include "ArenaTournament.h"
#include "OperatorWeb.h"

namespace BrainRingRuntime {
namespace {
SettingsWork work;
// The loop owns the snapshot until the work ticket is published.
TaskMemory::Object<ControllerCore> saved;
ClassicProgress committedGame, pendingGame;
uint32_t committedRoster = 0, pendingRoster = 0, retryGameAt = 0;
bool gameStored = false, recoverGame = false, gameRetry = false;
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

bool storeConfig() {
  static uint8_t record[SettingsRecord::SIZE];
  SettingsRecord::encode(*saved, record);
  // The round-trip check copy lives only for this save (7 KB of heap, not static RAM).
  auto check=TaskMemory::make<ControllerCore>(*saved);
  bool valid = false;
  if (check) {
    check->live.phase = 0;
    check->live.team = 0;
    valid = SettingsRecord::decode(record, sizeof(record), *check);
  }
  SettingsFiles files("/brainring-config-");
  SettingsNvs nvs("brconfig45");
  SettingsReplicas<SettingsRecord::SIZE, SettingsNvs, SettingsFiles> replicas(nvs, files);
  const bool stored = valid && SettingsJournal<SettingsRecord::SIZE>::save(replicas, record) &&
                      saveExtraTeams(*saved);
  quizLog("SETTINGS worker=%s nvs=%u fs=%u seq=%u valid=%u", stored ? "PASS" : "FAIL",
          unsigned(replicas.primaryWritten), unsigned(replicas.secondaryWritten),
          unsigned(work.ack.sequence), unsigned(valid));
  quizDiag(BrDiag::Storage,0,work.ack.sequence,stored,replicas.primaryWritten,replicas.secondaryWritten);
  return stored;
}

bool storeArena() {
  SettingsNvs nvs("brarena1");
  SettingsFiles files("/brainring-arena-");
  SettingsReplicas<Arena::RecordSize, SettingsNvs, SettingsFiles> replicas(nvs, files);
  const bool ok = ArenaJournal::save(replicas, pendingArena);
  quizLog("ARENA record=%s nvs=%u fs=%u", ok ? "PASS" : "FAIL", unsigned(replicas.primaryWritten), unsigned(replicas.secondaryWritten));
  return ok;
}

bool storeGame() {
  uint8_t data[ClassicProgress::Size];
  pendingGame.encode(data, pendingRoster);
  SettingsNvs nvs("brgame1");
  SettingsFiles files("/brainring-game-");
  ClassicProgressBackend<SettingsNvs> primary(nvs);
  ClassicProgressBackend<SettingsFiles> secondary(files);
  SettingsReplicas<ClassicProgress::Size, decltype(primary), decltype(secondary)> replicas(primary, secondary);
  return ClassicProgress::Journal::save(replicas, data);
}
}

void restoreClassicProgress(uint32_t now) {
  durableClassicReceipt = DurableClassicReceipt();
  const ClassicProgress fresh = ClassicProgress::capture(core, durableClassicReceipt);
  gameStored = recoverGame = false;
  committedGame = fresh;
  committedRoster = ClassicProgress::roster(core);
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
  gameStored = true;
  recoverGame = !fresh.matches(recovered);
  quizLog("CLASSIC recovery: question=%u phase=%u", unsigned(recovered.question), unsigned(recovered.phase));
}

// After restoreClassicProgress: the tournament (stage, board, cards, stakes,
// receipts) and its scores. A different roster is never given these scores.
void restoreArenaProgress(uint32_t now) {
  SettingsNvs nvs("brarena1");
  SettingsFiles files("/brainring-arena-");
  SettingsReplicas<Arena::RecordSize, SettingsNvs, SettingsFiles> replicas(nvs, files);
  static uint8_t data[Arena::RecordSize];
  if (!ArenaJournal::load(replicas, data)) return;
  const bool ok = operatorArenaRestore(data, now);
  quizLog("ARENA recovery: %s", ok ? (operatorArenaActive() ? "tournament restored" : "template restored") : "incompatible roster or record");
}

bool consumeClassicRecovery() {
  const bool resume = recoverGame && ClassicProgress::capture(core, durableClassicReceipt).matches(committedGame);
  recoverGame = false;
  return resume;
}

bool classicCheckpointCurrentLocked() {
  return (!work.busy() || !writeGame) && ClassicProgress::capture(core, durableClassicReceipt).matches(committedGame);
}

bool classicReceiptCurrentLocked() {
  return durableClassicReceipt.matches(committedGame.receipt);
}

bool settingsWorkBusy() { return work.busy(); }

void runSettingsWork() {
  const bool ok = (!writeConfig || storeConfig()) && (!writeGame || storeGame()) && (!writeArena || storeArena());
  saved.reset();
  // Publish only after writes and read-back checks finish.
  work.complete(ok);
}

void serviceSettings(bool allowSave) {
  if (wifiSettingsWorkBusy() || audioReadBusy()) return;
  const auto phase = work.phase.load();
  if (phase == SettingsWork::Writing) return;
  if (phase != SettingsWork::Idle) {
    const bool ok = phase == SettingsWork::Succeeded;
    if (writeConfig) settingsState = ok ? 2 : 3;
    if (writeGame) {
      if (!ok) {
        xSemaphoreTake(lock, portMAX_DELAY);
        if (writeConfig) core.dirty = true;
        xSemaphoreGive(lock);
        // Keep the command pending until a verified write. The live game may
        // advance through physical inputs while the worker retries.
        gameRetry = true;
        retryGameAt = millis() + 1000;
        work.retire();
        quizLog("CLASSIC checkpoint failed; retry scheduled");
        return;
      }
      xSemaphoreTake(lock, portMAX_DELAY);
      committedGame = pendingGame;
      committedRoster = pendingRoster;
      xSemaphoreGive(lock);
      gameStored = true;
      gameRetry = false;
    }
    if (writeArena && ok) {
      Arena::Game stored; memcpy(&stored, pendingArena, sizeof stored);
      xSemaphoreTake(lock, portMAX_DELAY);
      operatorArenaStored(pendingArenaSignature, Arena::active(stored));
      xSemaphoreGive(lock);
    }
    if (sendResult(work.ack, ok)) work.retire();
    return;
  }

  xSemaphoreTake(lock, portMAX_DELAY);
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

  if (allowSave && (dirty || changed || arena)) {
    if (!settingsWorkerAvailable() || (changed && gameRetry && int32_t(millis() - retryGameAt) < 0)) {
      xSemaphoreGive(lock);
      return;
    }
    writeConfig = dirty;
    writeGame = changed;
    writeArena = arena;
    pendingArenaSignature = arenaSignature;
    if (writeConfig) {
      saved=TaskMemory::make<ControllerCore>(core);
      if (!saved) {
        settingsState=3;
        xSemaphoreGive(lock);
        return; // Keep the settings dirty and retry when memory is available.
      }
      desktopPersistentSettings(*saved);
      operatorArenaClassicRules(*saved); // the tournament never replaces the classic rules
      core.dirty = false;
    }
    if (writeGame) {
      pendingGame = current;
      pendingRoster = rosterId;
    }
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
