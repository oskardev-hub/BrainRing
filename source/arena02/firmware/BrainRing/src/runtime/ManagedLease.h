#pragma once
#include <stdint.h>
#include <stddef.h>
#include <string.h>
// K01: durable authority identity, independent of rendering and OTA checkpoint.
// This domain object never treats a transport ID or CRC as authentication.
namespace ManagedLease {
enum class Read : uint8_t { Missing, Valid, Error };
enum class State : uint8_t { Autonomous, LinkHold, Running, StorageFault };
enum class Action : uint8_t { Enter=1, Exit=2, Takeover=3, Resume=4 };
enum class Result : uint8_t { Applied, Invalid, Unauthorized, Stale, Busy, WrongState, StorageFault, Exhausted };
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
template<class Backend> class Authority {
 Backend& backend_;
 Record record_;
 State state_=State::StorageFault;
 uint64_t boot_=0;
 Result commit(Record next,State after){
  uint8_t raw[Record::Size],actual[Record::Size];next.encode(raw);
  // An ambiguous failure may already be committed. Never continue using the
  // old authority after write/commit/readback uncertainty.
  if(!backend_.write(raw,sizeof(raw))||backend_.read(actual,sizeof(actual))!=Read::Valid||memcmp(raw,actual,sizeof(raw))){
   state_=State::StorageFault;return Result::StorageFault;
  }
  record_=next;state_=after;return Result::Applied;
 }
 public:
 explicit Authority(Backend& b):backend_(b){}
 Authority(const Authority&)=delete;
 Authority& operator=(const Authority&)=delete;
 void boot(uint64_t id){
  boot_=id;record_=Record();state_=State::StorageFault;
  if(!id)return;
  uint8_t raw[Record::Size];const Read r=backend_.read(raw,sizeof(raw));
  if(r==Read::Missing){state_=State::Autonomous;return;}
  if(r!=Read::Valid||!Record::decode(raw,sizeof(raw),record_))return;
  state_=record_.active()?State::LinkHold:State::Autonomous;
 }
 State state()const{return state_;}
 Identity identity()const{return record_.id;}
 uint64_t bootId()const{return boot_;}
 bool blocksLegacy()const{return state_!=State::Autonomous;}
 bool permitsManagedInput()const{return state_==State::Running;}
 void linkLost(){if(state_==State::Running)state_=State::LinkHold;}
 Result apply(const Request& r,const Admission& a){
  if(state_==State::StorageFault)return Result::StorageFault;
  if(r.boot!=boot_||!equal(r.expected,record_.id))return Result::Stale;
  if(!a.authenticated)return Result::Unauthorized;
  if(a.legacyBusy||a.otaBusy)return Result::Busy;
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
  if(record_.id.epoch==UINT32_MAX)return Result::Exhausted;
  Record next;next.id.epoch=record_.id.epoch+1;next.id.master=r.action==Action::Exit?0:r.nextMaster;
  return commit(next,next.active()?State::LinkHold:State::Autonomous);
 }
};
}
