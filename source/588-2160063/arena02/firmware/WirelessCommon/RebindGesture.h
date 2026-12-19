#pragma once
#include <stdint.h>
namespace BrainRadio {
// A saved TEAM/HOST button never follows another lamp on its own. When its
// lamp is gone for good (broken or replaced) the person moves it explicitly:
// start "add button" on the new lamp, then hold this button for 5 seconds.
//
// Both conditions are required, so a key squeezed in a storage box cannot
// erase a binding, and a button whose lamp is on cannot be taken over:
//  * another lamp is pairing nearby right now (its pairing beacon was heard);
//  * the saved lamp has been silent for a while.
struct RebindGesture {
 static constexpr uint32_t HoldMs=5000, ForeignFreshMs=3000, OwnSilentMs=3000;
 bool down=false,fired=false,counting=false,foreign=false,own=false;
 uint32_t pressed=0,countAt=0,foreignAt=0,ownAt=0;
 void ownLampSeen(uint32_t now){own=true;ownAt=now;counting=false;}
 void foreignPairingSeen(uint32_t now){
  if(foreign&&uint32_t(now-foreignAt)>=ForeignFreshMs)counting=false;
  foreign=true;foreignAt=now;
 }
 void clearForeign(){foreign=counting=false;}
 bool eligible(uint32_t now)const{
  return foreign&&uint32_t(now-foreignAt)<ForeignFreshMs&&(!own||uint32_t(now-ownAt)>=OwnSilentMs);
 }
 // Lit pixels (0..count) while an eligible hold is in progress.
 unsigned progress(uint32_t now,unsigned count)const{
  if(!counting||fired||!eligible(now))return 0;
  const uint32_t held=now-countAt;
  if(held<500)return 0;
  const unsigned n=unsigned(uint64_t(held)*count/HoldMs)+1;
  return n>count?count:n;
 }
 // level: debounced contact. Returns true exactly once per qualifying hold.
 bool poll(uint32_t now,bool level,bool bound,bool connected){
  if(level!=down){down=level;pressed=now;fired=counting=false;}
  if(!bound||connected||!down||fired||!eligible(now)){counting=false;return false;}
  if(!counting){
   // A sleeping button may need to scan before it discovers the new lamp.
   // Allow that acquisition, but a contact already held for a whole gesture
   // is not fresh intent. It must be released instead of erasing its binding.
   if(uint32_t(now-pressed)>=HoldMs)return false;
   countAt=now;counting=true;
  }
  if(uint32_t(now-countAt)<HoldMs)return false;
  fired=true;counting=false;return true;
 }
};
}
