#include "../../../WirelessCommon/DiagnosticEvent.h"
#include "../../../WirelessCommon/DiagnosticRadio.h"
#include "../../../WirelessCommon/ButtonVersion.h"
#include "RuntimeContext.h"
#include "ScenarioRuntime.h"
#include "TaskMemory.h"
#include "SlotProfile.h"
#include "RadioCoordinator.h"
#include "ButtonOtaEvidence.h"
#include "RoundInputGuard.h"
#include "WiredPull.h"
#include "WirelessOptionsTransaction.h"
#include <driver/gpio.h>
#include "FeedbackCadence.h"
#include "../../../WirelessCommon/ButtonRoster.h"
#include "../../../WirelessCommon/ButtonNap.h"
#include "../../../WirelessCommon/BatteryLevel.h"
#include "../../../WirelessCommon/LinkDisplay.h"
#include "../../../WirelessCommon/ButtonEffects.h"
#include "../../../WirelessCommon/GameIndicator.h"
#include "../../../WirelessCommon/QuizFeedback.h"
#include <esp_now.h>
#include <esp_wifi.h>
namespace BrainRingRuntime {
namespace {
using namespace BrainRadio;
struct Rx {uint8_t mac[6];Packet p;uint32_t at;bool legacy=false;};
QueueHandle_t inbox=nullptr;
#ifdef ARDUINO
struct DiagnosticRx{uint8_t mac[6],bytes[BrDiag::RadioMax];uint16_t size;};QueueHandle_t diagnosticInbox=nullptr;SemaphoreHandle_t diagnosticLock=nullptr;
BrDiag::Relay diagnosticRelay;BrDiag::Cursor buttonExportCursor;uint32_t diagnosticEpoch=0,diagnosticAt=0,diagnosticSent=0,diagnosticTag=0;uint8_t diagnosticSlot=255;bool diagnosticActive=false;std::atomic<uint32_t> diagnosticDrops{0};
#endif
std::atomic<uint32_t> droppedRx{0};
uint32_t totalDroppedRx=0;
Preferences radioPrefs;
WirelessOptionsTransaction optionsTransaction;
uint32_t optionsRetryAt = 0;
struct OptionsJournalStore {
 const char* key(unsigned slot) const { return slot ? "op_tx1" : "op_tx0"; }
 bool read(unsigned slot,uint8_t* data,size_t size){return radioPrefs.getBytesLength(key(slot))==size&&radioPrefs.getBytes(key(slot),data,size)==size;}
 bool write(unsigned slot,const uint8_t* data,size_t size){return radioPrefs.putBytes(key(slot),data,size)==size;}
} optionsJournal;
ButtonRoster roster;
ButtonOptions options[BrainRadio::BUTTON_CAPACITY];
ButtonEffects buttonEffects[BrainRadio::BUTTON_CAPACITY];
// Only the lamp task uses the saved style table. ESP-NOW callbacks enqueue frames.
struct IndicatorTable { IndicatorStyle styles[BUTTON_CAPACITY][StageCount]; };
TaskMemory::Object<IndicatorTable> indicatorTable;
uint8_t indicatorCursor[BUTTON_CAPACITY]={};
uint32_t indicatorSequence=0;
struct IndicatorPress { uint32_t at=0; uint16_t question=0; uint8_t cue=StageCount; };
IndicatorPress indicatorPresses[ControllerCore::TEAMS];
void indicatorKey(char* key,unsigned slot,unsigned stage){snprintf(key,12,"gi%u_%u",slot,stage);}
bool effectCapable[BrainRadio::BUTTON_CAPACITY]={};uint8_t inputMode=2;
const uint8_t wiredPull=WiredPull::Up;
bool applyWiredPull(){
 bool ok=true;for(uint8_t pin:BUTTON_PINS)ok=(gpio_set_pull_mode(gpio_num_t(pin),GPIO_PULLUP_ONLY)==ESP_OK)&&ok;
 return (gpio_set_pull_mode(gpio_num_t(RESET_PIN),GPIO_PULLUP_ONLY)==ESP_OK)&&ok;
}
bool owner(uint32_t epoch);
uint8_t pullReplyFrame[20]={};uint32_t pullReplyEpoch=0;bool pullReplyPending=false;
void servicePullReply(){if(pullReplyPending){if(!owner(pullReplyEpoch)||notifyFrame(pullReplyFrame,20,pullReplyEpoch))pullReplyPending=false;}}
void wiredPullReply(const AudioRequest&r,uint8_t result){uint8_t p[20]={0x6b,4,255};p[14]=WiredPull::Marker;p[15]=wiredPull;p[3]=result;p[4]=r.packet[4];p[5]=r.packet[5];ControllerCore::checksum(p);memcpy(pullReplyFrame,p,20);pullReplyEpoch=r.epoch;pullReplyPending=true;servicePullReply();}

InputEvent hostEdges[64];int hostCount=0;uint32_t lastOptions[BrainRadio::BUTTON_CAPACITY]={};bool configConfirmed[BrainRadio::BUTTON_CAPACITY]={};uint32_t otaEpoch[BrainRadio::BUTTON_CAPACITY]={};bool customOptions[BrainRadio::BUTTON_CAPACITY]={};uint32_t otaCode[BrainRadio::BUTTON_CAPACITY]={},otaUntil[BrainRadio::BUTTON_CAPACITY]={},otaSent[BrainRadio::BUTTON_CAPACITY]={};
Slot sessions[ButtonRoster::CAPACITY];
bool releaseRequired[ButtonRoster::CAPACITY]={};
bool ready=false,storage=false,hostExpired=false,hostResetPending=false,radioMuted=false;
uint32_t bootId=0,lastBeacon=0,lastInit=0,pairToken=0,pairAt=0,pairEpoch=0;
uint8_t pairSlot=255,pairRole=255,pairState=0,statusIndex=0;
bool anyHostDown(){for(unsigned i=0;i<ButtonRoster::CAPACITY;i++)if(roster.entries[i][6]==HOST_ROLE+1&&managedGameplayAllowed(roster.entries[i])&&sessions[i].down&&!releaseRequired[i])return true;return false;}
uint16_t batteryMv[BrainRadio::BUTTON_CAPACITY]={};
uint32_t batteryAt[BrainRadio::BUTTON_CAPACITY]={};
uint8_t powerFlags[BrainRadio::BUTTON_CAPACITY]={};
// Display-only state for the console/phone; never used to admit a press.
LinkPresence linkShown[BrainRadio::BUTTON_CAPACITY];
BatteryDisplay batteryShown[BrainRadio::BUTTON_CAPACITY];
uint32_t buttonReleases[BrainRadio::BUTTON_CAPACITY]={};
uint32_t buttonVersionAt[BrainRadio::BUTTON_CAPACITY]={};
void clearBattery(unsigned slot){linkShown[slot]=LinkPresence();batteryShown[slot]=BatteryDisplay();buttonReleases[slot]=0;buttonVersionAt[slot]=0;releaseRequired[slot]=false;batteryMv[slot]=0;batteryAt[slot]=0;powerFlags[slot]=0;configConfirmed[slot]=false;effectCapable[slot]=false;}
// Stage effects belong to a team's logical slot. Keep its saved profile when
// it is temporarily assigned to HOST, but do not send or expect it on HOST.
bool slotHasTeamEffects(unsigned slot){
 const uint8_t storedRole=roster.entries[slot][6];
 return storedRole&&storedRole<=HOST_ROLE&&buttonEffects[slot].enabled;
}
void recordBattery(unsigned slot,const Packet&p,uint32_t now){
  if(wakeState(p)||roundState(p))return; // these two words carry wake context, not telemetry
 const uint32_t reported=BrainRadio::buttonVersion(p);if(reported){buttonReleases[slot]=reported;buttonVersionAt[slot]=now;}
 powerFlags[slot]=uint8_t((p.flags&128?1:0)|(p.flags&32?2:0)|(p.flags&16?4:0));powerFlags[slot]|=(p.flags&FIXED_LED_TELEMETRY)?8:0;effectCapable[slot]=p.flags&8;configConfirmed[slot]=p.color==(slotHasTeamEffects(slot)?buttonEffects[slot].digest(options[slot]):options[slot].digest());
 if(!(p.flags&64))return;
 const uint16_t mv=p.token&65535;
 // Invalid fresh ADC data must not leave an earlier reading looking current.
 batteryMv[slot]=(mv>=2000&&mv<=5000)?mv:0;batteryAt[slot]=now;
}
// Rest of unused buttons, see ButtonNap.h.
std::atomic<uint32_t> inputsUsedAt{0};
bool restOffered=false;uint32_t restAt=0;
// A button that rests silently is asleep, not lost. After the call to play the
// slowest look (once a minute) still has to pass before it can be called lost.
bool napping(unsigned i,uint32_t now){
 return roster.entries[i][6]&&buttonReleases[i]>=NAP_RELEASE&&sessions[i].bound&&(restOffered||(restAt&&uint32_t(now-restAt)<75000));
}
bool shownLinked(unsigned i,uint32_t now){
 const auto &entry=roster.entries[i];
 return linkShown[i].update(entry[6]&&!(powerFlags[i]&1)&&sessions[i].bound,now-sessions[i].seen);
}
uint16_t shownBattery(unsigned i,uint32_t now){
 const bool fresh=roster.entries[i][6]&&batteryMv[i]&&(uint32_t(now-batteryAt[i])<900000||napping(i,now));
 return batteryShown[i].update(fresh?batteryMv[i]:0);
}
// Beacons ask buttons for press age and team edges carry contact time; the game
// loop orders them (InputTimeline::awaitsRivals). Older buttons report 0 = arrival.
bool pressAgeEnabled=true;
uint8_t lastClaimMac[6]={};uint32_t lastClaimToken=0,lastClaimBoot=0,lastClaimSeq=0;uint8_t lastClaimRole=255;
struct LiveAnnouncement {
 uint16_t round;uint8_t phase,team; // C++11 aggregate, zero-initialized as a static
 bool operator==(const LiveAnnouncement&o)const{return round==o.round&&phase==o.phase&&team==o.team;}
};
uint8_t beaconBurst=0;
const uint8_t broadcast[6]={255,255,255,255,255,255};
uint8_t channel(){uint8_t c=6;wifi_second_chan_t s;esp_wifi_get_channel(&c,&s);return c;}
bool peer(const uint8_t*m){static uint8_t cache[17][6]={};static uint32_t used[17]={};static unsigned cursor=0;bool broad=!memcmp(m,broadcast,6);if(esp_now_is_peer_exist(m)){for(unsigned i=0;i<17;i++)if(!memcmp(cache[i],m,6))used[i]=millis();return true;}if(!broad){unsigned pick=0;for(unsigned i=1;i<17;i++){if(!used[i]){pick=i;break;}if(used[pick]&&int32_t(used[i]-used[pick])<0)pick=i;}(void)cursor;if(used[pick])esp_now_del_peer(cache[pick]);memcpy(cache[pick],m,6);used[pick]=millis()|1;}esp_now_peer_info_t p={};memcpy(p.peer_addr,m,6);p.ifidx=WIFI_IF_STA;return esp_now_add_peer(&p)==ESP_OK;}
void send(const uint8_t*m,Packet p){seal(p);if(peer(m)&&esp_now_send(m,(uint8_t*)&p,sizeof(p))==ESP_ERR_ESPNOW_NOT_INIT)ready=false;}
void receive(const uint8_t*m,const uint8_t*b,int n){if(managedReceive(m,b,n)||suiteReceive(m,b,n))return;
#ifdef ARDUINO
 if(n>=4&&BrDiag::radioMagic(b,n)){if(n>=int(BrDiag::RadioHeader)&&n<=int(BrDiag::RadioMax)&&diagnosticInbox){DiagnosticRx d={};memcpy(d.mac,m,6);memcpy(d.bytes,b,n);d.size=n;if(xQueueSend(diagnosticInbox,&d,0)!=pdTRUE)diagnosticDrops.fetch_add(1);}return;}
#endif
 Rx r;
 if(!decode(b,n,r.p)){if(n!=sizeof(Packet))return;memcpy(&r.p,b,n);if(r.p.version!=2||r.p.id>4&&r.p.id!=255||r.p.crc!=checksum(r.p))return;r.legacy=true;r.p.version=3;seal(r.p);if(!decode((const uint8_t*)&r.p,n,r.p))return;}
 if(r.p.type!=HELLO&&r.p.type!=STATE&&r.p.type!=CLAIM)return;memcpy(r.mac,m,6);r.at=millis();
 // A button repeats an edge every 4 ms until the game loop confirms it. When
 // the loop is late, those copies must not push out another team's press: the
 // first copy already waits in the queue with the earliest time.
 if(inbox&&r.p.type==STATE&&uxQueueMessagesWaiting(inbox)>=16){
  static struct {uint8_t mac[6];uint32_t boot,sequence,at;bool down;} queued[BrainRadio::BUTTON_CAPACITY];static unsigned next=0;
  for(const auto &q:queued)if(q.at&&uint32_t(r.at-q.at)<150&&q.boot==r.p.boot&&q.sequence==r.p.sequence&&q.down==bool(r.p.down)&&!memcmp(q.mac,m,6))return;
  auto &q=queued[next];next=(next+1)%BrainRadio::BUTTON_CAPACITY;memcpy(q.mac,m,6);q.boot=r.p.boot;q.sequence=r.p.sequence;q.down=r.p.down;q.at=r.at|1;
 }
 if(inbox&&xQueueSend(inbox,&r,0)!=pdTRUE)droppedRx.fetch_add(1,std::memory_order_relaxed);}
void legacyFeedback(const Rx&r,uint8_t role){Packet p=make(ACK,r.p.boot,r.p.sequence,role==HOST_ROLE?4:role,r.p.down,channel(),false);p.version=2;p.token=r.p.token;p.color=role<ControllerCore::TEAMS?core.colors[role]:0xffffff;seal(p);if(peer(r.mac))esp_now_send(r.mac,(uint8_t*)&p,sizeof(p));}
bool owner(uint32_t epoch){xSemaphoreTake(lock,portMAX_DELAY);bool v=connected&&blePeer.current(epoch);xSemaphoreGive(lock);return v;}
bool saveOnce(const ButtonRoster&next){uint8_t check[ButtonRoster::BYTES];return storage&&radioPrefs.putBytes("roster",next.entries,sizeof(next.entries))==sizeof(next.entries)&&radioPrefs.getBytes("roster",check,sizeof(check))==sizeof(check)&&!memcmp(check,next.entries,sizeof(check));}
// A full NVS refuses the roster. Drop spare copies of the game and try again.
bool save(const ButtonRoster&next){return saveOnce(next)||(scenarioReclaimStorage()&&saveOnce(next));}
// The app repeats the current input choice before every pairing. A choice that a
// restart would read back anyway needs no write, so a full NVS cannot refuse it.
bool saveInput(uint8_t mode){return storage&&(radioPrefs.getUChar("input",2)==mode||(radioPrefs.putUChar("input",mode)==1&&radioPrefs.getUChar("input",255)==mode));}
// Slots keep their stored physical role, even for a smaller event. A
// parked role is still linked for diagnostics but is not a game input.
bool inRoster(uint8_t role,uint8_t count){return role==HOST_ROLE||role<count;}
// Follow the same check-aware context in feedback, beacons and input admission.
bool radioQuizContextLocked(){
 return !suiteActive()&&!core.lamp.mode&&desktopAllowsButtonWake()&&
        (core.live.phase!=7||operatorCheckActive());
}
void feedback(const uint8_t*m,uint8_t role,const Packet*request=nullptr,uint32_t token=0,uint8_t flags=0){
 Packet p=make(request?ACK:FEEDBACK,request?request->boot:bootId,request?request->sequence:0,role,request&&request->down,channel());p.token=token;p.flags=flags;
 xSemaphoreTake(lock,portMAX_DELAY);p.quiz=inRoster(role,core.teamCount)&&radioQuizContextLocked();p.phase=core.live.phase;p.pressBrightness=core.live.team;p.brightness=uint8_t(core.generation);p.color=role<ControllerCore::TEAMS?core.colors[role]:0xffffff;
 p.flags|=quizFeedback(core,role,millis());
 int slot=roster.find(m);
 if(p.quiz&&role<core.teamCount&&slot>=0&&effectCapable[slot]&&buttonEffects[slot].mirror()&&core.live.phase==3&&core.live.team>=1&&core.live.team<=core.teamCount){
  p.color=core.colors[core.live.team-1];p.flags|=4|128;
 }
 xSemaphoreGive(lock);if(suiteActive()||!managedGameplayAllowed(m)){p.quiz=false;p.flags=128;}else if(p.quiz)p.flags|=1;send(m,p);
}
void sendWakeContext(const uint8_t*m){
 const int slot=roster.find(m);
 xSemaphoreTake(lock,portMAX_DELAY);
 const bool game=radioQuizContextLocked()&&(slot<0||inRoster(roster.entries[slot][6]-1,core.teamCount));
 const uint32_t generation=core.generation;const uint8_t phase=core.live.phase;const uint16_t round=core.inputRound;
 xSemaphoreGive(lock);
 Packet p=make(BEACON,bootId,generation,0,false,channel(),game&&(!memcmp(m,broadcast,6)||managedGameplayAllowed(m)));
 p.token=pairToken;p.flags=pairRole;p.phase=phase;p.color=WAKE_BEACON_MAGIC;p.id=(pressAgeEnabled?BEACON_PRESS_AGE:0)|(restOffered?BEACON_REST:0);markRoundBeacon(p,round);send(m,p);
}
// Pull mode is associated with the physical MAC, not a reused team slot.
void pullKey(char* key,const uint8_t* mac){snprintf(key,14,"p%02x%02x%02x%02x%02x%02x",mac[0],mac[1],mac[2],mac[3],mac[4],mac[5]);}
uint8_t storedPull(const uint8_t* mac){if(optionsTransaction.ownsMac(mac))return optionsTransaction.target.pull();char key[14];pullKey(key,mac);return storage?ButtonOptions::pullMode(radioPrefs.getUChar(key,1)):1;}
bool savePull(const uint8_t* mac,uint8_t mode){char key[14];pullKey(key,mac);mode=ButtonOptions::pullMode(mode);
#if defined(ARDUINO) && !defined(BR_NATIVE_LOCAL_FIXTURE)
 if(mode==ButtonOptions::PullUp)return storage&&(!radioPrefs.isKey(key)||radioPrefs.remove(key));
#endif
 return storage&&radioPrefs.putUChar(key,mode)==1&&radioPrefs.getUChar(key,0)==mode;}
#if defined(ARDUINO) && !defined(BR_NATIVE_LOCAL_FIXTURE)
static_assert(StageCount==16 && sizeof(IndicatorStyle)==8 && ButtonEffects::SIZE==14,"slot format");
bool badProfile[BUTTON_CAPACITY]={};
bool writeSlot(unsigned slot,const uint8_t* opt,const ButtonEffects* fx,int stage,const IndicatorStyle* change){
 if(slot>=BUTTON_CAPACITY||!indicatorTable||badProfile[slot]||(change&&!change->valid()))return false;
 SlotProfile record;
 if(opt||customOptions[slot])memcpy(record.data+SlotProfile::Options,opt?opt:options[slot].p,13);
 if(fx||buttonEffects[slot].enabled){
   auto *bytes=record.data+SlotProfile::Effects;
   (fx?fx:&buttonEffects[slot])->encode(bytes);
   if(!ButtonEffects::valid(bytes))return false;
 }
 bool used=opt||customOptions[slot]||fx||buttonEffects[slot].enabled;
 for(int k=0;k<StageCount;k++){
   auto &style=k==stage?*change:indicatorTable->styles[slot][k];
   if(style.bytes[0]){used=true;memcpy(record.data+SlotProfile::Styles+k*8,style.bytes,8);}
 }
 // A committed file supersedes all legacy values. Never remove the last
 // override until legacy keys are gone, even if power fails during cleanup.
 if(!SlotFiles::save(slot,record))return false;
 bool clean=true;
 auto drop=[&](const char* key){if(radioPrefs.isKey(key)&&!radioPrefs.remove(key))clean=false;};
 char key[12];
 snprintf(key,sizeof(key),"opt%u",slot);drop(key);
 snprintf(key,sizeof(key),"fx%u",slot);drop(key);
 for(unsigned k=0;k<StageCount;k++){indicatorKey(key,slot,k);drop(key);}
 if(clean&&!used){char name[24];SlotFiles::path(name,slot);LittleFS.remove(name);}
 return true;
}
void loadSlot(unsigned slot){
 char name[24];SlotFiles::path(name,slot);
 if(!quizFilesystemReady()){badProfile[slot]=true;return;}
 if(!LittleFS.exists(name))return;
 SlotProfile record;bool good=false;
 for(int attempt=0;attempt<3&&!good;++attempt)good=SlotFiles::read(name,slot,record);
 if(!good){
   // The filesystem works but this record is damaged. Play with defaults and
   // let the next saved change rewrite it: refusing forever would also keep a
   // pending settings journal, and with it every new game, blocked.
   quizLog("Radio profile damaged %u; defaults until saved again",slot);return;
 }
 auto *opt=record.data+SlotProfile::Options;
 if(!optionsTransaction.ownsSlot(slot)){
   customOptions[slot]=ButtonOptions::valid(opt);
   options[slot]=ButtonOptions();
   if(customOptions[slot])memcpy(options[slot].p,opt,13);
   else if(roster.entries[slot][6]==HOST_ROLE+1)options[slot].p[1]=3;
 }
 options[slot].p[7]=roster.entries[slot][6]?storedPull(roster.entries[slot]):1;
 buttonEffects[slot]=ButtonEffects();
 if(!buttonEffects[slot].decode(record.data+SlotProfile::Effects))buttonEffects[slot].inherit(options[slot]);
 memcpy(indicatorTable->styles[slot],record.data+SlotProfile::Styles,StageCount*8);
}
#endif
bool flushOptionsTransaction(){
 if(!storage)return false;
 return optionsTransaction.flush(optionsJournal,[](uint8_t slot,const uint8_t* data){
#if defined(ARDUINO) && !defined(BR_NATIVE_LOCAL_FIXTURE)
  return writeSlot(slot,data,nullptr,-1,nullptr);
#else
  char key[8];snprintf(key,sizeof(key),"opt%u",slot);uint8_t check[13];
  return radioPrefs.putBytes(key,data,13)==13&&radioPrefs.getBytes(key,check,13)==13&&!memcmp(check,data,13);
#endif
 },savePull);
}
void serviceOptionsTransaction(uint32_t now){
 if(!optionsTransaction.pending||uint32_t(now-optionsRetryAt)<1000)return;
 xSemaphoreTake(lock,portMAX_DELAY);const bool idle=core.lamp.mode||core.live.phase==0||core.live.phase==4||core.live.phase==7;xSemaphoreGive(lock);
 if(!idle||suiteActive()||managedLocalWifi())return;
 optionsRetryAt=now;flushOptionsTransaction();
}
// Settings are one-shot replies, not telemetry. An ACK for a saved option
// is not a substitute for the readback the phone needs to confirm the change.
uint8_t readbackFrame[20]={};
uint32_t readbackEpoch=0;
bool readbackPending=false;
void cancelReadback(uint8_t slot){
 if(readbackPending&&readbackFrame[2]==slot)readbackPending=false;
}
void serviceReadback(){
 if(!readbackPending)return;
 if(!owner(readbackEpoch)||notifyFrame(readbackFrame,20,readbackEpoch))readbackPending=false;
}
void publishReadback(const uint8_t *p,uint32_t epoch){
 if(!connected||!tx)return;
 memcpy(readbackFrame,p,20);readbackEpoch=epoch;readbackPending=true;
 serviceReadback();
}
void configReply(uint8_t i,uint32_t epoch){if(i>=BrainRadio::BUTTON_CAPACITY)return;uint8_t p[20]={0x6d,4,i};memcpy(p+3,options[i].p,13);p[16]=inputMode;ControllerCore::checksum(p);publishReadback(p,epoch);}
void sendIndicatorStyle(unsigned i,GameStage stage){
 if(!indicatorTable)return;
 Packet p=make(BUTTON_CONFIG,bootId,0,roster.entries[i][6]-1,false,channel());
 indicatorTable->styles[i][stage].encode(p,stage);send(roster.entries[i],p);
}
void sendIndicatorState(unsigned i,uint32_t now){
 const uint8_t role=roster.entries[i][6]-1;
 if(role>HOST_ROLE||buttonReleases[i]<indicatorRelease)return;
 Packet p=make(BUTTON_CONFIG,bootId,++indicatorSequence,role,false,channel());
 p.flags=indicatorStatePacket;p.phase=Standby;p.pressBrightness=StageCount;
 const bool admitted=managedGameplayAllowed(roster.entries[i])&&!suiteActive()&&desktopAllowsButtonWake();
 xSemaphoreTake(lock,portMAX_DELAY);
 const uint16_t question=core.question;
 p.brightness=uint8_t(question);p.down=(question>>8)&1;p.quiz=(question>>9)&1;
 p.color=(uint32_t(question>>10)<<24)|(role<ControllerCore::TEAMS?core.colors[role]&0xffffff:0xffffff);
 if(admitted&&!core.lamp.mode&&inRoster(role,core.teamCount)){
  const uint8_t phase=core.live.phase;
  const uint8_t flags=quizFeedback(core,role,now);
  if(phase==7)p.phase=Results;
  else if((flags&34)==34)p.phase=EarlyLocked;
  else if(flags&2)p.phase=Locked;
  else if(flags&16)p.phase=Queued;
  else if(phase==0)p.phase=Reading;
  else if(phase==2)p.phase=Open;
  else if(phase==3||phase==6)p.phase=core.live.team==role+1?Answering:OtherAnswering;
  else p.phase=Between;
  if(core.cueActive&&uint32_t(now-core.cueAt)<1200){
   if(core.cueTeam==role&&core.cueScene==3)p.pressBrightness=Correct;
   if(core.cueTeam==role&&core.cueScene==4)p.pressBrightness=Wrong;
   if(core.cueScene==9)p.pressBrightness=Timeout;
   p.token=core.cueAt;
  }
  if(phase==6&&core.live.team==role+1&&uint32_t(now-core.wonAt-core.answerSeconds*1000UL)<1200){
   p.pressBrightness=Timeout;p.token=core.wonAt+core.answerSeconds*1000UL;
  }
  if(role<ControllerCore::TEAMS){
   const auto& e=indicatorPresses[role];
   if(p.pressBrightness==StageCount&&e.question==question&&uint32_t(now-e.at)<1000){
    p.pressBrightness=e.cue;p.token=e.at;
   }
  }
 }
 xSemaphoreGive(lock);send(roster.entries[i],p);
}
void sendOptions(unsigned i,bool ota=false,uint32_t code=0){if(i>=BrainRadio::BUTTON_CAPACITY||!roster.entries[i][6])return;Packet p=make(BUTTON_CONFIG,bootId,0,roster.entries[i][6]-1,false,channel());if(ota){p.flags=1;p.token=code;}else{ButtonOptions wire=options[i];if(!buttonReleases[i]&&wire.pull()!=ButtonOptions::PullUp)return;if(buttonReleases[i]<ButtonOptions::pullRelease)wire.p[7]=1;memcpy(&p.sequence,wire.p,4);memcpy(&p.token,wire.p+4,4);memcpy(&p.color,wire.p+8,4);p.phase=wire.p[12];if(!slotHasTeamEffects(i))ButtonEffects::markInherited(p);}send(roster.entries[i],p);
 if(!ota&&buttonReleases[i]>=indicatorRelease){
  sendIndicatorStyle(i,GameStage(indicatorCursor[i]++%StageCount));
 }
 if(!ota&&effectCapable[i]&&slotHasTeamEffects(i)){Packet e=make(BUTTON_CONFIG,bootId,0,roster.entries[i][6]-1,false,channel());buttonEffects[i].encodePacket(e);send(roster.entries[i],e);}
}
void indicatorReply(uint8_t i,uint8_t stage,uint32_t epoch){
 uint8_t p[20]={0x6e,4,i,stage};
 if(!indicatorTable||i>=BUTTON_CAPACITY||stage>=StageCount)return;
 memcpy(p+4,indicatorTable->styles[i][stage].bytes,8);
 ControllerCore::checksum(p);publishReadback(p,epoch);
}
void effectsReply(uint8_t i,uint8_t stage,uint32_t epoch){
 if(i>=BrainRadio::BUTTON_CAPACITY||stage>=3)return;
 uint8_t p[20]={0x6f,4,i,stage};memcpy(p+4,buttonEffects[i].p+stage*4,4);
 p[8]=buttonEffects[i].p[12];p[9]=buttonEffects[i].enabled;p[10]=effectCapable[i];
 ControllerCore::checksum(p);publishReadback(p,epoch);
}
bool versionStatus(uint8_t index,uint32_t now,uint32_t epoch){
 if(index>=BrainRadio::BUTTON_CAPACITY||!roster.entries[index][6])return true;
 uint8_t v[20]={0x72,4,index};memcpy(v+3,roster.entries[index],6);
 uint32_t rel=buttonReleases[index],age=now-buttonVersionAt[index];
 for(unsigned j=0;j<4;j++){v[9+j]=rel>>(8*j);v[13+j]=sessions[index].boot>>(8*j);}
 uint32_t seconds=age/1000;if(seconds>65535)seconds=65535;
 v[17]=seconds;v[18]=seconds>>8;ControllerCore::checksum(v);
 return connected&&tx&&notifyFrame(v,20,epoch);
}
bool status(uint8_t index,uint32_t now,uint32_t epoch,bool includeVersion=true){
 uint8_t p[20]={0x6b,4,index,pairState,pairSlot,pairRole};
 if(index<BrainRadio::BUTTON_CAPACITY){
  const auto &entry=roster.entries[index];
  const uint32_t age=now-batteryAt[index];
  const bool linked=shownLinked(index,now);
  const bool batteryFresh=entry[6]&&batteryMv[index]&&age<900000;
  const uint16_t mv=batteryFresh?shownBattery(index,now):0;
  p[6]=entry[6]?entry[6]-1:255;
  p[7]=linked;
  memcpy(p+8,entry,6);
  p[14]=mv;p[15]=mv>>8;
  p[17]=batteryFresh?uint8_t(age/4000):255;
  p[18]=0x90|(configConfirmed[index]?8:0)|(powerFlags[index]&8?32:0);
  // The sleep announcement expires independently of the battery sample.
  const uint32_t sleepWindow = (uint32_t(options[index].p[8]) + 10u) * 1000u;
  if(entry[6]&&!linked&&uint32_t(now-sessions[index].seen)<sleepWindow)
    p[18]|=powerFlags[index]&1;
  if(!linked&&napping(index,now))p[18]|=1;
  if(batteryFresh)p[18]|=powerFlags[index]&2;
  if(batteryFresh&&age<30000&&linked)p[18]|=powerFlags[index]&4;
 }
 uint8_t wake=index<BrainRadio::BUTTON_CAPACITY?options[index].p[8]:10;uint8_t bucket=wake<=10?0:wake<=30?1:wake<=120?2:3;p[16]=channel()|(inputMode<<4)|(bucket<<6);ControllerCore::checksum(p);if(!connected||!tx||!notifyFrame(p,20,epoch))return false;
 if(includeVersion)versionStatus(index,now,epoch);
 return true;
}
// Empty slots are skipped by the periodic scanner. A first pairing timeout,
// failed save, or move to a different slot must still reach the controller.
// Retry from the current roster (never a stale MAC) and only for that phone.
uint32_t changedSlots[(BrainRadio::BUTTON_CAPACITY+31)/32]={},changedEpoch=0;
void publishSlot(uint8_t slot,uint32_t now,uint32_t epoch){
 if(slot>=BrainRadio::BUTTON_CAPACITY)return;
 if(changedEpoch!=epoch){memset(changedSlots,0,sizeof(changedSlots));changedEpoch=epoch;}
 uint32_t &word=changedSlots[slot/32];
 const uint32_t bit=uint32_t(1)<<(slot%32);
 if(status(slot,now,epoch))word&=~bit;
 else word|=bit;
}
void serviceSlot(uint32_t now){
 for(unsigned i=0;i<sizeof(changedSlots)/sizeof(changedSlots[0]);++i)if(changedSlots[i]){
  if(!owner(changedEpoch)){memset(changedSlots,0,sizeof(changedSlots));return;}
  publishSlot(uint8_t(i*32+__builtin_ctz(changedSlots[i])),now,changedEpoch);
  return;
 }
}
void finishPairing(uint8_t state,uint32_t now){
 pairToken=0;pairState=state;
 publishSlot(pairSlot,now,pairEpoch);
}
// At 60 ms per BLE notification, 128 status/version pairs alone need
// 15.36 s before any score, name or game snapshots. Android marks a slot
// stale at 18 s. On dense rosters let each stream advance independently;
// slow version delivery must never stop the live occupancy scan.
void publishRoster(uint32_t now){
 static bool versionPending=false,retrying=false,dense=false;
 static uint32_t lastAttempt=0,lastEpoch=0,lastStatus=0,lastVersion=0;
 static uint8_t versionIndex=0;
 if(!connected){versionPending=retrying=dense=false;return;}
 if(uint32_t(now-lastAttempt)<(dense?15u:retrying?30u:100u))return;
 lastAttempt=now;
 xSemaphoreTake(lock,portMAX_DELAY);
 const uint32_t epoch=blePeer.epoch;
 xSemaphoreGive(lock);
 if(epoch!=lastEpoch){
  lastEpoch=epoch;versionPending=false;statusIndex=versionIndex=0;
  lastStatus=lastVersion=now-100;
 }
 unsigned occupied=0;
 for(const auto& entry:roster.entries)occupied+=entry[6]!=0;
 if(occupied>48){
  if(!dense){versionIndex=statusIndex;versionPending=retrying=false;dense=true;}
  auto publish=[&](uint8_t& cursor,uint32_t& last,bool version){
   if(uint32_t(now-last)<100)return;
   for(unsigned scan=0;scan<BrainRadio::BUTTON_CAPACITY;++scan){
    const uint8_t i=cursor%BrainRadio::BUTTON_CAPACITY;
    if(!roster.entries[i][6]){++cursor;continue;}
    if(version?versionStatus(i,now,epoch):status(i,now,epoch,false)){++cursor;last=now;}
    return;
   }
  };
  publish(statusIndex,lastStatus,false);
  publish(versionIndex,lastVersion,true);
  return;
 }
 dense=false;
 // Smaller kits keep the paired order and original update rate.
 for(unsigned scan=0;scan<BrainRadio::BUTTON_CAPACITY;++scan){
  const uint8_t i=statusIndex%BrainRadio::BUTTON_CAPACITY;
  if(!roster.entries[i][6]){versionPending=false;++statusIndex;continue;}
  if(!versionPending&&!status(i,now,epoch,false)){retrying=true;return;}
  if(!versionStatus(i,now,epoch)){versionPending=retrying=true;return;}
  ++statusIndex;versionPending=retrying=false;return;
 }
 retrying=false;
}
}
// Central runs NimBLE: IDF 4.4 requires MIN_MODEM even during ESP-NOW recovery.
// This is modem coexistence, not deep sleep of the controller.
void initializeWiredPull(){
 // Drop the old selectable mode left by test builds; pull-up is fixed now.
 preferences.remove("wiredPull");
 if(!applyWiredPull())quizLog("WIRED PULL apply failed");
}
void initializeWireless(){
 inbox=xQueueCreate(64,sizeof(Rx));
#ifdef ARDUINO
 diagnosticInbox=xQueueCreate(2,sizeof(DiagnosticRx));diagnosticLock=xSemaphoreCreateMutex();
#endif
 storage=radioPrefs.begin("br-radio375",false);uint8_t b[ButtonRoster::BYTES];size_t n=storage?radioPrefs.getBytesLength("roster"):0;if(n==sizeof(b)&&radioPrefs.getBytes("roster",b,sizeof(b))==sizeof(b))roster.decode(b,sizeof(b));else if(n==112){uint8_t old[112];if(radioPrefs.getBytes("roster",old,112)==112){memset(b,0,sizeof(b));bool valid=true;for(unsigned i=0;i<16;i++){if(old[i*7+6]>5){valid=false;break;}if(old[i*7+6]==5)old[i*7+6]=HOST_ROLE+1;memcpy(b+i*7,old+i*7,7);}if(valid)roster.decode(b,sizeof(b));}}
 if(storage){if(!optionsTransaction.load(optionsJournal))quizLog("RADIO options journal: unsupported record");}
 for(unsigned i=0;i<BrainRadio::BUTTON_CAPACITY;i++){
  options[i]=ButtonOptions();customOptions[i]=false;
  char key[8];snprintf(key,sizeof(key),"opt%u",i);uint8_t b[13];
  if(optionsTransaction.ownsSlot(i)){options[i]=optionsTransaction.target;customOptions[i]=true;}
  else if(storage&&radioPrefs.getBytes(key,b,13)==13&&ButtonOptions::valid(b)){memcpy(options[i].p,b,13);customOptions[i]=true;}
  else if(roster.entries[i][6]==HOST_ROLE+1)options[i].p[1]=3;
  options[i].p[7]=roster.entries[i][6]?storedPull(roster.entries[i]):1;
  buttonEffects[i].inherit(options[i]);snprintf(key,sizeof(key),"fx%u",i);if(storage)buttonEffects[i].load(radioPrefs,key);
 }{const uint8_t saved=radioPrefs.getUChar("input",2);inputMode=saved==1||saved==3?saved:2;}
 indicatorTable=TaskMemory::make<IndicatorTable>();
 if(!indicatorTable)quizLog("RADIO indicator table: allocation failed");
 if(storage&&indicatorTable)for(unsigned slot=0;slot<BUTTON_CAPACITY;slot++)for(unsigned stage=0;stage<StageCount;stage++){
  IndicatorStyle style;
  char key[12];indicatorKey(key,slot,stage);style.load(radioPrefs,key);
  indicatorTable->styles[slot][stage]=style;
 }
#if defined(ARDUINO) && !defined(BR_NATIVE_LOCAL_FIXTURE)
 if(storage&&indicatorTable)for(unsigned i=0;i<BUTTON_CAPACITY;i++)loadSlot(i);
#endif
 if(storage)flushOptionsTransaction();
 bootId=esp_random()|1;WiFi.mode(WIFI_STA);WiFi.setSleep(true);if(!wifiConfigured())esp_wifi_set_channel(6,WIFI_SECOND_CHAN_NONE);
}
void processWirelessRequest(const AudioRequest&r,uint32_t now){
 const uint8_t*p=r.packet;uint8_t sum=0;for(int i=0;i<20;i++)sum^=p[i];uint16_t seq=p[17]|uint16_t(p[18])<<8;
 xSemaphoreTake(lock,portMAX_DELAY);bool current=blePeer.current(r.epoch),duplicate=core.sequenceValid&&seq==core.lastSequence,ordered=!core.sequenceValid||int16_t(seq-core.lastSequence)>=0,idle=core.lamp.mode||core.live.phase==0||core.live.phase==4||core.live.phase==7;xSemaphoreGive(lock);
 if(!current)return;uint8_t pullResult=WiredPull::Success;bool ok=p[0]==0x6a&&p[1]==4&&!sum&&ordered&&p[2]<=BrDiag::CollectOp&&(!suiteActive()||p[2]==0||p[2]==6||p[2]==8||p[2]==10||p[2]==12);
 if(ok&&p[2]!=0&&p[2]!=6&&p[2]!=10&&p[2]!=12)wirelessTouched(); // the phone changes something, not only asks
 // Pending slot/MAC replicas must finish before another mutation or rebind.
 // Queries, cancellation and a same-sequence retry do not bypass the target.
 if(ok&&!duplicate&&optionsTransaction.busy()&&p[2]!=0&&p[2]!=2&&p[2]!=6&&p[2]!=10&&p[2]!=12&&p[2]!=WiredPull::Read&&p[2]!=BrDiag::CollectOp)ok=false;
 if(ok&&!duplicate)switch(p[2]){
 case BrDiag::CollectOp:{
#ifdef ARDUINO
  const uint8_t slot=p[3];ok=idle&&!managedHeld()&&!managedLocalWifi()&&slot<BUTTON_CAPACITY&&roster.entries[slot][6]&&sessions[slot].bound&&buttonReleases[slot]>=BrDiag::RadioRelease&&uint32_t(now-sessions[slot].seen)<600&&diagnosticLock&&diagnosticInbox;
  if(ok){if(xSemaphoreTake(diagnosticLock,0)!=pdTRUE){ok=false;break;}diagnosticSlot=slot;diagnosticEpoch=r.epoch;diagnosticTag=BrDiag::get32(p+4);diagnosticAt=now;diagnosticSent=now-1500;diagnosticActive=true;diagnosticRelay.reset(esp_random()|1,sessions[slot].boot);buttonExportCursor=BrDiag::Cursor();xSemaphoreGive(diagnosticLock);}
#else
  ok=false;
#endif
  break;}
 case WiredPull::Read:break;
 case WiredPull::Write:
  // Fixed pull-up: confirm Up, refuse anything else without changing pins.
  ok=WiredPull::valid(p[3]);if(!ok)pullResult=WiredPull::Invalid;break;
 case 4:{
  ok=idle&&!pairToken&&p[3]<BrainRadio::BUTTON_CAPACITY&&roster.entries[p[3]][6]&&ButtonOptions::valid(p+4)&&(ButtonOptions::pullMode(p[11])==options[p[3]].pull()||buttonReleases[p[3]]>=ButtonOptions::pullRelease)&&((p[5]<=7&&p[6]<=7&&p[7]<=7)||buttonReleases[p[3]]>=2160028);
#if defined(ARDUINO) && !defined(BR_NATIVE_LOCAL_FIXTURE)
  if(ok)ok=indicatorTable&&!badProfile[p[3]]&&quizFilesystemReady();
#endif
  if(ok)ok=storage&&optionsTransaction.commit(optionsJournal,p[3],roster.entries[p[3]],p+4);
  if(ok){
   options[p[3]]=optionsTransaction.target;
   if(!buttonEffects[p[3]].enabled)buttonEffects[p[3]].inherit(options[p[3]]);
   customOptions[p[3]]=true;configConfirmed[p[3]]=false;
   // The journal is already committed. Replica failure postpones cleanup,
   // never turns a durable accepted target into a rejection with stale RAM.
   optionsRetryAt=now;flushOptionsTransaction();sendOptions(p[3]);
  }
  break;
 }
 case 9:{
  ok=idle&&p[3]<BrainRadio::BUTTON_CAPACITY&&p[4]<3&&p[9]<=1&&(p[5]<=7||buttonReleases[p[3]]>=2160028)&&roster.entries[p[3]][6]&&roster.entries[p[3]][6]<=core.teamCount;
  if(ok){
   ButtonEffects next=buttonEffects[p[3]];memcpy(next.p+p[4]*4,p+5,4);next.p[12]=p[9];next.enabled=true;
#if defined(ARDUINO) && !defined(BR_NATIVE_LOCAL_FIXTURE)
   ok=storage&&writeSlot(p[3],nullptr,&next,-1,nullptr);
#else
   char key[8];snprintf(key,sizeof(key),"fx%u",p[3]);ok=storage&&next.save(radioPrefs,key);
#endif
   if(ok){buttonEffects[p[3]]=next;configConfirmed[p[3]]=false;sendOptions(p[3]);}
  }
  break;
 }
 case 11:case 12:{
  const uint8_t slot=p[3],stage=p[4];
  ok=indicatorTable&&slot<BUTTON_CAPACITY&&stage<StageCount&&roster.entries[slot][6]&&roster.entries[slot][6]<=HOST_ROLE+1;
  if(ok&&p[2]==11){
   IndicatorStyle next;memcpy(next.bytes,p+5,sizeof(next.bytes));char key[12];indicatorKey(key,slot,stage);
#if defined(ARDUINO) && !defined(BR_NATIVE_LOCAL_FIXTURE)
   ok=idle&&storage&&writeSlot(slot,nullptr,nullptr,stage,&next);
#else
   ok=idle&&storage&&next.save(radioPrefs,key);
#endif
   if(ok){indicatorTable->styles[slot][stage]=next;if(buttonReleases[slot]>=indicatorRelease)sendIndicatorStyle(slot,GameStage(stage));}
  }
  break;
 }
 case 10:ok=p[3]<BrainRadio::BUTTON_CAPACITY&&p[4]<3;break;
 case 5:{ok=idle&&p[3]<BrainRadio::BUTTON_CAPACITY&&roster.entries[p[3]][6]&&batteryMv[p[3]]>=3600&&batteryMv[p[3]]<=4500&&uint32_t(now-batteryAt[p[3]])<30000;if(ok){otaCode[p[3]]=(uint32_t(p[4])<<16)|(uint32_t(p[5])<<8)|p[6];otaUntil[p[3]]=now+30000;otaEpoch[p[3]]=r.epoch;otaSent[p[3]]=now-200;}break;}
 case 8:{uint32_t code=(uint32_t(p[4])<<16)|(uint32_t(p[5])<<8)|p[6];ok=idle&&startSuiteUpdate(code);break;}
 case 6:ok=p[3]<BrainRadio::BUTTON_CAPACITY&&roster.entries[p[3]][6];break;
 case 7:{ok=idle&&(p[3]==1||p[3]==2||p[3]==3);if(ok){ok=saveInput(p[3])||(scenarioReclaimStorage()&&saveInput(p[3]));if(ok)inputMode=p[3];}break;}
 case 0:ok=p[3]<BrainRadio::BUTTON_CAPACITY;break;
 case 1:{ok=idle&&(p[4]<core.teamCount||p[4]==HOST_ROLE)&&(p[3]<BrainRadio::BUTTON_CAPACITY||p[3]==255);int slot=p[3]==255?roster.freeSlot():p[3];ok=ok&&slot>=0;if(ok){pairSlot=slot;pairRole=p[4];pairEpoch=r.epoch;pairAt=now;pairToken=esp_random()|1;pairState=1;}break;}
 case 2:pairToken=0;pairState=5;break;
 case 3:{ok=idle&&p[3]<BrainRadio::BUTTON_CAPACITY;if(ok){ButtonRoster next=roster;memset(next.entries[p[3]],0,7);ok=save(next);if(ok){bool held=anyHostDown();if(roster.entries[p[3]][6]){feedback(roster.entries[p[3]],255,nullptr,0,128);esp_now_del_peer(roster.entries[p[3]]);}cancelReadback(p[3]);otaCode[p[3]]=0;roster=next;sessions[p[3]]=Slot();clearBattery(p[3]);if(held&&!anyHostDown())hostResetPending=true;hostExpired=true;pairState=6;pairToken=0;}}break;}
 }
 xSemaphoreTake(lock,portMAX_DELAY);if(blePeer.current(r.epoch)){if(ok){core.lastSequence=seq;core.sequenceValid=true;pendingSequence=seq;pendingAckEpoch=r.epoch;pendingAck=true;}else{rejectedSequence=seq;pendingRejectEpoch=r.epoch;pendingReject=true;}}xSemaphoreGive(lock);
 quizDiag(BrDiag::CommandResult,r.epoch,seq,p[0],ok?0:3,p[2]);
 if(!ok)quizLog("RADIO refused op=%u idle=%u update=%u options=%u storage=%u free=%u",unsigned(p[2]),unsigned(idle),unsigned(suiteActive()),unsigned(optionsTransaction.busy()),unsigned(storage),unsigned(settingsStorageAvailable()));
 if(ok&&(p[2]==6||p[2]==4))configReply(p[3],r.epoch);
 if(ok&&(p[2]==9||p[2]==10))effectsReply(p[3],p[4],r.epoch);
 if(ok&&(p[2]==11||p[2]==12))indicatorReply(p[3],p[4],r.epoch);
 if(p[2]==WiredPull::Read||p[2]==WiredPull::Write)wiredPullReply(r,ok?WiredPull::Success:pullResult==WiredPull::Success?WiredPull::Invalid:pullResult);else {
  // Scanning only visits occupied slots, so an unbound slot needs its
  // own empty row even when it was not the last slot used for pairing.
  if(ok&&(p[2]==0||p[2]==3))publishSlot(p[3],now,r.epoch);
  else if(ok&&(p[2]==1||p[2]==2))publishSlot(pairSlot,now,r.epoch);
  else status((p[2]==0||p[2]==3)?p[3]:pairSlot,now,r.epoch);
 }
}
// A lost edge makes the current receive batch ambiguous. Cancel host
// gestures and require neutral contact before admitting new game inputs.
static bool recoverRadioOverflow(){
 const uint32_t lost=droppedRx.exchange(0,std::memory_order_acq_rel);
 if(!lost)return false;
 totalDroppedRx+=lost;Rx ignored;
 for(unsigned i=0;i<64&&inbox&&xQueueReceive(inbox,&ignored,0)==pdTRUE;i++){}
 for(unsigned i=0;i<ButtonRoster::CAPACITY;i++)if(sessions[i].bound)releaseRequired[i]=true;
 hostExpired=false;hostCount=0;
 quizLog("RADIO RX overflow lost=%u total=%u",unsigned(lost),unsigned(totalDroppedRx));
 return true;
}
uint8_t pollWireless(uint8_t*teams,int&count,bool&cancelHost,uint32_t now){
 count=0;hostCount=0;cancelHost=false;servicePullReply();serviceReadback();serviceSlot(now);serviceOptionsTransaction(now);if(!inbox)return 0;
 if(recoverRadioOverflow()){cancelHost=true;return 0;}
 bool resetHost=hostResetPending;hostResetPending=false;
 // Freeze the input gate for this receive batch. A successful CLAIM can
 // clear pairToken part-way through it while old presses are still queued.
 const bool updating=suiteActive()||managedLocalWifi()||!radioCoordinator().normalTraffic();
 const bool muted=inputMode==1||pairToken||updating;
 radioMuted=muted;
 const bool phoneBoundary=managedLocalWifi()||radioCoordinator().mode()==RadioCoordinator::PhoneOta||radioCoordinator().mode()==RadioCoordinator::Restore;
 if(phoneBoundary){
  Rx ignored;for(unsigned i=0;i<64&&xQueueReceive(inbox,&ignored,0)==pdTRUE;++i){}
  cancelHost=anyHostDown()||hostResetPending||resetHost;hostExpired=false;
  for(unsigned i=0;i<ButtonRoster::CAPACITY;i++)if(sessions[i].down)releaseRequired[i]=true;
  return 0;
 }
 xSemaphoreTake(lock,portMAX_DELAY);
 const uint8_t teamCount=core.teamCount;
 xSemaphoreGive(lock);
 if(muted)resetHost|=anyHostDown();
 // Even a held contact that predates the smaller roster must go neutral
 // before a subsequent show can admit that physical button again.
 for(unsigned i=0;i<ButtonRoster::CAPACITY;i++)
  if(sessions[i].down&&(muted||!inRoster(roster.entries[i][6]-1,teamCount)))releaseRequired[i]=true;
 // Expire holds before refreshing seen timestamps from newly arrived packets.
 // Otherwise a late UP can finish a gesture whose link has already expired.
 bool heldHost=anyHostDown();
 for(unsigned i=0;i<ButtonRoster::CAPACITY;i++)if(sessions[i].expire(now)&&roster.entries[i][6]==HOST_ROLE+1&&!releaseRequired[i])hostExpired=true;
 if(heldHost&&!anyHostDown())resetHost=true;
 if(ready&&!esp_now_is_peer_exist(broadcast))ready=false;
 if(!ready&&radioCoordinator().driverRecoveryAllowed()&&!managedLocalWifi()&&!managedButtonWifi()&&uint32_t(now-lastInit)>=500){lastInit=now;if(WiFi.getMode()==WIFI_OFF)WiFi.mode(WIFI_STA);WiFi.setSleep(true);esp_now_deinit();ready=esp_now_init()==ESP_OK&&esp_now_register_recv_cb(receive)==ESP_OK&&peer(broadcast);}
 if(pairToken&&!owner(pairEpoch)){pairToken=0;pairState=0;}
 if(pairToken&&uint32_t(now-pairAt)>=30000)finishPairing(3,now);
 Rx r;for(int n=0;n<64&&xQueueReceive(inbox,&r,0)==pdTRUE;n++){
  if(ControllerCore::elapsed(now,r.at)>200)continue;int slot=roster.find(r.mac);uint8_t role=slot<0?255:roster.entries[slot][6]-1;
  if(r.legacy){if(slot>=0){recordBattery(slot,r.p,now);legacyFeedback(r,role);}continue;}
  if(r.p.type==CLAIM){
   if(lastClaimToken&&r.p.token==lastClaimToken&&r.p.boot==lastClaimBoot&&r.p.sequence==lastClaimSeq&&!memcmp(r.mac,lastClaimMac,6)){
    if(slot>=0&&role==lastClaimRole&&sessions[slot].bound&&sessions[slot].boot==r.p.boot)
     feedback(r.mac,lastClaimRole,&r.p,r.p.token);
    continue;
   }
   if(optionsTransaction.busy()||!pairToken||r.p.token!=pairToken||!r.p.down||!owner(pairEpoch))continue;
   // The selected role was valid when pairing began. A roster edit from an
   // older controller must not turn its delayed CLAIM into a nonexistent team.
   if(pairRole!=HOST_ROLE&&pairRole>=core.teamCount){finishPairing(4,now);continue;}
   ButtonRoster next=roster;if(!next.bind(pairSlot,r.mac,pairRole)||!managedNewBinding(r.mac)||!save(next)){finishPairing(4,now);continue;}
   bool held=anyHostDown();otaCode[pairSlot]=0;int old=roster.find(r.mac);if(old>=0){otaCode[old]=0;sessions[old]=Slot();clearBattery(old);hostExpired=true;}
   if(roster.entries[pairSlot][6]&&memcmp(roster.entries[pairSlot],r.mac,6)){feedback(roster.entries[pairSlot],255,nullptr,0,128);esp_now_del_peer(roster.entries[pairSlot]);}
   roster=next;options[pairSlot].p[7]=storedPull(r.mac);if(!customOptions[pairSlot])options[pairSlot].p[1]=pairRole==HOST_ROLE?3:0;if(!buttonEffects[pairSlot].enabled)buttonEffects[pairSlot].inherit(options[pairSlot]);sessions[pairSlot]=Slot();clearBattery(pairSlot);Packet h=make(HELLO,r.p.boot,0,pairRole,false,channel());sessions[pairSlot].hello(r.mac,h,now);sessions[pairSlot].sequence=r.p.sequence;sessions[pairSlot].acceptedDown=bool(r.p.down);if(held&&!anyHostDown())resetHost=true;
   lastClaimToken=pairToken;lastClaimBoot=r.p.boot;lastClaimSeq=r.p.sequence;lastClaimRole=pairRole;memcpy(lastClaimMac,r.mac,6);pairToken=0;pairState=2;hostExpired=true;feedback(r.mac,pairRole,&r.p,r.p.token);
   if(old>=0&&old!=pairSlot){cancelReadback(uint8_t(old));publishSlot(uint8_t(old),now,pairEpoch);}
   if(old!=pairSlot)cancelReadback(pairSlot);
   publishSlot(pairSlot,now,pairEpoch);
   continue;
  }
  if(r.p.type==HELLO){if(slot>=0){bool down=sessions[slot].down;bool changedBoot=sessions[slot].bound&&sessions[slot].boot!=r.p.boot;
    if(!sessions[slot].hello(r.mac,r.p,now))continue;
    if(changedBoot)clearBattery(slot);
    if(changedBoot)wirelessTouched(); // someone woke a resting button: call the others too
    recordBattery(slot,r.p,now);if(role==HOST_ROLE&&down&&!sessions[slot].down){hostExpired=true;if(!anyHostDown())resetHost=true;}}feedback(r.mac,role,&r.p,bootId);if(slot>=0){sendWakeContext(r.mac);sendOptions(slot);}continue;}
  if(slot<0||r.p.id!=role){feedback(r.mac,role,&r.p,0,128);continue;}
  auto& session=sessions[slot];
  if(updating&&(!session.bound||session.boot!=r.p.boot)){
   if(!session.hello(r.mac,r.p,now))continue;
   clearBattery(slot);
  }
  const bool parked=!inRoster(role,teamCount);
  const bool beforeHost=role==HOST_ROLE&&anyHostDown();
   const bool duplicate=session.bound&&session.boot==r.p.boot&&session.sequence==r.p.sequence;
   if(!updating&&roundState(r.p)&&(!duplicate||releaseRequired[slot])){
    xSemaphoreTake(lock,portMAX_DELAY);
    const bool game=radioQuizContextLocked();
    const bool valid=!parked&&!muted&&!releaseRequired[slot]&&acceptRoundInput(r.p,bootId,core.inputRound,core.live.phase,game);
    xSemaphoreGive(lock);
    if(!valid){session.rejectPress(r.mac,r.p,now,releaseRequired[slot]);feedback(r.mac,role,&r.p,WAKE_REJECT_TOKEN);continue;}
   }
   if(!updating&&wakeState(r.p)&&(!duplicate||releaseRequired[slot])){
    xSemaphoreTake(lock,portMAX_DELAY);
    const bool game=radioQuizContextLocked();
    const bool valid=!parked&&!muted&&!releaseRequired[slot]&&acceptWakeInput(r.p,role,bootId,core.generation,core.live.phase,game);
    xSemaphoreGive(lock);
    if(!valid){session.rejectPress(r.mac,r.p,now,releaseRequired[slot]);feedback(r.mac,role,&r.p,WAKE_REJECT_TOKEN);continue;}
   }
  const bool suppressed=parked||muted||releaseRequired[slot]||!managedGameplayAllowed(r.mac);
  const int changed=session.state(r.mac,r.p,now,suppressed);
  if(!changed)continue;
  recordBattery(slot,r.p,now);
  // A muted button reports a neutral contact with its current sequence.
  // An older sequence has already been rejected; a repeated DOWN cannot re-arm it.
  if(suppressed&&(!duplicate||!r.p.down)){
   session.down=r.p.down;
   releaseRequired[slot]=session.down;
  }
  if(updating){
   feedback(r.mac,role,&r.p);
   continue;
  }
  const bool edge=changed==2&&!suppressed;
  if(changed==2&&r.p.down)wirelessTouched();
  if(changed==2)quizDiag(BrDiag::RadioEdge,r.p.boot,r.p.sequence,role,r.p.down,edge);
  if(changed==2&&r.p.down)quizLog("RADIO DOWN slot=%d role=%u edge=%u input=%u pairing=%u updating=%u release=%u admitted=%u",slot,unsigned(role),unsigned(edge),unsigned(inputMode),unsigned(pairToken!=0),unsigned(updating),unsigned(releaseRequired[slot]),unsigned(managedGameplayAllowed(r.mac)));
  if(edge&&role<ControllerCore::TEAMS&&hostCount<64)
   hostEdges[hostCount++]={role,bool(r.p.down),r.at-(pressAgeEnabled?pressAge(r.p):0)};
  if(uint32_t(now-lastOptions[slot])>=1000){lastOptions[slot]=now;sendOptions(slot);}
  if(role==HOST_ROLE&&edge){const bool after=anyHostDown();if(beforeHost!=after&&hostCount<64)hostEdges[hostCount++]={HOST_ROLE,after,r.at};}
  if(edge&&r.p.down){
   inputPulses.fetch_or(1u<<6,std::memory_order_relaxed);
   if(role<ControllerCore::TEAMS&&count<BrainRadio::BUTTON_CAPACITY)teams[count++]=role;
  }
  feedback(r.mac,role,&r.p);
 }
 if(recoverRadioOverflow()){count=0;cancelHost=true;return 0;}
 uint8_t mask=0;
 for(unsigned i=0;i<BrainRadio::BUTTON_CAPACITY;i++){
  const uint8_t storedRole=roster.entries[i][6];
  if(sessions[i].expire(now)&&storedRole==HOST_ROLE+1&&!releaseRequired[i])hostExpired=true;
  if(storedRole&&inRoster(storedRole-1,teamCount)&&sessions[i].down&&!muted&&!releaseRequired[i]&&managedGameplayAllowed(roster.entries[i]))
   mask|=storedRole==HOST_ROLE+1?16:storedRole<=4?(1u<<(storedRole-1)):64;
 }
 if(mask&16)hostExpired=false;
 cancelHost=hostExpired||resetHost;hostExpired=false;
 for(unsigned i=0;i<BrainRadio::BUTTON_CAPACITY;i++)if(otaCode[i]&&int32_t(otaUntil[i]-now)>0&&uint32_t(now-otaSent[i])>=200){otaSent[i]=now;xSemaphoreTake(lock,portMAX_DELAY);bool idle=core.lamp.mode||core.live.phase==0||core.live.phase==4||core.live.phase==7;xSemaphoreGive(lock);if(!idle||!owner(otaEpoch[i])){otaCode[i]=0;continue;}sendOptions(i,true,otaCode[i]);}
 // Keep the ESP-NOW control plane responsive without flooding the shared
 // 2.4GHz radio. Buttons accept a 600ms liveness gap, so these intervals leave
 // ample margin while materially reducing collisions with BLE/Wi-Fi.
 static FeedbackCadence cadence;
 // A button can only play a round it has heard of, and lights up when told.
 // Announce every transition at once to all buttons instead of leaving it to
 // the next 50 ms beacon and the 200 ms light refresh: otherwise a quick press
 // is refused and one team sees "go" later than another. Broadcasts are not
 // acknowledged, hence three.
 static LiveAnnouncement announced;
 xSemaphoreTake(lock,portMAX_DELAY);
 const LiveAnnouncement live={core.inputRound,core.live.phase,core.live.team};
 xSemaphoreGive(lock);
 if(!(live==announced)){announced=live;beaconBurst=3;cadence.expedite();wirelessTouched();}
 bool waiting=pairToken||updating||optionsTransaction.busy();
#ifdef ARDUINO
 waiting|=diagnosticActive;
#endif
 for(unsigned i=0;i<BrainRadio::BUTTON_CAPACITY;i++)waiting|=otaCode[i]!=0;
 xSemaphoreTake(lock,portMAX_DELAY);
 const bool game=operatorArenaActive()||operatorCheckActive()||desktopActive()||(core.live.phase!=0&&core.live.phase!=7);
 xSemaphoreGive(lock);
 const uint32_t used=inputsUsedAt.load(); // may be newer than `now`: another task wrote it
 restOffered=RestPolicy::allowed(waiting,game,int32_t(now-used)<0?0:now-used);
 if(restOffered)restAt=now|1;
 if(ready&&uint32_t(now-lastBeacon)>=(beaconBurst?5u:50u)){lastBeacon=now;if(beaconBurst)--beaconBurst;sendWakeContext(broadcast);}
 if(ready)cadence.poll(now,[&](unsigned i){
   if(!roster.entries[i][6]||!sessions[i].bound||uint32_t(now-sessions[i].seen)>=1000)
     return false;
   if(buttonReleases[i]>=indicatorRelease)sendIndicatorState(i,now);
   else feedback(roster.entries[i],roster.entries[i][6]-1);
   return true;
 });
 publishRoster(now);
#ifdef ARDUINO
 if(diagnosticLock&&xSemaphoreTake(diagnosticLock,0)==pdTRUE){
  if(diagnosticActive){xSemaphoreTake(lock,portMAX_DELAY);bool idle=core.lamp.mode||core.live.phase==0||core.live.phase==4||core.live.phase==7;bool stillOwner=connected&&blePeer.current(diagnosticEpoch);xSemaphoreGive(lock);const bool valid=idle&&stillOwner&&!updating&&!pairToken&&diagnosticSlot<BUTTON_CAPACITY&&sessions[diagnosticSlot].bound&&sessions[diagnosticSlot].boot==diagnosticRelay.wireBoot;
   if(!valid||uint32_t(now-diagnosticAt)>=6500||diagnosticRelay.conflict){diagnosticActive=false;}
   else {DiagnosticRx d;for(int i=0;i<2&&xQueueReceive(diagnosticInbox,&d,0)==pdTRUE;i++){if(!memcmp(d.mac,roster.entries[diagnosticSlot],6))diagnosticRelay.accept(d.bytes,d.size);}
    if(diagnosticRelay.complete())diagnosticActive=false;
    else if(uint32_t(now-diagnosticSent)>=1500){diagnosticSent=now;Packet request=make(BUTTON_CONFIG,bootId,diagnosticRelay.token,roster.entries[diagnosticSlot][6]-1,false,channel());request.flags=BrDiag::Request;send(roster.entries[diagnosticSlot],request);}
   }
  }
  xSemaphoreGive(diagnosticLock);
 }
#endif
 if(inputMode==1){count=hostCount=0;mask=0;}
 return mask;
}
size_t buttonDiagnosticPage(uint8_t*out,uint32_t epoch,uint32_t now,bool idle){
#ifdef ARDUINO
 if(idle&&diagnosticLock&&xSemaphoreTake(diagnosticLock,0)==pdTRUE){if(epoch==diagnosticEpoch&&diagnosticSlot<BUTTON_CAPACITY&&!diagnosticActive&&diagnosticRelay.complete()){size_t n=BrDiag::page(out,buttonExportCursor,epoch,now,quizDiagBootId(),diagnosticRelay.total,0,[](uint32_t i,char&role,uint32_t&boot,BrDiag::Event&e){return BrDiag::decodeRecord(diagnosticRelay.records[i],role,boot,e);});BrDiag::put32(out+24,diagnosticTag);xSemaphoreGive(diagnosticLock);return n;}xSemaphoreGive(diagnosticLock);}
#endif
 BrDiag::header(out,0,0,0,0,BrDiag::PageBusy|BrDiag::PageEnd,0);return BrDiag::Header;
}
bool radioInputsMuted(){return radioMuted;}
uint8_t inputSourceMode(){return inputMode;}
bool wiredInputs(){return inputMode==1||inputMode==3;}  // 1 wired only, 2 wireless only, 3 both at once
void recordIndicatorPress(uint8_t team,bool early,uint16_t question,uint32_t now){
 if(team<ControllerCore::TEAMS){auto& press=indicatorPresses[team];press.at=now;press.question=question;press.cue=early?Early:Accepted;}
}
int wirelessEvents(BrainRadio::InputEvent*out){for(int i=0;i<hostCount;i++)out[i]=hostEdges[i];return hostCount;}
bool canStartScenarioRoster(uint8_t n){
 return n&&n<=ControllerCore::TEAMS&&!optionsTransaction.busy()&&!pairToken;
}
bool canResizeTeams(uint8_t n){
 if(optionsTransaction.busy()||(pairToken&&pairRole!=HOST_ROLE&&pairRole>=n))return false;
 // Re-enabling parked slots one by one never removes an active binding.
 if(n>=core.teamCount)return n<=ControllerCore::TEAMS;
 for(unsigned i=0;i<ButtonRoster::CAPACITY;i++)
  if(roster.entries[i][6]&&roster.entries[i][6]!=HOST_ROLE+1&&roster.entries[i][6]>n)return false;
 return true;
}
// Do not move a live binding or a role whose pairing is still in progress.
bool canRemoveTeam(uint8_t index){return !pairToken&&canResizeTeams(index);}
bool wirelessHealthy(){return ready;}
// A press, a command or an opened pult: buttons that rest are wanted again.
void wirelessTouched(){inputsUsedAt.store(millis());}
unsigned buttonHealth(ButtonHealth*out,unsigned capacity,uint32_t now){
 unsigned n=0;
 for(unsigned i=0;i<ButtonRoster::CAPACITY&&i<BrainRadio::BUTTON_CAPACITY&&n<capacity;i++){
  const auto &entry=roster.entries[i];if(!entry[6])continue;
  // Same smoothed rules as the phone's status frame (LinkDisplay.h).
  const bool linked=shownLinked(i,now);
  const uint32_t sleepWindow=(uint32_t(options[i].p[8])+10u)*1000u;
  const bool sleeping=!linked&&(napping(i,now)||((powerFlags[i]&1)&&sessions[i].bound&&uint32_t(now-sessions[i].seen)<sleepWindow));
  const uint16_t mv=shownBattery(i,now);
  out[n++]={uint8_t(entry[6]-1),linked,sleeping,int8_t(mv?BrainRadio::batteryPercent(mv):-1)};
 }
 return n;
}
unsigned suiteRoster(uint8_t (*out)[6]){unsigned n=0;for(unsigned i=0;i<ButtonRoster::CAPACITY;i++)if(roster.entries[i][6])memcpy(out[n++],roster.entries[i],6);return n;}
bool suiteNodeReady(const uint8_t*m){int i=roster.find(m);return i>=0&&batteryMv[i]>=3600&&batteryMv[i]<=4500&&uint32_t(millis()-batteryAt[i])<30000;}
uint32_t suiteNodeVersion(const uint8_t*m){int i=roster.find(m);return i>=0&&uint32_t(millis()-buttonVersionAt[i])<30000?buttonReleases[i]:0;}
bool suiteNodeEvidence(const uint8_t*m,uint32_t&release,uint32_t&boot){
 release=boot=0;int i=roster.find(m);if(i<0)return false;
 if(sessions[i].bound&&ButtonOtaEvidence::fresh(buttonReleases[i],sessions[i].boot,uint32_t(millis()-buttonVersionAt[i]))){
  release=buttonReleases[i];boot=sessions[i].boot;
 }
 return true;
}
void suiteForgetNodeVersion(const uint8_t*m){int i=roster.find(m);if(i>=0){buttonReleases[i]=0;buttonVersionAt[i]=0;}}
bool suiteSend(const uint8_t*m,const uint8_t*b,size_t n){return peer(m)&&esp_now_send(m,b,n)==ESP_OK;}

void managedPrepareLegacyNode(const uint8_t*m){int i=roster.find(m);if(i>=0&&!managedGameplayAllowed(m))feedback(m,roster.entries[i][6]-1);}

}
