#include "RuntimeContext.h"
#include "ManagedLeaseNvs.h"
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
  esp_fill_random(&controllerBoot,sizeof(controllerBoot));
  if(!controllerBoot)esp_fill_random(&controllerBoot,sizeof(controllerBoot));
  authority.boot(controllerBoot);
  publishedState.store(uint8_t(authority.state()),std::memory_order_release);
  quizLog("SHOW AUTHORITY state=%u epoch=%lu",unsigned(authority.state()),(unsigned long)authority.identity().epoch);
}
uint64_t showControllerBoot(){return controllerBoot;}
uint8_t showAuthorityState(){return publishedState.load(std::memory_order_acquire);}
bool showAuthorityBlocksLegacy(){return showAuthorityState()!=uint8_t(ManagedLease::State::Autonomous);}
}
