#include "../RadioProtocol.h"
#include <cassert>
#include <cstdio>
#include <climits>
using namespace BrainRadio;
int main() {
  uint8_t a[6]={1,2,3,4,5,6}, b[6]={6,5,4,3,2,1};
  Packet p=make(STATE,17,1,2,true,6), out;
  assert(decode(reinterpret_cast<uint8_t *>(&p),sizeof(p),out));
  assert(!decode(reinterpret_cast<uint8_t *>(&p),sizeof(p)-1,out));
  for (size_t n=0;n<sizeof(p);++n) {
    Packet bad=p; reinterpret_cast<uint8_t *>(&bad)[n]^=1;
    assert(!decode(reinterpret_cast<uint8_t *>(&bad),sizeof(bad),out));
  }
  Slot s;
  assert(!s.state(a,p,0));
  assert(s.hello(a,make(HELLO,17,0,2,false,6),0));
  assert(!s.hello(b,make(HELLO,18,0,2,false,6),0));
  assert(s.state(a,p,10)==2 && s.down);
  assert(s.state(a,p,20)==1 && s.down);
  assert(!s.state(a,make(STATE,17,1,2,false,6),21)&&s.down&&s.seen==20);
  assert(!s.hello(a,make(HELLO,0,0,2,false,6),22)&&s.boot==17); // retry cannot buzz twice
  assert(s.hello(a,make(HELLO,17,0,2,false,6),25) && s.down);
  assert(s.state(a,make(STATE,17,0,2,false,6),30)==0 && s.down);
  assert(s.state(a,make(STATE,17,2,2,false,6),40)==2 && !s.down);
  assert(!s.state(b,make(STATE,17,3,2,true,6),50));
  assert(!s.state(a,make(STATE,18,3,2,true,6),50));
  assert(s.state(a,make(STATE,17,3,2,true,6),50)==2);
  assert(!s.expire(500)); assert(s.expire(501) && !s.down);
  assert(!s.expire(502));
  // Retried old held state after expiry must not create a fresh press.
  assert(s.state(a,make(STATE,17,3,2,true,6),510)==1 && !s.down);
  assert(!s.state(a,make(STATE,17,3,2,false,6),511)&&!s.down&&s.seen==510);
  assert(s.hello(a,make(HELLO,18,0,2,false,6),520));
  assert(s.state(a,make(STATE,18,1,2,true,6),530)==2);
  assert(newer(0,UINT32_MAX) && !newer(UINT32_MAX,0));
  s.seen=UINT32_MAX-100; s.down=true;
  assert(!s.expire(200)); assert(s.expire(400));
  { // Press-age contract: lamp-gated, 1..255 ms, 0 = not reported.
    Packet b=make(BEACON,9,1,0,false,6,true);b.color=WAKE_BEACON_MAGIC;markRoundBeacon(b,7);
    assert(!beaconPressAge(b));b.id=BEACON_PRESS_AGE;seal(b);Packet d;assert(decode((const uint8_t*)&b,sizeof b,d)&&beaconPressAge(d));
    assert(pressAgeByte(0)==1&&pressAgeByte(17)==17&&pressAgeByte(300)==255);
    Packet s2=make(STATE,5,3,0,true,6,true);markRoundState(s2,b);assert(pressAge(s2)==0);
    s2.brightness=pressAgeByte(12);seal(s2);assert(pressAge(s2)==12&&roundStateMatches(s2,9,7,true));
    Packet plain=make(STATE,5,4,0,true,6,true);plain.brightness=40;assert(pressAge(plain)==0);
  }
  puts("PASS radio press age: beacon flag, 1..255 clamp, only round-state DOWN, round match unaffected");
  puts("PASS radio: CRC, bounds, binding, reboot, retries, ordering, release lease, wraparound");
}
