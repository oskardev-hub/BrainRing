#pragma once
#include <stdint.h>
// Stable 16-slot sound protocol; teams above four share four cyclic cues.
namespace SoundCueRouting {
// Connection and automatic mode-management must stay silent. Keep all stable
// sound slots and user clips; an explicit sound preview remains an explicit action.
inline bool automaticAudible(uint8_t event){return (event>0&&event<12)||event==14;}
inline int sceneEvent(uint8_t scene, uint8_t team) {
  switch(scene){
  case 0:return 0;
  case 1:return 1;
  case 2:return team ? 2 + (team - 1) % 4 : -1;
  case 3:return 6;
  case 4:return 7;
  case 6:return 8;
  case 8:return 9;
  case 9:return 10;
  case 7:return 11;
  default:return -1;
  }
}

struct Observer {
 int lastMode=-1,visibleScene=-1,baseScene=-1,baseTeam=-1;
 uint32_t visibleKey=0,baseKey=0;
 uint8_t baseRound=0;
 bool verdictSeen=false;int verdictScene=-1;uint8_t verdictRound=0;
 int observe(uint8_t scene,uint8_t team,uint8_t phase,uint8_t round,uint32_t key,bool lamp){
  if(lastMode!=int(lamp)){
   bool first=lastMode<0;lastMode=lamp;visibleScene=-1;baseScene=-1;baseTeam=-1;verdictSeen=false;
   if(lamp)return -1;
   if(!first){visibleScene=scene;visibleKey=key;if(scene==0||scene==1||scene==2||scene==6||scene==7){baseScene=scene;baseTeam=(scene==2||scene==6)?team:0;baseRound=round;baseKey=key;}return -1;}
  }
  if(lamp)return -1;
  if(visibleScene==scene&&visibleKey==key)return -1;
  visibleScene=scene;visibleKey=key;
  const bool base=scene==0||scene==1||scene==2||scene==6||scene==7;
  if(base){
   int who=scene==2||scene==6?team:0;
   // generation also changes for names, lighting profiles and timer tuning.
   // Only a new game context may replay a persistent reading/open/answer cue.
   bool duplicate=baseScene==scene&&baseTeam==who&&baseRound==round;
   baseScene=scene;baseTeam=who;baseRound=round;baseKey=key;verdictSeen=false;
   return duplicate?-1:sceneEvent(scene,team);
  }
  // A correct/wrong/no-answer overlay may stay as the underlying phase-4
  // display after the animation expires. This is not a second verdict.
  if(scene==3||scene==4||scene==9){
   bool duplicate=phase==4&&verdictSeen&&verdictScene==scene&&verdictRound==round;
   verdictSeen=true;verdictScene=scene;verdictRound=round;
   if(duplicate)return -1;
   // A second attempt can begin under the verdict overlay before its expiry.
   // Invalidate the previous base cue even if the same team answers again.
   baseScene=-1;
  }
  return sceneEvent(scene,team);
 }
};
}
