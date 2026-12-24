#include "ButtonInputRuntime.h"
#include "BatterySleep.h"
#include "CrashRejoin.h"
#include "WakePress.h"
#include <cassert>
#include <cstdio>
#include <initializer_list>
using namespace BrainRadio;
static void beginEdge(ButtonDelivery& d,uint32_t boot,uint32_t now){
 auto e=d.front();
 d.pending.p=make(e.type,boot,e.sequence,1,e.down,6);
 d.pending.edge=d.pending.active=true;d.pending.first=now;d.pending.last=now;
}
static Packet ack(const ButtonDelivery& d){
 const auto& p=d.pending.p;return make(ACK,p.boot,p.sequence,p.id,p.down,p.channel,true);
}
int main(){
 unsigned cases=0;
 for(uint32_t start:{100u,0xfffffffeu}){
  for(unsigned held=0;held<2;held++)for(unsigned gap=0;gap<32;gap++){
   ButtonContact c;c.reset(held,start);
   assert(!c.downForRadio());
   if(held){assert(c.sample(false,start+gap));assert(!c.commit(start+gap+19));assert(c.commit(start+gap+20));}
   const auto t=start+gap+30;
   assert(c.sample(true,t));assert(!c.commit(t+1));c.handshake(true,t+1);
   assert(c.commit(t+2)&&c.downForRadio());assert(!c.commit(t+3));
   // The contact opens for a moment under the finger: still one hold.
   assert(c.sample(false,t+4));assert(!c.commit(t+22));assert(c.sample(true,t+22));
   assert(!c.commit(t+60)&&c.downForRadio());
   assert(c.sample(false,t+70));assert(!c.commit(t+89));assert(c.commit(t+90)&&!c.downForRadio());
   ++cases;
  }
  // A contact held while OTA exits cannot produce a new press after HELLO.
  ButtonContact c;c.reset(true,start);c.handshake(true,start+1);
  assert(c.stable()&&!c.downForRadio());assert(!c.commit(start+10));
  assert(c.sample(false,start+11)&&c.commit(start+31));
  assert(c.sample(true,start+32)&&c.commit(start+34)&&c.downForRadio());
 }
 for(unsigned n=0;n<10000;n++){
  ButtonDelivery d;uint32_t boot=n+1,t=0xfffffff0u+n;
  d.pending.active=true;d.pending.edge=false;
  for(unsigned i=0;i<8;i++)assert(d.push({uint32_t(i+1),t+i,bool(!(i%2)),STATE,0,{}}));
  assert(!d.pending.active&&d.count()==8);
  assert(!d.push({9,t+9,true,STATE,0,{}}));assert(d.count()==8);
  for(unsigned i=0;i<8;i++){
   beginEdge(d,boot,t);auto a=ack(d);auto stale=a;stale.boot++;
   assert(!d.completeEdge(stale));stale=a;stale.sequence++;assert(!d.completeEdge(stale));stale=a;stale.down=!stale.down;assert(!d.completeEdge(stale));
   assert(!d.pending.expired(t+119)&&d.pending.expired(t+120));
   assert(d.completeEdge(a)&&!d.completeEdge(a));assert(d.count()==7-i);
  }
  assert(!d.busy());
  d.push({1,t,true,STATE,0,{}});beginEdge(d,boot,t);auto old=ack(d);
  d.reset();d.push({1,t+1,true,STATE,0,{}});beginEdge(d,boot+1,t+1);
  assert(!d.completeEdge(old)&&d.count()==1);assert(d.completeEdge(ack(d)));
  ++cases;
 }
 // Maintenance retains a pending heartbeat, but not an outstanding input.
 ButtonDelivery d;d.push({7,100,true,STATE,0,{}});beginEdge(d,2,100);d.clearEdges();assert(!d.busy());
 d.pending.active=true;d.pending.edge=false;d.clearEdges();assert(d.busy()&&!d.edgeBusy());
 d.reset();assert(!d.busy());
 // Edges repeat every 4 ms, keep-alives every 20 ms; both go out at once first.
 ButtonPending retry;retry.p=make(STATE,1,1,0,true,6);retry.start(1000,990,true);
 assert(retry.due(1000));retry.last=1000;assert(!retry.due(1003)&&retry.due(1004));
 retry.start(2000,2000,false);assert(retry.due(2000));retry.last=2000;assert(!retry.due(2019)&&retry.due(2020));
 retry.p=make(HELLO,1,0,255,false,6);assert(retry.due(2004)); // reconnecting stays fast
 // A waking HOST hold with a bouncing contact is not a tap.
 WakePress wake;wake.begin(500,true);wake.contact(false,520);wake.contact(true,525);wake.contact(false,560);wake.contact(false,579);
 assert(!wake.released);wake.contact(false,580);assert(wake.released);
 wake.begin(900,false);assert(wake.released);
 // One bad battery reading does not switch a playing button off, a low cell does.
 for(uint32_t t:{1000u,0xffffffa0u}){
  BatteryGuard guard;assert(!guard.update(false,2100,t)&&!guard.update(false,3900,t+100));
  assert(!guard.update(false,4900,t+200)&&!guard.update(false,2100,t+201)&&!guard.update(false,2100,t+202)&&!guard.update(false,2100,t+300));
  assert(guard.update(false,2100,t+400));
  assert(!guard.update(true,3200,t+500)&&guard.update(true,3050,t+600));
 }
 assert(BatteryGuard::median(2000,3900,3910)==3900&&BatteryGuard::median(3900,2000,1900)==2000&&BatteryGuard::median(5,9,7)==7);
 // Crash loops end in sleep; random RTC contents and a stable minute reset the count.
 CrashRejoin crash;crash.magic=0x12345678;crash.count=99;crash.check=1;
 assert(crash.admit(true)&&crash.admit(true)&&crash.admit(true)&&!crash.admit(true)&&!crash.admit(true));
 crash.stable(59999);assert(!crash.admit(true));crash.stable(60000);assert(crash.admit(true));
 assert(!crash.admit(false)&&crash.count==0);
 printf("PASS %u contact/delivery scenarios: debounce, wrap, held OTA return, FIFO, full queue, stale/duplicate ACK, heartbeat priority and timeout\n",cases);
}
