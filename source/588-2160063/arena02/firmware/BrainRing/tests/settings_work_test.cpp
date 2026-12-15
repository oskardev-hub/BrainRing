#include "../src/runtime/SettingsWork.h"
#include <cassert>
#include <cstdio>
int main(){
 SettingsWork w;
 for(unsigned i=0;i<65536;i++){
  auto seq=uint16_t(i);uint32_t epoch=i+1;
  assert(w.begin({true,seq,epoch}));assert(w.busy());assert(!w.begin({true,seq,epoch+1}));
  assert(w.phase.load()==SettingsWork::Writing);
  w.complete(i&1);assert(w.ack.matches(true,seq,epoch));
  assert(!w.ack.matches(true,seq,epoch+1));assert(!w.ack.matches(false,seq,epoch));
  assert(w.phase.load()==(i&1?SettingsWork::Succeeded:SettingsWork::Failed));
  assert(!w.begin({true,seq,epoch+1}));w.retire();assert(!w.busy());
 }
 assert(w.begin({false,0,0}));w.complete(true);assert(!w.ack.matches(true,0,0));w.retire();
 puts("PASS 65536 storage transaction identities, failure, stale session and backpressure retention");
}
