#include "RuntimeContext.h"
#include "OriginalRuntime.h"
#include "ClassicOperator.h"
#include "PublicProjection.h"
#include "DurableClassicReceipt.h"
#include "OperatorWeb.h"
#include <WiFiUdp.h>
namespace BrainRingRuntime {
DurableClassicReceipt durableClassicReceipt;
namespace {
WiFiUDP desk;bool bound=false;std::atomic<bool> active{false};IPAddress owner;uint16_t ownerPort=0;uint32_t sid=0,lastSeq=0,touched=0,sent=0,desktopBoot=0,eventSequence=0;
uint8_t resumeMode=0;uint32_t resumeGeneration=0,resumeColors[4]={};
uint8_t mode=0,mask=15;uint8_t waitTime=30;uint16_t answerTime=5;
struct Cue{uint32_t sequence,at;uint8_t kind,value;};Cue events[16];uint8_t first=0,count=0;bool hostDown=false;uint32_t hostAt=0;
bool maintenanceConsent=false;uint8_t lastResult=0;
ClassicOperator::Receipt classicReceipt;
bool controlling=false;bool powerAware=false,gameRunning=false,standbyAfterDesktop=false,initialLampMode=false,resumePending=false;IPAddress resumeOwner;uint32_t resumeAt=0,resumeSession=0;uint32_t standbyGeneration=0;uint8_t standbyPhase=0;
// Discovery/transport ownership must never reset an autonomous quiz.
// Only an explicit play/configuration command enters desktop control.
struct DesktopRules {
 bool valid=false,lampMode=false,remote=false,advance=true,queue=true,block=false,penalty=false;
 uint8_t teams=4,wait=0,attempts=1,points=1,wrongPenalty=0,wrongMode=0;
 uint16_t answer=30,maxQuestions=0,target=0;
 uint32_t mask=15,colors[ControllerCore::TEAMS]={};
 void capture(){
  valid=true;lampMode=core.lamp.mode;remote=core.remoteEnabled;advance=core.autoAdvance;queue=core.useQueue;
  block=core.falseStartBlock;penalty=core.falseStartPoint;teams=core.teamCount;wait=core.waitSeconds;
  attempts=core.attemptLimit;points=core.points;wrongPenalty=core.wrongPenalty;wrongMode=core.wrongMode;
  answer=core.answerSeconds;maxQuestions=core.maxQuestions;target=core.targetScore;mask=core.activeMask;
  memcpy(colors,core.colors,sizeof(colors));
 }
 void apply(ControllerCore &targetCore)const{
  if(!valid)return;
  targetCore.remoteEnabled=remote;targetCore.autoAdvance=advance;targetCore.useQueue=queue;
  targetCore.falseStartBlock=block;targetCore.falseStartPoint=penalty;targetCore.teamCount=teams;
  targetCore.waitSeconds=wait;targetCore.attemptLimit=attempts;targetCore.points=points;
  targetCore.wrongPenalty=wrongPenalty;targetCore.wrongMode=wrongMode;targetCore.answerSeconds=answer;
  targetCore.maxQuestions=maxQuestions;targetCore.targetScore=target;targetCore.activeMask=mask;
  memcpy(targetCore.colors,colors,sizeof(colors));targetCore.refreshMask();
 }
} rules;
bool beginControl(){
 if(operatorArenaActive())return false;
 if(controlling)return true;
 if(!classicReceiptCurrentLocked())return false;
 const bool idle=core.lamp.mode||core.live.phase==0||core.live.phase==4||core.live.phase==7;
 const bool resume=resumePending&&!core.lamp.mode&&sid==resumeSession&&uint32_t(millis()-resumeAt)<600000&&core.generation==resumeGeneration;
 if(!idle&&!resume)return false;
 const bool dirty=core.dirty;
 rules.capture();initialLampMode=core.lamp.mode;
 host=Input();hostGesture=HostGesture();hostDown=false;hostAt=0;
 if(!resume)core.newGame(millis(),true);core.lamp.mode=false;core.remoteEnabled=true;
 core.autoAdvance=false;core.useQueue=false;core.attemptLimit=1;core.points=1;
 core.wrongPenalty=0;core.wrongMode=0;core.falseStartBlock=core.falseStartPoint=false;
 core.maxQuestions=core.targetScore=0;core.teamCount=4;core.activeMask=0;core.refreshMask();
 if(resume){mode=resumeMode;core.waitSeconds=waitTime;core.answerSeconds=answerTime;core.activeMask=mask;memcpy(core.colors,resumeColors,sizeof(resumeColors));core.refreshMask();}else mode=0;
 core.dirty=dirty;controlling=true;resumePending=false;return true;
}
void endControl(bool closeQuestion){
 if(!controlling)return;
 const bool dirty=core.dirty;
 if(closeQuestion){core.reading(false,millis(),true);core.cueActive=false;core.cueAt=0;}
 rules.apply(core);
 if(initialLampMode&&(core.live.phase==0||core.live.phase==4||core.live.phase==7))core.setLampMode(true,millis());
 core.dirty=dirty;rules.valid=false;controlling=false;mode=0;
 host=Input();hostGesture=HostGesture();hostDown=false;hostAt=0;
}
bool valid(const uint8_t*p){if(memcmp(p,"BRTST002",8))return false;uint8_t x=0;for(int i=0;i<64;i++)x^=p[i];return !x;}
uint32_t get(const uint8_t*p){uint32_t n;memcpy(&n,p,4);return n;}void put(uint8_t*p,uint32_t n){memcpy(p,&n,4);}
void cue(uint8_t kind,uint8_t value){if(!active)return;if(count==16){first=(first+1)%16;--count;}++eventSequence;if(!eventSequence)++eventSequence;events[(first+count)%16]={eventSequence,millis(),kind,value};++count;}
void reply(IPAddress ip,uint16_t port,uint8_t status){uint8_t p[64]={};memcpy(p,"BRTST002",8);p[8]=2;p[10]=status;put(p+12,lastSeq);
 // The session number is what lets its owner reconnect from a new address.
 // Never hand it to anybody else who merely asks.
 put(p+16,active&&ip==owner&&port==ownerPort?sid:0);xSemaphoreTake(lock,portMAX_DELAY);core.snapshot(p+20,managedSnapshotTime(millis()));xSemaphoreGive(lock);WiFi.macAddress(p+40);put(p+46,desktopBoot);p[50]=3;p[51]=mode;p[62]=3;uint8_t update[20]={};managedStatus(update);p[9]=update[7];p[11]=update[8];p[51]=(mode&7)|((update[5]-16)<<3);p[62]|=(update[13]&3)<<2;if(count){const Cue&e=events[first];p[52]=e.kind;p[53]=e.value;put(p+54,e.sequence);put(p+58,millis()-e.at);}if(managedHeld()&&maintenanceConsent){p[52]=0xfe;put(p+54,managedCheckpointToken());}
 for(int i=0;i<63;i++)p[63]^=p[i];desk.beginPacket(ip,port);desk.write(p,64);desk.endPacket();}
void publicRequest(const uint8_t *p, IPAddress ip, uint16_t port) {
  if (!PublicProjection::validRequest(p)) return;
  uint8_t packet[PublicProjection::Size];
  xSemaphoreTake(lock, portMAX_DELAY);
  PublicProjection::encode(packet, p, core, managedSnapshotTime(millis()), desktopBoot,
                           controlling || suiteActive() || operatorArenaActive() ||
                           sessionRecoveryBlockedLocked());
  xSemaphoreGive(lock);
  desk.beginPacket(ip, port);
  desk.write(packet, sizeof(packet));
  desk.endPacket();
}
void classicHistory(const uint8_t *p, IPAddress ip, uint16_t port, uint32_t seq) {
  using namespace ClassicOperator;
  uint8_t packet[64] = {};
  memcpy(packet, "BRTST002", 8);
  const bool wide = p[31] == HistoryVersion;
  const unsigned perPage = wide ? 1 : 2;
  const unsigned entrySize = wide ? ScoreJournal::EntrySize : ScoreJournal::LegacyEntrySize;
  packet[8] = HistoryReply; packet[9] = wide ? HistoryVersion : Version; packet[11] = p[30];
  put(packet + 12, seq); put(packet + 16, sid); put(packet + 20, desktopBoot);
  xSemaphoreTake(lock, portMAX_DELAY);
  Result result = Result::Accepted;
  if ((p[31] != Version && !wide) || p[30] >= ScoreJournal::Capacity / perPage) result = Result::Invalid;
  else if (controlling || suiteActive() || originalActiveLocked() || core.lamp.mode) result = Result::Unavailable;
  else {
    put(packet + 24, core.generation);
    const auto &history = core.scoreJournal;
    packet[28] = history.count;
    const unsigned start = p[30] * perPage;
    packet[29] = start;
    uint8_t encoded[ScoreJournal::Size];
    if (wide) history.encode(encoded);
    else if (!history.encodeLegacy(encoded)) result = Result::Unavailable;
    const unsigned count = start >= history.count ? 0 :
                           (history.count - start >= perPage ? perPage : history.count - start);
    if (result == Result::Accepted) {
      packet[30] = count;
      memcpy(packet + 31, encoded + 5 + start * entrySize, count * entrySize);
      packet[59] = classicCheckpointCurrentLocked() ? 1 : 0;
    }
  }
  packet[10] = uint8_t(result);
  xSemaphoreGive(lock);
  for (unsigned i = 0; i < 63; ++i) packet[63] ^= packet[i];
  desk.beginPacket(ip, port); desk.write(packet, sizeof(packet)); desk.endPacket();
}
void classicRequest(const uint8_t *p, IPAddress ip, uint16_t port, uint32_t seq) {
  using namespace ClassicOperator;
  uint8_t packet[64] = {};
  memcpy(packet, "BRTST002", 8);
  packet[8] = Reply;
  packet[9] = Version;
  packet[11] = p[9];
  put(packet + 12, seq);
  put(packet + 16, sid);
  put(packet + 20, desktopBoot);

  int action = -1;
  uint8_t token = 0;
  uint8_t team = 0;
  Result result = Result::Accepted;
  xSemaphoreTake(lock, portMAX_DELAY);
  const uint32_t now = millis();
  const bool held = managedHeld();
  if (p[31] != Version)
    result = Result::Invalid;
  else if (p[9] == Command && durableClassicReceipt.valid() &&
           durableClassicReceipt.session == sid && seq == durableClassicReceipt.sequence) {
    result = memcmp(durableClassicReceipt.body, p + 20, sizeof(durableClassicReceipt.body)) ?
             Result::Conflict : Result::Accepted;
  } else if (p[9] == Command && !classicReceipt.seen(seq, p, result)) {
    // Do not overwrite an uncommitted receipt, even after a transport reconnect.
    // This transient rejection is not cached: the client can retry.
    if (!classicReceiptCurrentLocked()) {
      result = Result::Unavailable;
    } else {
      if (durableClassicReceipt.valid() && durableClassicReceipt.session == sid &&
          int32_t(seq - durableClassicReceipt.sequence) <= 0)
        result = Result::OutOfOrder;
      else if (get(p + 32) != desktopBoot)
        result = Result::Stale;
      else if (suiteActive() || controlling || core.lamp.mode || !operatorClassicActionAllowedLocked(p[28]))
        result = Result::Unavailable;
      else if (!matches(core, p, get(p + 20)))
        result = Result::Stale;
      else {
        token = core.live.roundToken;
        team = core.live.team;
        action = apply(core, Action(p[28]), now);
        if (action < 0) result = Result::Invalid;
        else { operatorArenaSync(now); durableClassicReceipt.record(sid, seq, p); }
      }
      classicReceipt.record(seq, p, result);
    }
  }

  const bool awaitingCheckpoint = p[9] == Command && result == Result::Accepted &&
                                  !classicCheckpointCurrentLocked();
  packet[10] = uint8_t(result);
  put(packet + 24, core.generation);
  packet[28] = uint8_t(core.question);
  packet[29] = uint8_t(core.question >> 8);
  packet[30] = core.live.roundToken;
  packet[31] = core.live.phase;
  packet[32] = core.live.team;
  packet[33] = (core.lamp.mode ? 1 : 0) | (controlling ? 2 : 0) | (held ? 4 : 0);
  core.snapshot(packet + 34, managedSnapshotTime(now));
  xSemaphoreGive(lock);

  if (action > 0)
    event((action == 6 || action == 7) && team ? team - 1 : 255, false, token, action);
  // The sender retries an identical command until the score is durable.
  // Retaining the accepted receipt prevents repeating the mutation or event.
  if (awaitingCheckpoint) return;
  for (int i = 0; i < 63; ++i) packet[63] ^= packet[i];
  desk.beginPacket(ip, port);
  desk.write(packet, sizeof(packet));
  desk.endPacket();
}
void leave(){
 xSemaphoreTake(lock,portMAX_DELAY);
 const bool wasControlling=controlling;
 resumeMode=mode;resumeGeneration=core.generation;memcpy(resumeColors,core.colors,sizeof(resumeColors));
 endControl(false); // A network outage preserves the physical question and score.
 standbyAfterDesktop=false;
 resumePending=wasControlling;resumeOwner=owner;resumeAt=millis();resumeSession=sid;
 active=false;sid=lastSeq=0;maintenanceConsent=false;
 xSemaphoreGive(lock);
 first=count=0;hostDown=false;powerAware=false;gameRunning=false;

}
}
bool desktopActive(){return active.load()&&controlling;}
// Runtime already holds lock. Persist real user settings rather than RAM-only PC rules.
void desktopPersistentSettings(ControllerCore &saved){if(controlling){rules.apply(saved);saved.lamp.mode=rules.lampMode;}}
// Called under the runtime mutex: PC departure must not put physical buttons to sleep.
bool desktopAllowsButtonWake(){
 if(active&&controlling)return !powerAware||gameRunning||mode!=0;
 return !standbyAfterDesktop||core.generation!=standbyGeneration||core.live.phase!=standbyPhase;
}
bool desktopOwned(IPAddress ip,uint32_t token){xSemaphoreTake(lock,portMAX_DELAY);bool ok=active&&ip==owner&&token==sid;xSemaphoreGive(lock);return ok;}
void desktopSound(uint8_t id){cue(1,id);}
void desktopCancelHost(){hostDown=false;hostAt=0;}
bool desktopHost(bool down, uint32_t at) {
  if (!active || !controlling) return false;
  if (down) {
    if (!hostDown) {
      hostDown = true;
      hostAt = at;
    }
    return true;
  }
  if (!hostDown) return true;

  hostDown = false;
  const uint32_t held = at - hostAt;
  if (held >= 0x80000000u || mode == 0) return true;

  const uint8_t phase = core.live.phase;
  if (phase == 0)
    cue(2, 2);
  else if (mode == 3 || mode == 4) {
    if (held >= 3000) cue(2, 5);
  } else if (phase == 3 || phase == 6)
    cue(2, held >= 1000 ? 4 : 3);
  else if (held >= 3000)
    cue(2, 5);
  return true;
}
void desktopLoop(uint32_t now){
 if(!desktopBoot)desktopBoot=esp_random()|1;if(active&&!managedHeld()&&uint32_t(now-touched)>5000)leave();
 if(!routerTrafficAllowed()){if(bound){desk.stop();bound=false;}if(active&&!managedHeld())leave();return;}if(!bound)bound=desk.begin(48539);if(!bound)return;
 for(int i=0;i<8;i++){int n=desk.parsePacket();if(!n)break;uint8_t p[64];IPAddress ip=desk.remoteIP();uint16_t port=desk.remotePort();if(n!=64){while(desk.available())desk.read();continue;}desk.read(p,64);if(PublicProjection::hasMagic(p)){publicRequest(p,ip,port);continue;}if(!valid(p))continue;if(p[8]==0){reply(ip,port,active?2:0);continue;}if(p[8]!=1)continue;
 uint32_t session=get(p+16),seq=get(p+12);uint8_t op=p[9];if(!session||!seq||op>ClassicOperator::History)continue;
 // An existing session can acquire its transport again after DHCP/interface
 // changes. An unrelated session still cannot take over an active quiz.
 if(active&&op==0&&session==sid){xSemaphoreTake(lock,portMAX_DELAY);owner=ip;ownerPort=port;xSemaphoreGive(lock);}
 if(active&&(session!=sid||ip!=owner||port!=ownerPort)){reply(ip,port,2);continue;}
 if(!active){
  if(op!=0){reply(ip,port,3);continue;}
  xSemaphoreTake(lock,portMAX_DELAY);
  sid=session;owner=ip;ownerPort=port;lastSeq=0;classicReceipt=ClassicOperator::Receipt();active=true;
  powerAware=false;gameRunning=false;standbyAfterDesktop=false;maintenanceConsent=false;first=count=0;
  // Acquire only observes. A new app can discover a lamp during an autonomous game.
  xSemaphoreGive(lock);
 }
 touched=now;uint32_t acknowledged=get(p+52);while(count&&int32_t(acknowledged-events[first].sequence)>=0){first=(first+1)%16;--count;}
 if(op==ClassicOperator::History){classicHistory(p,ip,port,seq);continue;}
 if(op==ClassicOperator::Read||op==ClassicOperator::Command){
  classicRequest(p,ip,port,seq);
  continue;
 }
 uint8_t result=seq==lastSeq?lastResult:0;if(!lastSeq||int32_t(seq-lastSeq)>0){xSemaphoreTake(lock,portMAX_DELAY);
 const uint16_t requestedAnswer=p[31]|uint16_t(p[32])<<8;
 if((op==11&&p[28]>1)||(op==8&&(p[28]>4||p[29]>15||p[30]<1||p[30]>240||requestedAnswer<1||requestedAnswer>600)))result=4;
 const bool needsControl=(op==8)||(op==11&&p[28]==1);
 // Reject mutating requests before beginControl can replace the paused game.
 if(managedHeld()&&op!=0&&op!=6&&op!=12&&op!=13)result=8;
 if(!result&&needsControl&&!controlling&&!beginControl())result=2;
 if(result){}
 else if(op==12){maintenanceConsent=p[28]==1;}
 else if(op==13){xSemaphoreGive(lock);result=managedDesktopCommand(p[28],get(p+32));xSemaphoreTake(lock,portMAX_DELAY);}
 else if(op==11){if(p[28]>1)result=4;else{powerAware=true;gameRunning=p[28];if(!gameRunning){endControl(true);resumePending=false;}}}
 else if(!controlling&&op!=0&&op!=6&&op!=9){/* Idle transport cannot change the quiz. */}
 else if(op==8){uint16_t answer=p[31]|uint16_t(p[32])<<8;if(p[28]>4||p[29]>15||p[30]<1||p[30]>240||answer<1||answer>600)result=4;else{mode=p[28];mask=p[29];waitTime=p[30];answerTime=answer;core.waitSeconds=waitTime;core.answerSeconds=answerTime;core.activeMask=(mode==0||mode==3||mode==4)?0:mask;core.refreshMask();for(unsigned t=0;t<4;t++)core.colors[t]=(uint32_t(p[40+t*3])<<16)|(uint32_t(p[41+t*3])<<8)|p[42+t*3];}}
 else if(op==7){core.scoreJournal.clear();++core.generation;for(unsigned t=0;t<4;t++){int16_t score;memcpy(&score,p+20+t*2,2);core.scores[t]=constrain(score,-9999,9999);}}
 else if(op==1){core.reading(false,millis(),true);core.clearQueue();core.live.team=0;}
 else if(op==2&&mode&&core.live.phase==0){if(mode==3||mode==4){core.live.phase=2;core.live.scene=1;core.live.team=0;core.openedAt=now;core.cueActive=false;core.cueAt=0;}else core.button(false,now);}
 else if(op==3&&mode!=3&&mode!=4&&(core.live.phase==3||core.live.phase==6))core.button(false,now);
 else if(op==4&&mode!=3&&mode!=4&&(core.live.phase==3||core.live.phase==6))core.button(true,now);
 else if(op==5){mode=0;core.activeMask=0;core.refreshMask();core.reading(false,millis(),true);core.live.team=0;core.clearQueue();}
 else if(op==10){if(core.live.phase==3){core.live.phase=6;core.live.scene=2;}else if(core.live.phase==2){core.live.phase=4;core.live.scene=5;}}
 else if(op==9){xSemaphoreGive(lock);leave();reply(ip,port,0);continue;}
 xSemaphoreGive(lock);lastSeq=seq;lastResult=result;}
 reply(ip,port,result);
 }
 if(active&&uint32_t(now-sent)>=25){sent=now;reply(owner,ownerPort,lastResult);}
}
// No network pointers or live sockets enter the durable checkpoint.
struct DesktopCheckpointV1 {
 uint32_t magic=0x324b5344,session=0,ip=0;uint16_t port=0;
 uint8_t selectedMode=0,selectedMask=15,wait=30;uint16_t answer=5;
 bool observed=false,control=false,power=false,running=false,initialLamp=false,consent=false;
 DesktopRules priorRules;
};
bool desktopMaintenanceAllowed(){return !resumePending&&(!active||!controlling||maintenanceConsent);}
bool desktopQuiescent(){return !active||!controlling||(!count&&!hostDown);}
unsigned desktopCheckpointExport(uint8_t*out,unsigned capacity){
 static_assert(sizeof(DesktopCheckpointV1)<=1024,"desktop checkpoint capacity");
 if(capacity<sizeof(DesktopCheckpointV1)||resumePending||!desktopQuiescent())return 0;
 DesktopCheckpointV1 s;s.session=sid;s.ip=uint32_t(owner);s.port=ownerPort;s.selectedMode=mode;s.selectedMask=mask;s.wait=waitTime;s.answer=answerTime;
 s.observed=active;s.control=controlling;s.power=powerAware;s.running=gameRunning;s.initialLamp=initialLampMode;s.consent=maintenanceConsent;s.priorRules=rules;
 memcpy(out,&s,sizeof(s));return sizeof(s);
}
bool desktopCheckpointImport(const uint8_t*data,unsigned n,uint32_t now){
 if(n!=sizeof(DesktopCheckpointV1))return false;
 DesktopCheckpointV1 s;memcpy(&s,data,sizeof(s));
 if(s.magic!=0x324b5344||s.selectedMode>4||s.selectedMask>15||s.wait<1||s.wait>240||s.answer<1||s.answer>600||s.control&&(!s.observed||!s.session))return false;
 sid=s.session;owner=IPAddress(s.ip);ownerPort=s.port;mode=s.selectedMode;mask=s.selectedMask;waitTime=s.wait;answerTime=s.answer;
 active=s.observed;controlling=s.control;powerAware=s.power;gameRunning=s.running;initialLampMode=s.initialLamp;maintenanceConsent=s.consent;rules=s.priorRules;
 touched=now;lastSeq=0;lastResult=0;classicReceipt=ClassicOperator::Receipt();first=count=0;hostDown=false;hostAt=0;resumePending=false;return true;
}

}
