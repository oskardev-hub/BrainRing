from pathlib import Path
import ast,subprocess,tempfile
root=Path(__file__).resolve().parents[2];common=root/'WirelessCommon'
tree=ast.parse((common/'tests/ota_test.py').read_text());stub=next(ast.literal_eval(n.value) for n in tree.body if isinstance(n,ast.Assign) and any(isinstance(t,ast.Name) and t.id=='stub' for t in n.targets))
stub+=r'''
#include <atomic>
#define BRAINRING_WIRELESS 1
struct String {
 std::string value;String(){}String(const char*s):value(s){}String(std::string s):value(s){}String(char c):value(1,c){}
 template<class T>String(T n):value(std::to_string(n)){}
 const char*c_str()const{return value.c_str();}size_t length()const{return value.length();}char operator[](size_t i)const{return value[i];}
 String&operator+=(char c){value+=c;return *this;}String&operator+=(const char*s){value+=s;return *this;}
 friend bool operator!=(const String&a,const String&b){return a.value!=b.value;}
 friend String operator+(const String&a,const String&b){return String(a.value+b.value);}
};
struct IPAddress {IPAddress(int,int,int,int){}};
using wifi_second_chan_t=int;
int esp_wifi_get_channel(uint8_t*c,int*s){*c=6;*s=0;return 0;}
int wifiChanges=0;struct Wifi {void mode(int){++wifiChanges;}void disconnect(bool,bool){}void softAPdisconnect(bool){}void softAPConfig(IPAddress,IPAddress,IPAddress){}bool softAP(const char*,const char*,int){return true;}}WiFi;
void xSemaphoreTake(int,int){}void xSemaphoreGive(int){}
struct esp_now_peer_info_t {uint8_t peer_addr[6];int ifidx;};bool esp_now_is_peer_exist(const uint8_t*){return true;}int esp_now_add_peer(esp_now_peer_info_t*){return 0;}
const int OTA_HTTP_GET=1,OTA_HTTP_POST=2;
struct WebServer {
 std::map<std::string,std::function<void()>>handlers;String content,requestedToken,offset;int code=0;
 WebServer(int){}void collectHeaders(const char**,int){}void on(const char*p,int,std::function<void()>f){handlers[p]=f;}
 String arg(const char*p){return !strcmp(p,"plain")?content:offset;}
 String header(const char*){return requestedToken;}
 void send(int n,const char*,String){code=n;}void begin(){}void stop(){}void handleClient(){}
};
namespace BrainRingRuntime {
 bool otaActive();void wirelessRestart(){}void syncNetwork(bool){}bool prepareRadioCoexistence(){return true;}
 int lock=0;bool connected=true;
 struct Core {struct Lamp{bool mode=false;}lamp;struct Live {int phase=0;}live;}core;
 struct Tx{void notify(const uint8_t*,size_t){}}txObject,*tx=&txObject;
 void quizLog(const char*){}
}
'''
source=(root/'BrainRing/src/runtime/OtaRuntime.cpp').read_text();source='\n'.join(l for l in source.splitlines() if not l.startswith('#include'))
main=r'''
using namespace BrainRingRuntime;
String hex(const void*p,size_t n){String s;const char*h="0123456789abcdef";auto b=(const uint8_t*)p;while(n--){s+=h[*b>>4];s+=h[*b++&15];}return s;}
int request(const char*path,const void*p=nullptr,size_t n=0,uint32_t at=0){otaHttp.content=n?hex(p,n):String("");otaHttp.offset=String(at);otaHttp.code=0;otaHttp.handlers[path]();return otaHttp.code;}
void ack(uint8_t status=0,uint32_t at=0){BrainOta::Packet a=otaRequest;a.type=BrainOta::ACK;a.request=otaRequest.type;a.status=status;a.offset=at;BrainOta::seal(a);otaReceive(otaMacs[otaNode],(uint8_t*)&a,sizeof(a));otaLoop(++clockMs);}
int main(){
 otaSetup();uint8_t control[20]={0x68,1,1,0,11,22,33};uint8_t macs[5][6]={{2,1,2,3,4,5}};
 uint8_t cancelControl[20]={};cancelControl[2]=0;int beforeWifi=wifiChanges;assert(otaControl(cancelControl,1,macs)&&wifiChanges==beforeWifi&&!otaActive());
 core.live.phase=3;assert(!otaControl(control,1,macs));core.live.phase=0;assert(otaControl(control,1,macs)&&otaActive());
 assert(request("/br/ota/status")==403);otaHttp.requestedToken=otaToken;assert(request("/br/ota/status")==200);
 uint8_t other[20];memcpy(other,control,20);other[4]++;assert(!otaControl(other,1,macs));
 std::vector<uint8_t>button(66017),lamp(68033);for(size_t i=0;i<button.size();i++)button[i]=(i*3)&255;for(size_t i=0;i<lamp.size();i++)lamp[i]=(i*7)&255;
 for(auto*p:{&button,&lamp}){(*p)[0]=0xe9;(*p)[12]=9;(*p)[13]=0;}
 BrainOta::Header h={};memcpy(h.magic,"BRUPD001",8);h.headerSize=160;h.lampSize=lamp.size();h.buttonSize=button.size();h.chip=9;h.protocol=1;
 BrainOta::hashBytes(button.data(),button.size(),h.buttonHash);BrainOta::hashBytes(lamp.data(),lamp.size(),h.lampHash);BrainOta::hashBytes(&h,128,h.headerHash);
 auto bad=h;bad.chip=5;assert(request("/br/ota/start",&bad,sizeof(bad))==400);assert(request("/br/ota/start",&h,sizeof(h))==200&&otaState==2);
 assert(request("/br/ota/lamp",lamp.data(),4096)==400&&selected==&running);
 assert(request("/br/ota/button",button.data()+192,192,192)==409);assert(request("/br/ota/distribute")==400);
 for(uint32_t at=0;at<button.size();){size_t n=std::min(size_t(4096),button.size()-at);assert(request("/br/ota/button",button.data()+at,n,at)==200);assert(request("/br/ota/button",button.data()+at,n,at)==200);at+=n;}
 assert(request("/br/ota/distribute")==200&&otaState==3&&otaNode==0);otaLoop(++clockMs);assert(otaRequest.type==BrainOta::BEGIN);
 // A missing assigned button blocks lamp commit, then retries BEGIN.
 clockMs+=30001;otaLoop(clockMs);assert(otaState==4&&otaRequest.type==BrainOta::BEGIN);assert(request("/br/ota/lamp",lamp.data(),4096)==400);
 ack(0,0);assert(otaRequest.type==BrainOta::DATA);
 auto before=nextOffset;ack(0,333);assert(nextOffset==before); // impossible ACK does not advance
 while(transferStep==BrainOta::DATA){uint32_t end=otaRequest.offset+otaRequest.length;ack(0,end);}
 assert(transferStep==BrainOta::END&&otaDone==0);ack(0,button.size());assert(transferStep==BrainOta::CONFIRM&&otaDone==0);
 assert(request("/br/ota/lamp",lamp.data(),4096)==400); // delivery alone is insufficient
 ack(0,button.size());assert(otaState==5&&otaDone==1&&selected==&running);
 for(uint32_t at=0;at<lamp.size();){size_t n=std::min(size_t(4096),lamp.size()-at);assert(request("/br/ota/lamp",lamp.data()+at,n,at)==200);assert(request("/br/ota/lamp",lamp.data()+at,n,at)==200);at+=n;}
 assert(selected==&running);assert(request("/br/ota/commit")==200&&selected==&spare&&otaState==7);assert(request("/br/ota/commit")==200);assert(request("/br/ota/cancel")==409);

 // Five bound nodes: each exact post-reboot response is required independently.
 stopOta();selected=&running;otaRebootAt=0;for(int i=0;i<5;i++){memcpy(macs[i],macs[0],6);macs[i][5]=i+10;}
 assert(otaControl(control,31,macs));otaHttp.requestedToken=otaToken;assert(request("/br/ota/start",&h,sizeof(h))==200);
 for(uint32_t at=0;at<button.size();){size_t n=std::min(size_t(4096),button.size()-at);assert(request("/br/ota/button",button.data()+at,n,at)==200);at+=n;}
 assert(request("/br/ota/distribute")==200);otaLoop(++clockMs);
 for(int i=0;i<5;i++){assert(otaNode==i);ack(2,button.size());assert(transferStep==BrainOta::CONFIRM);ack(0,button.size());assert(otaDone==((1<<(i+1))-1));}
 assert(otaState==5&&selected==&running);assert(request("/br/ota/cancel")==200&&!otaActive());
 // Cancel an in-flight node: repeat ABORT before radio teardown, not a 30s blue freeze.
 assert(otaControl(control,1,macs));otaHttp.requestedToken=otaToken;assert(request("/br/ota/start",&h,sizeof(h))==200);
 otaNode=0;otaState=3;otaStepAt=clockMs;assert(request("/br/ota/cancel")==200&&otaActive());
 for(int i=0;i<7;i++){clockMs+=30;otaLoop(clockMs);BrainOta::Packet aborted;assert(BrainOta::decode(lastRadio.data(),lastRadio.size(),aborted)&&aborted.type==BrainOta::ABORT&&aborted.total==button.size());}
 clockMs+=30;otaLoop(clockMs);assert(!otaActive());
 puts("PASS production OTA master: active-game refusal, session token, corrupt/wrong-chip header, sequential/duplicate upload, offline target retry, invalid ACK rejection, no lamp upload before post-boot confirmation, lamp SHA256 commit last and commit retry");
}
'''
with tempfile.TemporaryDirectory() as d:
 p=Path(d);(p/'esp_ota_ops.h').write_text('');(p/'mbedtls').mkdir();(p/'mbedtls/sha256.h').write_text('');cpp=p/'master.cpp';cpp.write_text(stub+'\n#include "OtaFlash.h"\n'+source+main)
 subprocess.run(['g++','-std=c++11','-Wno-deprecated-declarations','-I'+str(p),'-I'+str(common),str(cpp),'-lcrypto','-o',str(p/'master')],check=True)
 subprocess.run([str(p/'master')],check=True)
