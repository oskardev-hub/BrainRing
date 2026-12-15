#pragma once
#include <stdint.h>
// All mutations are protected by the runtime lock. No notification sent by
// the controller renews the lease; only a request from the actual peer does.
struct BleSessionLease {
 uint32_t last=0;
 void touch(uint32_t now){last=now;}
 bool expired(uint32_t now,bool subscribed,bool maintenance)const{
   return uint32_t(now-last)>=(maintenance?90000u:subscribed?30000u:30000u);
 }
};
