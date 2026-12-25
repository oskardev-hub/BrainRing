"""Run the firmware BLE update handler with a deterministic two-slot queue."""
from pathlib import Path
import os
import subprocess
import tempfile

runtime = Path(__file__).resolve().parents[1] / "src/runtime"
source = (runtime / "SuiteUpdate.cpp").read_text()
# Mock only the platform, transport, and managed services. Compile the
# production sequencing, reset confirmation and button evidence code.
for name in ("RuntimeContext.h", "../../../WirelessCommon/OtaProtocol.h",
             "../../../WirelessCommon/OtaBootHealth.h"):
    source = source.replace(f'#include "{name}"', "")

support = r'''
#include <array>
#include <atomic>
#include <cassert>
#include <cstdio>
#include <cstring>
#include <cstdint>
#include <deque>
#include <vector>
#include "BlePeer.h"
namespace BrainRadio {constexpr int BUTTON_CAPACITY=128;}
namespace BrainOta {
struct BootHealth {bool ready=false,trial=false; void poll(bool ok,uint32_t){ready=ok;} bool pending(){return trial;}};
struct Packet {};
bool decode(const uint8_t*,int,Packet&){return false;}
}
struct Chip {unsigned restarts=0;void restart(){++restarts;}} ESP;
void delay(uint32_t){}
void quizLog(const char*,...){}
struct App {uint8_t app_elf_sha256[32]={42};} app;
const App* esp_ota_get_app_description(){return &app;}
using portMUX_TYPE=int;
constexpr int portMUX_INITIALIZER_UNLOCKED=0,portMAX_DELAY=0,pdTRUE=1,lock=0;
void portENTER_CRITICAL(int*m){assert(!*m);*m=1;}
void portEXIT_CRITICAL(int*m){assert(*m);*m=0;}
void xSemaphoreTake(int,int){}
void xSemaphoreGive(int){}
struct Queue {size_t capacity,size;std::deque<std::vector<uint8_t>> items;};
using QueueHandle_t=Queue*;
QueueHandle_t xQueueCreate(size_t capacity,size_t size){
 static Queue q{capacity,size,{}};return &q;
}
bool xQueueSend(Queue*q,const void*data,int){
 if(q->items.size()>=q->capacity)return false;
 const auto*b=static_cast<const uint8_t*>(data);
 q->items.emplace_back(b,b+q->size);return true;
}
bool xQueueReceive(Queue*q,void*out,int){
 if(q->items.empty())return false;
 memcpy(out,q->items.front().data(),q->size);q->items.pop_front();return true;
}
namespace BrainRingRuntime {
std::atomic<uint8_t> bleStartupState{2};
BlePeer blePeer;
bool connected=true,statusSubscribed=true,held=false;
int uploads=0,resets=0;
uint8_t sample=0,stagedRole=0;
uint32_t managedLampStageRelease(){return 2160070;}
bool radioUp=true,localWifi=false;
bool wirelessHealthy(){return radioUp;}
bool managedLocalWifi(){return localWifi;}
bool managedBootPrerequisites(){return true;}
void managedStatus(uint8_t*b){b[5]=stagedRole?19:16;b[13]=stagedRole;b[9]=++sample;}
void managedLoop(uint32_t){}
bool managedHeld(){return held;}
bool managedButtonBusy(){return false;}
uint32_t managedButtonCacheRelease(){return 7;}
unsigned suiteRoster(uint8_t (*)[6]){return 0;}
bool suiteNodeEvidence(const uint8_t*,uint32_t&,uint32_t&){return false;}
uint8_t managedCommit(uint32_t){return 0;}
uint8_t managedSelectButtons(const uint8_t*,uint32_t){return 0;}
uint8_t managedUpload(uint8_t op,const uint8_t*,unsigned,uint32_t){if(op==40)return 11;++uploads;return 0;}
uint8_t managedLocalRefusal(){return 60;}
unsigned games=0;uint8_t gameReply=0;
uint8_t phoneGame(const uint8_t*,unsigned n){assert(n==7);++games;return gameReply;}
void phoneGameStatus(uint8_t*b){const uint32_t id=77;b[8]=0;memcpy(b+9,&id,4);b[19]=1;}
uint8_t managedCommand(uint8_t op){return op==17?0:6;}
uint8_t requestFactoryReset(){++resets;held=true;return 0;}
}
'''
cases = r'''
using namespace BrainRingRuntime;
using Reply=std::array<uint8_t,20>;
Reply readReply(){
 Reply b{};suiteBleRead(b.data(),blePeer.epoch);return b;
}
template<size_t N> bool writeFrame(const uint8_t (&b)[N]){
 return suiteBleWrite(b,N,blePeer.epoch);
}
int main(){
 assert(setupSuiteBle()&&blePeer.connect(1)==1);
 suiteLoop(5100);
 const auto boot=readReply();
 assert(boot[0]==0xb9&&boot[1]==1&&boot[2]==42);
 stagedRole=1;
 const uint8_t stageHello[]={0xb7,16,1,0,4,3,2,1};
 const uint8_t stageQuery[]={0xb7,17,2,0};
 assert(writeFrame(stageHello));suiteLoop(5110);assert(readReply()[19]==0xe1);
 assert(writeFrame(stageQuery));suiteLoop(5120);
 auto report=readReply();uint32_t version=0;memcpy(&version,report.data()+9,4);
 assert(report[19]==0xa3&&version==2160070&&report[13]==1);
 stagedRole=2;
 const uint8_t buttonQuery[]={0xb7,17,3,0};
 assert(writeFrame(buttonQuery));suiteLoop(5130);assert(readReply()[19]!=0xa3);
 stagedRole=0;
 const uint8_t hello[]={0xb7,16,0xfe,0xff,1,2,3,4};
 assert(writeFrame(hello));
 const auto waiting=readReply();
 assert(waiting[0]==0xb8&&waiting[1]==1&&!waiting[14]);
 suiteLoop(5200);
 auto ack=readReply();
 assert(ack[14]&&!ack[4]&&ack[19]==0xe1&&!memcmp(ack.data()+15,hello+4,4));
 const uint8_t chunk[]={0xb7,32,255,255,11};
 const uint8_t conflict[]={0xb7,32,255,255,12};
 assert(writeFrame(chunk));suiteLoop(5300);
 const auto saved=readReply();
 assert(saved[14]&&!saved[4]&&uploads==1);
 assert(writeFrame(conflict));suiteLoop(5400);
 assert(readReply()[4]==2&&uploads==1);
 assert(writeFrame(chunk));suiteLoop(5500);
 assert(readReply()==saved&&uploads==1);
 // Late legacy rejection may echo its own nonce, never replace the live nonce.
 const uint8_t legacy[]={0xb7,1,7,0,0,0,0,0,0,0,0,9,9,9,9};
 assert(writeFrame(legacy));suiteLoop(5600);
 assert(readReply()[4]==5&&readReply()[15]==9);
 // Sequence wraps. Even an application-level failure must replay precisely.
 const uint8_t refused[]={0xb7,18,0,0};
 assert(writeFrame(refused));suiteLoop(5700);
 const auto negative=readReply();
 assert(negative[4]==6&&!memcmp(negative.data()+15,hello+4,4));
 assert(writeFrame(conflict));assert(writeFrame(refused));assert(!writeFrame(refused));
 suiteLoop(5800);assert(readReply()==negative);
 // Reused hardware handle must not see an old session's answer or run stale work.
 const uint8_t oldChunk[]={0xb7,32,1,0,42};
 assert(writeFrame(oldChunk));
 assert(blePeer.disconnect(1)&&blePeer.connect(1)==1);
 suiteLoop(5900);assert(readReply()==boot&&uploads==1);
 assert(writeFrame(oldChunk));suiteLoop(6000);
 assert(readReply()[4]==2&&readReply()[15]==0&&uploads==1);
 const uint8_t nextHello[]={0xb7,16,1,0,9,8,7,6};
 // A refused phone START names its cause (60: game open) in byte 19.
 const uint8_t start[]={0xb7,40,2,0};
 assert(writeFrame(nextHello));suiteLoop(6050);readReply();
 assert(writeFrame(start));suiteLoop(6080);
 const auto busy=readReply();assert(busy[4]==11&&busy[19]==60&&uploads==1);
 // The game lane reports the open session, also when the lamp asks to wait.
 const uint8_t game[]={0xb7,42,3,0,1,77,0,0,0,0,0},beyond[]={0xb7,43,4,0};
 assert(writeFrame(game));suiteLoop(6085);
 auto lane=readReply();assert(!lane[4]&&lane[9]==77&&lane[19]==1&&games==1);
 assert(writeFrame(game));suiteLoop(6086);assert(readReply()==lane&&games==1);
 assert(writeFrame(beyond));suiteLoop(6087);assert(readReply()[4]==5&&games==1);
 const uint8_t reset[]={0xb7,30,4,0,9,8,7,6,'B','R','F','R'};
 assert(writeFrame(reset));suiteLoop(6100);
 auto committed=readReply();assert(committed[19]==0xfa&&resets==1);
 assert(writeFrame(nextHello));assert(readReply()==committed);
 suiteLoop(6200);assert(readReply()==committed&&resets==1);
 // A new image whose radio never comes up returns to the previous one after
 // 120 s, but not during local Wi-Fi maintenance and never once it is confirmed.
 radioUp=false;health.ready=false;health.trial=true;
 suiteLoop(119000);assert(ESP.restarts==0);
 localWifi=true;suiteLoop(120000);assert(ESP.restarts==0);
 localWifi=false;suiteLoop(120001);assert(ESP.restarts==1);
 health.trial=false;suiteLoop(130000);assert(ESP.restarts==1);
 radioUp=true;suiteLoop(130001);assert(health.ready);
 puts("PASS OTA immediate HELLO read, exact retry, nonce, queue full, wrap, reconnect, busy reason, reset receipt, unhealthy first boot returns");
}
'''

with tempfile.TemporaryDirectory() as temp:
    test = Path(temp) / "suite.cpp"
    exe = Path(temp) / "suite"
    test.write_text(support + source + cases)
    subprocess.run([os.environ.get("CXX", "g++"), "-std=c++17", "-Wall", "-Wextra",
                    "-I", str(runtime), str(test), "-o", str(exe)], check=True)
    subprocess.run([str(exe)], check=True)
