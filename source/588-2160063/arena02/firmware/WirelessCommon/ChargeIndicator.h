#pragma once
#include <stdint.h>
#include "BatteryLevel.h"

namespace BrainRadio {

enum class ChargeState : uint8_t { Off, Charging, Full, Ambiguous };

inline ChargeState decodeChargeStatus(bool chargingLow, bool standbyLow) {
  if (chargingLow && standbyLow) return ChargeState::Ambiguous;
  if (chargingLow) return ChargeState::Charging;
  return standbyLow ? ChargeState::Full : ChargeState::Off;
}

inline bool hasChargeSignal(ChargeState state) {
  return state == ChargeState::Charging || state == ChargeState::Full;
}

class ChargeIndicator {
public:
  static constexpr uint32_t stableMs = 250;
  static constexpr uint32_t stepMs = 180;
  static constexpr uint32_t sharePeriodMs = 6000, shareMs = 1080;
  static constexpr uint32_t fullPeriodMs = 2400;
  static constexpr uint32_t unknownChargeColor = 0x201000;
  static constexpr uint32_t fullMinGreen = 12;
  static constexpr uint32_t fullMaxGreen = 51;

  bool poll(uint32_t now, ChargeState reading) {
    if (reading != candidate) {
      candidate = reading;
      candidateAt = now;
    }
    if (state == candidate || settling(now)) return false;
    state = candidate;
    stateAt = now;
    return true;
  }

  bool settling(uint32_t now) const {
    return state != candidate && uint32_t(now - candidateAt) < stableMs;
  }

  bool visible() const {
    return hasChargeSignal(state);
  }

  // A button may charge and play at once. A moment of the game (press, false
  // start, answer) is never hidden; between them the charge looks in briefly.
  bool covers(uint32_t now, bool game, bool moment) const {
    return visible() && (!game || (!moment && uint32_t(now - stateAt) % sharePeriodMs < shareMs));
  }

  bool render(uint32_t now, uint32_t* pixels, unsigned count, int percent) const {
    if (!visible() || !count) return false;
    const uint32_t elapsed = now - stateAt;
    if (state == ChargeState::Full) {
      const uint32_t phase = elapsed % fullPeriodMs;
      const uint32_t half = fullPeriodMs / 2;
      const uint32_t distance = phase <= half ? phase : fullPeriodMs - phase;
      const uint32_t ramp = distance * 255 / half;
      const uint32_t eased = ramp * ramp * (765 - 2 * ramp);
      const uint32_t green = fullMinGreen + (fullMaxGreen - fullMinGreen) * eased / (255UL * 255 * 255);
      for (unsigned i = 0; i < count; ++i) pixels[i] = green << 8;
      return true;
    }

    const unsigned period = count > 1 ? 2 * (count - 1) : 1;
    const unsigned step = (elapsed / stepMs) % period;
    const unsigned index = step < count ? step : period - step;
    // Use the exact same filtered battery estimate and RGB ramp as the
    // normal battery indicator. Unknown telemetry is not a full battery.
    const uint32_t color = percent < 0 ? unknownChargeColor : batteryColor(percent);
    for (unsigned i = 0; i < count; ++i) {
      pixels[i] = i == index ? color : 0;
    }
    return true;
  }

private:
  ChargeState state = ChargeState::Off;
  ChargeState candidate = ChargeState::Off;
  uint32_t candidateAt = 0;
  uint32_t stateAt = 0;
};

} // namespace BrainRadio
