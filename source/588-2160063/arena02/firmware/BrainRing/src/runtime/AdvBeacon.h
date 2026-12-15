#pragma once
#include <stddef.h>
#include <stdint.h>
// Connectionless status beacon placed in the primary advertising payload (not the
// scan response) so a phone can read it with a passive background scan without
// opening the single GATT connection. It carries no secret, only that something waits.
// AD structure, 8 bytes: len=7, type=0xFF, company 0xFFFF (test id, little endian),
// 'B','R', version, flags.
namespace AdvBeacon {
 static constexpr uint8_t Version = 1;
 static constexpr uint8_t FlagBrowserRequest = 1;  // a computer asks for access
 static constexpr uint8_t Allowed = FlagBrowserRequest;
 static constexpr size_t Size = 8;
 inline uint8_t flagsFor(unsigned waitingBrowserRequests) {
  return waitingBrowserRequests ? FlagBrowserRequest : 0;
 }
 inline void encode(uint8_t flags, uint8_t *out) {
  out[0] = 7; out[1] = 0xFF; out[2] = 0xFF; out[3] = 0xFF;
  out[4] = 'B'; out[5] = 'R'; out[6] = Version; out[7] = flags & Allowed;
 }
}
