#include "RuntimeContext.h"
namespace BrainRingRuntime {
namespace {
bool namesPending[ControllerCore::TEAMS]={};
uint8_t nameAt=0,nameTeam=255,cursor=0;char nameCopy[97]={};
uint32_t sentAt=0,lastEpoch=0;
}
void invalidateTeamNames(){nameTeam=255;nameAt=0;cursor=0;for(unsigned i=0;i<ControllerCore::TEAMS;i++)namesPending[i]=i<core.teamCount;}
void requestTeamInfo(uint8_t i){xSemaphoreTake(lock,portMAX_DELAY);if(i<core.teamCount)namesPending[i]=true;xSemaphoreGive(lock);}
void teamRuntime(uint32_t now){
 if(uint32_t(now-sentAt)<100)return;
 uint8_t p[20]={};unsigned take=0,n=0;bool naming=false;uint32_t revision=0;
 xSemaphoreTake(lock,portMAX_DELAY);
 if(!connected||!statusSubscribed||!core.remoteEnabled||!tx||core.dirty||pendingAck){xSemaphoreGive(lock);return;}
 revision=core.generation;
 if(blePeer.epoch!=lastEpoch){lastEpoch=blePeer.epoch;nameAt=0;nameTeam=255;for(unsigned i=0;i<ControllerCore::TEAMS;i++)namesPending[i]=i<core.teamCount;}
 if(nameTeam>=core.teamCount){nameTeam=255;nameAt=0;}
 if(nameTeam!=255){
  naming=true;n=strnlen(nameCopy,96);take=n>nameAt?n-nameAt:0;if(take>12)take=12;
  p[0]=0x71;p[1]=4;p[2]=nameTeam;p[3]=nameAt;p[4]=n;memcpy(p+5,nameCopy+nameAt,take);
 }else{
  unsigned i=cursor%core.teamCount;p[0]=0x70;p[1]=4;p[2]=i;p[3]=core.teamCount;
  bool queued=false;p[6]=255;for(unsigned j=0;j<core.queueCount;j++)if(core.queue[j]==i){queued=true;p[6]=j;break;}
  p[4]=(core.activeMask&(1u<<i)?1:0)|(core.eligible(i)?2:0)|(queued?4:0)|(core.leadingTeams()&(1u<<i)?8:0);
  const uint16_t score=uint16_t(ControllerCore::legacyScore(core.scores[i]));
  p[5]=core.attempts[i];p[7]=score;p[8]=score>>8;p[9]=core.colors[i]>>16;p[10]=core.colors[i]>>8;p[11]=core.colors[i];p[12]=core.live.roundToken;p[13]=core.live.phase;
  ScoreJournal::put(p+14,uint32_t(core.scores[i]),4);p[18]=1;
 }
 xSemaphoreGive(lock);
 ControllerCore::checksum(p);if(!notifyFrame(p,20))return;sentAt=now;
 xSemaphoreTake(lock,portMAX_DELAY);
 if(revision!=core.generation){xSemaphoreGive(lock);return;}
 if(naming){nameAt+=take;if(nameAt>=n){nameTeam=255;nameAt=0;}}
 else{++cursor;unsigned i=p[2];if(namesPending[i]){namesPending[i]=false;nameTeam=i;nameAt=0;memcpy(nameCopy,core.teamNames[i],97);}}
 xSemaphoreGive(lock);
}
}
