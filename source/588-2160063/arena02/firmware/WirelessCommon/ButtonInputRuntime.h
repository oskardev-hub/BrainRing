#pragma once
#include "RadioProtocol.h"
namespace BrainRadio {
// Only the button loop samples contacts and commits debounced transitions.
class ButtonContact {
public:
 static constexpr uint32_t PressMs=2,ReleaseMs=20;
private:
 bool raw_=false,stable_=false,suppressed_=false;
 uint32_t changed_=0;
public:
 bool raw() const{return raw_;}
 bool stable() const{return stable_;}
 bool downForRadio() const{return stable_&&!suppressed_;}
 bool busy() const{return raw_||stable_;}
 void reset(bool down,uint32_t now){raw_=stable_=suppressed_=down;changed_=now;}
 // Preserve a fresh uncommitted edge when a HELLO ACK arrives.
 void handshake(bool down,uint32_t now){
  if(!down||stable_)reset(down,now);
  else suppressed_=false;
 }
 void suppress(){suppressed_=true;}
 void suppressHeld(){suppressed_=busy();}
 void wakeReplay(bool physical,bool alreadyReleased,uint32_t now){
  raw_=stable_=physical;suppressed_=alreadyReleased&&physical;changed_=now;
 }
 bool sample(bool down,uint32_t now){
  if(down==raw_)return false;raw_=down;changed_=now;return true;
 }
 bool commit(uint32_t now){
  // A press must be fast. A release must be sure: a contact that opens for a
  // moment under a finger would end a host hold (the lamp reads it as "correct")
  // or send a second press.
  if(raw_==stable_||uint32_t(now-changed_)<(raw_?PressMs:ReleaseMs))return false;
  stable_=raw_;if(!stable_)suppressed_=false;return true;
 }
};
struct ButtonEdge {uint32_t sequence,at;bool down;Type type;uint32_t token;Packet roundContext;};
struct ButtonPending {
 Packet p{};uint32_t first=0,last=0;bool active=false,edge=false;
 bool matches(const Packet& ack)const{return active&&ack.type==ACK&&ack.boot==p.boot&&ack.sequence==p.sequence&&ack.down==p.down;}
 static constexpr uint32_t EdgeMs=120;
 static bool tooLate(uint32_t now,uint32_t queued){return uint32_t(now-queued)>=EdgeMs;}
 void start(uint32_t now,uint32_t queued,bool isEdge){
  active=true;edge=isEdge;first=isEdge?queued:now;last=now-HeartbeatRetryMs;
 }
 // An edge is repeated at once. A keep-alive can wait: 32 buttons repeating it
 // every 4 ms would fill the air just when somebody presses.
 static constexpr uint32_t EdgeRetryMs=4,HeartbeatRetryMs=20;
 bool due(uint32_t now)const{return uint32_t(now-last)>=(edge||p.type!=STATE?EdgeRetryMs:HeartbeatRetryMs);}
 bool expired(uint32_t now)const{return active&&uint32_t(now-first)>=(edge?EdgeMs:160u);}
};
class ButtonDelivery {
 ButtonEdge edges_[8];uint8_t head_=0,count_=0;
public:
 static constexpr uint8_t Capacity=8;
 ButtonPending pending;
 unsigned count()const{return count_;}
 bool busy()const{return count_||pending.active;}
 bool edgeBusy()const{return count_||(pending.active&&pending.edge);}
 const ButtonEdge& front()const{return edges_[head_];}
 void pop(){if(count_){head_=(head_+1)%Capacity;--count_;}}
 void reset(){head_=count_=0;pending=ButtonPending();}
 void clearEdges(){head_=count_=0;if(pending.edge)pending.active=false;}
 bool push(const ButtonEdge& e){
  if(count_==Capacity)return false;
  edges_[(head_+count_)%Capacity]=e;++count_;
  if(pending.active&&!pending.edge)pending.active=false;
  return true;
 }
 void expireWake(uint32_t seq){
  if(pending.active&&pending.p.sequence==seq&&wakeState(pending.p))pending.active=false;
  if(count_&&front().type==STATE&&front().sequence==seq)pop();
 }
 bool completeEdge(const Packet& ack){
  if(!pending.matches(ack)||!pending.edge||!count_||front().sequence!=ack.sequence)return false;
  pop();pending.active=false;return true;
 }
};
}
