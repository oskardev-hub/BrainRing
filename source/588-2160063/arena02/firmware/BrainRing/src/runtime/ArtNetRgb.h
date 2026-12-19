#pragma once
#include "StripLayout.h"
#include "ArtNetModel.h"

// One logical pixel per external RGB fixture. The configured count is independent of the local LED strip.
struct ArtNetRgb {
  static constexpr unsigned FIRST = 17, FIXTURES = 165, CHANNELS = FIXTURES * 3;
  uint8_t data[CHANNELS] = {};
  uint32_t key = UINT32_MAX, started = 0;
  int scene = -1;

  static bool overlaps(const ArtNetConfig &config, uint16_t channel) {
    return channel >= FIRST && channel < FIRST + config.fixtures * 3;
  }

  // Existing settings can predate the RGB overlay. Load them unchanged and
  // allow one mapping at a time to be repaired without introducing a new clash.
  static bool allowsChange(const ArtNetConfig &current, const ArtNetConfig &next) {
    for (unsigned i=0;i<ArtNetConfig::EVENTS;++i)
      if (overlaps(next,next.channel[i]) &&
          (next.channel[i]!=current.channel[i] || !overlaps(current,current.channel[i]))) return false;
    return true;
  }

  static bool compatible(const ArtNetConfig &config) {
    for (unsigned i = 0; i < ArtNetConfig::EVENTS; ++i)
      if (overlaps(config,config.channel[i]))
        return false;
    return true;
  }

  void render(MiniState frame, const LampState &lamp, const uint32_t *colors,
              uint32_t now, uint32_t wonAt, uint16_t answerSeconds, unsigned fixtures = 12) {
    if(fixtures < 1 || fixtures > FIXTURES) return;
    memset(data, 0, sizeof(data));
    if (key != frame.animationKey || scene != frame.scene) {
      key = frame.animationKey;
      scene = frame.scene;
      started = now;
    }
    frame.count = fixtures;
    const uint32_t age = frame.scene == 2
        ? answerLiquidClock(uint32_t(now - wonAt), uint32_t(answerSeconds) * 1000)
        : uint32_t(now - started);
    for (unsigned i = 0; i < fixtures; ++i) {
      const RGB color = stripPixel(frame, lamp, colors, i, age,
                                  uint32_t(now - lamp.changedAt));
      data[3*i] = color.r;
      data[3*i+1] = color.g;
      data[3*i+2] = color.b;
    }
  }

  // Overlay only the transmitted frame: event queue clears never erase the RGB state.
  bool write(uint8_t *dmx, const ArtNetConfig &config) const {
    if (!compatible(config)) return false;
    memcpy(dmx + FIRST - 1, data, config.fixtures * 3);
    return true;
  }
};
