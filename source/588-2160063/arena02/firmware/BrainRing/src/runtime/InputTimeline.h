#pragma once
#include "../../../WirelessCommon/RadioProtocol.h"

// A raw wired edge is a candidate until the 30 ms contact debounce resolves.
struct WiredCandidate {
  bool pending=false;
  uint32_t at=0;

  void consider(bool changed,uint32_t timestamp){
    if(changed&&(!pending||int32_t(timestamp-at)<0)){
      pending=true;
      at=timestamp;
    }
  }

  bool precedes(uint32_t timestamp,uint32_t now) const {
    return pending&&int32_t(timestamp-at)>=0&&uint32_t(now-at)<30;
  }
};

struct InputTimeline {
  static constexpr unsigned Capacity=256;
  static constexpr uint8_t WiredTeamBase=128,WiredHost=254;
  BrainRadio::InputEvent items[Capacity];
  unsigned count=0;
  bool overflow=false;

  bool push(BrainRadio::InputEvent event){
    if(overflow)return false;
    if(count==Capacity){overflow=true;return false;}
    unsigned i=count++;
    while(i&&int32_t(event.at-items[i-1].at)<0){
      items[i]=items[i-1];
      --i;
    }
    items[i]=event;
    return true;
  }

  void clear(){count=0;overflow=false;}
  // A full batch cannot be safely applied ahead of unresolved contact debounce.
  // Fail closed on ambiguous ordering, and let the caller cancel host holds.
  bool discardOverflow(){if(!overflow)return false;clear();return true;}
  // Radio presses are ordered by contact time, not by whose packet got through
  // first. A button repeats every 4 ms, so a rival's earlier contact may still
  // be on the air: keep the head of the queue for one short, unnoticeable window.
  static constexpr uint32_t RivalWindowMs=24;
  bool awaitsRivals(uint32_t now) const {
    return count&&items[0].down&&items[0].id<BrainRadio::TEAM_CAPACITY&&
      uint32_t(now-items[0].at)<RivalWindowMs;
  }
  // The clock of an open question must not run past a contact that is in the
  // queue or may still be on the air. The engines themselves refuse a contact
  // made at or after the deadline, so this only delays the closing signal.
  uint32_t clockLimit(const WiredCandidate& candidate,uint32_t now) const {
    uint32_t at=now-RivalWindowMs;
    if(candidate.pending&&int32_t(candidate.at-at)<0)at=candidate.at;
    if(count&&items[0].down&&int32_t(items[0].at-at)<0)at=items[0].at;
    return at;
  }
  bool permitsRemote(const WiredCandidate& candidate,uint32_t now) const {
    return !overflow&&!count&&!candidate.precedes(now,now);
  }

  BrainRadio::InputEvent take(){
    const auto first=items[0];
    --count;
    memmove(items,items+1,count*sizeof(items[0]));
    return first;
  }

  void discardRadio(bool hostOnly=false){
    unsigned kept=0;
    for(unsigned i=0;i<count;i++)
      if(hostOnly?items[i].id!=BrainRadio::HOST_ROLE:items[i].id>=WiredTeamBase)
        items[kept++]=items[i];
    count=kept;
  }

  bool releasesHost() const {
    for(unsigned i=0;i<count;i++)
      if(!items[i].down&&(items[i].id==BrainRadio::HOST_ROLE||items[i].id==WiredHost))
        return true;
    return false;
  }
};

inline bool enabledInputPulse(uint32_t pulses,bool wired,bool radio){
  // TEAM/HOST GPIOs use bits 0..4, BOOT uses bit 5 and radio uses bit 6.
  const uint32_t mask=(wired?31u:0u)|(1u<<5)|(radio?1u<<6:0u);
  return (pulses&mask)!=0;
}
