#pragma once
#include <stdint.h>
struct EffectProfile {
 static constexpr unsigned SIZE=20;
 uint8_t effect=255,speed=140,brightness=100,flags=0,r=0,g=0,b=0,r2=0,g2=0,b2=0,r3=255,g3=255,b3=255,intensity=128,palette=0,c1=128,c2=128,c3=16,options=0;
 bool valid()const{return (effect==255||effect<220)&&brightness>=1&&brightness<=100&&flags<=7&&palette<72&&c3<=31&&options<=7;}
 void write(uint8_t*p)const{p[0]=effect;p[1]=speed;p[2]=brightness;p[3]=flags;p[4]=r;p[5]=g;p[6]=b;p[7]=r2;p[8]=g2;p[9]=b2;p[10]=r3;p[11]=g3;p[12]=b3;p[13]=intensity;p[14]=palette;p[15]=c1;p[16]=c2;p[17]=c3;p[18]=options;p[19]=0;}
 bool read(const uint8_t*p){EffectProfile v;v.effect=p[0];v.speed=p[1];v.brightness=p[2];v.flags=p[3];v.r=p[4];v.g=p[5];v.b=p[6];v.r2=p[7];v.g2=p[8];v.b2=p[9];v.r3=p[10];v.g3=p[11];v.b3=p[12];v.intensity=p[13];v.palette=p[14];v.c1=p[15];v.c2=p[16];v.c3=p[17];v.options=p[18];if(!v.valid()||p[19])return false;*this=v;return true;}
};
