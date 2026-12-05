#pragma once
#include "HardwareFacts.h"
#include <string.h>
namespace ManagedRound {
enum class Phase:uint8_t { Idle=ManagedRegistry::PhaseIdle, Reading=ManagedRegistry::PhaseReading, Open=ManagedRegistry::PhaseOpen, Answering=ManagedRegistry::PhaseAnswering, Paused=ManagedRegistry::PhasePaused, Expired=ManagedRegistry::PhaseExpired, LinkHold=ManagedRegistry::PhaseLinkHold };
enum class Mode:uint8_t { Disabled, ArmedReading, LiveBuzz, PausedFreeze };
enum class FalseStart:uint8_t { Ignore, BlockRound, ReportOnly };
enum class TimerKind:uint8_t { NotStarted=ManagedRegistry::TimerNotStarted, Finite=ManagedRegistry::TimerFinite, Unlimited=ManagedRegistry::TimerUnlimited, Expired=ManagedRegistry::TimerExpired };
enum class Result:uint8_t { Applied=ManagedRegistry::ResultApplied, Stale=ManagedRegistry::ResultStale, Invalid=ManagedRegistry::ResultInvalid, WrongPhase=ManagedRegistry::ResultWrongPhase, NoEligible=ManagedRegistry::ResultNoEligible, JournalFault=ManagedRegistry::ResultJournalFault, Busy=ManagedRegistry::ResultBusy, Conflict=ManagedRegistry::ResultConflict, Unauthorized=ManagedRegistry::ResultUnauthorized, Unsupported=ManagedRegistry::ResultUnsupported };
struct Context {
 uint32_t round=0,attempt=0,revision=0,stateRevision=0;
 Phase phase=Phase::Idle;
 bool same(const Context& b)const{return round==b.round&&attempt==b.attempt&&revision==b.revision&&stateRevision==b.stateRevision&&phase==b.phase;}
};
struct Policy {
 Context expected;
 uint32_t round=0,attempt=0,revision=0,eligible=0;
 uint16_t waitDs=0,answerDs=0;
 uint8_t attemptLimit=0;
 Mode mode=Mode::Disabled;
 FalseStart falseStart=FalseStart::Ignore;
 bool queue=false,resetAttempts=false,preserveTimer=false;
};
struct Timer {
 TimerKind kind=TimerKind::NotStarted;
 uint32_t remaining=0,anchor=0;
 static uint32_t age(uint32_t now,uint32_t then){uint32_t n=now-then;return n<0x80000000u?n:0;}
 void start(uint16_t ds,uint32_t now){kind=ds?TimerKind::Finite:TimerKind::Unlimited;remaining=uint32_t(ds)*100;anchor=now;}
 uint32_t left(uint32_t now)const{if(kind!=TimerKind::Finite)return 0;const auto n=age(now,anchor);return n>=remaining?0:remaining-n;}
 void freeze(uint32_t now){if(kind==TimerKind::Finite){remaining=left(now);if(!remaining)kind=TimerKind::Expired;}anchor=now;}
};
template<unsigned FactCapacity=64> class Core {
 Facts<FactCapacity> facts_;
 Context state_;
 Policy policy_;
 Phase beforeHold_=Phase::Idle,beforePause_=Phase::Idle;
 uint32_t roster_,blocked_=0,seen_=0,held_=0,release_=0,queued_=0;
 uint8_t attempts_[32]={},actor_=255;
 uint32_t queueFacts_[32]={};
 Timer timer_;
 bool journalFault_=false;
 uint32_t boundary_=0;
 bool running()const{return state_.phase==Phase::Open||state_.phase==Phase::Answering;}
 bool permitted(uint32_t now){
  if(facts_.available())return true;
  // No state-changing fact can be silently lost. Record the refused event
  // range, freeze, then require explicit reconciliation (not implemented).
  Fact lost;lost.type=FactType::RxOverflowCancel;lost.round=state_.round;lost.at=now;
  facts_.append(lost);holdWithoutFact(now);journalFault_=true;return false;
 }
 void holdWithoutFact(uint32_t now){
  if(state_.phase==Phase::LinkHold)return;
  if(running())timer_.freeze(now);
  beforeHold_=state_.phase;state_.phase=Phase::LinkHold;
  release_|=held_;
 }
 void emit(FactType type,uint32_t now,uint8_t actor=255,Source source=Source::System,uint32_t aux=0){
  Fact f;f.round=state_.round;f.attempt=state_.attempt;f.revision=state_.revision;
  f.stateRevision=facts_.head()+1;
  f.phase=uint8_t(state_.phase);f.type=type;f.actor=actor;f.source=source;f.at=now;f.aux=aux;
  f.remainingMs=running()?timer_.left(now):timer_.remaining;
  if(!facts_.append(f)){journalFault_=true;holdWithoutFact(now);}
  else state_.stateRevision=f.stateRevision;
 }
 uint32_t exhausted(uint8_t limit)const{
  uint32_t mask=0;if(limit)for(unsigned i=0;i<32;++i)if(attempts_[i]>=limit)mask|=1u<<i;return mask;
 }
 public:
 Core(uint64_t boot,ManagedLease::Identity lease,uint32_t roster):facts_(boot,lease),roster_(roster){}
 const Context& context()const{return state_;}
 const Timer& timer()const{return timer_;}
 uint32_t remainingMs(uint32_t now)const{return running()?timer_.left(now):timer_.remaining;}
 uint8_t actor()const{return actor_;}
 uint32_t blocked()const{return blocked_;}
 uint32_t queued()const{return queued_;}
 uint32_t queuedFact(unsigned team)const{return team<32?queueFacts_[team]:0;}
 uint32_t effective()const{return policy_.eligible&roster_&~(blocked_|release_|exhausted(policy_.attemptLimit));}
 const Facts<FactCapacity>& facts()const{return facts_;}
 bool ack(uint64_t boot,ManagedLease::Identity id,uint32_t cursor){return facts_.acknowledge(boot,id,cursor);}
 bool fault()const{return journalFault_;}
 Result apply(const Policy& p,uint32_t now){
  tick(now);
  if(!p.expected.same(state_))return Result::Stale;
  if(journalFault_)return Result::JournalFault;
  if(!p.round||!p.attempt||!p.revision||p.revision<=state_.revision||
     p.round<state_.round||(p.round==state_.round&&p.attempt<state_.attempt)||
     p.waitDs>6000||p.answerDs>6000||(p.eligible&~roster_)||
     unsigned(p.mode)>3||unsigned(p.falseStart)>2)return Result::Invalid;
  if(state_.phase==Phase::LinkHold||state_.phase==Phase::Answering||state_.phase==Phase::Paused)return Result::WrongPhase;
  const bool newRound=p.round!=state_.round,newAttempt=newRound||p.attempt!=state_.attempt;
  if(!newAttempt&&p.resetAttempts)return Result::Invalid;
  // New attempt never jumps directly into OPEN. The executor needs an
  // explicit reading boundary, then a fresh acknowledged OPEN policy.
  if(newAttempt&&p.mode==Mode::LiveBuzz)return Result::WrongPhase;
  if(p.mode==Mode::PausedFreeze)return Result::Invalid; // explicit pause action
  const bool keep=p.preserveTimer&&p.mode==Mode::LiveBuzz&&state_.phase==Phase::Open&&!newAttempt;
  if(p.preserveTimer&&!keep)return Result::Invalid;
  if(keep&&p.waitDs!=policy_.waitDs)return Result::Invalid;
  if(state_.phase==Phase::Open&&!keep)return Result::WrongPhase;
  if(p.mode==Mode::LiveBuzz&&state_.phase!=Phase::Reading&&!keep)return Result::WrongPhase;
  if(p.mode==Mode::LiveBuzz&&!(p.eligible&~(blocked_|release_|held_|exhausted(p.attemptLimit))))return Result::NoEligible;
  if(!permitted(now))return Result::JournalFault;
  if(newRound){blocked_=seen_=0;memset(attempts_,0,sizeof(attempts_));}
  else if(newAttempt&&p.resetAttempts)memset(attempts_,0,sizeof(attempts_));
  if(newAttempt||p.mode==Mode::ArmedReading){queued_=0;memset(queueFacts_,0,sizeof(queueFacts_));}
  policy_=p;state_.round=p.round;state_.attempt=p.attempt;state_.revision=p.revision;
  actor_=255;boundary_=now;release_|=held_;
  state_.phase=p.mode==Mode::LiveBuzz?Phase::Open:p.mode==Mode::ArmedReading?Phase::Reading:Phase::Idle;
  if(!keep){timer_=Timer();if(state_.phase==Phase::Open)timer_.start(p.waitDs,now);}
  emit(FactType::PolicyApplied,now);return Result::Applied;
 }
 // Input source is provenance, not an asserted synchronized physical time.
 // Caller supplies normalized debounced contacts in timeline order.
 void contact(unsigned team,bool down,uint32_t at,Source source){
  if(team>=32||!(roster_&(1u<<team))||(source!=Source::WiredEdge&&source!=Source::ArrivalOrder))return;
  const uint32_t bit=1u<<team;
  if(!down){held_&=~bit;release_&=~bit;return;}
  if(held_&bit)return;
  held_|=bit;
  if(int32_t(at-boundary_)<0){release_|=bit;return;}
  tick(at);
  if(release_&bit||journalFault_||!(policy_.eligible&bit))return;
  if(state_.phase==Phase::Reading&&policy_.falseStart!=FalseStart::Ignore&&!(seen_&bit)){
   if(!permitted(at))return;
   seen_|=bit;if(policy_.falseStart==FalseStart::BlockRound)blocked_|=bit;
   emit(FactType::FalseStart,at,uint8_t(team),source);return;
  }
  if(!(effective()&bit))return;
  if(state_.phase==Phase::Open){
   if(!permitted(at))return;
   if(attempts_[team]!=255)++attempts_[team];
   actor_=uint8_t(team);state_.phase=Phase::Answering;timer_.start(policy_.answerDs,at);
   emit(FactType::BuzzCaptured,at,actor_,source);return;
  }
  if(state_.phase==Phase::Answering&&policy_.queue&&actor_!=team&&!(queued_&bit)){
   if(!permitted(at))return;
   queued_|=bit;emit(FactType::QueuedAdded,at,uint8_t(team),source);queueFacts_[team]=facts_.head();
  }
 }
 void tick(uint32_t now){
  if(!running()||timer_.kind!=TimerKind::Finite||timer_.left(now))return;
  if(!permitted(now))return;
  timer_.freeze(now);state_.phase=state_.phase==Phase::Open?Phase::Idle:Phase::Expired;
  emit(FactType::TimerExpired,now,actor_);
 }
 Result pause(const Context& expected,uint32_t now){
  if(!expected.same(state_))return Result::Stale;
  if(!running()&&state_.phase!=Phase::Reading)return Result::WrongPhase;
  tick(now);if(!expected.same(state_))return Result::Stale;
  if(!permitted(now))return Result::JournalFault;
  beforePause_=state_.phase;if(running())timer_.freeze(now);
  state_.phase=Phase::Paused;release_|=held_;emit(FactType::ActionApplied,now,255,Source::System,ManagedRegistry::ActionPause);return Result::Applied;
 }
 Result resume(const Context& expected,uint32_t now){
  if(!expected.same(state_))return Result::Stale;
  if(state_.phase!=Phase::Paused||journalFault_)return Result::WrongPhase;
  if(!permitted(now))return Result::JournalFault;
  state_.phase=beforePause_;timer_.anchor=now;boundary_=now;release_|=held_;
  emit(FactType::ActionApplied,now,255,Source::System,ManagedRegistry::ActionResume);return Result::Applied;
 }
 Result closeAttempt(const Context& expected,uint32_t now,uint32_t action=ManagedRegistry::ActionClose){
  tick(now);
  if(!expected.same(state_))return Result::Stale;
  if(state_.phase!=Phase::Answering&&state_.phase!=Phase::Expired&&state_.phase!=Phase::Open&&state_.phase!=Phase::Reading)return Result::WrongPhase;
  if(!permitted(now))return Result::JournalFault;
  if(running())timer_.freeze(now);
  state_.phase=Phase::Idle;release_|=held_;emit(FactType::ActionApplied,now,actor_,Source::System,action);
  return Result::Applied;
 }
 Result addTime(const Context& expected,uint32_t now,uint32_t ms){
  tick(now);
  if(!expected.same(state_))return Result::Stale;
  if((!running()&&state_.phase!=Phase::Paused)||timer_.kind!=TimerKind::Finite)return Result::WrongPhase;
  const auto left=remainingMs(now);
  if(!ms||ms>600000-left)return Result::Invalid;
  if(!permitted(now))return Result::JournalFault;
  timer_.remaining=left+ms;timer_.anchor=now;
  emit(FactType::ActionApplied,now,actor_,Source::System,ManagedRegistry::ActionAddTime);
  return Result::Applied;
 }
 Result manualCapture(const Context& expected,uint32_t now,unsigned team){
  tick(now);
  if(!expected.same(state_))return Result::Stale;
  if(state_.phase!=Phase::Open)return Result::WrongPhase;
  if(team>=32||!(effective()&(1u<<team)))return Result::NoEligible;
  if(!permitted(now))return Result::JournalFault;
  if(attempts_[team]!=255)++attempts_[team];
  actor_=uint8_t(team);state_.phase=Phase::Answering;timer_.start(policy_.answerDs,now);
  emit(FactType::BuzzCaptured,now,actor_,Source::Manual);return Result::Applied;
 }
 Result promote(const Context& expected,uint32_t now,unsigned team,uint32_t fact,uint32_t nextAttempt){
  if(!expected.same(state_))return Result::Stale;
  if(state_.phase!=Phase::Idle||actor_==255)return Result::WrongPhase;
  if(!nextAttempt||nextAttempt<=state_.attempt||!fact||team>=32)return Result::Invalid;
  const uint32_t bit=1u<<team;
  if(!(queued_&bit)||queueFacts_[team]!=fact||!((policy_.eligible&roster_&~(blocked_|exhausted(policy_.attemptLimit)))&bit))return Result::NoEligible;
  if(!permitted(now))return Result::JournalFault;
  queued_&=~bit;queueFacts_[team]=0;state_.attempt=nextAttempt;policy_.attempt=nextAttempt;
  if(attempts_[team]!=255)++attempts_[team];
  actor_=uint8_t(team);state_.phase=Phase::Answering;timer_.start(policy_.answerDs,now);
  emit(FactType::BuzzCaptured,now,actor_,Source::QueuedPromotion,fact);return Result::Applied;
 }
 Result clearFalseStart(const Context& expected,uint32_t now,unsigned team){
  if(!expected.same(state_))return Result::Stale;
  if(state_.phase!=Phase::Reading&&state_.phase!=Phase::Idle)return Result::WrongPhase;
  if(team>=32||!(blocked_&(1u<<team)))return Result::Invalid;
  if(!permitted(now))return Result::JournalFault;
  blocked_&=~(1u<<team);seen_&=~(1u<<team);release_|=held_;
  emit(FactType::ActionApplied,now,uint8_t(team),Source::Manual,ManagedRegistry::ActionClearFalseStart);
  return Result::Applied;
 }
 void linkLost(uint32_t now){
  if(state_.phase==Phase::LinkHold)return;
  if(!permitted(now))return;
  holdWithoutFact(now);emit(FactType::LinkHold,now);
 }
 void rxOverflow(uint32_t now){
  if(state_.phase==Phase::LinkHold)return;
  if(!permitted(now))return;
  holdWithoutFact(now);emit(FactType::RxOverflowCancel,now);
 }
 // Deliberately no automatic resume of HOLD; requires K08 reconcile.
};
}
