#include "RuntimeContext.h"
#include "OperatorWeb.h"
#include "WifiConfig.h"
#include "WifiReason.h"
#include "SettingsWork.h"
#include "RadioCoordinator.h"
#include "LampAccessPoint.h"
#include <esp_wifi.h>
#ifdef ARDUINO
#include "../adapters/ArenaHttps.h"
#endif
namespace BrainRingRuntime {
// The loop owns wifi; BLE/radio readers may only observe its published snapshot.
static WifiConfig wifi;
static std::atomic<bool> routerConfigured{false};
static WifiUpload upload;
// The loop owns current router config; worker sees only this immutable copy.
static WifiConfig stagedWifi;
static SettingsWork wifiWork;
static bool abortUploadAfterSave=false;
// Own hotspot (LampAccessPoint.h). The loop owns these; BLE reads copies.
static LampAccessPoint::Policy apPolicy;
static bool apUp=false,apRetryPending=false;static uint32_t apFailedAt=0;
static char apSsid[LampAccessPoint::SsidCapacity]={},apPassword[LampAccessPoint::PasswordLength+1]={};
static bool apMode(){return (WiFi.getMode()&WIFI_MODE_AP)!=0;}
static void loadApMode(){Preferences nvs;if(nvs.begin("brap",true)){const uint8_t m=nvs.getUChar("mode",LampAccessPoint::Off);apPolicy.mode=m<=LampAccessPoint::On?m:LampAccessPoint::Off;nvs.end();}}
static bool saveApMode(uint8_t m){Preferences nvs;if(!nvs.begin("brap",false))return false;const bool ok=nvs.putUChar("mode",m)==1&&nvs.getUChar("mode",255)==m;nvs.end();return ok;}
static void loadApCredentials(){
 Preferences nvs;
 if(nvs.begin("brap",false)){
  String saved=nvs.getString("pw","");
  if(LampAccessPoint::validPassword(saved.c_str()))memcpy(apPassword,saved.c_str(),LampAccessPoint::PasswordLength+1);
  else{LampAccessPoint::makePassword(esp_random(),esp_random(),apPassword);nvs.putString("pw",apPassword);}
  nvs.end();
 }else LampAccessPoint::makePassword(esp_random(),esp_random(),apPassword);
 uint8_t mac[6]={};esp_read_mac(mac,ESP_MAC_WIFI_SOFTAP);LampAccessPoint::ssid(mac,apSsid);
}
bool wifiSettingsWorkBusy(){return wifiWork.busy();}

struct Seen { char name[33]={}; int8_t rssi=-127;uint8_t secure=0; };
static Seen networks[8];static uint8_t count=0,generation=0,lastError=0,scanError=0;
static bool scanning=false,joining=false,restart=false,awaitingDhcp=false;
static std::atomic<uint32_t> currentRouterIp{0};
// Driver disconnect reason (filled by the Wi-Fi event handler on the lamp).
static std::atomic<unsigned> disconnectReason{0};
// Last router failure, kept until the next successful connection or new settings.
static WifiReason::Failure lastFailure=WifiReason::None;
static uint32_t attempted=0,scanAt=0,scanLaunchAt=0,nextJoin=0;
static uint8_t failures=0;
static bool scanLaunching=false,scanPrepared=false;static uint8_t scanRetries=0;
static uint8_t replyKind=0,replyIndex=0,replyPart=0;static bool replyPending=false;
static uint32_t replyEpoch=0;
static bool saveWifi(const WifiConfig &next){uint8_t b[104],check[104];next.encode(b);Preferences nvs;if(!nvs.begin("brwifi367",false))return false;bool ok=nvs.putBytes("config",b,sizeof(b))==sizeof(b)&&nvs.getBytes("config",check,sizeof(check))==sizeof(check)&&memcmp(b,check,sizeof(b))==0;nvs.end();return ok;}
void runWifiSettingsWork(){
 const bool ok=saveWifi(stagedWifi);
 wifiWork.complete(ok);
}
static bool stageWifi(const WifiConfig& next,const AudioRequest& r,uint16_t sequence,bool abortUpload){
 if(sharedWorkBusy()||!settingsWorkerAvailable()||!next.valid())return false;
 stagedWifi=next;abortUploadAfterSave=abortUpload;
 if(!wifiWork.begin({true,sequence,r.epoch})){stagedWifi=WifiConfig();return false;}
 if(!scheduleWifiSettingsWork())wifiWork.complete(false);
 return true;
}
static bool configured(){return wifi.enabled&&wifi.ssidLen>0;}
static void publishRouterConfig(){routerConfigured.store(configured());}
bool wifiConfigured(){return routerConfigured.load();}
IPAddress routerIpAddress(){return IPAddress(currentRouterIp.load());}
bool routerTrafficAllowed(){return radioCoordinator().normalTraffic()&&!managedLocalWifi()&&!managedButtonWifi()&&currentRouterIp.load()!=0;}
static bool routerAssociated(){
 // WL_CONNECTED means the Arduino STA already received an IPv4 address.
 return (WiFi.getStatusBits() & STA_CONNECTED_BIT) != 0;
}
static uint32_t routerAddress(){
 if(restart||!configured()||WiFi.status()!=WL_CONNECTED)return 0;
 const IPAddress ip=WiFi.localIP();
 return uint32_t(ip[0])|(uint32_t(ip[1])<<8)|(uint32_t(ip[2])<<16)|(uint32_t(ip[3])<<24);
}
static void backoff(uint32_t now){
 const uint8_t shift=failures<4?failures++:4;
 nextJoin=now+(1000u<<shift);
}
// Commit successful durable configuration even if the original phone left.
// Never deliver its ACK/rejection to a later BLE session.
void serviceWifiSettings(){
 auto phase=wifiWork.phase.load();
 if(phase==SettingsWork::Idle||phase==SettingsWork::Writing)return;
 const bool ok=phase==SettingsWork::Succeeded;
 const auto key=wifiWork.ack;
 if(ok){wifi=stagedWifi;lastFailure=WifiReason::None;publishRouterConfig();if(abortUploadAfterSave)upload.abort();currentRouterIp=0;restart=true;}
 xSemaphoreTake(lock,portMAX_DELAY);
 if(blePeer.current(key.epoch)&&connected){
  if(ok){core.lastSequence=key.sequence;core.sequenceValid=true;pendingSequence=key.sequence;pendingAckEpoch=key.epoch;pendingAck=true;}
  else {rejectedSequence=key.sequence;pendingRejectEpoch=key.epoch;pendingReject=pendingRejectStorage=true;}
 }
 xSemaphoreGive(lock);
 stagedWifi=WifiConfig();abortUploadAfterSave=false;wifiWork.retire();
}
// Keep MIN_MODEM for this BLE+Wi-Fi build; WIFI_PS_NONE can abort IDF 4.4.
void initializeWifi(){
 Preferences nvs;uint8_t b[104];
 if(nvs.begin("brwifi367",true)){
  if(nvs.getBytes("config",b,sizeof(b))==sizeof(b))WifiConfig::decode(b,sizeof(b),wifi);
  nvs.end();
 }
#ifdef ARDUINO
 WiFi.onEvent([](WiFiEvent_t event,WiFiEventInfo_t info){
  if(event==ARDUINO_EVENT_WIFI_STA_DISCONNECTED&&info.wifi_sta_disconnected.reason!=WIFI_REASON_ASSOC_LEAVE)
   disconnectReason.store(info.wifi_sta_disconnected.reason);
 },ARDUINO_EVENT_WIFI_STA_DISCONNECTED);
#endif
 WiFi.persistent(false);WiFi.setAutoReconnect(false);WiFi.mode(WIFI_STA);WiFi.setSleep(true);
 loadApMode();publishRouterConfig();restart=true;
}
static void station(){WiFi.mode(apUp?WIFI_AP_STA:WIFI_STA);WiFi.setSleep(true);WiFi.setAutoReconnect(false);}
static uint8_t homeChannel=0;
static void join(uint32_t now,bool resetAssociation=false){
 uint8_t current=0;wifi_second_chan_t second;
 homeChannel=esp_wifi_get_channel(&current,&second)==ESP_OK?current:0;
 station();
 if(resetAssociation)WiFi.disconnect(false,false);
 disconnectReason.store(0);
 WiFi.begin(wifi.ssid,wifi.passLen?wifi.password:nullptr);
 attempted=now;joining=true;awaitingDhcp=false;lastError=0;
}
static uint8_t state(){if(scanning)return 5;if(!configured())return 0;if(restart)return 2;if(currentRouterIp.load())return 3;if(joining)return 2;return lastError?4:1;}
bool localWifiCanStart(){return radioCoordinator().mode()==RadioCoordinator::Normal&&!wifiSettingsWorkBusy()&&!scanning&&!joining&&!restart&&!upload.active;}
void processWifiRequest(const AudioRequest &r,uint32_t now){

 const uint8_t*p=r.packet;uint8_t sum=0;for(int i=0;i<20;i++)sum^=p[i];uint16_t seq=p[17]|uint16_t(p[18])<<8;
 xSemaphoreTake(lock,portMAX_DELAY);bool current=blePeer.current(r.epoch),duplicate=core.sequenceValid&&seq==core.lastSequence,ordered=!core.sequenceValid||int16_t(seq-core.lastSequence)>=0;bool idle=core.lamp.mode||core.live.phase==0||core.live.phase==4||core.live.phase==7;xSemaphoreGive(lock);
 if(!current||wifiSettingsWorkBusy())return;bool ok=p[0]==0x66&&p[1]==4&&!sum&&ordered;uint8_t kind=0,index=0,part=0;
 if(managedLocalWifi()||managedButtonWifi()||!radioCoordinator().normalTraffic())ok=false;
 if(ok&&(!duplicate||p[2]==0||p[2]==6||p[2]==7||p[2]==9||p[2]==11))switch(p[2]){
 case 0:break;
 case 1:ok=idle&&p[3]<=1&&upload.begin(p[3],p[4],p[5],r.epoch,now);break;
 case 2:ok=idle&&upload.chunk(p[3],p+5,p[4],r.epoch,now);break;
 case 3:{WifiConfig next;ok=idle&&upload.finish(next,r.epoch,now)&&stageWifi(next,r,seq,true);if(ok)return;break;}
 case 4:{WifiConfig empty;ok=idle&&stageWifi(empty,r,seq,true);if(ok)return;break;}
 case 5:
  ok=idle&&!scanning&&!restart&&!upload.active;
  if(ok){count=0;scanError=0;generation++;scanAt=now;scanLaunchAt=now+350;scanRetries=0;scanning=true;scanLaunching=true;scanPrepared=false;joining=false;}
  break;
 case 6:kind=1;index=p[3];part=p[4];ok=index<count&&part<3;break;
 case 7:kind=2;part=p[3];ok=part<3;break;
 case 8:{WifiConfig next=wifi;next.enabled=p[3]!=0;ok=idle&&!scanning&&p[3]<=1&&stageWifi(next,r,seq,false);if(ok)return;break;}
 case 11:kind=4;part=p[3];ok=part<3;break; // own hotspot: 0,1 = name, 2 = password
 case 12:ok=idle&&p[3]<=LampAccessPoint::On&&!scanning&&!upload.active&&saveApMode(p[3]);
  if(ok){apPolicy.mode=p[3];apPolicy.reset();if(apUp&&p[3]==LampAccessPoint::Off){WiFi.softAPdisconnect(true);apUp=false;station();}}break;
#ifdef ARDUINO
 case 9:kind=3;index=p[3];ok=index<4||index>=254;break;
 case 10:{const uint32_t id=uint32_t(p[5])|(uint32_t(p[6])<<8)|(uint32_t(p[7])<<16)|(uint32_t(p[8])<<24);
  ok=operatorAccessDecide(p[3],id);break;}
#endif
 default:ok=false;
 }
 xSemaphoreTake(lock,portMAX_DELAY);
 if(blePeer.current(r.epoch)){
  if(ok){core.lastSequence=seq;core.sequenceValid=true;pendingSequence=seq;pendingAckEpoch=r.epoch;pendingAck=true;
   // Only read operations have responses. Chunk/save ACKs do not flood notifications.
   if(p[2]==0||p[2]==6||p[2]==7||p[2]==9||p[2]==11){replyPending=true;replyKind=kind;replyIndex=index;replyPart=part;replyEpoch=r.epoch;}}
  else{rejectedSequence=seq;pendingRejectEpoch=r.epoch;pendingReject=true;}
 }xSemaphoreGive(lock);
}
void updateWifi(uint32_t now){
 // OTA worker releases only after its sockets and interface are closed.
 // A restore state survives even a whole worker running between loop ticks.
 if(managedButtonWifi()||managedLocalWifi()||radioCoordinator().ota()){currentRouterIp=0;return;}
 const bool restoring=radioCoordinator().mode()==RadioCoordinator::Restore;
 if(restoring)restart=true;
 auto ticket=radioCoordinator().acquire(RadioCoordinator::Router);
 if(!ticket)return;
 struct Release {RadioCoordinator::Ticket ticket;bool restore;explicit Release(RadioCoordinator::Ticket t):ticket(t),restore(false){}~Release(){radioCoordinator().finish(ticket,restore);}} lease{ticket};
 if(restoring){
  // Restore the physical ESP-NOW channel even if a new question has
  // started; defer router association itself until the ordinary idle gate.
  if(esp_wifi_set_channel(radioCoordinator().previousChannel(),WIFI_SECOND_CHAN_NONE)!=ESP_OK){lease.restore=true;return;}
 }
 if(upload.active){xSemaphoreTake(lock,portMAX_DELAY);bool valid=blePeer.current(upload.epoch);xSemaphoreGive(lock);if(!valid||uint32_t(now-upload.at)>15000)upload.abort();}
 xSemaphoreTake(lock,portMAX_DELAY);
 const bool idle=core.lamp.mode||core.live.phase==0||core.live.phase==4||core.live.phase==7;
 // Avoid new Wi-Fi association/channel work while the central is finding
 // services, authenticating and enabling notifications. Keep existing links.
 const bool openingBle=connected&&!statusSubscribed;
 xSemaphoreGive(lock);
 // Do not start an infrastructure association or a channel scan while an
 // active question is being answered. Preserve an already established link.
 if(!idle&&scanning){
  if(!scanLaunching)esp_wifi_scan_stop();
  WiFi.scanDelete();scanning=false;scanLaunching=false;scanError=4;
  nextJoin=now;
 }
 // Searching for an absent router hops between channels, away from the buttons.
 // Give it up for the question and try again when the game is idle.
 if(!idle&&joining&&!routerAssociated()){
  WiFi.disconnect(false,false);joining=awaitingDhcp=false;nextJoin=now;
  if(homeChannel&&!apUp)esp_wifi_set_channel(homeChannel,WIFI_SECOND_CHAN_NONE);
 }
 if(idle&&!openingBle&&restart){
  restart=false;if(scanning)esp_wifi_scan_stop();scanning=false;scanLaunching=false;
  joining=false;failures=0;nextJoin=now;WiFi.disconnect(false,false);
  // New router settings (or recovery after OTA): give the router a fresh chance.
  if(apUp){WiFi.softAPdisconnect(true);apUp=false;}apPolicy.reset();
  if(configured())join(now);else{WiFi.mode(WIFI_STA);lastError=0;}
  publishRouterConfig();
 }
 // Another owner (local OTA offer) may have closed the hotspot.
 if(apUp&&!apMode())apUp=false;
 // DHCP may have succeeded since the last loop, including on the exact
 // fallback deadline. Never disconnect a live venue LAN based on its old IP.
 const bool hasRouter=routerAddress()!=0;
 if(apRetryPending&&uint32_t(now-apFailedAt)>=5000)apRetryPending=false;
 if(apPolicy.wanted(configured(),hasRouter,now)&&!apUp&&idle&&!openingBle&&!scanning&&!apRetryPending){
  if(!apSsid[0])loadApCredentials();
  // Stay on the current channel: the ESP-NOW buttons listen there.
  uint8_t channel=0;wifi_second_chan_t second;if(esp_wifi_get_channel(&channel,&second)!=ESP_OK||!channel)channel=LampAccessPoint::Channel;
  if(!hasRouter&&configured()){WiFi.disconnect(false,false);joining=false;awaitingDhcp=false;}
  WiFi.mode(WIFI_AP_STA);
  if(WiFi.softAP(apSsid,apPassword,channel,0,LampAccessPoint::MaxClients)){apUp=true;apPolicy.started=true;
#ifdef ARDUINO
   quizLog("WIFI AP %s ch=%u ip=%s",apSsid,channel,WiFi.softAPIP().toString().c_str());
#endif
  }else{station();apFailedAt=now;apRetryPending=true;}
 }
 if(idle&&!openingBle&&scanning&&!scanPrepared){
  station();if(WiFi.status()!=WL_CONNECTED)WiFi.disconnect(false,false);WiFi.scanDelete();scanPrepared=true;
 }
 if(idle&&!openingBle&&scanning&&scanLaunching&&int32_t(now-scanLaunchAt)>=0){
   int result=WiFi.scanNetworks(true,false,scanRetries!=0,350);
   if(result==WIFI_SCAN_RUNNING||result>=0)scanLaunching=false;
   else if(uint32_t(now-scanAt)<3000){WiFi.scanDelete();scanLaunchAt=now+400;}
   else {scanLaunching=false;scanning=false;scanError=3;nextJoin=now;}
 }
 if(idle&&scanning&&!scanLaunching){int n=WiFi.scanComplete();if(n>=0){
   // Keep eight strongest distinct visible SSIDs. Hidden networks can be entered manually.
   count=0;for(int i=0;i<n;i++){String name=WiFi.SSID(i);if(!name.length()||name.length()>32)continue;int place=-1;for(int j=0;j<count;j++)if(name==networks[j].name)place=j;if(place>=0){if(WiFi.RSSI(i)>networks[place].rssi){networks[place].rssi=WiFi.RSSI(i);networks[place].secure=WiFi.encryptionType(i)!=WIFI_AUTH_OPEN;while(place>0&&networks[place].rssi>networks[place-1].rssi){Seen swap=networks[place-1];networks[place-1]=networks[place];networks[place]=swap;--place;}}continue;}
    Seen item;memcpy(item.name,name.c_str(),name.length()+1);item.rssi=WiFi.RSSI(i);item.secure=WiFi.encryptionType(i)!=WIFI_AUTH_OPEN;
    int pos=count;for(int j=0;j<count;j++)if(item.rssi>networks[j].rssi){pos=j;break;}if(pos<8){for(int j=(count<8?count:7);j>pos;j--)networks[j]=networks[j-1];networks[pos]=item;if(count<8)count++;}}
   WiFi.scanDelete();scanning=false;scanError=0;nextJoin=now;
  }else if(n==WIFI_SCAN_FAILED||uint32_t(now-scanAt)>20000){
   esp_wifi_scan_stop();WiFi.scanDelete();
   if(!scanRetries&&uint32_t(now-scanAt)<12000){scanRetries++;scanLaunching=true;scanLaunchAt=now+600;}
   else{scanning=false;scanError=3;nextJoin=now;}
  }}
 const uint32_t address=routerAddress(),prior=currentRouterIp.exchange(address);
 const bool online=address!=0;
 if(online){
  joining=false;awaitingDhcp=false;lastError=0;failures=0;lastFailure=WifiReason::None;
#ifdef ARDUINO
  if(prior!=address)quizLog("WIFI STA ready %s rssi=%d",WiFi.localIP().toString().c_str(),WiFi.RSSI());
  disconnectReason.exchange(0);
#endif
 }else if(!scanning&&!restart&&configured()){
  const bool associated=routerAssociated();
  if(prior){
   const unsigned reason=disconnectReason.exchange(0);
   if(associated){
    // The link is still up. Give DHCP time to renew without a new association.
    joining=true;awaitingDhcp=true;attempted=now;
   }else{
    joining=false;lastError=1;backoff(now);
    lastFailure=WifiReason::classify(uint16_t(reason));
    if(lastFailure==WifiReason::None)lastFailure=WifiReason::SignalLost;
   }
#ifdef ARDUINO
   quizLog("WIFI STA lost IPv4 reason=%u",reason);
#endif
  }
  if(joining&&awaitingDhcp&&!associated){
   // There is no existing link on which DHCP can renew. Back off from this
   // disconnect instead of waiting for the DHCP deadline to expire.
   joining=false;awaitingDhcp=false;lastError=1;backoff(now);
   lastFailure=WifiReason::classify(uint16_t(disconnectReason.exchange(0)));
   if(lastFailure==WifiReason::None)lastFailure=WifiReason::SignalLost;
  }
  if(joining&&uint32_t(now-attempted)>=WifiReason::JoinTimeoutMs){
   const int linkStatus=int(WiFi.status());
   joining=false;awaitingDhcp=false;lastError=linkStatus==WL_CONNECT_FAILED?2:1;backoff(now);
   const unsigned reason=disconnectReason.exchange(0);
   lastFailure=WifiReason::joinTimeout(uint16_t(reason),associated);
#ifdef ARDUINO
   quizLog("WIFI STA join timeout status=%d reason=%u",linkStatus,reason);
#endif
  }
  if(joining&&associated)awaitingDhcp=true;
  if(idle&&!openingBle&&!joining&&apPolicy.routerJoinAllowed()&&int32_t(now-nextJoin)>=0)join(now,true);
 }
 bool send=false;xSemaphoreTake(lock,portMAX_DELAY);if(replyPending&&connected&&blePeer.current(replyEpoch)&&!pendingAck&&!pendingReject){send=true;replyPending=false;}if(!connected||!blePeer.current(replyEpoch))replyPending=false;xSemaphoreGive(lock);
 if(send){uint8_t b[20]={0x67,4,replyKind};
  if(replyKind==0){b[3]=state();b[4]=wifi.enabled;b[5]=wifi.ssidLen;IPAddress ip=routerIpAddress();for(int i=0;i<4;i++)b[6+i]=ip[i];b[10]=online?uint8_t(constrain(WiFi.RSSI()+128,0,255)):0;b[11]=count;b[12]=generation;b[13]=scanError?scanError:lastError;b[14]=0xa7;b[15]=1;
   b[18]=WifiReason::encode(!joining?WifiReason::Idle:routerAssociated()?WifiReason::Addressing:WifiReason::Associating,lastFailure); // Local browser public endpoint capability
#ifdef ARDUINO
   b[16]=0xc2;b[17]=ArenaHttps::ready(); // Browser approval support and configured HTTPS listener
#else
   b[16]=0xc1; // Host network harness does not instantiate the web authorizer.
#endif
  }
  else if(replyKind==1){const Seen &n=networks[replyIndex];b[3]=replyIndex;b[4]=replyPart;b[5]=strlen(n.name);b[6]=uint8_t(n.rssi+128);b[7]=n.secure;size_t offset=replyPart*11;if(offset<b[5])memcpy(b+8,n.name+offset,min(size_t(11),size_t(b[5])-offset));}
#ifdef ARDUINO
  else if(replyKind==3){
   if(!operatorAccessRead(replyIndex,b)){
    xSemaphoreTake(lock,portMAX_DELAY);if(blePeer.current(replyEpoch))replyPending=true;xSemaphoreGive(lock);
    return;
   }
  }
#endif
  else if(replyKind==4){
   // b[4] bit0: hotspot up, bits1-2: mode; b[5]: field length; b[6..17]: up to 12 bytes.
   const char *field=replyPart<2?apSsid:apPassword;const size_t length=strlen(field),offset=replyPart==1?12:0;
   b[3]=replyPart;b[4]=uint8_t((apUp?1:0)|(apPolicy.mode<<1));b[5]=uint8_t(length);if(offset<length)memcpy(b+6,field+offset,min(size_t(12),length-offset));
  }
  else{b[3]=replyPart;b[4]=wifi.ssidLen;size_t offset=replyPart*14;if(offset<wifi.ssidLen)memcpy(b+5,wifi.ssid+offset,min(size_t(14),size_t(wifi.ssidLen)-offset));}
  ControllerCore::checksum(b);
  if(!notifyFrame(b,20,replyEpoch)){xSemaphoreTake(lock,portMAX_DELAY);if(blePeer.current(replyEpoch))replyPending=true;xSemaphoreGive(lock);}
 }
#ifdef ARDUINO
 operatorAccessUpdate(now);
#endif
}
}
