from pathlib import Path
import subprocess, tempfile
root=Path(__file__).resolve().parents[2]
source=(root/'BrainRing/src/runtime/WirelessRuntime.cpp').read_text()
source=source.replace('#include "RuntimeContext.h"','').replace('#include "RadioProtocol.h"', '#include "'+str(root/'WirelessCommon/RadioProtocol.h')+'"')
source=source.replace('#include "AutoPairing.h"', '#include "'+str(root/'WirelessCommon/AutoPairing.h')+'"')
stub=r'''
#define BRAINRING_WIRELESS 1
#include <cstdint>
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
uint32_t esp_random(){return 123;}
template<class...T> void quizLog(const char*,T...){}
struct String:std::string {using std::string::string;String(int i):std::string(std::to_string(i)){}String(std::string s):std::string(s){}};
struct Preferences {
 bool fail=false;
 std::map<std::string,std::vector<uint8_t>> data;
 bool begin(const char*,bool){return true;}
 size_t getBytesLength(const char*k){return data[k].size();}
 size_t getBytes(const char*k,void*p,size_t n){if(data[k].size()!=n)return 0;memcpy(p,data[k].data(),n);return n;}
 size_t putBytes(const char*k,const void*p,size_t n){if(fail)return 0;data[k]=std::vector<uint8_t>((const uint8_t*)p,(const uint8_t*)p+n);return n;}
};
struct Tx {std::vector<uint8_t> status;void notify(const uint8_t*p,size_t n){status.assign(p,p+n);}} txObject;
namespace BrainRingRuntime {bool prepareRadioCoexistence(){WiFi.setSleep(true);return true;}bool connected=true;Tx *tx=&txObject;int lock=0;struct Core {struct Lamp {bool mode=true;}lamp;}core;std::atomic<uint32_t> inputPulses{0};}
'''
main=r'''
using namespace BrainRadio;
using namespace BrainRingRuntime;
uint8_t mac[6]={2,2,3,4,5,6};
void feed(Packet p){cb(mac,(const uint8_t*)&p,sizeof(p));}
int main(){
 wirelessSetup(); InputEvent presses[16];int count;
 assert(wirelessPoll(presses,count,clockMs)==0);
 feed(make(HELLO,9,0,0,false,6));wirelessPoll(presses,count,clockMs);
 feed(make(STATE,9,1,0,true,6));
 assert(wirelessPoll(presses,count,clockMs)==1 && count==1 && presses[0].id==0);
 feed(make(STATE,9,1,0,true,6));wirelessPoll(presses,count,clockMs);assert(count==0);
 feed(make(STATE,9,2,0,false,6));assert(wirelessPoll(presses,count,clockMs)==0);
 feed(make(STATE,9,3,0,true,6));clockMs+=201;
 wirelessPoll(presses,count,clockMs);assert(count==0);
 mac[5]=7;
 feed(make(HELLO,19,0,4,false,6));wirelessPoll(presses,count,clockMs);
 feed(make(STATE,19,1,4,true,6));assert(wirelessPoll(presses,count,clockMs)==16);
 clockMs+=451;assert(wirelessPoll(presses,count,clockMs)==0 && wirelessHostExpired());
 assert(!wirelessHostExpired());
 // Edges remain in arrival order even when both were received before one loop.
 mac[5]=8;
 feed(make(HELLO,29,0,3,false,6));wirelessPoll(presses,count,clockMs);
 feed(make(STATE,29,1,3,true,6));mac[5]=6;feed(make(STATE,9,4,0,true,6));
 wirelessPoll(presses,count,clockMs);assert(count==2 && presses[0].id==3 && presses[1].id==0);
 // New generic button receives a free ID in its HELLO ACK.
 mac[5]=10;feed(make(HELLO,39,0,255,false,6));wirelessPoll(presses,count,clockMs);
 assert(assignments.find(mac)==1);
 bool assignedAck=false;
 for(auto &bytes:radioSends){Packet p;if(decode(bytes.data(),bytes.size(),p) && p.type==ACK && p.boot==39 && p.id==1)assignedAck=true;}
 assert(assignedAck);
 // A failed persistent write must not consume the final free slot or bind it.
 radioPrefs.fail=true;mac[5]=11;feed(make(HELLO,49,0,255,false,6));wirelessPoll(presses,count,clockMs);
 assert(assignments.find(mac)==-1 && !(assignments.used&4));
 radioPrefs.fail=false;feed(make(HELLO,49,0,255,false,6));wirelessPoll(presses,count,clockMs);
 assert(assignments.find(mac)==2 && assignments.used==31);
 clockMs+=501;wirelessPoll(presses,count,clockMs);
 assert(txObject.status.size()==20 && txObject.status[0]==0x52 && txObject.status[2]==31);
 unsigned crc=0;for(auto c:txObject.status)crc^=c;assert(crc==0 && !(txObject.status[3]&~txObject.status[2]));
 // Reload actual persisted MAC entries, then reconnect in the opposite order.
 assignments=AutoPairing();wirelessSetup();
 assert(assignments.find(mac)==2 && assignments.used==31);
 // A complete host tap queued between loops must preserve both edges.
 mac[5]=7;feed(make(STATE,19,2,4,true,6));feed(make(STATE,19,3,4,false,6));
 wirelessPoll(presses,count,clockMs);assert(count==2&&presses[0].id==4&&presses[0].down&&!presses[1].down);
 // Reproduce Wi-Fi driver teardown without updating radioReady.
 assert(radioReady && peers);int priorInits=initCount;peers=false;
 clockMs+=501;wirelessPoll(presses,count,clockMs);
 assert(radioReady && peers && initCount==priorInits+1);
 priorInits=initCount;radioNeedsRestart.store(true);clockMs+=1;wirelessPoll(presses,count,clockMs);
 assert(radioReady&&initCount==priorInits+1);
 // The host is the only live sender after restart: no team is required.
 assignments=AutoPairing();for(auto &slot:slots)slot=Slot();
 mac[5]=77;feed(make(HELLO,99,0,4,false,6));wirelessPoll(presses,count,clockMs);
 feed(make(STATE,99,1,4,true,6));assert(wirelessPoll(presses,count,clockMs)==16 && count==1 && presses[0].id==4 && presses[0].down);
 feed(make(STATE,99,2,4,false,6));assert(wirelessPoll(presses,count,clockMs)==0);
 // A fresh HOST session cancels an old queued down, never releases it as a verdict.
 feed(make(STATE,99,3,4,true,6));feed(make(HELLO,100,0,4,false,6));
 assert(wirelessPoll(presses,count,clockMs)==0 && count==0 && wirelessHostExpired());
 feed(make(STATE,99,4,4,true,6));wirelessPoll(presses,count,clockMs);assert(count==0);
 puts("PASS production receiver: fresh session cancels held HOST and rejects old packets, radio restart, HOST alone, ACK dedup/order, stale input, host lease, auto-assignment ACK, failed NVS rollback, presence CRC, persisted mappings");
}
'''
with tempfile.TemporaryDirectory() as t:
 p=Path(t)/'test.cpp';p.write_text(stub+source+main)
 binary=Path(t)/'test'
 subprocess.run(['g++','-std=c++11','-Wall','-Wextra',str(p),'-o',str(binary)],check=True)
 subprocess.run([str(binary)],check=True)
