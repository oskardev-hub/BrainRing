#pragma once
// Takeover copy of the running "Покоління 12-18" game.
//
// The questions of the game live in the operator's browser. If that device is
// lost, another paired phone or computer must be able to continue without a
// file that nobody has at hand. The page therefore also hands the lamp a text
// copy of the game: question and answer texts, team names, card texts and the
// names of media files. Photos and videos are never stored here. The lamp only
// keeps the bytes (checked as one JSON object) and returns them to an
// authorised operator; it does not interpret them and never sends them to the
// audience. What the hall may show comes from the separate, whitelisted
// document projection.
//
// Pure C++11 so host tests and the simulator run the same code.
#include "OriginalShow.h"
#include "SettingsRecord.h"

namespace Show {
namespace Copy {

constexpr size_t Max = 40 * 1024;            // JSON bytes
constexpr size_t IdSize = 36;                 // stored, NUL padded
constexpr size_t Head = 4 + IdSize + 4 + 4;   // magic, id, length, body CRC
constexpr size_t FileMax = Head + Max + 4;    // + CRC of everything before it
constexpr char Magic[4] = {'O', 'G', 'C', '1'};

enum class Res : uint8_t { Ok, Invalid, TooLarge, Busy, Storage, Off };
inline const char *resName(Res r) {
  static const char *n[] = {"ok", "invalid", "too_large", "busy", "storage", "off"};
  return n[uint8_t(r)];
}

// Same rule as the hall projection: "g" + up to 31 lowercase letters or digits.
inline bool validId(const char *id) {
  if (!id || id[0] != 'g') return false;
  const size_t n = strlen(id);
  return n > 1 && n <= 32 && strspn(id, "abcdefghijklmnopqrstuvwxyz0123456789") == n;
}

inline void put32(uint8_t *p, uint32_t v) { for (unsigned i = 0; i < 4; ++i) p[i] = uint8_t(v >> (8 * i)); }
inline uint32_t get32(const uint8_t *p) { return uint32_t(p[0]) | (uint32_t(p[1]) << 8) | (uint32_t(p[2]) << 16) | (uint32_t(p[3]) << 24); }

// Returns the stored size, or 0 when the request is not an acceptable copy.
inline size_t encode(uint8_t *out, size_t capacity, const char *id, const char *body, size_t n, Res *why = nullptr) {
  auto fail = [&](Res r) { if (why) *why = r; return size_t(0); };
  if (!validId(id)) return fail(Res::Invalid);
  if (n > Max) return fail(Res::TooLarge);
  if (!n || !body || !validJson(body, n)) return fail(Res::Invalid);
  const size_t total = Head + n + 4;
  if (capacity < total) return fail(Res::TooLarge);
  memset(out, 0, Head);
  memcpy(out, Magic, 4);
  memcpy(out + 4, id, strlen(id));
  put32(out + 4 + IdSize, uint32_t(n));
  put32(out + 8 + IdSize, SettingsRecord::crc(reinterpret_cast<const uint8_t *>(body), n));
  memcpy(out + Head, body, n);
  put32(out + Head + n, SettingsRecord::crc(out, Head + n));
  if (why) *why = Res::Ok;
  return total;
}

struct View { const char *id = ""; const char *body = nullptr; size_t length = 0; };

// A stored file is used only if every field is consistent.
inline bool decode(const uint8_t *in, size_t size, View &view) {
  if (!in || size < Head + 1 + 4 || size > FileMax || memcmp(in, Magic, 4)) return false;
  const uint32_t n = get32(in + 4 + IdSize);
  if (!n || n > Max || size != Head + size_t(n) + 4) return false;
  if (get32(in + Head + n) != SettingsRecord::crc(in, Head + n)) return false;
  if (get32(in + 8 + IdSize) != SettingsRecord::crc(in + Head, n)) return false;
  const char *id = reinterpret_cast<const char *>(in + 4);
  if (strnlen(id, IdSize) >= IdSize || !validId(id)) return false;
  const char *body = reinterpret_cast<const char *>(in + Head);
  if (!validJson(body, n)) return false;
  view.id = id; view.body = body; view.length = n;
  return true;
}

} // namespace Copy
} // namespace Show
