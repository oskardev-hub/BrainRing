#pragma once
#include <stdint.h>
namespace BrainRadio {
// Display-only smoothing for the operator console and phone. Game admission
// never uses these values: a press is judged by the live radio session.
//
// A button is shown "on air" as soon as it was heard within 1 s, and shown
// "lost" only after 3 s of silence, so one or two missed heartbeats do not
// make the status blink. A real loss still appears within 3 s.
struct LinkPresence {
 static constexpr uint32_t OnlineMs=1000, OfflineMs=3000;
 bool online=false;
 bool update(bool reachable,uint32_t silentMs){
  if(!reachable)online=false;
  else if(silentMs<OnlineMs)online=true;
  else if(silentMs>=OfflineMs)online=false;
  return online;
 }
};
// The shown voltage moves only by at least 25 mV (a few percent of charge),
// so ADC noise does not make the battery figure jump back and forth.
struct BatteryDisplay {
 static constexpr uint16_t StepMv=25;
 uint16_t shown=0;
 uint16_t update(uint16_t mv){
  if(!mv){shown=0;return 0;}
  if(!shown||mv>=shown+StepMv||mv+StepMv<=shown)shown=mv;
  return shown;
 }
};
}
