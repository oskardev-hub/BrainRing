#pragma once
#include "ButtonOptions.h"
#include "RadioProtocol.h"

namespace BrainRadio {
enum GameStage : uint8_t {
  Reading, Open, Queued, Answering, OtherAnswering, Locked, Between,
  Results, Standby, Disconnected, Accepted, Early, Correct, Wrong, Timeout, EarlyLocked, StageCount
};
inline bool oneShot(uint8_t stage){return stage>=Accepted&&stage<=Timeout;}
constexpr uint32_t indicatorRelease = 2160030;
constexpr uint8_t indicatorProfilePacket = 3, indicatorStatePacket = 4;

struct IndicatorStyle {
  // Override, effect, brightness, speed, duration in 100 ms, RGB.
  uint8_t bytes[8] = {};
  bool valid() const {
    return bytes[0]<=1 && (!bytes[0] || (bytes[1]<=ButtonOptions::maxEffect &&
      bytes[2]<=100 && bytes[3]>=1 && bytes[3]<=100 && bytes[4]>=1 && bytes[4]<=100));
  }
  template<class Store> bool save(Store& store,const char* key) const {
    uint8_t check[sizeof(bytes)];
    return valid() && store.putBytes(key,bytes,sizeof(bytes))==sizeof(bytes) &&
      store.getBytes(key,check,sizeof(check))==sizeof(check) && !memcmp(bytes,check,sizeof(bytes));
  }
  template<class Store> void load(Store& store,const char* key) {
    IndicatorStyle next;
    if(store.getBytes(key,next.bytes,sizeof(bytes))==sizeof(bytes)&&next.valid())*this=next;
  }
  void encode(Packet& p,GameStage stage) const {
    p.flags=indicatorProfilePacket;p.phase=stage;
    memcpy(&p.token,bytes,4);memcpy(&p.color,bytes+4,4);
  }
  bool decode(const Packet& p) {
    if(p.phase>=StageCount)return false;
    memcpy(bytes,&p.token,4);memcpy(bytes+4,&p.color,4);
    return valid();
  }
};

struct IndicatorState {
  bool valid=false;
  uint32_t sequence=0, event=0, receivedAt=0, stageAt=0, eventAt=0;
  uint16_t question=0;
  uint8_t stage=Standby,cue=StageCount;
  uint32_t color=0;
  bool receive(const Packet& p,uint32_t now) {
    const uint8_t nextCue=p.pressBrightness;
    const uint16_t nextQuestion=p.brightness|uint16_t(p.down)<<8|uint16_t(p.quiz)<<9|uint16_t(p.color>>24)<<10;
    if((p.phase>Standby&&p.phase!=EarlyLocked) || (!oneShot(nextCue)&&nextCue!=StageCount) ||
       (valid&&!newer(p.sequence,sequence)))return false;
    if(!valid||nextQuestion!=question||stage!=p.phase)stageAt=now;
    if(nextCue==StageCount){if(!valid||nextQuestion!=question)cue=StageCount;}
    else if(!valid||nextQuestion!=question||event!=p.token||cue!=nextCue){cue=nextCue;event=p.token;eventAt=now;}
    valid=true;question=nextQuestion;sequence=p.sequence;stage=p.phase;receivedAt=now;color=p.color&0xffffff;
    return true;
  }
};
}
