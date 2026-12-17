#pragma once
#include <stdint.h>
#include <stddef.h>
#include <string.h>
// Loop-owned bounded storage. No heap allocations and no replay across sessions.
struct BleOutbox {
 struct Item {uint8_t bytes[20],size;uint32_t epoch;bool urgent;};
 Item items[32];unsigned count=0;uint32_t lastAttempt=0;bool attempted=false,failed=false;uint8_t failures=0;
 void clear(){count=0;attempted=failed=false;failures=0;}
 static bool telemetry(uint8_t op){return op==0x54||op==0x58||op==0x70||op==0x6b||op==0x72||op==0x73;}
 bool push(const uint8_t*p,size_t n,uint32_t epoch){
  if(!p||!n||n>20)return false;
  bool replaceable=telemetry(p[0])&&!(p[0]==0x6b&&n==20&&p[2]==255&&p[14]==0xa7);
  if(replaceable)for(unsigned i=0;i<count;i++)if(items[i].epoch==epoch&&items[i].bytes[0]==p[0]&&!(p[0]==0x6b&&items[i].size==20&&items[i].bytes[2]==255&&items[i].bytes[14]==0xa7)&&(p[0]==0x54||p[0]==0x58||p[0]==0x73||items[i].bytes[2]==p[2])){memcpy(items[i].bytes,p,n);items[i].size=n;return true;}
  // The roster scanner normally pairs a status with a version. Dense
  // rosters need more frequent link rows than version/name fragments.
  // Preserve FIFO order; a refused periodic frame retains its own cursor.
  // Leave room for user actions, empty slots and game snapshots.
  if(p[0]==0x70||p[0]==0x71||p[0]==0x72||p[0]==0x6b){
   unsigned team=0,versions=0,slots=0;
   for(unsigned i=0;i<count;++i){
    if(items[i].epoch!=epoch)continue;
    const uint8_t op=items[i].bytes[0];
    if(op==0x70||op==0x71)++team;
    else if(op==0x72)++versions;
    else if(op==0x6b&&items[i].size==20&&items[i].bytes[2]!=255&&items[i].bytes[6]!=255)++slots;
   }
   // Four queued occupied slots imply independent scans: the paired
   // scanner can only have two complete pairs and one pending version.
   const bool dense=slots>=4;
   if(p[0]==0x70&&team>=(dense?2u:4u))return false;
   if(p[0]==0x71&&dense&&team>=2)return false;
   if(p[0]==0x72&&versions>=(dense?1u:2u))return false;
   if(p[0]==0x6b&&n==20&&p[2]!=255&&p[6]!=255&&slots>=5)return false;
  }
  // Android retries a command when its ACK is delayed. Retain one identical
  // ACK/rejection per session so retries cannot consume every reserved slot.
  if(p[0]==0x41||p[0]==0x45)for(unsigned i=0;i<count;i++)
   if(items[i].epoch==epoch&&items[i].size==n&&!memcmp(items[i].bytes,p,n))return true;
  bool urgent=p[0]==0x41||p[0]==0x45||p[0]==0x50||(p[0]==0x6b&&n==20&&p[2]==255&&p[14]==0xa7);
  if(count>=(urgent?32u:24u))return false;
  Item &v=items[count++];memcpy(v.bytes,p,n);v.size=n;v.epoch=epoch;v.urgent=urgent;return true;
 }
 template<class Send> bool pump(uint32_t now,uint32_t epoch,Send send,uint32_t intervalMs=30){
  for(unsigned i=0;i<count;)if(items[i].epoch!=epoch)erase(i);else ++i;
  // At most one notification per negotiated connection event. Repeated
  // ENOMEM/busy failures back off to 1.2 s without dropping the queued frame.
  if(intervalMs<30)intervalMs=30;
  uint32_t wait=failed?(150u << (failures>4?3:failures-1)):intervalMs;
  if(wait<intervalMs)wait=intervalMs;
  if(!count||(attempted&&uint32_t(now-lastAttempt)<wait))return false;
  unsigned at=0;for(unsigned i=0;i<count;i++)if(items[i].urgent){at=i;break;}
  attempted=true;lastAttempt=now;failed=!send(items[at]);
  if(failed){if(failures<4)++failures;}else{failures=0;erase(at);}
  return !failed;
 }
 void erase(unsigned i){for(unsigned j=i+1;j<count;j++)items[j-1]=items[j];--count;}
};
