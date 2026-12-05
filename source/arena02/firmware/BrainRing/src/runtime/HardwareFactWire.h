#pragma once
#include "ManagedWire.h"
#include "HardwareFacts.h"
namespace ManagedRound {
static_assert(ManagedRegistry::HardwareFactSize<=ManagedRegistry::MinMtu-3,"fact frame must fit mutation MTU");
// The existing dedicated V2 framing; never use the legacy RX lane.
inline bool encodeFact(uint64_t boot,ManagedLease::Identity lease,const Fact& f,
                       uint8_t (&p)[ManagedRegistry::HardwareFactSize]){
 using namespace ManagedRegistry;
 if(!boot||!lease.master||!lease.epoch||!f.seq||f.stateRevision!=f.seq||
    (!(f.round&&f.attempt&&f.revision)&&(f.round||f.attempt||f.revision||(f.type!=FactType::LinkHold&&f.type!=FactType::RxOverflowCancel)))||
    f.remainingMs>600000||uint8_t(f.type)<uint8_t(FactType::BuzzCaptured)||uint8_t(f.type)>uint8_t(FactType::ActionApplied)||
    uint8_t(f.source)>uint8_t(Source::QueuedPromotion)||(f.actor>31&&f.actor!=255)||
    !(f.phase==0||f.phase==1||f.phase==2||f.phase==3||f.phase==5||f.phase==6||f.phase==8))return false;
 ManagedWire::header(p,HardwareFactOp,HardwareFactSize);
 ManagedLease::put(p+HardwareFactBootOffset,boot,8);
 ManagedLease::put(p+HardwareFactMasterOffset,lease.master,8);
 ManagedLease::put(p+HardwareFactEpochOffset,lease.epoch,4);
 ManagedLease::put(p+HardwareFactEventSeqOffset,f.seq,4);
 ManagedLease::put(p+HardwareFactRoundOffset,f.round,4);
 ManagedLease::put(p+HardwareFactAttemptOffset,f.attempt,4);
 ManagedLease::put(p+HardwareFactRevisionOffset,f.revision,4);
 ManagedLease::put(p+HardwareFactStateRevisionOffset,f.stateRevision,4);
 ManagedLease::put(p+HardwareFactAtOffset,f.at,4);
 ManagedLease::put(p+HardwareFactRemainingMsOffset,f.remainingMs,4);
 ManagedLease::put(p+HardwareFactAuxOffset,f.aux,4);
 p[HardwareFactTypeOffset]=uint8_t(f.type);p[HardwareFactSourceOffset]=uint8_t(f.source);
 p[HardwareFactActorOffset]=f.actor;p[HardwareFactPhaseOffset]=f.phase;
 ManagedWire::seal(p,HardwareFactSize);return true;
}
}
