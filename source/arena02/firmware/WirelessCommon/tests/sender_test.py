"""Exercise actual S3 button firmware with a channel-aware ESP-NOW lamp."""
from pathlib import Path
import subprocess,tempfile
root=Path(__file__).resolve().parents[2]
source=(root/'WirelessButtons/src/main.cpp').read_text()
source='\n'.join(line for line in source.splitlines() if not line.startswith('#include '))
stub=r"""
#include <cstdint>
#include <atomic>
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
uint64_t wakeMask=0;bool sleeping=false;
int esp_sleep_enable_ext1_wakeup(uint64_t mask,int mode){assert(mode==0);wakeMask=mask;return 0;}
void esp_deep_sleep_start(){sleeping=true;}
struct SerialStub {void begin(int){}void setTxTimeoutMs(int){}template<class...T>void printf(const char*,T...){}void println(const char*){}}Serial;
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
uint32_t esp_random(){return 1234;}
using CB=void(*)(const uint8_t*,const uint8_t*,int);CB callback;
int esp_now_register_recv_cb(CB c){callback=c;return 0;}
uint8_t lampMac[6]={2,6,5,4,3,2},senderMac[6]={2,1,2,3,4,5};
int actualChannel=6,lampChannel=1;bool lampPowered=true,beaconsEnabled=false;
int ackDelay=0,dropEvery=0,ackDropEvery=0,sendCount=0,modelAckCount=0,txDelay=0;
uint32_t txCallbackAt=0;int txCallbackStatus=0;
uint32_t lampBoot=777;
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
 if(p.type==HELLO){int id=lampAssignments.claim(senderMac,p.id);assert(id==(BUTTON_ROLE_HOST?4:0));lampSlot.hello(senderMac,p,tick);p.id=id;}
 else {int result=lampSlot.state(senderMac,p,tick);assert(result);if(result==2&&p.down)++acceptedPresses;}
 Packet ack=make(ACK,p.boot,p.sequence,p.id,p.down,lampChannel,true);
 if(!ackDropEvery||++modelAckCount%ackDropEvery!=0)replies.push_back({tick+uint32_t(ackDelay),ack,lampChannel});
 return 0;
}
void delay(int ms){for(int i=0;i<ms;++i){++tick;
 if(txCallbackAt&&tick>=txCallbackAt){txCallbackAt=0;txCallback(lampMac,txCallbackStatus);}
 while(!replies.empty()&&replies.front().at<=tick){auto r=replies.front();replies.pop_front();if(lampPowered&&r.channel==actualChannel)callback(lampMac,(const uint8_t*)&r.p,sizeof(r.p));}
 if(callback&&lampPowered&&beaconsEnabled&&actualChannel==lampChannel&&tick%25==0){Packet p=make(BEACON,lampBoot,0,0,false,lampChannel,true);callback(lampMac,(const uint8_t*)&p,sizeof(p));}
 }}
"""
main=r"""
void runFor(int ms){uint32_t until=millis()+ms;while(millis()<until){auto start=millis();loop();assert(millis()-start<=1);}}
int main(){
 setup();runFor(1000);assert(joined);assert(buttonId==(BUTTON_ROLE_HOST?4:0));
 // No other button exists. GPIO4 and GPIO0 each produce one accepted press.
 for(int pin:{4,0}){int before=acceptedPresses;levels[pin]=0;runFor(200);assert(lampSlot.down&&acceptedPresses==before+1);levels[pin]=1;runFor(200);assert(!lampSlot.down);}
 // Overlapping contacts are one logical button, with no premature release.
 int before=acceptedPresses;levels[0]=0;runFor(100);levels[4]=0;runFor(100);levels[0]=1;runFor(100);assert(lampSlot.down&&acceptedPresses==before+1);levels[4]=1;runFor(100);assert(!lampSlot.down);
 // Idle keepalive ACK loss with continuing beacons must NOT flap the link.
 beaconsEnabled=true;ackDropEvery=1;uint32_t connectedBoot=bootId;
 runFor(2200);assert(joined&&bootId==connectedBoot);ackDropEvery=0;
 // ACKs delayed beyond the old 80ms deadline likewise must not cause a reset.
 ackDelay=200;runFor(2400);assert(joined&&bootId==connectedBoot);ackDelay=0;runFor(300);
 beaconsEnabled=false;
 // A HELLO ACK already queued before the scan hops must restore its channel.
 dropLink(tick,"test");savedChannel=7;actualChannel=7;lampChannel=6;
 Packet hello=make(HELLO,bootId,0,BUTTON_ROLE_HOST?4:255,false,6);lampSlot.hello(senderMac,hello,tick);
 Rx late;memcpy(late.mac,lampMac,6);late.p=make(ACK,bootId,0,BUTTON_ROLE_HOST?4:0,false,6,true);late.at=tick+1;
 process(late,tick);assert(joined&&actualChannel==6&&savedChannel==6);runFor(200);
 // Delayed ACK must not block sampling: preserve a physical 8ms tap.
 ackDelay=35;before=acceptedPresses;levels[4]=0;runFor(8);levels[4]=1;runFor(150);
 assert(!lampSlot.down&&acceptedPresses==before+1);ackDelay=0;
 // Radio delivery callback can lag behind application ACK: one TX in flight.
 txDelay=13;
 for(int n=0;n<50;++n){before=acceptedPresses;levels[4]=0;runFor(12);levels[4]=1;runFor(100);assert(joined&&!lampSlot.down&&acceptedPresses==before+1);}
 runFor(20);txDelay=0;
 // Missing beacons cannot disconnect an ACK-confirmed working link.
 runFor(5000);assert(joined);
 // 200 presses with data loss, ACK loss and delayed/duplicate ACKs: exactly once.
 dropEvery=3;ackDropEvery=4;ackDelay=8;
 for(int n=0;n<200;++n){before=acceptedPresses;levels[n%2?0:4]=0;runFor(20);levels[n%2?0:4]=1;runFor(80);assert(joined&&!lampSlot.down&&acceptedPresses==before+1);}
 dropEvery=ackDropEvery=ackDelay=0;
 // All thirteen channels must reconnect without a beacon and without reset.
 for(int channel=1;channel<=13;++channel){lampChannel=channel;runFor(1500);assert(joined&&actualChannel==channel);}
 // Lamp restart drops runtime slots but keeps persisted assignments.
 lampPowered=false;runFor(1000);lampSlot=Slot();++lampBoot;lampPowered=true;runFor(1000);assert(joined);
 // WLED moves to another channel: discover again and reconnect automatically.
 lampChannel=13;runFor(6000);assert(joined&&actualChannel==13);
 levels[0]=0;runFor(200);assert(lampSlot.down);levels[0]=1;runFor(200);assert(!lampSlot.down);
 // Rejoin after ACK loss while HOST is held must start a fresh session and
 // cancel its old hold; the held contact must not be replayed.
 uint32_t previousBoot=bootId;ackDropEvery=1;levels[0]=0;runFor(20);
 runFor(150);levels[0]=1;ackDropEvery=0;runFor(1100);
 assert(joined&&!lampSlot.down&&bootId!=previousBoot);
 // Lost lamp: stale down is not replayed when link returns.
 lampPowered=false;runFor(1000);levels[4]=0;runFor(100);lampPowered=true;runFor(6000);assert(joined&&!lampSlot.down);levels[4]=1;runFor(200);levels[4]=0;runFor(200);assert(lampSlot.down);levels[4]=1;runFor(200);
 sleepIdle();assert(sleeping&&wakeMask==((1ULL<<0)|(1ULL<<4)));
 puts(BUTTON_ROLE_HOST?"PASS production HOST alone: autojoin, GPIO0/4, overlapping contacts, channel change, reconnect, held suppression, both wake pins; no blocking loop; 8ms taps; 200 loss/ACK-delay presses; 13 channels; lamp reset; zero beacons; idle ACK-loss/200ms-delay does not flap; delayed discovery ACK repairs channel":"PASS production TEAM alone: autoassignment, GPIO0/4, overlapping contacts, channel change, reconnect, held suppression, both wake pins; no blocking loop; 8ms taps; 200 loss/ACK-delay presses; 13 channels; lamp reset; zero beacons; idle ACK-loss/200ms-delay does not flap; delayed discovery ACK repairs channel");
}
"""
with tempfile.TemporaryDirectory() as d:
 p=Path(d)/'sender.cpp';p.write_text(stub+source+main)
 for role in [1,0]:
  b=Path(d)/('sender'+str(role));subprocess.run(['g++','-std=c++11','-Wall','-Wextra','-DBUTTON_ROLE_HOST='+str(role),'-I'+str(root/'WirelessCommon'),str(p),'-o',str(b)],check=True);subprocess.run([str(b)],check=True)
