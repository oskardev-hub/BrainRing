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
// Loop-owned lifecycle bookkeeping. GAP callback only publishes the peer/subscription.
struct Session {
 uint32_t epoch=0;bool started=false;
 template<class Core,class Enter> void reconcile(Core& core,const BlePeer& peer,bool online,bool subscribed,bool held,Enter enter){
  if(epoch!=peer.epoch){epoch=peer.epoch;started=false;core.lostLink();}
  if(online&&subscribed&&!started){started=true;if(!held)enter();}
 }
};
}
