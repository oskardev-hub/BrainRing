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
 using Admission=SettingsWork::Admission;
 for(int present=0;present<2;present++)for(int read=0;read<2;read++)
 for(int save=0;save<2;save++)for(int dirty=0;dirty<2;dirty++){
  SettingsWork::Ack ack(bool(present),1,2,bool(read));
  auto expected=present&&read?Admission::Ack:save&&dirty?Admission::Save:
    save||!dirty?Admission::Ack:Admission::Reject;
  assert(SettingsWork::admit(ack,save,dirty)==expected);
 }
 assert(SettingsWork::admit({true,1,2,false},false,true)==Admission::Reject);
 assert(SettingsWork::admit({true,1,2,true},false,true)==Admission::Ack);
 puts("PASS 65536 storage transaction identities, failure, stale session and backpressure retention");
}
