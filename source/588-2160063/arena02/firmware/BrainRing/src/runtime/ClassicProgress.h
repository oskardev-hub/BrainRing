#pragma once
#include "SettingsJournal.h"
#include "DurableClassicReceipt.h"

// Ordinary power-loss recovery is separate from the exact OTA maintenance
// checkpoint. Only confirmed game progress is retained; input edges and running
// timers are never restored from an earlier boot.
struct ClassicProgress {
  static constexpr size_t LegacySize = 22 + 3 * ControllerCore::TEAMS;
  static constexpr size_t V2Size = LegacySize + DurableClassicReceipt::Size;
  static constexpr size_t V3Size = V2Size + ScoreJournal::LegacySize;
  static constexpr size_t BaseSize = 22 + 5 * ControllerCore::TEAMS;
  static constexpr size_t HistoryOffset = BaseSize + DurableClassicReceipt::Size;
  static constexpr size_t Size = HistoryOffset + ScoreJournal::Size;
  using Journal = SettingsJournal<Size>;
  using LegacyJournal = SettingsJournal<LegacySize>;
  using V2Journal = SettingsJournal<V2Size>;
  using V3Journal = SettingsJournal<V3Size>;

  uint16_t question = 1;
  uint8_t phase = 0, scene = 0, team = 0, count = 0;
  uint32_t seen = 0, blocked = 0;
  int32_t scores[ControllerCore::TEAMS] = {};
  uint8_t attempts[ControllerCore::TEAMS] = {};
  DurableClassicReceipt receipt;
  ScoreJournal history;

  static ClassicProgress capture(const ControllerCore &core, const DurableClassicReceipt &receipt = DurableClassicReceipt()) {
    ClassicProgress value;
    value.question = core.question;
    value.receipt = receipt;
    value.history = core.scoreJournal;
    value.count = core.teamCount;
    if (core.live.phase == 4 || core.live.phase == 7) {
      value.phase = core.live.phase;
      value.scene = value.phase == 7 ? 7 : core.live.scene;
      if (value.phase == 4) {
        if (value.scene != 3 && value.scene != 4 && value.scene != 9) value.scene = 9;
        value.team = core.live.team <= value.count ? core.live.team : 0;
      }
    } else {
      const uint32_t allowed = value.count == 32 ? UINT32_MAX : (1u << value.count) - 1;
      value.seen = (core.falseStartBlock || core.falseStartPoint) ? core.falseStartSeenMask & allowed : 0;
      value.blocked = core.falseStartBlockedMask & value.seen;
      memcpy(value.attempts, core.attempts, value.count);
    }
    memcpy(value.scores, core.scores, value.count * sizeof(value.scores[0]));
    return value;
  }

  bool matches(const ClassicProgress &other) const {
    return question == other.question && phase == other.phase && scene == other.scene &&
           team == other.team && count == other.count && seen == other.seen && receipt.matches(other.receipt) && history.matches(other.history) &&
           blocked == other.blocked && !memcmp(scores, other.scores, sizeof(scores)) &&
           !memcmp(attempts, other.attempts, sizeof(attempts));
  }

  // The legacy roster digest is retained for migration. New session records
  // atomically include the complete roster, so a display-name edit never
  // separates the team from its scores or invalidates tournament recovery.
  static uint32_t roster(const ControllerCore &core) {
    uint32_t hash = 2166136261u;
    for (unsigned team = 0; team < core.teamCount; ++team) {
      const auto &name = core.teamNames[team];
      size_t length = strnlen(name, sizeof(name));
      for (size_t i = 0; i < length; ++i)
        hash = (hash ^ uint8_t(name[i])) * 16777619u;
      hash = (hash ^ 255u) * 16777619u;
    }
    return hash;
  }

  void encode(uint8_t *data, uint32_t rosterId) const {
    memcpy(data, "BCP4", 4);
    data[4] = uint8_t(question);
    data[5] = uint8_t(question >> 8);
    data[6] = phase;
    data[7] = scene;
    data[8] = team;
    data[9] = count;
    Journal::putNumber(data + 10, rosterId);
    Journal::putNumber(data + 14, seen);
    Journal::putNumber(data + 18, blocked);
    for (unsigned i = 0; i < ControllerCore::TEAMS; ++i)
      Journal::putNumber(data + 22 + 4 * i, uint32_t(scores[i]));
    memcpy(data + 22 + 4 * ControllerCore::TEAMS, attempts, sizeof(attempts));
    receipt.encode(data + BaseSize);
    history.encode(data + HistoryOffset);
  }

  bool decode(const uint8_t *data, const ControllerCore &core) {
    ClassicProgress value;
    value.question = uint16_t(data[4]) | (uint16_t(data[5]) << 8);
    value.phase = data[6];
    value.scene = data[7];
    value.team = data[8];
    value.count = data[9];
    if (memcmp(data, "BCP4", 4) || !value.count ||
        value.count > ControllerCore::TEAMS || value.count != core.teamCount ||
        Journal::number(data + 10) != roster(core) || value.team > value.count)
      return false;
    if ((value.phase == 0 && (value.scene || value.team)) ||
        (value.phase == 4 && value.scene != 3 && value.scene != 4 && value.scene != 9) ||
        (value.phase == 7 && (value.scene != 7 || value.team)) ||
        (value.phase != 0 && value.phase != 4 && value.phase != 7))
      return false;
    value.seen = Journal::number(data + 14);
    value.blocked = Journal::number(data + 18);
    const uint32_t allowed = value.count == 32 ? UINT32_MAX : (1u << value.count) - 1;
    if ((value.seen & ~allowed) || (value.blocked & ~value.seen) ||
        (value.phase != 0 && value.seen)) return false;
    for (unsigned i = 0; i < ControllerCore::TEAMS; ++i) {
      const uint32_t raw = Journal::number(data + 22 + 4 * i);
      const int32_t score = raw <= INT32_MAX ? int32_t(raw) : int32_t(int64_t(raw) - 0x100000000ll);
      const uint8_t tried = data[22 + 4 * ControllerCore::TEAMS + i];
      if (score < ControllerCore::ScoreMin || score > ControllerCore::ScoreMax || (i >= value.count && (score || tried)) ||
          (value.phase != 0 && tried)) return false;
      value.scores[i] = score;
      value.attempts[i] = tried;
    }
    if (!value.receipt.decode(data + BaseSize) || !value.history.decode(data + HistoryOffset, value.count)) return false;
    *this = value;
    return true;
  }

  void restore(ControllerCore &core, uint32_t now) const {
    core.question = question;
    core.reading(false, now, true);
    memcpy(core.scores, scores, sizeof(scores));
    core.scoreJournal = history;
    memcpy(core.attempts, attempts, sizeof(attempts));
    core.falseStartSeenMask = seen;
    core.falseStartBlockedMask = blocked;
    core.refreshMask();
    core.live.phase = phase;
    core.live.scene = scene;
    if (phase == 7) {
      core.setResultTeam();
      core.resultsAt = now;
    } else {
      core.setTeam(int(team) - 1);
    }
    core.openedAt = core.wonAt = core.cueAt = 0;
    core.cueActive = false;
  }
};

// Migrate the explicitly encoded BCP1/2/3 payloads, including their original
// signed 16-bit scores and BCP3 journal, into BCP4. The old slot is read-only;
// the next commit writes the new atomic session namespace.
template<class Backend> struct ClassicProgressBackend {
  Backend &backend;
  explicit ClassicProgressBackend(Backend &b) : backend(b) {}
  template<class Old> bool migrate(int slot, uint8_t *data, size_t size,
                                   const char *magic, bool hasReceipt, bool hasHistory) {
    uint8_t old[Old::SIZE];
    if (!backend.read(slot, old, sizeof(old)) || !Old::valid(old) ||
        memcmp(old + 8, magic, 4)) return false;
    const uint8_t *p = old + 8;
    if (!p[9] || p[9] > ControllerCore::TEAMS) return false;
    memset(data, 0, size);
    memcpy(data, old, 8);
    uint8_t *out = data + 8;
    memcpy(out, p, 22); memcpy(out, "BCP4", 4);
    for (unsigned i = 0; i < ControllerCore::TEAMS; ++i) {
      const uint16_t raw = uint16_t(p[22 + 2 * i]) | (uint16_t(p[23 + 2 * i]) << 8);
      const int32_t score = raw < 32768 ? int32_t(raw) : int32_t(raw) - 65536;
      ClassicProgress::Journal::putNumber(out + 22 + 4 * i, uint32_t(score));
    }
    memcpy(out + 22 + 4 * ControllerCore::TEAMS, p + 22 + 2 * ControllerCore::TEAMS,
           ControllerCore::TEAMS);
    if (hasReceipt) {
      if (Old::SIZE < ClassicProgress::V2Size + 12) return false;
      for (unsigned i = 0; i < DurableClassicReceipt::Size; ++i)
        out[ClassicProgress::BaseSize + i] = p[ClassicProgress::LegacySize + i];
    }
    else DurableClassicReceipt().encode(out + ClassicProgress::BaseSize);
    ScoreJournal history;
    if (hasHistory && !history.decodeLegacy(p + ClassicProgress::V2Size, p[9])) return false;
    history.encode(out + ClassicProgress::HistoryOffset);
    ClassicProgress::Journal::putNumber(data + size - 4, SettingsRecord::crc(data, size - 4));
    return true;
  }
  bool read(int slot, uint8_t *data, size_t size) {
    using Current = ClassicProgress::Journal;
    if (size != Current::SIZE) return false;
    if (backend.read(slot, data, size) && Current::valid(data)) return true;
    return migrate<ClassicProgress::V3Journal>(slot, data, size, "BCP3", true, true) ||
           migrate<ClassicProgress::V2Journal>(slot, data, size, "BCP2", true, false) ||
           migrate<ClassicProgress::LegacyJournal>(slot, data, size, "BCP1", false, false);
  }
  bool write(int slot, const uint8_t *data, size_t size) {
    return backend.write(slot, data, size);
  }
};
