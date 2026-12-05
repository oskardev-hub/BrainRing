#include "../src/runtime/ManagedLease.h"
#include "../src/runtime/ManagedWire.h"
#include <cassert>
#include <cstdio>
#include <initializer_list>
using namespace ManagedLease;
struct Disk {
 uint8_t raw[Record::Size]={};
 bool present=false, unreadable=false;
 enum Failure { None, BeforeCommit, AfterCommit, BadReadback } failure=None;
 unsigned writes=0;
 Read read(uint8_t* p,size_t n){
  if(unreadable)return Read::Error;
  if(!present)return Read::Missing;
  memcpy(p,raw,n);return Read::Valid;
 }
 bool write(const uint8_t* p,size_t n){
  ++writes;if(failure==BeforeCommit)return false;
  memcpy(raw,p,n);present=true;
  if(failure==AfterCommit)return false;
  if(failure==BadReadback)unreadable=true;
  return true;
 }
};
static Request req(Action action, uint64_t boot, Identity current,uint64_t next=0){
 Request r;r.action=action;r.boot=boot;r.expected=current;r.nextMaster=next;return r;
}
template<class B> static Result apply(Authority<B>& a,const Request& r,const Admission& f){
 auto result=a.begin(r,f);
 if(result!=Result::Pending)return result;
 assert(a.state()==State::CommitPending&&a.blocksLegacy()&&!a.permitsManagedInput());
 const auto ticket=a.ticket();assert(a.finish(ticket)==Result::Pending);
 assert(a.runCommit(ticket));
 return a.finish(ticket);
}
int main(){
 Disk disk;Authority<Disk> gate(disk);gate.boot(101);
 assert(gate.state()==State::Autonomous&&!gate.blocksLegacy());
 Admission a;a.idle=true;a.localConsent=true;
 const uint64_t master=0xfedcba9876543210ULL, successor=0x8000000100000001ULL;
 Request enter=req(Action::Enter,101,gate.identity(),master);
 assert(apply(gate,enter,a)==Result::Unauthorized&&disk.writes==0);
 a.authenticated=true;a.otaBusy=true;assert(apply(gate,enter,a)==Result::Busy);a.otaBusy=false;
 a.legacyBusy=true;assert(apply(gate,enter,a)==Result::Busy);a.legacyBusy=false;
 a.idle=false;assert(apply(gate,enter,a)==Result::Busy);a.idle=true;
 assert(apply(gate,enter,a)==Result::Applied&&disk.writes==1);
 assert(gate.blocksLegacy()&&!gate.permitsManagedInput()&&gate.identity().master==master&&gate.identity().epoch==1);
 assert(apply(gate,enter,a)==Result::Stale&&disk.writes==1);
 Request resume=req(Action::Resume,101,gate.identity());
 a.owner=true;assert(apply(gate,resume,a)==Result::Unauthorized);a.reconciled=true;
 assert(apply(gate,resume,a)==Result::Applied&&gate.permitsManagedInput()&&disk.writes==1);
 assert(apply(gate,req(Action::Takeover,101,gate.identity(),successor),a)==Result::WrongState);
 gate.linkLost();assert(gate.blocksLegacy()&&!gate.permitsManagedInput());
 Authority<Disk> reboot(disk);reboot.boot(102);
 assert(reboot.state()==State::LinkHold&&reboot.identity().master==master);
 assert(apply(reboot,resume,a)==Result::Stale);
 Request takeover=req(Action::Takeover,102,reboot.identity(),successor);
 a.localConsent=false;assert(apply(reboot,takeover,a)==Result::Unauthorized);
 a.localConsent=true;assert(apply(reboot,takeover,a)==Result::Applied&&reboot.identity().epoch==2);
 assert(apply(reboot,takeover,a)==Result::Stale);
 Request leave=req(Action::Exit,102,reboot.identity());a.owner=false;
 assert(apply(reboot,leave,a)==Result::Unauthorized);a.owner=true;
 assert(apply(reboot,leave,a)==Result::Applied&&reboot.state()==State::Autonomous&&reboot.identity().epoch==3);
 Authority<Disk> exited(disk);exited.boot(103);
 assert(!exited.blocksLegacy()&&exited.identity().epoch==3&&exited.identity().master==0);
 // Every bit error in the stored tombstone is detected; no older slot fallback.
 for(unsigned bit=0;bit<Record::Size*8;bit++){
  disk.raw[bit/8]^=1u<<(bit%8);exited.boot(104);assert(exited.state()==State::StorageFault&&exited.blocksLegacy());
  disk.raw[bit/8]^=1u<<(bit%8);
 }
 // Power cut before, after, or during confirmation of an atomic NVS commit.
 for(auto fail:{Disk::BeforeCommit,Disk::AfterCommit,Disk::BadReadback}){
  Disk store;Authority<Disk> g(store);g.boot(200);store.failure=fail;
  assert(apply(g,req(Action::Enter,200,g.identity(),master),a)==Result::StorageFault&&g.blocksLegacy());
  assert(!g.permitsManagedInput());store.unreadable=false;store.failure=Disk::None;
  Authority<Disk> after(store);after.boot(201);
  assert(after.state()==(fail==Disk::BeforeCommit?State::Autonomous:State::LinkHold));
  if(after.state()==State::LinkHold){
   store.failure=fail;assert(apply(after,req(Action::Exit,201,after.identity()),a)==Result::StorageFault);
   store.unreadable=false;store.failure=Disk::None;after.boot(202);
   assert(after.state()==(fail==Disk::BeforeCommit?State::LinkHold:State::Autonomous));
  }
 }
 Record max;max.id.epoch=UINT32_MAX;max.encode(disk.raw);disk.present=true;exited.boot(300);
 assert(apply(exited,req(Action::Enter,300,exited.identity(),master),a)==Result::Exhausted);
 disk.unreadable=true;exited.boot(301);assert(exited.blocksLegacy());disk.unreadable=false;exited.boot(0);assert(exited.blocksLegacy());
 puts("PASS durable lease fencing, authenticated admission, boot/link HOLD, bit corruption, commit uncertainty and epoch exhaustion");
}
