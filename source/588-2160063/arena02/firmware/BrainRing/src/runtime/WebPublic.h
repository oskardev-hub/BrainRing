#pragma once
#include "PublicProjection.h"

namespace WebPublic {
constexpr unsigned FrameSize = 2 * PublicProjection::Size;
constexpr unsigned TextSize = 2 * FrameSize + 1;
// Both pages are captured under the same controller lock. No operator fields
// are added to the already filtered public wire contract.
inline void capture(uint8_t *out, const ControllerCore &core, uint32_t now,
                    uint32_t boot, bool unavailable) {
  uint8_t request[PublicProjection::Size] = {};
  request[12] = 1;
  for (unsigned page = 0; page < 2; ++page) {
    request[10] = page;
    PublicProjection::encode(out + page * PublicProjection::Size, request,
                             core, now, boot, unavailable);
  }
}
inline void hex(const uint8_t *data, char *out) {
  constexpr char digits[] = "0123456789abcdef";
  for (unsigned i = 0; i < FrameSize; ++i) {
    out[2*i] = digits[data[i] >> 4];
    out[2*i+1] = digits[data[i] & 15];
  }
  out[TextSize-1] = 0;
}
}
