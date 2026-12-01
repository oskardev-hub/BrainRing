#include "../src/runtime/RoundInputGuard.h"
#include <cassert>
#include <cstdio>
using namespace BrainRadio;
using namespace BrainRingRuntime;
int main(){unsigned cases=0;for(unsigned role=0;role<=HOST_ROLE;role++)for(unsigned phase=0;phase<=7;phase++)for(unsigned variation=0;variation<8;variation++){
 Packet b=make(BEACON,8,19,0,false,6,true);b.color=WAKE_BEACON_MAGIC;b.phase=phase;Packet p=make(STATE,24,1,role,true,6);markWakeState(p,b);
 bool actual=acceptWakeInput(p,role,8+(variation&1),19+((variation>>1)&1),phase,!(variation&4));bool expected=variation==0&&(role==HOST_ROLE||phase!=0);assert(actual==expected);++cases;
 }
 for(unsigned origin=0;origin<=7;origin++)for(unsigned current=0;current<=7;current++)for(unsigned variant=0;variant<8;variant++){
 Packet b=make(BEACON,8,19,0,false,6,true);b.color=WAKE_BEACON_MAGIC;b.phase=origin;markRoundBeacon(b,19);Packet p=make(STATE,24,1,0,true,6);markRoundState(p,b);
 bool actual=acceptRoundInput(p,8+(variant&1),19+((variant>>1)&1),current,!(variant&4));assert(actual==(variant==0&&((origin==0)==(current==0))));++cases;
 }
 printf("PASS %u wake and phase-boundary admission scenarios: ambiguous player wake in reading never penalized, old boot/round rejected, host behavior unchanged\n",cases);}
