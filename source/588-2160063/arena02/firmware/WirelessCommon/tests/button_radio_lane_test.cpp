#include "ButtonRadioLane.h"
#include "ButtonChargeRuntime.h"
#include <cassert>
#include <cstdio>
#include <initializer_list>
using namespace BrainRadio;
int main(){
 const uint8_t a[6]={2,1,2,3,4,5},b[6]={2,1,2,3,4,6};
 unsigned cases=0;
 for(unsigned i=0;i<10000;i++){
  const uint32_t t=0xffffff00u+i;
  ButtonRadioLane lane;
  assert(!lane.begin(a,t)&&lane.open(t)&&lane.canRetune());
  const auto first=lane.begin(a,t);assert(first&&lane.busy()&&!lane.canRetune());
  assert(!lane.begin(b,t)&&!lane.complete(b,true)&&lane.busy());
  assert(!lane.timedOut(t+300)&&lane.timedOut(t+301));
  uint32_t epoch=lane.rxEpoch.load();lane.retire(t+301);
  assert(lane.rxEpoch.load()==epoch+1&&!lane.online()&&!lane.complete(a,true));
  assert(!lane.open(t+800)&&!lane.begin(a,t+800)&&lane.open(t+801));
  const auto second=lane.begin(b,t+802);assert(second!=first);
  assert(!lane.fail(first)&&!lane.complete(a,true)&&lane.busy());
  assert(lane.complete(b,true)&&!lane.busy()&&lane.canRetune()&&lane.good==1);
  assert(!lane.complete(b,true));
  auto third=lane.begin(a,t+803);assert(lane.fail(third)&&!lane.busy());
  assert(!lane.fail(third));
  assert(lane.begin(a,t+804));assert(lane.complete(a,false)&&lane.failed==1);
  ++cases;
 }
 for(uint32_t t:{0u,0xffffff00u})for(bool initialHeld:{false,true}){
  bool blocked=false;ButtonChargeRuntime charge;
  assert(charge.enter(true,ChargeState::Charging,initialHeld,blocked));
  assert(!charge.activate(true,true,false));
  assert(!charge.activate(false,true,false)); // recovery while held is not a press
  assert(!charge.activate(false,false,false));assert(charge.activate(false,true,false));
  assert(!charge.activate(false,true,false));
  assert(!charge.cutoff(t,true,true,blocked));
  assert(!charge.cutoff(t+ButtonChargeRuntime::WindowMs-1,true,true,blocked));
  assert(charge.cutoff(t+ButtonChargeRuntime::WindowMs,true,true,blocked)&&blocked);
  assert(!charge.enter(true,ChargeState::Charging,false,blocked));
  assert(!charge.enter(true,ChargeState::Off,false,blocked)&&!blocked);
  assert(charge.enter(true,ChargeState::Full,false,blocked));
  assert(!charge.enter(true,ChargeState::Ambiguous,false,blocked));
  assert(charge.enter(false,ChargeState::Full,true,blocked));
  assert(!charge.activate(false,true,false)&&charge.activate(false,true,true));
  ++cases;
 }
 printf("PASS %u radio/charge cases: exclusive TX, wrong peer, old ticket, restart quarantine, timeout, wrap, charge-only recovery and held contact\n",cases);
}
