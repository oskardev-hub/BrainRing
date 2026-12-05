"""Exercise the actual shared-worker admission and ticket encoding, not a second scheduler."""
from pathlib import Path
import subprocess
import tempfile

runtime = Path(__file__).resolve().parents[1] / 'src/runtime'
source = (runtime / 'ManagedOta.cpp').read_text()
# Reuse the real function bodies, including their platform gates.
start = source.index('bool settingsWorkerAvailable(){')
end = source.index('bool managedReserved(){', start)
admission = source[start:end]
job = source[source.index('enum OtaJob:uint32_t'):source.index('void fastDiagnostic',source.index('enum OtaJob:uint32_t'))]
stub = r'''
#define ARDUINO 1
#include <cassert>
#include <cstdio>
#include <stdint.h>
#include "SettingsWork.h"
namespace BrainRingRuntime {
bool otaTask=true, initialized=true,worker=false,fastRunning=false,waiting=false,uploading=false,
 activationPending=false,rebootAt=false, settingsBusy=false,wifiBusy=false,audioBusy=false,showBusy=false;
namespace ManagedCheckpoint {bool held=false;}
constexpr int eSetValueWithoutOverwrite=1,pdPASS=1;
uint32_t notification=0;
int xTaskNotify(bool task,uint32_t value,int mode){
 assert(task&&mode==eSetValueWithoutOverwrite);
 if(notification)return 0;
 notification=value;return pdPASS;
}
bool settingsWorkBusy(){return settingsBusy;}
bool wifiSettingsWorkBusy(){return wifiBusy;}
bool audioReadBusy(){return audioBusy;}
bool showLeaseWorkBusy(){return showBusy;}
'''
main = r'''
}
using namespace BrainRingRuntime;
int main(){
 assert(showLeaseWorkerAvailable());
 for(uint32_t ticket : {1u,2u,0x1fffffffu}){
  assert(!notification&&scheduleShowLeaseWork(ticket));
  assert(notification==(SHOW_LEASE_JOB|ticket));
  assert((notification&~SHOW_LEASE_JOB)==ticket);
  assert(!scheduleShowLeaseWork(ticket+1));
  notification=0;
 }
 assert(!scheduleShowLeaseWork(0)&&!scheduleShowLeaseWork(SHOW_LEASE_JOB));
 bool* flags[]={&worker,&fastRunning,&waiting,&uploading,&activationPending,&rebootAt,
                &ManagedCheckpoint::held,&settingsBusy,&wifiBusy,&audioBusy};
 for(auto flag:flags){
  *flag=true;assert(!showLeaseWorkerAvailable()&&!scheduleShowLeaseWork(123));*flag=false;
 }
 otaTask=false;assert(!scheduleShowLeaseWork(123));otaTask=true;
 initialized=false;assert(!scheduleShowLeaseWork(123));initialized=true;
 // Runtime sets showBusy before handing off its ticket. It must fence all
 // other jobs without accidentally preventing its own reserved submission.
 showBusy=true;assert(sharedWorkBusy()&&!settingsWorkerAvailable());
 assert(!scheduleSettingsWork()&&!scheduleWifiSettingsWork()&&!scheduleAudioRead());
 assert(scheduleShowLeaseWork(99));notification=0;showBusy=false;
 assert(!sharedWorkBusy()&&scheduleSettingsWork());assert(notification==OTA_SETTINGS);
 notification=0;assert(scheduleWifiSettingsWork());assert(notification==OTA_WIFI_SETTINGS);
 notification=0;assert(scheduleAudioRead());assert(notification==OTA_AUDIO_READ);
 puts("PASS real shared-worker scheduler: exact tickets, no overwrite, OTA/settings/audio exclusion, retirement");
}
'''
with tempfile.TemporaryDirectory() as tmp:
    tmp = Path(tmp)
    cpp = tmp / 'test.cpp'
    cpp.write_text('#include <initializer_list>\n' + stub + '\n' + job + '\n' + admission + '\n' + main)
    binary = tmp / 'test'
    subprocess.run(['g++','-std=c++11','-O2','-I'+str(runtime),str(cpp),'-o',str(binary)],check=True)
    subprocess.run([str(binary)],check=True)
