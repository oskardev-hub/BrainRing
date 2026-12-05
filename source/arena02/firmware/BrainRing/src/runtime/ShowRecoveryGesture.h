#pragma once
#include <stdint.h>

// Local service confirmation on the on-board, pulled-up BOOT input. Do not
// depend on the external HOST GPIO (which may be disconnected/floating in
// radio mode). First hold and release arms a bounded confirmation window;
// a second fresh hold and release commits. Only sampled GPIO, never RF/BLE.
class ShowRecoveryGesture {
 enum Phase:uint8_t { WaitClear, Ready, FirstHold, FirstRelease, Armed, SecondHold, SecondRelease };
 Phase phase_=WaitClear;
 uint32_t since_=0,last_=0,window_=0;
 bool tracking_=false,seen_=false;
 void enter(Phase p,uint32_t now){phase_=p;since_=now;tracking_=false;}
 public:
 static constexpr uint32_t ReleaseMs=60, FirstHoldMs=5000, SecondHoldMs=2000,
   MaxGapMs=250, ConfirmMs=15000, MaxFirstReleaseMs=10000;
 void reset(){phase_=WaitClear;tracking_=seen_=false;}
 bool confirmed()const{return phase_==FirstRelease||phase_==Armed||phase_==SecondHold||phase_==SecondRelease;}
 bool sample(uint32_t now,bool allowed,bool down){
  if(!allowed){reset();return false;}
  if(seen_&&uint32_t(now-last_)>MaxGapMs)reset();
  seen_=true;last_=now;
  if((phase_==Armed||phase_==SecondHold||phase_==SecondRelease)&&
      uint32_t(now-window_)>=ConfirmMs){reset();return false;}
  switch(phase_){
   case WaitClear:
    if(down){tracking_=false;break;}
    if(!tracking_){tracking_=true;since_=now;}
    else if(uint32_t(now-since_)>=ReleaseMs)enter(Ready,now);
    break;
   case Ready:
    if(down)enter(FirstHold,now);
    break;
   case FirstHold:
    if(!down){reset();break;}
    if(uint32_t(now-since_)>=FirstHoldMs)enter(FirstRelease,now);
    break;
   case FirstRelease:
    // Keep the indication visible for a bounded time, including the
    // first release debounce. A long held input cannot confirm both steps.
    if(uint32_t(now-since_)>=MaxFirstReleaseMs){reset();break;}
    if(down){tracking_=false;break;}
    if(!tracking_){tracking_=true;window_=now;}
    else if(uint32_t(now-window_)>=ReleaseMs){window_=now;enter(Armed,now);}
    break;
   case Armed:
    if(down)enter(SecondHold,now);
    break;
   case SecondHold:
    if(!down){reset();break;}
    if(uint32_t(now-since_)>=SecondHoldMs)enter(SecondRelease,now);
    break;
   case SecondRelease:
    if(down){
      // After a release edge any bounce cancels rather than authorizing.
      if(tracking_)reset();
      break;
    }
    if(!tracking_){tracking_=true;since_=now;}
    else if(uint32_t(now-since_)>=ReleaseMs){reset();return true;}
    break;
  }
  return false;
 }
};
