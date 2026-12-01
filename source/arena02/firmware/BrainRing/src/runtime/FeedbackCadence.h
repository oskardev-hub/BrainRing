#pragma once
#include <stdint.h>
#include "../../../WirelessCommon/Capacity.h"

struct FeedbackCadence {
  static constexpr unsigned capacity = BrainRadio::BUTTON_CAPACITY;
  static constexpr uint32_t perButtonMs = 200;
  static constexpr uint32_t perBatchMs = 5;
  static constexpr unsigned batchLimit = 4;

  template<class Send> void poll(uint32_t now, Send sendIfLive) {
    if (uint32_t(now - batchAt) < perBatchMs) return;
    batchAt = now;
    unsigned sent = 0;
    for (unsigned scanned = 0; scanned < capacity && sent < batchLimit; ++scanned) {
      const unsigned i = cursor;
      cursor = (cursor + 1) % capacity;
      if (uint32_t(now - sentAt[i]) >= perButtonMs && sendIfLive(i)) {
        sentAt[i] = now;
        ++sent;
      }
    }
  }

private:
  uint32_t batchAt = 0;
  uint32_t sentAt[capacity] = {};
  unsigned cursor = 0;
};
