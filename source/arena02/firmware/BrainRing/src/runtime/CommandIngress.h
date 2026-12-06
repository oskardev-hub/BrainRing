#pragma once
#include <stdint.h>
#include <stddef.h>
#include <string.h>
#include "BlePeer.h"
namespace CommandIngress {
constexpr unsigned Capacity=8;
struct Frame {uint8_t packet[20];uint32_t epoch;};
inline bool encode(Frame& out,const uint8_t* p,size_t n,uint32_t epoch){
 if(!p||n!=20)return false;
 memcpy(out.packet,p,20);out.epoch=epoch;return true;
}
inline bool auxiliary(uint8_t op){return op==0x6a||op==0x60||op==0x62||op==0x64||op==0x66;}
inline bool allowedWhileHeld(const Frame& f){return f.packet[0]==0x62&&f.packet[2]==0;}
inline bool current(const Frame& f,const BlePeer& peer,bool connected){return connected&&peer.current(f.epoch);}
inline bool classicAction(const Frame &f) { return f.packet[0] == 0x55 && f.packet[2] != 4; }
inline uint16_t sequence(const Frame &f) { return uint16_t(f.packet[17]) | (uint16_t(f.packet[18]) << 8); }

struct ScopedReceipt {
  Frame accepted{};
  bool valid = false;

  bool permits(const Frame &frame, bool scopedPeer, bool atWatermark) const {
    if (!classicAction(frame)) return true;
    if (frame.packet[13] != (scopedPeer ? 1 : 0)) return false;
    if (!scopedPeer || !atWatermark) return true;
    return valid && accepted.epoch == frame.epoch &&
           !memcmp(accepted.packet, frame.packet, sizeof(frame.packet));
  }

  void remember(const Frame &frame) {
    if (classicAction(frame) && frame.packet[13] == 1) {
      accepted = frame;
      valid = true;
    }
  }
};
// Loop-owned lifecycle bookkeeping. GAP callback only publishes the peer/subscription.
struct Session {
 uint32_t epoch=0;bool started=false;
 ScopedReceipt receipt;
 template<class Core,class Enter> void reconcile(Core& core,const BlePeer& peer,bool online,bool subscribed,bool held,Enter enter){
  if(epoch!=peer.epoch){epoch=peer.epoch;started=false;receipt.valid=false;core.lostLink();}
  if(online&&subscribed&&!held&&!started){started=true;enter();}
 }
};
}
