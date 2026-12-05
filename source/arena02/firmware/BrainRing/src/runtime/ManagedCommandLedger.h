#pragma once
#include "ManagedLease.h"
#include <stdint.h>
#include <string.h>

// One serialized executor, one authenticated principal + boot + lease scope.
// Keep exact canonical wire bytes rather than a collision-prone short hash.
// No mutation can be repeated after eviction: the high watermark is retained.
namespace ManagedCommands {
struct Scope {
 uint64_t boot=0, principal=0; // principal is resolved by trusted auth, not wire
 ManagedLease::Identity lease;
 bool valid()const{return boot&&principal&&(!lease.master||lease.epoch);}
};
inline bool same(const Scope& a,const Scope& b){
 return a.boot==b.boot&&a.principal==b.principal&&ManagedLease::equal(a.lease,b.lease);
}
enum class Admit:uint8_t { New, Replay, Pending, Busy, Conflict, Stale, WrongScope, Invalid };
template<class Outcome,unsigned Capacity=16,unsigned MaxBytes=244>
class Ledger {
 static_assert(Capacity>0&&Capacity<=255&&MaxBytes>0&&MaxBytes<=255,"bounded ledger");
 struct Entry {
  uint32_t sequence=0;
  uint8_t size=0, bytes[MaxBytes]={};
  Outcome outcome{};
  bool matches(const uint8_t* p,size_t n)const{return n==size&&!memcmp(bytes,p,n);}
  void set(uint32_t seq,const uint8_t* p,size_t n){sequence=seq;size=uint8_t(n);memcpy(bytes,p,n);}
 };
 Scope scope_{};
 Entry entries_[Capacity]{},pending_{};
 unsigned first_=0,count_=0;
 bool retryReady_=false;
 uint32_t high_=0;
 public:
 // Scope is installed only after verified ownership/reconciliation. Reset
 // cannot erase the watermark for the current scope, or abandon an inflight.
 bool install(const Scope& scope){
  if(!scope.valid()||pending_.sequence)return false;
  if(same(scope,scope_))return true;
  // This instance belongs to one physical boot. Only a strictly newer
  // lease can retire its watermark. New boot requires a fresh instance.
  if(scope_.boot&&(scope_.boot!=scope.boot||scope.lease.epoch<=scope_.lease.epoch))return false;
  scope_=scope;first_=count_=0;high_=0;return true;
 }
 uint32_t high()const{return high_;}
 uint32_t inflight()const{return pending_.sequence;}
 bool exhausted()const{return high_==UINT32_MAX;}
 Admit begin(const Scope& verified,uint32_t seq,const uint8_t* p,size_t n,Outcome& replay){
  if(!verified.valid()||!same(verified,scope_))return Admit::WrongScope;
  if(!seq||!p||!n||n>MaxBytes)return Admit::Invalid;
  if(pending_.sequence==seq){
   if(!pending_.matches(p,n))return Admit::Conflict;
   if(retryReady_){retryReady_=false;return Admit::New;}
   return Admit::Pending;
  }
  if(seq<=high_){
   for(unsigned i=0;i<count_;++i){
    const auto& e=entries_[(first_+i)%Capacity];
    if(e.sequence==seq){if(!e.matches(p,n))return Admit::Conflict;replay=e.outcome;return Admit::Replay;}
   }
   return Admit::Stale;
  }
  if(pending_.sequence)return Admit::Busy;
  // Sequence numbers are monotonic, not necessarily contiguous. No wrap.
  pending_.set(seq,p,n);retryReady_=false;return Admit::New;
 }
 bool complete(const Scope& scope,uint32_t seq,const Outcome& outcome){
  if(!same(scope,scope_)||!seq||pending_.sequence!=seq||retryReady_)return false;
  pending_.outcome=outcome;
  if(count_==Capacity){entries_[first_]=pending_;first_=(first_+1)%Capacity;}
  else{entries_[(first_+count_)%Capacity]=pending_;++count_;}
  high_=seq;pending_.sequence=0;return true;
 }
 // Only before any effect/commit was admitted. Reserve the exact payload
 // and sequence for retry; no different body or later command may jump it.
 // Never mark an ambiguous or already executed operation retryable.
 bool retryable(const Scope& scope,uint32_t seq){
  if(!same(scope,scope_)||!seq||pending_.sequence!=seq||retryReady_)return false;
  retryReady_=true;return true;
 }
};
}
