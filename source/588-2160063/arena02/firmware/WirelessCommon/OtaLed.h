#pragma once
#include <stdint.h>
namespace BrainRadio {
// Pure, elapsed-time based OTA animation for the 4- and 5-pixel boards.
// At least one pixel lit throughout; same 20% per-channel brightness cap.
inline void otaLedFrame(uint32_t elapsed,uint32_t* pixels,unsigned count){
 if(!count)return;
 unsigned span=count>1?2*(count-1):1,step=(elapsed/140)%span;
 unsigned position=step<count?step:span-step;
 uint8_t hue=uint8_t(elapsed/9);
 unsigned section=hue/43,fraction=(hue%43)*6;
 uint32_t rise=fraction*51/255,fall=51-rise;
 const uint32_t colors[]={0x330000|(rise<<8),(fall<<16)|0x003300,0x003300|rise,(fall<<8)|0x000033,(rise<<16)|0x000033,0x330000|fall};
 for(unsigned i=0;i<count;i++)pixels[i]=i==position?colors[section]:0;
}
}
