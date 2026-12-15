#pragma once
#include "AppImageGuard.h"
#include "OtaFlash.h"
#include "StagedOta.h"
#include "ReleaseVersion.h"

// Flash, binding reads and ACKs all run in loop(), on the same task as pairing.
namespace ButtonOta {
struct Incoming {
  uint8_t mac[6];
  BrainOta::Packet packet;
  uint32_t sourceEpoch=0;
};
QueueHandle_t queue=nullptr;
std::atomic<uint32_t> sourceKey{0},sourceEpoch{1};
uint8_t currentSource[6]={};bool sourceBound=false;
BrainOta::StagedOta staged;
BrainOta::ApprovedRelease authorization={};
uint16_t authAt=0;uint32_t authSession=0;bool authorized=false;bool onboardingIntent=false;
uint8_t authSource[6]={};
uint32_t authTotal=0;uint8_t authDigest[32]={};
BrainOta::Packet transfer;
BrainOta::AbortReceipt lastAbort;
bool active=false,finished=false;
#if defined(ARDUINO)
BrainOta::FastOffer fastOffer={};
WiFiClient fastClient;uint8_t fastState=0;uint32_t fastAt=0,fastStarted=0,fastConnectAt=0;
void stopFast(){fastClient.stop();WiFi.disconnect(false,false);esp_wifi_set_channel(savedChannel,WIFI_SECOND_CHAN_NONE);memset(&fastOffer,0,sizeof(fastOffer));fastState=0;}
#endif
uint32_t touched=0,rebootAt=0,nextActivationCheck=0;
uint32_t transferEpoch=0;
constexpr uint32_t TIMEOUT_MS=30000;

void setup(){
  queue=xQueueCreate(8,sizeof(Incoming));
  staged.open("br-ota2",BRAINRING_BUTTON_RELEASE,2);
  Serial.println("BRAINRING_ROLE_BUTTON_S3_V1");
}

void setSource(const uint8_t* mac){
  if(sourceBound==bool(mac)&&(!mac||!memcmp(currentSource,mac,6)))return;
  sourceKey.store(0);sourceEpoch.fetch_add(1);
  sourceBound=bool(mac);if(mac)memcpy(currentSource,mac,6);else memset(currentSource,0,6);
  // Retire authorization on a genuine binding change, not a duplicate HELLO.
  authorized=false;authAt=0;authSession=0;
  sourceKey.store(mac?BrainOta::checksum(mac,6)|1u:0u);
}

bool receive(const uint8_t*mac,const uint8_t*data,int len){
  Incoming incoming;incoming.sourceEpoch=sourceEpoch.load();
  if(!BrainOta::decode(data,len,incoming.packet))return false;
  // A fast atomic filter keeps traffic from other controllers out of the
  // queue. The loop compares the full MAC against the current binding.
  if(queue&&incoming.packet.type!=BrainOta::ACK&&sourceKey.load()==(BrainOta::checksum(mac,6)|1u)){
    if(incoming.sourceEpoch!=sourceEpoch.load())return true;
    memcpy(incoming.mac,mac,6);
    xQueueSend(queue,&incoming,0);
  }
  return true;
}

void reply(const Incoming&r,uint8_t status,uint32_t offset){
  BrainOta::Packet ack=r.packet;
  ack.type=BrainOta::ACK;ack.request=r.packet.type;
  ack.status=status;ack.offset=offset;ack.length=0;
#if defined(ARDUINO)
  if(r.packet.type==BrainOta::CONFIRM){ack.length=1;ack.data[0]=BrainOta::FAST_CAPABILITY;}
#endif
  BrainOta::seal(ack);
  if(peer(r.mac))submitRaw(r.mac,&ack,sizeof(ack),millis());
}

bool runningMatches(const BrainOta::Packet& p,uint32_t now){
  static const esp_partition_t* cachedPartition=nullptr;
  static uint32_t cachedSize=0,cachedAt=0;
  static uint8_t cachedDigest[32]={};
  static bool cachedResult=false;
  const auto* partition=esp_ota_get_running_partition();
  if(!partition||p.total<65536||p.total>partition->size)return false;
  if(partition!=cachedPartition||p.total!=cachedSize||memcmp(p.digest,cachedDigest,32)||uint32_t(now-cachedAt)>=3000){
    cachedResult=BrainOta::hashPartition(partition,p.total,p.digest);
    cachedPartition=partition;
    cachedSize=p.total;
    cachedAt=now;
    memcpy(cachedDigest,p.digest,32);
  }
  return cachedResult;
}

bool isButtonImage(const esp_partition_t* partition,uint32_t size){
  if(!partition||size<36||size>partition->size)return false;
  uint8_t block[1024+32];
  BrainRadio::AppImageGuard header;
  bool hasButtonMarker=false;
  constexpr char buttonMarker[]="BRAINRING_ROLE_BUTTON_S3_V1";
  constexpr char rolePrefix[]="BRAINRING_ROLE_";
  constexpr char v2Prefix[]="BR_FIRMWARE_ROLE_V2:";
  constexpr char lampSuffix[]="LAMP_S3_V1";
  constexpr char lampV2Suffix[]="LAMP";
  unsigned tail=0;
  for(uint32_t at=0;at<size;){
    const unsigned count=size-at<1024?size-at:1024;
    if(esp_partition_read(partition,at,block+tail,count)!=ESP_OK)return false;
    if(!header.accept(block+tail,count))return false;
    const unsigned span=tail+count;
    for(unsigned i=0;i<span;i++){
      if(block[i]!='B')continue;
      const unsigned remaining=span-i;
      if(remaining>=sizeof(rolePrefix)+sizeof(lampSuffix)-2&&
         !memcmp(block+i,rolePrefix,sizeof(rolePrefix)-1)&&
         !memcmp(block+i+sizeof(rolePrefix)-1,lampSuffix,sizeof(lampSuffix)-1))return false;
      if(remaining>=sizeof(v2Prefix)+sizeof(lampV2Suffix)-2&&
         !memcmp(block+i,v2Prefix,sizeof(v2Prefix)-1)&&
         !memcmp(block+i+sizeof(v2Prefix)-1,lampV2Suffix,sizeof(lampV2Suffix)-1))return false;
      if(remaining>=sizeof(buttonMarker)-1&&!memcmp(block+i,buttonMarker,sizeof(buttonMarker)-1))
        hasButtonMarker=true;
    }
    tail=span<32?span:32;
    memmove(block,block+span-tail,tail);
    at+=count;
    delay(0);
  }
  return header.ready&&hasButtonMarker;
}

void resetTransfer(){
#if defined(ARDUINO)
  if(fastState)stopFast();
#endif
  staged.discard();active=false;finished=false;
  authorized=false;authAt=0;authSession=0;
}

void process(const Incoming& r,uint32_t now){
  using namespace BrainOta;
  const auto&p=r.packet;
  if(r.sourceEpoch!=sourceEpoch.load()||!binding.valid||binding.id>BrainRadio::HOST_ROLE||memcmp(r.mac,binding.mac,6))return;
  if(finished){
    if(matches(p,transfer)&&p.type==INSTALL)reply(r,0,p.total);
    return;
  }
  if(!active&&!authorized&&lastAbort.duplicate(p,r.sourceEpoch,now)){reply(r,0,0);return;}
  if(p.type==AUTHORIZE){
    if(!bootHealth.ready||!otaBootReady(now) ) {reply(r,3,authAt);return;}
    if(!p.session||p.total<65536||p.total>0x140000||!p.length||p.status>1){reply(r,5,authAt);return;}
    if(p.offset==0&&authSession!=p.session){
      if(active){reply(r,3,0);return;}
      lastAbort.session=0;
      authorization=ApprovedRelease();authAt=0;authorized=false;authSession=p.session;
      memcpy(authSource,r.mac,6);onboardingIntent=p.status==1;authTotal=p.total;memcpy(authDigest,p.digest,32);
    }
    if(authSession!=p.session||memcmp(authSource,r.mac,6)||p.total!=authTotal||memcmp(p.digest,authDigest,32)||p.status!=uint8_t(onboardingIntent)||p.offset>sizeof(authorization)||p.length>sizeof(authorization)-p.offset){reply(r,5,authAt);return;}
    if(p.offset<authAt){
      if(p.offset+p.length<=authAt&&!memcmp(reinterpret_cast<const uint8_t*>(&authorization)+p.offset,p.data,p.length))reply(r,authAt==sizeof(authorization)&&!authorized?5:0,authAt);
      else reply(r,5,authAt);
      return;
    }
    if(p.offset!=authAt){reply(r,5,authAt);return;}
    memcpy(reinterpret_cast<uint8_t*>(&authorization)+authAt,p.data,p.length);authAt+=p.length;touched=now;
    if(authAt==sizeof(authorization)){
      authorized=approvedRelease(authorization)&&authorization.manifest.buttonSize==p.total&&!memcmp(authorization.manifest.buttonHash,p.digest,32);
      if(!authorized){reply(r,5,authAt);return;}
    }
    reply(r,0,authAt);return;
  }
  const bool permit=authorized&&authSession==p.session&&!memcmp(authSource,r.mac,6)&&
    authorization.manifest.buttonSize==p.total&&!memcmp(authorization.manifest.buttonHash,p.digest,32);
  // Manual/legacy updater cannot bypass approval. Bootstrap/test via USB.
  if(!permit){reply(r,5,0);return;}
  if((p.type==CONFIRM||p.type==BEGIN||p.type==INSTALL)&&(!bootHealth.ready||!otaBootReady(now))){reply(r,3,0);return;}
#if defined(ARDUINO)
  if(p.type==WIFI_OFFER){
    if(fastState&&matches(p,transfer)){reply(r,0,staged.offset());return;}
    if(p.length!=sizeof(BrainOta::FastOffer)||active||staged.status().state||criticalBattery||BrainRadio::batteryPercent(batteryMv)<20||(!onboardingIntent&&(playing()||activeQuestion()))){reply(r,4,0);return;}
    BrainOta::FastOffer offer;memcpy(&offer,p.data,sizeof(offer));if(!BrainOta::validFastOffer(offer)){reply(r,5,0);return;}
    transfer=p;transferEpoch=r.sourceEpoch;active=staged.begin(authorization,2);if(!active){reply(r,1,0);return;}
    fastOffer=offer;fastState=1;fastAt=fastStarted=touched=millis();
    Serial.printf("BR BUTTON OTA begin wifi total=%lu\n",(unsigned long)p.total);suspendGameInput(millis());if(!chargeIndicator.visible())writeButtonLeds(0x000014);reply(r,0,0);return;
  }
  if(fastState&&p.type==CONFIRM){reply(r,3,staged.offset());return;}
  if(fastState&&p.type!=ABORT){reply(r,3,staged.offset());return;}
#endif
  if(p.type==CONFIRM){reply(r,runningMatches(p,now)?0:(staged.status().state==1&&sameRelease(staged.status().approval,authorization)?6:1),p.total);return;}
  if(p.type==QUERY_STAGE){reply(r,staged.status().state==1?6:1,staged.offset());return;}
  if(p.type==BEGIN){
    if((!onboardingIntent&&(playing()||activeQuestion()))||criticalBattery||BrainRadio::batteryPercent(batteryMv)<20){reply(r,4,0);return;}
    if(active){reply(r,matches(p,transfer)?0:3,matches(p,transfer)?staged.offset():0);return;}
    if(runningMatches(p,now)){reply(r,2,p.total);return;}
    if(staged.status().state){
      if(staged.status().state==1&&sameRelease(staged.status().approval,authorization)){transfer=p;reply(r,6,p.total);return;}
      reply(r,3,0);return;
    }
    transfer=p;transferEpoch=r.sourceEpoch;active=staged.begin(authorization,2);touched=millis();
    if(active){suspendGameInput(millis());if(!chargeIndicator.visible())writeButtonLeds(0x000014);
#if defined(ARDUINO)
      Serial.printf("BR BUTTON OTA begin espnow total=%lu\n",(unsigned long)p.total);
#endif
    }
    reply(r,active?0:1,0);return;
  }
  if(p.type==INSTALL){
    if((!onboardingIntent&&(playing()||activeQuestion()))||criticalBattery||BrainRadio::batteryPercent(batteryMv)<20||!sameRelease(staged.status().approval,authorization)){reply(r,4,0);return;}
    // Only this explicit operation selects boot; END merely stages the image.
    finished=staged.activate(2);active=finished;transfer=p;if(finished)suspendGameInput(now);
#if defined(ARDUINO)
    Serial.printf("BR BUTTON OTA activate=%u release=%lu\n",unsigned(finished),(unsigned long)authorization.manifest.release);
#endif
    reply(r,finished?0:1,p.total);if(finished)rebootAt=now;return;
  }
  if(p.type==ABORT){
#if defined(ARDUINO)
    if(fastState)stopFast();
#endif
    const bool ok=staged.discard();active=false;
    if(ok)lastAbort.remember(p,r.sourceEpoch,now);
    reply(r,ok?0:1,0);authorized=false;authAt=0;authSession=0;return;}
  if(p.type==END&&!active&&staged.status().state==1&&sameRelease(staged.status().approval,authorization)){reply(r,0,p.total);return;}
  if(!active||!matches(p,transfer))return;
  touched=now;
  if(p.type==DATA){
    const auto offset=staged.offset();
    if(p.offset==offset&&p.length&&!staged.write(p.offset,p.data,p.length)){reply(r,1,offset);return;}
    reply(r,0,staged.offset());
  }else if(p.type==END){
    const auto n=staged.offset();
    const bool ok=staged.finish();
#if defined(ARDUINO)
    Serial.printf("BR BUTTON OTA espnow verified=%u bytes=%lu\n",unsigned(ok),(unsigned long)n);
#endif
    reply(r,ok?0:1,n);
    active=false;if(!ok)resetTransfer();
  }
}

#if defined(ARDUINO)
void pollFast(uint32_t now){
  if(!fastState)return;
  if(criticalBattery||BrainRadio::batteryPercent(batteryMv)<20||uint32_t(now-fastStarted)>120000||uint32_t(now-touched)>30000){resetTransfer();return;}
  if(fastState==1){
    if(uint32_t(now-fastAt)<180||radioTxBusy())return; // allow the ESPNOW ACK to leave first
    WiFi.persistent(false);WiFi.setAutoReconnect(false);
    WiFi.begin(fastOffer.ssid,fastOffer.password,fastOffer.channel);
    fastState=2;fastAt=now;fastConnectAt=now;return;
  }
  if(fastState==2){
    if(WiFi.status()!=WL_CONNECTED){if(uint32_t(now-fastAt)>20000)resetTransfer();return;}
    if(int32_t(now-fastConnectAt)<0)return;fastConnectAt=now+500;
    IPAddress ip(fastOffer.address[0],fastOffer.address[1],fastOffer.address[2],fastOffer.address[3]);
    if(!fastClient.connect(ip,48744,350)){if(uint32_t(now-fastAt)>25000)resetTransfer();return;}
    if(fastClient.write(fastOffer.token,16)!=16){resetTransfer();return;}
    fastState=3;touched=now;return;
  }
  if(fastState==3){
    uint8_t block[1024];int available=fastClient.available();
    if(available>0){
      unsigned n=std::min<uint32_t>(sizeof(block),std::min<uint32_t>(available,transfer.total-staged.offset()));
      int count=fastClient.read(block,n);
      if(count<=0||!staged.write(staged.offset(),block,count)){resetTransfer();return;}
      touched=now;
    }
    if(staged.offset()==transfer.total){
      bool ok=staged.finish();if(ok){uint8_t ack=0xAC;fastClient.write(&ack,1);fastClient.flush();delay(30);}
      stopFast();active=false;touched=millis();if(!ok)resetTransfer();return;
    }
    if(!fastClient.connected()&&!fastClient.available())resetTransfer();
  }
}
#endif

void loop(uint32_t now){
  if(finished&&uint32_t(now-rebootAt)>=500){ESP.restart();return;}
  if(active&&!finished&&transferEpoch!=sourceEpoch.load()){resetTransfer();return;}
  // Reconcile only after boot, never while this process awaits its explicit
  // INSTALL restart. A different USB/rollback image retires the obsolete
  // transaction without advancing the signed floor. Unreadable flash or NVS
  // leaves the record intact; bounded retry avoids hashing every input tick.
  if(!finished&&bootHealth.ready&&staged.status().state==2&&
      (!nextActivationCheck||int32_t(now-nextActivationCheck)>=0)){
    nextActivationCheck=now+5000;
    staged.reconcileActivation(true,2);
  }
#if defined(ARDUINO)
  if(fastState){pollFast(now);now=millis();}
#endif
  if(active&&!finished&&uint32_t(now-touched)>=TIMEOUT_MS){resetTransfer();}
  if(!active&&authSession&&uint32_t(now-touched)>=TIMEOUT_MS){authorized=false;authAt=0;authSession=0;}
  Incoming incoming;
  if(queue&&!radioTxBusy()&&xQueueReceive(queue,&incoming,0)==pdTRUE)process(incoming,now);
}
}
