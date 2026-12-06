#pragma once
#include <stdint.h>
#include <string.h>

// One durable accepted command in the existing classic PC stop-and-wait
// contract. A client must keep its session, sequence and exact request for retry.
struct DurableClassicReceipt {
  static constexpr unsigned Size = 24;
  uint32_t session = 0, sequence = 0;
  uint8_t body[16] = {};
  bool valid() const { return session && sequence; }
  bool matches(const DurableClassicReceipt &other) const {
    return session == other.session && sequence == other.sequence &&
           !memcmp(body, other.body, sizeof(body));
  }
  void record(uint32_t sid, uint32_t seq, const uint8_t *request) {
    session = sid; sequence = seq;
    memcpy(body, request + 20, sizeof(body));
  }
  static uint32_t get(const uint8_t *p) {
    return uint32_t(p[0]) | uint32_t(p[1]) << 8 |
           uint32_t(p[2]) << 16 | uint32_t(p[3]) << 24;
  }
  static void put(uint8_t *p, uint32_t n) {
    for (unsigned i = 0; i < 4; ++i) p[i] = uint8_t(n >> (8 * i));
  }
  void encode(uint8_t *p) const {
    put(p, session); put(p + 4, sequence);
    memcpy(p + 8, body, sizeof(body));
  }
  bool decode(const uint8_t *p) {
    DurableClassicReceipt value;
    value.session = get(p); value.sequence = get(p + 4);
    memcpy(value.body, p + 8, sizeof(value.body));
    if (value.valid()) {
      // Stored body includes operation, version and original boot identity.
      if (value.body[8] > 6 || value.body[11] != 1 || !get(value.body + 12))
        return false;
    } else {
      if (value.session || value.sequence) return false;
      for (auto b : value.body) if (b) return false;
    }
    *this = value;
    return true;
  }
};
namespace BrainRingRuntime { extern DurableClassicReceipt durableClassicReceipt; }
