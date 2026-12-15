#pragma once
#include <stdint.h>

namespace BrainRadio {
struct ButtonPower {
  static constexpr uint32_t HELD_STORAGE_MS = 30000;
  // Idle time of a saved button with no lamp in range. The phone offers
  // 10 s (recommended) or 5 s; anything else keeps the 10 s default.
  uint32_t boundIdleMs = 10000;
  static uint32_t idleFromOption(uint8_t seconds) { return seconds == 5 ? 5000u : 10000u; }
  bool counting = false, holding = false;
  uint32_t since = 0, heldAt = 0;

  void touch() { counting = false; }

  bool sleep(uint32_t now, bool linked, bool maintenance, bool usb,
             bool contact, bool queued, bool bound, bool low) {
    // A live assignment must be ready before a question opens.
    if (linked || maintenance || usb || queued) {
      counting = holding = false;
      return false;
    }
    if (contact) {
      counting = false;
      if (!holding) {
        holding = true;
        heldAt = now;
      }
      // A stored button with a held key sleeps and wakes on release.
      return uint32_t(now - heldAt) >= HELD_STORAGE_MS;
    }
    holding = false;
    if (!counting) {
      since = now;
      counting = true;
    }
    const uint32_t timeout = bound || low ? boundIdleMs : 30000u;
    return uint32_t(now - since) >= timeout;
  }
};
}
