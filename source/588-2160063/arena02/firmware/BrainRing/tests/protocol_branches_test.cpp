// AI: exhaustive single-field wire mutations across every reachable controller phase.
#include "../src/runtime/ControllerCore.h"
#include <cassert>
#include <cstring>
#include <cstdio>
int main() {
  int checks=0;
  const uint8_t phases[]={0,2,3,4,6,7}, kinds[]={0x43,0x46,0x47,0x48,0x4c};
  for(uint8_t phase:phases) for(uint8_t kind:kinds) for(int field=2;field<17;field++) for(int value=0;value<256;value++) {
    ControllerCore c;c.live.phase=phase;c.live.team=(phase==3||phase==6)?1:0;
    uint8_t p[20],before[4][20],after[20];
    const uint8_t configs[]={0x43,0x46,0x47,0x48};
    for(int i=0;i<4;i++)c.config(configs[i],before[i]);
    c.config(kind,p);
    if(kind==0x4c){p[2]=phase;p[3]=c.live.team;p[4]=100;p[8]=1;p[9]=10;p[10]=40;p[12]=55;p[15]=15;}
    p[field]=value;p[17]=1;ControllerCore::checksum(p);
    bool ok=c.accept(p,20,100);
    if(!ok) for(int i=0;i<4;i++){c.config(configs[i],after);assert(!memcmp(before[i],after,20));}
    assert(c.activeMask>=1&&c.activeMask<=15&&c.waitSeconds<=120&&c.answerSeconds<=300);
    assert(c.live.brightness==100&&c.indicatorBrightness==100&&c.points>=1&&c.points<=20);
    assert(c.live.count>=1&&c.live.count<=2048&&c.queueCount<=4);
    assert(c.sequenceValid==ok);checks++;
  }
  ControllerCore c;uint8_t p[20]={};assert(!c.accept(nullptr,20,0));assert(!c.accept(p,19,0));
  printf("PASS %d protocol field mutations: every byte value across all six reachable phases; rejected settings remain atomic\n",checks);
}
