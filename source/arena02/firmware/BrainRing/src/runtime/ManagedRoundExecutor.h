#pragma once
#include "ManagedRound.h"
#include "ManagedWire.h"
#include "ManagedCommandLedger.h"

// Serialized domain executor. The transport MUST supply a currently verified
// principal, not one decoded from a command. No production GATT exposure yet.
namespace ManagedRound {
using namespace ManagedRegistry;
constexpr unsigned RequiredMtu=RoundPolicySize+3;
static_assert(ShowActionSize<=RoundPolicySize&&RoundAckSize<=RoundPolicySize,"round MTU");
struct Ack {
 Context context;
 Result result=Result::Invalid;
 uint32_t remaining=0,watermark=0,effective=0;
 TimerKind timer=TimerKind::NotStarted;
 uint8_t actor=255;
};
struct Command {
 uint64_t boot=0;
 ManagedLease::Identity lease;
 uint32_t sequence=0;
 Context expected;
 Policy policy;
 uint8_t op=0,action=0,actor=255;
 uint32_t arg=0,nextAttempt=0;
 bool decode(const uint8_t* p,size_t n){
  if(!p||!n)return false;
  const uint8_t opcode=p[0];
  if(opcode==RoundPolicyOp){
   if(!ManagedWire::valid(p,n,opcode,RoundPolicySize-Overhead))return false;
  }else if(opcode==ShowActionOp){
   if(!ManagedWire::valid(p,n,opcode,ShowActionSize-Overhead))return false;
  }else return false;
  // Common prefix offsets are asserted below.
  op=opcode;boot=ManagedLease::get(p+RoundPolicyBootOffset,8);
  lease.master=ManagedLease::get(p+RoundPolicyMasterOffset,8);
  lease.epoch=uint32_t(ManagedLease::get(p+RoundPolicyEpochOffset,4));
  sequence=uint32_t(ManagedLease::get(p+RoundPolicySequenceOffset,4));
  expected.round=uint32_t(ManagedLease::get(p+RoundPolicyRoundOffset,4));
  expected.attempt=uint32_t(ManagedLease::get(p+RoundPolicyAttemptOffset,4));
  expected.revision=uint32_t(ManagedLease::get(p+RoundPolicyRevisionOffset,4));
  expected.stateRevision=uint32_t(ManagedLease::get(p+RoundPolicyStateRevisionOffset,4));
  expected.phase=Phase(p[RoundPolicyPhaseOffset]);
  if(!boot||!lease.master||!lease.epoch||!sequence)return false;
  switch(expected.phase){
   case Phase::Idle:case Phase::Reading:case Phase::Open:case Phase::Answering:
   case Phase::Paused:case Phase::Expired:case Phase::LinkHold:break;
   default:return false;
  }
  if((!expected.round||!expected.attempt||!expected.revision)&&
     (expected.round||expected.attempt||expected.revision))return false;
  if(op==RoundPolicyOp){
   policy.expected=expected;
   policy.round=uint32_t(ManagedLease::get(p+RoundPolicyNextRoundOffset,4));
   policy.attempt=uint32_t(ManagedLease::get(p+RoundPolicyNextAttemptOffset,4));
   policy.revision=uint32_t(ManagedLease::get(p+RoundPolicyNextRevisionOffset,4));
   policy.eligible=uint32_t(ManagedLease::get(p+RoundPolicyEligibleOffset,4));
   policy.waitDs=uint16_t(ManagedLease::get(p+RoundPolicyWaitDsOffset,2));
   policy.answerDs=uint16_t(ManagedLease::get(p+RoundPolicyAnswerDsOffset,2));
   policy.attemptLimit=p[RoundPolicyLimitOffset];policy.mode=Mode(p[RoundPolicyModeOffset]);
   policy.falseStart=FalseStart(p[RoundPolicyFalseStartOffset]);
   const uint8_t flags=p[RoundPolicyFlagsOffset];
   if(flags&~7u)return false;
   policy.queue=flags&1;policy.resetAttempts=flags&2;policy.preserveTimer=flags&4;
  }else{
   action=p[ShowActionActionOffset];actor=p[ShowActionActorOffset];
   arg=uint32_t(ManagedLease::get(p+ShowActionArgOffset,4));
   nextAttempt=uint32_t(ManagedLease::get(p+ShowActionNextAttemptOffset,4));
  }
  return true;
 }
};
#define BR_COMMON(field) static_assert(RoundPolicy##field##Offset==ShowAction##field##Offset,"command prefix drift")
BR_COMMON(Boot);BR_COMMON(Master);BR_COMMON(Epoch);BR_COMMON(Sequence);
BR_COMMON(Round);BR_COMMON(Attempt);BR_COMMON(Revision);BR_COMMON(StateRevision);BR_COMMON(Phase);
#undef BR_COMMON
inline void encodeAck(const Command& c,const Ack& a,uint8_t (&p)[RoundAckSize]){
 ManagedWire::header(p,RoundAckOp,RoundAckSize);
 ManagedLease::put(p+RoundAckBootOffset,c.boot,8);
 ManagedLease::put(p+RoundAckMasterOffset,c.lease.master,8);
 ManagedLease::put(p+RoundAckEpochOffset,c.lease.epoch,4);
 ManagedLease::put(p+RoundAckSequenceOffset,c.sequence,4);
 ManagedLease::put(p+RoundAckRoundOffset,a.context.round,4);
 ManagedLease::put(p+RoundAckAttemptOffset,a.context.attempt,4);
 ManagedLease::put(p+RoundAckRevisionOffset,a.context.revision,4);
 ManagedLease::put(p+RoundAckStateRevisionOffset,a.context.stateRevision,4);
 p[RoundAckPhaseOffset]=uint8_t(a.context.phase);
 p[RoundAckOperationOffset]=c.op;p[RoundAckResultOffset]=uint8_t(a.result);
 ManagedLease::put(p+RoundAckRemainingMsOffset,a.remaining,4);
 ManagedLease::put(p+RoundAckWatermarkOffset,a.watermark,4);
 p[RoundAckTimerKindOffset]=uint8_t(a.timer);p[RoundAckActorOffset]=a.actor;
 ManagedLease::put(p+RoundAckEffectiveOffset,a.effective,4);
 ManagedWire::seal(p,RoundAckSize);
}
template<unsigned N=64> class Executor {
 ManagedCommands::Scope scope_;
 Core<N> core_;
 ManagedCommands::Ledger<Ack,16,RoundPolicySize> ledger_;
 bool bound_;
 Ack snapshot(Result result,uint32_t now)const{
  Ack a;a.result=result;a.context=core_.context();a.remaining=core_.remainingMs(now);
  a.watermark=core_.facts().head();a.effective=core_.effective();a.timer=core_.timer().kind;a.actor=core_.actor();
  return a;
 }
 Result execute(const Command& c,uint32_t now){
  if(c.op==RoundPolicyOp)return core_.apply(c.policy,now);
  using R=Result;
  const auto& e=c.expected;
  if(c.action==ActionPromoteQueue)return core_.promote(e,now,c.actor,c.arg,c.nextAttempt);
  if(c.nextAttempt)return R::Invalid;
  if(c.action==ActionManualCapture||c.action==ActionClearFalseStart){
   if(c.arg||c.actor>=32)return R::Invalid;
   return c.action==ActionManualCapture?core_.manualCapture(e,now,c.actor):core_.clearFalseStart(e,now,c.actor);
  }
  if(c.action==ActionCorrect||c.action==ActionWrong){
   if(c.arg||c.actor>=32)return R::Invalid;
   if(!e.same(core_.context()))return R::Stale;
   if((e.phase!=Phase::Answering&&e.phase!=Phase::Expired)||c.actor!=core_.actor())return R::WrongPhase;
   return core_.closeAttempt(e,now,c.action);
  }
  if(c.actor!=255)return R::Invalid;
  if(c.action==ActionAddTime)return core_.addTime(e,now,c.arg);
  if(c.arg)return R::Invalid;
  switch(c.action){
   case ActionPause:return core_.pause(e,now);
   case ActionResume:return core_.resume(e,now);
   case ActionClose:return core_.closeAttempt(e,now);
   default:return R::Unsupported; // audio/scenic actions require their own contract
  }
 }
 public:
 Executor(const ManagedCommands::Scope& scope,uint32_t roster):scope_(scope),core_(scope.boot,scope.lease,roster),bound_(scope.lease.master&&scope.lease.epoch&&ledger_.install(scope)){}
 Executor(const Executor&)=delete;
 Executor& operator=(const Executor&)=delete;
 const Core<N>& core()const{return core_;}
 void contact(unsigned team,bool down,uint32_t now,Source source){if(bound_)core_.contact(team,down,now,source);}
 void tick(uint32_t now){if(bound_)core_.tick(now);}
 void linkLost(uint32_t now){core_.linkLost(now);}
 bool ackFacts(const ManagedCommands::Scope& verified,uint32_t seq){
  return bound_&&ManagedCommands::same(scope_,verified)&&core_.ack(scope_.boot,scope_.lease,seq);
 }
 // No ACK for invalid frame or unverified scope. Exact cached receipt for a
 // retry, even after later contacts/expiry. A fresh command after HOLD cannot
 // reopen the core. Call only from the owner of the serialized hardware lane.
 bool dispatch(const ManagedCommands::Scope& verified,const uint8_t* p,size_t n,uint32_t now,uint8_t (&reply)[RoundAckSize]){
  Command c;
  if(!bound_||!ManagedCommands::same(scope_,verified)||!c.decode(p,n)||c.boot!=scope_.boot||!ManagedLease::equal(c.lease,scope_.lease))return false;
  Ack a;
  using A=ManagedCommands::Admit;
  const auto admission=ledger_.begin(verified,c.sequence,p,n,a);
  if(admission==A::New){
   core_.tick(now);
   a=snapshot(execute(c,now),now);
   if(!ledger_.complete(verified,c.sequence,a)){core_.linkLost(now);return false;}
  }else if(admission!=A::Replay){
   a=snapshot(admission==A::Conflict?Result::Conflict:admission==A::Stale?Result::Stale:Result::Busy,now);
  }
  encodeAck(c,a,reply);return true;
 }
};
}
