#pragma once
#include "RadioProtocol.h"
namespace BrainRadio {
// Use only unused normal telemetry fields. Battery millivolts, config digest,
// pairing tokens, wake intent, contact sequence and packet size stay intact.
inline void markButtonVersion(Packet &p,uint32_t release){
 if((p.type!=HELLO&&p.type!=STATE)||wakeState(p))return;
 p.phase=0xb1;p.token=(p.token&65535u)|((release&65535u)<<16);
 p.brightness=uint8_t(release>>16);p.pressBrightness=uint8_t(release>>24);
 seal(p);
}
inline uint32_t buttonVersion(const Packet &p){
 if((p.type!=HELLO&&p.type!=STATE)||wakeState(p)||p.phase!=0xb1||!(p.flags&64))return 0;
 return (p.token>>16)|(uint32_t(p.brightness)<<16)|(uint32_t(p.pressBrightness)<<24);
}
}
