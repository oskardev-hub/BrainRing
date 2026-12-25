from pathlib import Path
import shutil
import subprocess

NETWORK=r'''
#pragma once
#include <string>
#include <map>
#include <vector>
#include <cstring>
#include <algorithm>
struct String:std::string{using std::string::string;String(const std::string&s):std::string(s){}String(unsigned x):std::string(std::to_string(x)){}String(int x):std::string(std::to_string(x)){} };
inline String operator+(const String&a,const char*b){return String(std::string(a)+b);}
inline String operator+(const String&a,const String&b){return String(std::string(a)+std::string(b));}
inline std::map<std::string,std::vector<uint8_t>>remote; inline std::map<std::string,int>failures;
struct WiFiClientSecure {void setCACert(const char*){}void setTimeout(int){}void setHandshakeTimeout(int){}};
struct Stream{std::vector<uint8_t>bytes;unsigned at=0;size_t readBytes(uint8_t*b,size_t n){n=std::min<size_t>(n,bytes.size()-at);memcpy(b,bytes.data()+at,n);at+=n;return n;}};
constexpr int HTTPC_DISABLE_FOLLOW_REDIRECTS=0;
struct HTTPClient{std::string url;Stream stream;void setConnectTimeout(int){}void setTimeout(int){}void setFollowRedirects(int){}void setReuse(bool){}bool begin(WiFiClientSecure&,const String&u){url=u;return true;}int GET(){if(failures[url]>0){--failures[url];return -1;}if(!remote.count(url))return 404;stream.bytes=remote[url];return 200;}int getSize(){return stream.bytes.size();}Stream*getStreamPtr(){return &stream;}void end(){}};
constexpr int WL_CONNECTED=1;
inline bool joinFails=false,peerIssued=false;
inline std::vector<uint8_t> peerBytes,peerReply;
inline void(*peerReadHook)(size_t)=nullptr;
struct IPAddress{uint8_t operator[](unsigned i)const{const uint8_t ip[4]={192,168,43,5};return ip[i];}};
struct WiFiClient{
 bool valid=false;size_t at=0;
 operator bool()const{return valid;} bool connected(){return valid&&at<peerBytes.size();}
 int available(){return valid?peerBytes.size()-at:0;}
 int read(uint8_t*out,size_t n){if(!valid)return -1;n=std::min(n,peerBytes.size()-at);if(n)memcpy(out,peerBytes.data()+at,n);at+=n;if(peerReadHook)peerReadHook(at);return n;}
 size_t write(const uint8_t*b,size_t n){if(!valid)return 0;peerReply.insert(peerReply.end(),b,b+n);return n;}
 void stop(){valid=false;}
};
struct WiFiServer{explicit WiFiServer(int){}void begin(){peerIssued=false;}WiFiClient available(){if(peerIssued||peerBytes.empty())return {};peerIssued=true;return {true,0};}void stop(){}};
struct{int online=WL_CONNECTED;int status(){return online;}void disconnect(bool,bool){online=0;}void begin(const char*,const char*){online=joinFails?0:WL_CONNECTED;}IPAddress localIP(){return {};}}WiFi;
'''
FS=r'''
#pragma once
#include <map>
#include <vector>
#include <string>
#include <algorithm>
#include <cstring>
inline std::map<std::string,std::vector<uint8_t>>fsfiles;
inline bool fsFail=false;
struct File{std::string name;unsigned at=0;bool exists=false;operator bool()const{return exists;}size_t size(){return fsfiles[name].size();}size_t read(uint8_t*out,size_t n){auto&b=fsfiles[name];n=std::min<size_t>(n,b.size()-at);memcpy(out,b.data()+at,n);at+=n;return n;}size_t write(const uint8_t*p,size_t n){if(fsFail)return 0;auto&b=fsfiles[name];b.insert(b.end(),p,p+n);return n;}void flush(){}void close(){}};
struct{File open(const char*n,const char*mode){if(fsFail)return {};if(*mode=='w')fsfiles[n].clear();return {n,0,fsfiles.count(n)>0};}bool exists(const char*n){return fsfiles.count(n);}bool rename(const char*a,const char*b){if(fsFail||!exists(a))return false;fsfiles[b]=fsfiles[a];fsfiles.erase(a);return true;}bool remove(const char*n){if(fsFail)return false;return fsfiles.erase(n)>0;}}LittleFS;
'''
CONTEXT=r'''
#pragma once
#include <atomic>
#include <cstdio>
#include <cstring>
#include <algorithm>
#include <cmath>
#include "OtaProtocol.h"
#include "fake_fs.h"
#include "fake_network.h"
#include "ControllerCore.h"
#include "ArenaTournament.h"
#include "RadioCoordinator.h"
constexpr int portMAX_DELAY=0,pdPASS=1;
inline void xSemaphoreTake(int,int){}inline void xSemaphoreGive(int){}
inline unsigned uxQueueMessagesWaiting(QueueHandle_t q){return q?q->items.size():0;}
inline void(*workerTask)(void*)=nullptr;
inline int xTaskCreatePinnedToCore(void(*f)(void*),const char*,int,void*,int,void*,int){workerTask=f;return 1;}
inline void vTaskDelete(void*){}inline void vTaskDelay(unsigned x){clockMs+=x;}
inline uint32_t esp_random(){return 123456;}
namespace BrainRingRuntime{
inline void configTime(int,int,const char*,const char*){}
inline bool connected=true,statusSubscribed=true;struct Peer{uint32_t epoch=1;};inline Peer blePeer;
inline int lock=0;inline ControllerCore core;inline QueueHandle_t commandQueue=nullptr; inline bool pendingAck=false,pendingReject=false;
inline std::atomic<uint8_t>bleStartupState{2};
inline bool settingsWorkBusy(){return false;}inline bool audioReadBusy(){return false;}inline bool wifiSettingsWorkBusy(){return false;}inline bool pcActive=false,bootHealthy=true,nodePower=true,desktopImportOK=true;inline bool localWifiCanStart(){return true;}
inline bool desktopMaintenanceAllowed(){return !pcActive;}inline bool desktopQuiescent(){return true;}
inline bool classicDurable=true,arenaDurable=true;inline Arena::Game managedArena;
inline bool classicCheckpointCurrentLocked(){return classicDurable&&!core.dirty;}
inline bool operatorArenaCurrentLocked(){return arenaDurable;}
inline bool operatorArenaActive(){return Arena::active(managedArena);}
inline bool genericActive=false,genericStartsAtRecheck=false;inline unsigned genericChecks=0;
inline bool scenarioActiveLocked(){if(genericStartsAtRecheck&&++genericChecks==2)genericActive=true;return genericActive;}
// 588 «Покоління» runtime hooks (OriginalRuntime.h); no show is active in these fixtures.
bool originalActiveLocked(){return false;}bool originalWorkBusy(){return false;}
// PhoneGame.h (operation 42) is covered by scenario_recovery_runtime_test; nothing runs here.
bool phoneWorkBusy(){return false;}void runPhoneWork(){}
inline void operatorArenaCheckpointCaptureLocked(Arena::Game&out){out=managedArena;Arena::capture(out,core);}
inline void operatorArenaCheckpointRestoreLocked(const Arena::Game&value){managedArena=value;}

inline unsigned desktopCheckpointExport(uint8_t*out,unsigned n){if(n<4)return 0;memset(out,0,4);return 4;}inline bool desktopCheckpointImport(const uint8_t*,unsigned n,uint32_t){return n==4&&desktopImportOK;}
inline bool desktopActive(){return pcActive;}inline bool managedBootHealthy(){return bootHealthy;}inline bool wirelessHealthy(){return true;}
inline std::vector<std::array<uint8_t,6>>roster;
inline std::vector<BrainOta::Packet>sends;
inline unsigned suiteRoster(uint8_t(*out)[6]){for(size_t i=0;i<roster.size();i++)memcpy(out[i],roster[i].data(),6);return roster.size();}
inline void managedPrepareLegacyNode(const uint8_t*){}
inline bool suiteNodeReady(const uint8_t*){return nodePower;}
inline uint32_t reportedVersion=0;
inline uint32_t suiteNodeVersion(const uint8_t*){return reportedVersion;}
inline void suiteForgetNodeVersion(const uint8_t*){reportedVersion=0;}
inline bool suiteSend(const uint8_t*,const uint8_t*b,size_t n){assert(n==sizeof(BrainOta::Packet));sends.push_back(*(const BrainOta::Packet*)b);return true;}
uint32_t managedCheckpointToken();bool managedBusy();bool managedReserved();bool managedHeld();bool managedButtonBusy();bool managedGameplayAllowed(const uint8_t*);bool managedReceive(const uint8_t*,const uint8_t*,int);void managedLoop(uint32_t);
}
'''
MAIN=r'''
#include <array>
#include "ScenarioRuntime.h"
bool BrainRingRuntime::scenarioReclaimStorage(){return false;}
#define BRAINRING_UPDATE_ORIGIN "https://ota.fixture"
#define BRAINRING_UPDATE_CA "test-root"
#include "RuntimeContext.h"
using BrainRingRuntime::configTime;
#include "ManagedOta.cpp"
using namespace BrainRingRuntime;
void ackManaged(uint8_t status=0,uint32_t at=0,bool wrong=false){auto p=outgoing;p.type=ACK;p.request=outgoing.type;p.status=status;p.offset=at;if(wrong)p.digest[0]^=1;seal(p);assert(managedReceive(target,(const uint8_t*)&p,sizeof(p)));managedLoop(clockMs);}
void step(){clockMs+=100;managedLoop(clockMs);}
void init(){
 auto lamp=load("lamp.bin");memcpy(parts[0].bytes.data(),lamp.data(),lamp.size());
 remote["https://ota.fixture/v2/releases/2160045/manifest.bin"]=load("manifest.bin");
 remote["https://ota.fixture/v2/current/manifest.bin"]=load("manifest.bin");
 remote["https://ota.fixture/v2/releases/2160045/button.bin"]=load("button.bin");
 remote["https://ota.fixture/v2/releases/2160045/lamp.bin"]=lamp;
 managedLoop(clockMs);
}
void newNode(){nextDiscovery=clockMs+9999999;uint8_t mac[6]={2,3,4,5,6,7};assert(managedNewBinding(mac));std::array<uint8_t,6>m;memcpy(m.data(),mac,6);roster.push_back(m);assert(managedGameplayAllowed(mac));}
void localMetadata(bool current=false,bool badSig=false,bool badConfig=false,uint8_t role=1,bool older=false){assert(managedUpload(38,&role,1,1)==0);
 auto blob=load(older?"old-manifest.bin":current?"manifest.bin":"next-manifest.bin");if(badSig)blob[200]^=1;
 for(unsigned at=0;at<blob.size();){unsigned n=std::min<unsigned>(16,blob.size()-at);assert(managedUpload(33,blob.data()+at,n,1)==0);at+=n;}
 uint8_t cfg[113]={};cfg[0]=4;cfg[1]=badConfig?7:8;memcpy(cfg+2,"test",4);memcpy(cfg+34,"password",8);memset(cfg+97,0x42,16);
 for(unsigned at=0;at<sizeof(cfg);){unsigned n=std::min<unsigned>(16,sizeof(cfg)-at);assert(managedUpload(39,cfg+at,n,1)==0);at+=n;}
}
void finishPhoneWorker(){
 workerTask(nullptr);
 assert(radioCoordinator().mode()==RadioCoordinator::Restore);
 auto t=radioCoordinator().acquire(RadioCoordinator::Router);assert(t&&radioCoordinator().finish(t));
}
void prepareCache(){
 localMetadata(true,false,false,2);peerBytes.assign(16,0x42);auto button=load("button.bin");peerBytes.insert(peerBytes.end(),button.begin(),button.end());
 assert(managedUpload(40,nullptr,0,1)==0&&worker);finishPhoneWorker();assert(!worker&&matchingButtonCache()&&selected==running);
}
void prepare(){prepareCache();assert(managedCommand(23)==0);managedLoop(clockMs);assert(waiting&&outgoing.type==AUTHORIZE);}
void authorizeManaged(){while(outgoing.type==AUTHORIZE)ackManaged(0,outgoing.offset+outgoing.length);assert(outgoing.type==CONFIRM);}
int main(int argc,char**argv){
 std::string test=argv[1];init();
 if(test=="existing_not_automatic"){std::array<uint8_t,6>m={2,3,4,5,6,7};roster.push_back(m);assert(managedGameplayAllowed(m.data())&&managedNewBinding(m.data()));clockMs+=61000;managedLoop(clockMs);assert(!worker&&!waiting&&cache.status().state==0&&selected==running);}
 else if(test=="missing_reply_queue_keeps_gameplay"){
  newNode(); replies=nullptr; prepareCache(); const auto count=sends.size(); const auto prior=rosterRelease;
  assert(managedCommand(23)==11); step();
  assert(!waiting&&sends.size()==count&&rosterRelease==prior&&managedGameplayAllowed(roster[0].data()));
 }
 else if(test=="new_node"){newNode();prepare();assert(!managedGameplayAllowed(roster[0].data()));authorizeManaged();ackManaged(1);assert(outgoing.type==BEGIN);ackManaged(0);assert(outgoing.type==DATA);
  auto before=progress.load();ackManaged(0,1,true);assert(progress==before);ackManaged(0,1);assert(progress==before);
  while(outgoing.type==DATA)ackManaged(0,outgoing.offset+outgoing.length);
  assert(outgoing.type==END);ackManaged();assert(outgoing.type==INSTALL);ackManaged();assert(outgoing.type==AUTHORIZE);
  authorizeManaged();core.lamp.mode=false;core.live.phase=3;ackManaged();assert(!waiting&&!managedGameplayAllowed(roster[0].data()));core.live.phase=0;step();assert(managedGameplayAllowed(roster[0].data()));
 }
 else if(test=="lost_install_ack"){newNode();prepare();authorizeManaged();ackManaged(6);assert(outgoing.type==INSTALL);ackManaged(5);assert(outgoing.type==AUTHORIZE);authorizeManaged();ackManaged();step();assert(managedGameplayAllowed(roster[0].data()));}
 else if(test=="legacy_migration"){newNode();prepare();clockMs+=5100;managedLoop(clockMs);assert(outgoing.type==CONFIRM);ackManaged(1);assert(outgoing.type==BEGIN);ackManaged();while(outgoing.type==DATA)ackManaged(0,outgoing.offset+outgoing.length);assert(outgoing.type==END);ackManaged(5);assert(outgoing.type==AUTHORIZE);authorizeManaged();ackManaged();step();assert(managedGameplayAllowed(roster[0].data()));}
 else if(test=="timeout_restores_v3_gameplay"){newNode();prepare();clockMs+=5100;managedLoop(clockMs);assert(outgoing.type==CONFIRM);clockMs+=46000;managedLoop(clockMs);assert(!waiting&&managedGameplayAllowed(roster[0].data())&&state==MU_ERROR&&pendingNodes[0].attempts==1);
  initialized=false;pendingNodes[0]=Node();step();
  assert(pendingNodes[0].attempts==1&&managedGameplayAllowed(roster[0].data()));}
 else if(test=="new_node_empty_catalogue"){newNode();clockMs+=11000;managedLoop(clockMs);assert(!worker&&!waiting&&cache.status().state==0&&managedGameplayAllowed(roster[0].data()));}
 else if(test=="new_node_game_active"){newNode();prepareCache();core.lamp.mode=false;core.live.phase=3;clockMs+=1000;managedLoop(clockMs);assert(!waiting&&managedGameplayAllowed(roster[0].data()));core.live.phase=0;assert(managedCommand(23)==0);step();assert(waiting&&!managedGameplayAllowed(roster[0].data()));}
 else if(test=="legacy_modes_disabled"){uint8_t role=1;assert(managedCommand(18)==5&&managedCommand(22)==5&&managedUpload(32,&role,1,1)==5&&!worker&&cache.status().state==0);}
 else if(test=="cache_existing_and_new_nodes"){
  std::array<uint8_t,6>first={2,3,4,5,6,7},second={2,3,4,5,6,8};roster.push_back(first);prepareCache();assert(managedCommand(23)==0);managedLoop(clockMs);
  assert(waiting&&!memcmp(target,first.data(),6));authorizeManaged();ackManaged();step();assert(managedGameplayAllowed(first.data()));
  assert(managedNewBinding(second.data()));roster.push_back(second);assert(managedCommand(23)==0);step();assert(waiting&&!memcmp(target,second.data(),6));authorizeManaged();ackManaged();step();assert(managedGameplayAllowed(second.data())&&matchingButtonCache()&&rosterRelease==2160045);
 }
 else if(test=="returning_older_node"){
  newNode();prepare();authorizeManaged();ackManaged();step();assert(!waiting&&!BrainRingRuntime::pending(roster[0].data()));
  reportedVersion=2160012;clockMs+=1100;assert(managedCommand(23)==0);managedLoop(clockMs);assert(waiting&&outgoing.type==AUTHORIZE);
  authorizeManaged();ackManaged();step();assert(!waiting&&!BrainRingRuntime::pending(roster[0].data()));
  reportedVersion=2160045;clockMs+=1100;managedLoop(clockMs);assert(!waiting);
 }
 else if(test=="newer_node_not_downgraded"){
  newNode();reportedVersion=2160046;prepareCache();managedLoop(clockMs);
  assert(!waiting&&!BrainRingRuntime::pending(roster[0].data())&&matchingButtonCache());
  reportedVersion=2160045;memcpy(pendingNodes[0].mac,roster[0].data(),6);pendingNodes[0].pending=1;
  clockMs+=1100;managedLoop(clockMs);assert(!waiting&&!BrainRingRuntime::pending(roster[0].data()));

 }
 else if(test=="status_telemetry"){
  newNode();prepareCache();nodePower=false;managedLoop(clockMs);
  uint8_t b[20]={};managedStatus(b);assert(b[8]==1&&b[19]==46&&b[7]==0);
  nodePower=true;clockMs+=1100;assert(managedCommand(23)==0);managedLoop(clockMs);assert(waiting&&outgoing.type==AUTHORIZE);
  memset(b,0,sizeof(b));managedStatus(b);assert(b[19]==45&&b[8]==1&&b[7]==0);
  authorizeManaged();ackManaged(1);ackManaged(0);assert(outgoing.type==DATA);
  ackManaged(0,outgoing.offset+outgoing.length);
  memset(b,0,sizeof(b));managedStatus(b);uint32_t bytes=0;memcpy(&bytes,b+9,4);assert(b[19]==43&&bytes>0&&b[7]==0);
 }
 else if(test=="cache_wrong_release"){localMetadata(false,false,false,2,true);assert(managedUpload(40,nullptr,0,1)==6&&!worker);}
 else if(test=="manual_selection_only"){
  newNode();std::array<uint8_t,6> second={2,3,4,5,6,8};roster.push_back(second);
  prepareCache();managedLoop(clockMs);assert(!waiting);
  clockMs+=61000;managedLoop(clockMs);assert(!waiting);
  assert(managedSelectButtons(second.data(),2160046)==6&&!waiting);
  nodePower=false;assert(managedSelectButtons(second.data(),2160045)==13&&!waiting);nodePower=true;
  assert(managedSelectButtons(second.data(),2160045)==0);step();assert(waiting&&!memcmp(target,second.data(),6));
  authorizeManaged();ackManaged();step();assert(!waiting&&managedGameplayAllowed(roster[0].data()));
  clockMs+=61000;managedLoop(clockMs);assert(!waiting);
  assert(managedSelectButtons(roster[0].data(),2160045)==0);step();assert(waiting);
  failNode();clockMs+=61000;managedLoop(clockMs);assert(!waiting);
  assert(managedSelectButtons(roster[0].data(),2160045)==0);
  initialized=false;step();clockMs+=61000;managedLoop(clockMs);assert(!waiting);
 }
 else if(test=="independent_button_release"){
  prepareCache();assert(managedButtonCacheRelease()==2160045);
  localMetadata(false,false,false,2);peerBytes.assign(16,0x42);auto button=load("button.bin");peerBytes.insert(peerBytes.end(),button.begin(),button.end());
  assert(managedUpload(40,nullptr,0,1)==0);finishPhoneWorker();
  assert(matchingButtonCache()&&managedButtonCacheRelease()==2160046&&selected==running);
  managedLoop(clockMs);assert(rosterRelease==2160046);
  localMetadata(true,false,false,2);assert(managedUpload(40,nullptr,0,1)==6&&!worker);
  assert(managedUpload(37,nullptr,0,1)==0);
  initialized=false;verifiedCache=false;managedLoop(clockMs);
  assert(managedButtonCacheRelease()==2160046&&selected==running);
 }
 else if(test=="cache_wrong_running_image"){parts[0].bytes[5000]^=1;localMetadata(true,false,false,2);assert(managedUpload(40,nullptr,0,1)==6&&!worker&&lastError==38);}
 else if(test=="cache_corruption"){localMetadata(true,false,false,2);peerBytes.assign(16,0x42);auto image=load("button.bin");image[5000]^=1;peerBytes.insert(peerBytes.end(),image.begin(),image.end());assert(managedUpload(40,nullptr,0,1)==0);finishPhoneWorker();assert(lastError==DE_VERIFY&&!matchingButtonCache()&&selected==running);}
 else if(test=="cache_persists_offline"){prepareCache();initialized=false;verifiedCache=false;WiFi.online=0;managedLoop(clockMs);assert(matchingButtonCache()&&cache.verify()&&!worker);}
 else if(test=="fast_tcp_owns_transfer"){
  newNode();prepare();authorizeManaged();fastRunning=true;fastAttempted=true;fastPhase=2;step();
  assert(outgoing.type==WIFI_OFFER&&waiting);
  ackManaged(4);assert(waiting&&fastRunning&&!fastCancel);
  fastPhase=5;auto sendsBefore=sends.size();ackManaged(4);clockMs+=2000;managedLoop(clockMs);
  assert(waiting&&fastRunning&&!fastCancel&&sends.size()==sendsBefore);
  auto stale=outgoing;stale.type=ACK;stale.request=CONFIRM;stale.status=1;seal(stale);
  uint32_t oldSession=expectedSession;progress=release.manifest.buttonSize;fastPhase=3;fastRunning=false;step();
  assert(waiting&&outgoing.type==AUTHORIZE&&expectedSession!=oldSession&&!fastCancel);
  assert(!managedReceive(target,(const uint8_t*)&stale,sizeof(stale)));authorizeManaged();
  ackManaged(1);assert(waiting&&outgoing.type==AUTHORIZE&&finalizeTcp);authorizeManaged();
  ackManaged(6);assert(outgoing.type==INSTALL);ackManaged();authorizeManaged();ackManaged();step();
  assert(!waiting&&managedGameplayAllowed(roster[0].data()));
 }
 else if(test=="finalize_timeout_restores_gameplay"){
  newNode();prepare();authorizeManaged();fastRunning=true;fastAttempted=true;fastPhase=2;step();
  fastRunning=false;fastPhase=3;progress=release.manifest.buttonSize;step();authorizeManaged();ackManaged(6);
  assert(outgoing.type==INSTALL);ackManaged();authorizeManaged();ackManaged(1);
  assert(waiting&&verifyBoot&&outgoing.type==CONFIRM);
  clockMs+=26000;managedLoop(clockMs);
  assert(!waiting&&state==MU_ERROR&&managedGameplayAllowed(roster[0].data())&&matchingButtonCache());
 }
 else if(test=="obsolete_stage_recovery"){
  newNode();prepare();authorizeManaged();
  auto cap=outgoing;cap.type=ACK;cap.request=CONFIRM;cap.status=1;cap.length=1;cap.data[0]=FAST_CAPABILITY;seal(cap);
  assert(managedReceive(target,(const uint8_t*)&cap,sizeof(cap)));managedLoop(clockMs);
  assert(outgoing.type==QUERY_STAGE);ackManaged(6);assert(outgoing.type==ABORT);ackManaged();
  assert(outgoing.type==AUTHORIZE);authorizeManaged();assert(stageChecked);
  ackManaged(6);assert(outgoing.type==INSTALL);ackManaged();authorizeManaged();ackManaged();step();
  assert(!waiting&&managedGameplayAllowed(roster[0].data()));
 }
 else if(test=="fast_offer_validation"){
  newNode();prepare();authorizeManaged();assert(signedNegotiated);
  auto cap=outgoing;cap.type=ACK;cap.request=CONFIRM;cap.status=1;cap.length=1;cap.data[0]=FAST_CAPABILITY;seal(cap);
  assert(managedReceive(target,(const uint8_t*)&cap,sizeof(cap)));managedLoop(clockMs);
  assert(outgoing.type==QUERY_STAGE);ackManaged(1);assert(outgoing.type==CONFIRM);
  cap=outgoing;cap.type=ACK;cap.request=CONFIRM;cap.status=1;cap.length=1;cap.data[0]=FAST_CAPABILITY;seal(cap);
  assert(managedReceive(target,(const uint8_t*)&cap,sizeof(cap)));managedLoop(clockMs);
  // Native fixture cannot create an AP. The same authorized session falls back.
  assert(waiting&&outgoing.type==BEGIN&&preferRadio(target)&&!fastAttempted);
  uint8_t other[6]={2,3,4,5,6,8};assert(!preferRadio(other));
  ackManaged(0);assert(outgoing.type==DATA);
  BrainOta::FastOffer offer;assert(!validFastOffer(offer));strcpy(offer.ssid,"BR-fixture");strcpy(offer.password,"1234567890123456");memset(offer.token,0x42,16);offer.address[0]=192;offer.address[1]=168;offer.address[2]=4;offer.address[3]=1;offer.channel=6;assert(validFastOffer(offer));offer.channel=0;assert(!validFastOffer(offer));offer.channel=6;memset(offer.token,0,16);assert(!validFastOffer(offer));}
 else if(test=="remove_middle_team"){
  core.resizeTeams(6);core.live.phase=0;core.lamp.mode=false;
  strcpy(core.teamNames[2],"Middle");strcpy(core.teamNames[3],"Keep");core.colors[3]=0x123456;core.scores[3]=77;core.attempts[3]=1;
  core.activeMask=0x3f;core.falseStartSeenMask=1u<<3;core.falseStartBlockedMask=1u<<4;
  uint8_t p[20]={0x6e,4,4,2,6};p[17]=1;ControllerCore::checksum(p);
  assert(core.accept(p,20,clockMs));assert(core.teamCount==5&&!strcmp(core.teamNames[2],"Keep")&&core.colors[2]==0x123456&&core.scores[2]==77&&core.attempts[2]==1&&core.scores[5]==0);
  assert(core.activeMask==31&&core.falseStartSeenMask==(1u<<2)&&core.falseStartBlockedMask==(1u<<3));
  assert(core.accept(p,20,clockMs)&&core.teamCount==5);
  p[17]=2;ControllerCore::checksum(p);assert(!core.accept(p,20,clockMs)&&core.teamCount==5);
 }
 else if(test=="remove_guards"){
  core.resizeTeams(32);core.live.phase=2;core.lamp.mode=false;assert(!core.removeTeam(0,32));core.live.phase=0;
  core.activeMask=0x80000001;assert(core.removeTeam(31,32)&&core.teamCount==31&&core.activeMask==1);
  assert(!core.removeTeam(30,32));core.resizeTeams(1);assert(!core.removeTeam(0,1));
 }
 else if(test=="local_wifi_record_full"||test=="local_wifi_corrupt_full"){
  localMetadata();peerBytes.assign(16,0x42);auto lamp=load("lamp.bin");
  const bool corrupt=test=="local_wifi_corrupt_full";
  if(corrupt)lamp[5000]^=1;
  peerBytes.insert(peerBytes.end(),lamp.begin(),lamp.end());
  assert(managedUpload(40,nullptr,0,1)==0);writesLeft=0;finishPhoneWorker();
  const uint8_t expected=corrupt?DE_VERIFY:DE_RECORD;
  assert(state==MU_ERROR&&lastError==expected&&progress==lamp.size());
  assert(!worker&&!verifiedCache&&selected==running&&!ESP.restarted);
  assert((peerReply==std::vector<uint8_t>{0xa5,0,0xa6,expected}));
  uint8_t status[20]={};managedStatus(status);
  assert(status[5]==16+MU_ERROR&&status[7]==expected);
  if(!corrupt){assert(!(status[6]&2));uint8_t role=1;assert(managedUpload(38,&role,1,1)==11);}
 }
 else if(test=="local_wifi_ok"){
  localMetadata();peerBytes.assign(16,0x42);auto lamp=load("lamp.bin");peerBytes.insert(peerBytes.end(),lamp.begin(),lamp.end());
  assert(managedUpload(40,nullptr,0,1)==0&&worker&&managedLocalWifi());finishPhoneWorker();
  assert(!worker&&!managedLocalWifi()&&state==MU_READY&&verifiedCache&&lastError==0&&cache.verify()&&selected==running&&!ESP.restarted);
 }
 else if(test=="local_wifi_ble_disconnect"){
  localMetadata();peerBytes.assign(16,0x42);auto lamp=load("lamp.bin");peerBytes.insert(peerBytes.end(),lamp.begin(),lamp.end());
  assert(managedUpload(40,nullptr,0,1)==0);connected=false;statusSubscribed=false;blePeer.epoch++;managedLoop(clockMs);
  assert(!cancelDownload&&worker);finishPhoneWorker();
  assert(!worker&&state==MU_READY&&cache.verify()&&selected==running);
  assert((peerReply==std::vector<uint8_t>{0xa5,0,0xa6,0}));
 }
 else if(test=="button_cache_ble_disconnect"){
  newNode();localMetadata(true,false,false,2);peerBytes.assign(16,0x42);auto button=load("button.bin");peerBytes.insert(peerBytes.end(),button.begin(),button.end());
  assert(managedUpload(40,nullptr,0,1)==0);connected=false;statusSubscribed=false;blePeer.epoch++;managedLoop(clockMs);
  assert(!cancelDownload);finishPhoneWorker();assert(matchingButtonCache()&&selected==running);
  assert((peerReply==std::vector<uint8_t>{0xa5,0,0xa6,0}));step();assert(!waiting);connected=true;statusSubscribed=true;assert(managedCommand(23)==0);step();assert(waiting);
 }
 else if(test=="local_wifi_midstream_ble_disconnect"){
  localMetadata();peerBytes.assign(16,0x42);auto lamp=load("lamp.bin");peerBytes.insert(peerBytes.end(),lamp.begin(),lamp.end());
  peerReadHook=[](size_t at){if(at>4096){peerReadHook=nullptr;connected=false;statusSubscribed=false;blePeer.epoch++;managedLoop(clockMs);assert(worker&&!cancelDownload);}};
  assert(managedUpload(40,nullptr,0,1)==0);finishPhoneWorker();
  assert(!connected&&!worker&&state==MU_READY&&cache.verify()&&selected==running);
  assert((peerReply==std::vector<uint8_t>{0xa5,0,0xa6,0}));
 }
 else if(test=="local_wifi_midstream_explicit_cancel"){
  localMetadata();peerBytes.assign(16,0x42);auto lamp=load("lamp.bin");peerBytes.insert(peerBytes.end(),lamp.begin(),lamp.end());
  peerReadHook=[](size_t at){if(at>4096){peerReadHook=nullptr;assert(managedCommand(21)==0);}};
  assert(managedUpload(40,nullptr,0,1)==0);finishPhoneWorker();
  assert(!worker&&state==MU_ERROR&&lastError==DE_CANCEL&&cache.status().state==0&&selected==running);
  assert((peerReply==std::vector<uint8_t>{0xa5,0,0xa6,DE_CANCEL}));
 }
 else if(test=="metadata_disconnect_rejected"){
  uint8_t role=1;assert(managedUpload(38,&role,1,1)==0);connected=false;statusSubscribed=false;blePeer.epoch++;managedLoop(clockMs);
  assert(!uploading&&!worker&&lastError==12);
 }
 else if(test=="local_wifi_credit_ok"||test=="local_wifi_credit_low_heap"){
  // Credit client: Hello + token. Every image byte the lamp consumes must have been granted first.
  const bool low=test=="local_wifi_credit_low_heap";if(low){localHeapFreeProbe=4524;localHeapLargestProbe=1908;}
  localMetadata();peerBytes.assign(LocalOtaWire::Hello,LocalOtaWire::Hello+4);peerBytes.insert(peerBytes.end(),16,0x42);
  auto lamp=load("lamp.bin");peerBytes.insert(peerBytes.end(),lamp.begin(),lamp.end());
  static size_t maxOutstanding;maxOutstanding=0;
  peerReadHook=[](size_t at){
    if(at<=20)return;size_t credits=0;for(size_t i=2;i<peerReply.size();i++)if(peerReply[i]==LocalOtaWire::Credit)credits++;
    assert(peerReply.size()>=2&&peerReply[0]==LocalOtaWire::Ready&&peerReply[1]==0);
    const size_t consumed=at-20;assert(consumed<=credits*LocalOtaWire::Block);
    const size_t outstanding=credits-(consumed-1)/LocalOtaWire::Block;if(outstanding>maxOutstanding)maxOutstanding=outstanding;
  };
  assert(managedUpload(40,nullptr,0,1)==0);finishPhoneWorker();peerReadHook=nullptr;
  assert(!worker&&state==MU_READY&&verifiedCache&&lastError==0&&cache.verify()&&selected==running);
  const size_t blocks=LocalOtaWire::blocks(lamp.size());
  assert(peerReply.size()==2+blocks+2&&peerReply[0]==LocalOtaWire::Ready&&peerReply[1]==0);
  for(size_t i=0;i<blocks;i++)assert(peerReply[2+i]==LocalOtaWire::Credit);
  assert(peerReply[2+blocks]==LocalOtaWire::Result&&peerReply[3+blocks]==0);
  assert(maxOutstanding==(low?1u:size_t(LocalOtaWire::MaxWindow)));
  localHeapFreeProbe=localHeapLargestProbe=65536;
 }
 else if(test=="local_wifi_credit_bad_token"){
  localMetadata();peerBytes.assign(LocalOtaWire::Hello,LocalOtaWire::Hello+4);peerBytes.insert(peerBytes.end(),16,0x41);
  auto lamp=load("lamp.bin");peerBytes.insert(peerBytes.end(),lamp.begin(),lamp.end());
  assert(managedUpload(40,nullptr,0,1)==0);finishPhoneWorker();
  assert(lastError==36&&state==MU_ERROR&&!managedLocalWifi()&&cache.status().state==0&&selected==running&&peerReply.empty());
 }
 else if(test=="local_wifi_bad_token"){localMetadata();peerBytes.assign(16,0x41);assert(managedUpload(40,nullptr,0,1)==0);finishPhoneWorker();assert(lastError==36&&state==MU_ERROR&&!managedLocalWifi()&&cache.status().state==0&&selected==running);}
 else if(test=="local_wifi_bad_signature"){localMetadata(false,true);assert(managedUpload(40,nullptr,0,1)==6&&!worker&&lastError==DE_SIGNATURE&&cache.status().state==0);}
 else if(test=="local_wifi_old_release"){localMetadata(true);assert(managedUpload(40,nullptr,0,1)==6&&!worker&&lastError==DE_SEQUENCE);}
 else if(test=="local_wifi_bad_config"){localMetadata(false,false,true);assert(managedUpload(40,nullptr,0,1)==5&&!worker);}
 else if(test=="local_wifi_join_failure"){localMetadata();joinFails=true;assert(managedUpload(40,nullptr,0,1)==0);finishPhoneWorker();assert(lastError==35&&!managedLocalWifi()&&cache.status().state==0&&selected==running);}
 else if(test=="local_wifi_truncated"){localMetadata();peerBytes.assign(16,0x42);peerBytes.resize(2048);assert(managedUpload(40,nullptr,0,1)==0);finishPhoneWorker();assert(lastError==DE_READ&&!managedLocalWifi()&&cache.status().state==0&&selected==running);}
 else if(test=="local_wifi_corruption"){localMetadata();peerBytes.assign(16,0x42);auto lamp=load("lamp.bin");lamp[5000]^=1;peerBytes.insert(peerBytes.end(),lamp.begin(),lamp.end());assert(managedUpload(40,nullptr,0,1)==0);finishPhoneWorker();assert(lastError==DE_VERIFY&&!managedLocalWifi()&&cache.status().state==0&&selected==running);}
 else if(test=="local_wifi_busy_game"){localMetadata();core.lamp.mode=false;core.live.phase=3;assert(managedUpload(40,nullptr,0,1)==11&&!worker&&managedLocalRefusal()==60);}
 else if(test=="generic_game_ota_guards"){
  newNode();prepareCache();assert(!managedBusy()&&managedReserved());
  core.lamp.mode=false;genericActive=true;
  for(uint8_t phase:{uint8_t(0),uint8_t(4),uint8_t(7)}){
   core.live.phase=phase;assert(!localIdle()&&managedSelectButtons(nullptr,2160045)==12);
  }
  genericActive=false;assert(managedSelectButtons(nullptr,2160045)==0);
  genericActive=true;managedLoop(clockMs);assert(!waiting&&managedGameplayAllowed(roster[0].data()));
  // A phone transfer never starts (or even opens metadata) during a generic
  // session whose projected legacy phase appears idle; the cause is named.
  {uint8_t role=1;assert(managedUpload(38,&role,1,1)==11&&!managedBusy()&&!worker);}
  assert(managedLocalRefusal()==60);
  genericActive=false;assert(localIdle());
 }
 else if(test=="generic_game_activation_guard"||test=="generic_game_activation_recheck"){
  auto blob=load("manifest.bin");ApprovedRelease a;memcpy(&a,blob.data(),sizeof(a));auto lamp=load("lamp.bin");
  assert(cache.begin(a,1)&&cache.write(0,lamp.data(),lamp.size())&&cache.finish());verifiedCache=true;state=MU_READY;
  assert(!managedBusy()&&managedReserved());assert(managedCommand(19)==0&&managedBusy());
  genericActive=test=="generic_game_activation_guard";genericStartsAtRecheck=!genericActive;genericChecks=0;
  managedCheckpointBarrier(clockMs);
  assert(genericActive&&!ManagedCheckpoint::held&&selected==running&&!ESP.restarted);
  assert(managedCommit(1)==12&&cache.status().state==1);
  managedCheckpointBarrier(clockMs);assert(!activationPending&&state==MU_READY&&!managedBusy());
 }
 else if(test=="local_wifi_cancel"){localMetadata();assert(managedUpload(40,nullptr,0,1)==0);assert(managedCommand(21)==0);finishPhoneWorker();assert(lastError==DE_CANCEL&&!managedLocalWifi()&&selected==running);}
 else if(test=="nvs_failure_blocks_binding"){uint8_t m[6]={2,3,4,5,6,7};writesLeft=0;assert(!managedNewBinding(m));assert(!BrainRingRuntime::pending(m));}
 else if(test=="checkpoint_preserves_actor_timer"){core.lamp.mode=false;core.live.phase=3;core.live.team=2;core.wonAt=1000;core.answerSeconds=30;core.scores[1]=42;assert(ManagedCheckpoint::capture(clockMs));uint32_t age=clockMs-core.wonAt;core.live.team=0;core.scores[1]=0;assert(ManagedCheckpoint::recover());assert(core.live.team==2&&core.scores[1]==42);clockMs+=20000;assert(ManagedCheckpoint::resume(clockMs));assert(clockMs-core.wonAt==age&&core.live.team==2&&core.scores[1]==42);}
 else if(test=="checkpoint_migrate_2160032"){
  using namespace ManagedCheckpoint;
  fsfiles["/managed-game.bin"]=load("managed-legacy-32.bin");
  core=ControllerCore();assert(recover()&&restored&&core.question==42&&core.live.team==2&&core.scores[1]==32767);
  assert(core.scoreJournal.count==0&&core.scoreJournal.next==1);
  clockMs+=20000;assert(resume(clockMs));assert(core.inputRoundTimed&&core.inputRoundAt==clockMs&&core.press(0,clockMs-1)==-1);
 }
 else if(test=="checkpoint_migrate_pre_journal"){
  using namespace ManagedCheckpoint;
  fsfiles["/managed-game.bin"]=load("managed-legacy-pre.bin");
  core=ControllerCore();assert(recover()&&restored&&core.question==42&&core.live.team==2&&core.scores[1]==32767);
  assert(core.scoreJournal.count==0&&core.scoreJournal.next==1);
  clockMs+=20000;assert(resume(clockMs));assert(core.inputRoundTimed&&core.inputRoundAt==clockMs&&core.press(0,clockMs-1)==-1);
 }
 else if(test=="checkpoint_migrate_2160029"){
  using namespace ManagedCheckpoint;
  fsfiles["/managed-game.bin"]=load("managed-legacy-29.bin");
  core=ControllerCore();assert(recover()&&restored&&core.question==42&&core.live.team==2&&core.scores[1]==32767);
  assert(core.scoreJournal.count==0&&core.scoreJournal.next==1);
  clockMs+=20000;assert(resume(clockMs));assert(core.inputRoundTimed&&core.inputRoundAt==clockMs&&core.press(0,clockMs-1)==-1);
 }
 else if(test=="checkpoint_corruption_holds"){assert(ManagedCheckpoint::capture(clockMs));fsfiles["/managed-game.bin"].back()^=1;assert(ManagedCheckpoint::recover()&&ManagedCheckpoint::held&&!ManagedCheckpoint::resume(clockMs));}
 else if(test=="checkpoint_desktop_import_failure"){using namespace ManagedCheckpoint;assert(capture(clockMs));desktopImportOK=false;assert(recover()&&held&&!restored);assert(!managedBootPrerequisites()&&!resume(clockMs));assert(LittleFS.exists("/managed-game.bin"));}
 else if(test=="checkpoint_local_resume_without_radio_health"){using namespace ManagedCheckpoint;core.live.phase=3;core.live.team=2;core.scores[1]=42;assert(capture(clockMs));core=ControllerCore();initialized=false;held=false;bootHealthy=false;managedLoop(clockMs);assert(!held&&core.live.team==2&&core.scores[1]==42&&!LittleFS.exists("/managed-game.bin"));}
 else if(test=="checkpoint_storage_failure"){fsFail=true;assert(!ManagedCheckpoint::capture(clockMs)&&selected==running);}
 else if(test=="pc_active_rejected"){pcActive=true;assert(managedCommand(19)==12&&selected==running&&!activationPending);}
 else if(test=="concurrent_update_rejected"){uint8_t role=1;assert(managedUpload(38,&role,1,1)==0);assert(managedCommand(19)==11&&!worker);assert(managedUpload(38,&role,1,1)==5);assert(managedUpload(37,nullptr,0,1)==0&&selected==running);}
 else if(test=="two_phase_activation"){
  auto blob=load("manifest.bin");ApprovedRelease a;memcpy(&a,blob.data(),sizeof(a));auto lamp=load("lamp.bin");parts[0].bytes[5000]^=1;
  assert(cache.begin(a,1)&&cache.write(0,lamp.data(),lamp.size())&&cache.finish());verifiedCache=true;state=MU_READY;
  core.lamp.mode=false;core.live.phase=3;core.live.team=2;core.scores[1]=700;core.wonAt=1000;
  assert(managedCommand(19)==0);
  classicDurable=false;managedCheckpointBarrier(clockMs);assert(activationPending&&!ManagedCheckpoint::held&&selected==running);
  classicDurable=true;arenaDurable=false;managedCheckpointBarrier(clockMs);assert(activationPending&&!ManagedCheckpoint::held&&selected==running);
  arenaDurable=true;managedCheckpointBarrier(clockMs);assert(ManagedCheckpoint::held&&state==MU_CHECKPOINTED&&selected==running&&!ESP.restarted);
  const auto token=managedCheckpointToken();assert(managedCommit(token^2)==12&&selected==running);assert(managedCommit(token)==0&&selected!=running&&!ESP.restarted);
  // The loop keeps running until the restart. It must not mistake its own
  // chosen image for an abandoned installation and select the old one again.
  const int chosen=selected;
  for(const unsigned pause:{1u,499u,999u}){clockMs+=pause;managedLoop(clockMs);assert(!ESP.restarted&&cache.status().state==2&&selected==chosen);}
  clockMs+=1;managedLoop(clockMs);assert(ESP.restarted&&selected==chosen);running=selected;initialized=false;rebootAt=0;ManagedCheckpoint::held=false;core=ControllerCore();
  bootHealthy=false;managedLoop(clockMs);assert(ManagedCheckpoint::held&&core.live.team==2&&core.scores[1]==700);bootHealthy=true;managedLoop(clockMs);assert(!ManagedCheckpoint::held&&core.live.team==2&&core.scores[1]==700);assert(managedCommand(20)==0);
 }
 else if(test=="checkpoint_late_restore"){
  // The first read of a paused game fails; the lamp must recover by itself.
  using namespace ManagedCheckpoint;core.live.phase=3;core.live.team=2;core.scores[1]=55;assert(capture(clockMs));
  core=ControllerCore();initialized=false;held=false;desktopImportOK=false;managedLoop(clockMs);
  assert(held&&!restored&&core.scores[1]==0);
  clockMs+=1000;managedLoop(clockMs);desktopImportOK=true;clockMs+=5000;managedLoop(clockMs);
  assert(!held&&core.live.team==2&&core.scores[1]==55&&!LittleFS.exists("/managed-game.bin"));
 }
 else if(test=="slot_switch_accepts_stage"){
  auto blob=load("manifest.bin");ApprovedRelease a;memcpy(&a,blob.data(),sizeof(a));auto lamp=load("lamp.bin");
  assert(cache.begin(a,1)&&cache.write(0,lamp.data(),lamp.size())&&cache.finish());
  running=selected=1;initialized=false;managedLoop(clockMs);
  assert(cache.status().state==0&&selected==1);
  Preferences p;p.begin("br-ota-lamp2",false);assert(p.getUInt("floor",0)==a.manifest.release);
  assert(managedCommand(29)==5&&selected==1&&!rebootAt);
 }
 else if(test=="checkpoint_usb_replacement"||test=="checkpoint_boot_rollback"){
  auto blob=load("manifest.bin");ApprovedRelease a;memcpy(&a,blob.data(),sizeof(a));auto lamp=load("lamp.bin");
  assert(cache.begin(a,1)&&cache.write(0,lamp.data(),lamp.size())&&cache.finish());verifiedCache=true;state=MU_READY;
  core.lamp.mode=false;core.live.phase=3;core.live.team=2;core.scores[1]=123;core.wonAt=1000;
  assert(managedCommand(19)==0);managedCheckpointBarrier(clockMs);assert(managedCommit(managedCheckpointToken())==0);
  if(test=="checkpoint_usb_replacement"){running=selected;parts[running].bytes[5000]^=1;}
  // In both cases the signed target is NOT the running image.
  const int active=running;initialized=false;rebootAt=0;ManagedCheckpoint::held=false;core=ControllerCore();
  bootHealthy=false;managedLoop(clockMs);assert(ManagedCheckpoint::held&&cache.status().state==2);
  bootHealthy=true;managedLoop(clockMs);
  assert(!ManagedCheckpoint::held&&cache.status().state==0&&selected==active&&core.scores[1]==123&&core.live.team==2);
  Preferences p;p.begin("br-ota-lamp2",false);assert(p.getUInt("floor",0)==0);
 }
 else if(test=="checkpoint_interrupted_restart"||test=="checkpoint_phone_vanished"){
  auto blob=load("manifest.bin");ApprovedRelease a;memcpy(&a,blob.data(),sizeof(a));auto lamp=load("lamp.bin");
  assert(cache.begin(a,1)&&cache.write(0,lamp.data(),lamp.size())&&cache.finish());verifiedCache=true;state=MU_READY;
  core.lamp.mode=false;core.live.phase=3;core.live.team=2;core.scores[1]=321;core.wonAt=1000;
  assert(managedCommand(19)==0);managedCheckpointBarrier(clockMs);assert(state==MU_CHECKPOINTED&&ManagedCheckpoint::held);
  const auto token=managedCheckpointToken();
  if(test=="checkpoint_interrupted_restart"){
   // Restart before the final command, with the phone already back.
   initialized=false;ManagedCheckpoint::held=false;verifiedCache=false;core=ControllerCore();connected=true;
   managedLoop(clockMs);
  }else{
   connected=true;for(int i=0;i<60;i++){clockMs+=1000;managedLoop(clockMs);}
   assert(ManagedCheckpoint::held&&state==MU_CHECKPOINTED); // the phone is still deciding
   connected=false;for(int i=0;i<19;i++){clockMs+=1000;managedLoop(clockMs);}
   assert(ManagedCheckpoint::held);
   clockMs+=2000;managedLoop(clockMs);
  }
  assert(!ManagedCheckpoint::held&&core.live.team==2&&core.scores[1]==321&&!LittleFS.exists("/managed-game.bin"));
  // The image stays prepared, nothing is activated and the old token is dead.
  assert(state==MU_READY&&verifiedCache&&cache.status().state==1&&selected==running&&!ESP.restarted);
  assert(managedCommit(token)==12&&selected==running);
  connected=true;assert(managedCommand(19)==0);managedCheckpointBarrier(clockMs);
  assert(state==MU_CHECKPOINTED&&managedCommit(managedCheckpointToken())==0&&selected!=running);
 }
 else if(test=="unknown_layout_rejected"){parts[0].bytes[1100]^=1;assert(!ManagedCheckpoint::compatibleImage(&parts[0],65536));}
 else return 2;
 std::cout<<"PASS actual managed runtime "<<test<<"\n";
}
'''


def run(root, d, include, prelude):
    tree=d/'firmware';common=tree/'WirelessCommon';shutil.copytree(include,common)
    runtime=tree/'BrainRing/src/runtime';runtime.mkdir(parents=True)
    original=root/(root/'source/CURRENT').read_text().strip()/'firmware/BrainRing/src/runtime'
    for p in original.glob('*.h'):shutil.copy2(p,runtime/p.name)
    shutil.copy2(original/'ManagedOta.cpp',runtime/'ManagedOta.cpp')
    (runtime/'ManagedDeployment.h').write_text('#pragma once\n')
    (runtime/'fake_fs.h').write_text(FS);(runtime/'fake_network.h').write_text(NETWORK)
    (runtime/'RuntimeContext.h').write_text(CONTEXT)
    (common/'HTTPClient.h').write_text('#include "fake_network.h"\n');(common/'WiFiClientSecure.h').write_text('#include "fake_network.h"\n')
    # Reuse the actual crypto/flash model and utility queue declarations from
    # the independent native button test, without its main or ButtonOta code.
    prefix=prelude.split('#include "ButtonOta.h"')[0].replace('constexpr uint8_t HOST_ROLE=32;','')
    cpp=d/'managed.cpp';cpp.write_text(prefix+MAIN);binary=d/'managed'
    subprocess.run(['g++','-std=c++17','-DBRAINRING_RELEASE_SEQUENCE=2160045','-Wno-deprecated-declarations','-fsanitize=undefined','-fno-sanitize-recover=all','-I'+str(common),'-I'+str(runtime),str(cpp),'-lcrypto','-o',str(binary)],check=True)
    cases=['existing_not_automatic','missing_reply_queue_keeps_gameplay','new_node','lost_install_ack','legacy_migration','timeout_restores_v3_gameplay','new_node_empty_catalogue','new_node_game_active','legacy_modes_disabled','cache_existing_and_new_nodes','returning_older_node','newer_node_not_downgraded','status_telemetry','cache_wrong_release','independent_button_release','manual_selection_only','cache_wrong_running_image','cache_corruption','cache_persists_offline','fast_offer_validation','fast_tcp_owns_transfer','finalize_timeout_restores_gameplay','obsolete_stage_recovery','nvs_failure_blocks_binding','checkpoint_preserves_actor_timer','checkpoint_migrate_2160032','checkpoint_migrate_2160029','checkpoint_migrate_pre_journal','checkpoint_corruption_holds','checkpoint_desktop_import_failure','checkpoint_local_resume_without_radio_health','checkpoint_storage_failure','pc_active_rejected','concurrent_update_rejected','two_phase_activation','checkpoint_late_restore','slot_switch_accepts_stage','checkpoint_usb_replacement','checkpoint_boot_rollback','unknown_layout_rejected','remove_middle_team','remove_guards','local_wifi_ok','local_wifi_ble_disconnect','button_cache_ble_disconnect','local_wifi_midstream_ble_disconnect','local_wifi_midstream_explicit_cancel','metadata_disconnect_rejected','local_wifi_bad_token','local_wifi_credit_ok','local_wifi_credit_low_heap','local_wifi_credit_bad_token','local_wifi_bad_signature','local_wifi_old_release','local_wifi_bad_config','local_wifi_join_failure','local_wifi_truncated','local_wifi_corruption','local_wifi_busy_game','local_wifi_cancel']
    cases += ['generic_game_ota_guards', 'generic_game_activation_guard', 'generic_game_activation_recheck']
    required=['existing_not_automatic', 'missing_reply_queue_keeps_gameplay', 'new_node', 'lost_install_ack', 'legacy_migration', 'timeout_restores_v3_gameplay', 'new_node_empty_catalogue', 'new_node_game_active', 'legacy_modes_disabled', 'cache_existing_and_new_nodes', 'cache_wrong_release', 'cache_wrong_running_image', 'cache_corruption', 'cache_persists_offline', 'fast_offer_validation', 'nvs_failure_blocks_binding', 'checkpoint_preserves_actor_timer', 'checkpoint_corruption_holds', 'checkpoint_desktop_import_failure', 'checkpoint_local_resume_without_radio_health', 'checkpoint_storage_failure', 'pc_active_rejected', 'concurrent_update_rejected', 'two_phase_activation', 'checkpoint_usb_replacement', 'checkpoint_boot_rollback', 'unknown_layout_rejected', 'remove_middle_team', 'remove_guards', 'local_wifi_ok', 'local_wifi_bad_token', 'local_wifi_credit_ok', 'local_wifi_credit_low_heap', 'local_wifi_credit_bad_token', 'local_wifi_bad_signature', 'local_wifi_old_release', 'local_wifi_bad_config', 'local_wifi_join_failure', 'local_wifi_truncated', 'local_wifi_corruption', 'local_wifi_busy_game', 'local_wifi_cancel', 'generic_game_ota_guards', 'generic_game_activation_guard', 'generic_game_activation_recheck']
    cases += ['checkpoint_interrupted_restart','checkpoint_phone_vanished']
    required += ['checkpoint_interrupted_restart','checkpoint_phone_vanished']
    cases += ['local_wifi_record_full','local_wifi_corrupt_full']
    required += ['local_wifi_record_full','local_wifi_corrupt_full']
    assert set(required)<=set(cases)
    for case in required:subprocess.run([str(binary),case],check=True,cwd=d)
    print('Actual managed runtime/checkpoint, simulated HTTP/flash/NVS, UBSan:',len(required),'passed')
    extras=[case for case in cases if case not in required]
    import os
    if os.environ.get("BR_REQUIRED_ONLY")!="1":
        for case in extras:subprocess.run([str(binary),case],check=True,cwd=d)
        print('Additional managed runtime scenarios:',len(extras),'passed')
