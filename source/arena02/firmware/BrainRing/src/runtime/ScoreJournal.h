#pragma once
#include <stdint.h>
#include <string.h>

// Bounded, controller-owned audit tail. Explicit wire encoding avoids padding
// and keeps the durable record independent of the OTA raw checkpoint layout.
struct ScoreJournal {
  enum Reason : uint8_t { Correct = 1, Wrong = 2, FalseStart = 3, Compensation = 4 };
  static constexpr unsigned Capacity = 16;
  static constexpr unsigned LegacyEntrySize = 14, LegacySize = 5 + Capacity * LegacyEntrySize;
  static constexpr unsigned EntrySize = 16, Size = 5 + Capacity * EntrySize;
  struct Entry {
    uint32_t id = 0, target = 0;
    uint16_t question = 0;
    int32_t delta = 0;
    uint8_t team = 0, reason = 0;
  };
  uint32_t next = 1;
  uint8_t count = 0;
  Entry entries[Capacity];
  static uint32_t get(const uint8_t *p, unsigned n) {
    uint32_t v = 0; for (unsigned i = 0; i < n; ++i) v |= uint32_t(p[i]) << (8 * i);
    return v;
  }
  static void put(uint8_t *p, uint32_t v, unsigned n) {
    for (unsigned i = 0; i < n; ++i) p[i] = uint8_t(v >> (8 * i));
  }
  void clear() { count = 0; for (auto &e : entries) e = Entry(); }
  void append(uint16_t question, uint8_t team, int32_t delta, Reason reason, uint32_t target = 0) {
    if (!delta) return;
    if (count == Capacity) {
      for (unsigned i = 1; i < Capacity; ++i) entries[i - 1] = entries[i];
      --count;
    }
    Entry &e = entries[count++];
    e.id = next++; if (!next) next = 1;
    e.target = target; e.question = question; e.team = team; e.delta = delta; e.reason = reason;
  }
  const Entry *lastUndoable() const {
    if (!count || entries[count - 1].reason == Compensation) return nullptr;
    return &entries[count - 1];
  }
  void encode(uint8_t *p) const {
    memset(p, 0, Size); put(p, next, 4); p[4] = count;
    for (unsigned i = 0; i < count; ++i) {
      const Entry &e = entries[i]; uint8_t *q = p + 5 + EntrySize * i;
      put(q, e.id, 4); put(q + 4, e.target, 4); put(q + 8, e.question, 2);
      put(q + 10, uint32_t(e.delta), 4); q[14] = e.team; q[15] = e.reason;
    }
  }
  bool encodeLegacy(uint8_t *p) const {
    // A legacy history must never describe a different compensating delta.
    // The old client can use its unchanged protocol until wide entries occur.
    for (unsigned i = 0; i < count; ++i)
      if (entries[i].delta < -19998 || entries[i].delta > 19998) return false;
    memset(p, 0, LegacySize); put(p, next, 4); p[4] = count;
    for (unsigned i = 0; i < count; ++i) {
      const Entry &e = entries[i]; uint8_t *q = p + 5 + LegacyEntrySize * i;
      put(q, e.id, 4); put(q + 4, e.target, 4); put(q + 8, e.question, 2);
      put(q + 10, uint16_t(e.delta), 2); q[12] = e.team; q[13] = e.reason;
    }
    return true;
  }
  bool matches(const ScoreJournal &other) const {
    if (next != other.next || count != other.count) return false;
    for (unsigned i = 0; i < count; ++i) {
      const Entry &a = entries[i], &b = other.entries[i];
      if (a.id != b.id || a.target != b.target || a.question != b.question ||
          a.delta != b.delta || a.team != b.team || a.reason != b.reason) return false;
    }
    return true;
  }
  bool decodeRecord(const uint8_t *p, unsigned teams, bool legacy) {
    ScoreJournal v; v.next = get(p, 4); v.count = p[4];
    if (!v.next || v.count > Capacity) return false;
    const unsigned entrySize = legacy ? LegacyEntrySize : EntrySize;
    for (unsigned i = 0; i < Capacity; ++i) {
      const uint8_t *q = p + 5 + entrySize * i;
      if (i >= v.count) {
        for (unsigned j = 0; j < entrySize; ++j) if (q[j]) return false;
        continue;
      }
      Entry &e = v.entries[i]; e.id = get(q, 4); e.target = get(q + 4, 4);
      e.question = get(q + 8, 2);
      const uint32_t raw = get(q + 10, legacy ? 2 : 4);
      const int64_t signedDelta = legacy ? (raw < 32768 ? int64_t(raw) : int64_t(raw) - 65536)
                                        : (raw <= INT32_MAX ? int64_t(raw) : int64_t(raw) - 4294967296LL);
      if (signedDelta < -INT32_MAX || signedDelta > INT32_MAX ||
          (legacy && (signedDelta < -19998 || signedDelta > 19998))) return false;
      e.delta = int32_t(signedDelta);
      e.team = q[legacy ? 12 : 14]; e.reason = q[legacy ? 13 : 15];
      if (!e.id || !e.delta ||
          e.team >= teams || e.reason < Correct || e.reason > Compensation ||
          (e.reason == Correct && e.delta < 0) ||
          ((e.reason == Wrong || e.reason == FalseStart) && e.delta > 0) ||
          (e.reason == Compensation ? !e.target : e.target != 0)) return false;
      if (i) {
        const Entry &prev = v.entries[i - 1];
        if (e.id != (prev.id == UINT32_MAX ? 1u : prev.id + 1)) return false;
        if (e.reason == Compensation &&
            (prev.reason == Compensation || e.target != prev.id || e.team != prev.team || e.delta != -prev.delta)) return false;
      }
    }
    if (v.count) {
      uint32_t id = v.entries[v.count - 1].id;
      if (v.next != (id == UINT32_MAX ? 1u : id + 1)) return false;
    }
    *this = v; return true;
  }
  bool decode(const uint8_t *p, unsigned teams) { return decodeRecord(p, teams, false); }
  bool decodeLegacy(const uint8_t *p, unsigned teams) { return decodeRecord(p, teams, true); }
};

// A private BLE read is a complete snapshot, never a stream of partial events.
// The client checks its revision against the currently displayed board.
namespace ScoreHistoryWire {
constexpr unsigned Size = 8 + ScoreJournal::Size + 1;
inline void encode(uint8_t *p, const ScoreJournal &journal, uint32_t revision, bool available, bool durable) {
  memset(p, 0, Size);
  p[0] = 'B'; p[1] = 'J'; p[2] = 2;
  if (available) {
    p[3] = 1 | (durable ? 2 : 0);
    ScoreJournal::put(p + 4, revision, 4);
    journal.encode(p + 8);
  }
  for (unsigned i = 0; i < Size - 1; ++i) p[Size - 1] ^= p[i];
}
}
