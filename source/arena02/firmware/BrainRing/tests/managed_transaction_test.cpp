#include "../src/runtime/ManagedLease.h"
#include "../src/runtime/ManagedCommandLedger.h"
#include "../src/runtime/ManagedWire.h"
#include <cassert>
#include <cstdio>
#include <thread>
#include <atomic>
using namespace ManagedLease;
using namespace ManagedCommands;
struct Disk {
 uint8_t bytes[Record::Size]={};
 bool present=false,failAfter=false;
 std::atomic<bool> entered{false},release{false};
 unsigned writes=0;
 Read read(uint8_t* p,size_t n){if(!present)return Read::Missing;memcpy(p,bytes,n);return Read::Valid;}
 bool write(const uint8_t* p,size_t n){
  entered.store(true);
  while(!release.load())std::this_thread::yield();
  ++writes;memcpy(bytes,p,n);present=true;return !failAfter;
 }
};
struct Outcome { Result result=Result::Invalid; Identity identity; uint32_t revision=0; };
static Scope scope(uint64_t boot,uint64_t principal,Identity id){Scope s;s.boot=boot;s.principal=principal;s.lease=id;return s;}
int main(){
 Disk disk;Authority<Disk> a(disk);assert(a.boot(1));
 Admission admit;admit.authenticated=admit.localConsent=admit.idle=true;
 Request enter;enter.boot=1;enter.nextMaster=99;
 // Rejected scheduler reservation: no write, no success ACK, no new owner.
 assert(a.begin(enter,admit)==Result::Pending);
 const auto canceled=a.ticket();
 assert(a.cancelUnscheduled(canceled)&&!a.busy()&&a.state()==State::Autonomous);
 assert(!a.runCommit(canceled)&&disk.writes==0);
 Ledger<Outcome> journal;auto original=scope(1,77,a.identity());
 assert(journal.install(original));Outcome replay;
 ManagedWire::Mode mode;mode.request=enter;mode.sequence=1;
 uint8_t packet[ManagedWire::ModeSize];assert(mode.encode(packet));
 assert(journal.begin(original,1,packet,sizeof(packet),replay)==Admit::New);
 // The accepted command and pending lease both survive a lost response.
 assert(a.begin(enter,admit)==Result::Pending);
 const auto ticket=a.ticket();assert(ticket!=canceled);
 assert(!a.runCommit(canceled)&&!a.cancelUnscheduled(canceled)&&a.finish(canceled)==Result::WrongState);
 std::thread worker([&]{assert(a.runCommit(ticket));});
 while(!disk.entered.load())std::this_thread::yield();
 assert(a.state()==State::CommitPending&&a.blocksLegacy()&&!a.permitsManagedInput());
 assert(a.identity().master==0&&a.finish(ticket)==Result::Pending);
 assert(!a.boot(2)&&!a.cancelUnscheduled(ticket)&&!a.runCommit(ticket));
 assert(a.begin(enter,admit)==Result::Busy);
 assert(journal.begin(original,1,packet,sizeof(packet),replay)==Admit::Pending);
 assert(!journal.install(scope(2,77,a.identity())));
 packet[4]^=1;
 assert(journal.begin(original,1,packet,sizeof(packet),replay)==Admit::Conflict);
 packet[4]^=1;
 assert(journal.begin(original,2,packet,sizeof(packet),replay)==Admit::Busy);
 assert(journal.begin(scope(1,78,a.identity()),1,packet,sizeof(packet),replay)==Admit::WrongScope);
 a.linkLost();assert(a.state()==State::CommitPending);
 disk.release.store(true);worker.join();
 assert(a.state()==State::CommitPending&&a.identity().master==0);
 assert(a.finish(ticket)==Result::Applied&&a.state()==State::LinkHold&&a.identity().master==99&&a.identity().epoch==1);
 Outcome out;out.result=Result::Applied;out.identity=a.identity();out.revision=9;
 assert(journal.complete(original,1,out));assert(!journal.complete(original,1,out));
 assert(journal.begin(original,1,packet,sizeof(packet),replay)==Admit::Replay&&replay.identity.master==99&&replay.revision==9&&disk.writes==1);
 // Only an authenticated successor may install a newer lease scope.
 auto current=scope(1,77,a.identity());assert(journal.install(current));
 assert(journal.begin(original,1,packet,sizeof(packet),replay)==Admit::WrongScope);
 assert(!journal.install(original));
 auto impersonator=current;impersonator.principal=78;assert(!journal.install(impersonator));
 uint8_t body[4]={1,2,3,4};
 assert(journal.begin(current,1,body,4,replay)==Admit::New);
 assert(!journal.complete(original,1,out)&&!journal.retryable(original,1));
 assert(journal.retryable(current,1));assert(!journal.complete(current,1,out));
 body[0]=2;assert(journal.begin(current,1,body,4,replay)==Admit::Conflict);
 assert(journal.begin(current,2,body,4,replay)==Admit::Busy);
 body[0]=1;assert(journal.begin(current,1,body,4,replay)==Admit::New);
 out.result=Result::Invalid;assert(journal.complete(current,1,out));
 assert(journal.begin(current,1,body,4,replay)==Admit::Replay&&replay.result==Result::Invalid);
 // Preserve exact results until eviction; retain monotonic watermark forever.
 for(uint32_t seq=2;seq<=10000;++seq){
  body[0]=uint8_t(seq);
  assert(journal.begin(current,seq,body,4,replay)==Admit::New);
  out.revision=seq;assert(journal.complete(current,seq,out));
  assert(journal.begin(current,seq,body,4,replay)==Admit::Replay&&replay.revision==seq);
  assert(journal.install(current)&&journal.high()==seq);
  body[1]^=1;assert(journal.begin(current,seq,body,4,replay)==Admit::Conflict);body[1]^=1;
  if(seq>16)assert(journal.begin(current,seq-16,body,4,replay)==Admit::Stale);
 }
 assert(journal.begin(current,0,body,4,replay)==Admit::Invalid);
 assert(journal.begin(current,UINT32_MAX,body,4,replay)==Admit::New);
 assert(journal.complete(current,UINT32_MAX,out)&&journal.exhausted());
 assert(journal.begin(current,1,body,4,replay)==Admit::Stale);
 // Ambiguous commit never restores old authority in the running boot.
 Request exit;exit.action=Action::Exit;exit.boot=1;exit.expected=a.identity();admit.owner=true;
 disk.failAfter=true;
 assert(a.begin(exit,admit)==Result::Pending);const auto exitTicket=a.ticket();
 assert(!a.runCommit(ticket)&&a.runCommit(exitTicket));
 assert(a.finish(exitTicket)==Result::StorageFault&&a.blocksLegacy());
 assert(a.boot(2)&&a.state()==State::Autonomous&&a.identity().epoch==2);
 assert(!journal.install(scope(2,77,a.identity())));
 Ledger<Outcome> afterBoot;assert(afterBoot.install(scope(2,77,a.identity())));
 assert(afterBoot.begin(current,UINT32_MAX,body,4,replay)==Admit::WrongScope);
 printf("PASS asynchronous commit, blocked worker, lost ACK, 10000 exact replays, eviction fencing, retry body, owner isolation, epoch and sequence exhaustion; ledger=%zu bytes\n",sizeof(journal));
}
