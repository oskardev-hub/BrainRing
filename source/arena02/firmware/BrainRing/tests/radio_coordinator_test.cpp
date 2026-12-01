#include "../src/runtime/RadioCoordinator.h"
#include <cassert>
#include <cstdio>
using namespace BrainRingRuntime;
int main(){
 RadioCoordinator r;
 for(unsigned i=0;i<10000;i++){
  auto router=r.acquire(RadioCoordinator::Router);assert(router);
  assert(!r.acquire(RadioCoordinator::PhoneOta)&&!r.acquire(RadioCoordinator::ButtonOta)&&r.normalTraffic());
  assert(r.finish(router));
  auto phone=r.acquire(RadioCoordinator::PhoneOta);assert(phone&&phone!=router);
  assert(r.ota()&&!r.normalTraffic()&&!r.driverRecoveryAllowed());
  assert(!r.finish(router)&&!r.acquire(RadioCoordinator::Router));
  r.rememberChannel(i%13+1);assert(r.finish(phone,true)&&r.mode()==RadioCoordinator::Restore);
  assert(!r.acquire(RadioCoordinator::PhoneOta)&&!r.acquire(RadioCoordinator::ButtonOta));
  auto restore=r.acquire(RadioCoordinator::Router);assert(restore&&r.previousChannel()==i%13+1);
  assert(!r.finish(phone)&&r.finish(restore,true));
  restore=r.acquire(RadioCoordinator::Router);assert(restore&&r.finish(restore));
  auto button=r.acquire(RadioCoordinator::ButtonOta);assert(button&&!r.normalTraffic());
  assert(!r.finish(phone)&&r.finish(button)&&r.driverRecoveryAllowed());
 }
 puts("PASS 10000 radio lease cycles: router/phone/button exclusion, stale completion, restoration retry and channel preservation");
}
