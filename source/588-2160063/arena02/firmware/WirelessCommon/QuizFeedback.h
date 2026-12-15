#pragma once
#include "ButtonEffects.h"
namespace BrainRadio {
// Feedback bits: blocked=2, answering=4, negative cue=8, queued=16,
// false start seen=32, correct cue=64. No packet-size change.
template<class Core> uint8_t quizFeedback(const Core& c,uint8_t role,uint32_t now){
 if(role>=c.teamCount)return 0;
 bool game=!c.lamp.mode&&c.live.phase!=7;
 uint8_t f=0;
 if(game){
  if(!c.eligible(role))f|=2;
  if(c.live.team==role+1&&c.live.phase==3)f|=4;
  // Bit 32 survives OPEN / ANSWERING for teams actually blocked by a
  // false start, not teams blocked by ordinary wrong-answer rules.
  if((c.falseStartBlockedMask&(1u<<role))||
     (c.live.phase==0&&c.falseStartPoint&&c.eligible(role)&&(c.falseStartSeenMask&(1u<<role))))f|=32;
  for(int i=0;i<c.queueCount;i++)if(c.queue[i]==role)f|=16;
 }
 // A final answer may enter results immediately; its one-shot verdict survives.
 if(!c.lamp.mode&&c.cueActive&&c.cueTeam==role&&uint32_t(now-c.cueAt)<900){
  if(c.cueScene==3)f|=64;
  if(c.cueScene==4)f|=8;
 }
 return f;
}
struct QuizFeedbackLight {
 static constexpr uint32_t falseStartDuration=1500, falseStartStep=100;
 uint8_t lastCue=0,cue=0;bool sawFalseStart=false,lockedFalseStart=false,localFalseStart=false;uint32_t cueAt=0,answerAt=0;bool wasAnswering=false;uint8_t lastWinner=0;
 bool falseStartFrame(uint32_t now,uint32_t color,uint32_t* pixels,unsigned count)const{
  if(!falseStartActive(now)||!count)return false;
  unsigned period=count>1?2*(count-1):1,step=((now-cueAt)/falseStartStep)%period;
  unsigned index=step<count?step:period-step;
  for(unsigned i=0;i<count;i++)pixels[i]=i==index?color:0;
  return true;
 }
 bool falseStartActive(uint32_t now)const{return cue==32&&(lockedFalseStart||uint32_t(now-cueAt)<falseStartDuration);}
 // Called once per matching acknowledged DOWN in reading phase, even when
 // the controller has no false-start penalty enabled.
 void acknowledgeEarlyPress(uint32_t now){if(!lockedFalseStart){cue=32;cueAt=now;localFalseStart=true;}}
 void reset(){lastCue=cue=0;wasAnswering=false;lastWinner=0;sawFalseStart=lockedFalseStart=localFalseStart=false;}
 uint32_t render(uint32_t now,uint32_t rgb,bool quiz,uint8_t flags,const ButtonOptions& o,bool action,uint32_t actionAt,const ButtonEffects* effects=nullptr,uint8_t phase=0,uint8_t winner=0,uint32_t* pixels=nullptr,unsigned count=0){
  bool custom=effects&&effects->enabled;
  ButtonOptions pressed=custom?effects->display(o,ButtonEffects::PRESSED):o;
  uint8_t current=flags&72;
  const bool blocked=quiz&&(flags&34)==34;
  const bool falseStart=quiz&&(flags&32)&&(phase==0||blocked);
  if(lockedFalseStart&&!blocked){if(cue==32)cue=0;localFalseStart=false;}
  if(blocked&&!lockedFalseStart){if(cue!=32)cueAt=now;cue=32;localFalseStart=false;}
  else if(!blocked&&falseStart&&!sawFalseStart){if(cue!=32||!localFalseStart)cueAt=now;cue=32;}
  else if(!blocked&&current&&current!=lastCue&&!(falseStart&&(current&8))){cue=current;cueAt=now;localFalseStart=false;}
  lockedFalseStart=blocked;sawFalseStart=falseStart;lastCue=current;
  if(!quiz&&!current){cue=0;localFalseStart=false;}
  if(cue==32&&!blocked&&phase!=0){cue=0;localFalseStart=false;}
  if(cue==32&&!blocked&&!falseStart&&!localFalseStart)cue=0;
  bool answering=quiz&&(flags&4);
  if(answering&&(!wasAnswering||winner!=lastWinner))answerAt=now;
  lastWinner=winner;
  wasAnswering=answering;
  uint32_t age=now-cueAt;
  if(falseStartActive(now))return pressed.frame(now,0xff0000,1,0,pixels,count);
  if(cue&&cue!=32&&age<900)return pressed.frame(now,(cue&64)?0x00ff00:0xff0000,(age%300<150)?1:0,0,pixels,count);
  cue=0;localFalseStart=false;
  if(answering)return pressed.frame(now-answerAt,rgb,custom?effects->effect(ButtonEffects::PRESSED):3,now-answerAt,pixels,count);
  if(custom&&!(quiz&&(flags&2))) {
    bool active=action&&uint32_t(now-actionAt)<effects->duration(ButtonEffects::PRESSED);
    ButtonEffects::Stage stage=active?ButtonEffects::PRESSED:(quiz&&phase==2?ButtonEffects::WAITING:ButtonEffects::READING);
    ButtonOptions display=effects->display(o,stage);
    uint32_t elapsed=active?uint32_t(now-actionAt):now%effects->duration(stage);
    return display.frame(active?elapsed:now,rgb,effects->effect(stage),elapsed,pixels,count);
  }
  bool ineligible=quiz&&(flags&2);
  uint8_t fx=ineligible?o.p[3]:(action&&uint32_t(now-actionAt)<o.p[6]*100u)?o.p[2]:o.p[1];
  if(ineligible)rgb=(uint32_t(o.p[10])<<16)|(uint32_t(o.p[11])<<8)|o.p[12];
  return o.frame((!ineligible&&action&&uint32_t(now-actionAt)<o.p[6]*100u)?uint32_t(now-actionAt):now,rgb,fx,(ineligible||fx==o.p[1])?now%(o.p[6]*100u):uint32_t(now-actionAt),pixels,count);
 }
};
}
