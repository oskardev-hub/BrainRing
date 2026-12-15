#include "../src/runtime/SettingsRecord.h"
#include <cassert>
#include <cstring>
#include <cstdio>
static uint16_t sequence=0;
static bool send(ControllerCore&c,uint8_t*p){p[1]=4;p[17]=++sequence;p[18]=sequence>>8;ControllerCore::checksum(p);return c.accept(p,20,100);}
static void mainPacket(uint8_t*p,int scene,int fx,int speed){memset(p,0,20);p[0]=0x49;p[2]=scene;p[3]=fx;p[4]=speed;p[5]=37;p[6]=7;p[7]=12;p[8]=34;p[9]=56;p[10]=78;p[11]=90;p[12]=123;p[13]=201;p[14]=33;p[15]=255;p[16]=219;}
static void extraPacket(uint8_t*p,int scene,int fx){memset(p,0,20);p[0]=0x4a;p[2]=scene;p[3]=fx;p[4]=71;p[5]=255;p[6]=0;p[7]=31;p[8]=7;}
int main(){ControllerCore c;uint8_t p[20];
 for(int scene=0;scene<11;scene++){
  int fx=scene==0?219:scene;int speed=scene==0?0:255-scene;
  uint8_t old=scene==10?c.lamp.effect:c.effects[scene];
  mainPacket(p,scene,fx,speed);c.dirty=false;assert(send(c,p));assert(!c.dirty);assert((scene==10?c.lamp.effect:c.effects[scene])==old);assert(c.profiles[scene].effect==255);
  extraPacket(p,scene,fx);assert(send(c,p)&&c.dirty);auto v=c.profiles[scene];assert(v.effect==fx&&v.speed==speed&&v.brightness==37&&v.flags==7&&v.intensity==219&&v.palette==71&&v.c1==255&&v.c2==0&&v.c3==31&&v.options==7);assert(v.r==12&&v.g==34&&v.b==56&&v.r2==78&&v.b3==255);
 }
 auto frame=c.frame(200);assert(frame.effect==219&&frame.speed==0&&frame.r==12&&frame.g==34&&frame.b==56&&frame.effectBrightness==37);
 uint8_t bytes[SettingsRecord::SIZE];SettingsRecord::encode(c,bytes);ControllerCore restored;assert(SettingsRecord::decode(bytes,sizeof(bytes),restored));
 for(int i=0;i<11;i++){uint8_t before[20],after[20];c.profiles[i].write(before);restored.profiles[i].write(after);assert(!memcmp(before,after,20));}
 // The ordinary lamp controls cannot be masked by an older saved profile.
 c.config(0x48,p);p[5]=71;assert(send(c,p));assert(c.profiles[10].brightness==71&&c.profiles[10].speed==245);
 // Upgrade the old 480-byte journal without losing names, wiring, palette or rules.
 uint8_t legacy[480];SettingsRecord::encode(c,bytes);memcpy(legacy,bytes,476);legacy[3]=1;
 const uint8_t oldFx[10]={3,4,8,5,10,0,6,12,10,11};for(int i=0;i<10;i++)legacy[24+2+i]=oldFx[i];legacy[24+12]=67;ControllerCore::checksum(legacy+24);legacy[64+4]=2;ControllerCore::checksum(legacy+64);
 uint32_t legacyCrc=SettingsRecord::crc(legacy,476);for(int i=0;i<4;i++)legacy[476+i]=legacyCrc>>(8*i);
 ControllerCore upgraded;assert(SettingsRecord::decode(legacy,480,upgraded));assert(upgraded.effects[0]==10&&upgraded.effects[2]==69&&upgraded.effects[3]==0&&upgraded.effects[8]==1&&upgraded.lamp.effect==9&&upgraded.live.speed==67&&upgraded.profiles[0].speed==170);
 // Changing extra controls alone updates the existing committed profile.
 extraPacket(p,0,219);p[4]=5;assert(send(c,p));assert(c.profiles[0].palette==5&&c.profiles[0].speed==0);
 // A disconnected half-write cannot be committed after reconnection.
 mainPacket(p,1,41,0);assert(send(c,p));c.lostLink();extraPacket(p,1,41);assert(!send(c,p));assert(c.effects[1]==1);
 mainPacket(p,11,0,1);assert(!send(c,p));mainPacket(p,0,220,1);assert(!send(c,p));mainPacket(p,0,142,1);assert(!send(c,p));mainPacket(p,0,1,1);p[5]=0;assert(!send(c,p));mainPacket(p,0,1,1);p[6]=8;assert(!send(c,p));
 mainPacket(p,0,41,255);assert(send(c,p));extraPacket(p,0,41);p[4]=72;assert(!send(c,p));extraPacket(p,0,41);p[7]=32;assert(!send(c,p));extraPacket(p,0,41);p[8]=8;assert(!send(c,p));extraPacket(p,0,41);assert(send(c,p));
 // CRC and invalid profile data fail atomically.
 SettingsRecord::encode(c,bytes);bytes[476+3]=255;uint32_t crc=SettingsRecord::crc(bytes,sizeof(bytes)-4);for(int i=0;i<4;i++)bytes[sizeof(bytes)-4+i]=crc>>(8*i);auto prior=restored.profiles[0];assert(!SettingsRecord::decode(bytes,sizeof(bytes),restored));assert(restored.profiles[0].effect==prior.effect);
 puts("PASS WLED profiles: 11 scenes, 0/255 speed, RGB, palette, controls, atomic staging, reconnect and flash roundtrip");
}
