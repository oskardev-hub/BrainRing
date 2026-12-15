#pragma once
#include <stdint.h>
// Three red pulses in the first 720 ms, then offender's team color.
namespace FalseStartCue {
inline uint32_t color(uint32_t ageMs,uint32_t teamColor){
  if(ageMs<720)return ageMs%240<120?0xff1218u:0u;
  return teamColor&0x00ffffffu;
}
}
