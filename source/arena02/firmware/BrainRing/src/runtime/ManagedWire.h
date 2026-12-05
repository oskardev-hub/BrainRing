#pragma once
#include "ManagedLease.h"
// K02: dedicated v2 characteristic, NOT the legacy 20-byte XOR lane.
// Explicit LE encoding, no ABI-dependent struct serialization.
namespace ManagedWire {
using namespace ManagedRegistry;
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
  header(p,ModeOp,ModeSize);p[ModeActionOffset]=uint8_t(request.action);
  ManagedLease::put(p+ModeBootOffset,request.boot,8);
  ManagedLease::put(p+ModeMasterOffset,request.expected.master,8);
  ManagedLease::put(p+ModeEpochOffset,request.expected.epoch,4);
  ManagedLease::put(p+ModeNextMasterOffset,request.nextMaster,8);ManagedLease::put(p+ModeSequenceOffset,sequence,4);seal(p,ModeSize);return true;
 }
 static bool decode(const uint8_t* p,size_t size,Mode& out){
  if(!ManagedWire::valid(p,size,ModeOp,ModeSize-Overhead))return false;
  Mode m;m.request.action=ManagedLease::Action(p[ModeActionOffset]);m.request.boot=ManagedLease::get(p+ModeBootOffset,8);
  m.request.expected.master=ManagedLease::get(p+ModeMasterOffset,8);m.request.expected.epoch=uint32_t(ManagedLease::get(p+ModeEpochOffset,4));
  m.request.nextMaster=ManagedLease::get(p+ModeNextMasterOffset,8);m.sequence=uint32_t(ManagedLease::get(p+ModeSequenceOffset,4));
  if(!m.valid())return false;out=m;return true;
 }
};
// Discovery declares only implemented capabilities. Flags=0 deliberately
// means managed mutations are unavailable until authenticated runtime binding.
struct Discovery {
 uint64_t boot=0;uint32_t features=0;
 bool encode(uint8_t (&p)[DiscoverySize])const{
  if(!boot||features)return false;
  header(p,DiscoveryOp,DiscoverySize);p[DiscoveryMinVersionOffset]=Version;p[DiscoveryMaxVersionOffset]=Version;
  ManagedLease::put(p+DiscoveryBootOffset,boot,8);ManagedLease::put(p+DiscoveryFeaturesOffset,features,4);seal(p,DiscoverySize);return true;
 }
 static bool decode(const uint8_t* p,size_t size,Discovery& out){
  if(!ManagedWire::valid(p,size,DiscoveryOp,DiscoverySize-Overhead)||p[DiscoveryMinVersionOffset]!=Version||p[DiscoveryMaxVersionOffset]!=Version||ManagedLease::get(p+DiscoveryFeaturesOffset,4))return false;
  Discovery d;d.boot=ManagedLease::get(p+DiscoveryBootOffset,8);if(!d.boot)return false;out=d;return true;
 }
};
// Authority-only status, distinct from the future full reconcile snapshot.
// A fault deliberately exposes no previously trusted owner/epoch.
struct LeaseStatus {
 uint64_t boot=0;
 ManagedLease::Identity id;
 ManagedLease::State state=ManagedLease::State::StorageFault;
 bool valid()const{
  using S=ManagedLease::State;
  if(!boot||(id.master&&!id.epoch))return false;
  switch(state){
   case S::Autonomous:return !id.master;
   case S::LinkHold:case S::Running:return id.master!=0;
   case S::StorageFault:return !id.master&&!id.epoch;
   case S::CommitPending:return true;
   default:return false;
  }
 }
 bool encode(uint8_t (&p)[LeaseStatusSize])const{
  if(!valid())return false;
  header(p,LeaseStatusOp,LeaseStatusSize);
  ManagedLease::put(p+LeaseStatusBootOffset,boot,8);
  ManagedLease::put(p+LeaseStatusMasterOffset,id.master,8);
  ManagedLease::put(p+LeaseStatusEpochOffset,id.epoch,4);
  p[LeaseStatusStateOffset]=uint8_t(state);seal(p,LeaseStatusSize);return true;
 }
 static bool decode(const uint8_t* p,size_t n,LeaseStatus& out){
  if(!ManagedWire::valid(p,n,LeaseStatusOp,LeaseStatusSize-Overhead))return false;
  LeaseStatus s;s.boot=ManagedLease::get(p+LeaseStatusBootOffset,8);
  s.id.master=ManagedLease::get(p+LeaseStatusMasterOffset,8);
  s.id.epoch=uint32_t(ManagedLease::get(p+LeaseStatusEpochOffset,4));
  s.state=ManagedLease::State(p[LeaseStatusStateOffset]);
  if(!s.valid())return false;out=s;return true;
 }
};
static_assert(ModeSize<=MinMtu-3,"mode frame exceeds minimum negotiated ATT payload");
static_assert(DiscoverySize<=20,"discovery must work at legacy MTU");
}
