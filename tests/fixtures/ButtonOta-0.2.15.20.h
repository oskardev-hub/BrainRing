#pragma once
#include "AppImageGuard.h"
#include "OtaFlash.h"

// Flash, binding reads and ACKs all run in loop(), on the same task as pairing.
namespace ButtonOta {
struct Incoming {
  uint8_t mac[6];
  BrainOta::Packet packet;
};
QueueHandle_t queue=nullptr;
std::atomic<uint32_t> sourceKey{0};
BrainOta::Writer writer;
BrainOta::Packet transfer;
bool active=false,finished=false;
uint32_t touched=0,rebootAt=0;
constexpr uint32_t TIMEOUT_MS=30000;

void setup(){
  queue=xQueueCreate(8,sizeof(Incoming));
  Serial.println("BRAINRING_ROLE_BUTTON_S3_V1");
}

void setSource(const uint8_t* mac){
  sourceKey.store(mac?BrainOta::checksum(mac,6)|1u:0u);
}

bool receive(const uint8_t*mac,const uint8_t*data,int len){
  Incoming incoming;
  if(!BrainOta::decode(data,len,incoming.packet))return false;
  // A fast atomic filter keeps traffic from other controllers out of the
  // queue. The loop compares the full MAC against the current binding.
  if(queue&&incoming.packet.type!=BrainOta::ACK&&sourceKey.load()==(BrainOta::checksum(mac,6)|1u)){
    memcpy(incoming.mac,mac,6);
    xQueueSend(queue,&incoming,0);
  }
  return true;
}

void reply(const Incoming&r,uint8_t status,uint32_t offset){
  BrainOta::Packet ack=r.packet;
  ack.type=BrainOta::ACK;ack.request=r.packet.type;
  ack.status=status;ack.offset=offset;ack.length=0;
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
  writer.abort();
  active=false;
  finished=false;
}

void process(const Incoming& r,uint32_t now){
  using namespace BrainOta;
  const BrainOta::Packet& p=r.packet;
  if(!binding.valid||binding.id>BrainRadio::HOST_ROLE||memcmp(r.mac,binding.mac,6))return;
  const bool same=active&&matches(p,transfer);
  if(finished){
    if(same&&p.type==END)reply(r,0,writer.at);
    return; // A committed boot selection cannot be cancelled by a delayed packet.
  }
  if((p.type==CONFIRM||p.type==BEGIN)&&(!bootHealth.ready||!otaBootReady(now))){
    reply(r,3,0);
    return;
  }
  if(p.type==CONFIRM){
    reply(r,runningMatches(p,now)?0:1,p.total);
    return;
  }
  if(p.type==BEGIN){
    if(playing()||BrainRadio::batteryPercent(batteryMv)<20){
      reply(r,4,0);
      return;
    }
    if(active){
      if(same)touched=now;
      reply(r,same?0:3,same?writer.at:0);
      return;
    }
    if(runningMatches(p,now)){
      reply(r,2,p.total);
      return;
    }
    transfer=p;
    active=writer.begin(p.total,p.digest);
    touched=now;
    if(active){
      pending.active=false;
      head=edgeCount=0;
      suppressHeld=true;
      if(!chargeIndicator.visible())writeButtonLeds(0x000014);
    }
    reply(r,active?0:1,0);
    return;
  }
  if(!same)return;
  touched=now;
  if(p.type==ABORT){
    resetTransfer();
    reply(r,0,0);
  }else if(p.type==DATA){
    if(p.offset==writer.at&&p.length&&!writer.write(p.offset,p.data,p.length)){
      reply(r,1,writer.at);
      return;
    }
    reply(r,0,writer.at);
  }else if(p.type==END){
    finished=writer.at==writer.total&&isButtonImage(writer.part,writer.at)&&writer.finish()&&writer.commit();
    reply(r,finished?0:1,writer.at);
    if(finished)rebootAt=now;
    else resetTransfer();
  }
}

void loop(uint32_t now){
  if(finished&&uint32_t(now-rebootAt)>=500){
    ESP.restart();
    return;
  }
  if(active&&!finished&&uint32_t(now-touched)>=TIMEOUT_MS){
    resetTransfer();
    dropLink(now,"ota_timeout");
  }
  Incoming incoming;
  if(queue&&!txBusy.load()&&xQueueReceive(queue,&incoming,0)==pdTRUE)process(incoming,now);
}
}
