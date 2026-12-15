#include "../src/runtime/ToneMelody.h"
#include <cassert>
#include <cstdio>
int main(){
 ToneMelody t;assert(t.frequency(0)==0);for(int v=0;v<=100;v++)assert(ToneMelody::duty(v)==128);
 for(uint8_t event=0;event<16;event++){
  uint32_t total=0;t.start(event,100);
  for(auto step:SOUND_CUES[event]){for(uint32_t n=0;n<step.duration;n++)assert(t.frequency(100+total+n)==step.frequency&&t.active);total+=step.duration;}
  assert(total>0&&total<=1000);assert(t.frequency(100+total)==0&&!t.active);
  for(uint8_t other=0;other<event;other++){bool different=false;for(int n=0;n<6;n++)if(SOUND_CUES[event][n].frequency!=SOUND_CUES[other][n].frequency||SOUND_CUES[event][n].duration!=SOUND_CUES[other][n].duration)different=true;assert(different);}
 }
 t.start(9,0xfffffff0);assert(t.frequency(0x10)==1000);assert(t.frequency(0x90)==0&&t.active);assert(t.frequency(0x2c0)==0&&!t.active);
 t.start(2,100);t.stop();assert(t.frequency(200)==0);t.start(16,0);assert(t.frequency(0)==1500);assert(t.frequency(69)==1500);assert(t.frequency(70)==0);t.start(17,0);assert(t.frequency(0)==0);
 puts("PASS nonblocking square-wave schedules: 16 distinct events, maximum duty, silent rests, timer rollover");
}
