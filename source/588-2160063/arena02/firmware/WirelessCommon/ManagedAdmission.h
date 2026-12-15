#pragma once
#include <stdint.h>
#include <string.h>
namespace BrainOta {
// Admission is per physical node, not per TEAM role (several buttons may share it).
// Only newly bound/uncommissioned nodes may be updated automatically.
struct ManagedAdmission {
  enum State:uint8_t {UNKNOWN=0,EXISTING=1,NEW_NODE=2,UPDATING=3,VERIFYING=4,READY=5,FAILED=6};
  State state=UNKNOWN;
  uint32_t release=0;
  uint8_t hash[32]={};
  bool gameplay()const{return state==EXISTING||state==READY;}
  bool automatic()const{return state==NEW_NODE;}
  bool begin(bool signedRelease,bool imageReady,bool freshPower,bool bound){
    if(!automatic()||!signedRelease||!imageReady||!freshPower||!bound)return false;
    state=UPDATING;return true;
  }
  bool transferred(){if(state!=UPDATING)return false;state=VERIFYING;return true;}
  bool confirmed(uint32_t expected,const uint8_t*digest,bool bootHealthy){
    if(state!=VERIFYING||!bootHealthy||!expected||!digest)return false;
    release=expected;memcpy(hash,digest,32);state=READY;return true;
  }
  void fail(){if(state==UPDATING||state==VERIFYING)state=FAILED;}
  void retry(){if(state==FAILED)state=NEW_NODE;}
};
}
