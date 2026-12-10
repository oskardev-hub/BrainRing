#pragma once
#include <stdint.h>
// Router-connection diagnosis reported to the app in byte 18 of the Wi-Fi
// status frame: high nibble = current join step, low nibble = last failure.
namespace WifiReason {
enum Failure : uint8_t {
  None = 0, Password = 1, NotFound = 2, NoAddress = 3, SignalLost = 4, Other = 5, Auth = 6
};
static constexpr uint32_t JoinTimeoutMs = 12000;
enum Step : uint8_t { Idle = 0, Associating = 1, Addressing = 2 };
// ESP-IDF wifi_err_reason_t values (esp_wifi_types.h).
inline Failure classify(uint16_t reason) {
  switch (reason) {
  case 0: return None;
  case 2:    // AUTH_EXPIRE
  case 15:   // 4WAY_HANDSHAKE_TIMEOUT
  case 23:   // 802_1X_AUTH_FAILED
  case 202:  // AUTH_FAIL
  case 204:  // HANDSHAKE_TIMEOUT
    // The driver reports which exchange failed. It cannot determine whether
    // the password, access-point policy or an interrupted exchange caused it.
    return Auth;
  case 201:  // NO_AP_FOUND
    return NotFound;
  case 3:    // AUTH_LEAVE
  case 4:    // ASSOC_EXPIRE
  case 8:    // ASSOC_LEAVE
  case 200:  // BEACON_TIMEOUT
  case 205:  // CONNECTION_FAIL
    return SignalLost;
  default: return Other;
  }
}
// A join that timed out while associated (link up, no DHCP lease) is an
// addressing problem even when the driver reported no reason.
inline Failure joinTimeout(uint16_t reason, bool associated) {
  if (associated) return NoAddress;
  const Failure f = classify(reason);
  return f == None ? Other : f;
}
inline uint8_t encode(Step step, Failure failure) { return uint8_t((uint8_t(step) << 4) | (uint8_t(failure) & 15)); }
}
