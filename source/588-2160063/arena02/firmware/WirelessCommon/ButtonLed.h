#pragma once
#include "HostLight.h"
#include "Capacity.h"
namespace BrainRadio {
struct TeamPulse {
 bool active=false;uint32_t at=0;
 bool start(uint32_t now,bool permitted){
  if(!permitted||(active&&uint32_t(now-at)<1000))return false;
  active=true;at=now;return true;
 }
};
inline uint32_t buttonLed(uint32_t now,bool linked,uint8_t id,uint32_t color,bool quiz,uint8_t flags,bool pairing,bool action=false,uint32_t actionAt=0,const HostLight &host=HostLight()){

 if(id<HOST_ROLE){uint32_t e=now-actionAt;if(!action||e>=1000)return 0;uint32_t level=e<40?e*255/40:e<180?255:(1000-e)*(1000-e)*255/(820*820);return lightScale(color,level);}
 uint32_t t=now%2000;
 if(!linked)return t<100?0x140800:0;
 if(pairing||id==255)return (t<100||(t>=220&&t<320))?0x100018:0;
 if(host.gameOnly&&!quiz)return 0;
 return renderHost(now,host,action,actionAt);
}
}
