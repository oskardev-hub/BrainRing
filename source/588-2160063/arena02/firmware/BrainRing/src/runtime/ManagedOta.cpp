#include "../../../WirelessCommon/DiagnosticEvent.h"
#include "RuntimeContext.h"
#if defined(ARDUINO)
#include <esp_wifi.h>
#include <errno.h>
#endif
#include "../../../WirelessCommon/StagedOta.h"
#include "ManagedCheckpoint.h"
#include "OperatorWeb.h"
#include "ScenarioRuntime.h"
#include "OriginalRuntime.h"
#include "ManagedDeployment.h"
#if defined(ARDUINO) && !defined(BR_NATIVE_LOCAL_FIXTURE)
#include "SettingsNvs.h"
#endif
#include "SettingsWork.h"
#include "PhoneGame.h"
#include "FactoryReset.h"
#include "RadioCoordinator.h"
#include "LocalOtaWire.h"

// A deployment must supply a real HTTPS origin and CA. No insecure fallback,
// secret URL, speculative public endpoint or test release is built in.
#ifndef BRAINRING_UPDATE_ORIGIN
#define BRAINRING_UPDATE_ORIGIN ""
#endif
#ifndef BRAINRING_UPDATE_CA
#define BRAINRING_UPDATE_CA ""
#endif
#include "../../../WirelessCommon/ReleaseVersion.h"
namespace BrainRingRuntime {
namespace {
using namespace BrainOta;
enum ManagedState:uint8_t {MU_DISABLED,MU_CHECKING,MU_DOWNLOADING,MU_READY,MU_AVAILABLE,MU_ERROR,MU_UPDATING,MU_RESTARTING,MU_PAUSED,MU_CURRENT,MU_CHECKPOINTED,MU_NO_RELEASE,MU_LOCAL_JOIN,MU_LOCAL_WAIT};
StagedOta cache;
ApprovedRelease release;
std::atomic<uint8_t> state{MU_DISABLED},wanted{0};
std::atomic<bool> worker{false},cancelDownload{false},verifiedCache{false},manifestNewer{false};
std::atomic<uint32_t> progress{0},expectedSession{0};
bool initialized=false,desktopCaller=false;std::atomic<bool> stageStorageHealthy{false};uint32_t requestedAt=0;
std::atomic<bool> activationPending{false};
bool interruptedInstall=false; // the lamp restarted before the final install command
std::atomic<uint32_t> rebootAt{0};uint32_t nextCheck=0,nextDiscovery=0,nextActivationCheck=0;bool wasOnline=false,emptyCatalogue=false;
std::atomic<uint8_t> lastError{0};
std::atomic<bool> uploading{false};bool uploadStarted=false,localRequested=false;
std::atomic<bool> localActive{false};
RadioCoordinator::Ticket phoneRadioTicket=0,buttonRadioTicket=0;
uint8_t localConfig[131]={};unsigned localConfigSize=0;
std::atomic<uint32_t> localAddress{0};uint8_t uploadRole=0;uint16_t uploadMeta=0;uint32_t uploadOwner=0,uploadAt=0;ApprovedRelease uploadApproval={};
Preferences nodes;
struct Node{uint8_t mac[6];uint8_t pending,attempts;};
Node pendingNodes[BrainRadio::BUTTON_CAPACITY]={};
uint32_t retryAt[BrainRadio::BUTTON_CAPACITY]={};
// Transport preference is tied to the physical MAC and current release.
// It is not firmware authorization; every new signed session reauthenticates.
struct TransportHint{uint8_t mac[6]={};bool radio=false;};
TransportHint transportHints[BrainRadio::BUTTON_CAPACITY]={};
bool preferRadio(const uint8_t*m){
 for(const auto& h:transportHints)if(h.radio&&!memcmp(h.mac,m,6))return true;
 return false;
}
void rememberRadio(const uint8_t*m){
 for(auto&h:transportHints)if(h.radio&&!memcmp(h.mac,m,6))return;
 for(auto&h:transportHints)if(!h.radio){memcpy(h.mac,m,6);h.radio=true;return;}
}
void forgetTransport(const uint8_t*m){
 for(auto&h:transportHints)if(h.radio&&!memcmp(h.mac,m,6))h=TransportHint();
}
struct NodeRecord{uint32_t magic;Node entries[BrainRadio::BUTTON_CAPACITY];uint32_t crc;};
bool nodeStorageHealthy=false;
uint32_t rosterRelease=0;
// Runtime consent is scoped to a specific signed release and physical MAC.
uint8_t manualMacs[BrainRadio::BUTTON_CAPACITY][6]={};
uint32_t manualRelease=0;
void clearManual(){memset(manualMacs,0,sizeof(manualMacs));manualRelease=0;}
bool manuallySelected(const uint8_t*m){if(!manualRelease)return false;for(auto& id:manualMacs)if(nonzero(id,6)&&!memcmp(id,m,6))return true;return false;}
void removeManual(const uint8_t*m){for(auto& id:manualMacs)if(!memcmp(id,m,6))memset(id,0,6);}

QueueHandle_t replies=nullptr;
struct Reply{uint8_t mac[6];Packet packet;};
constexpr unsigned kReplyDepth=8;
#if defined(ARDUINO) && defined(configSUPPORT_STATIC_ALLOCATION) && configSUPPORT_STATIC_ALLOCATION == 1
StaticQueue_t replyQueueControl;
uint8_t replyQueueBytes[kReplyDepth*sizeof(Reply)];
#endif
uint8_t target[6]={};Packet outgoing;
std::atomic<uint8_t> fastPhase{0}; // 1 AP starting, 2 listening, 3 verified, 4 failed, 5 authenticated TCP
std::atomic<bool> fastRunning{false},fastCancel{false};
#if defined(ARDUINO)
constexpr unsigned otaStackBytes=12288;
static StackType_t otaStack[otaStackBytes/sizeof(StackType_t)];
static StaticTask_t otaTaskStorage;
static TaskHandle_t otaTask=nullptr;
enum OtaJob:uint32_t {OTA_PHONE=1,OTA_BUTTON=2,OTA_SETTINGS=3,OTA_WIFI_SETTINGS=4,OTA_AUDIO_READ=5,OTA_ORIGINAL=6,OTA_GAME=7};
void fastDiagnostic(const char* reason){
  Serial.printf("BR BUTTON OTA %s heap=%u largest=%u stack_free=%u\n",reason,
    unsigned(heap_caps_get_free_size(MALLOC_CAP_INTERNAL|MALLOC_CAP_8BIT)),
    unsigned(heap_caps_get_largest_free_block(MALLOC_CAP_INTERNAL|MALLOC_CAP_8BIT)),
    unsigned(uxTaskGetStackHighWaterMark(nullptr)));
}
#else
void fastDiagnostic(const char*){}
#endif
FastOffer fastOffer={};bool fastAttempted=false;bool signedNegotiated=false;
AuthRecovery authRecovery;
bool finalizeTcp=false,stageChecked=false;uint32_t finalizeAt=0,verifyAt=0;
uint32_t sentAt=0,stepAt=0;uint16_t authOffset=0;std::atomic<bool> waiting{false};bool verifyBoot=false,triedLegacy=false;

bool storeNodesOnce(){
  static NodeRecord next,check;next=NodeRecord();next.magic=0x324e5242;
  memcpy(next.entries,pendingNodes,sizeof(pendingNodes));next.crc=checksum(&next,offsetof(NodeRecord,crc));
  return nodes.putBytes("pending",&next,sizeof(next))==sizeof(next)&&
    nodes.getBytes("pending",&check,sizeof(check))==sizeof(check)&&!memcmp(&check,&next,sizeof(next));
}
// A full NVS refuses the record. Drop spare copies of the game and try again.
bool storeNodes(){return storeNodesOnce()||(scenarioReclaimStorage()&&storeNodesOnce());}
void loadNodes(){
  rosterRelease=nodes.getUInt("roster-rel",0);
  static NodeRecord saved;
  const auto size=nodes.getBytesLength("pending");
  bool valid=size==sizeof(saved)&&nodes.getBytes("pending",&saved,sizeof(saved))==sizeof(saved)&&
    saved.magic==0x324e5242&&saved.crc==checksum(&saved,offsetof(NodeRecord,crc));
  if(valid){
    for(const auto&n:saved.entries)if(n.pending>2||n.attempts>3||(n.pending&&(!nonzero(n.mac,6)||(n.mac[0]&1))))valid=false;
  }
  if(valid){memcpy(pendingNodes,saved.entries,sizeof(pendingNodes));nodeStorageHealthy=true;}
  else if(!size&&nodes.getUInt("schema",0)==0){memset(pendingNodes,0,sizeof(pendingNodes));nodeStorageHealthy=storeNodes();}
  if(nodeStorageHealthy&&nodes.getUInt("schema",0)!=2)
    nodeStorageHealthy=nodes.putUInt("schema",2)==4&&nodes.getUInt("schema",0)==2;
}

bool pending(const uint8_t*m){for(auto&n:pendingNodes)if(n.pending&&!memcmp(n.mac,m,6))return true;return false;}
bool bound(const uint8_t*m){uint8_t roster[BrainRadio::BUTTON_CAPACITY][6];unsigned n=suiteRoster(roster);for(unsigned i=0;i<n;i++)if(!memcmp(roster[i],m,6))return true;return false;}

// A new verified button cache schedules existing bindings once for this release.
// Repeating after a power cut is safe: the receiver first compares its running hash.
bool enqueueBoundForRelease(uint32_t seq){
  if(rosterRelease==seq)return true;
  uint8_t roster[BrainRadio::BUTTON_CAPACITY][6];unsigned count=suiteRoster(roster);
  Node prior[BrainRadio::BUTTON_CAPACITY];memcpy(prior,pendingNodes,sizeof(prior));
  memset(pendingNodes,0,sizeof(pendingNodes));memset(retryAt,0,sizeof(retryAt));for(auto&h:transportHints)h=TransportHint();
  for(unsigned i=0;i<count;i++){memcpy(pendingNodes[i].mac,roster[i],6);pendingNodes[i].pending=1;}
  if(!storeNodes()){memcpy(pendingNodes,prior,sizeof(prior));return false;}
  if(nodes.putUInt("roster-rel",seq)!=4||nodes.getUInt("roster-rel",0)!=seq)return false;
  rosterRelease=seq;return true;
}
bool matchingButtonCache(){
  return verifiedCache&&cache.status().state==1&&cache.status().role==2&&cache.status().approval.manifest.release>=BRAINRING_RELEASE_SEQUENCE&&cache.status().approval.manifest.release>=rosterRelease;
}
// Distinguish transport, protocol, signature, compatibility and flash failures.
// Never weaken TLS/signature verification to recover a failed download.
enum DownloadError:uint8_t {DE_CONNECT=20,DE_HTTP=21,DE_LENGTH=22,DE_READ=23,
  DE_SIGNATURE=24,DE_SEQUENCE=25,DE_STAGE=26,DE_RECORD=39,DE_WRITE=27,DE_VERIFY=28,
  DE_ABI=29,DE_CANCEL=30,DE_TIMEOUT=31,DE_NODE_RELEASE=32};
// Local transfer carries the already signed envelope over BLE; only the
// exact signed image may reach the inactive slot. No internet/TLS downgrade.
#ifndef BR_NATIVE_LOCAL_FIXTURE
bool localIdle(){
  xSemaphoreTake(lock,portMAX_DELAY);
  bool idle=!scenarioActiveLocked()&&!originalActiveLocked()&&(core.lamp.mode||core.live.phase==0||core.live.phase==4||core.live.phase==7);
  xSemaphoreGive(lock);return idle&&!desktopActive();
}
// The signed stage record needs a few hundred bytes of NVS. Scenario session
// replicas (up to 2 x 6.5 KB in "brsession2") are only a backup of the
// LittleFS checkpoint and no game is open during a phone update, so drop them
// when NVS is nearly full instead of failing at the very end of a transfer.
void reclaimSettingsStorage(){
#if defined(ARDUINO) && !defined(BR_NATIVE_LOCAL_FIXTURE)
  const size_t before=settingsStorageAvailable();if(before>=SettingsStorageReserveEntries)return;
  const bool erased=scenarioReclaimStorage();
  quizLog("DBG OTA NVS reclaim available=%u->%u erase=%d",unsigned(before),unsigned(settingsStorageAvailable()),int(erased));
#endif
}
// Why a phone transfer cannot start now. Sent in byte 19 of a busy (11)
// reply to op 38/40 so the phone can name the cause instead of waiting.
// 60 game open, 61 PC operator controls the lamp, 62 lamp Wi-Fi busy
// (scan/join/settings), 63 radio owned by another transfer, 64 install.
uint8_t localRefusalReason(){
  xSemaphoreTake(lock,portMAX_DELAY);
  const bool game=scenarioActiveLocked()||originalActiveLocked()||!(core.lamp.mode||core.live.phase==0||core.live.phase==4||core.live.phase==7);
  xSemaphoreGive(lock);
  if(game)return 60;
  if(desktopActive())return 61;
  if(cache.status().state==2)return 64;
  if(radioCoordinator().mode()!=RadioCoordinator::Normal)return 63;
  if(!localWifiCanStart())return 62;
  return 0;
}
// A single OTA worker owns these counters. Do not log data, credentials or tokens.
#if defined(ARDUINO)
const char* downloadName(uint8_t e){switch(e){case 0:return "OK";case DE_CONNECT:return "CONNECT";case DE_HTTP:return "HTTP";case DE_LENGTH:return "LENGTH";case DE_READ:return "TCP_READ";case DE_SIGNATURE:return "SIGNATURE";case DE_SEQUENCE:return "SEQUENCE";case DE_RECORD:return "NVS_RECORD";case DE_STAGE:return "STAGE";case DE_WRITE:return "FLASH_WRITE";case DE_VERIFY:return "VERIFY";case DE_ABI:return "ABI";case DE_CANCEL:return "CANCEL";case DE_TIMEOUT:return "TIMEOUT";case 35:return "WIFI_JOIN";case 36:return "AUTH_OR_ACCEPT_TIMEOUT";default:return "OTHER";}}
uint32_t localReadCalls=0,localEmptyReads=0,localLastByteAt=0;
const char* localReadReason="none";
void localReadDiagnostic(const char*reason,size_t partial,size_t requested,int lastRead,int savedErrno,int fd){
 localReadReason=reason;
 quizLog("DBG OTA READ_FAIL reason=%s committed=%lu partial=%u/%u read=%d errno=%d fd=%d",reason,(unsigned long)progress.load(),unsigned(partial),unsigned(requested),lastRead,savedErrno,fd);
 quizLog("DBG OTA READ_MEM wifi=%d rssi=%d heap=%u largest=%u min=%u empty=%lu calls=%lu",int(WiFi.status()),int(WiFi.RSSI()),unsigned(heap_caps_get_free_size(MALLOC_CAP_INTERNAL|MALLOC_CAP_8BIT)),unsigned(heap_caps_get_largest_free_block(MALLOC_CAP_INTERNAL|MALLOC_CAP_8BIT)),unsigned(heap_caps_get_minimum_free_size(MALLOC_CAP_INTERNAL|MALLOC_CAP_8BIT)),(unsigned long)localEmptyReads,(unsigned long)localReadCalls);
}
#endif
#if defined(ARDUINO)
uint32_t localHeapFree(){return heap_caps_get_free_size(MALLOC_CAP_INTERNAL|MALLOC_CAP_8BIT);}
uint32_t localHeapLargest(){return heap_caps_get_largest_free_block(MALLOC_CAP_INTERNAL|MALLOC_CAP_8BIT);}
#else
uint32_t localHeapFreeProbe=65536,localHeapLargestProbe=65536;
uint32_t localHeapFree(){return localHeapFreeProbe;}
uint32_t localHeapLargest(){return localHeapLargestProbe;}
#endif
// Credit flow (LocalOtaWire.h): grant KiB to the phone only as flash writes
// complete and as the heap can absorb Wi-Fi RX frames for them.
bool sendLocalCredits(WiFiClient&client,uint32_t&granted,uint32_t written,uint32_t total){
  const uint32_t n=LocalOtaWire::grant(granted,written,total,LocalOtaWire::window(localHeapFree(),localHeapLargest()));
  if(!n)return true;
  uint8_t credits[LocalOtaWire::MaxWindow];memset(credits,LocalOtaWire::Credit,n);
  if(client.write(credits,n)!=n)return false;
  granted+=n;return true;
}
bool readLocal(WiFiClient&client,uint8_t*data,size_t n){
  size_t at=0;uint32_t last=millis();
  while(at<n&&!cancelDownload&&localIdle()){
    const bool online=client.connected();
    if(!online&&!client.available()){
#if defined(ARDUINO)
      const int e=errno;localReadDiagnostic("socket_closed",at,n,0,e,client.fd());
#endif
      return false;
    }
#if defined(ARDUINO)
    const int fdBefore=client.fd();errno=0;
#endif
    int got=client.read(data+at,n-at);
#if defined(ARDUINO)
    const int readErrno=errno;++localReadCalls;if(got<=0)++localEmptyReads;
#endif
    if(got>0){at+=got;last=millis();
#if defined(ARDUINO)
      localLastByteAt=last;
#endif
    }
    else if(uint32_t(millis()-last)>10000){
#if defined(ARDUINO)
      localReadDiagnostic("no_data_10s",at,n,got,readErrno,fdBefore);
#endif
      return false;
    }
    else vTaskDelay(2);
  }
#if defined(ARDUINO)
  if(at!=n)localReadDiagnostic(cancelDownload?"cancel_flag":"game_not_idle",at,n,0,0,client.fd());
#endif
  return at==n;
}
void fetchLocalOnce(){
  const ApprovedRelease candidate=uploadApproval;
  const uint8_t role=uploadRole;
  const unsigned sl=localConfig[0],pl=localConfig[1];
  char ssid[33]={},password[64]={};uint8_t token[16];
  memcpy(ssid,localConfig+2,sl);memcpy(password,localConfig+34,pl);memcpy(token,localConfig+97,16);
  memset(localConfig,0,sizeof(localConfig));localConfigSize=0;
  uint8_t error=0;state=MU_LOCAL_JOIN;progress=0;lastError=0;fastDiagnostic("phone_wifi_join");
#if defined(ARDUINO)
  localReadCalls=localEmptyReads=0;localLastByteAt=millis();localReadReason="none";
  quizLog("DBG OTA START release=%lu role=%u expected=%lu",(unsigned long)candidate.manifest.release,unsigned(role),(unsigned long)(role==1?candidate.manifest.lampSize:candidate.manifest.buttonSize));
#endif
  WiFi.disconnect(false,false);WiFi.begin(ssid,password);memset(password,0,sizeof(password));
  uint32_t began=millis();
  while(WiFi.status()!=WL_CONNECTED&&!cancelDownload&&localIdle()&&uint32_t(millis()-began)<25000)vTaskDelay(100);
  if(cancelDownload||!localIdle())error=DE_CANCEL;
  else if(WiFi.status()!=WL_CONNECTED)error=35;
  WiFiServer server(48743);WiFiClient client;bool authenticated=false,credit=false;
  if(!error){
    IPAddress ip=WiFi.localIP();uint32_t address=0;
    for(unsigned i=0;i<4;i++)address|=uint32_t(ip[i])<<(8*i);
    localAddress=address;server.begin();state=MU_LOCAL_WAIT;began=millis();fastDiagnostic("phone_wifi_listen");
    while(!cancelDownload&&localIdle()&&uint32_t(millis()-began)<30000){
      client=server.available();
      if(client){
        // Legacy clients send the bare token; credit clients prefix it with Hello.
        uint8_t supplied[16],tail[4];const bool got=readLocal(client,supplied,sizeof(supplied));
        if(got&&!memcmp(supplied,token,sizeof(token)))authenticated=true;
        else if(got&&LocalOtaWire::hello(supplied)&&readLocal(client,tail,sizeof(tail))&&LocalOtaWire::helloToken(supplied,tail,token))authenticated=credit=true;
        memset(supplied,0,sizeof(supplied));memset(tail,0,sizeof(tail));
        if(authenticated)break;
        client.stop();
      }
      vTaskDelay(20);
    }
    memset(token,0,sizeof(token));
    if(cancelDownload||!localIdle())error=DE_CANCEL;
    else if(!authenticated)error=36;
  }
  if(!error&&cache.status().state){verifiedCache=false;if(!cache.discard())error=DE_STAGE;}
  bool staged=false;
  if(!error){reclaimSettingsStorage();fastDiagnostic("phone_flash_begin");staged=cache.begin(candidate,role);if(!staged)error=DE_STAGE;}
  if(!error){
    verifiedCache=false;state=MU_DOWNLOADING;progress=0;
    const uint8_t ready[2]={LocalOtaWire::Ready,0};const size_t readyWritten=client.write(ready,sizeof(ready));
    const uint32_t expected=role==1?candidate.manifest.lampSize:candidate.manifest.buttonSize,totalBlocks=LocalOtaWire::blocks(expected);
    uint32_t granted=0;
    if(credit&&!sendLocalCredits(client,granted,0,totalBlocks))error=DE_READ;
#if defined(ARDUINO)
    quizLog("DBG OTA READY sent=%u/2 mode=%s granted=%lu heap=%u largest=%u wifi=%d rssi=%d",unsigned(readyWritten),credit?"credit":"legacy",(unsigned long)granted,unsigned(localHeapFree()),unsigned(localHeapLargest()),int(WiFi.status()),int(WiFi.RSSI()));
    uint32_t lastReport=millis(),lastBytes=0,maxFlashMs=0;
#endif
    uint8_t block[1024];uint32_t at=0,size=role==1?candidate.manifest.lampSize:candidate.manifest.buttonSize;began=millis();
    while(at<size&&!error){
      if(cancelDownload||!localIdle()){error=DE_CANCEL;break;}
      if(uint32_t(millis()-began)>180000){error=DE_TIMEOUT;break;}
      unsigned count=std::min<uint32_t>(sizeof(block),size-at);
      if(!readLocal(client,block,count)){error=cancelDownload||!localIdle()?DE_CANCEL:DE_READ;break;}
#if defined(ARDUINO)
      const uint32_t flashAt=millis();
#endif
      if(!cache.write(at,block,count)){error=DE_WRITE;break;}
      at+=count;progress=at;
      if(credit&&!sendLocalCredits(client,granted,LocalOtaWire::blocks(at),totalBlocks)){
#if defined(ARDUINO)
        localReadReason="credit_write";
#endif
        error=DE_READ;break;
      }
#if defined(ARDUINO)
      const uint32_t now=millis();const uint32_t flashMs=now-flashAt;if(flashMs>maxFlashMs)maxFlashMs=flashMs;
      if(uint32_t(now-lastReport)>=2000||at==size){
        quizLog("DBG OTA PROGRESS granted=%lu bytes=%lu/%lu KiBps=%lu flashMax=%lu readAge=%lu heap=%u largest=%u wifi=%d rssi=%d",(unsigned long)granted,(unsigned long)at,(unsigned long)size,(unsigned long)((uint64_t(at-lastBytes)*1000)/std::max<uint32_t>(1,now-lastReport)/1024),(unsigned long)maxFlashMs,(unsigned long)(now-localLastByteAt),unsigned(heap_caps_get_free_size(MALLOC_CAP_INTERNAL|MALLOC_CAP_8BIT)),unsigned(heap_caps_get_largest_free_block(MALLOC_CAP_INTERNAL|MALLOC_CAP_8BIT)),int(WiFi.status()),int(WiFi.RSSI()));
        lastReport=now;lastBytes=at;maxFlashMs=0;
      }
#endif
      vTaskDelay(1);
    }
    if(!error&&!cache.finish())error=cache.stageWriteFailed()?DE_RECORD:DE_VERIFY;
    if(!error&&role==1&&!ManagedCheckpoint::compatibleImage(cache.partition(),size))error=DE_ABI;
  }
#if defined(ARDUINO)
  quizDiag(BrDiag::Ota,candidate.manifest.release,role,error,int32_t(progress.load()),int(WiFi.status()));
  quizLog("DBG OTA RESULT code=%u name=%s cause=%s bytes=%lu wifi=%d rssi=%d auth=%u stage=%u cancel=%u",unsigned(error),downloadName(error),localReadReason,(unsigned long)progress.load(),int(WiFi.status()),int(WiFi.RSSI()),unsigned(authenticated),unsigned(staged),unsigned(cancelDownload.load()));
#endif
  if(error&&staged&&!cache.discard()){
    // Keep the primary failure on both transports. Block use of uncertain
    // metadata until reboot loads the last durable generation.
    verifiedCache=false;stageStorageHealthy=false;
#if defined(ARDUINO)
    quizLog("DBG OTA cleanup failed primary=%u restart required",unsigned(error));
#endif
  }
  if(!error){release=candidate;verifiedCache=true;}
#if defined(ARDUINO)
  Serial.printf("BR PHONE OTA role=%u result=%u bytes=%lu heap=%u largest=%u minheap=%u stack_free=%u wifi=%d\n",
    unsigned(role),unsigned(error),(unsigned long)progress.load(),
    unsigned(heap_caps_get_free_size(MALLOC_CAP_INTERNAL|MALLOC_CAP_8BIT)),
    unsigned(heap_caps_get_largest_free_block(MALLOC_CAP_INTERNAL|MALLOC_CAP_8BIT)),
    unsigned(heap_caps_get_minimum_free_size(MALLOC_CAP_INTERNAL|MALLOC_CAP_8BIT)),
    unsigned(uxTaskGetStackHighWaterMark(nullptr)),int(WiFi.status()));
#endif
  // Send a final result on the authenticated TCP connection, even without BLE.
  if(authenticated){const uint8_t result[2]={0xa6,error};const size_t written=client.write(result,sizeof(result));
#if defined(ARDUINO)
    quizLog("DBG OTA FINAL_ACK bytes=%u/2 code=%u",unsigned(written),unsigned(error));
#endif
  }
  client.stop();server.stop();WiFi.disconnect(false,false);localAddress=0;
  lastError=error;state=error?MU_ERROR:MU_READY;
  radioCoordinator().finish(phoneRadioTicket,true);localActive=false;worker=false;
}
#if defined(ARDUINO)
// Both OTA directions share the preallocated worker below.
#else
void fetchLocal(void*){fetchLocalOnce();vTaskDelete(nullptr);}
#endif
#endif
#if defined(ARDUINO)
void fastNodeOnce(){
  const char* reason="cancelled_or_busy";
  bool ok=false,ap=false,authenticated=false;WiFiServer server(48744);WiFiClient client;
  // AP and existing STA share the current 2.4 GHz channel; never change the
  // saved home credentials or the ESP-NOW roster.
  uint8_t channel=6;wifi_second_chan_t secondary;esp_wifi_get_channel(&channel,&secondary);
  fastOffer.channel=channel;
  if(!fastCancel&&localIdle()&&channel>=1&&channel<=13){
    ap=WiFi.softAP(fastOffer.ssid,fastOffer.password,channel,false,1);
    reason=ap?"invalid_ap_address":"ap_start_failed";
    if(ap){
      const IPAddress ip=WiFi.softAPIP();for(unsigned i=0;i<4;i++)fastOffer.address[i]=ip[i];
      if(validFastOffer(fastOffer)){
        server.begin();fastPhase=2;reason="client_timeout";fastDiagnostic("wifi_ap_ready");
        uint32_t began=millis();
        while(!fastCancel&&localIdle()&&uint32_t(millis()-began)<25000){
          client=server.available();if(client){
            uint8_t supplied[16];unsigned at=0;uint32_t last=millis();
            while(at<16&&!fastCancel&&uint32_t(millis()-last)<2500){
              int available=client.available();if(available>0){int n=client.read(supplied+at,std::min<unsigned>(16-at,available));if(n<=0)break;at+=n;last=millis();}
              else if(!client.connected())break;else vTaskDelay(2);
            }
            if(at==16&&!memcmp(supplied,fastOffer.token,16)){authenticated=true;fastPhase=5;fastDiagnostic("wifi_client_authenticated");break;}
            client.stop();
          }vTaskDelay(10);
        }
        if(authenticated&&client&&!fastCancel&&localIdle()){
          reason="transfer_incomplete";const auto* part=cache.partition();uint8_t block[1024];uint32_t at=0,total=release.manifest.buttonSize;began=millis();
          while(part&&at<total&&!fastCancel&&localIdle()&&uint32_t(millis()-began)<120000){
            unsigned n=std::min<uint32_t>(sizeof(block),total-at);
            if(esp_partition_read(part,at,block,n)!=ESP_OK){reason="partition_read_failed";break;}
            size_t written=client.write(block,n);
            if(written>n){reason="tcp_invalid_write";break;}
            at+=written;progress=at;
            if(!written){reason="tcp_write_failed";break;}
            vTaskDelay(1);
          }
          if(at==total){
            reason="verification_ack_timeout";uint32_t receivedAt=millis();uint8_t ack=0;
            while(!fastCancel&&uint32_t(millis()-receivedAt)<20000){
              if(client.available()>0){if(client.read(&ack,1)==1)ok=ack==0xAC;break;}
              if(!client.connected())break;vTaskDelay(5);
            }
          }
        }
      }
    }
  }
  if(fastCancel)reason="explicit_cancel";
  else if(!localIdle())reason="game_or_desktop_busy";
  Serial.printf("BR BUTTON TCP result=%s bytes=%lu total=%lu authenticated=%u\n",ok&&!fastCancel?"verified":reason,(unsigned long)progress.load(),(unsigned long)release.manifest.buttonSize,unsigned(authenticated));
  client.stop();server.stop();if(ap)WiFi.softAPdisconnect(true);
  fastDiagnostic(ok&&!fastCancel?"wifi_transfer_verified":reason);
  fastPhase=ok&&!fastCancel?3:4;radioCoordinator().finish(buttonRadioTicket);fastRunning=false;
}
void otaTaskMain(void*){
  for(;;){
    uint32_t job=0;
    if(xTaskNotifyWait(0,UINT32_MAX,&job,portMAX_DELAY)!=pdTRUE)continue;
    if(job==OTA_PHONE)fetchLocalOnce();
    else if(job==OTA_BUTTON)fastNodeOnce();
    else if(job==OTA_SETTINGS)runSettingsWork();
    else if(job==OTA_WIFI_SETTINGS)runWifiSettingsWork();
    else if(job==OTA_GAME)runPhoneWork();
    else if(job==OTA_AUDIO_READ)runAudioRead();
    else if(job==OTA_ORIGINAL)runOriginalWork();
  }
}
#endif
bool startFastNode(){
#if defined(ARDUINO)
  if(sharedWorkBusy()||fastRunning||localActive||worker||uploading||!localWifiCanStart()||!matchingButtonCache()){fastDiagnostic("wifi_busy");return false;}
  if(!otaTask){fastDiagnostic("reserved_task_unavailable");return false;}
  fastOffer=FastOffer();snprintf(fastOffer.ssid,sizeof(fastOffer.ssid),"BR-%08lx",(unsigned long)esp_random());
  static const char hex[]="0123456789abcdef";
  for(unsigned i=0;i<16;i++){uint8_t b=uint8_t(esp_random());fastOffer.token[i]=b;uint8_t pw=uint8_t(esp_random());fastOffer.password[2*i]=hex[pw>>4];fastOffer.password[2*i+1]=hex[pw&15];}
  buttonRadioTicket=radioCoordinator().acquire(RadioCoordinator::ButtonOta);
  if(!buttonRadioTicket)return false;
  fastCancel=false;fastRunning=true;fastPhase=1;progress=0;
  fastDiagnostic("wifi_start");
  if(xTaskNotify(otaTask,OTA_BUTTON,eSetValueWithoutOverwrite)!=pdPASS){radioCoordinator().finish(buttonRadioTicket);fastRunning=false;fastPhase=0;return false;}
  return true;
#else
  return false;
#endif
}

void sendRequest(uint8_t type,uint32_t now){
  outgoing=Packet();outgoing.type=type;outgoing.session=expectedSession;
  outgoing.total=release.manifest.buttonSize;memcpy(outgoing.digest,release.manifest.buttonHash,32);
  if(type==AUTHORIZE){outgoing.offset=authOffset;outgoing.status=1;outgoing.length=sizeof(release)-authOffset<192?sizeof(release)-authOffset:192;memcpy(outgoing.data,reinterpret_cast<const uint8_t*>(&release)+authOffset,outgoing.length);}
  if(type==WIFI_OFFER){outgoing.length=sizeof(fastOffer);memcpy(outgoing.data,&fastOffer,sizeof(fastOffer));}
  if(type==DATA){outgoing.offset=progress;outgoing.length=outgoing.total-outgoing.offset<192?outgoing.total-outgoing.offset:192;
    if(esp_partition_read(cache.partition(),outgoing.offset,outgoing.data,outgoing.length)!=ESP_OK){waiting=false;state=MU_ERROR;expectedSession=0;return;}}
  seal(outgoing);sentAt=now-500;stepAt=now;waiting=true;
}
void freshAuthorization(uint32_t now,uint32_t delayMs=0){
  uint32_t old=expectedSession.load(),next=esp_random()|1u;
  if(next==old)next=(next+2u)|1u;
  expectedSession=next;authOffset=0;signedNegotiated=false;
  sendRequest(AUTHORIZE,now);if(delayMs)sentAt=now+delayMs-500;
}
void failNode(){
#if defined(ARDUINO)
  Serial.printf("BR BUTTON FAIL op=%u phase=%u bytes=%lu finalize=%u boot=%u\n",unsigned(outgoing.type),unsigned(fastPhase.load()),(unsigned long)progress.load(),unsigned(finalizeTcp),unsigned(verifyBoot));
#endif
  removeManual(target);fastDiagnostic("retry_after_failure");if(fastAttempted&&signedNegotiated&&!verifyBoot&&!finalizeTcp)rememberRadio(target);fastCancel=true;waiting=false;expectedSession=0;state=MU_ERROR;lastError=3;nextCheck=millis()+1000;
  for(unsigned i=0;i<BrainRadio::BUTTON_CAPACITY;i++)if(pendingNodes[i].pending&&!memcmp(pendingNodes[i].mac,target,6))retryAt[i]=millis()+(pendingNodes[i].attempts>=3?300000u:60000u);
}
void completeNode(){
  removeManual(target);fastDiagnostic("running_image_verified");
  // Durable admission is granted only after the target is running the expected
  // hash. A transfer or a reboot ACK alone never enables gameplay.
  for(auto&n:pendingNodes)if(n.pending&&!memcmp(n.mac,target,6)){
    n.pending=2;n.attempts=0;if(!storeNodes()){n.pending=1;failNode();return;}break;
  }
  suiteForgetNodeVersion(target);forgetTransport(target);waiting=false;expectedSession=0;state=MU_READY;verifyBoot=false;progress=0;nextCheck=0;
}
}

bool managedGameplayAllowed(const uint8_t*m){
  if(!initialized||!nodeStorageHealthy)return false;
  // Secure OTA and the paired live input protocol have independent gates.
  // A failed attempt still counts for retry backoff, but must not silence
  // valid v3 gameplay indefinitely. Legacy v2 packets never enter gameplay.
  // Do not admit a recently updated button into a round already in progress.
  for(const auto&n:pendingNodes)if(n.pending&&!memcmp(n.mac,m,6))
    return n.pending==1&&!(managedButtonBusy()&&!memcmp(target,m,6));
  return true;
}
bool managedNewBinding(const uint8_t*m){
  if(!initialized||!nodeStorageHealthy)return false;
  if(bound(m))return true; // reassigning an existing physical node is not onboarding
  for(auto&n:pendingNodes)if(n.pending&&!memcmp(n.mac,m,6))return true;
  auto reserve=[&](Node& n){
    const Node old=n;
    memcpy(n.mac,m,6);n.pending=1;n.attempts=0;
    if(!storeNodes()){n=old;return false;}
    if(old.pending){removeManual(old.mac);forgetTransport(old.mac);}
    retryAt[&n-pendingNodes]=0;nextCheck=0;return true;
  };
  for(auto&n:pendingNodes)if(!n.pending)return reserve(n);
  // The normal cleanup loop requires a verified button image. A USB-only
  // kit can therefore retain 128 old admissions even after an unbind. Reuse
  // one orphan with the same single durable write, never a live binding.
  for(auto&n:pendingNodes){
    if(managedButtonBusy()&&!memcmp(target,n.mac,6))continue;
    if(!bound(n.mac))return reserve(n);
  }
  return false;
}
bool managedReceive(const uint8_t*m,const uint8_t*b,int n){
  Packet p;if(!decode(b,n,p)||p.type!=ACK||!expectedSession||p.session!=expectedSession)return false;
  if(replies){Reply r;memcpy(r.mac,m,6);r.packet=p;xQueueSend(replies,&r,0);}return true;
}
bool settingsWorkerAvailable(){
#if defined(ARDUINO) && !defined(BR_NATIVE_LOCAL_FIXTURE)
 return !worker&&!fastRunning&&!waiting&&!uploading&&!rebootAt&&!ManagedCheckpoint::held;
#else
 return false;
#endif
}
bool scheduleSettingsWork(){
#if defined(ARDUINO) && !defined(BR_NATIVE_LOCAL_FIXTURE)
 return otaTask&&!audioReadBusy()&&settingsWorkerAvailable()&&xTaskNotify(otaTask,OTA_SETTINGS,eSetValueWithoutOverwrite)==pdPASS;
#else
 return false;
#endif
}
bool scheduleOriginalWork(){
#if defined(ARDUINO) && !defined(BR_NATIVE_LOCAL_FIXTURE)
 return otaTask&&!audioReadBusy()&&settingsWorkerAvailable()&&xTaskNotify(otaTask,OTA_ORIGINAL,eSetValueWithoutOverwrite)==pdPASS;
#else
 return false;
#endif
}
bool scheduleWifiSettingsWork(){
#if defined(ARDUINO) && !defined(BR_NATIVE_LOCAL_FIXTURE)
 return otaTask&&!audioReadBusy()&&!settingsWorkBusy()&&settingsWorkerAvailable()&&xTaskNotify(otaTask,OTA_WIFI_SETTINGS,eSetValueWithoutOverwrite)==pdPASS;
#else
 return false;
#endif
}
bool schedulePhoneWork(){
#if defined(ARDUINO) && !defined(BR_NATIVE_LOCAL_FIXTURE)
 return otaTask&&settingsWorkerAvailable()&&xTaskNotify(otaTask,OTA_GAME,eSetValueWithoutOverwrite)==pdPASS;
#else
 return false;
#endif
}
bool scheduleAudioRead(){
#if defined(ARDUINO) && !defined(BR_NATIVE_LOCAL_FIXTURE)
 return otaTask&&!persistenceWorkBusy()&&settingsWorkerAvailable()&&xTaskNotify(otaTask,OTA_AUDIO_READ,eSetValueWithoutOverwrite)==pdPASS;
#else
 return false;
#endif
}
#ifndef BR_NATIVE_LOCAL_FIXTURE
uint8_t managedLocalRefusal(){return localRefusalReason();}
#endif
bool managedBusy(){return uploading||worker||fastRunning||waiting||activationPending||rebootAt||ManagedCheckpoint::held;}
bool managedReserved(){return managedBusy()||cache.status().state;}
// The slot still holds the button image after the last button took it. Ask the
// loop to let it go for the game's pictures; false while a button waits for it.
static std::atomic<bool> slotRequested{false};
static bool buttonImageDone(){
  if(managedBusy()||cache.status().state!=1||cache.status().role!=2)return false;
  if(matchingButtonCache())for(auto &n:pendingNodes)if(n.pending==1)return false;
  return true;
}
bool managedSlotForPictures(){if(!buttonImageDone())return false;slotRequested=true;return true;}
static std::atomic<bool> resetDrain{false};
bool managedHeld(){return resetDrain||ManagedCheckpoint::held;}
 // Boot admission verifies the runtime resources and whether a held game was
 // actually decoded/imported. Heap size is telemetry, not a game-state gate.
 bool managedBootPrerequisites(){return initialized&&stageStorageHealthy&&nodeStorageHealthy
   &&(!ManagedCheckpoint::held||ManagedCheckpoint::restored);}
bool managedLocalWifi(){return localActive.load();}
bool managedButtonWifi(){return fastRunning.load();}
bool managedButtonBusy(){return waiting||fastRunning.load();}
uint32_t managedLampStageRelease(){
  if(worker||uploading||state!=MU_READY||cache.status().state!=1||cache.status().role!=1)return 0;
  return cache.status().approval.manifest.release;
}
uint32_t managedButtonCacheRelease(){return matchingButtonCache()?cache.status().approval.manifest.release:0;}
uint32_t managedSnapshotTime(uint32_t now){return ManagedCheckpoint::held?ManagedCheckpoint::header.captured:now;}
uint8_t managedSelectButtons(const uint8_t* selectedMac,uint32_t seq){
  if(sharedWorkBusy()||!initialized||!replies||!nodeStorageHealthy||worker||uploading||fastRunning||waiting||activationPending||rebootAt||ManagedCheckpoint::held||!managedBootHealthy()||desktopActive())return 11;
  if(!matchingButtonCache()||seq!=managedButtonCacheRelease())return 6;
  if(!localIdle())return 12;
  uint8_t roster[BrainRadio::BUTTON_CAPACITY][6];unsigned count=suiteRoster(roster);
  if(!enqueueBoundForRelease(seq))return 3;
  uint8_t eligible[BrainRadio::BUTTON_CAPACITY][6]={};unsigned n=0;
  for(unsigned i=0;i<count;i++){
    if(selectedMac&&memcmp(selectedMac,roster[i],6))continue;
    uint32_t version=suiteNodeVersion(roster[i]);
    if((version&&version>=seq)||!suiteNodeReady(roster[i]))continue;
    memcpy(eligible[n++],roster[i],6);
  }
  if(!n)return 13;
  Node prior[BrainRadio::BUTTON_CAPACITY];memcpy(prior,pendingNodes,sizeof(prior));
  for(unsigned i=0;i<n;i++){
    Node* entry=nullptr;
    for(auto& x:pendingNodes)if(x.pending&&!memcmp(x.mac,eligible[i],6)){entry=&x;break;}
    if(!entry)for(auto& x:pendingNodes)if(!x.pending){entry=&x;break;}
    if(!entry){memcpy(pendingNodes,prior,sizeof(prior));return 3;}
    memcpy(entry->mac,eligible[i],6);entry->pending=1;entry->attempts=0;retryAt[entry-pendingNodes]=0;
  }
  if(!storeNodes()){memcpy(pendingNodes,prior,sizeof(prior));return 3;}
  clearManual();memcpy(manualMacs,eligible,sizeof(eligible));manualRelease=seq;
  nextCheck=0;lastError=0;state=MU_READY;return 0;
}
#if defined(ARDUINO) && !defined(BR_NATIVE_LOCAL_FIXTURE)
static uint8_t maintenanceCheck(){
  if(rebootAt||worker||waiting||activationPending||ManagedCheckpoint::held||cache.status().state==2||!managedBootHealthy()||desktopActive())return 12;
  xSemaphoreTake(lock,portMAX_DELAY);
  const bool idle=!scenarioActiveLocked()&&!originalActiveLocked()&&(core.live.phase==0||core.live.phase==4||core.live.phase==7);
  xSemaphoreGive(lock);
  if(!idle||!desktopMaintenanceAllowed())return 12;
  return 0;
}
#endif
// Only the authenticated BLE lane can submit the full confirmation frame.
uint8_t requestFactoryReset(){
#if defined(ARDUINO) && !defined(BR_NATIVE_LOCAL_FIXTURE)
  if(!initialized||managedBusy()||sharedWorkBusy()||maintenanceCheck())return 12;
  xSemaphoreTake(lock,portMAX_DELAY);
  const bool idle=LampReset::eligible(core)&&!scenarioActiveLocked()&&!originalActiveLocked()
                  &&!pendingAck&&!pendingReject&&(!commandQueue||!uxQueueMessagesWaiting(commandQueue));
  if(idle)resetDrain=true;
  xSemaphoreGive(lock);
  if(!idle)return 12;
  LampReset::Flash flash;
  if(!flash.arm()){resetDrain=false;return 9;}
  state=MU_RESTARTING;
  const uint32_t due=millis()+1500;
  rebootAt=due?due:1;
  lastError=0;
  return 0;
#else
  return 5;
#endif
}
uint8_t managedCommand(uint8_t op){
  if(uploading&&op!=17)return 11;
  if(!initialized)return 3;
  if(op==17||op==25)return 0; // status / independent cached button release
  if(sharedWorkBusy())return 11;
  if(op==18)return 5;
  if(op==19){
    if(activationPending||rebootAt||worker||waiting||cache.status().role!=1||state!=MU_READY||!desktopMaintenanceAllowed()||desktopActive()&&!desktopCaller||ManagedCheckpoint::held)return 12;
    // Authorize a barrier at the end of the current loop, after accepted inputs
    // and scoring have been applied. Never snapshot before pending input drain.
    activationPending=true;lastError=0;requestedAt=millis();return 0;
  }
  if(op==20){
    if(desktopActive()&&!desktopCaller)return 12;
    if(rebootAt||worker||waiting||!managedBootHealthy()||cache.status().state==2)return 12;
    if(!ManagedCheckpoint::held)return 0; // already resumed; safe duplicate
    if(!ManagedCheckpoint::resume(millis()))return 12;
    state=cache.status().state?MU_READY:MU_AVAILABLE;return 0;
  }
  if(op==21){
    if(rebootAt||activationPending||waiting||ManagedCheckpoint::held)return 12;
    if(worker){cancelDownload=true;return 0;}
    if(!cache.discard())return 3;verifiedCache=false;state=MU_AVAILABLE;return 0;
  }
  if(op==23)return managedSelectButtons(nullptr,managedButtonCacheRelease());
#if defined(ARDUINO) && !defined(BR_NATIVE_LOCAL_FIXTURE)
  // Rollback by a plain slot switch is retired: the other slot may hold the
  // button image or bytes whose signature check failed, and nothing records
  // which. Recovery is the bootloader's own rollback, or a signed update.
  if(op==28||op==29)return 5;
#endif
  if(op==22)return 5;
  return 5;
}
void managedStatus(uint8_t*out){
  out[5]=16+state.load();out[6]=(worker?1:0)|(!worker&&stageStorageHealthy&&managedBootHealthy()&&cache.status().state!=2?2:0);if(manifestNewer)out[6]|=32;if(matchingButtonCache())out[6]|=64;out[6]|=128;out[7]=lastError.load();out[8]=0;
  for(auto&n:pendingNodes)if(n.pending==1)++out[8];
  // Preserve the error field. The spare non-checkpoint byte carries read-only
  // phase telemetry without changing the 20-byte BLE protocol.
  if(state==MU_UPDATING){
    if(fastRunning)out[19]=fastPhase==1?40:fastPhase==5?42:41;
    else if(outgoing.type==DATA||outgoing.type==BEGIN)out[19]=43;
    else if(outgoing.type==INSTALL||verifyBoot||finalizeTcp)out[19]=44;
    else out[19]=45;
  }else if((state==MU_READY||state==MU_AVAILABLE||state==MU_ERROR)&&matchingButtonCache()&&out[8]){
    bool ready=false,eligible=false;
    for(auto&n:pendingNodes)if(n.pending==1&&bound(n.mac)&&suiteNodeReady(n.mac)){
      ready=true;auto i=&n-pendingNodes;
      if(n.attempts<3&&(!retryAt[i]||int32_t(millis()-retryAt[i])>=0))eligible=true;
    }
    out[19]=!ready?46:49;
    for(auto& id:manualMacs)if(nonzero(id,6)){out[19]=48;break;}
  }
  uint32_t at=ManagedCheckpoint::held?managedCheckpointToken():uploading&&!uploadStarted?uploadMeta:progress.load();memcpy(out+9,&at,4);out[13]=worker?0:cache.status().role;
  if(state==MU_LOCAL_WAIT){uint32_t ip=localAddress.load();memcpy(out+9,&ip,4);}
  if(ManagedCheckpoint::held){xSemaphoreTake(lock,portMAX_DELAY);out[6]|=(core.live.phase&7)<<2;out[19]=core.live.team;xSemaphoreGive(lock);}
}
void managedCheckpointBarrier(uint32_t now){
  if(!activationPending)return;
  xSemaphoreTake(lock,portMAX_DELAY);
  // The generic session is persisted separately from the old in-memory OTA
  // checkpoint ABI. Finish/close it before an activation; never resume it with
  // only the legacy core half of its state.
  if(scenarioActiveLocked()||originalActiveLocked()){xSemaphoreGive(lock);activationPending=false;lastError=8;state=MU_READY;return;}
  const bool durable=classicCheckpointCurrentLocked()&&operatorArenaCurrentLocked();
  xSemaphoreGive(lock);
  if(sharedWorkBusy()||pendingAck||pendingReject||!durable||!desktopQuiescent()||(commandQueue&&uxQueueMessagesWaiting(commandQueue))){
    if(uint32_t(now-requestedAt)>5000){activationPending=false;lastError=8;state=MU_READY;}return;
  }
  if(!desktopMaintenanceAllowed()||worker||waiting||!cache.verify()||!ManagedCheckpoint::compatibleImage(cache.partition(),cache.status().size)) {activationPending=false;state=MU_ERROR;lastError=4;return;}
  if(commandQueue&&uxQueueMessagesWaiting(commandQueue)){activationPending=false;state=MU_READY;lastError=8;return;}
  xSemaphoreTake(lock,portMAX_DELAY);
  const bool stillDurable=!scenarioActiveLocked()&&!originalActiveLocked()&&classicCheckpointCurrentLocked()&&operatorArenaCurrentLocked();
  if(stillDurable)ManagedCheckpoint::held=true;
  xSemaphoreGive(lock);
  if(!stillDurable)return;
  activationPending=false;interruptedInstall=false;
  if(!ManagedCheckpoint::capture(now)){ManagedCheckpoint::held=false;state=MU_ERROR;lastError=5;return;}
  state=MU_CHECKPOINTED;
}
uint32_t managedCheckpointToken(){return ManagedCheckpoint::held?(ManagedCheckpoint::header.crc|1u):0;}
uint8_t managedCommit(uint32_t token){
 if(sharedWorkBusy())return 11;
 if(desktopActive()&&!desktopCaller)return 12;
 if(!ManagedCheckpoint::held||state!=MU_CHECKPOINTED||!ManagedCheckpoint::read()||!token||token!=managedCheckpointToken())return 12;
 if(!cache.activate(1)){lastError=6;return 9;}
 state=MU_RESTARTING;rebootAt=millis()+1500;return 0;
}
uint8_t managedDesktopCommand(uint8_t op,uint32_t token){
 desktopCaller=true;uint8_t result=op==24?managedCommit(token):managedCommand(op);desktopCaller=false;return result;
}

uint8_t managedUpload(uint8_t op,const uint8_t*data,unsigned n,uint32_t epoch){
 if(sharedWorkBusy()||worker||fastRunning||waiting||activationPending||rebootAt||ManagedCheckpoint::held)return 11;
 if(op==32||op==34||op==35||op==36)return 5;
 if(op==38){
  if(!stageStorageHealthy||!managedBootHealthy())return 11;
  if(uploading||n!=1||(data[0]!=1&&data[0]!=2))return 5;
#ifndef BR_NATIVE_LOCAL_FIXTURE
  // Refuse before metadata when the transfer could never start: the phone
  // then stops at once with the reason instead of retrying START for a minute.
  if(localRefusalReason())return 11;
#endif
  clearManual();localRequested=op==38;localConfigSize=0;memset(localConfig,0,sizeof(localConfig));
  uploading=true;uploadStarted=false;uploadRole=data[0];uploadMeta=0;uploadOwner=epoch;uploadAt=millis();uploadApproval=ApprovedRelease();progress=0;state=MU_CHECKING;return 0;
 }
 if(!uploading||uploadOwner!=epoch)return 5;
 uploadAt=millis();
 if(op==33){if(!n||n>sizeof(uploadApproval)-uploadMeta||uploadStarted)return 5;memcpy(reinterpret_cast<uint8_t*>(&uploadApproval)+uploadMeta,data,n);uploadMeta+=n;return 0;}
 if(op==39){
  if(!localRequested||uploadStarted||!n||n>113-localConfigSize)return 5;
  memcpy(localConfig+localConfigSize,data,n);localConfigSize+=n;return 0;
 }
 if(op==40){
#ifndef BR_NATIVE_LOCAL_FIXTURE
  // Keep the existing wire result (6), but distinguish the actual refusal in
  // status detail. Never relax signature, release, or running-image checks.
  lastError=0;
  if(n||!localRequested||localConfigSize!=113||uploadMeta!=sizeof(uploadApproval)){lastError=37;fastDiagnostic("launch_metadata_incomplete");return 6;}
  if(!approvedRelease(uploadApproval)){lastError=DE_SIGNATURE;fastDiagnostic("launch_signature_rejected");return 6;}
  if(uploadRole==1?uploadApproval.manifest.release<=BRAINRING_RELEASE_SEQUENCE:uploadApproval.manifest.release<BRAINRING_RELEASE_SEQUENCE){lastError=DE_SEQUENCE;fastDiagnostic("launch_release_rejected");return 6;}
  if(uploadRole==2){
    if(!hashPartition(esp_ota_get_running_partition(),uploadApproval.manifest.lampSize,uploadApproval.manifest.lampHash)){lastError=38;fastDiagnostic("launch_lamp_digest_mismatch");return 6;}
    if(uploadApproval.manifest.release<rosterRelease||(matchingButtonCache()&&uploadApproval.manifest.release<=cache.status().approval.manifest.release)){lastError=DE_SEQUENCE;fastDiagnostic("launch_button_release_rejected");return 6;}
  }
  if(localConfig[0]<1||localConfig[0]>32||localConfig[1]<8||localConfig[1]>63||memchr(localConfig+2,0,localConfig[0])||memchr(localConfig+34,0,localConfig[1]))return 5;
  if(!localIdle()||!localWifiCanStart()||cache.status().state==2)return 11;
  phoneRadioTicket=radioCoordinator().acquire(RadioCoordinator::PhoneOta);if(!phoneRadioTicket)return 11;
#if defined(ARDUINO)
  uint8_t previousChannel=6;wifi_second_chan_t secondary;
  if(esp_wifi_get_channel(&previousChannel,&secondary)==ESP_OK)radioCoordinator().rememberChannel(previousChannel);
#endif
  uploading=false;localRequested=false;cancelDownload=false;localActive=true;worker=true;state=MU_LOCAL_JOIN;lastError=0;
#if defined(ARDUINO)
  if(!otaTask||xTaskNotify(otaTask,OTA_PHONE,eSetValueWithoutOverwrite)!=pdPASS){radioCoordinator().finish(phoneRadioTicket);worker=false;localActive=false;state=MU_ERROR;lastError=2;return 3;}
#else
  if(xTaskCreatePinnedToCore(fetchLocal,"br-local-ota",8192,nullptr,1,nullptr,0)!=pdPASS){radioCoordinator().finish(phoneRadioTicket);worker=false;localActive=false;state=MU_ERROR;lastError=2;return 3;}
#endif
  return 0;
#else
  return 5;
#endif
 }
 if(localRequested&&op!=37)return 5;
 if(op==37){if(n)return 5;localRequested=false;localConfigSize=0;memset(localConfig,0,sizeof(localConfig));if(uploadStarted&&!cache.discard())return 3;uploading=uploadStarted=false;state=verifiedCache?MU_READY:MU_AVAILABLE;return 0;}
 return 5;
}

// Offer an already verified stage again. This never activates it.
static void adoptStage(){
  release=cache.status().approval;
  verifiedCache=cache.status().role==1||(release.manifest.release>=BRAINRING_RELEASE_SEQUENCE&&release.manifest.release>=rosterRelease&&hashPartition(esp_ota_get_running_partition(),release.manifest.lampSize,release.manifest.lampHash));
  state=verifiedCache?MU_READY:MU_AVAILABLE;
}
void managedLoop(uint32_t now){
  if(resetDrain){
    if(rebootAt&&int32_t(now-rebootAt)>=0)ESP.restart();
    return;
  }
  if(sharedWorkBusy())return;
  if(!initialized){
#if defined(ARDUINO) && !defined(BR_NATIVE_LOCAL_FIXTURE)
    if(!otaTask)otaTask=xTaskCreateStaticPinnedToCore(otaTaskMain,"br-shared-ota",otaStackBytes,nullptr,1,otaStack,&otaTaskStorage,0);
    fastDiagnostic(otaTask?"shared_task_ready":"shared_task_failed");
#endif
    stageStorageHealthy=cache.open("br-ota-lamp2",BRAINRING_RELEASE_SEQUENCE,1);nodes.begin("br-ota-nodes",false);
    loadNodes();clearManual();
#if defined(ARDUINO) && defined(configSUPPORT_STATIC_ALLOCATION) && configSUPPORT_STATIC_ALLOCATION == 1
    replies=xQueueCreateStatic(kReplyDepth,sizeof(Reply),replyQueueBytes,&replyQueueControl);
#else
    replies=xQueueCreate(kReplyDepth,sizeof(Reply));
#endif
    if(!replies)fastDiagnostic("reply_queue_unavailable");
    initialized=true;
    ManagedCheckpoint::recover();
    fastDiagnostic(ManagedCheckpoint::held?(ManagedCheckpoint::restored?"checkpoint_restored":"checkpoint_invalid"):"checkpoint_none");
    if(ManagedCheckpoint::held){
      interruptedInstall=cache.status().state==1&&cache.status().role==1;
      state=interruptedInstall?MU_CHECKPOINTED:MU_PAUSED;
    }
    else if(cache.status().state&&cache.verify())adoptStage();
    else state=strlen(BRAINRING_UPDATE_ORIGIN)?MU_AVAILABLE:MU_DISABLED;
    if(!nodeStorageHealthy||!stageStorageHealthy){state=MU_ERROR;lastError=10;}
    else if(ManagedCheckpoint::held&&!ManagedCheckpoint::restored){state=MU_PAUSED;lastError=5;}
    nextCheck=now+10000;nextDiscovery=now+10000;
  }
  if(uploading){
    xSemaphoreTake(lock,portMAX_DELAY);const bool owner=connected&&statusSubscribed&&blePeer.epoch==uploadOwner;xSemaphoreGive(lock);
    if(!owner||uint32_t(now-uploadAt)>120000){localRequested=false;localConfigSize=0;memset(localConfig,0,sizeof(localConfig));if(uploadStarted)cache.discard();uploading=uploadStarted=false;state=MU_ERROR;lastError=12;}
    else return;
  }
  // The signed upload and random TCP token have already been authorized.
  // BLE owns metadata only; after START the bounded TCP worker owns data.
  // Explicit cancel, active gameplay, and TCP timeouts still stop the worker.
  if(localActive)return;

  if(rebootAt&&int32_t(now-rebootAt)>=0){ESP.restart();return;}
  if(slotRequested.exchange(false)&&buttonImageDone()&&cache.discard()){verifiedCache=false;state=MU_AVAILABLE;fastDiagnostic("button_image_released");}
  // Only after a boot, never while this process awaits its own restart: the
  // running image is still the old one then, and "reconciling" would cancel
  // the installation that was just confirmed.
  if(!rebootAt&&!worker&&cache.status().state==2&&managedBootHealthy()&&managedBootPrerequisites()
      &&(!nextActivationCheck||int32_t(now-nextActivationCheck)>=0)){
    nextActivationCheck=now+5000;
    const auto outcome=cache.reconcileActivation(true,1);
    if(outcome==StagedOta::ActivationOutcome::Accepted||outcome==StagedOta::ActivationOutcome::Abandoned){
      verifiedCache=false;state=ManagedCheckpoint::held?MU_PAUSED:MU_AVAILABLE;
      lastError=0;nextActivationCheck=0;
      fastDiagnostic(outcome==StagedOta::ActivationOutcome::Accepted?"activation_accepted":"activation_abandoned");
    }else if(outcome==StagedOta::ActivationOutcome::StorageError){
      lastError=6;fastDiagnostic("activation_storage_error");
    }
  }
  // The staged image itself is running although no activation was recorded
  // (its slot was selected by an older lamp's slot switch). Accept it by its
  // signed digest, or drop a stage that can never be installed again.
  if(!rebootAt&&!worker&&cache.status().state==1&&cache.status().role==1&&managedBootHealthy()&&managedBootPrerequisites()){
    const auto*active=esp_ota_get_running_partition();
    if(active&&active->address==cache.status().address&&(cache.acceptRunning(true)||cache.discard())){
      verifiedCache=interruptedInstall=false;state=ManagedCheckpoint::held?MU_PAUSED:MU_AVAILABLE;lastError=0;
      fastDiagnostic("running_stage_accepted");
    }
  }
  // Reading the paused game back can fail once, for example while RAM is short
  // during start-up. Keep trying: the file stays, only a reboot helped before.
  static uint32_t nextRecover=0;
  if(ManagedCheckpoint::held&&!ManagedCheckpoint::restored&&!worker&&!rebootAt&&!desktopActive()
      &&int32_t(now-nextRecover)>=0){
    nextRecover=now+5000;
    ManagedCheckpoint::recover();
    if(ManagedCheckpoint::restored){
      if(lastError==5)lastError=0;
      interruptedInstall=cache.status().state==1&&cache.status().role==1;
      state=interruptedInstall?MU_CHECKPOINTED:MU_PAUSED;
      fastDiagnostic("checkpoint_restored_later");
    }
  }
  // A healthy reboot must not keep the game and LEDs dependent on a phone
  // reconnecting. Never auto-commit an image or discard unreadable state.
  // Local game restoration is not a radio-health or heap-budget test.
  // A pending OTA must first be accepted.
  if(state==MU_PAUSED&&ManagedCheckpoint::held&&ManagedCheckpoint::restored&&!desktopActive()
      &&!worker&&!rebootAt&&stageStorageHealthy&&cache.status().state==0){
    if(ManagedCheckpoint::resume(now)){state=MU_AVAILABLE;lastError=0;fastDiagnostic("checkpoint_resumed");}
    else lastError=5;
  }
  // The game was paused for an installation that never got its final command:
  // the lamp restarted or the phone vanished. Without this the lamp stays frozen
  // and refuses every command. After a restart nobody can be finishing it; a
  // vanished phone gets 20 s to return. Then return to the game and keep the
  // prepared image for a later, explicit install.
  static uint32_t abandonedAt=0;
  if(state==MU_CHECKPOINTED&&ManagedCheckpoint::held&&ManagedCheckpoint::restored&&!desktopActive()
      &&!worker&&!rebootAt&&stageStorageHealthy&&cache.status().state==1){
    xSemaphoreTake(lock,portMAX_DELAY);const bool attended=connected;xSemaphoreGive(lock);
    if(!interruptedInstall&&(attended||!abandonedAt))abandonedAt=now?now:1;
    else if(interruptedInstall||uint32_t(now-abandonedAt)>=20000){
      abandonedAt=0;interruptedInstall=false;
      if(ManagedCheckpoint::resume(now)){
        lastError=0;if(cache.verify())adoptStage();else state=MU_AVAILABLE;
        fastDiagnostic("checkpoint_abandoned_resumed");
      }else {state=MU_PAUSED;lastError=5;}
    }
  }else abandonedAt=0;
  if(ManagedCheckpoint::held||worker||activationPending||rebootAt||!nodeStorageHealthy||!stageStorageHealthy)return;
  xSemaphoreTake(lock,portMAX_DELAY);const bool admit=!scenarioActiveLocked()&&!originalActiveLocked()&&(core.lamp.mode||core.live.phase==0||core.live.phase==4||core.live.phase==7);xSemaphoreGive(lock);
  if(admit)for(auto&n:pendingNodes)if(n.pending==2){n.pending=0;if(!storeNodes())n.pending=2;}

  if(cache.status().state==2)return; // handled once above, never rehash twice per tick
  if(fastRunning&&!waiting)return;
  if(!waiting&&!fastRunning)fastPhase=0;
  if(waiting){
    const uint8_t f=fastPhase.load();
    // The authenticated TCP worker exclusively owns the transfer. Ignore
    // delayed/repeated radio replies until the worker publishes its result.
    if(f==1||(f>=3&&fastRunning)){
      if(!bound(target))fastCancel=true;
      return;
    }
    if(f==2&&outgoing.type!=WIFI_OFFER){sendRequest(WIFI_OFFER,now);}
    if(!fastRunning&&f==3){
      fastPhase=0;finalizeTcp=true;finalizeAt=now;stageChecked=false;
      // Rotate the session so delayed CONFIRM replies from the pre-TCP phase
      // cannot masquerade as a response about the newly staged image.
      freshAuthorization(now,1500);return;
    }
    if(!fastRunning&&f==4){fastPhase=0;failNode();return;}
    Reply reply;
    while(replies&&xQueueReceive(replies,&reply,0)==pdTRUE){
      const auto&a=reply.packet;
      if(memcmp(reply.mac,target,6)||!matches(a,outgoing)||a.request!=outgoing.type)continue;
      #if defined(ARDUINO)
      if(outgoing.type!=DATA)Serial.printf("BR BUTTON ACK op=%u status=%u at=%lu finalize=%u\n",unsigned(a.request),unsigned(a.status),(unsigned long)a.offset,unsigned(finalizeTcp));
#endif
      if(outgoing.type==WIFI_OFFER){
        // Old receivers may reject a duplicate offer after staging the image.
        // Neither a negative nor positive radio ACK is TCP completion evidence.
        // Before authentication the worker has its own bounded accept timeout.
        if(a.status!=0&&a.status!=3)fastDiagnostic("wifi_offer_reply_ignored");
        continue;
      }
      if(a.status==3)continue;
      if(finalizeTcp&&uint32_t(now-finalizeAt)>25000){failNode();return;}
      if(finalizeTcp&&outgoing.type==CONFIRM&&a.status==1){freshAuthorization(now,1000);continue;}
      if(finalizeTcp&&outgoing.type==INSTALL&&(a.status==1||a.status==4)){freshAuthorization(now,1000);continue;}
      // A new session resets stepAt. Bound reauthorization independently so
      // a receiver repeatedly losing its permit cannot hold the lamp forever.
      if(a.status==5&&(outgoing.type==INSTALL||outgoing.type==END||outgoing.type==CONFIRM||outgoing.type==ABORT)){
        if(!authRecovery.allow()){failNode();return;}
        if(outgoing.type==ABORT)stageChecked=false; // old button may have lost its discard ACK
        if((outgoing.type==INSTALL||outgoing.type==END)&&!verifyBoot){verifyBoot=true;verifyAt=now;}
        freshAuthorization(now,500);continue;
      }
      if(a.status!=0&&!(outgoing.type==CONFIRM&&(a.status==1||a.status==6))&&!(outgoing.type==BEGIN&&(a.status==2||a.status==6))&&!(outgoing.type==QUERY_STAGE&&(a.status==1||a.status==6))){failNode();return;}
      if(outgoing.type==AUTHORIZE){
        const unsigned expected=authOffset+outgoing.length;if(a.offset!=expected)continue;
        authOffset=expected;signedNegotiated=authOffset==sizeof(release);
        sendRequest(signedNegotiated?CONFIRM:AUTHORIZE,now);
      }else if(outgoing.type==CONFIRM){
        if(a.status==0){completeNode();return;}
        if(a.status==6){sendRequest(INSTALL,now);continue;}
        if(verifyBoot){continue;}
        if(fastAttempted){failNode();return;}
        if(a.length==1&&a.data[0]==FAST_CAPABILITY&&signedNegotiated&&!stageChecked){
          sendRequest(QUERY_STAGE,now);continue;
        }
        if(a.length==1&&a.data[0]==FAST_CAPABILITY&&signedNegotiated&&!preferRadio(target)){
          #if defined(ARDUINO)
          if(!localWifiCanStart()){fastDiagnostic("defer_wifi_busy");waiting=false;expectedSession=0;state=MU_READY;
            for(unsigned i=0;i<BrainRadio::BUTTON_CAPACITY;i++)if(pendingNodes[i].pending&&!memcmp(pendingNodes[i].mac,target,6)){if(pendingNodes[i].attempts)--pendingNodes[i].attempts;storeNodes();retryAt[i]=now+10000;}
            return;}
#endif
          fastAttempted=true;
          if(startFastNode())return;
          // No AP/offer was opened. The existing signed session can use
          // ESP-NOW immediately, without dropping the device or its binding.
          rememberRadio(target);fastAttempted=false;
        }
        // Older signed receivers do not advertise TCP. Only their initial
        // migration uses the existing authenticated ESP-NOW data transfer.
        fastDiagnostic("espnow_fallback");sendRequest(BEGIN,now);
      }else if(outgoing.type==QUERY_STAGE){
        stageChecked=true;
        if(a.status==6){
          // CONFIRM already rejected the requested digest; this is a different
          // staged image. Never clear an activation record (QUERY_STAGE only
          // reports state 1), and never bypass the signed anti-rollback floor.
          sendRequest(ABORT,now);continue;
        }
        sendRequest(CONFIRM,now);
      }else if(outgoing.type==ABORT){
        freshAuthorization(now,500);
      }else if(outgoing.type==BEGIN){
        if(a.status==2){sendRequest(CONFIRM,now);continue;}
        if(a.status==6){sendRequest(INSTALL,now);continue;}
        if(a.offset>release.manifest.buttonSize){failNode();return;}progress=a.offset;sendRequest(a.offset==release.manifest.buttonSize?END:DATA,now);
      }else if(outgoing.type==DATA){
        if(a.offset!=outgoing.offset+outgoing.length)continue;progress=a.offset;sendRequest(a.offset==release.manifest.buttonSize?END:DATA,now);
      }else if(outgoing.type==END)sendRequest(INSTALL,now);
      else if(outgoing.type==INSTALL){if(!verifyBoot)verifyAt=now;verifyBoot=true;finalizeTcp=false;freshAuthorization(now,1200);}
    }
    if(outgoing.type==AUTHORIZE&&authOffset==0&&!verifyBoot&&!finalizeTcp&&!triedLegacy&&uint32_t(now-stepAt)>5000){
      // Only new quarantined nodes, only an already signed/verified cache.
      // Known v1 receivers ignore AUTHORIZE; probe their read-only CONFIRM.
      triedLegacy=true;sendRequest(CONFIRM,now);
    }
    if(!bound(target)){failNode();return;}
    if(!fastRunning&&((finalizeTcp&&uint32_t(now-finalizeAt)>25000)||(verifyBoot&&uint32_t(now-verifyAt)>25000)||uint32_t(now-stepAt)>45000)){failNode();return;}
    if(fastRunning&&fastPhase.load()!=2)return;
    if(int32_t(now-sentAt)>= (outgoing.type==DATA?25:500)){if(outgoing.type==BEGIN)managedPrepareLegacyNode(target);suiteSend(target,reinterpret_cast<const uint8_t*>(&outgoing),sizeof(outgoing));sentAt=now;}
    return;
  }
  if(!replies||!matchingButtonCache()||!managedBootHealthy()||!admit||desktopActive())return;
  if(manualRelease&&manualRelease!=release.manifest.release)clearManual();
  if(rosterRelease!=release.manifest.release){
    if(!enqueueBoundForRelease(release.manifest.release)){state=MU_ERROR;lastError=7;return;}
    nextCheck=now;
  }
  if(int32_t(now-nextCheck)<0)return;
  nextCheck=now+1000;
  for(auto&n:pendingNodes)if(n.pending&&!bound(n.mac)){forgetTransport(n.mac);Node old=n;n=Node();if(!storeNodes())n=old;}
  // A bound device may return with older firmware after this release was
  // already scheduled. Reconcile fresh version telemetry, not just pairing.
  uint8_t roster[BrainRadio::BUTTON_CAPACITY][6];unsigned count=suiteRoster(roster);
  for(unsigned i=0;i<count;i++){
    uint32_t version=suiteNodeVersion(roster[i]);
    if(version&&version<release.manifest.release&&!pending(roster[i])){
      for(auto& n:pendingNodes)if(!n.pending){
        Node old=n;memcpy(n.mac,roster[i],6);n.pending=1;n.attempts=0;
        if(storeNodes())retryAt[&n-pendingNodes]=0;else n=old;
        break;
      }
    }
  }
  for(auto& id:manualMacs)if(nonzero(id,6)&&(!bound(id)||!suiteNodeReady(id)))memset(id,0,6);
  // Never attempt to downgrade a device reporting a newer version.
  for(auto& n:pendingNodes)if(n.pending==1&&suiteNodeVersion(n.mac)>=release.manifest.release){
    Node old=n;n=Node();if(!storeNodes())n=old;
  }
  for(auto&n:pendingNodes)if(n.pending==1&&manuallySelected(n.mac)&&manualRelease==release.manifest.release&&bound(n.mac)&&suiteNodeReady(n.mac)){
    if(suiteNodeVersion(n.mac)>=release.manifest.release){removeManual(n.mac);continue;}
    ++n.attempts;if(!storeNodes()){--n.attempts;state=MU_ERROR;lastError=7;return;}
    release=cache.status().approval;memcpy(target,n.mac,6);expectedSession=esp_random()|1;
    authRecovery=AuthRecovery();authOffset=0;verifyBoot=false;triedLegacy=false;fastAttempted=false;signedNegotiated=false;finalizeTcp=false;stageChecked=false;fastPhase=0;progress=0;state=MU_UPDATING;lastError=0;fastDiagnostic("button_attempt_start");sendRequest(AUTHORIZE,now);return;
  }
}
}
