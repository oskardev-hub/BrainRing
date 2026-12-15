#include <initializer_list>
#include "../../WirelessCommon/ButtonInputRuntime.h"
#include "../../WirelessCommon/OtaProtocol.h"
#include <cassert>
#include <cstdio>
using namespace BrainRadio;
int main(){
 uint8_t mac[6]={1,2,3,4,5,6},other[6]={0,2,3,4,5,6};
 for(uint32_t base:{0u,0xffffffd0u}){
  ButtonDelivery d;
  d.pending.p=make(STATE,11,9,0,false,1);
  d.pending.start(base,base,false);
  assert(!d.pending.expired(base+159)&&d.pending.expired(base+160));
  assert(d.push({10,base,true,STATE,0,{}}));
  assert(!d.pending.active);
  d.pending.p=make(STATE,11,10,0,true,1);
  d.pending.start(base+104,d.front().at,true);
  assert(!d.pending.expired(base+119)&&d.pending.expired(base+120));
  assert(ButtonPending::tooLate(base+120,base));
  for(auto a:{make(ACK,10,10,0,true,1),make(ACK,11,9,0,true,1),
              make(ACK,11,10,0,false,1),make(STATE,11,10,0,true,1)})
   assert(!d.completeEdge(a)&&d.count()==1);
  Packet ack=make(ACK,11,10,0,true,1);
  assert(d.completeEdge(ack)&&!d.completeEdge(ack)&&!d.count());
  Slot slot;bool release=false;
  Packet hello=make(HELLO,11,0,0,false,1);assert(slot.hello(mac,hello,base));
  Packet down=make(STATE,11,2,0,true,1);
  slot.rejectPress(other,down,base,release);assert(!release&&!slot.down);
  slot.rejectPress(mac,down,base,release);assert(release);
  for(int i=0;i<8;i++)assert(slot.state(mac,down,base+i,true)==1);
  assert(slot.expire(base+500));
  assert(slot.state(mac,down,base+501,true)==1&&!slot.down);
  Packet neutral=make(STATE,11,2,0,false,1);
  assert(slot.state(mac,neutral,base+502,true)==1&&!slot.down);
  release=false;
  assert(!slot.state(mac,down,base+504)&&!slot.down);
  down.sequence=3;
  assert(slot.state(mac,down,base+505)==2);
  assert(slot.state(mac,down,base+506)==1);
  slot.rejectPress(mac,down,base+510,release);assert(!release);
  hello.boot=12;assert(slot.hello(mac,hello,base+511));
  assert(!slot.state(mac,down,base+512)&&!slot.down);
  hello.boot=11;assert(!slot.hello(mac,hello,base+513));
  BrainOta::AbortReceipt receipt;
  BrainOta::Packet p;p.type=BrainOta::ABORT;p.total=786432;p.session=88;p.digest[0]=42;
  assert(!receipt.duplicate(p,12,base));receipt.remember(p,12,base);
  assert(receipt.duplicate(p,12,base+29999)&&!receipt.duplicate(p,12,base+30000));
  assert(!receipt.duplicate(p,13,base));
  auto changed=p;changed.session++;assert(!receipt.duplicate(changed,12,base));
  changed=p;changed.total++;assert(!receipt.duplicate(changed,12,base));
  changed=p;changed.type=BrainOta::INSTALL;assert(!receipt.duplicate(changed,12,base));
  for(int i=0;i<32;++i){changed=p;changed.digest[i]^=1;assert(!receipt.duplicate(changed,12,base));}
  assert(!BrainOta::decode(nullptr,sizeof(p),p));
 }
 BrainOta::AuthRecovery budget;
 for(int i=0;i<10000;i++)assert(budget.allow()==(i<3));
 budget=BrainOta::AuthRecovery();assert(budget.allow());
 puts("PASS radio queue deadlines, duplicate ACKs, rejected wake, reboot, OTA discard and bounded auth");
}
