#pragma once
#include <stdint.h>
#include <string.h>
// Phone -> lamp image stream on TCP 48743 (see BRAINRING_OTA_FLOW.md).
//
// Legacy (all releases): client sends the 16-byte token, lamp answers
// {0xa5,0}, client streams the image, lamp answers {0xa6,code}.
//
// Credit flow (release >= 2160045, opt-in by the client): client sends
// Hello (4 bytes) followed by the token. The lamp answers {0xa5,0}, then one
// Credit byte per KiB the client may send. Credits are granted only after the
// previous block is written to flash and only while internal heap can absorb
// the Wi-Fi RX buffers for them. One KiB is always outstanding, so the
// stream cannot stall on credits; the lamp's 10 s no-data guard still applies.
// Signature, release and image checks are unchanged in both modes.
namespace BrainRingRuntime {
namespace LocalOtaWire {
constexpr uint8_t Ready = 0xa5, Result = 0xa6, Credit = 0xa7;
constexpr uint8_t Hello[4] = {'B', 'R', 'C', 2};
constexpr uint32_t Block = 1024;
constexpr uint8_t MinWindow = 1, MaxWindow = 4;
// Extra window only while the heap can hold that many MSS-sized RX frames
// plus lwIP/TCP bookkeeping; measured failures happened at 4.5 KiB free with
// a 1.9 KiB largest block.
constexpr uint32_t RoomyFree = 12288, RoomyLargest = 4096;
constexpr uint32_t ModerateFree = 8192, ModerateLargest = 2048;

inline bool hello(const uint8_t *first16) { return !memcmp(first16, Hello, sizeof(Hello)); }
// After a Hello prefix, the token occupies bytes 4..19 of the stream.
inline bool helloToken(const uint8_t *first16, const uint8_t *next4, const uint8_t *token) {
  return hello(first16) && !memcmp(first16 + 4, token, 12) && !memcmp(next4, token + 12, 4);
}
inline uint32_t blocks(uint32_t size) { return (size + Block - 1) / Block; }
inline uint8_t window(uint32_t freeHeap, uint32_t largest) {
  if (freeHeap >= RoomyFree && largest >= RoomyLargest) return MaxWindow;
  if (freeHeap >= ModerateFree && largest >= ModerateLargest) return 2;
  return MinWindow;
}
// Credits to send now so that granted-written reaches the heap-derived
// window, never beyond the image and never below one outstanding KiB.
inline uint32_t grant(uint32_t granted, uint32_t written, uint32_t total, uint8_t target) {
  if (target < MinWindow) target = MinWindow;
  if (target > MaxWindow) target = MaxWindow;
  if (granted >= total) return 0;
  const uint32_t outstanding = granted > written ? granted - written : 0;
  if (outstanding >= target) return 0;
  const uint32_t want = target - outstanding, room = total - granted;
  return want < room ? want : room;
}
}  // namespace LocalOtaWire
}  // namespace BrainRingRuntime
