#include "../src/runtime/ManagedRound.h"
#include "../src/runtime/HardwareFactWire.h"
#include <cassert>
#include <cstdio>
using namespace ManagedRound;
int main(){
 ManagedLease::Identity id;id.master=0xfedcba9876543210ULL;id.epoch=0x80000000u;
 const uint64_t boot=0xf123456789abcdefULL;
 Core<> c(boot,id,3);
 Policy p;p.expected=c.context();p.round=p.attempt=p.revision=1;p.eligible=3;p.mode=Mode::ArmedReading;p.falseStart=FalseStart::BlockRound;p.waitDs=300;p.answerDs=50;
 assert(c.apply(p,100)==Result::Applied);
 c.contact(0,true,110,Source::WiredEdge);c.contact(0,false,120,Source::WiredEdge);
 p.expected=c.context();p.revision=2;p.mode=Mode::LiveBuzz;assert(c.apply(p,130)==Result::Applied);
 c.contact(1,true,140,Source::ArrivalOrder);c.tick(5140);
 assert(c.facts().head()==5);
 for(uint32_t seq=1;seq<=5;seq++){
  Fact f;assert(c.facts().read(seq,f));
  uint8_t raw[ManagedRegistry::HardwareFactSize];assert(encodeFact(boot,id,f,raw));
  for(auto b:raw)printf("%02x",unsigned(b));
  puts("");
 }
}
