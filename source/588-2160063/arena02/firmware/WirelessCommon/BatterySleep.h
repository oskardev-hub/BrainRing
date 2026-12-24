#pragma once
#include <stdint.h>
namespace BrainRadio {
// Software battery guard; does not replace a battery protection board.
struct BatterySleep {
 static constexpr uint16_t ENTER_MV=3000, EXIT_MV=3100, MAX_VALID_MV=4500;
 static constexpr uint64_t PROBE_US=3600ULL*1000000ULL;
 static bool locked(bool wasLocked,uint16_t mv){
  if(mv>MAX_VALID_MV)return true; // out-of-range ADC: fail closed
  return wasLocked?mv<EXIT_MV:mv<=ENTER_MV;
 }
};
// One bad ADC burst during a radio transmission must not switch a button off
// for an hour in the middle of a game: a running button enters protection only
// when readings agree for 200 ms. Leaving it is immediate, as before.
class BatteryGuard {
 uint32_t since_=0,last_=0;uint8_t seen_=0;
public:
 static constexpr uint32_t ConfirmMs=200,SpacingMs=50;
 bool update(bool locked,uint16_t mv,uint32_t now){
  const bool wanted=BatterySleep::locked(locked,mv);
  if(wanted==locked||!wanted){seen_=0;return wanted;}
  if(!seen_){seen_=1;since_=last_=now;return false;}
  if(uint32_t(now-last_)>=SpacingMs){last_=now;if(seen_<255)++seen_;}
  return seen_>=3&&uint32_t(now-since_)>=ConfirmMs;
 }
 // Before the radio and LEDs start, three quick readings decide by the middle one.
 static uint16_t median(uint16_t a,uint16_t b,uint16_t c){
  const uint16_t low=a<b?a:b,high=a<b?b:a;return c<low?low:c>high?high:c;
 }
};
}
