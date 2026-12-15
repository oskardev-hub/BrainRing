#pragma once
#include <stdint.h>
#include "Capacity.h"
#include <stddef.h>
#include <string.h>
#ifndef BRAINRING_RING_ID
#define BRAINRING_RING_ID 0x42523539UL
#endif
namespace BrainRadio {
struct InputEvent { uint8_t id; bool down; uint32_t at; };
enum Type : uint8_t { HELLO = 1, STATE = 2, ACK = 3, BEACON = 4, CLAIM = 5, FEEDBACK = 6, LIGHT_CONFIG = 7, BUTTON_CONFIG = 8 };
struct __attribute__((packed)) Packet {
  uint16_t magic;
  uint8_t version, type;
  uint32_t ring, boot, sequence;
  uint8_t id, down, channel, quiz;
  uint32_t token, color;
  uint8_t phase, flags;
  uint8_t brightness, pressBrightness;
  uint16_t crc;
};
static_assert(sizeof(Packet) == 34, "Radio packet layout changed");
inline uint16_t checksum(const Packet &p) {
  const uint8_t *b = reinterpret_cast<const uint8_t *>(&p);
  uint16_t c = 0xffff;
  for (size_t i = 0; i < offsetof(Packet, crc); ++i) {
    c ^= uint16_t(b[i]) << 8;
    for (int j=0;j<8;++j) c = (c & 0x8000) ? (c << 1) ^ 0x1021 : c << 1;
  }
  return c;
}
inline Packet make(Type type, uint32_t boot, uint32_t seq, uint8_t id, bool down,
                   uint8_t channel, bool quiz = false) {
  Packet p = {0x5242,3,uint8_t(type),BRAINRING_RING_ID,boot,seq,id,uint8_t(down),channel,uint8_t(quiz),0,0,0,0,0,0,0};
  p.crc = checksum(p); return p;
}
inline void seal(Packet &p) { p.crc=checksum(p); }
inline bool decode(const uint8_t *data, int length, Packet &p) {
  if (!data || length != int(sizeof(p))) return false;
  memcpy(&p,data,sizeof(p));
  return p.magic == 0x5242 && p.version == 3 && p.ring == BRAINRING_RING_ID &&
    p.type >= HELLO && p.type <= BUTTON_CONFIG && (p.id <= HOST_ROLE || p.id == 255) && p.down <= 1 &&
    p.channel >= 1 && p.channel <= 13 && p.quiz <= 1 && p.crc == checksum(p);
}
// Optional wake-intent extension. The v3 packet remains exactly 34 bytes.
// Legacy buttons ignore the extra beacon fields and retain their old behavior.
static constexpr uint32_t WAKE_BEACON_MAGIC=0x57514b35UL;
static constexpr uint32_t WAKE_REJECT_TOKEN=0x57524a35UL;
static constexpr uint8_t FIXED_LED_TELEMETRY=2;
static constexpr uint8_t WAKE_STATE_FLAG=4, WAKE_STATE_MARK=0x57;
inline bool wakeBeacon(const Packet&p){return p.type==BEACON&&p.color==WAKE_BEACON_MAGIC;}
inline bool wakeState(const Packet&p){return p.type==STATE&&p.down&&(p.flags&WAKE_STATE_FLAG)&&p.pressBrightness==WAKE_STATE_MARK;}
inline void markWakeState(Packet&p,const Packet&origin){
 p.flags=WAKE_STATE_FLAG;p.pressBrightness=WAKE_STATE_MARK;
 p.token=origin.boot;p.color=origin.sequence;p.phase=origin.phase;p.quiz=origin.quiz;seal(p);
}
inline bool wakeStateMatches(const Packet&p,uint32_t receiverBoot,uint32_t generation,uint8_t phase,bool game){
 return p.token==receiverBoot&&p.color==generation&&p.phase==phase&&p.quiz==uint8_t(game);
}
// New controller advertises a full 16-bit round serial in the unused beacon bytes.
// Team DOWNs carry the controller boot and round observed at physical contact.
inline void markRoundBeacon(Packet&p,uint16_t round){p.down=1;p.brightness=uint8_t(round);p.pressBrightness=uint8_t(round>>8);seal(p);}
inline bool roundBeacon(const Packet&p){return wakeBeacon(p)&&p.down==1;}
inline uint16_t beaconRound(const Packet&p){return uint16_t(p.brightness)|(uint16_t(p.pressBrightness)<<8);}
inline bool roundState(const Packet&p){return p.type==STATE&&p.down&&(p.flags&WAKE_STATE_FLAG)&&p.pressBrightness==0x58;}
inline void markRoundState(Packet&p,const Packet&b){p.flags=WAKE_STATE_FLAG;p.pressBrightness=0x58;p.token=b.boot;p.color=beaconRound(b);p.phase=b.phase;p.quiz=b.quiz;seal(p);}
inline bool roundStateMatches(const Packet&p,uint32_t boot,uint16_t round,bool game){return p.token==boot&&p.color==round&&p.quiz&&game;}
// Optional press age, off unless the lamp asks for it (contract for arbitration
// by contact time instead of radio arrival time):
//  * A lamp that uses it sets BEACON_PRESS_AGE in beacon.id (beacon id is
//    otherwise 0 and ignored by every button release, so old buttons are safe).
//  * A button that saw that beacon when its contact closed puts, in each
//    transmission of a round-state DOWN, brightness = whole milliseconds from
//    its debounced contact to that transmission, clamped to 1..255.
//  * 0 means "not reported": old button, old lamp, or any other packet kind.
//  * Lamp: contact time = arrival time - age. Radio retries keep their place.
static constexpr uint8_t BEACON_PRESS_AGE=1;
inline bool beaconPressAge(const Packet&p){return p.type==BEACON&&(p.id&BEACON_PRESS_AGE);}
inline uint8_t pressAgeByte(uint32_t ms){return ms<1?1:ms>255?255:uint8_t(ms);}
inline uint32_t pressAge(const Packet&p){return roundState(p)&&p.down?p.brightness:0;}
inline bool newer(uint32_t a, uint32_t b) { return int32_t(a-b) > 0; }
// Remember recently retired boots without changing the radio packet or NVS.
// Late packets from an old boot cannot move an established link backwards.
struct RetiredBoots {
  uint32_t values[4]={};uint8_t count=0,next=0;
  bool contains(uint32_t value)const{for(uint8_t i=0;i<count;i++)if(values[i]==value)return true;return false;}
  void remember(uint32_t value){if(contains(value))return;values[next]=value;next=(next+1)%4;if(count<4)++count;}
};
// One sender per slot; a second MAC cannot steal a slot until receiver reboot.
struct Slot {
  bool bound = false, down = false;
  uint8_t mac[6] = {};
  uint32_t boot = 0, sequence = 0, seen = 0;
  bool acceptedDown=false;
  RetiredBoots retired;
  bool hello(const uint8_t *source, const Packet &p, uint32_t now) {
    if (!source||!p.boot||(bound && memcmp(source,mac,6))) return false;
    if(bound&&boot!=p.boot){if(retired.contains(p.boot))return false;retired.remember(boot);}
    // Duplicate HELLO must never erase an accepted press.
    if (!bound || boot != p.boot) {
      memcpy(mac,source,6); boot=p.boot; sequence=0; down=acceptedDown=false; bound=true;
    }
    seen=now; return true;
  }
  // 0 rejected, 1 duplicate/refresh, 2 new edge.
  int state(const uint8_t *source, const Packet &p, uint32_t now, bool neutralAllowed=false) {
    if (!source || !bound || memcmp(source,mac,6) || boot != p.boot) return 0;
    if (p.sequence == sequence) {
      if(bool(p.down)!=acceptedDown){
        // Compatibility with old senders that neutralize a suppressed hold
        // without allocating a new sequence. Only a muted/canceled contact
        // may do this; it is a cancellation, never an actionable UP edge.
        if(!neutralAllowed||p.down)return 0;
        acceptedDown=down=false;
      }
      seen=now;return 1;
    }
    if (!newer(p.sequence, sequence)) return 0;
    sequence=p.sequence; seen=now;acceptedDown=bool(p.down);
    bool changed = down != bool(p.down); down=p.down;
    return changed ? 2 : 1;
  }
  // Consume a rejected press without generating an edge. If the rejection
  // ACK is lost, neither a retry nor an unmarked heartbeat can revive it.
  void rejectPress(const uint8_t*source,const Packet&p,uint32_t now,bool& requireRelease){
    if(!p.down||!bound||p.boot!=boot||!source||memcmp(source,mac,6)||!newer(p.sequence,sequence))return;
    if(state(source,p,now))requireRelease=true;
  }
  bool expire(uint32_t now) {
    if (down && uint32_t(now-seen) > 450) { down=false; return true; }
    return false;
  }
};
}
