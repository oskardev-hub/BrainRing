#pragma once
#include <atomic>
#include <stdint.h>
namespace BrainRadio {
// Loop owns admission and driver restart; callbacks may only complete the
// exact in-flight state they observed. SDK callbacks do not carry a TX ID:
// a delayed callback to the same MAC after restart cannot be identified,
// hence a driver teardown and quiet interval before admitting new sends.
class ButtonRadioLane {
 enum :uint32_t { Offline=0,Idle=1,Busy=2,Mask=3 };
 std::atomic<uint32_t> state{Offline},lo{0},hi{0};
 uint32_t started=0,retiredAt=0;
 bool cooling=false;
 static uint32_t next(uint32_t s,uint32_t phase){return ((s+4)&~Mask)|phase;}
 static uint32_t low(const uint8_t*m){return uint32_t(m[0])|(uint32_t(m[1])<<8)|(uint32_t(m[2])<<16)|(uint32_t(m[3])<<24);}
 static uint32_t high(const uint8_t*m){return uint32_t(m[4])|(uint32_t(m[5])<<8);}
public:
 static constexpr uint32_t QuietMs=500, TimeoutMs=300;
 std::atomic<uint32_t> good{0},failed{0},ignored{0},rxEpoch{1};
 bool online()const{return (state.load()&Mask)!=Offline;}
 bool busy()const{return (state.load()&Mask)==Busy;}
 bool canStart(uint32_t now)const{return !online()&&(!cooling||uint32_t(now-retiredAt)>=QuietMs);}
 bool open(uint32_t now){if(!canStart(now))return false;cooling=false;state.store(next(state.load(),Idle));return true;}
 void retire(uint32_t now){state.store(next(state.load(),Offline));rxEpoch.fetch_add(1);cooling=true;retiredAt=now;}
 uint32_t begin(const uint8_t*mac,uint32_t now){
  auto s=state.load();if(!mac||(s&Mask)!=Idle)return 0;
  lo.store(low(mac));hi.store(high(mac));started=now;
  uint32_t ticket=next(s,Busy);state.store(ticket);return ticket;
 }
 bool fail(uint32_t ticket){if(!ticket)return false;return state.compare_exchange_strong(ticket,next(ticket,Idle));}
 bool complete(const uint8_t*mac,bool success){
  uint32_t s=state.load();
  if((s&Mask)!=Busy||!mac||lo.load()!=low(mac)||hi.load()!=high(mac)||!state.compare_exchange_strong(s,next(s,Idle))){ignored.fetch_add(1);return false;}
  if(success)good.fetch_add(1);else failed.fetch_add(1);return true;
 }
 bool timedOut(uint32_t now)const{return busy()&&uint32_t(now-started)>TimeoutMs;}
 bool canRetune()const{return online()&&!busy();}
};
}
