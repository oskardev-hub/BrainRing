#pragma once
#include "ManagedLease.h"
// K02: dedicated v2 characteristic, NOT the legacy 20-byte XOR lane.
// Explicit LE encoding, no ABI-dependent struct serialization.
namespace ManagedWire {
constexpr uint8_t Version=2, ModeOp=0x5a, DiscoveryOp=0x5b;
constexpr unsigned MinMtu=64, MaxPayload=239, Overhead=5;
constexpr unsigned ModeSize=38, DiscoverySize=19;
inline uint16_t crc16(const uint8_t* data,size_t size){
 uint16_t c=0xffff;while(size--){c^=uint16_t(*data++)<<8;for(unsigned i=0;i<8;++i)c=uint16_t((c<<1)^((c&0x8000)?0x1021:0));}return c;
}
inline bool valid(const uint8_t* p,size_t size,uint8_t op,unsigned payload){
 return p&&payload<=MaxPayload&&size==payload+Overhead&&p[0]==op&&p[1]==Version&&p[2]==payload&&
   ManagedLease::get(p+size-2,2)==crc16(p,size-2);
}
inline void header(uint8_t* p,uint8_t op,unsigned size){p[0]=op;p[1]=Version;p[2]=size-Overhead;}
inline void seal(uint8_t* p,unsigned size){ManagedLease::put(p+size-2,crc16(p,size-2),2);}
struct Mode {
 ManagedLease::Request request;
 uint32_t sequence=0;
 bool valid()const{
  const unsigned action=unsigned(request.action);
  return action>=1&&action<=4&&request.boot&&sequence&&
    (!request.expected.master||request.expected.epoch)&&
    ((request.action==ManagedLease::Action::Enter||request.action==ManagedLease::Action::Takeover)==(request.nextMaster!=0));
 }
 bool encode(uint8_t (&p)[ModeSize])const{
  if(!valid())return false;
  header(p,ModeOp,ModeSize);p[3]=uint8_t(request.action);
  ManagedLease::put(p+4,request.boot,8);
  ManagedLease::put(p+12,request.expected.master,8);
  ManagedLease::put(p+20,request.expected.epoch,4);
  ManagedLease::put(p+24,request.nextMaster,8);ManagedLease::put(p+32,sequence,4);seal(p,ModeSize);return true;
 }
 static bool decode(const uint8_t* p,size_t size,Mode& out){
  if(!ManagedWire::valid(p,size,ModeOp,ModeSize-Overhead))return false;
  Mode m;m.request.action=ManagedLease::Action(p[3]);m.request.boot=ManagedLease::get(p+4,8);
  m.request.expected.master=ManagedLease::get(p+12,8);m.request.expected.epoch=uint32_t(ManagedLease::get(p+20,4));
  m.request.nextMaster=ManagedLease::get(p+24,8);m.sequence=uint32_t(ManagedLease::get(p+32,4));
  if(!m.valid())return false;out=m;return true;
 }
};
// Discovery declares only implemented capabilities. Flags=0 deliberately
// means managed mutations are unavailable until authenticated runtime binding.
struct Discovery {
 uint64_t boot=0;uint32_t features=0;
 bool encode(uint8_t (&p)[DiscoverySize])const{
  if(!boot||features)return false;
  header(p,DiscoveryOp,DiscoverySize);p[3]=Version;p[4]=Version;
  ManagedLease::put(p+5,boot,8);ManagedLease::put(p+13,features,4);seal(p,DiscoverySize);return true;
 }
 static bool decode(const uint8_t* p,size_t size,Discovery& out){
  if(!ManagedWire::valid(p,size,DiscoveryOp,DiscoverySize-Overhead)||p[3]!=Version||p[4]!=Version||ManagedLease::get(p+13,4))return false;
  Discovery d;d.boot=ManagedLease::get(p+5,8);if(!d.boot)return false;out=d;return true;
 }
};
static_assert(ModeSize<=MinMtu-3,"mode frame exceeds minimum negotiated ATT payload");
static_assert(DiscoverySize<=20,"discovery must work at legacy MTU");
}
