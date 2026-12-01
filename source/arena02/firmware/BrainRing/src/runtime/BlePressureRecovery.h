#pragma once
#include <stdint.h>
struct BlePressureRecovery {
 enum Action {None,Disconnect,ResetHost};
 uint32_t since=0,lastAction=0;bool tracking=false,acted=false,disconnected=false;
 Action poll(uint32_t now,int freeBlocks,bool peer,bool maintenance){
  if(maintenance||freeBlocks>=3){tracking=false;disconnected=false;return None;}
  if(!tracking){since=now;tracking=true;return None;}
  if(uint32_t(now-since)<8000)return None;
  if(peer&&!disconnected&&(!acted||uint32_t(now-lastAction)>=15000)){
   disconnected=true;acted=true;lastAction=now;return Disconnect;
  }
  // Host reset is rate limited and only after normal GAP teardown.
  if(!peer&&uint32_t(now-since)>=15000&&(!acted||uint32_t(now-lastAction)>=15000)){
   acted=true;lastAction=now;tracking=false;disconnected=false;return ResetHost;
  }
  return None;
 }
};
