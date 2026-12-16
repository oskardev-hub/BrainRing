"""Inject null returns into the real GATT setup code before advertising."""
from pathlib import Path
import os
import subprocess
import tempfile

runtime = Path(__file__).resolve().parents[1] / "src/runtime"
source = (runtime / "BleServer.cpp").read_text()
setup = source[source.index("bool setupBle() {"):source.index("} // namespace BrainRingRuntime")]
support = r'''
#include <cassert>
#include <cstdint>
#include <cstdio>
constexpr int QUIZ_DEFAULT_PIN=10, BLE_HS_IO_DISPLAY_ONLY=0, BLE_GAP_CONN_MODE_UND=0;
constexpr int traceGapEvent=0,lock=0,portMAX_DELAY=0;
constexpr auto SERVICE="service",TX_UUID="status",RX_UUID="commands";
namespace NIMBLE_PROPERTY {enum{READ=1, READ_ENC=2, READ_AUTHEN=4, NOTIFY=8,
                                 WRITE=16, WRITE_ENC=32, WRITE_AUTHEN=64};}
namespace LampPin {template<class Fn> bool activate(Fn,uint32_t&){return true;}}
namespace ScopedBle {constexpr auto StatusUuid="scoped";}
namespace ScoreHistoryWire {constexpr int Size=200;}
namespace BrDiag {constexpr int PageMax=200;}
int indexOfFailure,created;
bool started,advertise,advertiseFailure,reAdvertise,indicatorSettingsAvailable;
void quizLog(const char*,...){}
bool setupSuiteBle(){return true;}
void xSemaphoreTake(int,int){}
void xSemaphoreGive(int){}
unsigned millis(){return 0;}
struct Core {void snapshot(uint8_t*,unsigned){}} core;
struct Callback {explicit Callback(int=0){}};
using Connection=Callback;using StatusRead=Callback;using Commands=Callback;
using ConfigRead=Callback;using NameRead=Callback;using MetadataRead=Callback;
using AudioConfigRead=Callback;using ProfilesRead=Callback;using FirmwareUpdate=Callback;
using ScoreHistoryRead=Callback;using DiagnosticRead=Callback;
struct NimBLECharacteristic {
 bool configured=false;
 void setCallbacks(Callback*cb){configured=true;delete cb;}
 void setValue(const uint8_t*,size_t){configured=true;}
} characteristic,*tx,*scopedTx;
struct NimBLEService {
 NimBLECharacteristic*createCharacteristic(const char*,int,int=20){
  ++created;return created==indexOfFailure?nullptr:&characteristic;
 }
} service;
using NimBLEUUID=const char*;
struct NimBLEServer {
 void advertiseOnDisconnect(bool){}
 void setCallbacks(Callback*cb){delete cb;}
 NimBLEService*createService(const char*){return &service;}
 bool start(){started=true;return true;}
} server;
struct NimBLEAdvertisementData {void setName(const char*){}};
struct NimBLEAdvertising {
 void addServiceUUID(const char*){}
 void setConnectableMode(int){}
 void enableScanResponse(bool){}
 void setMinInterval(int){}
 void setMaxInterval(int){}
 void setScanResponseData(NimBLEAdvertisementData&){}
 bool start(){advertise=!advertiseFailure;return advertise;}
 bool isAdvertising(){return advertise;}
} advertising;
void applyAdvertisement(NimBLEAdvertising*,int){}
namespace NimBLEDevice {
 bool init(const char*){return true;}
 bool setCustomGapHandler(int){return true;}
 int getNumBonds(){return 0;}
 bool deleteAllBonds(){return true;}
 void setSecurityAuth(bool,bool,bool){}
 void setSecurityIOCap(int){}
 void setSecurityPasskey(uint32_t){}
 NimBLEServer*createServer(){return &server;}
 NimBLEAdvertising*getAdvertising(){return indexOfFailure==-1?nullptr:&advertising;}
}
'''
cases = r'''
int main(){
 assert(setupBle()&&started&&advertise&&created==21);
 for(indexOfFailure=1;indexOfFailure<=21;++indexOfFailure){
  created=0;advertise=started=false;
  const bool optional=indexOfFailure>=16&&indexOfFailure<=20;
  assert(setupBle()==optional);
  assert(started==optional&&advertise==optional);
  if(indexOfFailure==20)assert(!indicatorSettingsAvailable);
 }
 indexOfFailure=-1;
 assert(!setupBle()&&!advertise);
 indexOfFailure=0;advertiseFailure=true;
 assert(setupBle()&&reAdvertise&&!advertise);
 puts("PASS BLE setup: 16 required, 5 optional, absent advertiser, retry on advertising failure");
}
'''
with tempfile.TemporaryDirectory() as temp:
    test = Path(temp) / "startup.cpp"
    exe = Path(temp) / "startup"
    test.write_text(support + setup + cases)
    subprocess.run([os.environ.get("CXX", "g++"), "-std=c++17", "-Wall", "-Wextra",
                    "-fsanitize=undefined", "-fno-sanitize-recover=undefined",
                    str(test), "-o", str(exe)], check=True)
    subprocess.run([str(exe)], check=True)
