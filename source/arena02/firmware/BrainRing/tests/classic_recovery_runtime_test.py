"""Exercise the real runtime storage worker with interrupted NVS/FS writes."""
from pathlib import Path
import subprocess
import tempfile


runtime = Path(__file__).resolve().parents[1] / "src/runtime"
implementation = (runtime / "SettingsRuntime.cpp").read_text()
implementation = "\n".join(line for line in implementation.splitlines() if not line.startswith("#include"))

fakes = r'''
#include "ClassicProgress.h"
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
};

constexpr int lock = 0, portMAX_DELAY = 0;
void xSemaphoreTake(int, int) {}
void xSemaphoreGive(int) {}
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
bool wifiSettingsWorkBusy() { return false; }
bool audioReadBusy() { return false; }
bool settingsWorkerAvailable() { return true; }
bool scheduleSettingsWork() { assert(!scheduled); scheduled = true; return true; }
void desktopPersistentSettings(ControllerCore &) {}
bool saveExtraTeams(const ControllerCore &) { return true; }

bool notifyFrame(const uint8_t *p, size_t n, uint32_t epoch) {
  assert(epoch == blePeer.epoch && n == 4 && p[0] == 0x41);
  acknowledged.push_back(uint16_t(p[2]) | (uint16_t(p[3]) << 8));
  return true;
}
}
'''

scenarios = r'''
using namespace BrainRingRuntime;

static void stepStorage() {
  assert(scheduled);
  scheduled = false;
  runSettingsWork();
}

static ClassicProgress persisted(const ControllerCore &settings) {
  SettingsNvs nvs("brgame1");
  SettingsFiles files("/brainring-game-");
  ClassicProgressBackend<SettingsNvs> primary(nvs);
  ClassicProgressBackend<SettingsFiles> secondary(files);
  SettingsReplicas<ClassicProgress::Size, decltype(primary), decltype(secondary)> copies(primary, secondary);
  uint8_t payload[ClassicProgress::Size]{};
  ClassicProgress value;
  assert(ClassicProgress::Journal::load(copies, payload));
  assert(value.decode(payload, settings));
  return value;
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
  assert(!scheduled);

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
  assert(classicReceiptCurrentLocked());

  // Restore never assigns old scores to a reordered or replaced roster.
  core = ControllerCore();
  strcpy(core.teamNames[0], "Different team");
  restoreClassicProgress(clockMs);
  assert(core.scores[0] == 0 && core.question == 1 && !consumeClassicRecovery());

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
  memcpy(oldPayload, encoded, sizeof(oldPayload));
  memcpy(oldPayload, "BCP1", 4);
  assert(ClassicProgress::LegacyJournal::save(legacyNvs, oldPayload));
  core = ControllerCore();
  restoreClassicProgress(clockMs);
  assert(core.scores[0] == 1 && core.live.phase == 7);
  assert(!durableClassicReceipt.valid());
  request[28] = 6;
  durableClassicReceipt.record(3, 1, request);
  serviceSettings(true); stepStorage(); serviceSettings(true);
  assert(persisted(core).receipt.sequence == 1);
  uint8_t oldRecord[ClassicProgress::LegacyJournal::SIZE];
  assert(legacyNvs.read(0, oldRecord, sizeof(oldRecord))); // prior slot survives migration
  nvsSlots.clear(); fsSlots.clear();
  uint8_t v2[ClassicProgress::V2Size];
  memcpy(v2, encoded, sizeof(v2)); memcpy(v2, "BCP2", 4);
  DurableClassicReceipt oldReceipt; oldReceipt.record(7, 12, request);
  oldReceipt.encode(v2 + ClassicProgress::LegacySize);
  assert(ClassicProgress::V2Journal::save(legacyNvs, v2));
  core = ControllerCore(); restoreClassicProgress(clockMs);
  assert(core.scores[0] == 1 && core.scoreJournal.count == 0 &&
         durableClassicReceipt.sequence == 12);
  puts("PASS durable receipt, journal compensation, BCP1/BCP2 migration");
  puts("PASS live classic checkpoint: delayed ACK, torn writes, replica recovery, reconnect, nonrunning timer and roster validation");
}
'''

with tempfile.TemporaryDirectory() as directory:
    source = Path(directory) / "classic_recovery.cpp"
    binary = Path(directory) / "classic_recovery"
    source.write_text(fakes + implementation + scenarios)
    subprocess.run(
        ["g++", "-std=c++11", "-O1", "-fsanitize=undefined", "-I" + str(runtime),
         str(source), "-o", str(binary)], check=True
    )
    subprocess.run([str(binary)], check=True)
