from pathlib import Path
import subprocess,tempfile
r=Path(__file__).resolve().parents[2]
s='\n'.join(x for x in (r/'BrainRing/src/runtime/SuiteUpdate.cpp').read_text().splitlines() if not x.startswith('#include'))
stub=r'''
#include <string>
#include <cstring>
#include <cstdio>
#include <cassert>
#include <functional>
#include <map>
#include <deque>
#include <vector>
#include <algorithm>
#include "Capacity.h"
#include "OtaProtocol.h"
#include "AppImageGuard.h"
#include <atomic>
#define portMAX_DELAY 0
using portMUX_TYPE=int;
#define portMUX_INITIALIZER_UNLOCKED 0
#define portENTER_CRITICAL(x) ((void)0)
#define portEXIT_CRITICAL(x) ((void)0)
void xSemaphoreTake(int,int){} void xSemaphoreGive(int){}
struct esp_app_desc_t {uint8_t app_elf_sha256[32]={1,2,3,4};};
esp_app_desc_t appDescriptor;
const esp_app_desc_t* esp_ota_get_app_description(){return &appDescriptor;}
namespace BrainOta {
struct BootHealth {
 bool ready=false;
 void poll(bool healthy,uint32_t){ready=healthy;}
};
}
namespace BrainRingRuntime {
std::atomic<uint8_t> bleStartupState{0};
bool healthyRadio=false;
bool wirelessHealthy(){return healthyRadio;}
}

namespace BrainRingRuntime {int lock=0;bool connected=true,statusSubscribed=true;struct Peer{uint32_t epoch=1;}blePeer;struct Core{struct {bool mode=true;}lamp;struct {uint8_t phase=7;}live;}core;bool desktopActive(){return false;}}
#define PROGMEM
#define SUITE_PAGE "page"
#define ESP_OK 0
#define pdTRUE 1
#define WIFI_AP_STA 3
#define WIFI_STA 1
#define HTTP_GET 0
#define HTTP_POST 1
struct String:std::string{using std::string::string;String(std::string s):std::string(s){}String(unsigned v):std::string(std::to_string(v)){}String(int v):std::string(std::to_string(v)){}void replace(const char*a,const char*b){size_t pos=0;while((pos=find(a,pos))!=npos){std::string::replace(pos,strlen(a),b);pos+=strlen(b);}}};
String operator+(const String&a,unsigned b){return String(std::string(a)+std::to_string(b));}String operator+(const String&a,int b){return String(std::string(a)+std::to_string(b));}
uint32_t tick=1000;uint32_t millis(){return tick;}void delay(int){}uint32_t esp_random(){return 1234;}using wifi_second_chan_t=int;int esp_wifi_get_channel(uint8_t*c,int*){*c=6;return 0;}
struct Q{size_t size;std::deque<std::vector<uint8_t>> items;};using QueueHandle_t=Q*;Q*xQueueCreate(int,size_t n){return new Q{n,{}};}int xQueueSend(Q*q,void*p,int){q->items.emplace_back((uint8_t*)p,(uint8_t*)p+q->size);return 1;}int xQueueReceive(Q*q,void*p,int){if(q->items.empty())return 0;memcpy(p,q->items.front().data(),q->size);q->items.pop_front();return 1;}
struct Wifi{bool works=true;String key;void mode(int){}void setSleep(bool x){assert(x);}bool softAP(const char*,const char*k,int,bool,int){key=k;return works;}void softAPdisconnect(bool){}}WiFi;
struct ESPClass{unsigned getFreeHeap(){return 100000;}bool restarted=false;void restart(){restarted=true;}}ESP;
enum{UPLOAD_FILE_START,UPLOAD_FILE_WRITE,UPLOAD_FILE_END,UPLOAD_FILE_ABORTED};struct HTTPUpload{int status=0;uint8_t*buf=nullptr;unsigned currentSize=0;};
struct WebServer{HTTPUpload u;String body;int code=0;std::map<std::string,std::function<void()>> routes,uploads;WebServer(int n){assert(n==81);}template<class F>void on(const char*p,int,F f){routes[p]=f;}template<class F,class G>void on(const char*p,int,F f,G g){routes[p]=f;uploads[p]=g;}void begin(){}void stop(){}void handleClient(){}HTTPUpload&upload(){return u;}String arg(const char*){return body;}void send(int c,const char*,const String&){code=c;}void send_P(int c,const char*,const char*){code=c;}};
struct esp_partition_t{std::vector<uint8_t>b;};int esp_partition_read(const esp_partition_t*p,unsigned at,void*b,size_t n){if(!p||at+n>p->b.size())return -1;memcpy(b,p->b.data()+at,n);return 0;}
namespace BrainOta {class DirectOta{public:bool active=false;bool begin(const char*,bool(*)(),int(*)()){return false;}bool recover(const char*,bool(*)(),int(*)()){return false;}void loop(uint32_t,bool){}};void hashBytes(const void*p,size_t n,uint8_t*out){uint32_t h=checksum(p,n);for(int i=0;i<32;i++)out[i]=uint8_t(h>>(8*(i%4)));}bool headerOK=true;bool validHeader(const Header&h){return headerOK&&headerShape(h);}class Writer{public:esp_partition_t storage,*part=nullptr;unsigned at=0,total=0;bool fail=false,committed=false;void abort(){at=total=0;part=nullptr;}bool begin(unsigned n,const uint8_t*){at=0;total=n;part=&storage;storage.b.assign(n,0);return !fail;}bool write(unsigned off,const void*b,size_t n){if(fail||off!=at||n>total-at)return false;memcpy(storage.b.data()+at,b,n);at+=n;return true;}bool finish(){return !fail&&at==total;}bool commit(){committed=true;return !fail;}};}
namespace BrainRingRuntime{unsigned modelCount=25;bool readyBattery=true;std::vector<BrainOta::Packet>sends;unsigned suiteRoster(uint8_t(*out)[6]){for(unsigned i=0;i<modelCount;i++){memset(out[i],0,6);out[i][0]=2;out[i][5]=i+1;}return modelCount;}bool suiteNodeReady(const uint8_t*){return readyBattery;}bool suiteSend(const uint8_t*,const uint8_t*b,size_t n){assert(n==248);BrainOta::Packet p;memcpy(&p,b,n);sends.push_back(p);return true;}}
'''
main=r'''
using namespace BrainRingRuntime;using namespace BrainOta;
void ack(uint8_t status=0,unsigned at=0){RxOta r;memcpy(r.mac,targets[node],6);r.p=outgoing;r.p.type=ACK;r.p.request=request;r.p.status=status;r.p.offset=at;seal(r.p);xQueueSend(otaQueue,&r,0);suiteLoop(tick);}
int main(){assert(startSuiteUpdate(123456)&&WiFi.key=="BR123456");assert(startSuiteUpdate(654321)&&WiFi.key=="BR654321");prepared=true;assert(!startSuiteUpdate(111111)&&WiFi.key=="BR654321");prepared=false;header.lampSize=70000;header.buttonSize=70000;header.headerSize=160;memcpy(header.magic,"BRUPD001",8);header.chip=9;header.protocol=1;prepared=true;phase=NEED_BUTTON;
 stage.begin(header.buttonSize,header.buttonHash);stage.at=stage.total;stage.storage.b[0]=0xe9;stage.storage.b[12]=9;stage.storage.b[32]=0x32;stage.storage.b[33]=0x54;stage.storage.b[34]=0xcd;stage.storage.b[35]=0xab;const char*role="BRAINRING_ROLE_BUTTON_S3_V1";memcpy(stage.storage.b.data()+1020,role,strlen(role));assert(imageRole(stage.part,stage.total,role));assert(!imageRole(stage.part,stage.total,"BRAINRING_ROLE_LAMP_S3_V1"));stage.storage.b[12]=0;assert(!imageRole(stage.part,stage.total,role));stage.storage.b[12]=9;
 targetCount=suiteRoster(targets);beginNodes();assert(phase==BUTTONS&&request==CONFIRM);ack(1);assert(request==BEGIN);ack(0);assert(request==DATA);Packet first=outgoing;ack(0,1);assert(offset==0); // stale/out-of-order ACK ignored
 tick+=30;suiteLoop(tick);assert(outgoing.offset==0); // drop -> retransmit same chunk
 while(request==DATA)ack(0,outgoing.offset+outgoing.length);assert(request==END&&!lamp.committed);ack();assert(request==CONFIRM&&verifyAfterBoot&&node==0);ack(3);assert(node==0&&!lamp.committed);ack();assert(node==1);
 for(unsigned i=1;i<25;i++)ack();assert(node==25&&phase==NEED_LAMP&&!lamp.committed); // only confirmed nodes permit lamp phase
 targetCount=1;node=0;phase=BUTTONS;readyBattery=false;makeRequest(CONFIRM,tick);ack(1);assert(phase==BLOCKED&&!lamp.committed);readyBattery=true;web.routes["/retry"]();assert(phase==BUTTONS);tick+=2000;suiteLoop(tick);assert(request==BEGIN);tick+=300001;suiteLoop(tick);assert(phase==BLOCKED&&!lamp.committed);
 stop();WiFi.works=false;assert(!startSuiteUpdate(123456)&&!suiteActive());
 puts("PASS actual group OTA controller:25 nodes,staged role/header validation,first-button transfer,retry/duplicate ACK,post-reboot confirmation,skip matching images,low/unknown charge,timeout,AP failure,lamp blocked until all nodes confirm");}
'''
with tempfile.TemporaryDirectory() as d:
 p=Path(d)/'suite.cpp';p.write_text(stub+s+main);b=Path(d)/'suite';subprocess.run(['g++','-std=c++17','-I'+str(r/'WirelessCommon'),str(p),'-o',str(b)],check=True);subprocess.run([str(b)],check=True)
