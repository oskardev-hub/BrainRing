#pragma once
#include <stdint.h>
namespace BrDiag {
struct BootReport {uint8_t reason;uint32_t previousSeconds;uint8_t unplanned;};
// Lives in RTC memory that survives resets but not a loss of power, so the lamp
// can say after a restart how long it had been running. RAM only, no flash wear.
struct BootTrace {
 static constexpr uint32_t Marker=0x42544231u;
 struct Seen {uint32_t previousSeconds;uint8_t unplanned;};
 uint32_t marker,seconds,unplanned,check;
 uint32_t digest()const{return marker^(seconds*2654435761u)^(unplanned*16777619u)^0x5a5a5a5au;}
 void store(){marker=Marker;check=digest();}
 bool valid()const{return marker==Marker&&check==digest();}
 // Call once per boot, before alive().
 Seen boot(bool powerOn,bool planned){
  if(powerOn||!valid()){seconds=0;unplanned=0;}
  if(!powerOn&&!planned&&unplanned<99)++unplanned;
  const Seen seen{seconds>99999?99999:seconds,uint8_t(unplanned)};
  seconds=0;store();
  return seen;
 }
 void alive(uint32_t now){
  const uint32_t s=now/1000;
  if(s!=seconds){seconds=s;store();}
 }
};
}
