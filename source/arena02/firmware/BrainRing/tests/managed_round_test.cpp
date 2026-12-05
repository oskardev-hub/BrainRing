#include "../src/runtime/ManagedRound.h"
#include <cassert>
#include <cstdio>
using namespace ManagedRound;
static ManagedLease::Identity owner(){ManagedLease::Identity i;i.master=99;i.epoch=2;return i;}
template<unsigned N> static Policy next(Core<N>& c,Mode mode,uint32_t mask,uint32_t round=1,uint32_t attempt=1){
 Policy p;p.expected=c.context();p.round=round;p.attempt=attempt;p.revision=p.expected.revision+1;
 p.mode=mode;p.eligible=mask;p.waitDs=300;p.answerDs=50;p.attemptLimit=1;p.queue=true;p.falseStart=FalseStart::BlockRound;return p;
}
int main(){
 Core<> c(7,owner(),0x80000007u);
 // Contact held across opening must not capture; false starts remain blocked.
 c.contact(2,true,10,Source::WiredEdge);
 auto p=next(c,Mode::ArmedReading,0x80000007u);assert(c.apply(p,20)==Result::Applied);
 c.contact(0,true,30,Source::ArrivalOrder);assert(c.blocked()==1);
 c.contact(0,false,31,Source::ArrivalOrder);
 auto invalid=next(c,Mode::LiveBuzz,1);assert(c.apply(invalid,40)==Result::NoEligible);
 assert(c.context().phase==Phase::Reading);
 p=next(c,Mode::LiveBuzz,0x80000007u);assert(c.apply(p,50)==Result::Applied);
 assert(c.effective()==0x80000002u);
 assert(c.apply(p,51)==Result::Stale);assert(c.timer().left(100)==29950);
 // Same round update must not restart time or clear the hardware mask.
 p=next(c,Mode::LiveBuzz,0x80000007u);p.preserveTimer=true;
 assert(c.apply(p,150)==Result::Applied);assert(c.timer().left(150)==29900&&c.blocked()==1);
 c.contact(0,true,160,Source::WiredEdge);assert(c.context().phase==Phase::Open);
 c.contact(2,true,161,Source::WiredEdge);assert(c.context().phase==Phase::Open);
 c.contact(1,true,162,Source::ArrivalOrder);assert(c.actor()==1&&c.context().phase==Phase::Answering);
 c.contact(31,true,170,Source::ArrivalOrder);assert(c.queued()==0x80000000u);
 const uint32_t queuedFact=c.queuedFact(31);Fact q;
 assert(c.facts().read(queuedFact,q)&&q.type==FactType::QueuedAdded&&q.actor==31);
 auto stale=p;p=next(c,Mode::LiveBuzz,0x80000007u);assert(c.apply(stale,180)==Result::Stale);
 assert(c.apply(p,180)==Result::WrongPhase);
 auto before=c.context();assert(c.pause(before,1162)==Result::Applied);assert(c.timer().remaining==4000);
 c.tick(30000);assert(c.remainingMs(30000)==4000&&c.timer().remaining==4000&&c.actor()==1&&c.queuedFact(31)==queuedFact);
 assert(c.resume(c.context(),31000)==Result::Applied);
 assert(c.pause(before,31001)==Result::Stale); // same phase, old state revision
 c.tick(34999);assert(c.context().phase==Phase::Answering);
 c.tick(35000);assert(c.context().phase==Phase::Expired);
 assert(c.closeAttempt(c.context(),35001)==Result::Applied);
 // No implicit scoring or next winner. Attempts retained unless explicitly
 // reset at a new attempt; hardware false-start block retained in round.
 p=next(c,Mode::ArmedReading,0x80000007u,1,2);assert(c.apply(p,35002)==Result::Applied);
 assert(!(c.effective()&2)&&c.blocked()==1&&c.queued()==0);
 c.contact(0,false,35003,Source::WiredEdge);c.contact(1,false,35003,Source::ArrivalOrder);
 c.contact(2,false,35003,Source::WiredEdge);c.contact(31,false,35003,Source::ArrivalOrder);
 p=next(c,Mode::ArmedReading,0x80000007u,1,3);p.resetAttempts=true;assert(c.apply(p,35004)==Result::Applied);
 assert(c.effective()==0x80000006u);
 p=next(c,Mode::ArmedReading,0x80000007u,2,1);assert(c.apply(p,35005)==Result::Applied);assert(c.blocked()==0);
 // Unlimited OPEN is not a permanent lock after link loss.
 p=next(c,Mode::LiveBuzz,0x80000007u,2,1);p.waitDs=0;assert(c.apply(p,35006)==Result::Applied);
 assert(c.timer().kind==TimerKind::Unlimited);c.linkLost(35007);c.contact(0,true,35008,Source::ArrivalOrder);
 assert(c.context().phase==Phase::LinkHold&&c.actor()==255);
 assert(c.resume(c.context(),35009)==Result::WrongPhase);
 // Replay: ACK cannot cross unsent/lost range, stale scope can't retire facts.
 const auto head=c.facts().head();assert(head>10);
 auto wrong=owner();wrong.epoch++;assert(!c.ack(7,wrong,head));assert(!c.ack(8,owner(),head));
 assert(!c.ack(7,owner(),head+1));assert(c.ack(7,owner(),2));
 assert(!c.facts().read(2,q));assert(c.facts().read(3,q)&&q.seq==3);assert(!c.ack(7,owner(),1));
 assert(c.ack(7,owner(),head));
 // Exactly full ring cannot allow an unrecorded capture.
 Core<2> b(7,owner(),3);auto bp=next(b,Mode::ArmedReading,3);assert(b.apply(bp,0)==Result::Applied);
 bp=next(b,Mode::LiveBuzz,3);assert(b.apply(bp,10)==Result::Applied);
 b.contact(1,true,11,Source::WiredEdge);assert(b.fault()&&b.context().phase==Phase::LinkHold&&b.actor()==255);
 assert(b.facts().lostFrom()==3&&b.facts().lostTo()==3&&!b.facts().read(3,q));
 assert(!b.ack(7,owner(),3)&&b.ack(7,owner(),2)&&!b.ack(7,owner(),3));
 // Wrap-safe timer, exact expiry beats simultaneous contact.
 Core<> wrap(7,owner(),3);bp=next(wrap,Mode::ArmedReading,3);assert(wrap.apply(bp,UINT32_MAX-200)==Result::Applied);
 bp=next(wrap,Mode::LiveBuzz,3);bp.waitDs=2;assert(wrap.apply(bp,UINT32_MAX-100)==Result::Applied);
 wrap.contact(0,true,99,Source::WiredEdge);assert(wrap.context().phase==Phase::Idle&&wrap.actor()==255);
 // Delayed pre-OPEN contact is never promoted after boundary.
 Core<> delayed(7,owner(),3);bp=next(delayed,Mode::ArmedReading,3);assert(delayed.apply(bp,100)==Result::Applied);
 bp=next(delayed,Mode::LiveBuzz,3);assert(delayed.apply(bp,200)==Result::Applied);
 delayed.contact(0,true,199,Source::ArrivalOrder);assert(delayed.context().phase==Phase::Open);
 delayed.contact(0,false,201,Source::ArrivalOrder);delayed.contact(0,true,202,Source::ArrivalOrder);
 assert(delayed.context().phase==Phase::Answering);
 // Additional ShowAction invariants: unblock is explicit, held release
 // fence remains; manual and promotion preserve source provenance.
 Core<> actions(7,owner(),7);
 bp=next(actions,Mode::ArmedReading,7);assert(actions.apply(bp,0)==Result::Applied);
 actions.contact(0,true,10,Source::WiredEdge);
 auto blockedContext=actions.context();
 assert(actions.clearFalseStart(blockedContext,11,0)==Result::Applied);
 assert(!(actions.effective()&1));
 assert(actions.clearFalseStart(blockedContext,12,0)==Result::Stale);
 actions.contact(0,false,13,Source::WiredEdge);assert(actions.effective()&1);
 bp=next(actions,Mode::LiveBuzz,7);assert(actions.apply(bp,20)==Result::Applied);
 assert(actions.addTime(actions.context(),21,600001)==Result::Invalid);
 assert(actions.addTime(actions.context(),21,0)==Result::Invalid);
 assert(actions.addTime(actions.context(),30,1000)==Result::Applied);
 assert(actions.remainingMs(30)==30990);
 assert(actions.manualCapture(actions.context(),31,31)==Result::NoEligible);
 assert(actions.manualCapture(actions.context(),32,1)==Result::Applied);
 assert(actions.facts().read(actions.facts().head(),q)&&q.source==Source::Manual);
 actions.contact(2,true,33,Source::ArrivalOrder);
 auto queued=actions.queuedFact(2);assert(queued);
 assert(actions.closeAttempt(actions.context(),34,ManagedRegistry::ActionWrong)==Result::Applied);
 assert(actions.promote(actions.context(),35,2,queued+1,2)==Result::NoEligible);
 assert(actions.promote(actions.context(),35,2,queued,1)==Result::Invalid);
 assert(actions.promote(actions.context(),35,2,queued,2)==Result::Applied);
 assert(actions.facts().read(actions.facts().head(),q)&&q.source==Source::QueuedPromotion&&q.aux==queued);
 assert(actions.actor()==2&&actions.context().attempt==2);
 actions.linkLost(36);
 assert(actions.addTime(actions.context(),37,100)==Result::WrongPhase);
 assert(actions.manualCapture(actions.context(),37,0)==Result::WrongPhase);
 printf("PASS managed round + fact replay: atomic policy, mask, stale, time, queue, HOLD, overflow and wrap; core=%zu bytes\n",sizeof(c));
}
