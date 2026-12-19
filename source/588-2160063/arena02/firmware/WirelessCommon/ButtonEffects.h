#pragma once
#include "ButtonOptions.h"
#include "RadioProtocol.h"

namespace BrainRadio {
// Additive configuration: the original 13-byte sleep/master settings stay intact.
struct ButtonEffects {
  enum Stage : uint8_t { READING=0, WAITING=1, PRESSED=2 };
  static constexpr unsigned SIZE=14;
  bool enabled=false;
  uint8_t p[13]={}; // Three {effect, brightness %, speed %, duration / 100 ms}; mirror.

  void inherit(const ButtonOptions& o) {
    for(unsigned s=0;s<3;s++) {
      p[s*4]=o.p[s==PRESSED?2:1];
      p[s*4+1]=o.p[4]; p[s*4+2]=o.p[5]; p[s*4+3]=o.p[6];
    }
    p[12]=0;
  }
  static bool valid(const uint8_t* b) {
    if(b[0]!=0xe1 || b[13]>1)return false;
    for(unsigned s=0;s<3;s++) {
      const uint8_t* f=b+1+s*4;
      if(f[0]>ButtonOptions::maxEffect || f[1]>100 || f[2]<1 || f[2]>100 || f[3]<1 || f[3]>100)return false;
    }
    return true;
  }
  void encode(uint8_t* b) const { b[0]=0xe1; memcpy(b+1,p,13); }
  bool decode(const uint8_t* b) {
    if(!valid(b))return false;
    memcpy(p,b+1,13);enabled=true;return true;
  }
  template<class Store> bool load(Store& store,const char* key) {
    uint8_t b[SIZE];return store.getBytes(key,b,SIZE)==SIZE && decode(b);
  }
  template<class Store> bool save(Store& store,const char* key) const {
    uint8_t b[SIZE],check[SIZE];encode(b);
    return valid(b) && store.putBytes(key,b,SIZE)==SIZE &&
      store.getBytes(key,check,SIZE)==SIZE && !memcmp(b,check,SIZE);
  }
  ButtonOptions display(const ButtonOptions& o,Stage s) const {
    ButtonOptions result=o;
    if(enabled) {
      result.p[4]=p[s*4+1];result.p[5]=p[s*4+2];result.p[6]=p[s*4+3];
    }
    return result;
  }
  uint8_t effect(Stage s) const { return p[s*4]; }
  uint32_t duration(Stage s) const { return uint32_t(p[s*4+3])*100; }
  bool mirror() const { return enabled && p[12]; }
  uint32_t digest(const ButtonOptions& o) const {
    uint32_t h=o.digest();if(enabled)for(unsigned i=0;i<13;i++)h=(h^p[i])*16777619u;
    return h;
  }
  // Base BUTTON_CONFIG originally left both brightness bytes at zero. Only an
  // explicit marker means "this slot inherits its effects"; an old lamp may
  // send its ordinary base frame just before a custom effect frame.
  static void markInherited(Packet& packet) { packet.brightness=0xe0;packet.pressBrightness=0x1f; }
  static bool inheritsFromBase(const Packet& packet) {
    return packet.type==BUTTON_CONFIG && !packet.flags &&
           packet.brightness==0xe0 && packet.pressBrightness==0x1f;
  }
  void encodePacket(Packet& packet) const {
    uint8_t b[SIZE];encode(b);packet.flags=2;
    memcpy(&packet.sequence,b,4);memcpy(&packet.token,b+4,4);
    memcpy(&packet.color,b+8,4);packet.phase=b[12];packet.brightness=b[13];
  }
  bool decodePacket(const Packet& packet) {
    if(packet.type!=BUTTON_CONFIG || packet.flags!=2)return false;
    uint8_t b[SIZE];memcpy(b,&packet.sequence,4);memcpy(b+4,&packet.token,4);
    memcpy(b+8,&packet.color,4);b[12]=packet.phase;b[13]=packet.brightness;
    return decode(b);
  }
};
}
