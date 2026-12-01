#include "../src/runtime/ControllerCore.h"
#include "../src/runtime/StripLayout.h"
#include <cassert>
#include <cstdio>
int main(){
 ControllerCore c;c.lamp.mode=false;assert(c.live.brightness==100&&c.indicatorBrightness==100);
 assert(c.press(2,0)==0);auto s=c.frame(0);assert(s.scene==8);assert(c.press(1,5)==0&&c.cueTeam==2);
 for(unsigned t=0;t<720;t++){auto p=effectPixel(c.frame(t),0,t);bool on=t%240<120;assert(p.r==(on?255:0)&&p.g==0&&p.b==0);}
 for(unsigned t=720;t<1500;t++){auto p=effectPixel(c.frame(t),0,t);assert(p.r==255&&p.g==33&&p.b==201);}
 assert(c.frame(1500).scene==0&&c.live.team==0&&c.live.phase==0);
 assert(c.press(1,1500)==0&&c.cueTeam==1);assert(c.button(false,1510)==3&&c.frame(1510).scene==1);
 assert(c.press(0,1511)==1&&c.live.team==1);
 for(int v=20;v<=100;v++){MiniState p;p.scene=2;p.r=255;p.g=92;p.b=34;p.brightness=v;auto rgb=effectPixel(p,0,0);assert(rgb.r>=132&&rgb.r<=255&&rgb.g==92*rgb.r/255&&rgb.b==34*rgb.r/255);auto marker=teamIndicatorPixel(0xff5c22,0,0,v,45,0);assert(marker.r==255&&marker.g==92&&marker.b==34);}
 c.reading(false);c.cueActive=true;c.cueAt=0xfffffff0;c.cueScene=8;assert(c.frame(0x10).scene==8);assert(c.frame(0x600).scene==0);
 puts("PASS audit: max brightness, first false starter, legacy flashes/scene color, interruptible cue, zero/rollover timers");
}
