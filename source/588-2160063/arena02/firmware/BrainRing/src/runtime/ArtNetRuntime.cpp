#include "Lighting.h"
#include "RuntimeContext.h"
#include "ArtNetModel.h"
#include "ArtNetRgb.h"
#include <WiFiUdp.h>
namespace BrainRingRuntime {
static ArtNetConfig artConfig;
unsigned artNetFixtureCount(){return artConfig.fixtures;}
static ArtNetOutput artOutput, previousOutput;
static ArtNetObserver artObserver;
static ArtNetRgb artRgb;
static WiFiUDP artUdp;
static bool artBound=false, replyPending=false, artUrgent=false;
static uint8_t replyIndex=255, lastError=0;
static uint32_t txCount=0, lastSend=0, replyEpoch=0;
// One explicit destination. Never scan the LAN or wait for ArtPollReply.
static bool datagram(IPAddress ip,const uint8_t*p,size_t n){if(artUdp.beginPacket(ip,6454)!=1)return false;bool written=artUdp.write(p,n)==n;int sent=artUdp.endPacket();return written&&sent==1;}
std::atomic<bool> artNetEnabled{false};
static bool saveArt(const ArtNetConfig &c) {
  uint8_t b[ArtNetConfig::SIZE], check[ArtNetConfig::SIZE]; c.encode(b);
  Preferences nvs; if(!nvs.begin("brartnet",false)) return false;
  bool ok=nvs.putBytes("config",b,sizeof(b))==sizeof(b) && nvs.getBytes("config",check,sizeof(check))==sizeof(check) && memcmp(b,check,sizeof(b))==0;
  nvs.end(); return ok;
}
void initializeArtNet() {
  uint8_t b[ArtNetConfig::SIZE]; Preferences nvs;
  if(nvs.begin("brartnet",true)) { size_t n=nvs.getBytesLength("config"); if(n==sizeof(b)) { nvs.getBytes("config",b,n); ArtNetConfig::decode(b,n,artConfig); } nvs.end(); }
  artConfig.discovery=false; // Retire ArtPoll; preserve an explicitly saved broadcast mode.
  artNetEnabled=artConfig.enabled;
}
static bool sendArt() {
  if(!artBound) artBound=artUdp.begin(6454);
  if(!artBound) { lastError=1; return false; }
  uint8_t packet[530]; artOutput.packet(packet,artConfig.universe);
  const bool rgbCompatible=artRgb.write(packet + 18, artConfig);
  IPAddress dest(artConfig.target[0],artConfig.target[1],artConfig.target[2],artConfig.target[3]);
  if(artConfig.broadcast) {
    const IPAddress local=WiFi.localIP(),mask=WiFi.subnetMask();
    for(unsigned i=0;i<4;i++)dest[i]=(local[i]&mask[i])|uint8_t(~mask[i]);
  }
  const bool ok=datagram(dest,packet,sizeof(packet));
  if(ok) { txCount++; lastError=rgbCompatible?0:4; } else lastError=2;
  return ok;
}
void artNetEvent(uint8_t id,uint32_t now) { if(id<16 && artConfig.enabled && artConfig.channel[id] && routerTrafficAllowed() && artOutput.push(id,now)) artUrgent=true; }
void processArtNetRequest(const AudioRequest &request,uint32_t now) {
  const uint8_t *p=request.packet; uint8_t sum=0; for(int i=0;i<20;i++) sum^=p[i];
  uint16_t seq=p[17]|uint16_t(p[18])<<8;
  xSemaphoreTake(lock,portMAX_DELAY);
  bool current=blePeer.current(request.epoch), duplicate=core.sequenceValid && seq==core.lastSequence;
  bool ordered=!core.sequenceValid || int16_t(seq-core.lastSequence)>=0;
  bool idle=core.lamp.mode || core.live.phase==0 || core.live.phase==4 || core.live.phase==7;
  xSemaphoreGive(lock);
  if(!current) return;
  bool ok=p[0]==0x64 && p[1]==4 && !sum && ordered;
  uint8_t index=p[2]==2?p[3]:255;
  if(ok && (!duplicate || p[2]==0)) {
    ArtNetConfig next=artConfig;
    switch(p[2]) {
    case 0: index=p[3]; ok=index==255 || index==254 || index<16; break;
    case 1: {
      next.enabled=p[3]; next.discovery=false; next.broadcast=p[12]==1; memcpy(next.target,p+4,4); next.universe=p[8]|uint16_t(p[9])<<8; next.pulseMs=p[10]|uint16_t(p[11])<<8;
      // Art-Net destination changes do not mutate quiz state; apply validated settings live.
      bool sameRoute=next.enabled==artConfig.enabled && next.discovery==artConfig.discovery && next.broadcast==artConfig.broadcast && next.universe==artConfig.universe && !memcmp(next.target,artConfig.target,4);
      if(p[14]==0xa5) next.fixtures=p[13];
      ok=p[3]<=1 && p[12]<=1 && next.valid() && ArtNetRgb::allowsChange(artConfig,next) && saveArt(next);
      if(ok) { if(!sameRoute && artConfig.enabled && routerTrafficAllowed()) { artOutput.clear(); memset(artRgb.data,0,sizeof(artRgb.data)); sendArt(); } artConfig=next; if(!sameRoute) { artOutput.clear();  } artNetEnabled=next.enabled; artUrgent=true; }
      break; }
    case 2:
      index=p[3]; ok=idle && index<16;
      if(ok) { next.channel[index]=p[4]|uint16_t(p[5])<<8; next.value[index]=p[6]; next.hold[index]=p[7]; ok=next.valid() && ArtNetRgb::allowsChange(artConfig,next) && saveArt(next); if(ok) { artConfig=next; artOutput.clear(); } }
      break;
    case 3: // Test uses the saved mapping and never changes scores or game phase.
      ok=idle && p[3]<16 && artConfig.enabled && artConfig.channel[p[3]] && routerTrafficAllowed() && artOutput.push(p[3],now); if(ok)artUrgent=true; break;
    case 4: artOutput.clear(); artUrgent=true; break;
    default: ok=false;
    }
  }
  xSemaphoreTake(lock,portMAX_DELAY);
  if(blePeer.current(request.epoch)) {
    if(ok) { core.lastSequence=seq; core.sequenceValid=true; pendingSequence=seq; pendingAckEpoch=request.epoch; pendingAck=true; replyPending=true; replyIndex=index; replyEpoch=request.epoch; }
    else { rejectedSequence=seq; pendingRejectEpoch=request.epoch; pendingReject=true; }
  }
  xSemaphoreGive(lock);
}
void updateArtNet(const MiniState &frame,bool lamp,uint32_t now,bool maintenance) {
  static bool paused=false;
  if(maintenance&&!paused){
    artOutput.clear();
    artUrgent=true;
  }
  paused=maintenance;
  int event=maintenance?-1:artObserver.observe(frame,lamp);
  if(event>=0) artNetEvent(event,now);
  bool online=routerTrafficAllowed();
  if(!artConfig.enabled || !online) {
    artUrgent=false; artOutput.clear(); if(artBound) { artUdp.stop(); artBound=false;  }
  } else {
    if(!artBound)artBound=artUdp.begin(6454);
    // A game transition is sent immediately. Continuous RGB uses a bounded 40Hz cadence.
    // Keep the previous pulse/queue until the local UDP stack accepts the frame.
    // Drop pending events after a prolonged failure to avoid a burst of old cues.
    if(artUrgent || event>=0 || uint32_t(now-lastSend)>=25) {
      artUrgent=false;
      artOutput.dropStale(now);
      previousOutput=artOutput;
      artOutput.tick(artConfig,now);
      for(unsigned i=0;i<artConfig.fixtures;i++){uint32_t c=Lighting::fixtureColor(i);artRgb.data[i*3]=c>>16;artRgb.data[i*3+1]=c>>8;artRgb.data[i*3+2]=c;}
      lastSend=now;
      if(!sendArt()) artOutput=previousOutput;
    }
  }
  // Responses follow normal ACKs; each read requests one frame so Android can retry.
  bool send=false; uint8_t idx;
  xSemaphoreTake(lock,portMAX_DELAY);
  if(replyPending && connected && blePeer.current(replyEpoch) && !pendingAck && !pendingReject) { send=true; idx=replyIndex; replyPending=false; }
  if(!connected || !blePeer.current(replyEpoch)) replyPending=false;
  xSemaphoreGive(lock);
  if(send) {
    uint8_t b[20]={0x65,4,idx};
    if(idx==255) {
      b[3]=artConfig.enabled; memcpy(b+4,artConfig.target,4); b[8]=artConfig.universe; b[9]=artConfig.universe>>8; b[10]=artConfig.pulseMs; b[11]=artConfig.pulseMs>>8; b[12]=online;
      IPAddress ip=online?WiFi.localIP():IPAddress(0u); for(int i=0;i<4;i++) b[13+i]=ip[i]; b[17]=txCount; b[18]=lastError | (artConfig.broadcast?0x40:0);
    } else if(idx==254) { b[3]=artConfig.fixtures; b[4]=0xa5; b[5]=1; b[6]=50; b[7]=165;
    } else { b[3]=artConfig.channel[idx]; b[4]=artConfig.channel[idx]>>8; b[5]=artConfig.value[idx]; b[6]=artConfig.hold[idx]; }
    ControllerCore::checksum(b);
    if(!notifyFrame(b,20,replyEpoch)){xSemaphoreTake(lock,portMAX_DELAY);if(blePeer.current(replyEpoch))replyPending=true;xSemaphoreGive(lock);}
  }
}
}
