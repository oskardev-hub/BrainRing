#pragma once
#include "ClassicProgress.h"
#include "ArenaTournament.h"
#include "TaskMemory.h"

// One durable generation owns configuration, roster, scores, history, command
// receipts and the Arena board. Team slots are stable during a tournament;
// names are labels in this snapshot, never independently committed identities.
// Timers and input edges deliberately use the existing safe reboot semantics.
struct SessionProgress {
  static constexpr size_t Header = 16, ConfigOffset = Header;
  static constexpr size_t RosterOffset = ConfigOffset + SettingsRecord::SIZE;
  static constexpr size_t TeamSize = 101;
  static constexpr size_t ClassicOffset = RosterOffset + 8 + ControllerCore::TEAMS * TeamSize;
  static constexpr size_t ArenaOffset = ClassicOffset + ClassicProgress::Size;
  static constexpr size_t Size = ArenaOffset + Arena::RecordSize;
  using Envelope = SettingsJournal<Size>;

  static void encode(const ControllerCore &settings, const ClassicProgress &progress,
                     const uint8_t *arena, uint8_t *out) {
    memset(out, 0, Size);
    memcpy(out, "BRSN", 4);
    Envelope::putNumber(out + 4, 1); // explicitly versioned session codec
    Envelope::putNumber(out + 8, ClassicProgress::Size);
    Envelope::putNumber(out + 12, Arena::RecordSize);
    SettingsRecord::encode(settings, out + ConfigOffset);
    uint8_t *roster = out + RosterOffset;
    roster[0] = settings.teamCount;
    Envelope::putNumber(roster + 4, settings.activeMask);
    for (unsigned i = 0; i < ControllerCore::TEAMS; ++i) {
      uint8_t *p = roster + 8 + i * TeamSize;
      Envelope::putNumber(p, settings.colors[i]);
      memcpy(p + 4, settings.teamNames[i], 97);
    }
    progress.encode(out + ClassicOffset, ClassicProgress::roster(settings));
    memcpy(out + ArenaOffset, arena, Arena::RecordSize);
  }

  // Call on a temporary core. No live state is published until all three
  // codecs and their cross-record score/roster invariants have been checked.
  static bool decode(const uint8_t *data, ControllerCore &next,
                     ClassicProgress &progress, Arena::Game &arena, uint32_t now) {
    if (memcmp(data, "BRSN", 4) || Envelope::number(data + 4) != 1 ||
        Envelope::number(data + 8) != ClassicProgress::Size ||
        Envelope::number(data + 12) != Arena::RecordSize) return false;
    const uint8_t *roster = data + RosterOffset;
    const unsigned count = roster[0];
    if (!count || count > ControllerCore::TEAMS || roster[1] || roster[2] || roster[3]) return false;
    const uint32_t mask = Envelope::number(roster + 4);
    const uint32_t allowed = count == 32 ? UINT32_MAX : (1u << count) - 1;
    if (!mask || (mask & ~allowed)) return false;
    // The legacy config packet carries only the first four participation
    // bits. Seed its complete, validated roster before decoding that packet:
    // a cold boot may still have an unrelated four-team legacy configuration.
    next.live.phase = next.live.team = 0;
    next.teamCount = count;
    next.activeMask = mask;
    if (!SettingsRecord::decode(data + ConfigOffset, SettingsRecord::SIZE, next)) return false;
    next.teamCount = count;
    next.activeMask = mask;
    for (unsigned i = 0; i < ControllerCore::TEAMS; ++i) {
      const uint8_t *p = roster + 8 + i * TeamSize;
      const char *name = reinterpret_cast<const char *>(p + 4);
      if (Envelope::number(p) > 0xffffff || !ControllerCore::validName(name, strnlen(name, 97))) return false;
      next.colors[i] = Envelope::number(p);
      memcpy(next.teamNames[i], name, 97);
    }
    next.refreshMask();
    if (!progress.decode(data + ClassicOffset, next)) return false;
    // Check raw persisted scores before Arena::decode applies its reboot rules.
    Arena::Game saved;
    memcpy(&saved, data + ArenaOffset, sizeof saved);
    if (saved.stage != Arena::Off) {
      if (saved.teams != next.teamCount || saved.teams > Arena::MaxTeams) return false;
      for (unsigned i = 0; i < saved.teams; ++i)
        if (saved.scores[i] != progress.scores[i]) return false;
    }
    progress.restore(next, now);
    if (!Arena::decode(arena, data + ArenaOffset, next, now)) return false;
    // Recovery must preserve the journal while safely stopping running timers.
    next.scoreJournal = progress.history;
    return true;
  }
};

// Heap-backed journal for the larger session. In particular, no several-KiB
// temporary record is put on the shared OTA/settings worker's stack. Flash I/O
// buffers stay in internal RAM while the flash cache may be unavailable.
template<class Primary, class Secondary> struct SessionStorage {
  using Journal = SessionProgress::Envelope;
  Primary &primary;
  Secondary &secondary;
  bool primaryWritten = false, secondaryWritten = false;
  SessionStorage(Primary &p, Secondary &s) : primary(p), secondary(s) {}

  int latest(uint8_t *best, uint8_t *scratch) {
    int selected = -1;
    for (int slot = 0; slot < 2; ++slot) {
      for (unsigned replica = 0; replica < 2; ++replica) {
        const bool read = replica ? secondary.read(slot, scratch, Journal::SIZE) :
                                    primary.read(slot, scratch, Journal::SIZE);
        if (!read || !Journal::valid(scratch)) continue;
        if (selected < 0 || int32_t(Journal::number(scratch + 4) - Journal::number(best + 4)) > 0) {
          memcpy(best, scratch, Journal::SIZE);
          selected = slot;
        }
      }
    }
    return selected;
  }

  bool load(uint8_t *payload) {
    auto memory = TaskMemory::internalBuffer(2 * Journal::SIZE);
    if (!memory) return false;
    auto *record = reinterpret_cast<uint8_t *>(memory.get());
    if (latest(record, record + Journal::SIZE) < 0) return false;
    memcpy(payload, record + 8, SessionProgress::Size);
    return true;
  }

  bool save(const uint8_t *payload) {
    auto memory = TaskMemory::internalBuffer(2 * Journal::SIZE);
    if (!memory) return false;
    auto *record = reinterpret_cast<uint8_t *>(memory.get());
    auto *check = record + Journal::SIZE;
    const int previous = latest(record, check);
    const uint32_t generation = previous < 0 ? 1 : Journal::number(record + 4) + 1;
    memcpy(record, "BRJ1", 4); Journal::putNumber(record + 4, generation);
    memcpy(record + 8, payload, SessionProgress::Size);
    Journal::putNumber(record + Journal::SIZE - 4, SettingsRecord::crc(record, Journal::SIZE - 4));
    const int slot = previous == 0 ? 1 : 0;
    primaryWritten = primary.write(slot, record, Journal::SIZE) &&
                     primary.read(slot, check, Journal::SIZE) && !memcmp(record, check, Journal::SIZE);
    secondaryWritten = secondary.write(slot, record, Journal::SIZE) &&
                       secondary.read(slot, check, Journal::SIZE) && !memcmp(record, check, Journal::SIZE);
    return primaryWritten || secondaryWritten;
  }
};
