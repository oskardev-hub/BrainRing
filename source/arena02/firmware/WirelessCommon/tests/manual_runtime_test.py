from pathlib import Path
import tempfile,subprocess
root=Path(__file__).resolve().parents[2];u=root/'BrainRing/src/runtime'
source=(u/'WirelessRuntime.cpp').read_text().replace('#include "RuntimeContext.h"','').replace('#include "OtaBootHealth.h"','namespace BrainOta {struct BootHealth {bool ready=true;void poll(bool,uint32_t){}};}')
stub=r'''
#define BRAINRING_WIRELESS 1
#include <cstdint>
#define BRAINRING_FIXED_PIN 13
#define BRAINRING_FIXED_COUNT 56
#include "ControllerCore.h"
#include "BlePeer.h"
#include <cstdio>
#include <cstring>
#include <atomic>
#include <deque>
#include <vector>
#include <cassert>
#include <string>
#include <map>
uint32_t clockMs=1000; uint32_t millis(){return clockMs;}
#define ESP_OK 0
#define ESP_ERR_ESPNOW_NOT_INIT -1
using esp_err_t=int;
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
void xSemaphoreTake(int,int){} void xSemaphoreGive(int){}
struct Name {const char*c_str(){return "MAC";}};
using WiFiEvent_t=int;struct WiFiEventInfo_t{};
const int ARDUINO_EVENT_WIFI_STA_START=1,ARDUINO_EVENT_WIFI_STA_STOP=2;
struct Wifi { template<class F>void onEvent(F){} int modeValue=1;void mode(int n){modeValue=n;}int getMode(){return modeValue;}void setSleep(bool){}Name macAddress(){return {};}} WiFi;
struct esp_now_peer_info_t {uint8_t peer_addr[6];int channel,ifidx;};
int esp_wifi_get_channel(uint8_t*c,int*s){*c=6;*s=0;return 0;}
bool peers=false;int initCount=0;
int esp_now_init(){++initCount;return 0;}int esp_now_deinit(){peers=false;return 0;}
bool esp_now_is_peer_exist(const uint8_t*){return peers;}
int esp_now_add_peer(esp_now_peer_info_t*){peers=true;return 0;}
std::vector<std::vector<uint8_t>> radioSends;
int esp_now_send(const uint8_t*,const uint8_t*p,size_t n){radioSends.emplace_back(p,p+n);return 0;}
using Callback=void(*)(const uint8_t*,const uint8_t*,int); Callback cb;
int esp_now_register_recv_cb(Callback c){cb=c;return 0;}
uint32_t esp_random(){static uint32_t n=123;return ++n;}
template<class...T> void quizLog(const char*,T...){}
struct String:std::string {using std::string::string;String(int i):std::string(std::to_string(i)){}String(std::string s):std::string(s){}};
struct Preferences {
 bool fail=false;
 std::map<std::string,std::vector<uint8_t>> data;
 bool begin(const char*,bool){return true;}
 bool remove(const char*k){data.erase(k);return true;}
 size_t getBytesLength(const char*k){return data[k].size();}
 size_t getBytes(const char*k,void*p,size_t n){if(data[k].size()!=n)return 0;memcpy(p,data[k].data(),n);return n;}
 size_t putBytes(const char*k,const void*p,size_t n){if(fail)return 0;data[k]=std::vector<uint8_t>((const uint8_t*)p,(const uint8_t*)p+n);return n;}
};
struct Tx {std::vector<uint8_t> status;void notify(const uint8_t*p,size_t n){status.assign(p,p+n);}} txObject;
namespace BrainRingRuntime {bool otaActive(){return false;}void otaSetup(){}void otaLoop(uint32_t){}bool otaReceive(const uint8_t*,const uint8_t*,int){return false;}int otaCalls=0;bool otaControl(const uint8_t*,uint8_t,const uint8_t [5][6]){++otaCalls;return false;}bool prepareRadioCoexistence(){WiFi.setSleep(true);return true;}std::atomic<uint8_t> bleStartupState{2};bool connected=true;Tx *tx=&txObject;int lock=0;ControllerCore core;BlePeer blePeer;std::atomic<uint32_t> inputPulses{0};}
'''
main=r'''
using namespace BrainRadio;using namespace BrainRingRuntime;
uint8_t mac[6]={2,2,3,4,5,6};int count;InputEvent events[16];
void poll(){wirelessPoll(events,count,clockMs);}
void feed(Packet p){seal(p);cb(mac,(const uint8_t*)&p,sizeof(p));}
void control(int action,int target,uint32_t token){uint8_t p[20]={0x64,1,uint8_t(action),uint8_t(target)};memcpy(p+4,&token,4);p[17]=uint8_t(token);for(int i=0;i<19;++i)p[19]^=p[i];assert(wirelessCommand(p,blePeer.epoch));poll();}
int main(){
 blePeer.connect(7);core.lamp.mode=false;wirelessSetup();poll();
 uint8_t ota[20]={0x68,1,1};ota[17]=77;for(int i=0;i<19;i++)ota[19]^=ota[i];
 bootHealth.ready=false;assert(wirelessCommand(ota,blePeer.epoch));poll();assert(otaCalls==0);
 bootHealth.ready=true;assert(wirelessCommand(ota,blePeer.epoch));poll();assert(otaCalls==1);

 core.live.phase=3;core.queueCount=1;core.queue[0]=0;feedback(mac,0);Packet visual;assert(decode(radioSends.back().data(),radioSends.back().size(),visual)&&bool(visual.flags&16));
 core.queueCount=0;core.live.phase=0;core.falseStartSeenMask=1;feedback(mac,0);assert(decode(radioSends.back().data(),radioSends.back().size(),visual)&&bool(visual.flags&32));core.falseStartSeenMask=0;
 // Unknown universal buttons connect without silently taking a team.
 feed(make(HELLO,9,0,255,false,6));poll();assert(assignments.used==0);
 assert(!radioSends.empty());Packet ack;assert(decode(radioSends.back().data(),radioSends.back().size(),ack)&&ack.id==255);
 control(0,2,100);assert(pairState==1&&pairToken);uint32_t token=pairToken;
 Packet claim=make(CLAIM,9,1,255,true,6);claim.token=token;
 feed(claim);poll();assert(count==0&&pairState==2&&assignments.find(mac)==2&&pairToken==0);
 // Duplicate retries are ACKed without a second write or game input.
 uint32_t generation=journal.generation;feed(claim);poll();assert(count==0&&journal.generation==generation);
 // A normal press is attributed to the chosen role.
 feed(make(STATE,9,2,2,false,6));poll();feed(make(STATE,9,3,2,true,6));poll();assert(count==1&&events[0].id==2);
 // Move the very same MAC from team to host; pairing press is consumed.
 control(0,4,101);claim=make(CLAIM,9,4,2,true,6);claim.token=pairToken;feed(claim);poll();
 assert(count==0&&assignments.find(mac)==4&&!(assignments.used&4));
 // A different physical button replaces HOST; old MAC loses its assignment.
 uint8_t oldMac[6];memcpy(oldMac,mac,6);mac[5]=44;control(0,4,102);claim=make(CLAIM,19,1,255,true,6);claim.token=pairToken;feed(claim);poll();
 assert(assignments.find(mac)==4&&assignments.find(oldMac)<0);
 // Failed flash write retains the previous durable HOST.
 mac[5]=55;control(0,4,103);radioPrefs.fail=true;claim=make(CLAIM,29,1,255,true,6);claim.token=pairToken;feed(claim);poll();radioPrefs.fail=false;
 assert(pairState==4&&assignments.find(mac)<0);mac[5]=44;assert(assignments.find(mac)==4);
 // Reboot restores only the durable map.
 assignments=AutoPairing();wirelessSetup();poll();assert(assignments.find(mac)==4&&assignments.used==16);
 control(0,0,104);clockMs+=30001;poll();assert(pairState==3&&pairToken==0&&assignments.find(mac)==4);
 // Pair mode cannot be armed during an answer.
 core.live.phase=3;control(0,0,105);assert(pairState==7&&!pairToken);core.live.phase=0;
 control(0,0,106);++blePeer.epoch;poll();assert(pairState==5&&!pairToken);
 // Arming/cancelling another slot must not break already connected buttons.
 uint8_t existing[6]={2,2,3,4,5,66};assignManual(assignments,0,existing);memcpy(mac,existing,6);
 feed(make(HELLO,90,0,255,false,6));poll();
 control(0,1,200);control(1,1,201);
 feed(make(STATE,90,1,0,true,6));poll();assert(count==1&&events[0].id==0);
 feed(make(STATE,90,2,0,false,6));poll();
 control(2,0,202);mac[5]=44;
 // Custom HOST LED settings are committed before acknowledgement and survive reboot.
 HostLight custom;custom.idle=3;custom.press=5;custom.color=0x123456;custom.pressColor=0xabcdef;custom.period=8000;custom.duration=9000;custom.trigger=2;custom.gameOnly=false;
 uint8_t led[20];custom.encode(led,0x66);led[17]=10;led[19]=0;for(int i=0;i<19;++i)led[19]^=led[i];
 assert(wirelessCommand(led,blePeer.epoch));poll();assert(hostLight.idle==3&&hostLight.duration==9000&&hostLight.color==0x123456);
 hostLight=HostLight();wirelessSetup();poll();assert(hostLightStore.load(hostLight)&&hostLight.press==5&&hostLight.trigger==2);
 custom.idle=7;custom.encode(led,0x66);led[17]=11;led[19]=0;for(int i=0;i<19;++i)led[19]^=led[i];
 radioPrefs.fail=true;assert(wirelessCommand(led,blePeer.epoch));poll();radioPrefs.fail=false;assert(hostLight.idle==3);
 // Unpair is durable and survives a subsequent reboot.
 control(2,4,107);assert(assignments.used==0&&pairState==6);assignments=AutoPairing();wirelessSetup();poll();assert(assignments.used==0);
 puts("PASS actual RADIO5 receiver: manual unknown discovery, bind via press, duplicate ACK, no gameplay during pairing, move TEAM->HOST, replace HOST, storage failure rollback, reboot, timeout, active-game refusal, session cancellation, durable unpair");
}
'''
with tempfile.TemporaryDirectory() as d:
 p=Path(d)/'receiver.cpp';p.write_text(stub+source+main);b=Path(d)/'receiver'
 subprocess.run(['g++','-std=c++11','-I'+str(root/'WirelessCommon'),'-I'+str(u),str(p),'-o',str(b)],check=True);subprocess.run([str(b)],check=True)
