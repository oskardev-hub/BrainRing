#pragma once
#include "ControllerCore.h"

// Public read-only protocol. Never serialize the operator snapshot or raw
// ControllerCore. Arena/legacy desktop state is unavailable until its own
// explicit disclosure policy is implemented.
namespace PublicProjection {
constexpr uint8_t Version = 1, Request = 1, Reply = 2;
constexpr unsigned Size = 64, PageTeams = 16;
static_assert(ControllerCore::TEAMS <= 2 * PageTeams, "extend public paging");
inline void put16(uint8_t *p, uint16_t n) {
  p[0] = uint8_t(n); p[1] = uint8_t(n >> 8);
}
inline void put32(uint8_t *p, uint32_t n) {
  for (unsigned i = 0; i < 4; ++i) p[i] = uint8_t(n >> (8 * i));
}
inline bool hasMagic(const uint8_t *p) { return !memcmp(p, "BRPUB001", 8); }
inline bool validRequest(const uint8_t *p) {
  if (!hasMagic(p) || p[8] != Request || p[9] != Version || p[10] > 1 || p[11]) return false;
  uint8_t checksum = 0;
  for (unsigned i = 0; i < Size; ++i) checksum ^= p[i];
  if (checksum || !(p[12] | p[13] | p[14] | p[15])) return false;
  for (unsigned i = 16; i < Size - 1; ++i) if (p[i]) return false;
  return true;
}
inline void encode(uint8_t *out, const uint8_t *request, const ControllerCore &core,
                   uint32_t now, uint32_t boot, bool unavailable) {
  memset(out, 0, Size);
  memcpy(out, "BRPUB001", 8);
  out[8] = Reply; out[9] = Version; out[10] = request[10];
  memcpy(out + 12, request + 12, 4);
  put32(out + 16, boot);
  if (!unavailable && !core.lamp.mode && !core.hallHeld()) {
    out[11] = 1; // active classic game
    put32(out + 20, core.generation);
    put16(out + 24, core.question);
    out[26] = core.live.phase;
    out[27] = core.live.team <= core.teamCount ? core.live.team : 0;
    const uint32_t duration = core.live.phase == 3 ? core.answerSeconds * 1000UL :
                              core.live.phase == 2 ? core.waitSeconds * 1000UL : 0;
    const uint32_t age = ControllerCore::elapsed(now, core.live.phase == 3 ? core.wonAt : core.openedAt);
    put16(out + 28, duration > age ? (duration - age + 99) / 100 : 0);
    out[30] = core.teamCount;
    // A final result is the only disclosure event in this initial classic
    // projection. Hidden scores occupy zero bytes even on page 1.
    if (core.live.phase == 7) {
      out[11] |= 2;
      const unsigned start = request[10] * PageTeams;
      for (unsigned i = 0; i < PageTeams && start + i < core.teamCount; ++i)
        put16(out + 31 + i * 2, uint16_t(ControllerCore::legacyScore(core.scores[start + i])));
    }
  }
  for (unsigned i = 0; i < Size - 1; ++i) out[63] ^= out[i];
}
}
