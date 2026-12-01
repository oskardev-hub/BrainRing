#pragma once
#include "PairingStore.h"
namespace BrainRadio {
struct HostLight {
 uint8_t idle=2,press=2,brightness=15,pressBrightness=100,trigger=0;bool gameOnly=true;
 uint32_t color=0xffffff,pressColor=0xffffff;uint16_t period=2000,duration=1000;
 void encode(uint8_t *p,uint8_t opcode=0x67)const{
  memset(p,0,20);p[0]=opcode;p[1]=1;p[2]=idle;p[3]=press;p[4]=brightness;p[5]=pressBrightness;
  p[6]=color>>16;p[7]=color>>8;p[8]=color;p[9]=pressColor>>16;p[10]=pressColor>>8;p[11]=pressColor;
  p[12]=period;p[13]=period>>8;p[14]=duration;p[15]=duration>>8;p[16]=trigger|(gameOnly?4:0);
  for(int i=0;i<19;++i)p[19]^=p[i];
 }
 static bool decode(const uint8_t *p,HostLight &c){
  uint8_t sum=0;for(int i=0;i<20;++i)sum^=p[i];
  if(sum||(p[0]!=0x66&&p[0]!=0x67)||p[1]!=1||p[2]>7||p[3]>7||p[4]>100||p[5]>100||(p[16]&~7)||(p[16]&3)>2)return false;
  uint16_t period=p[12]|(uint16_t(p[13])<<8),duration=p[14]|(uint16_t(p[15])<<8);
  if(period<200||period>10000||duration<100||duration>10000)return false;
  c.idle=p[2];c.press=p[3];c.brightness=p[4];c.pressBrightness=p[5];c.period=period;c.duration=duration;c.trigger=p[16]&3;c.gameOnly=p[16]&4;
  c.color=(uint32_t(p[6])<<16)|(uint32_t(p[7])<<8)|p[8];c.pressColor=(uint32_t(p[9])<<16)|(uint32_t(p[10])<<8)|p[11];return true;
 }
};
template<class Store>struct HostLightStore {
 Store &s;uint32_t generation=0;int active=0;explicit HostLightStore(Store &store):s(store){}
 bool load(HostLight &c){bool found=false;for(int i=0;i<2;i++){
  const char*k=i?"hostLed1":"hostLed0";uint8_t p[28];uint32_t gen,crc;
  if(s.getBytesLength(k)!=28||s.getBytes(k,p,28)!=28)continue;
  memcpy(&gen,p+20,4);memcpy(&crc,p+24,4);HostLight candidate;
  if(crc==recordCrc(p,24)&&HostLight::decode(p,candidate)&&(!found||int32_t(gen-generation)>0)){c=candidate;generation=gen;active=i;found=true;}
 }return found;}
 bool save(const HostLight &c){uint8_t p[28];c.encode(p);uint32_t gen=generation+1;memcpy(p+20,&gen,4);uint32_t crc=recordCrc(p,24);memcpy(p+24,&crc,4);
  auto write=[&](const char*k){uint8_t check[28];return s.putBytes(k,p,28)==28&&s.getBytes(k,check,28)==28&&!memcmp(p,check,28);};
  if(!write(active?"hostLed0":"hostLed1"))return false;active=1-active;generation=gen;write(active?"hostLed0":"hostLed1");return true;
 }
};
inline uint32_t lightScale(uint32_t rgb,uint32_t level){return (((((rgb>>16)&255)*level/255)&255)<<16)|(((((rgb>>8)&255)*level/255)&255)<<8)|((rgb&255)*level/255);}
inline uint32_t wheel(uint32_t x){x%=768;if(x<256)return (uint32_t(255-x)<<16)|(x<<8);if(x<512){x-=256;return (uint32_t(255-x)<<8)|x;}x-=512;return (x<<16)|(255-x);}
inline uint32_t renderHost(uint32_t now,const HostLight &c,bool action,uint32_t actionAt){
 uint32_t elapsed=now-actionAt;bool pressed=action&&elapsed<c.duration&&c.press;
 uint8_t effect=pressed?c.press:c.idle;uint32_t rgb=pressed?c.pressColor:c.color,level=255;
 uint32_t t=(pressed?elapsed:now)%c.period;
 if(effect==0)return 0;
 if(effect==2){if(pressed){uint32_t left=c.duration-elapsed;level=uint64_t(255)*left*left/c.duration/c.duration;}
  else{uint32_t x=t*2000/c.period;x=x<1000?x:2000-x;level=255*(x*x*(3000-2*x)/1000000)/1000;}}
 else if(effect==3)rgb=wheel(t*768/c.period);
 else if(effect==4)level=t<c.period/2?255:0;
 else if(effect==5){uint32_t x=t*1000/c.period;level=(x<100||(x>=220&&x<320))?255:0;}
 else if(effect==6){uint32_t x=now/60;x^=x<<13;x^=x>>17;x^=x<<5;level=120+x%136;}
 else if(effect==7)level=t<c.period/10?255:0;
 level=level*(pressed?c.pressBrightness:c.brightness)/100;return lightScale(rgb,level);
}
}
