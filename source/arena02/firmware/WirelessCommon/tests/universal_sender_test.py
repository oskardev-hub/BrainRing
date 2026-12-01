from pathlib import Path
import subprocess,tempfile
root=Path(__file__).resolve().parents[2]
source=(root/'WirelessButtons/src/main.cpp').read_text()
source=source.replace('#include "OtaBootHealth.h"','namespace BrainOta {struct BootHealth {bool ready=true;void poll(bool,uint32_t){}};}')
source=source.replace('#include "ButtonOta.h"','namespace ButtonOta {bool active=false;void setup(){}void loop(uint32_t){}bool receive(const uint8_t*,const uint8_t*,int){return false;}}')
source='\n'.join(line for line in source.splitlines() if not line.startswith('#include '))
stub=r"""
#include <cstdint>
#include <atomic>
#include <map>
#include "ButtonBinding.h"
#include "ButtonPower.h"
#include "ButtonLed.h"
#include <cstdio>
#include <cstring>
#include <cassert>
#include <deque>
#include <vector>
#include <string>
#include <initializer_list>
#include "RadioProtocol.h"
#include "AutoPairing.h"
using namespace BrainRadio;
#define RTC_DATA_ATTR
#define BUTTON_GPIO 4
#define LOW 0
#define INPUT_PULLUP 2
#define WIFI_STA 1
#define WIFI_OFF 0
#define WIFI_IF_STA 0
#define WIFI_SECOND_CHAN_NONE 0
#define pdTRUE 1
#define ESP_OK 0
#define ESP_ERR_ESPNOW_NOT_INIT -1
#define ESP_ERR_ESPNOW_NO_MEM -2
using esp_now_send_status_t=int;const int ESP_NOW_SEND_SUCCESS=0,ESP_NOW_SEND_FAIL=1;
using TXCB=void(*)(const uint8_t*,esp_now_send_status_t);TXCB txCallback=nullptr;
int esp_now_register_send_cb(TXCB c){txCallback=c;return 0;}
#define ESP_EXT1_WAKEUP_ANY_LOW 0
#define ESP_PD_DOMAIN_RTC_PERIPH 0
#define ESP_PD_OPTION_ON 1
void esp_sleep_pd_config(int,int){}
using esp_err_t=int;using gpio_num_t=int;
uint32_t tick=1000;uint32_t millis(){return tick;}
int levels[5]={1,1,1,1,1};int digitalRead(int p){return levels[p];}
void pinMode(int,int){}void setCpuFrequencyMhz(int){}
void rtc_gpio_pullup_en(int){}void rtc_gpio_pulldown_dis(int){}void rtc_gpio_deinit(int){}
enum {ESP_SLEEP_WAKEUP_TIMER=4};int wakeCause=0;
int esp_sleep_get_wakeup_cause(){return wakeCause;}
uint64_t wakeTimer=0;int esp_sleep_enable_timer_wakeup(uint64_t us){wakeTimer=us;return 0;}
uint64_t wakeMask=0;bool sleeping=false;
int esp_sleep_enable_ext1_wakeup(uint64_t mask,int mode){assert(mode==0);wakeMask=mask;return 0;}
void esp_deep_sleep_start(){sleeping=true;}
struct Preferences {
 std::map<std::string,std::vector<uint8_t>> data;
 bool begin(const char*,bool){return true;}
 size_t getBytesLength(const char*k){return data[k].size();}
 size_t getBytes(const char*k,void*p,size_t n){if(data[k].size()!=n)return 0;memcpy(p,data[k].data(),n);return n;}
 size_t putBytes(const char*k,const void*p,size_t n){data[k]=std::vector<uint8_t>((const uint8_t*)p,(const uint8_t*)p+n);return n;}
};
uint32_t ledOutput=0;void neopixelWrite(uint8_t pin,uint8_t r,uint8_t g,uint8_t b){assert(pin==1);ledOutput=(uint32_t(r)<<16)|(uint32_t(g)<<8)|b;}
struct SerialStub {bool isPlugged();void begin(int){}void setTxTimeoutMs(int){}template<class...T>void printf(const char*,T...){}void println(const char*){}}Serial;
struct Esp {void restart(){assert(false);}}ESP;
struct Wifi {void mode(int){}void setAutoReconnect(bool){}void disconnect(bool,bool){}void setSleep(bool){}std::string macAddress(){return "02:01:02:03:04:05";}}WiFi;
struct Q {size_t size;std::deque<std::vector<uint8_t>> items;};using QueueHandle_t=Q*;
Q*xQueueCreate(int,size_t n){return new Q{n,{}};}
int xQueueSend(Q*q,const void*p,int){q->items.emplace_back((const uint8_t*)p,(const uint8_t*)p+q->size);return 1;}
int xQueueReceive(Q*q,void*p,int){if(q->items.empty())return 0;memcpy(p,q->items.front().data(),q->size);q->items.pop_front();return 1;}
struct esp_now_peer_info_t {uint8_t peer_addr[6];int ifidx;};
bool esp_now_is_peer_exist(const uint8_t*){return true;}
int esp_now_add_peer(esp_now_peer_info_t*){return 0;}
int esp_now_init(){return 0;}int esp_now_deinit(){return 0;}
uint32_t esp_random(){static uint32_t boot=1234;return ++boot;}
using CB=void(*)(const uint8_t*,const uint8_t*,int);CB callback;
int esp_now_register_recv_cb(CB c){callback=c;return 0;}
uint8_t lampMac[6]={2,6,5,4,3,2},senderMac[6]={2,1,2,3,4,5};
int actualChannel=6,lampChannel=1;bool lampPowered=true,beaconsEnabled=false,modelQuiz=true,usbHost=false;
bool SerialStub::isPlugged(){return usbHost;}
int ackDelay=0,dropEvery=0,ackDropEvery=0,sendCount=0,modelAckCount=0,txDelay=0;
uint32_t txCallbackAt=0;int txCallbackStatus=0;
uint32_t lampBoot=777,modelPairToken=0;uint8_t modelRole=255,modelTarget=0;uint32_t modelColor=0x00ff00;uint8_t modelFlags=1;
struct Delivery{uint32_t at;Packet p;int channel;};std::deque<Delivery> replies;
int esp_wifi_set_channel(uint8_t c,int){actualChannel=c;return 0;}
Slot lampSlot;AutoPairing lampAssignments;int acceptedPresses=0;
int esp_now_send(const uint8_t*dest,const uint8_t*b,size_t len){
 if(txCallback){
  int status=lampPowered&&actualChannel==lampChannel ? ESP_NOW_SEND_SUCCESS:ESP_NOW_SEND_FAIL;
  if(txDelay){assert(!txCallbackAt);txCallbackAt=tick+txDelay;txCallbackStatus=status;}
  else txCallback(dest,status);
 }
 if(!lampPowered||actualChannel!=lampChannel)return 0;
 if(dropEvery&&++sendCount%dropEvery==0)return 0;
 Packet p;assert(decode(b,len,p));
 if(p.type==CLAIM){
  if(!modelPairToken||p.token!=modelPairToken||!p.down)return 0;
  modelRole=modelTarget;modelPairToken=0;lampSlot=Slot();Packet hello=make(HELLO,p.boot,0,modelRole,false,lampChannel);lampSlot.hello(senderMac,hello,tick);
 }else if(p.type==HELLO){if(modelRole<5)lampSlot.hello(senderMac,p,tick);}
 else{assert(modelRole<5&&p.id==modelRole);int result=lampSlot.state(senderMac,p,tick);assert(result);if(result==2&&p.down)++acceptedPresses;}
 Packet ack=make(ACK,p.boot,p.sequence,modelRole,p.down,lampChannel,modelQuiz);ack.token=p.token;ack.color=modelColor;ack.flags=modelFlags;seal(ack);
 if(!ackDropEvery||++modelAckCount%ackDropEvery!=0)replies.push_back({tick+uint32_t(ackDelay),ack,lampChannel});return 0;
}
void delay(int ms){for(int i=0;i<ms;++i){++tick;
 if(txCallbackAt&&tick>=txCallbackAt){txCallbackAt=0;txCallback(lampMac,txCallbackStatus);}
 while(!replies.empty()&&replies.front().at<=tick){auto r=replies.front();replies.pop_front();if(lampPowered&&r.channel==actualChannel)callback(lampMac,(const uint8_t*)&r.p,sizeof(r.p));}
 if(callback&&lampPowered&&beaconsEnabled&&actualChannel==lampChannel&&tick%25==0){Packet p=make(BEACON,lampBoot,0,0,false,lampChannel,modelQuiz);p.token=modelPairToken;p.flags=modelTarget;seal(p);callback(lampMac,(const uint8_t*)&p,sizeof(p));}
 }}
"""
main=r"""
void runFor(int ms){uint32_t until=tick+ms;while(tick<until)loop();}
void click(){levels[4]=0;runFor(20);levels[4]=1;runFor(200);}
int main(){
 beaconsEnabled=true;setup();runFor(1200);assert(joined&&buttonId==255&&modelRole==255);
 click();assert(acceptedPresses==0&&buttonId==255); // no auto-assignment
 modelPairToken=123;modelTarget=1;runFor(100);click();
 assert(buttonId==1&&modelRole==1&&binding.valid&&binding.id==1&&acceptedPresses==0);
 runFor(100);click();assert(acceptedPresses==1);
 // The very same binary becomes HOST solely by a radio assignment.
 modelPairToken=124;modelTarget=4;runFor(100);click();
 assert(buttonId==4&&modelRole==4&&binding.id==4&&acceptedPresses==1);
 click();assert(acceptedPresses==2);
 // HOST customization reaches the exact production renderer/cache and ignores older generations.
 Packet light=make(LIGHT_CONFIG,5,uint32_t(6000)|(uint32_t(9000)<<16),4,false,lampChannel);
 light.phase=3;light.flags=5|(2<<3);light.token=0x123456;light.color=0xabcdef;light.brightness=42;light.pressBrightness=99;seal(light);
 callback(lampMac,(const uint8_t*)&light,sizeof(light));runFor(40);
 assert(hostLight.idle==3&&hostLight.press==5&&hostLight.duration==9000&&hostLight.brightness==42&&!hostLight.gameOnly);
 light.boot=4;light.phase=7;seal(light);callback(lampMac,(const uint8_t*)&light,sizeof(light));runFor(40);assert(hostLight.idle==3);
 // Persisted receiver MAC and role survive a simulated cold application boot.
 binding=ButtonBinding();hostLight=HostLight();found=joined=false;buttonId=255;pending=Pending();head=edgeCount=0;receiverBoot=0;setup();
 assert(found&&buttonId==4&&!memcmp(receiver,lampMac,6)&&hostLight.idle==3);runFor(1200);assert(joined&&buttonId==4);
 // Explicit unpair makes the same button unassigned, without replaying holds.
 modelRole=255;Packet revoke=make(FEEDBACK,0,0,255,false,lampChannel,true);revoke.flags=128;seal(revoke);callback(lampMac,(const uint8_t*)&revoke,sizeof(revoke));runFor(200);
 assert(buttonId==255&&binding.id==255);int before=acceptedPresses;click();assert(acceptedPresses==before);
 // Idle dropped ACKs remain connected while beacons continue.
 ackDropEvery=1;uint32_t boot=bootId;runFor(2200);assert(joined&&bootId==boot);ackDropEvery=0;
 // Shared TX serialization and callback recovery also work while OTA is active.
 uint8_t otaBytes[248]={};txBusy.store(true);assert(submitRaw(lampMac,otaBytes,sizeof(otaBytes),tick)==ESP_ERR_ESPNOW_NO_MEM);
 txStarted=tick-301;ButtonOta::active=true;loop();assert(!txBusy.load()&&joined);ButtonOta::active=false;
 // Production loop: periodic keepalives must not reset the idle sleep timer.
 modelQuiz=false;powerPolicy=ButtonPower();sleeping=false;runFor(59000);assert(!sleeping);
 usbHost=true;runFor(3000);assert(!sleeping);usbHost=false;runFor(59000);assert(!sleeping);runFor(2000);assert(sleeping);
 sleepIdle();assert(sleeping&&ledOutput==0&&wakeMask==17&&wakeTimer==3000000);
 // Timer wakes scan every channel and recover after long outages without a press.
 binding.save(bindingPrefs,lampMac,1,savedChannel,modelColor);lampPowered=false;dropLink(tick,"test outage");powerPolicy=ButtonPower();sleeping=false;
 runFor(15500);assert(sleeping&&!joined);
 for(int cycle=0;cycle<5;cycle++){
  sleeping=false;wakeCause=ESP_SLEEP_WAKEUP_TIMER;powerPolicy=ButtonPower();
  pending=Pending();head=edgeCount=0;joined=false;setup();runFor(1600);
  assert(sleeping&&!joined&&powerPolicy.timerProbe);
 }
 // Lamp returns on another channel during a later periodic wake.
 lampPowered=true;lampChannel=11;modelRole=1;modelQuiz=true;
 sleeping=false;powerPolicy=ButtonPower();pending=Pending();head=edgeCount=0;joined=false;setup();
 runFor(1800);assert(joined&&buttonId==1&&!sleeping);
 // Repeated presses still reach the game, but cannot restart its visual pulse.
 int oldPresses=acceptedPresses;levels[4]=0;runFor(15);uint32_t pulseAt=ledActionAt;
 levels[4]=1;runFor(15);levels[4]=0;runFor(15);levels[4]=1;runFor(15);
 assert(ledActionAt==pulseAt&&acceptedPresses==oldPresses+2);
 runFor(1100);click();assert(ledActionAt>pulseAt);
 // An already selected/queued/false-started team cannot restart its light.
 for(uint8_t flags:{uint8_t(2),uint8_t(4),uint8_t(16),uint8_t(32)}){
  runFor(1100);uint32_t previous=ledActionAt;modelFlags=flags;click();assert(ledActionAt==previous);
 }
 modelFlags=1;runFor(1100);click();assert(ledActionAt>pulseAt);
 // A contact alone cannot light TEAM when all application ACKs are lost.
 runFor(1100);uint32_t previous=ledActionAt;ackDropEvery=1;click();assert(ledActionAt==previous);ackDropEvery=0;runFor(1200);assert(joined);
 // Quiz remains awake beyond the old disconnected search deadline.
 runFor(16000);assert(joined&&!sleeping);
 oldPresses=acceptedPresses;levels[0]=0;runFor(20);levels[0]=1;runFor(30);assert(acceptedPresses==oldPresses+1);
 // Contact wake/reconnect must not replay the held key as a fresh answer.
 oldPresses=acceptedPresses;levels[4]=0;wakeCause=0;powerPolicy=ButtonPower();
 pending=Pending();head=edgeCount=0;joined=false;setup();runFor(1200);
 assert(joined&&acceptedPresses==oldPresses);levels[4]=1;runFor(30);click();assert(acceptedPresses==oldPresses+1);


 puts("PASS actual universal button: no random role, bind TEAM then HOST using same binary, claim press consumed, gameplay follows assigned role, persistent receiver/role reboot, unpair, idle ACK loss, GPIO1 LED off in sleep, both wake pins");
}
"""
with tempfile.TemporaryDirectory() as d:
 p=Path(d)/'sender.cpp';p.write_text(stub+source+main);b=Path(d)/'sender'
 subprocess.run(['g++','-std=c++11','-I'+str(root/'WirelessCommon'),str(p),'-o',str(b)],check=True);subprocess.run([str(b)],check=True)
