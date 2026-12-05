#include "RuntimeContext.h"
#include "ManagedLeaseNvs.h"
#include "ManagedWire.h"
#include <esp_system.h>

namespace BrainRingRuntime {
namespace {
// Only setup and the future serialized command executor may own this object.
// The published boot view is immutable in R1.3; no BLE callback can write it.
ManagedLeaseNvs storage;
ManagedLease::Authority<ManagedLeaseNvs> authority(storage);
std::atomic<uint8_t> publishedState{uint8_t(ManagedLease::State::StorageFault)};
uint64_t controllerBoot=0;
}
void initializeShowAuthority(){
  // Wi-Fi STA has already been initialized. Generate once, not on BLE reconnect.
  // Random identity is a fencing nonce, not a credential or absolute uniqueness proof.
  uint64_t candidate=0;
  esp_fill_random(&candidate,sizeof(candidate));
  if(!candidate)esp_fill_random(&candidate,sizeof(candidate));
  if(!authority.boot(candidate)){quizLog("SHOW AUTHORITY boot refused while storage busy");return;}
  controllerBoot=candidate;
  publishedState.store(uint8_t(authority.state()),std::memory_order_release);
  quizLog("SHOW AUTHORITY state=%u epoch=%lu",unsigned(authority.state()),(unsigned long)authority.identity().epoch);
}
uint64_t showControllerBoot(){return controllerBoot;}
uint8_t showAuthorityState(){return publishedState.load(std::memory_order_acquire);}
bool encodeShowAuthorityStatus(uint8_t* data,size_t n){
  if(!data||n!=ManagedWire::LeaseStatusSize)return false;
  ManagedWire::LeaseStatus view;view.boot=controllerBoot;
  view.state=authority.state();
  if(view.state!=ManagedLease::State::StorageFault)view.id=authority.identity();
  uint8_t raw[ManagedWire::LeaseStatusSize];
  if(!view.encode(raw))return false;
  memcpy(data,raw,sizeof(raw));return true;
}
bool showAuthorityBlocksLegacy(){return showAuthorityState()!=uint8_t(ManagedLease::State::Autonomous);}
}
