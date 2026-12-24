#pragma once
#include <stdint.h>
namespace BrainRadio {
// A button that crashed or browned out in a game comes back by itself instead of
// sleeping until somebody presses it. Kept in RTC memory that is random after a
// power loss, hence the check word. Three restarts in a row without a stable
// minute end in normal sleep, so a real fault cannot drain the cell.
struct CrashRejoin {
 static constexpr uint32_t Magic=0x43525331u,StableMs=60000;
 static constexpr uint32_t Limit=3;
 uint32_t magic,count,check;
 bool sane()const{return magic==Magic&&check==(count^0x5a5aa5a5u)&&count<=Limit;}
 void store(uint32_t n){magic=Magic;count=n;check=n^0x5a5aa5a5u;}
 bool admit(bool abnormal){
  if(!abnormal){store(0);return false;}
  const uint32_t n=sane()?count:0;
  if(n>=Limit)return false;
  store(n+1);return true;
 }
 void stable(uint32_t uptime){if(uptime>=StableMs&&(!sane()||count))store(0);}
};
}
