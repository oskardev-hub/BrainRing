#pragma once
#include "RadioProtocol.h"
namespace BrainRadio {
// A single intentional contact wake, not a history of offline game presses.
struct WakePress {
 static constexpr uint32_t TTL_MS=1000;
 bool active=false,context=false,released=false;uint32_t at=0;Packet origin={};
 void begin(uint32_t now,bool down){active=true;context=false;released=!down;at=now;}
 void cancel(){active=context=false;}
 bool pending(uint32_t now){if(active&&uint32_t(now-at)>=TTL_MS)cancel();return active;}
 void contact(bool down){if(active&&!down)released=true;}
 void observe(const Packet&p,uint32_t now){
  if(!pending(now)||p.type!=BEACON)return;
  if(!wakeBeacon(p)){cancel();return;} // legacy lamp: keep ordinary second-press behavior
  if(!context){origin=p;context=true;return;}
  if(origin.boot!=p.boot||origin.sequence!=p.sequence||origin.phase!=p.phase||origin.quiz!=p.quiz)cancel();
 }
 bool ready(uint32_t now){return pending(now)&&context;}
};
}
