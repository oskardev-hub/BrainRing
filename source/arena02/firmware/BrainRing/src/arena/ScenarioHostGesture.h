#pragma once
#include "ScenarioEngine.h"

namespace Scenario {
// Physical intent is bound at DOWN, not reinterpreted against whichever
// question happens to be visible at UP. The one safe intermediate transition
// is this answer's clock expiring while the host is already judging it.
struct HostGesture {
  enum Intent : uint8_t { None, Tap, Hold };
  bool down=false,fired=false,expired=false,acceptedValid=false,guardValid=false;
  uint32_t since=0,session=0,revision=0,coreRevision=0,acceptedAt=0,guardAt=0,guardSession=0;
  uint16_t round=0;
  int16_t question=-1,guardQuestion=-1;
  int8_t player=-1;
  uint8_t phase=Idle;
  static constexpr uint32_t DebounceMs=250,NextQuestionGuardMs=1500;

  void cancel(){down=fired=false;}
  bool begin(const Game &g,const ControllerCore &c,uint32_t now) {
    if(down)return false;
    if(g.state!=Running||g.paused||!active(g))return false;
    if(acceptedValid){const uint32_t age=now-acceptedAt;if(age>=0x80000000u||age<DebounceMs)return false;}
    if(guardValid){const uint32_t age=now-guardAt;
      if(g.sessionId!=guardSession||age>=NextQuestionGuardMs)guardValid=false;
      else if(g.phase==Resolved||g.phase==Idle||g.q!=guardQuestion)return false;
    }
    down=true;fired=false;since=now;session=g.sessionId;question=g.q;player=g.player;phase=g.phase;
    revision=g.rev;coreRevision=c.generation;round=c.inputRound;expired=g.answerExpired;return true;
  }
  bool sameContext(const Game &g,const ControllerCore &c) {
    if(!down||g.state!=Running||g.paused||g.sessionId!=session||g.q!=question||g.player!=player||
      g.phase!=phase||c.inputRound!=round)return false;
    if(g.rev==revision&&c.generation==coreRevision)return g.answerExpired==expired;
    uint32_t nextRevision=revision+1;if(!nextRevision)++nextRevision;
    if(phase==Answer&&!expired&&g.answerExpired&&g.rev==nextRevision&&c.generation==uint32_t(coreRevision+1)){
      revision=g.rev;coreRevision=c.generation;expired=true;return true;
    }
    return false;
  }
  Intent poll(const Game &g,const ControllerCore &c,uint32_t now) {
    if(!down||fired)return None;
    if(uint32_t(now-since)>=0x80000000u||!sameContext(g,c)){cancel();return None;}
    const uint32_t duration=phase==Answer?1000u:3000u;
    if(uint32_t(now-since)<duration)return None;
    fired=true;
    // A Reading hold has no hidden finish/restart/skip meaning. Consume its
    // release so a long accidental press cannot become a short Open instead.
    return phase==Answer||phase==Open?Hold:None;
  }
  Intent release(const Game &g,const ControllerCore &c,uint32_t now) {
    if(!down)return None;
    const Intent held=poll(g,c,now);
    if(held!=None){down=false;return held;}
    if(!down||fired){down=false;return None;}
    down=false;return Tap;
  }
  void accepted(const Game &after,uint32_t now,uint8_t beforePhase) {
    acceptedAt=now;acceptedValid=true;
    if(after.state==Running&&after.phase==Resolved&&(beforePhase==Answer||beforePhase==Open)){
      guardAt=now;guardSession=after.sessionId;guardQuestion=after.q;guardValid=true;
    }
  }
};
} // namespace Scenario
