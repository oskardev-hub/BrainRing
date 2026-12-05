#include "../src/runtime/ManagedRoundExecutor.h"
#include <cassert>
#include <cstdio>
#include <fstream>
#include <string>
#include <vector>
using namespace ManagedRound;
static std::vector<uint8_t> bytes(const std::string& s){
 std::vector<uint8_t> b;assert(s.size()%2==0);
 for(size_t i=0;i<s.size();i+=2)b.push_back(uint8_t(std::stoul(s.substr(i,2),nullptr,16)));
 return b;
}
int main(int argc,char** argv){
 assert(argc==2);std::ifstream input(argv[1]);assert(input);
 ManagedCommands::Scope scope;scope.boot=0xf123456789abcdefULL;scope.lease.master=0xfedcba9876543210ULL;scope.lease.epoch=0x80000000u;scope.principal=9;
 Executor<> exec(scope,7);
 std::string line;unsigned step=0;uint8_t reply[RoundAckSize],cached[RoundAckSize];
 while(std::getline(input,line)){
  const auto p=bytes(line);++step;
  uint32_t now=step*100;
  if(step==2){exec.contact(0,true,150,Source::WiredEdge);exec.contact(0,false,160,Source::WiredEdge);}
  if(step==5){exec.contact(2,true,450,Source::ArrivalOrder);exec.contact(2,false,451,Source::ArrivalOrder);}
  const auto before=exec.core().facts().head();
  auto imposter=scope;imposter.principal=10;
  assert(!exec.dispatch(imposter,p.data(),p.size(),now,reply)&&exec.core().facts().head()==before);
  auto corrupt=p;corrupt.back()^=1;
  assert(!exec.dispatch(scope,corrupt.data(),corrupt.size(),now,reply)&&exec.core().facts().head()==before);
  for(size_t n=0;n<p.size();n++)assert(!exec.dispatch(scope,p.data(),n,now,reply));
  assert(exec.dispatch(scope,p.data(),p.size(),now,reply));
  if(step==3)memcpy(cached,reply,sizeof(reply));
  if(step==4)assert(!memcmp(cached,reply,sizeof(reply))&&exec.core().facts().head()==before);
  if(step==5){
   uint8_t retry[RoundAckSize];const auto head=exec.core().facts().head(),time=exec.core().remainingMs(now);
   assert(exec.dispatch(scope,p.data(),p.size(),now+1,retry)&&!memcmp(reply,retry,sizeof(reply)));
   assert(exec.core().facts().head()==head&&exec.core().remainingMs(now+1)==time-1);
  }
  if(step==6){assert(exec.core().actor()==1&&exec.core().context().phase==Phase::Idle);}
  if(step==7){assert(exec.core().actor()==2&&exec.core().context().attempt==2);}
  for(auto v:reply)printf("%02x",unsigned(v));
  puts("");
 }
 assert(step==10);
 // Final state never mutates on link loss, including unlimited mode.
 exec.linkLost(1100);assert(exec.core().context().phase==Phase::LinkHold);
 Fact f;assert(exec.core().facts().read(8,f)&&f.type==FactType::BuzzCaptured&&f.source==Source::QueuedPromotion&&f.aux==5);
 fprintf(stderr,"PASS actual executor: authorization seam, malformed/truncated packets, identical replay, conflict, action fencing and queue provenance; size=%zu bytes\n",sizeof(exec));
}
