
#include "../src/runtime/BleOutbox.h"
#include <cassert>
#include <cstdio>
int main(){
 BleOutbox ackBox;uint8_t ack[4]={0x41,4,1,0};
 for(unsigned i=0;i<5000;i++)assert(ackBox.push(ack,4,1));assert(ackBox.count==1);
 ack[2]=2;assert(ackBox.push(ack,4,1));assert(ackBox.count==2);
 uint8_t event[8]={0x50,4,1};assert(ackBox.push(event,8,1));event[2]=2;assert(ackBox.push(event,8,1));assert(ackBox.count==4);
 BleOutbox q;uint8_t frame[20]={0x54};assert(q.push(frame,20,1));
 unsigned attempts=0,delivered=0;bool ready=false;
 auto send=[&](const BleOutbox::Item&){++attempts;if(ready)++delivered;return ready;};
 for(uint32_t now=0;now<=10000;++now){frame[4]=now;q.push(frame,20,1);q.pump(now,1,send);assert(q.count==1);}
 assert(attempts<=12);assert(delivered==0); // bounded under persistent ENOMEM
 ready=true;for(uint32_t now=10001;now<=11200;++now)q.pump(now,1,send);
 assert(delivered==1&&q.count==0);
 assert(q.push(frame,20,1));assert(q.pump(12000,1,send,100));
 assert(q.push(frame,20,1));assert(!q.pump(12099,1,send,100));assert(q.pump(12100,1,send,100));
 // Successful retry is removed exactly once. Epoch change prevents stale replay.
 assert(q.push(frame,20,1));q.pump(13000,2,[&](auto&){assert(false);return true;});assert(!q.count);
 puts("PASS BLE persistent ENOMEM/backoff, coalescing, negotiated interval, exactly-once dequeue, epoch");
}
