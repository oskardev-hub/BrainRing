#include "../src/runtime/LightingProjection.h"
#include <cassert>
#include <cstdio>
int main(){
 ControllerCore c;uint32_t now=1000;
 for(unsigned phase=0;phase<8;phase++){
  c.live.phase=phase;c.live.scene=phase;c.lamp.mode=false;c.cueActive=false;
  auto p=LightingProjection::capture(c,now);
  assert(!p.lamp&&p.on&&p.scene==p.frame.scene&&p.effect==c.effects[p.scene]);
  assert(p.generation==c.generation);
 }
 c.lamp.mode=true;c.lamp.on=false;c.lamp.effect=4;c.lamp.brightness=35;c.lamp.primary=0x123456;c.profiles[10].effect=99;
 auto p=LightingProjection::capture(c,now);assert(p.lamp&&!p.on&&p.scene==10&&p.effect==4&&p.profile.brightness==35&&p.profile.r==0x12&&p.profile.g==0x34);
 auto m=MarkerProjection::capture(c);assert(m.dark);c.colors[0]=0;assert(m.colors[0]!=0);
 c.lamp.mode=false;c.reading(false,now,true);assert(c.press(0,now+1)==0);
 p=LightingProjection::capture(c,now+1);assert(p.scene==8&&p.effect==0&&p.profile.brightness==100);
 for(unsigned phase=0;phase<8;phase++)for(unsigned lamp=0;lamp<2;lamp++){
  c.live.phase=phase;c.lamp.mode=lamp;const ControllerCore before=c;
  auto hold=LightingProjection::capture(c,now,true);
  assert(hold.on&&hold.scene==10&&hold.effect==0&&hold.color==0xa06010&&hold.profile.brightness==20);
  assert(MarkerProjection::capture(c,true).dark);
  const auto confirmed=LightingProjection::capture(c,now,true,true);assert(confirmed.on&&confirmed.color==0x008080&&confirmed.effect==0);
  assert(!memcmp(&before,&c,sizeof(c)));
 }
 assert(sizeof(LightingProjection)<sizeof(ControllerCore)/10);assert(sizeof(MarkerProjection)<sizeof(ControllerCore)/10);
 printf("PASS lighting projection: phases, lamp layout/profile, false start, immutable markers; core=%zu projection=%zu markers=%zu\n",sizeof(ControllerCore),sizeof(LightingProjection),sizeof(MarkerProjection));
}
