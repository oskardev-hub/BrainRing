#pragma once
#include "SettingsJournal.h"
#include "DurableClassicReceipt.h"

// Ordinary power-loss recovery is separate from the exact OTA maintenance
// checkpoint. Only confirmed game progress is retained; input edges and running
// timers are never restored from an earlier boot.
struct ClassicProgress {
  static constexpr size_t LegacySize = 22 + 3 * ControllerCore::TEAMS;
  static constexpr size_t Size = LegacySize + DurableClassicReceipt::Size;
  using Journal = SettingsJournal<Size>;
  using LegacyJournal = SettingsJournal<LegacySize>;

  uint16_t question = 1;
  uint8_t phase = 0, scene = 0, team = 0, count = 0;
  uint32_t seen = 0, blocked = 0;
  int16_t scores[ControllerCore::TEAMS] = {};
  uint8_t attempts[ControllerCore::TEAMS] = {};
  DurableClassicReceipt receipt;

  static ClassicProgress capture(const ControllerCore &core, const DurableClassicReceipt &receipt = DurableClassicReceipt()) {
    ClassicProgress value;
    value.question = core.question;
    value.receipt = receipt;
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
           team == other.team && count == other.count && seen == other.seen && receipt.matches(other.receipt) &&
           blocked == other.blocked && !memcmp(scores, other.scores, sizeof(scores)) &&
           !memcmp(attempts, other.attempts, sizeof(attempts));
  }

  // Scores belong to roster positions. Never apply them to a different roster.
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
    memcpy(data, "BCP2", 4);
    data[4] = uint8_t(question);
    data[5] = uint8_t(question >> 8);
    data[6] = phase;
    data[7] = scene;
    data[8] = team;
    data[9] = count;
    Journal::putNumber(data + 10, rosterId);
    Journal::putNumber(data + 14, seen);
    Journal::putNumber(data + 18, blocked);
    for (unsigned i = 0; i < ControllerCore::TEAMS; ++i) {
      const auto score = uint16_t(scores[i]);
      data[22 + 2 * i] = uint8_t(score);
      data[23 + 2 * i] = uint8_t(score >> 8);
    }
    memcpy(data + 22 + 2 * ControllerCore::TEAMS, attempts, sizeof(attempts));
    receipt.encode(data + LegacySize);
  }

  bool decode(const uint8_t *data, const ControllerCore &core) {
    ClassicProgress value;
    value.question = uint16_t(data[4]) | (uint16_t(data[5]) << 8);
    value.phase = data[6];
    value.scene = data[7];
    value.team = data[8];
    value.count = data[9];
    if (memcmp(data, "BCP2", 4) || !value.count ||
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
      const uint16_t raw = uint16_t(data[22 + 2 * i]) | (uint16_t(data[23 + 2 * i]) << 8);
      const int32_t score = raw < 32768u ? int32_t(raw) : int32_t(raw) - 65536;
      const uint8_t tried = data[22 + 2 * ControllerCore::TEAMS + i];
      if (score < -9999 || score > 9999 || (i >= value.count && (score || tried)) ||
          (value.phase != 0 && tried)) return false;
      value.scores[i] = int16_t(score);
      value.attempts[i] = tried;
    }
    if (!value.receipt.decode(data + LegacySize)) return false;
    *this = value;
    return true;
  }

  void restore(ControllerCore &core, uint32_t now) const {
    core.question = question;
    core.reading(false, now, true);
    memcpy(core.scores, scores, sizeof(scores));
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

// Read old BCP1 slots in place, preserving their original generation. The next
// commit writes BCP2 to the opposite slot; no separate migration transaction.
template<class Backend> struct ClassicProgressBackend {
  Backend &backend;
  explicit ClassicProgressBackend(Backend &b) : backend(b) {}
  bool read(int slot, uint8_t *data, size_t size) {
    using Current = ClassicProgress::Journal;
    using Legacy = ClassicProgress::LegacyJournal;
    if (size != Current::SIZE) return false;
    if (backend.read(slot, data, size) && Current::valid(data)) return true;
    uint8_t old[Legacy::SIZE];
    if (!backend.read(slot, old, sizeof(old)) || !Legacy::valid(old) ||
        memcmp(old + 8, "BCP1", 4)) return false;
    memset(data, 0, size);
    memcpy(data, old, 8 + ClassicProgress::LegacySize);
    memcpy(data + 8, "BCP2", 4);
    Current::putNumber(data + size - 4, SettingsRecord::crc(data, size - 4));
    return true;
  }
  bool write(int slot, const uint8_t *data, size_t size) {
    return backend.write(slot, data, size);
  }
};
