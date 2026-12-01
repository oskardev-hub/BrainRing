#include "../src/runtime/SessionMode.h"
#include <cassert>
#include <cstdio>
int main(){
 ControllerCore c;c.lamp.mode=true;
 SessionMode::connect(c,100);assert(!c.lamp.mode&&c.remoteEnabled&&c.live.phase==0);
 c.button(false,150);c.press(2,200);assert(c.live.phase==3&&c.live.team==3);
 uint32_t generation=c.generation,wonAt=c.wonAt;uint16_t question=c.question;
 c.lostLink();SessionMode::connect(c,1000);
 assert(c.live.phase==3&&c.live.team==3&&c.wonAt==wonAt&&c.question==question&&c.generation==generation&&c.remoteEnabled);
 c.button(false,1100);assert(c.setLampMode(true,1200));assert(c.lamp.mode);
 puts("PASS automatic BLE quiz entry, remote host default, reconnect preserves active answer, native lamp return");
}
