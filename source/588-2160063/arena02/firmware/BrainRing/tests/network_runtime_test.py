from pathlib import Path
import subprocess,tempfile
root=Path(__file__).resolve().parents[1]/'src/runtime'
source=(root/'NetworkControl.cpp').read_text();source='\n'.join(l for l in source.splitlines() if not l.startswith('#include'))
stub=r'''
#include "ControllerCore.h"
#include "BlePeer.h"
#include "WifiConfig.h"
#include "SettingsWork.h"
#include "RadioCoordinator.h"
#include "WifiReason.h"
#include "LampAccessPoint.h"
#include <cassert>
#include <cstdio>
#include <map>
#include <string>
#include <vector>
#include <algorithm>
#include <atomic>
using String=std::string;using std::min;
#define portMAX_DELAY 0
#define WIFI_OFF 0
#define WIFI_STA 1
#define WIFI_AP_STA 3
#define WIFI_MODE_AP 2
#define ESP_MAC_WIFI_SOFTAP 1
typedef int wifi_second_chan_t;
#define WL_IDLE_STATUS 0
#define WL_CONNECTED 3
#define STA_CONNECTED_BIT 16
#define WL_CONNECT_FAILED 4
#define WIFI_SCAN_RUNNING -1
#define WIFI_SCAN_FAILED -2
#define WIFI_AUTH_OPEN 0
void xSemaphoreTake(int,int){}void xSemaphoreGive(int){}int lock=0;
int constrain(int n,int low,int high){return std::max(low,std::min(n,high));}
struct IPAddress{uint8_t bytes[4]={};IPAddress(unsigned n=0){for(int i=0;i<4;++i)bytes[i]=n>>(8*i);}uint8_t operator[](int i)const{return bytes[i];}};
struct WifiMock{int modeValue=0,statusValue=0,scanResult=-1,joins=0,scanCalls=0,disconnects=0;bool associatedWithoutIp=false;unsigned ip=0x1401a8c0;String savedName,savedPass;
 void persistent(bool){}void setAutoReconnect(bool){}void mode(int m){assert(m==WIFI_STA||m==WIFI_OFF||m==WIFI_AP_STA);modeValue=m;}int getMode(){return modeValue;}
 int apStarts=0,apChannel=0;String apName,apPass;bool apFail=false;bool softAP(const char*n,const char*p,int ch,int,int max){assert(modeValue==WIFI_AP_STA&&max==4);if(apFail)return false;apName=n;apPass=p;apChannel=ch;apStarts++;return true;}void softAPdisconnect(bool){if(modeValue==WIFI_AP_STA)modeValue=WIFI_STA;}
 void setSleep(bool enabled){assert(enabled);}void disconnect(bool,bool){disconnects++;statusValue=0;associatedWithoutIp=false;}
 void begin(const char*s,const char*p){assert(modeValue==WIFI_STA||modeValue==WIFI_AP_STA);savedName=s;savedPass=p?p:"";joins++;}
 int status(){return statusValue;}
 int getStatusBits(){return statusValue==WL_CONNECTED||associatedWithoutIp ? STA_CONNECTED_BIT : 0;}
 int scanNetworks(bool,bool,bool,int){scanCalls++;return -1;}void scanDelete(){}
 int scanComplete(){return scanResult;}String SSID(int i){return i==0?"Weak":"Strong";}int RSSI(int i=0){return i==0?-80:-40;}int encryptionType(int){return 1;}
 IPAddress localIP(){return IPAddress(ip);}
}WiFi;
int scanStops=0;void esp_wifi_scan_stop(){scanStops++;}
#define WIFI_SECOND_CHAN_NONE 0
#define ESP_OK 0
uint32_t esp_random(){static uint32_t x=12345;x=x*1103515245u+12345u;return x;}void esp_read_mac(uint8_t*m,int){const uint8_t v[6]={0x24,0x6f,0x28,0x01,0xab,0xcd};memcpy(m,v,6);}
int channelNow=6;int esp_wifi_get_channel(uint8_t*c,wifi_second_chan_t*s){*c=channelNow;*s=0;return 0;}
bool channelFail=false;int esp_wifi_set_channel(uint8_t n,int){if(channelFail)return -1;channelNow=n;return ESP_OK;}
struct Preferences{static std::vector<uint8_t> bytes;static bool fail;static std::map<std::string,std::string> text;static uint8_t apMode;uint8_t getUChar(const char*,uint8_t d){return apMode==255?d:apMode;}size_t putUChar(const char*,uint8_t v){if(fail)return 0;apMode=v;return 1;}String getString(const char*k,String d){return text.count(k)?text[k]:d;}size_t putString(const char*k,const char*v){text[k]=v;return strlen(v);}bool begin(const char*,bool){return true;}size_t getBytes(const char*,uint8_t*p,size_t n){if(n!=bytes.size())return 0;memcpy(p,bytes.data(),n);return n;}size_t putBytes(const char*,const uint8_t*p,size_t n){if(fail)return 0;bytes.assign(p,p+n);return n;}void end(){}};
std::vector<uint8_t> Preferences::bytes;bool Preferences::fail=false;std::map<std::string,std::string> Preferences::text;uint8_t Preferences::apMode=255;
namespace BrainRingRuntime{
struct AudioRequest{uint8_t packet[20];uint32_t epoch;};
uint16_t operatorPairingCode(){return 1234;}
ControllerCore core;BlePeer blePeer;bool connected=true,statusSubscribed=true,pendingAck=false,pendingReject=false,pendingRejectStorage=false;
uint16_t pendingSequence=0,rejectedSequence=0;uint32_t pendingAckEpoch=0,pendingRejectEpoch=0;
struct TX{std::vector<uint8_t>last;void notify(const uint8_t*p,size_t n){last.assign(p,p+n);}}mockTX,*tx=&mockTX;
bool originalWorkBusy(){return false;}bool phoneWorkBusy(){return false;}bool workerAvailable=true,scheduleOkay=true;bool settingsWorkBusy(){return false;}bool audioReadBusy(){return false;}bool settingsWorkerAvailable(){return workerAvailable;}bool scheduleWifiSettingsWork(){return scheduleOkay;}
bool notifyOkay=true;bool suiteActive(){return false;}
bool managedLocalWifi(){return false;}bool managedButtonWifi(){return false;}
bool notifyFrame(const uint8_t*p,size_t n,uint32_t epoch){if(!notifyOkay||!blePeer.current(epoch))return false;tx->last.assign(p,p+n);return true;}
}
'''
main=r'''
using namespace BrainRingRuntime;
static int seq=0;static unsigned now=100;
AudioRequest request(int op){AudioRequest r={};r.packet[0]=0x66;r.packet[1]=4;r.packet[2]=op;r.packet[17]=++seq;r.packet[18]=seq>>8;r.epoch=blePeer.epoch;return r;}
bool run(AudioRequest r){ControllerCore::checksum(r.packet);pendingAck=pendingReject=false;processWifiRequest(r,++now);if(wifiSettingsWorkBusy()){if(wifiWork.phase.load()==SettingsWork::Writing)runWifiSettingsWork();serviceWifiSettings();}bool ok=pendingAck&&!pendingReject;if(ok&&(r.packet[2]==3||r.packet[2]==4||r.packet[2]==8))assert(wifiConfigured()==(wifi.enabled&&wifi.ssidLen>0));pendingAck=pendingReject=false;updateWifi(now);return ok;}
void credentials(const char*name,const char*pass){auto r=request(1);r.packet[3]=1;r.packet[4]=strlen(name);r.packet[5]=strlen(pass);assert(run(r));String data=String(name)+pass;for(size_t off=0;off<data.length();off+=12){r=request(2);r.packet[3]=off;r.packet[4]=std::min(size_t(12),data.length()-off);memcpy(r.packet+5,data.data()+off,r.packet[4]);assert(run(r));}}
int main(){blePeer.connect(1);initializeWifi();updateWifi(now);assert(WiFi.modeValue==WIFI_STA&&!wifiConfigured());
 credentials("QuizWiFi","test1234");auto commit=request(3);assert(run(commit));assert(wifiConfigured()&&WiFi.modeValue==WIFI_STA&&WiFi.joins==1&&WiFi.savedName=="QuizWiFi"&&WiFi.savedPass=="test1234");
 for(int i=0;i<100;i++){core.lamp.mode=i%2;updateWifi(++now);assert(wifiConfigured()&&WiFi.modeValue==WIFI_STA);}
 assert(run(commit)&&WiFi.joins==1); // Same sequence must not recommit/restart.
 WiFi.statusValue=WL_CONNECTED;updateWifi(++now);assert(run(request(0)));assert(tx->last.size()==20&&tx->last[3]==3&&tx->last[9]==20);
 // Arduino reports WL_IDLE_STATUS at STA_CONNECTED and STA_LOST_IP and
 // only reports WL_CONNECTED after STA_GOT_IP. A link without IP is not online.
 WiFi.statusValue=WL_IDLE_STATUS;WiFi.associatedWithoutIp=true;WiFi.ip=0;
 int beforeLeaseLoss=WiFi.joins;
 updateWifi(++now);assert(!routerTrafficAllowed());
 assert(run(request(0)));assert(tx->last[3]==2&&tx->last[6]==0);
 assert((tx->last[18]>>4)==WifiReason::Addressing);
 now+=5000;updateWifi(now);
 assert(WiFi.joins==beforeLeaseLoss); // allow DHCP to renew on the existing link
 WiFi.statusValue=WL_CONNECTED;WiFi.associatedWithoutIp=false;WiFi.ip=0x1401a8c0;
 updateWifi(++now);assert(routerTrafficAllowed());
 assert(run(request(0))&&tx->last[3]==3&&tx->last[18]==0); // reconnected: no stale failure
 WiFi.statusValue=0;updateWifi(++now);int joins=WiFi.joins;
 assert(run(request(0)));assert((tx->last[18]&15)==WifiReason::SignalLost);
 now+=998;updateWifi(now);assert(WiFi.joins==joins);
 statusSubscribed=false;updateWifi(++now);assert(WiFi.joins==joins);
 statusSubscribed=true;updateWifi(++now);assert(WiFi.joins==joins+1);
 credentials("Changed","newpass1");Preferences::fail=true;assert(!run(request(3)));assert(WiFi.savedName=="QuizWiFi");Preferences::fail=false;
 // Active question rejects scan and credential mutation, including forget.
 core.lamp.mode=false;core.live.phase=2;assert(!run(request(4)));assert(!run(request(5)));core.live.phase=0;
 auto stale=request(1);stale.packet[3]=1;stale.packet[4]=4;blePeer.disconnect(1);blePeer.connect(2);assert(!run(stale));
 assert(run(request(5)));assert(scanning&&scanLaunching);now+=400;updateWifi(now);WiFi.scanResult=2;updateWifi(++now);assert(!scanning&&count==2&&String(networks[0].name)=="Strong"&&WiFi.modeValue==WIFI_STA);
 auto read=request(6);read.packet[3]=0;read.packet[4]=0;assert(run(read));assert(tx->last[2]==1&&tx->last[5]==6&&!memcmp(tx->last.data()+8,"Strong",6));
 auto toggle=request(8);toggle.packet[3]=0;assert(run(toggle)&&!wifiConfigured()&&wifi.ssidLen&&wifi.passLen);toggle=request(8);toggle.packet[3]=1;assert(run(toggle)&&wifiConfigured()&&WiFi.savedPass=="test1234");
 assert(run(request(4)));assert(!wifiConfigured()&&WiFi.modeValue==WIFI_STA&&Preferences::bytes.size()==104);
 // Worker completion is independent of the original BLE peer, but ACK is not.
 credentials("Deferred","test5678");auto defer=request(3);ControllerCore::checksum(defer.packet);
 pendingAck=pendingReject=false;processWifiRequest(defer,++now);
 assert(wifiSettingsWorkBusy()&&!pendingAck&&!pendingReject&&!wifiConfigured()&&!localWifiCanStart());
 auto competing=request(4);ControllerCore::checksum(competing.packet);processWifiRequest(competing,++now);assert(wifiSettingsWorkBusy()&&!pendingAck&&!pendingReject);
 runWifiSettingsWork();assert(!wifiConfigured()&&!pendingAck);
 blePeer.disconnect(2);blePeer.connect(2);serviceWifiSettings();
 assert(wifiConfigured()&&!pendingAck&&!pendingReject&&!wifiSettingsWorkBusy());updateWifi(now);assert(WiFi.savedName=="Deferred");
 // A pending restart after a durable save is deferred until the question ends.
 WiFi.statusValue=WL_CONNECTED;updateWifi(++now);credentials("AfterRound","test5678");
 auto during=request(3);ControllerCore::checksum(during.packet);pendingAck=pendingReject=false;
 processWifiRequest(during,++now);assert(wifiSettingsWorkBusy());runWifiSettingsWork();
 core.lamp.mode=false;core.live.phase=2;serviceWifiSettings();assert(pendingAck&&restart);
 pendingAck=pendingReject=false;int beforeJoin=WiFi.joins,beforeDisconnect=WiFi.disconnects;
 updateWifi(++now);assert(restart&&WiFi.joins==beforeJoin&&WiFi.disconnects==beforeDisconnect);
 assert(run(request(0)));assert(tx->last[3]==2&&tx->last[6]==0);
 core.live.phase=4;updateWifi(++now);assert(!restart&&WiFi.joins==beforeJoin+1&&WiFi.savedName=="AfterRound");
 // The router is absent and a question opens in the middle of the search: the
 // lamp gives up at once, returns to the buttons' channel and tries again later.
 WiFi.statusValue=0;updateWifi(++now);channelNow=6;for(int i=0;i<30&&!joining;++i){now+=600;updateWifi(now);}assert(joining);
 channelNow=11;beforeJoin=WiFi.joins;core.live.phase=2;updateWifi(++now);
 assert(!joining&&channelNow==6);now+=30000;updateWifi(now);assert(WiFi.joins==beforeJoin&&!joining);
 core.live.phase=4;updateWifi(++now);assert(joining&&WiFi.joins==beforeJoin+1&&WiFi.savedName=="AfterRound");
 // A complete phone OTA can run between loop ticks: restore must not be lost.
 WiFi.statusValue=WL_CONNECTED;updateWifi(++now);
 auto ota=radioCoordinator().acquire(RadioCoordinator::PhoneOta);assert(ota);
 assert(!localWifiCanStart()&&!routerTrafficAllowed());
 beforeJoin=WiFi.joins;beforeDisconnect=WiFi.disconnects;
 updateWifi(++now);assert(WiFi.joins==beforeJoin&&WiFi.disconnects==beforeDisconnect);
 assert(!run(request(5)));assert(!radioCoordinator().acquire(RadioCoordinator::ButtonOta));
 radioCoordinator().rememberChannel(11);channelNow=3;
 assert(radioCoordinator().finish(ota,true));assert(!routerTrafficAllowed());
 channelFail=true;updateWifi(++now);assert(radioCoordinator().mode()==RadioCoordinator::Restore&&WiFi.joins==beforeJoin);
 channelFail=false;core.live.phase=2;core.lamp.mode=false;updateWifi(++now);
 assert(channelNow==11&&radioCoordinator().mode()==RadioCoordinator::Normal&&WiFi.joins==beforeJoin&&!routerTrafficAllowed());
 core.live.phase=4;updateWifi(++now);assert(WiFi.joins==beforeJoin+1);
 WiFi.statusValue=WL_CONNECTED;updateWifi(++now);assert(routerTrafficAllowed());
 auto ap=radioCoordinator().acquire(RadioCoordinator::ButtonOta);assert(ap);beforeJoin=WiFi.joins;
 updateWifi(++now);assert(!routerTrafficAllowed()&&WiFi.joins==beforeJoin);
 assert(!radioCoordinator().finish(ota));assert(radioCoordinator().finish(ap));updateWifi(++now);
 assert(routerTrafficAllowed()&&WiFi.joins==beforeJoin);
 // Router loss during play must not start another association.
 WiFi.statusValue=WL_CONNECTED;updateWifi(++now);WiFi.statusValue=0;core.live.phase=2;updateWifi(++now);
 beforeJoin=WiFi.joins;now+=25000;updateWifi(now);assert(WiFi.joins==beforeJoin);
 core.live.phase=4;updateWifi(++now);assert(WiFi.joins==beforeJoin+1);
 // A queued scan that has not started is canceled rather than launching in a round.
 WiFi.scanResult=-1;assert(run(request(5)));int beforeScan=WiFi.scanCalls;core.live.phase=2;now+=500;updateWifi(now);
 assert(!scanning&&scanError==4&&WiFi.scanCalls==beforeScan);
 core.live.phase=4;updateWifi(++now);assert(run(request(5)));now+=400;updateWifi(now);
 assert(WiFi.scanCalls==beforeScan+1&&scanning);
 int beforeStop=scanStops;core.live.phase=2;updateWifi(++now);assert(!scanning&&scanError==4&&scanStops==beforeStop+1);
 core.live.phase=0;updateWifi(++now);
 WiFi.statusValue=WL_CONNECTED;WiFi.ip=0xd100a8c0;updateWifi(++now);
 assert(routerTrafficAllowed());assert(run(request(0)));assert(tx->last[9]==209);
 assert(run(request(5)));assert(run(request(0)));
 assert(tx->last[3]==5&&tx->last[9]==209&&routerTrafficAllowed());
 WiFi.scanResult=2;now+=390;updateWifi(now);
 assert(!scanning&&routerTrafficAllowed());
 scheduleOkay=false;assert(!run(request(4)));assert(wifiConfigured());scheduleOkay=true;
 workerAvailable=false;assert(!run(request(4)));assert(wifiConfigured());workerAvailable=true;
 assert(run(request(4)));assert(!wifiConfigured());
 // Disabled router stays disconnected even in lamp mode or repeated mode changes.
 for(int i=0;i<100;i++){core.lamp.mode=i%2;updateWifi(++now);assert(WiFi.modeValue==WIFI_STA&&!wifiConfigured());}
 WiFi.scanResult=-1;assert(run(request(5)));now+=400;updateWifi(now);now+=21000;updateWifi(now);assert(!scanning&&scanError==3&&WiFi.modeValue==WIFI_STA);
 // Queue refusal retains the response and retries in the same session.
 notifyOkay=false;auto pressure=request(0);assert(run(pressure));assert(replyPending);
 notifyOkay=true;updateWifi(++now);assert(!replyPending&&tx->last[0]==0x67);
 // A disconnected session must never replay the pending response to a new owner.
 notifyOkay=false;assert(run(request(0)));assert(replyPending);auto old=tx->last;
 blePeer.disconnect(2);blePeer.connect(3);notifyOkay=true;updateWifi(++now);assert(tx->last==old&&!replyPending);
 // Join deadlines apply to an actual attempt, including at DHCP. Router
 // state is read through the production BLE status command, not test internals.
 credentials("TimeoutNet","test5678");assert(run(request(3)));
 WiFi.statusValue=WL_IDLE_STATUS;WiFi.associatedWithoutIp=true;WiFi.ip=0;
 assert(run(request(0))&&tx->last[3]==2&&(tx->last[18]>>4)==WifiReason::Addressing);
 now+=11998;updateWifi(now);
 assert(run(request(0))&&tx->last[3]==4&&tx->last[18]==WifiReason::NoAddress);
 int afterDhcpTimeout=WiFi.joins;
 now+=999;updateWifi(now);assert(WiFi.joins==afterDhcpTimeout);
 updateWifi(++now);assert(WiFi.joins==afterDhcpTimeout+1);
 disconnectReason.store(204); // esp-idf HANDSHAKE_TIMEOUT provides no password diagnosis
 now+=11999;
 assert(run(request(0))&&tx->last[3]==4&&tx->last[18]==6);
 disconnectReason.store(201); // old driver's NO_AP_FOUND must not taint the next configuration
 credentials("FreshNet","test5678");assert(run(request(3)));
 now+=11999;
 assert(run(request(0))&&tx->last[3]==4&&tx->last[18]==WifiReason::Other);
 // Associate, acquire DHCP, then lose the lease and the radio link.
 // The DHCP grace interval must end when the driver drops the association.
 WiFi.statusValue=WL_CONNECTED;WiFi.ip=0x1401a8c0;updateWifi(++now);
 WiFi.statusValue=WL_IDLE_STATUS;WiFi.associatedWithoutIp=true;WiFi.ip=0;
 assert(run(request(0))&&tx->last[3]==2&&(tx->last[18]>>4)==WifiReason::Addressing);
 int beforeDrop=WiFi.joins;
 WiFi.associatedWithoutIp=false;
 disconnectReason.store(200);
 assert(run(request(0))&&tx->last[3]==4&&(tx->last[18]&15)==WifiReason::SignalLost);
 now+=999;updateWifi(now);assert(WiFi.joins==beforeDrop);
 updateWifi(++now);assert(WiFi.joins==beforeDrop+1&&!routerTrafficAllowed());
 // Own hotspot. Default after an update is off (above: STA only, no hotspot ever started).
 assert(WiFi.apStarts==0);
 core.live.phase=0;core.lamp.mode=false;WiFi.statusValue=0;WiFi.ip=0;
 auto setAp=[&](int mode){auto r=request(12);r.packet[3]=mode;return run(r);};
 core.live.phase=2;assert(!setAp(LampAccessPoint::Auto));core.live.phase=0; // never during a question
 assert(!setAp(3));
 // Auto with a configured router that never appears: wait the grace period, then start once.
 assert(setAp(LampAccessPoint::Auto)&&Preferences::apMode==LampAccessPoint::Auto);
 updateWifi(++now);assert(WiFi.apStarts==0);
 now+=LampAccessPoint::RouterGraceMs;channelNow=9;updateWifi(now);
 assert(WiFi.apStarts==1&&WiFi.modeValue==WIFI_AP_STA&&WiFi.apName=="BrainRing-ABCD"&&WiFi.apPass.size()==10&&WiFi.apChannel==9);
 int joinsWithAp=WiFi.joins;for(int i=0;i<50;i++){now+=20000;updateWifi(now);}
 assert(WiFi.joins==joinsWithAp&&WiFi.apStarts==1&&WiFi.modeValue==WIFI_AP_STA); // no channel-hopping joins
 // The phone reads the name and password over BLE.
 auto readAp=[&](int part){auto r=request(11);r.packet[3]=part;assert(run(r));};
 readAp(0);assert(tx->last[2]==4&&(tx->last[4]&1)&&((tx->last[4]>>1)&3)==LampAccessPoint::Auto&&tx->last[5]==14&&!memcmp(tx->last.data()+6,"BrainRing-AB",12));
 readAp(1);assert(!memcmp(tx->last.data()+6,"CD",2));
 readAp(2);assert(tx->last[5]==10&&!memcmp(tx->last.data()+6,WiFi.apPass.data(),10));
 // The password stays the same; new router settings give the router a fresh chance.
 String firstPass=WiFi.apPass;
 credentials("VenueNet","test5678");assert(run(request(3)));updateWifi(++now);
 assert(WiFi.modeValue==WIFI_STA&&WiFi.savedName=="VenueNet");
 WiFi.statusValue=WL_CONNECTED;WiFi.ip=0x1401a8c0;updateWifi(++now);now+=60000;updateWifi(now);assert(WiFi.apStarts==1); // router first: no hotspot
 // Router dropping mid-game does not switch the hall to a hotspot.
 WiFi.statusValue=0;now+=60000;updateWifi(now);assert(WiFi.apStarts==1);
 // Mode "on": hotspot next to the router; another owner closing it is repaired between questions.
 assert(setAp(LampAccessPoint::On));WiFi.statusValue=WL_CONNECTED;updateWifi(++now);assert(WiFi.apStarts==2&&WiFi.apPass==firstPass);
 WiFi.modeValue=WIFI_STA;core.live.phase=2;updateWifi(++now);assert(WiFi.apStarts==2);core.live.phase=0;updateWifi(++now);assert(WiFi.apStarts==3);
 // Off closes it.
 assert(setAp(LampAccessPoint::Off)&&WiFi.modeValue==WIFI_STA);now+=60000;updateWifi(now);assert(WiFi.apStarts==3);
 // No router at all + auto: immediately.
 assert(run(request(4)));updateWifi(++now);assert(setAp(LampAccessPoint::Auto));updateWifi(++now);assert(WiFi.apStarts==4&&WiFi.modeValue==WIFI_AP_STA);
 // DHCP arrives on the same tick as the fallback threshold. Don't throw
 // away the live router link based on the previous loop's (empty) IP.
 assert(setAp(LampAccessPoint::Off));
 credentials("VenueEdge","venuepass");assert(run(request(3)));
 assert(setAp(LampAccessPoint::Auto));const int edgeStarts=WiFi.apStarts,edgeDrops=WiFi.disconnects;
 now+=LampAccessPoint::RouterGraceMs;WiFi.statusValue=WL_CONNECTED;WiFi.ip=0x1401a8c0;updateWifi(now);
 assert(WiFi.apStarts==edgeStarts&&WiFi.disconnects==edgeDrops&&routerTrafficAllowed());
 // A lamp can stay powered for weeks. First access after 2^31 ms, and an
 // actual five-second retry across millis rollover, still behave normally.
 assert(setAp(LampAccessPoint::Off));assert(run(request(4)));now=0x90000000u;
 assert(setAp(LampAccessPoint::On)&&WiFi.apStarts==edgeStarts+1);
 assert(setAp(LampAccessPoint::Off));now=UINT32_MAX-3000;WiFi.apFail=true;
 assert(setAp(LampAccessPoint::On));WiFi.apFail=false;const unsigned failedAt=now;
 updateWifi(now=failedAt+4999);assert(WiFi.apStarts==edgeStarts+1);
 updateWifi(now=failedAt+5000);assert(WiFi.apStarts==edgeStarts+2);
 puts("PASS venue router wins at fallback threshold; hotspot after long uptime and wrap-safe retry");
 puts("PASS own hotspot: default off, auto after router grace without channel-hopping joins, BLE name/password read, persistent password, router-first, mode on/off, repair");
 puts("PASS production STA-only runtime: boot STA for ESP-NOW, staged save/readback, duplicate commit, DHCP IP status, reconnect, failed NVS, active-game guards, stale peer, async scan/sort, forget, scan timeout, deferred NVS ACK and radio maintenance during active question");}
'''
with tempfile.TemporaryDirectory() as tmp:
 p=Path(tmp)/'test.cpp';p.write_text(stub+source+main);b=Path(tmp)/'test';subprocess.run(['g++','-std=c++11','-O2','-I',str(root),str(p),'-o',str(b)],check=True);subprocess.run([str(b)],check=True)
