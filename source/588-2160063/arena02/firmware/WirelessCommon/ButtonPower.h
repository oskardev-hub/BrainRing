#pragma once
#include <stdint.h>

namespace BrainRadio {
struct ButtonPower {
  static constexpr uint32_t HELD_STORAGE_MS = 30000;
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
    const uint32_t timeout = bound || low ? 10000u : 30000u;
    return uint32_t(now - since) >= timeout;
  }
};
}
