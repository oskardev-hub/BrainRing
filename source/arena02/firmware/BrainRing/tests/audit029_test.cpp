#include "../src/runtime/ControllerCore.h"
#include "../src/runtime/BleOutbox.h"
#include <cassert>
#include <cstdio>
int main(){
 BleOutbox q;uint8_t status[20]={0x54},ack[4]={0x41,4,1,0};
 for(int i=0;i<5000;i++){status[3]=i;assert(q.push(status,20,1));}assert(q.count==1);
 assert(q.push(ack,4,1));int calls=0;
 assert(!q.pump(0,1,[&](auto &v){assert(v.bytes[0]==0x41);calls++;return false;}));
 assert(!q.pump(149,1,[&](auto &){calls++;return true;}));assert(calls==1&&q.count==2);
 assert(q.pump(150,1,[&](auto &v){assert(v.bytes[0]==0x41);return true;}));assert(q.count==1);
 q.pump(180,2,[&](auto &){assert(false);return true;});assert(!q.count);
 uint8_t name[20]={0x71};for(unsigned i=0;i<24;i++){name[3]=i;assert(q.push(name,20,2));}
 assert(!q.push(name,20,2));for(unsigned i=0;i<8;i++){ack[2]=i;assert(q.push(ack,4,2));}assert(q.count==32);ack[2]=8;assert(!q.push(ack,4,2));q.clear();
 assert(q.push(ack,4,3));q.pump(0xfffffff0,3,[](auto&){return false;});assert(!q.pump(0x10,3,[](auto&){return true;}));assert(q.pump(0x90,3,[](auto&){return true;}));
 ControllerCore c;c.button(false,1000);assert(c.press(0,999)==-1&&c.live.team==0);assert(c.press(1,1000)==1);
 ControllerCore names;uint8_t p[20]={0x4e,4,0,0,13};for(unsigned i=0;i<12;i++)p[5+i]='A';p[17]=1;ControllerCore::checksum(p);assert(names.accept(p,20,0));names.lostLink();p[3]=12;p[5]='B';p[17]=2;ControllerCore::checksum(p);assert(!names.accept(p,20,1));
 ControllerCore lamp;lamp.lamp.mode=true;lamp.lamp.cycle=true;lamp.lamp.interval=5;lamp.lamp.changedAt=100;auto fx=lamp.lamp.effect;lamp.tick(5099);assert(lamp.lamp.effect==fx);lamp.tick(5100);assert(lamp.lamp.effect!=fx);
 puts("PASS audit029: ENOMEM retry/backoff, priority, queue bounds/coalescing, epoch isolation, rollover, pre-open input, name session reset, lamp cycle");
}
