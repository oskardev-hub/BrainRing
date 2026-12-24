"""Both current production sender setup/loop and receiver poll, linked in
one native executable. Separate translation units emulate two devices.
Only SDK/peripheral and OTA adapters are mocked, not game radio packets."""
from pathlib import Path
import ast,subprocess,tempfile
root=Path(__file__).resolve().parents[2]
common=root/'WirelessCommon'
runtime=root/'BrainRing/src/runtime'
button=root/'WirelessButtons/src'
def literal(path,name):
    for n in ast.parse(path.read_text()).body:
        if isinstance(n,ast.Assign) and isinstance(n.targets[0],ast.Name) and n.targets[0].id==name:
            return ast.literal_eval(n.value)
    raise ValueError(name)
receiver_stub=literal(common/'tests/current_receiver_test.py','stub')
receiver_stub=receiver_stub.replace('uint32_t clockMs=1000; uint32_t millis(){return clockMs;}','extern uint32_t tick; uint32_t millis(){return tick;}')
receiver_stub=receiver_stub.replace('int esp_now_send(const uint8_t*,const uint8_t*p,size_t n){radioSends.emplace_back(p,p+n);return 0;}','extern void toButton(const uint8_t*,const uint8_t*,size_t);\nint esp_now_send(const uint8_t*m,const uint8_t*p,size_t n){toButton(m,p,n);return 0;}')
receiver_stub=receiver_stub.replace('int esp_wifi_get_channel(uint8_t*c,int*s){*c=6;*s=0;return 0;}','extern int lampChannel;\nint esp_wifi_get_channel(uint8_t*c,int*s){*c=lampChannel;*s=0;return 0;}')
# Internal linkage for emulated SDK globals/functions avoids cross-device aliases.
receiver_source='\n'.join(l for l in (runtime/'WirelessRuntime.cpp').read_text().splitlines() if not l.startswith('#include'))
receiver_source='#include "TaskMemory.h"\n'+receiver_source
# Exercise the six diagnostic transport blocks using native mutex/queue adapters.
receiver_source=receiver_source.replace('#ifdef ARDUINO','#if 1')
receiver_stub=receiver_stub.replace('void xSemaphoreTake(int,int){} void xSemaphoreGive(int){}','int xSemaphoreTake(int,int){return 1;} void xSemaphoreGive(int){}\nusing SemaphoreHandle_t=void*;SemaphoreHandle_t xSemaphoreCreateMutex(){return (void*)1;}int xSemaphoreTake(SemaphoreHandle_t,int){return 1;}void xSemaphoreGive(SemaphoreHandle_t){}\nuint32_t quizDiagBootId(){return 111;}')
receiver_stub=receiver_stub.replace('bool managedLocalWifi(){return false;}','bool managedHeld(){return false;}bool managedLocalWifi(){return false;}')
# Keep shared types at global scope; separate receiver SDK and runtime symbols
# from the sender SDK using compiler symbol visibility at source level.
receiver_stub=receiver_stub.replace('extern uint32_t tick; uint32_t millis(){return tick;}','uint32_t clockMs=1000; uint32_t millis(){return clockMs;}')
receiver_stub=receiver_stub.replace('extern int lampChannel;','static int lampChannel=6;')
receiver_stub=receiver_stub.replace('extern void toButton(const uint8_t*,const uint8_t*,size_t);','')
# Rename receiver-only SDK symbols, including classes, to prevent ODR collisions.
import re
renames='millis WiFi Preferences Q QueueHandle_t xQueueCreate xQueueSend xQueueReceive esp_now_send esp_now_init esp_now_deinit esp_now_register_recv_cb esp_now_is_peer_exist esp_now_add_peer esp_now_del_peer esp_now_peer_info_t esp_wifi_get_channel esp_wifi_set_channel esp_random'.split()
receiver_text=receiver_stub+receiver_source
for name in renames:receiver_text=re.sub(r'\b'+name+r'\b','RxSdk_'+name,receiver_text)
# Includes must retain original names, e.g. Preferences not used by shared headers.
receiver_text='extern void toButton(const unsigned char*,const unsigned char*,__SIZE_TYPE__);\n'+receiver_text
receiver_text+=r'''
using namespace BrainRingRuntime;
using namespace BrainRadio;
unsigned accepted=0,ups=0,cancels=0;
void receiverTick(uint32_t now){
 clockMs=now;uint8_t teams[128];int count=0;bool cancel=false;
 pollWireless(teams,count,cancel,now);
 if(cancel)++cancels;
 InputEvent edges[64];int n=wirelessEvents(edges);
 for(int i=0;i<n;i++){if(edges[i].id==0){if(edges[i].down)++accepted;else ++ups;}}
}
void receiverStart(const uint8_t*mac,uint32_t now){
 clockMs=now;blePeer.connect(7);initializeWireless();inputMode=2;core.lamp.mode=false;core.live.phase=2;
 assert(roster.bind(0,mac,0));receiverTick(now);assert(cb);
}
void toReceiver(const uint8_t*mac,const uint8_t*data,size_t n){cb(mac,data,n);}
void receiverChannel(int c){lampChannel=c;}
void receiverMaintenance(bool value){maintenance=value;}
void receiverIdle(bool value){core.live.phase=value?0:2;}
bool beginDiagnostic(uint32_t now){AudioRequest r={};r.epoch=blePeer.epoch;r.packet[0]=0x6a;r.packet[1]=4;r.packet[2]=BrDiag::CollectOp;r.packet[3]=0;BrDiag::put32(r.packet+4,12345);r.packet[17]=uint8_t(core.lastSequence+1);ControllerCore::checksum(r.packet);processWirelessRequest(r,now);return diagnosticActive;}
bool capturedDiagnostic(){return diagnosticRelay.complete()&&!diagnosticActive;}
unsigned capturedRecords(){uint8_t page[BrDiag::PageMax];unsigned count=0;for(int i=0;i<6;i++){size_t n=buttonDiagnosticPage(page,blePeer.epoch,clockMs,true);assert(n>=BrDiag::Header&&!(page[20]&BrDiag::PageBusy)&&BrDiag::get32(page+24)==12345);count+=page[21];if(page[20]&BrDiag::PageEnd)return count;}assert(false);return 0;}

unsigned receiverPresses(){return accepted;}
unsigned receiverCancels(){return cancels;}
unsigned receiverUps(){return ups;}
bool receiverDown(){return sessions[0].down&&!releaseRequired[0];}
'''
sender=literal(common/'tests/sender_fixture.py','stub')
sender=sender.replace('#include "AutoPairing.h"','#include "AutoPairing.h"\n#include "ButtonVersion.h"\n#include "ButtonInputRuntime.h"\n#include "ButtonRadioLane.h"\n#include "ButtonChargeRuntime.h"\n#include "ButtonGamma.h"\n#include "BatterySleep.h"\n#include "WakePress.h"\n#include "CrashRejoin.h"\n#include "OtaGesture.h"\n#include "RebindGesture.h"\n#include "GameIndicator.h"\n#include "OtaLed.h"\n#include "HostLight.h"')
sender=sender.replace('#define INPUT 0','#define INPUT 0\n#define HIGH 1\n#define OUTPUT 1\n#define INPUT_PULLDOWN 3')
sender=sender.replace('int levels[16]','int levels[64]').replace('void pinMode(int,int){}','void pinMode(int,int){}void digitalWrite(int pin,int level){levels[pin]=level;}')
sender=sender.replace('void esp_sleep_pd_config(int,int){}','int esp_sleep_pd_config(int,int){return 0;}')
sender=sender.replace('enum {ESP_SLEEP_WAKEUP_TIMER=4};','enum {ESP_SLEEP_WAKEUP_TIMER=4,ESP_SLEEP_WAKEUP_EXT0=2,ESP_SLEEP_WAKEUP_EXT1=3,ESP_SLEEP_WAKEUP_ALL=0,ESP_EXT1_WAKEUP_ANY_HIGH=1,ESP_RST_SW=3,ESP_RST_PANIC=4,ESP_RST_INT_WDT=5,ESP_RST_TASK_WDT=6,ESP_RST_WDT=7,ESP_RST_BROWNOUT=9,RTC_GPIO_MODE_OUTPUT_ONLY=1};\nint esp_reset_reason(){return 0;}uint64_t esp_sleep_get_ext1_wakeup_status(){return 0;}\nint esp_sleep_disable_wakeup_source(int){return 0;}int esp_sleep_enable_ext0_wakeup(int,int){return 0;}\nint rtc_gpio_hold_dis(int){return 0;}int rtc_gpio_hold_en(int){return 0;}int rtc_gpio_init(int){return 0;}int rtc_gpio_set_direction(int,int){return 0;}int rtc_gpio_set_level(int,int){return 0;}int rtc_gpio_pullup_dis(int){return 0;}int rtc_gpio_pulldown_en(int){return 0;}\n#define RMT_CHANNEL_0 0\n#define RMT_MODE_TX 0\nint rmt_set_pin(int,int,int){return 0;}void delayMicroseconds(int){}')
sender=sender.replace('assert(mode==0);wakeMask','wakeMask').replace('bool begin(const char*,bool){return true;}','bool begin(const char*,bool){return true;}bool remove(const char*k){data.erase(k);return true;}')
sender=sender.replace('void Begin(){}bool CanShow(){return true;}','void Begin(){}void Dirty(){}bool CanShow(){return !stallPixels;}')
sender=sender.replace('struct NeoGrbFeature{};','bool stallPixels=false;struct NeoGrbFeature{};')
sender=sender.replace('struct Q {size_t size;','struct Q {size_t size,limit;').replace('Q*xQueueCreate(int,size_t n){return new Q{n,{}};}','Q*xQueueCreate(int limit,size_t n){return new Q{n,size_t(limit),{}};}').replace('int xQueueSend(Q*q,const void*p,int){q->items','int xQueueSend(Q*q,const void*p,int){if(q->items.size()>=q->limit)return 0;q->items')
a=sender.index('Slot lampSlot;')
sender=sender[:a]+r'''
void receiverStart(const uint8_t*,uint32_t);
void receiverTick(uint32_t);
void toReceiver(const uint8_t*,const uint8_t*,size_t);
void receiverChannel(int);
void receiverMaintenance(bool);
void receiverIdle(bool);bool beginDiagnostic(uint32_t);bool capturedDiagnostic();unsigned capturedRecords();
unsigned receiverPresses();unsigned receiverCancels();unsigned receiverUps();bool receiverDown();
bool suppressCallbacks=false,dropAcks=false;
int esp_now_send(const uint8_t*dest,const uint8_t*b,size_t len){
 if(txCallback&&!suppressCallbacks)txCallback(dest,lampPowered&&actualChannel==lampChannel?ESP_NOW_SEND_SUCCESS:ESP_NOW_SEND_FAIL);
 if(lampPowered&&actualChannel==lampChannel&&(!dropEvery||++sendCount%dropEvery))toReceiver(senderMac,b,len);
 return 0;
}
void toButton(const uint8_t*m,const uint8_t*b,size_t n){
 if(!lampPowered||actualChannel!=lampChannel)return;
 if(memcmp(m,senderMac,6)&&memcmp(m,"\xff\xff\xff\xff\xff\xff",6))return;
 Packet p;if(!decode(b,n,p))return;
 if(p.type==ACK&&(dropAcks||(ackDropEvery&&++modelAckCount%ackDropEvery==0)))return;
 replies.push_back({tick+uint32_t(ackDelay),p,lampChannel});
}
void delay(int ms){for(int i=0;i<ms;++i){++tick;receiverTick(tick);
 while(!replies.empty()&&replies.front().at<=tick){auto r=replies.front();replies.pop_front();
  if(callback&&lampPowered&&r.channel==actualChannel)callback(lampMac,(const uint8_t*)&r.p,sizeof(r.p));}
}}
#include "LedPowerSwitch.h"
'''
source=(button/'main.cpp').read_text()
source=source.replace('#include "OtaBootHealth.h"','namespace BrainOta {struct BootHealth {bool ready=true;bool pending(){return false;}void poll(bool,uint32_t){}};}')
source=source.replace('#include "ButtonOta.h"','namespace ButtonOta {bool active=false;void setup(){}void setSource(const uint8_t*){}bool receive(const uint8_t*,const uint8_t*,int){return false;}void loop(uint32_t){}}')
source=source.replace('#include "WifiUpdate.h"','namespace WifiUpdate {bool active=false;void recover(){}void begin(uint32_t){}void loop(uint32_t){}}')
source='#include "ReleaseVersion.h"\n' + '\n'.join(l for l in source.splitlines() if not l.startswith('#include'))
source='#include "DiagnosticRetention.h"\n#include "DiagnosticRadio.h"\n#define RTC_NOINIT_ATTR\n#define ESP_RST_POWERON 1\n'+source
main=r'''
void runFor(unsigned ms){uint32_t until=tick+ms;while(tick<until&&!sleeping)loop();}
void tap(){levels[10]=0;runFor(15);levels[10]=1;runFor(250);}
int main(){
 receiverStart(senderMac,tick);lampChannel=6;receiverChannel(6);
 assert(binding.save(bindingPrefs,lampMac,0,6,0x00ff00));usbHost=true;setup();
 runFor(1500);assert(joined&&buttonId==0);
 auto count=receiverPresses();auto release=receiverUps();tap();
 assert(receiverPresses()==count+1&&receiverUps()==release+1&&!receiverDown());
 ackDropEvery=2;dropEvery=3;
 for(unsigned i=0;i<10;i++)tap();
 assert(receiverPresses()==count+11&&receiverUps()==release+11&&!receiverDown());
 ackDropEvery=dropEvery=0;
 // Read real retained button ring via request, radio pages and controller export.
 receiverIdle(true);runFor(800);count=receiverPresses();assert(beginDiagnostic(tick));runFor(6500);assert(capturedDiagnostic());assert(capturedRecords()>0&&receiverPresses()==count);receiverIdle(false);runFor(300);assert(!beginDiagnostic(tick));tap();assert(receiverPresses()==count+1);
 puts("PASS production diagnostic relay request, actual button loop, lamp page and active-question rejection");
 // Real sender timeout and re-handshake after callback failure.
 suppressCallbacks=true;runFor(500);suppressCallbacks=false;runFor(1800);assert(joined);
 count=receiverPresses();tap();assert(receiverPresses()==count+1);
 lampPowered=false;runFor(800);assert(!joined);count=receiverPresses();
 lampChannel=11;receiverChannel(11);lampPowered=true;runFor(2500);assert(joined&&receiverPresses()==count);
 tap();assert(receiverPresses()==count+1);
 // Simulated OTA ownership transition runs production sender main loop.
 receiverMaintenance(true);ButtonOta::active=true;levels[10]=0;runFor(500);
 count=receiverPresses();ButtonOta::active=false;receiverMaintenance(false);runFor(1500);
 assert(joined&&receiverPresses()==count);
 levels[10]=1;runFor(200);tap();assert(receiverPresses()==count+1);

 // Oversubscribe the actual 32-frame receiver queue on the button.
 auto oldBoot=bootId;auto recovered=inputRecoveryCount;
 auto overflow=make(BEACON,777,0,0,false,lampChannel,true);
 for(unsigned i=0;i<33;i++)callback(lampMac,reinterpret_cast<const uint8_t*>(&overflow),sizeof(overflow));
 assert(rxDrops.load()>0);loop();assert(inputRecoveryCount>recovered||bootId!=oldBoot);
 runFor(2000);assert(joined);count=receiverPresses();tap();assert(receiverPresses()==count+1);
 // Stall actual RMT readiness. Loop must continue accepting short contacts.
 stallPixels=true;writeButtonLeds(0x000020);uint32_t before=tick;
 loop();assert(uint32_t(tick-before)<=3);
 count=receiverPresses();tap();assert(receiverPresses()==count+1&&pixelsFaulted&&!ledPower.enabled());
 stallPixels=false;runFor(1200);writeButtonLeds(0x000020);assert(!pixelsFaulted&&ledPower.enabled());
 puts("PASS stalled RMT keeps gameplay input responsive; rail cuts off and frame output recovers");
 // A single out-of-range reading during play is not a flat cell.
 {const auto fine=adcMv;count=receiverPresses();adcMv=1000;runFor(110);adcMv=fine;runFor(400);
  assert(!sleeping&&!criticalBattery&&joined);tap();assert(receiverPresses()==count+1);}
 // Explicitly verify low cell protection through the real sample/loop/sleep path.
 adcMv=1300;runFor(300);assert(criticalBattery&&sleeping&&!runtimeReady&&!radioLane.online()&&!ledPower.enabled());
 assert(wakeTimer>0&&lastCutoffMv<2900);
 puts("PASS real button RX overflow recovery and critical battery protection, LED rail off, wake probe armed");
 puts("PASS linked actual button setup/loop + controller receiver: tap, loss/ACK retry, TX timeout, channel reconnect, held contact across maintenance");
}
'''
def check():
    with tempfile.TemporaryDirectory() as d:
        p=Path(d);(p/'Arduino.h').write_text('#pragma once\n')
        (p/'sender.cpp').write_text(sender+source+main);(p/'receiver.cpp').write_text(receiver_text)
        exe=p/'test'
        subprocess.run(['g++','-std=c++17','-O1','-I'+str(p),'-I'+str(common),'-I'+str(button),'-I'+str(runtime),str(p/'sender.cpp'),str(p/'receiver.cpp'),'-o',str(exe)],check=True)
        subprocess.run([str(exe)],check=True)

if __name__ == '__main__':
    check()
