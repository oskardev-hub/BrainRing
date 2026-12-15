#pragma once
#include "SettingsJournal.h"
#include "../../../WirelessCommon/ButtonOptions.h"
#include "../../../WirelessCommon/ButtonRoster.h"

// Slot appearance and physical-MAC pull are intentionally separate legacy
// records. This journal commits their common target before either is changed.
// A pending record is authoritative until both replicas and the clear marker
// have been verified. Replaying it never changes a radio binding.
struct WirelessOptionsTransaction {
  static constexpr size_t PayloadSize = 25;
  using Journal = SettingsJournal<PayloadSize>;
  bool pending = false, malformed = false;
  uint8_t slot = 0, mac[6] = {};
  BrainRadio::ButtonOptions target;

  bool busy() const { return pending || malformed; }
  bool ownsSlot(unsigned value) const { return pending && slot == value; }
  bool ownsMac(const uint8_t *value) const { return pending && !memcmp(mac, value, 6); }

  bool decode(const uint8_t *data) {
    pending = false; malformed = false;
    if (memcmp(data, "BOP1", 4) || data[4] > 1) { malformed = true; return false; }
    if (!data[4]) {
      for (size_t i = 5; i < PayloadSize; ++i)
        if (data[i]) { malformed = true; return false; }
      return true;
    }
    if (data[5] >= BrainRadio::BUTTON_CAPACITY || !BrainRadio::ButtonRoster::validMac(data + 6) ||
        !BrainRadio::ButtonOptions::valid(data + 12) || data[19] < 1) {
      malformed = true; return false;
    }
    slot = data[5]; memcpy(mac, data + 6, 6); memcpy(target.p, data + 12, 13);
    pending = true; return true;
  }

  template<class Backend> bool load(Backend &backend) {
    pending = false; malformed = false;
    uint8_t data[PayloadSize];
    return !Journal::load(backend, data) || decode(data);
  }

  template<class Backend> bool commit(Backend &backend, uint8_t nextSlot,
                                      const uint8_t *nextMac, const uint8_t *options) {
    if (busy() || nextSlot >= BrainRadio::BUTTON_CAPACITY ||
        !BrainRadio::ButtonRoster::validMac(nextMac) || !BrainRadio::ButtonOptions::valid(options))
      return false;
    uint8_t data[PayloadSize] = {'B','O','P','1',1,nextSlot};
    memcpy(data + 6, nextMac, 6); memcpy(data + 12, options, 13);
    data[19] = BrainRadio::ButtonOptions::pullMode(data[19]);
    if (!Journal::save(backend, data)) {
      // A backend can report a failed write after storing all bytes. Verify the
      // committed target again before returning a rejection or changing RAM.
      uint8_t actual[PayloadSize];
      if (!Journal::load(backend, actual) || memcmp(actual, data, PayloadSize)) return false;
    }
    return decode(data);
  }

  template<class Backend, class BaseWriter, class PullWriter>
  bool flush(Backend &backend, BaseWriter writeBase, PullWriter writePull) {
    if (malformed) return false;
    if (!pending) return true;
    uint8_t legacy[13]; memcpy(legacy, target.p, 13); legacy[7] = 1;
    if (!writeBase(slot, legacy) || !writePull(mac, target.pull())) return false;
    const uint8_t clear[PayloadSize] = {'B','O','P','1'};
    if (!Journal::save(backend, clear)) return false;
    pending = false;
    return true;
  }
};
