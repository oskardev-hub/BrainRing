#pragma once
#include "ControllerCore.h"
#include <stddef.h>
#include <new>
#include <type_traits>

// Frozen layout used by BRGAME02 releases through Android 530 / firmware
// 2160047. Never read these bytes as a current ControllerCore: widening scores
// moves question/inputRound and widening the journal moves each entry.
namespace ManagedCheckpointLegacy {
struct Journal {
  struct Entry {
    uint32_t id = 0, target = 0;
    uint16_t question = 0;
    int16_t delta = 0;
    uint8_t team = 0, reason = 0;
  };
  uint32_t next = 1;
  uint8_t count = 0;
  Entry entries[16];
};
struct Core {
  uint8_t teamCount = 4;
  char teamNames[32][97] = {}, nameDraft[32][97] = {};
  uint8_t nameReceived[32] = {}, nameLength[32] = {};
  LampState lamp;
  MiniState live;
  uint32_t colors[32] = {};
  uint8_t effects[10] = {};
  EffectProfile profiles[11], profileDraft[11];
  bool profilePending[11] = {};
  uint8_t indicatorEffect = 0, indicatorBrightness = 100, indicatorSpeed = 45;
  uint8_t waitSeconds = 0, attemptLimit = 1, points = 1, wrongPenalty = 0,
          falseStartPenalty = 1, wrongMode = 0;
  uint32_t activeMask = 15;
  uint16_t answerSeconds = 30, maxQuestions = 0, targetScore = 0, lastSequence = 0;
  bool falseStartBlock = false, falseStartPoint = false;
  uint32_t falseStartSeenMask = 0, falseStartBlockedMask = 0;
  bool cueActive = false, remoteEnabled = false, autoAdvance = true,
       useQueue = true, sequenceValid = false, dirty = false;
  uint32_t generation = 0, openedAt = 0, wonAt = 0, cueAt = 0, resultsAt = 0;
  uint8_t cueScene = 0;
  int32_t cueTeam = -1;
  uint8_t attempts[32] = {}, queue[32] = {}, queueCount = 0;
  int16_t scores[32] = {};
  uint16_t question = 1, inputRound = 1;
  uint32_t inputRoundAt = 0;
  bool inputRoundTimed = false;
  Journal scoreJournal;
};
static constexpr size_t PrefixBytes = 7100, PreJournalBytes = 7112, Bytes = 7376;
static_assert(sizeof(LampState) == 20 && sizeof(MiniState) == 36 && sizeof(EffectProfile) == 19,
              "legacy nested checkpoint layouts changed; add explicit migration");
static_assert(sizeof(Journal::Entry) == 16 && sizeof(Journal) == 264 && sizeof(Core) == Bytes,
              "legacy 530 checkpoint layout changed");
static_assert(offsetof(Core, scores) == 7034 && offsetof(Core, question) == 7098 &&
              offsetof(Core, inputRound) == PrefixBytes && offsetof(Core, scoreJournal) == PreJournalBytes,
              "legacy checkpoint offsets changed");
static_assert(std::is_trivially_copyable<Core>::value, "legacy checkpoint must be plain state");

inline bool import(const Core &old, size_t bytes, ControllerCore &next) {
  if ((bytes != PrefixBytes && bytes != PreJournalBytes && bytes != Bytes) ||
      !old.teamCount || old.teamCount > ControllerCore::TEAMS || old.queueCount > old.teamCount ||
      old.live.phase > 7 || old.live.team > old.teamCount) return false;
  // Reconstruct in the caller's internal-RAM scratch buffer. Assignment from a
  // default temporary consumes a full ControllerCore on the ESP32 task stack.
  next.~ControllerCore();
  new (&next) ControllerCore();
  // Reviewed unchanged fields are copied by member, not by a current-object
  // prefix cast. Scalar/array sizes are checked separately from the old DTO.
#define BR_IMPORT_MEMBER(name) \
  static_assert(sizeof(next.name) == sizeof(old.name), "checkpoint member changed: " #name); \
  memcpy(&next.name, &old.name, sizeof(next.name))
  BR_IMPORT_MEMBER(teamCount); BR_IMPORT_MEMBER(teamNames); BR_IMPORT_MEMBER(nameDraft);
  BR_IMPORT_MEMBER(nameReceived); BR_IMPORT_MEMBER(nameLength);
  BR_IMPORT_MEMBER(lamp); BR_IMPORT_MEMBER(live); BR_IMPORT_MEMBER(colors);
  BR_IMPORT_MEMBER(effects); BR_IMPORT_MEMBER(profiles); BR_IMPORT_MEMBER(profileDraft);
  BR_IMPORT_MEMBER(profilePending); BR_IMPORT_MEMBER(indicatorEffect);
  BR_IMPORT_MEMBER(indicatorBrightness); BR_IMPORT_MEMBER(indicatorSpeed);
  BR_IMPORT_MEMBER(waitSeconds); BR_IMPORT_MEMBER(attemptLimit); BR_IMPORT_MEMBER(points);
  BR_IMPORT_MEMBER(wrongPenalty); BR_IMPORT_MEMBER(falseStartPenalty); BR_IMPORT_MEMBER(wrongMode);
  BR_IMPORT_MEMBER(activeMask); BR_IMPORT_MEMBER(answerSeconds); BR_IMPORT_MEMBER(maxQuestions);
  BR_IMPORT_MEMBER(targetScore); BR_IMPORT_MEMBER(lastSequence); BR_IMPORT_MEMBER(falseStartBlock);
  BR_IMPORT_MEMBER(falseStartPoint); BR_IMPORT_MEMBER(falseStartSeenMask); BR_IMPORT_MEMBER(falseStartBlockedMask);
  BR_IMPORT_MEMBER(cueActive); BR_IMPORT_MEMBER(remoteEnabled); BR_IMPORT_MEMBER(autoAdvance);
  BR_IMPORT_MEMBER(useQueue); BR_IMPORT_MEMBER(sequenceValid); BR_IMPORT_MEMBER(dirty);
  BR_IMPORT_MEMBER(generation); BR_IMPORT_MEMBER(openedAt); BR_IMPORT_MEMBER(wonAt);
  BR_IMPORT_MEMBER(cueAt); BR_IMPORT_MEMBER(resultsAt); BR_IMPORT_MEMBER(cueScene); BR_IMPORT_MEMBER(cueTeam);
  BR_IMPORT_MEMBER(attempts); BR_IMPORT_MEMBER(queue); BR_IMPORT_MEMBER(queueCount); BR_IMPORT_MEMBER(question);
  for (unsigned i = 0; i < ControllerCore::TEAMS; ++i) next.scores[i] = old.scores[i];
  if (bytes >= PreJournalBytes) {
    BR_IMPORT_MEMBER(inputRound); BR_IMPORT_MEMBER(inputRoundAt); BR_IMPORT_MEMBER(inputRoundTimed);
  }
#undef BR_IMPORT_MEMBER
  if (bytes == Bytes) {
    if (!old.scoreJournal.next || old.scoreJournal.count > ScoreJournal::Capacity) return false;
    auto &journal = next.scoreJournal;
    journal.next = old.scoreJournal.next; journal.count = old.scoreJournal.count;
    for (unsigned i = 0; i < journal.count; ++i) {
      const auto &from = old.scoreJournal.entries[i]; auto &to = journal.entries[i];
      to.id = from.id; to.target = from.target; to.question = from.question;
      to.delta = from.delta; to.team = from.team; to.reason = from.reason;
    }
    // Validate widened history through the current codec before publication.
    uint8_t wire[ScoreJournal::Size]; journal.encode(wire);
    if (!journal.decode(wire, next.teamCount)) return false;
  }
  return true;
}
}
