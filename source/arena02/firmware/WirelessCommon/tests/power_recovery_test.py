from pathlib import Path
import tempfile,subprocess
root=Path(__file__).resolve().parents[2];common=root/'WirelessCommon'
fixture=r'''
#include <cstdint>
#include <cassert>
#include <cstdio>
#include "ButtonPower.h"
#define ESP_OK 0
#define ESP_ERR_NOT_FOUND -1
using esp_err_t=int;using esp_ota_img_states_t=int;
const int ESP_OTA_IMG_PENDING_VERIFY=1;int currentState=1,result=0,markResult=0,marks=0;
struct esp_partition_t{}part;
const esp_partition_t*esp_ota_get_running_partition(){return &part;}
int esp_ota_get_state_partition(const esp_partition_t*,int*p){*p=currentState;return result;}
int esp_ota_mark_app_valid_cancel_rollback(){++marks;return markResult;}
'''
main=r'''
int main(){
 BrainRadio::ButtonPower p;
 for(uint32_t t=0;t<7u*24*3600000;t+=1000)assert(!p.sleep(t,true,true,false,false,false,false,true));
 assert(!p.sleep(100,true,false,false,false,false,false,true));assert(!p.sleep(60099,true,false,false,false,false,false,true));assert(p.sleep(60100,true,false,false,false,false,false,true));
 // A held/queued physical edge, pairing, USB or OTA restarts the idle timer.
 for(int mode=0;mode<4;mode++){p=BrainRadio::ButtonPower();p.sleep(0,true,false,false,false,false,false,true);assert(!p.sleep(70000,true,false,mode==0,mode==1,mode==2,mode==3,true));assert(!p.sleep(70001,true,false,false,false,false,false,true));assert(!p.sleep(130000,true,false,false,false,false,false,true));assert(p.sleep(130001,true,false,false,false,false,false,true));}
 p=BrainRadio::ButtonPower();assert(!p.sleep(0,false,false,false,false,false,false,true));assert(!p.sleep(14999,false,false,false,false,false,false,true));assert(p.sleep(15000,false,false,false,false,false,false,true));
 p=BrainRadio::ButtonPower();p.sleep(0,false,false,false,false,false,false,false);assert(!p.sleep(119999,false,false,false,false,false,false,false));assert(p.sleep(120000,false,false,false,false,false,false,false));
 p=BrainRadio::ButtonPower();p.sleep(0xfffffff0u,true,false,false,false,false,false,true);assert(!p.sleep(0x20,true,false,false,false,false,false,true));assert(p.sleep(60000,true,false,false,false,false,false,true));
 p=BrainRadio::ButtonPower();p.timerProbe=true;p.sleep(0,false,false,false,false,false,false,true);
 assert(!p.sleep(1199,false,false,false,false,false,false,true));assert(p.sleep(1200,false,false,false,false,false,false,true));
 p=BrainRadio::ButtonPower();p.timerProbe=true;p.sleep(0,true,false,false,false,false,false,true);
 assert(!p.sleep(199,true,false,false,false,false,false,true));assert(p.sleep(200,true,false,false,false,false,false,true));
 assert(!p.sleep(1201,true,true,false,false,false,false,true));
 BrainOta::BootHealth h;h.poll(true,0);h.poll(true,4999);assert(!h.ready&&!marks);h.poll(false,5000);h.poll(true,5001);h.poll(true,10000);assert(!h.ready);h.poll(true,10001);assert(h.ready&&marks==1);h.poll(true,20000);assert(marks==1);
 h=BrainOta::BootHealth();markResult=-2;h.poll(true,0);h.poll(true,5000);assert(!h.ready);markResult=0;h.poll(true,5001);assert(h.ready);
 h=BrainOta::BootHealth();result=-3;h.poll(true,0);h.poll(true,5000);assert(!h.ready);result=ESP_ERR_NOT_FOUND;h.poll(true,5001);assert(h.ready);
 puts("PASS power/OTA health: 7-day game never sleeps, idle/search/unbound deadlines, physical/USB/pair/OTA gates, millis wrap, five continuous healthy seconds, flash-confirm failure retry, no early OTA acceptance");
}
'''
hook=(root/'RecoveryBootloader/components/recovery/recovery.c').read_text();hook='\n'.join(l for l in hook.splitlines() if not l.startswith('#include'))
recovery=r'''
#include <cassert>
#include <cstdio>
#define DEEPSLEEP_RESET 5
#define GPIO_LONG_HOLD 2
#define RTC_CNTL_OPTION1_REG 1
#define RTC_CNTL_FORCE_DOWNLOAD_BOOT 1
#define REG_SET_BIT(r,b) flags|=b
int reason=1,hold=0,flags=0,calls=0;
int bootloader_common_get_reset_reason(int){return reason;}
int bootloader_common_check_long_hold_gpio(int pin,int seconds){assert(pin==4&&seconds==2);++calls;return hold;}
void esp_rom_printf(const char*){}
struct Reset{};void bootloader_reset(){throw Reset();}
'''
recmain=r'''
int main(){bootloader_after_init();assert(!flags&&calls==1);hold=1;bootloader_after_init();assert(!flags);reason=DEEPSLEEP_RESET;hold=2;int before=calls;bootloader_after_init();assert(!flags&&calls==before);reason=1;bool reset=false;try{bootloader_after_init();}catch(Reset&){reset=true;}assert(reset&&flags==1);puts("PASS production bootloader hook: GPIO4 long-hold forces ROM download before app, short press ignored, deep-sleep contact wake bypasses recovery");}
'''
with tempfile.TemporaryDirectory() as d:
 p=Path(d);(p/'esp_ota_ops.h').write_text('')
 for name,source in [('power',fixture+'\n#include "OtaBootHealth.h"\n'+main),('recovery',recovery+hook+recmain)]:
  cpp=p/(name+'.cpp');cpp.write_text(source);binary=p/name
  subprocess.run(['g++','-std=c++11','-I'+str(p),'-I'+str(common),str(cpp),'-o',str(binary)],check=True);subprocess.run([str(binary)],check=True)
