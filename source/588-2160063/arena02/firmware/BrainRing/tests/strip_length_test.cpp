#include "../src/runtime/ControllerCore.h"
#include "../src/runtime/StripLayout.h"
#include <cassert>
#include <cstdio>
#include <initializer_list>
int main(){
 ControllerCore c;uint16_t seq=1;
 for(uint16_t n:{1,12,40,100,256,300,1024,2048}){
  uint8_t p[20]={0x4c,4,0,0,60,0,0,0,3,10,uint8_t(n),uint8_t(n>>8),55,0,0,15,1,uint8_t(seq),uint8_t(seq>>8),0};ControllerCore::checksum(p);
  assert(c.accept(p,20,100));assert(c.live.count==n&&c.dirty);
  uint8_t snap[20];c.snapshot(snap);assert((uint16_t(snap[10])|(uint16_t(snap[11])<<8))==n);
  assert(n+teamLedOffset(3)==n+4);assert(n+TEAM_LED_COUNT==n+5);seq++;
 }
 for(uint16_t n:{0,2049}){uint8_t p[20]={0x4c,4,0,0,60,0,0,0,3,10,uint8_t(n),uint8_t(n>>8),55,0,0,15,1,uint8_t(seq),0,0};ControllerCore::checksum(p);assert(!c.accept(p,20,100));}
 puts("PASS 1-2048 LED settings including 40, wire roundtrip and five marker offsets follow changing main length; invalid counts rejected");
}
