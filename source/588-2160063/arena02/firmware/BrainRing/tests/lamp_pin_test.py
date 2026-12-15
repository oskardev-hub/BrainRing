"""Exercise the actual owner credential lifecycle against in-memory NVS."""
import tempfile, subprocess, pathlib
root=pathlib.Path(__file__).resolve().parents[1]
with tempfile.TemporaryDirectory() as tmp:
    d=pathlib.Path(tmp)
    for h in ('Arduino.h','esp_system.h','Preferences.h'):
        (d/h).touch()
    (d/'pin.cpp').write_text(r'''
#include <cassert>
#include <cstring>
#include <cstdio>
#include <map>
#include <string>
std::map<std::string,unsigned> db;
bool fail=false;
struct Preferences {
 std::string name;
 bool begin(const char*n,bool){name=n;return true;}
 bool isKey(const char*k){return db.count(name+k);}
 unsigned getUInt(const char*k,unsigned def){return isKey(k)?db[name+k]:def;}
 unsigned putUInt(const char*k,unsigned v){if(fail)return 0;db[name+k]=v;return 4;}
 bool remove(const char*k){return db.erase(name+k);}
};
unsigned millis(){return 12;}
unsigned esp_random(){return 218654;}
std::string result;
bool allowReboot=true; int restarts=0;
namespace BrainRingRuntime { bool usbRebootAllowed(){return allowReboot;} void usbRestart(){++restarts;} }
struct {
 void println(const char* msg){result=msg;}
 void printf(const char* fmt,unsigned long pin){char buf[64];snprintf(buf,sizeof(buf),fmt,pin);result=buf;}
} Serial;
#include "LampPin.h"
void send(const char*s){while(*s)LampPin::input(*s++);}
int main(){
 uint32_t pin=0;
 db["broprtrust1"]=1;
 assert(LampPin::prepare()&&!db.count("broprtrust1"));
 assert(!LampPin::activate([]{return false;},pin));
 assert(LampPin::prepare()&&LampPin::activate([]{return true;},pin)&&pin==318654);
 db["broprtrust1"]=1;
 assert(LampPin::prepare()&&db.count("broprtrust1"));
 assert(LampPin::activate([]{return false;},pin));
 send("BR-PIN 123456\nBR-PIN 1234\nBR-PIN 999999\nBR-PIN 12abc4\nBR-PIN 2134567\n");
 assert(!db.count("br-pinpending"));
 send("\nBR-OWNER?\r\n");assert(result=="BR-OWNER LAMP-1");
 send("BR-PIN?\n");assert(result=="BR-PIN 318654\n");
 send("BR-REBOOT\n");assert(result=="BR-REBOOT NONE"&&!restarts);
 send("BR-PIN 704211\r\n");
 assert(result=="BR-PIN REBOOT");
 send("BR-PIN?\n");assert(result=="BR-PIN REBOOT");
 allowReboot=false;send("BR-REBOOT\n");assert(result=="BR-REBOOT BUSY"&&!restarts);
 allowReboot=true;send("BR-REBOOT\n");assert(result=="BR-REBOOT OK"&&restarts==1);
 assert(db["br-pinpending"]==704211&&LampPin::prepare()&&!db.count("broprtrust1"));
 fail=true;
 assert(!LampPin::activate([]{return true;},pin));
 fail=false;
 assert(LampPin::prepare()&&LampPin::activate([]{return true;},pin)&&pin==704211);
 send("BR-PIN?\n");assert(result=="BR-PIN 704211\n");
 puts("PASS first provisioning, revocation, malformed input, failed erase/write, USB reboot guard and reboot");
}
''')
    subprocess.run(['g++','-std=c++17','-I'+str(d),'-I'+str(root/'src/runtime'),str(d/'pin.cpp'),'-o',str(d/'pin')],check=True)
    subprocess.run([str(d/'pin')],check=True)
