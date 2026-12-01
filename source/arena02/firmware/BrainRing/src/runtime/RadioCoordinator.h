#pragma once
#include <atomic>
#include <stdint.h>
namespace BrainRingRuntime {
// Exclusive ownership of Wi-Fi interface mutations, not ordinary BLE or
// ESP-NOW traffic. Tickets cross the loop/worker boundary; stale completion
// cannot release a newer operation.
class RadioCoordinator {
public:
 enum Mode:uint32_t {Normal=0,Router=1,PhoneOta=2,ButtonOta=3,Restore=4};
 using Ticket=uint32_t;
private:
 static constexpr uint32_t Mask=7;
 std::atomic<uint32_t> state{0};
 std::atomic<uint8_t> returnChannel{6};
 static uint32_t next(uint32_t s,Mode m){return ((s+8)&~Mask)|uint32_t(m);}
public:
 Mode mode()const{return Mode(state.load()&Mask);}
 Ticket acquire(Mode m){
  uint32_t s=state.load();
  if(m!=Router&&m!=PhoneOta&&m!=ButtonOta)return 0;
  if((s&Mask)!=Normal&&!(m==Router&&(s&Mask)==Restore))return 0;
  const uint32_t t=next(s,m);
  return state.compare_exchange_strong(s,t)?t:0;
 }
 bool finish(Ticket t,bool restore=false){
  if(!t||(t&Mask)==Normal||(t&Mask)==Restore)return false;
  return state.compare_exchange_strong(t,next(t,restore?Restore:Normal));
 }
 void rememberChannel(uint8_t channel){if(channel>=1&&channel<=13)returnChannel.store(channel);}
 uint8_t previousChannel()const{return returnChannel.load();}
 bool ota()const{const auto m=mode();return m==PhoneOta||m==ButtonOta;}
 bool normalTraffic()const{const auto m=mode();return m==Normal||m==Router;}
 bool driverRecoveryAllowed()const{return mode()==Normal;}
};
inline RadioCoordinator& radioCoordinator(){static RadioCoordinator instance;return instance;}
}
