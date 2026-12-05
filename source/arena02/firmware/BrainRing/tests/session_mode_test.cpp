#include "../src/runtime/SessionMode.h"
#include <cassert>
#include <cstdio>
int main(){
 ControllerCore c;c.lamp.mode=true;c.question=7;c.scores[0]=9;
 const auto initialGeneration=c.generation;const auto initialToken=c.live.roundToken;
 SessionMode::connect(c,100);
 assert(c.lamp.mode&&c.remoteEnabled&&c.question==7&&c.scores[0]==9);
 assert(c.generation==initialGeneration&&c.live.roundToken==initialToken);
 // Existing host packets must not bypass the ambient render-mode boundary.
 uint8_t host[20]={0x55,4,0};host[4]=c.live.roundToken;host[5]=c.live.phase;host[6]=c.live.team;host[17]=1;ControllerCore::checksum(host);
 assert(!c.accept(host,20,110)&&c.lamp.mode&&c.question==7);
 c.lostLink();SessionMode::connect(c,120);assert(c.lamp.mode&&c.generation==initialGeneration);
 // The explicit command or a physical edge is the only entry, not subscription.
 SessionMode::enterQuiz(c,130,true);assert(!c.lamp.mode&&c.remoteEnabled&&c.live.phase==0&&c.question==7&&c.scores[0]==9);
 c.button(false,150);c.press(2,200);assert(c.live.phase==3&&c.live.team==3);
 uint32_t generation=c.generation,wonAt=c.wonAt;uint16_t question=c.question;
 c.lostLink();SessionMode::connect(c,1000);
 assert(c.live.phase==3&&c.live.team==3&&c.wonAt==wonAt&&c.question==question&&c.generation==generation&&c.remoteEnabled);
 c.button(false,1100);assert(c.setLampMode(true,1200));
 c.lostLink();SessionMode::connect(c,1300);assert(c.lamp.mode);
 ControllerCore autonomous;autonomous.lamp.mode=true;SessionMode::enterQuiz(autonomous,100,false);
 assert(!autonomous.lamp.mode&&!autonomous.remoteEnabled&&autonomous.live.phase==0);
 puts("PASS subscription preserves ambient and live state; explicit/physical quiz entry, reconnect and ambient host rejection");
}
