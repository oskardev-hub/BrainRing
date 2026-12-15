#pragma once
#include <stdint.h>
namespace BrainRadio {
struct ButtonOptions {
 static constexpr uint8_t maxEffect=12;
 // Legacy byte 7 values 0 and 1 both meant the fixed pull-up input.
 static constexpr uint8_t PullUp=1,PullDown=2,PullOff=3;
 static constexpr uint32_t pullRelease=2160035;
 static uint8_t pullMode(uint8_t v){return v==PullDown||v==PullOff?v:PullUp;}
 static bool contactDown(uint8_t mode,bool high){return pullMode(mode)==PullDown?high:!high;}
 static bool wakeHigh(uint8_t mode,bool held){return (pullMode(mode)==PullDown)!=held;}
 uint8_t pull()const{return pullMode(p[7]);}
 static bool spatial(uint8_t fx){return fx>=8&&fx<=maxEffect;}
 static unsigned bounce(unsigned step,unsigned count){if(count<2)return 0;unsigned period=2*(count-1);step%=period;return step<count?step:period-step;}
 static uint32_t rainbow(uint8_t hue){
  unsigned section=hue/43,fraction=(hue%43)*6,fall=255-fraction;
  const uint32_t colors[]={0xff0000|(fraction<<8),(fall<<16)|0x00ff00,0x00ff00|fraction,(fall<<8)|0x0000ff,(fraction<<16)|0x0000ff,0xff0000|fall};
  return colors[section];
 }
 static uint32_t scale(uint32_t rgb,unsigned level){return (((rgb>>16)&255)*level/255<<16)|(((rgb>>8)&255)*level/255<<8)|((rgb&255)*level/255);}

 uint8_t p[13]={1,0,2,4,35,50,10,1,10,60,255,0,0};
 uint32_t digest()const{uint32_t h=2166136261u;for(unsigned i=0;i<13;i++)h=(h^p[i])*16777619u;return h;}
 static bool valid(const uint8_t*b){return b[0]<=1&&b[1]<=maxEffect&&b[2]<=maxEffect&&b[3]<=maxEffect&&b[4]<=100&&b[5]>=1&&b[5]<=100&&b[6]>=1&&b[6]<=100&&b[7]<=3&&b[8]>=5&&b[9]>=5;}
 // Spatial effects use the same master switch and brightness as scalar ones.
 // Speed 50 -> 140 ms per step, without restarting continuous animation.
 uint32_t frame(uint32_t now,uint32_t rgb,uint8_t fx,uint32_t elapsed,uint32_t* pixels,unsigned count)const{
  if(!spatial(fx)||!pixels||!count){uint32_t c=color(now,rgb,fx,elapsed);if(pixels)for(unsigned i=0;i<count;i++)pixels[i]=c;return c;}
  unsigned stepMs=40+(100-p[5])*2,step=now/stepMs,pos=bounce(step,count);
  for(unsigned i=0;i<count;i++){
   uint32_t c=0;
   switch(fx){
    case 8:if(i==pos)c=rainbow(uint8_t(now/((stepMs+15)/16)));break; // OTA-style rainbow scanner
    case 9:if(i==pos)c=rgb;break; // team-color scanner
    case 10:if(i==step%count)c=rgb;else if(i==(step+count-1)%count)c=scale(rgb,90);break; // comet
    case 11:c=rainbow(uint8_t(now/((stepMs+15)/16)+i*256/count));break; // moving rainbow
    case 12:{unsigned length=1+step%(2*count-1);if(length>count)length=2*count-length;if(i<length)c=rgb;break;} // fill / empty
   }
   pixels[i]=p[0]?scale(c,unsigned(p[4])*255/100):0;
  }
  return pixels[0];
 }
 uint32_t color(uint32_t now,uint32_t rgb,uint8_t fx,uint32_t elapsed=0)const{
  uint32_t period=200+(100-p[5])*28,level=255;
  if(!p[0]||!fx)return 0;
  if(fx==2){uint32_t duration=p[6]*100;if(elapsed>=duration)return 0;level=(duration-elapsed)*255/duration;}
  if(fx==3){uint32_t t=now%period;level=(t<period/2?t:period-t)*510/period;}
  if(fx==4){uint32_t t=100+(100-p[5])*2;level=(now%t<t/2)?255:0;}
  if(fx==5)level=(now%period<period/2)?255:0;
  if(fx==6){uint32_t t=now*768/period%768;rgb=t<256?((255-t)<<16)|(t<<8):t<512?((511-t)<<8)|(t-256):((t-512)<<16)|(767-t);}
  if(fx==7)level=(now%period<period/8)?255:0;
  level=level*p[4]/100;return ((((rgb>>16)&255)*level/255)<<16)|((((rgb>>8)&255)*level/255)<<8)|((rgb&255)*level/255);
 }
};
}
