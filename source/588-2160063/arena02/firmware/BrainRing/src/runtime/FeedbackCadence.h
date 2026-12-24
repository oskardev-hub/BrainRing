#pragma once
#include <stdint.h>
#include "../../../WirelessCommon/Capacity.h"

struct FeedbackCadence {
  static constexpr unsigned capacity = BrainRadio::BUTTON_CAPACITY;
  static constexpr uint32_t perButtonMs = 200;
  static constexpr uint32_t perBatchMs = 5;
  static constexpr unsigned batchLimit = 4;

  // The game changed: every button is due now. Batches still pace the radio.
  void expedite() { for (bool &d : due) d = true; }

  template<class Send> void poll(uint32_t now, Send sendIfLive) {
    if (uint32_t(now - batchAt) < perBatchMs) return;
    batchAt = now;
    unsigned sent = 0;
    for (unsigned scanned = 0; scanned < capacity && sent < batchLimit; ++scanned) {
      const unsigned i = cursor;
      cursor = (cursor + 1) % capacity;
      if (!due[i] && uint32_t(now - sentAt[i]) < perButtonMs) continue;
      due[i] = false; // a silent button must not hold its place in the burst
      if (sendIfLive(i)) {
        sentAt[i] = now;
        ++sent;
      }
    }
  }

private:
  uint32_t batchAt = 0;
  uint32_t sentAt[capacity] = {};
  bool due[capacity] = {};
  unsigned cursor = 0;
};
