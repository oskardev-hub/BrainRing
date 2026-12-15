#pragma once
#include <stdint.h>
#include "EffectProfile.h"
namespace Lighting {
struct Layout {uint8_t pin,order;uint16_t count;};
struct Frame {
 EffectProfile profile;
 uint8_t effect;
 uint32_t color;
 bool on,reset;
 unsigned fixtures;
};
void begin();
void configure(Layout);
void render(const Frame&);
void markers(const uint32_t *colors,unsigned count);
uint32_t fixtureColor(unsigned);
}
