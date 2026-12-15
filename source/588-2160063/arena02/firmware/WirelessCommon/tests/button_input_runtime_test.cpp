#include "ButtonInputRuntime.h"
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
   if(held){assert(c.sample(false,start+gap));assert(!c.commit(start+gap+1));assert(c.commit(start+gap+2));}
   const auto t=start+gap+10;
   assert(c.sample(true,t));assert(!c.commit(t+1));c.handshake(true,t+1);
   assert(c.commit(t+2)&&c.downForRadio());assert(!c.commit(t+3));
   assert(c.sample(false,t+4));assert(c.commit(t+6)&&!c.downForRadio());
   ++cases;
  }
  // A contact held while OTA exits cannot produce a new press after HELLO.
  ButtonContact c;c.reset(true,start);c.handshake(true,start+1);
  assert(c.stable()&&!c.downForRadio());assert(!c.commit(start+10));
  assert(c.sample(false,start+11)&&c.commit(start+13));
  assert(c.sample(true,start+14)&&c.commit(start+16)&&c.downForRadio());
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
 printf("PASS %u contact/delivery scenarios: debounce, wrap, held OTA return, FIFO, full queue, stale/duplicate ACK, heartbeat priority and timeout\n",cases);
}
