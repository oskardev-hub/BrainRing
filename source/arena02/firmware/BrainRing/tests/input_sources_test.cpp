#include "../src/runtime/InputTimeline.h"
#include <cassert>
#include <cstdio>
// Input source modes: 1 wired only, 2 wireless only, 3 both. Wired GPIO pulses are bits 0..4,
// BOOT is bit 5, radio is bit 6. With both enabled either source must wake the loop.
int main(){
 const uint32_t wired=1u<<2,radio=1u<<6,boot=1u<<5;
 for(unsigned mode=1;mode<=3;++mode){
  const bool useWired=mode==1||mode==3,useRadio=mode!=1;
  assert(enabledInputPulse(wired,useWired,useRadio)==useWired);
  assert(enabledInputPulse(radio,useWired,useRadio)==useRadio);
  assert(enabledInputPulse(boot,useWired,useRadio));
 }
 assert(enabledInputPulse(wired|radio,true,true));
 puts("PASS input sources: wired-only, wireless-only and both-at-once pulse gating");
}
