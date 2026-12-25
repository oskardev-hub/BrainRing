from pathlib import Path
import subprocess,tempfile
root=Path(__file__).resolve().parents[2];u=root/'BrainRing/src/runtime'
source=(u/'WirelessRuntime.cpp').read_text()
source='\n'.join(l for l in source.splitlines() if not l.startswith('#include'))
stub=r'''
#define BRAINRING_WIRELESS 1
#include <cstdint>
#define BRAINRING_FIXED_PIN 13
#define BRAINRING_FIXED_COUNT 56
#include "TaskMemory.h"
#include "ControllerCore.h"
#include "BlePeer.h"
#include "WiredPull.h"
#include "WirelessOptionsTransaction.h"
#include "DiagnosticRadio.h"
template<class... T> void quizDiag(T...){}
#include "ModeGate.h"
#include <cstdio>
#include <cstring>
#include <atomic>
#include <deque>
#include <vector>
#include <cassert>
#include <string>
#include <map>
#include <set>
uint32_t clockMs=1000; uint32_t millis(){return clockMs;}
#define ESP_OK 0
#define ESP_ERR_ESPNOW_NOT_INIT -1
using esp_err_t=int;
using gpio_num_t=int;enum gpio_pull_mode_t{GPIO_PULLUP_ONLY,GPIO_FLOATING};
std::map<int,gpio_pull_mode_t> gpioModes;
int gpio_set_pull_mode(int pin,gpio_pull_mode_t mode){gpioModes[pin]=mode;return ESP_OK;}
#define WIFI_OFF 0
#define WIFI_STA 1
#define WIFI_AP_STA 3
#define WIFI_IF_STA 0
#define pdTRUE 1
#define portMAX_DELAY 1
using wifi_second_chan_t=int;
struct Q { size_t size, limit; std::deque<std::vector<uint8_t>> entries; };
using QueueHandle_t=Q*;
QueueHandle_t xQueueCreate(size_t n,size_t s){return new Q{s,n,{}};}
int xQueueSend(Q*q,const void*p,int){if(q->entries.size()>=q->limit)return 0;q->entries.emplace_back((const uint8_t*)p,(const uint8_t*)p+q->size);return 1;}
int xQueueReceive(Q*q,void*p,int){if(q->entries.empty())return 0;memcpy(p,q->entries.front().data(),q->size);q->entries.pop_front();return 1;}
unsigned uxQueueMessagesWaiting(Q*q){return unsigned(q->entries.size());}
void xSemaphoreTake(int,int){} void xSemaphoreGive(int){}
struct Name {const char*c_str(){return "MAC";}};
using WiFiEvent_t=int;struct WiFiEventInfo_t{};
const int ARDUINO_EVENT_WIFI_STA_START=1,ARDUINO_EVENT_WIFI_STA_STOP=2;
struct Wifi { template<class F>void onEvent(F){} int modeValue=1;void mode(int n){modeValue=n;}int getMode(){return modeValue;}void setSleep(bool enabled){assert(enabled);}Name macAddress(){return {};}} WiFi;
struct esp_now_peer_info_t {uint8_t peer_addr[6];int channel,ifidx;};
int esp_wifi_set_channel(int,int){return 0;}
std::set<std::string> peerSet;unsigned peakPeers=0;
int esp_now_del_peer(const uint8_t*m){peerSet.erase(std::string((const char*)m,6));return 0;}
#define WIFI_SECOND_CHAN_NONE 0
int esp_wifi_get_channel(uint8_t*c,int*s){*c=6;*s=0;return 0;}
bool peers=false;int initCount=0;
int esp_now_init(){++initCount;return 0;}int esp_now_deinit(){peers=false;peerSet.clear();return 0;}
bool esp_now_is_peer_exist(const uint8_t*m){return peerSet.count(std::string((const char*)m,6));}
int esp_now_add_peer(esp_now_peer_info_t*p){peerSet.insert(std::string((const char*)p->peer_addr,6));if(peerSet.size()>peakPeers)peakPeers=peerSet.size();assert(peerSet.size()<=20);peers=true;return 0;}
std::vector<std::vector<uint8_t>> radioSends;
int esp_now_send(const uint8_t*,const uint8_t*p,size_t n){radioSends.emplace_back(p,p+n);return 0;}
using Callback=void(*)(const uint8_t*,const uint8_t*,int); Callback cb;
int esp_now_register_recv_cb(Callback c){cb=c;return 0;}
uint32_t esp_random(){static uint32_t n=123;return n+=100;}
template<class...T> void quizLog(const char*,T...){}
struct String:std::string {using std::string::string;String(int i):std::string(std::to_string(i)){}String(std::string s):std::string(s){}};
struct Preferences {
 unsigned char getUChar(const char*k,unsigned char d){return data[k].size()==1?data[k][0]:d;}size_t putUChar(const char*k,unsigned char v){return putBytes(k,&v,1);}bool fail=false;
 std::map<std::string,std::vector<uint8_t>> data;
 bool begin(const char*,bool){return true;}
 bool remove(const char*k){data.erase(k);return true;}
 size_t getBytesLength(const char*k){return data[k].size();}
 size_t getBytes(const char*k,void*p,size_t n){if(data[k].size()!=n)return 0;memcpy(p,data[k].data(),n);return n;}
 size_t putBytes(const char*k,const void*p,size_t n){if(fail)return 0;data[k]=std::vector<uint8_t>((const uint8_t*)p,(const uint8_t*)p+n);return n;}
};
struct Tx {std::vector<uint8_t> status;void notify(const uint8_t*p,size_t n){status.assign(p,p+n);}} txObject;
namespace BrainRingRuntime {struct ButtonHealth {uint8_t role;bool linked,sleeping;int8_t percent;};bool managedReceive(const uint8_t*,const uint8_t*,int){return false;}
bool managedGameplayAllowed(const uint8_t*){return true;}
bool managedNewBinding(const uint8_t*){return true;}
bool managedLocalWifi(){return false;}bool managedButtonWifi(){return false;}
// Dropping spare game copies is what makes a refused write possible again.
unsigned reclaimed=0;bool reclaimFrees=false;void (*afterReclaim)()=nullptr;
bool scenarioReclaimStorage(){++reclaimed;if(reclaimFrees)afterReclaim();return reclaimFrees;}
size_t settingsStorageAvailable(){return 0;}
bool desktopAllowsButtonWake(){return true;}
bool checkingButtons=false;
bool operatorCheckActive(){return checkingButtons;}bool operatorArenaActive(){return false;}bool desktopActive(){return false;}void wirelessTouched();
bool notifyFrame(const uint8_t*p,size_t n,uint32_t epoch=0xffffffff){txObject.notify(p,n);return true;}
bool suiteReceive(const uint8_t*,const uint8_t*,int){return false;}bool maintenance=false;bool suiteActive(){return maintenance;}bool startSuiteUpdate(uint32_t){return true;}bool wifiConfigured(){return false;}struct AudioRequest{uint8_t packet[20];uint32_t epoch;};bool pendingAck=false,pendingReject=false;uint16_t pendingSequence=0,rejectedSequence=0;uint32_t pendingAckEpoch=0,pendingRejectEpoch=0;bool otaActive(){return false;}void otaSetup(){}void otaLoop(uint32_t){}bool otaReceive(const uint8_t*,const uint8_t*,int){return false;}int otaCalls=0;bool otaControl(const uint8_t*,uint8_t,const uint8_t [5][6]){++otaCalls;return false;}bool prepareRadioCoexistence(){WiFi.setSleep(true);return true;}std::atomic<uint8_t> bleStartupState{2};bool connected=true;Tx *tx=&txObject;int lock=0;ControllerCore core;BlePeer blePeer;Preferences preferences;ModeGate modeGate;const uint8_t BUTTON_PINS[4]={8,9,6,7};const uint8_t RESET_PIN=2;std::atomic<uint32_t> inputPulses{0};}
#include "ButtonRoster.h"
#include "BatteryLevel.h"
#include "LinkDisplay.h"
#include "ButtonNap.h"
#include "ButtonOptions.h"
#include "QuizFeedback.h"
#include "ButtonVersion.h"
#include "ButtonEffects.h"
#include "GameIndicator.h"
#include "RadioCoordinator.h"
#include "ButtonOtaEvidence.h"
#include "RoundInputGuard.h"
#include "FeedbackCadence.h"
#include "ButtonInputRuntime.h"
'''
main=r'''
using namespace BrainRadio;using namespace BrainRingRuntime;
uint8_t mac[6]={2,2,3,4,5,6};uint8_t teams[128];int count;bool cancel;
uint8_t poll(){return pollWireless(teams,count,cancel,clockMs);}
void feed(Packet p){seal(p);cb(mac,(const uint8_t*)&p,sizeof(p));poll();}
void expectEdge(bool down,unsigned role){InputEvent events[64];int n=wirelessEvents(events);assert(n==1&&events[0].down==down&&events[0].id==role);}
int main(){
 blePeer.connect(7);initializeWiredPull();initializeWireless();poll();assert(cb);
 // Exercise the actual firmware handler, persisted GPIO state and correlated reply.
 auto pullRequest=[&](uint8_t op,uint8_t mode,uint16_t seq,uint8_t token){AudioRequest r={};r.epoch=blePeer.epoch;r.packet[0]=0x6a;r.packet[1]=4;r.packet[2]=op;r.packet[3]=mode;r.packet[4]=token;r.packet[17]=seq&255;r.packet[18]=seq>>8;ControllerCore::checksum(r.packet);processWirelessRequest(r,clockMs);assert(txObject.status.size()==20);assert(txObject.status[14]==WiredPull::Marker&&txObject.status[4]==token);};
 preferences.putUChar("wiredPull",0);initializeWiredPull();assert(wiredPull==1&&gpioModes[8]==GPIO_PULLUP_ONLY&&gpioModes[2]==GPIO_PULLUP_ONLY&&preferences.getUChar("wiredPull",9)==9);
 core.lamp.mode=true;pullRequest(13,1,1,17);assert(txObject.status[3]==1&&txObject.status[15]==1&&gpioModes[8]==GPIO_PULLUP_ONLY);
 core.lamp.mode=false;core.live.phase=2;pullRequest(13,0,2,18);assert(txObject.status[3]==4&&txObject.status[15]==1&&gpioModes[8]==GPIO_PULLUP_ONLY);
 pullRequest(14,0,3,19);assert(txObject.status[3]==1&&txObject.status[15]==1);
 core.live.phase=4;pullRequest(13,0,4,20);assert(txObject.status[3]==4&&txObject.status[15]==1&&gpioModes[8]==GPIO_PULLUP_ONLY);
 puts("PASS fixed pull-up: old setting dropped, off refused, correlated read");
 { // Full settings storage, as on the lamp after a long game (24 Dec log):
  // repeating the input choice needs no write, a new choice and the roster
  // succeed once spare game copies are gone, and a true failure changes nothing.
  uint16_t seq=100;auto ask=[&](uint8_t op,uint8_t value){AudioRequest r={};r.epoch=blePeer.epoch;r.packet[0]=0x6a;r.packet[1]=4;r.packet[2]=op;r.packet[3]=value;r.packet[17]=++seq&255;r.packet[18]=seq>>8;for(int i=0;i<19;++i)r.packet[19]^=r.packet[i];pendingReject=pendingAck=false;processWirelessRequest(r,clockMs);return pendingAck&&!pendingReject;};
  radioPrefs.fail=true;inputMode=2;reclaimed=0;
  assert(ask(7,2)&&inputMode==2&&!reclaimed);
  assert(!ask(7,3)&&inputMode==2&&reclaimed==1);
  afterReclaim=[]{radioPrefs.fail=false;};reclaimFrees=true;assert(ask(7,3)&&inputMode==3&&radioPrefs.getUChar("input",0)==3);
  radioPrefs.fail=true;ButtonRoster next=roster;assert(next.bind(5,mac,1)&&save(next));radioPrefs.fail=false;
  assert(save(roster)&&ask(7,2));reclaimFrees=false;
  puts("PASS full storage: input choice and pairing survive, a refused write changes nothing");
 }inputMode=2;core.lamp.mode=false;core.live.phase=2;
 assert(roster.bind(0,mac,0));feed(make(HELLO,9,0,0,false,6));
 ButtonContact contact;ButtonDelivery delivery;contact.reset(false,clockMs);
 assert(contact.sample(true,clockMs));clockMs+=2;assert(contact.commit(clockMs));
 assert(delivery.push({1,clockMs,contact.downForRadio(),STATE,0,{}}));
 auto e=delivery.front();auto down=make(STATE,9,e.sequence,0,e.down,6);
 feed(down);assert(count==1);expectEdge(true,0);feed(down);assert(count==0);
 auto neutral=make(STATE,9,1,0,false,6);feed(neutral);assert(sessions[0].down);
 maintenance=true;poll();assert(releaseRequired[0]);
 contact.suppress();feed(neutral);assert(!sessions[0].down&&!releaseRequired[0]&&count==0);
 InputEvent events[64];assert(wirelessEvents(events)==0);
 maintenance=false;feed(down);assert(count==0&&!sessions[0].down);
 assert(contact.sample(false,clockMs));clockMs+=20;assert(contact.commit(clockMs));
 feed(make(STATE,9,2,0,false,6));assert(count==0);
 assert(contact.sample(true,clockMs));clockMs+=2;assert(contact.commit(clockMs));
 feed(make(STATE,9,3,0,contact.downForRadio(),6));assert(count==1);expectEdge(true,0);
 // Host cancellation must not award or finish a held gesture.
 mac[5]=7;assert(roster.bind(1,mac,HOST_ROLE));feed(make(HELLO,10,0,HOST_ROLE,false,6));
 feed(make(STATE,10,1,HOST_ROLE,true,6));expectEdge(true,HOST_ROLE);
 maintenance=true;poll();assert(cancel);
 feed(make(STATE,10,1,HOST_ROLE,false,6));assert(wirelessEvents(events)==0&&!sessions[1].down);
 maintenance=false;feed(make(STATE,10,1,HOST_ROLE,true,6));assert(wirelessEvents(events)==0);
 feed(make(STATE,10,2,HOST_ROLE,true,6));expectEdge(true,HOST_ROLE);
 feed(make(STATE,10,3,HOST_ROLE,false,6));expectEdge(false,HOST_ROLE);
 // Overflow must never turn a truncated HOST gesture into a verdict.
 feed(make(STATE,10,4,HOST_ROLE,true,6));expectEdge(true,HOST_ROLE);
 auto noisy=make(STATE,10,5,HOST_ROLE,false,6);seal(noisy);
 for(unsigned i=0;i<65;i++)cb(mac,(const uint8_t*)&noisy,sizeof(noisy));
 assert(droppedRx.load()==1);assert(!poll()&&cancel&&count==0&&wirelessEvents(events)==0);
 assert(totalDroppedRx==1&&releaseRequired[1]&&releaseRequired[0]);
 feed(make(STATE,10,6,HOST_ROLE,true,6));assert(wirelessEvents(events)==0);
 feed(make(STATE,10,7,HOST_ROLE,false,6));assert(wirelessEvents(events)==0&&!releaseRequired[1]);
 feed(make(STATE,10,8,HOST_ROLE,true,6));expectEdge(true,HOST_ROLE);
 feed(make(STATE,10,9,HOST_ROLE,false,6));expectEdge(false,HOST_ROLE);
 // A paired team's actual round-tagged traffic reaches button check in the
 // final phase, and delayed or duplicate traffic cannot leak out of the check.
 clockMs+=100;core.finishGame(clockMs);
 mac[5]=8;assert(roster.bind(2,mac,1));
 feed(make(HELLO,11,0,1,false,6));
 auto wakeContext=[&] {
   sendWakeContext(mac);
   Packet result;
   assert(decode(radioSends.back().data(),radioSends.back().size(),result));
   assert(roundBeacon(result)&&result.phase==7);
   return result;
 };
 assert(!wakeContext().quiz);
 checkingButtons=true;
 auto beacon=wakeContext();
 assert(beacon.quiz);
 auto checkDown=make(STATE,11,1,1,true,6);markRoundState(checkDown,beacon);
 feed(checkDown);expectEdge(true,1);
 feed(checkDown);assert(wirelessEvents(events)==0);
 feed(make(STATE,11,2,1,false,6));expectEdge(false,1);
 auto wakeDown=make(STATE,11,3,1,true,6);markWakeState(wakeDown,beacon);
 feed(wakeDown);expectEdge(true,1);
 feed(make(STATE,11,4,1,false,6));expectEdge(false,1);
 checkingButtons=false;
 assert(!wakeContext().quiz);
 auto delayed=make(STATE,11,5,1,true,6);markRoundState(delayed,beacon);
 feed(delayed);assert(wirelessEvents(events)==0&&releaseRequired[2]);
 puts("PASS wireless final-stage button check: round and wake presses, duplicate and late down excluded");
 puts("PASS bounded actual receiver overflow: no partial batch, host canceled, release required, fresh input");
 puts("PASS actual receiver + button contact/delivery: legacy neutral cancellation, duplicate DOWN rejection, fresh press, host cancellation without verdict");
}
'''
with tempfile.TemporaryDirectory() as d:
 p=Path(d)/'receiver.cpp';p.write_text(stub+source+main);b=Path(d)/'receiver'
 subprocess.run(['g++','-std=c++11','-I'+str(root/'WirelessCommon'),'-I'+str(u),str(p),'-o',str(b)],check=True)
 subprocess.run([str(b)],check=True)
