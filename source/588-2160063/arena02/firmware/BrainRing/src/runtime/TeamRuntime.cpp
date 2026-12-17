#include "RuntimeContext.h"
#include "ScenarioRuntime.h"
namespace BrainRingRuntime {
namespace {
bool namesPending[ControllerCore::TEAMS]={};
uint32_t namesSent[ControllerCore::TEAMS]={};
uint8_t nameAt=0,nameTeam=255,cursor=0;char nameCopy[97]={};
uint32_t sentAt=0,lastEpoch=0;
uint32_t nameHash(const char* name){uint32_t value=2166136261u;for(unsigned i=0;i<96&&name[i];++i)value=(value^uint8_t(name[i]))*16777619u;return value;}
}
void invalidateTeamNames(){nameTeam=255;nameAt=0;cursor=0;for(unsigned i=0;i<ControllerCore::TEAMS;i++)namesPending[i]=i<core.teamCount;}
void requestTeamInfo(uint8_t i){xSemaphoreTake(lock,portMAX_DELAY);if(i<core.teamCount)namesPending[i]=true;xSemaphoreGive(lock);}
void teamRuntime(uint32_t now){
 if(uint32_t(now-sentAt)<100)return;
 uint8_t p[20]={};unsigned take=0,n=0;bool naming=false;uint32_t revision=0;
 xSemaphoreTake(lock,portMAX_DELAY);
 if(!connected||!statusSubscribed||!core.remoteEnabled||!tx||pendingAck){xSemaphoreGive(lock);return;}
 const uint8_t owner=scenarioTeamFlagsLocked();
 // A failed recovery parks phase 7. Switching out of lamp mode can mark
 // the core dirty, but storage must not overwrite the unread checkpoint.
 // Publish the warning even then; all ordinary dirty rows still wait.
 if(core.dirty&&!(owner==TeamRecoveryBlocked&&core.live.phase==7)){xSemaphoreGive(lock);return;}
 revision=core.generation;
 // Do not label a row or name fragment for the previous subscriber with
 // the new phone's epoch if reconnect occurs after releasing the lock.
 const uint32_t epoch=blePeer.epoch;
 if(epoch!=lastEpoch){lastEpoch=epoch;nameAt=0;nameTeam=255;for(unsigned i=0;i<ControllerCore::TEAMS;i++)namesPending[i]=i<core.teamCount;}
 if(nameTeam>=core.teamCount){nameTeam=255;nameAt=0;}
 if(nameTeam!=255){
  // A rename can arrive through another controller while this name is split
  // across notifications. Restart its transfer instead of completing stale
  // bytes or combining two versions of one UTF-8 name.
  if(strcmp(nameCopy,core.teamNames[nameTeam])){memcpy(nameCopy,core.teamNames[nameTeam],97);nameAt=0;}
  naming=true;n=strnlen(nameCopy,96);take=n>nameAt?n-nameAt:0;if(take>12)take=12;
  p[0]=0x71;p[1]=4;p[2]=nameTeam;p[3]=nameAt;p[4]=n;memcpy(p+5,nameCopy+nameAt,take);
 }else{
  unsigned i=cursor%core.teamCount;p[0]=0x70;p[1]=4;p[2]=i;p[3]=core.teamCount;
  bool queued=false;p[6]=255;for(unsigned j=0;j<core.queueCount;j++)if(core.queue[j]==i){queued=true;p[6]=j;break;}
  // Scenario projects the same 32-bit eligibility mask used by the status
  // snapshot. Classic eligibility would re-enable teams between paused frames.
  const uint32_t bit=uint32_t(1)<<i;
  const bool allowed=(owner&0x10)?bool(core.live.mask&bit):core.eligible(i);
  p[4]=owner|(core.activeMask&bit?1:0)|(allowed?2:0)|(queued?4:0)|(core.leadingTeams()&bit?8:0);
  const uint16_t score=uint16_t(ControllerCore::legacyScore(core.scores[i]));
  p[5]=core.attempts[i];p[7]=score;p[8]=score>>8;p[9]=core.colors[i]>>16;p[10]=core.colors[i]>>8;p[11]=core.colors[i];p[12]=core.live.roundToken;p[13]=core.live.phase;
  ScoreJournal::put(p+14,uint32_t(core.scores[i]),4);p[18]=1;
 }
 xSemaphoreGive(lock);
 ControllerCore::checksum(p);if(!notifyFrame(p,20,epoch))return;sentAt=now;
 xSemaphoreTake(lock,portMAX_DELAY);
 if(revision!=core.generation||blePeer.epoch!=epoch){xSemaphoreGive(lock);return;}
 if(naming){nameAt+=take;if(nameAt>=n){namesSent[nameTeam]=nameHash(nameCopy);nameTeam=255;nameAt=0;}}
 else{++cursor;unsigned i=p[2];if(namesPending[i]||namesSent[i]!=nameHash(core.teamNames[i])){namesPending[i]=false;nameTeam=i;nameAt=0;memcpy(nameCopy,core.teamNames[i],97);}}
 xSemaphoreGive(lock);
}
}
