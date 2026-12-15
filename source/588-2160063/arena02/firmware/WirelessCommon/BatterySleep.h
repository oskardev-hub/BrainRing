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
}
