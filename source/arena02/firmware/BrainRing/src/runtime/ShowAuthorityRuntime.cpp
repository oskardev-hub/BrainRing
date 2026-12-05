#include "RuntimeContext.h"
#include "SettingsWork.h"
#include "ManagedLeaseNvs.h"
#include "ManagedWire.h"
#include "ShowRecoveryGesture.h"
#include <esp_system.h>

namespace BrainRingRuntime {
namespace {
ManagedLeaseNvs storage;
ManagedLease::Authority<ManagedLeaseNvs> authority(storage);
std::atomic<uint8_t> publishedState{uint8_t(ManagedLease::State::StorageFault)};
std::atomic<bool> recoveryConfirmed{false};
uint64_t controllerBoot=0;
ShowRecoveryGesture recovery;
uint32_t pendingTicket=0; // loop-owned; worker receives its own exact ticket
void publish(){
  publishedState.store(uint8_t(authority.state()),std::memory_order_release);
}
}
void initializeShowAuthority(){
  uint64_t candidate=0;
  esp_fill_random(&candidate,sizeof(candidate));
  if(!candidate)esp_fill_random(&candidate,sizeof(candidate));
  if(!authority.boot(candidate)){quizLog("SHOW AUTHORITY boot refused while storage busy");return;}
  controllerBoot=candidate;
  recovery.reset();recoveryConfirmed=false;
  publish();
  quizLog("SHOW AUTHORITY state=%u epoch=%lu",unsigned(authority.state()),(unsigned long)authority.identity().epoch);
}
uint64_t showControllerBoot(){return controllerBoot;}
uint8_t showAuthorityState(){return publishedState.load(std::memory_order_acquire);}
bool showLeaseWorkBusy(){return authority.busy();}
bool showRecoveryConfirmed(){return recoveryConfirmed.load(std::memory_order_acquire);}
bool encodeShowAuthorityStatus(uint8_t* data,size_t n){
  // Setup before BLE or caller holds runtime mutex. Worker never mutates view.
  if(!data||n!=ManagedWire::LeaseStatusSize)return false;
  ManagedWire::LeaseStatus view;view.boot=controllerBoot;
  view.state=authority.state();
  if(view.state!=ManagedLease::State::StorageFault)view.id=authority.identity();
  uint8_t raw[ManagedWire::LeaseStatusSize];
  if(!view.encode(raw))return false;
  memcpy(data,raw,sizeof(raw));return true;
}
bool showAuthorityBlocksLegacy(){return showAuthorityState()!=uint8_t(ManagedLease::State::Autonomous);}
void runShowLeaseWork(uint32_t ticket){authority.runCommit(ticket);}
void serviceShowRecovery(uint32_t now,bool bootDown){
  xSemaphoreTake(lock,portMAX_DELAY);
  if(pendingTicket){
    const auto result=authority.finish(pendingTicket);
    if(result!=ManagedLease::Result::Pending){
      pendingTicket=0;
      if(result==ManagedLease::Result::Applied){
        // Separate game, never transfer a managed show's score to autonomous.
        resetAutonomousAfterShow(now);
      }
      publish();
      quizLog("SHOW LOCAL EXIT result=%u",unsigned(result));
    }
    recoveryConfirmed=false;
    xSemaphoreGive(lock);return;
  }
  const bool allowed=authority.state()==ManagedLease::State::LinkHold&&
    !connected&&!desktopActive()&&!suiteActive()&&showLeaseWorkerAvailable();
  const bool confirm=recovery.sample(now,allowed,bootDown);
  recoveryConfirmed.store(recovery.confirmed(),std::memory_order_release);
  if(!confirm){xSemaphoreGive(lock);return;}
  const auto result=authority.beginLocalExit();
  if(result==ManagedLease::Result::Pending){
    pendingTicket=authority.ticket();
    publish(); // block new BLE attachment before releasing the mutex
    if(!scheduleShowLeaseWork(pendingTicket)){
      if(authority.cancelUnscheduled(pendingTicket)){pendingTicket=0;publish();}
    }
  }
  xSemaphoreGive(lock);
}
}
