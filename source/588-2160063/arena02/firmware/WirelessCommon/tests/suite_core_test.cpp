#include "ControllerCore.h"
#include "SettingsRecord.h"
#include "ButtonRoster.h"
#include "ButtonBinding.h"
#include <cassert>
#include <cstdio>
int main(){
 ControllerCore c;c.lamp.mode=false;assert(c.resizeTeams(32)&&c.teamCount==32&&c.activeMask==0xffffffffu);assert(c.eligible(31));
 c.falseStartBlock=true;c.press(31,10);assert(!c.eligible(31)&&(c.falseStartBlockedMask&0x80000000u));c.reading(false);assert(c.eligible(31));
 c.button(false,100);assert(c.press(31,110)==1);assert(c.press(20,120)==0&&c.queueCount==1);c.button(true,130);assert(c.live.team==21&&!c.eligible(31));c.button(false,140);assert(c.scores[20]==1);
 c.scores[31]=999;c.finishGame();assert(c.leadingTeams()==0x80000000u&&c.live.team==32);
 uint8_t status[22];status[20]=0xab;status[21]=0xcd;c.queueCount=32;for(int i=0;i<32;i++)c.queue[i]=i;c.snapshot(status);assert(status[20]==0xab&&status[21]==0xcd);
 c.newGame();assert(c.frame(200).r||c.frame(200).g||c.frame(200).b);c.button(false,300);assert(c.frame(300).g);c.press(4,310);c.button(false,320);assert(c.frame(321).scene==3&&c.frame(321).g==255);
 ControllerCore effects;effects.lamp.mode=false;uint16_t seq=1;
 for(unsigned scene=0;scene<11;scene++){uint8_t p[20]={0x49,4,uint8_t(scene),1,201,67,1,12,34,56,0,0,0,255,255,255,199};p[17]=seq++;ControllerCore::checksum(p);assert(effects.accept(p,20,100));uint8_t extra[20]={0x4a,4,uint8_t(scene),1,2,99,88,17,3};extra[17]=seq++;ControllerCore::checksum(extra);assert(effects.accept(extra,20,100));}
 uint8_t record[SettingsRecord::SIZE];SettingsRecord::encode(effects,record);ControllerCore restored;assert(SettingsRecord::decode(record,sizeof(record),restored));for(unsigned i=0;i<11;i++)assert(restored.profiles[i].effect==1&&restored.profiles[i].speed==201&&restored.profiles[i].palette==2&&restored.profiles[i].r==12&&restored.profiles[i].c1==99);
 BrainRadio::ButtonRoster roster;for(unsigned i=0;i<128;i++){uint8_t mac[6]={2,0,0,0,uint8_t(i>>8),uint8_t(i+1)};assert(roster.bind(i,mac,i%33));}assert(roster.freeSlot()==-1);uint8_t extraMac[6]={2,1,2,3,4,5};assert(!roster.bind(128,extraMac,0));
 puts("PASS:32 teams/top bit/queue/verdict/results,128 unique buttons,guarded20B snapshot,all11 WLED profiles survive encode/decode,nonblack default scenes");
}
