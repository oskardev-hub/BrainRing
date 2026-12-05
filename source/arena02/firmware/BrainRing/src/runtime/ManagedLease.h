#pragma once
#include <stdint.h>
#include <stddef.h>
#include <string.h>
#include <atomic>
#include "ManagedWireRegistry.h"
// K01: durable authority identity, independent of rendering and OTA checkpoint.
// This domain object never treats a transport ID or CRC as authentication.
namespace ManagedLease {
enum class Read : uint8_t { Missing, Valid, Error };
enum class State : uint8_t {
 Autonomous=ManagedRegistry::StateAutonomous, LinkHold=ManagedRegistry::StateLinkHold,
 Running=ManagedRegistry::StateRunning, StorageFault=ManagedRegistry::StateStorageFault,
 CommitPending=ManagedRegistry::StateCommitPending
};
enum class Action : uint8_t { Enter=1, Exit=2, Takeover=3, Resume=4 };
enum class Result : uint8_t { Applied, Invalid, Unauthorized, Stale, Busy, WrongState, StorageFault, Exhausted, Pending };
struct Identity { uint64_t master=0; uint32_t epoch=0; };
inline bool equal(Identity a, Identity b){return a.master==b.master&&a.epoch==b.epoch;}
inline uint64_t get(const uint8_t* p,unsigned n){uint64_t v=0;for(unsigned i=0;i<n;++i)v|=uint64_t(p[i])<<(8*i);return v;}
inline void put(uint8_t* p,uint64_t v,unsigned n){for(unsigned i=0;i<n;++i)p[i]=uint8_t(v>>(8*i));}
inline uint32_t crc32(const uint8_t* p,size_t n){uint32_t c=0xffffffffu;while(n--){c^=*p++;for(unsigned i=0;i<8;++i)c=(c>>1)^(0xedb88320u&uint32_t(-int32_t(c&1)));}return ~c;}
struct Record {
 static constexpr size_t Size=24;
 Identity id;
 bool active()const{return id.master!=0;}
 bool valid()const{return !active()||id.epoch!=0;}
 void encode(uint8_t (&p)[Size])const{
  memset(p,0,Size);memcpy(p,"BRL1",4);p[4]=1;p[5]=active()?1:0;
  put(p+8,id.master,8);put(p+16,id.epoch,4);put(p+20,crc32(p,20),4);
 }
 static bool decode(const uint8_t* p,size_t n,Record& out){
  if(!p||n!=Size||memcmp(p,"BRL1",4)||p[4]!=1||p[5]>1||p[6]||p[7]||get(p+20,4)!=crc32(p,20))return false;
  Record next;next.id.master=get(p+8,8);next.id.epoch=uint32_t(get(p+16,4));
  if(!next.valid()||next.active()!=(p[5]!=0))return false;
  out=next;return true;
 }
};
struct Request { Action action=Action::Enter; uint64_t boot=0; Identity expected; uint64_t nextMaster=0; };
// These facts must be supplied by the verified, serialized runtime admission
// path, not by untrusted wire flags. A takeover also requires local consent.
struct Admission { bool authenticated=false, localConsent=false, owner=false,
    idle=false, legacyBusy=false, otaBusy=false, reconciled=false; };
// Loop owns authority state and admission. A single storage worker owns the
// immutable pending record between Queued and Verified/Failed. Publication of
// the new lease occurs only in finish(), never in the worker or BLE callback.
template<class Backend> class Authority {
 enum Job : uint8_t { Idle, Queued, Writing, Verified, Failed };
 Backend& backend_;
 Record record_, pending_;
 State state_=State::StorageFault, prior_=State::StorageFault;
 uint64_t boot_=0;
 // 29-bit non-reusing worker ticket + 3-bit phase in one atomic word.
 // A delayed notification can never claim a newer transaction (ABA).
 static constexpr uint32_t MaxTicket=UINT32_MAX>>3;
 uint32_t serial_=0;
 std::atomic<uint32_t> job_{Idle};
 static uint32_t word(uint32_t ticket,Job phase){return (ticket<<3)|phase;}
 static Job phase(uint32_t value){return Job(value&7);}
 static_assert(ATOMIC_INT_LOCK_FREE==2,"lease worker handoff must be lock-free");
 Result stage(uint64_t nextMaster){
  if(record_.id.epoch==UINT32_MAX||serial_==MaxTicket)return Result::Exhausted;
  pending_.id.epoch=record_.id.epoch+1;
  pending_.id.master=nextMaster;
  prior_=state_;state_=State::CommitPending;
  job_.store(word(++serial_,Queued),std::memory_order_release);
  return Result::Pending;
 }
 public:
 explicit Authority(Backend& b):backend_(b){}
 Authority(const Authority&)=delete;
 Authority& operator=(const Authority&)=delete;
 bool boot(uint64_t id){
  if(phase(job_.load(std::memory_order_acquire))!=Idle)return false;
  boot_=id;record_=Record();state_=State::StorageFault;
  if(!id)return true;
  uint8_t raw[Record::Size];const Read r=backend_.read(raw,sizeof(raw));
  if(r==Read::Missing){state_=State::Autonomous;return true;}
  if(r!=Read::Valid||!Record::decode(raw,sizeof(raw),record_))return true;
  state_=record_.active()?State::LinkHold:State::Autonomous;
  return true;
 }
 State state()const{return state_;}
 Identity identity()const{return record_.id;}
 uint64_t bootId()const{return boot_;}
 bool blocksLegacy()const{return state_!=State::Autonomous;}
 bool permitsManagedInput()const{return state_==State::Running;}
 bool busy()const{return phase(job_.load(std::memory_order_acquire))!=Idle;}
 uint32_t ticket()const{const auto w=job_.load(std::memory_order_acquire);return phase(w)==Idle?0:w>>3;}
 void linkLost(){if(state_==State::Running)state_=State::LinkHold;}
 Result begin(const Request& r,const Admission& a){
  if(state_==State::StorageFault)return Result::StorageFault;
  if(r.boot!=boot_||!equal(r.expected,record_.id))return Result::Stale;
  if(!a.authenticated)return Result::Unauthorized;
  if(busy()||a.legacyBusy||a.otaBusy)return Result::Busy;
  if(r.action==Action::Resume){
   if(r.nextMaster)return Result::Invalid;
   if(state_!=State::LinkHold)return Result::WrongState;
   if(!a.owner||!a.reconciled)return Result::Unauthorized;
   state_=State::Running;return Result::Applied;
  }
  if(r.action==Action::Enter){
   if(!r.nextMaster)return Result::Invalid;
   if(state_!=State::Autonomous)return Result::WrongState;
   if(!a.localConsent)return Result::Unauthorized;
   if(!a.idle)return Result::Busy;
  }else if(r.action==Action::Takeover){
   if(!r.nextMaster||r.nextMaster==record_.id.master)return Result::Invalid;
   if(state_!=State::LinkHold)return Result::WrongState;
   if(!a.localConsent)return Result::Unauthorized;
  }else if(r.action==Action::Exit){
   if(r.nextMaster)return Result::Invalid;
   if(state_!=State::LinkHold)return Result::WrongState;
   if(!a.owner||!a.localConsent)return Result::Unauthorized;
  }else return Result::Invalid;
  return stage(r.action==Action::Exit?0:r.nextMaster);
 }
 // Separate, local-only disaster recovery. Never manufacture a BLE owner
 // assertion for a physical action. The caller must have consumed a fresh
 // hardware confirmation while disconnected and outside OTA/legacy work.
 Result beginLocalExit(){
  if(state_==State::StorageFault)return Result::StorageFault;
  if(busy())return Result::Busy;
  if(state_!=State::LinkHold||!record_.active())return Result::WrongState;
  return stage(0);
 }
 // Cancellation is possible only before the worker claims this exact ticket.
 // A delayed notification for the retired ticket cannot claim the next job.
 bool cancelUnscheduled(uint32_t ticket){
  if(!ticket||ticket>MaxTicket)return false;
  uint32_t expected=word(ticket,Queued);
  if(!job_.compare_exchange_strong(expected,Idle,std::memory_order_acq_rel))return false;
  state_=prior_;return true;
 }
 // Worker context. It cannot read or mutate the loop-owned game state.
 bool runCommit(uint32_t ticket){
  if(!ticket||ticket>MaxTicket)return false;
  uint32_t expected=word(ticket,Queued);
  if(!job_.compare_exchange_strong(expected,word(ticket,Writing),std::memory_order_acq_rel))return false;
  uint8_t raw[Record::Size],actual[Record::Size];pending_.encode(raw);
  const bool ok=backend_.write(raw,sizeof(raw))&&
    backend_.read(actual,sizeof(actual))==Read::Valid&&!memcmp(raw,actual,sizeof(raw));
  job_.store(word(ticket,ok?Verified:Failed),std::memory_order_release);
  return true;
 }
 // Loop context. An ambiguous failure may already have reached flash;
 // never fall back to the old owner until a new boot reads the record.
 Result finish(uint32_t ticket){
  const auto value=job_.load(std::memory_order_acquire);
  const auto job=phase(value);
  if(!ticket||ticket!=value>>3||job==Idle)return Result::WrongState;
  if(job==Queued||job==Writing)return Result::Pending;
  if(job==Verified){record_=pending_;state_=record_.active()?State::LinkHold:State::Autonomous;}
  else state_=State::StorageFault;
  job_.store(Idle,std::memory_order_release);
  return job==Verified?Result::Applied:Result::StorageFault;
 }
};
}
