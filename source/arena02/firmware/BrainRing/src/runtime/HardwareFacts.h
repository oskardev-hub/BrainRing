#pragma once
#include <stdint.h>
#include "ManagedLease.h"

namespace ManagedRound {
// One journal per physical boot and lease. Immutable facts; ACK is a
// consumer's durable contiguous prefix, not an indication of delivery.
enum class FactType:uint8_t { BuzzCaptured=ManagedRegistry::FactBuzzCaptured, FalseStart=ManagedRegistry::FactFalseStart, TimerExpired=ManagedRegistry::FactTimerExpired, HostIntent=ManagedRegistry::FactHostIntent, QueuedAdded=ManagedRegistry::FactQueuedAdded, RxOverflowCancel=ManagedRegistry::FactRxOverflowCancel, PolicyApplied=ManagedRegistry::FactPolicyApplied, LinkHold=ManagedRegistry::FactLinkHold, ActionApplied=ManagedRegistry::FactActionApplied };
enum class Source:uint8_t { System=ManagedRegistry::SourceSystem, WiredEdge=ManagedRegistry::SourceWiredEdge, ArrivalOrder=ManagedRegistry::SourceArrivalOrder, Manual=ManagedRegistry::SourceManual, QueuedPromotion=ManagedRegistry::SourceQueuedPromotion };
struct Fact {
 uint32_t seq=0,round=0,attempt=0,revision=0,stateRevision=0,at=0,remainingMs=0,aux=0;
 FactType type=FactType::PolicyApplied;
 Source source=Source::System;
 uint8_t actor=255,phase=0;
};
template<unsigned Capacity=64> class Facts {
 static_assert(Capacity>0,"bounded journal");
 Fact data_[Capacity]{};
 unsigned first_=0,count_=0;
 uint32_t head_=0,acked_=0,lostFrom_=0,lostTo_=0;
 uint64_t boot_;
 ManagedLease::Identity lease_;
 public:
 Facts(uint64_t boot,ManagedLease::Identity lease):boot_(boot),lease_(lease){}
 uint32_t head()const{return head_;}
 uint32_t acked()const{return acked_;}
 uint32_t lostFrom()const{return lostFrom_;}
 uint32_t lostTo()const{return lostTo_;}
 bool gap()const{return lostFrom_!=0;}
 bool available()const{return !gap()&&count_<Capacity&&head_<UINT32_MAX;}
 bool scope(uint64_t boot,ManagedLease::Identity lease)const{return boot&&boot==boot_&&lease.master&&ManagedLease::equal(lease,lease_);}
 // Overflow records a lost range separately, never fabricates a fact.
 // Caller must enter HOLD; no further game mutations after this fault.
 bool append(Fact f){
  if(head_==UINT32_MAX)return false;
  f.seq=++head_;
  if(gap()||count_==Capacity){if(!lostFrom_)lostFrom_=f.seq;lostTo_=f.seq;return false;}
  data_[(first_+count_)%Capacity]=f;++count_;return true;
 }
 bool read(uint32_t seq,Fact& out)const{
  if(seq<=acked_||seq>head_)return false;
  const uint32_t off=seq-acked_-1;
  if(off>=count_)return false;
  out=data_[(first_+off)%Capacity];return out.seq==seq;
 }
 bool acknowledge(uint64_t boot,ManagedLease::Identity lease,uint32_t prefix){
  if(!scope(boot,lease)||prefix<acked_||prefix>head_||prefix-acked_>count_)return false;
  const unsigned n=prefix-acked_;
  first_=(first_+n)%Capacity;count_-=n;acked_=prefix;
  return true;
 }
};
}
