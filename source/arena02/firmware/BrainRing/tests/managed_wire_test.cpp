#include "../src/runtime/ManagedWire.h"
#include <cassert>
#include <cstdio>
#include <fstream>
#include <string>
#include <vector>
using namespace ManagedWire;
int main(int argc,char**argv){
 assert(argc==2);std::ifstream in(argv[1]);std::string line;unsigned count=0;
 assert(crc16((const uint8_t*)"123456789",9)==0x29b1);
 while(in>>line){
  std::vector<uint8_t> b;for(size_t i=0;i<line.size();i+=2)b.push_back(uint8_t(std::stoul(line.substr(i,2),nullptr,16)));
  Discovery d;Mode m;LeaseStatus status;
  if(count==0){assert(Discovery::decode(b.data(),b.size(),d));assert(d.boot==0xf123456789abcdefULL&&!d.features);uint8_t out[DiscoverySize];assert(d.encode(out)&&!memcmp(out,b.data(),b.size()));}
  else if(count<4){assert(Mode::decode(b.data(),b.size(),m));assert(m.request.boot==0xf123456789abcdefULL);uint8_t out[ModeSize];assert(m.encode(out)&&!memcmp(out,b.data(),b.size()));if(count==2)assert(m.request.expected.master==0xfedcba9876543210ULL&&m.request.expected.epoch==0x80000000u&&m.request.nextMaster==0x8000000100000001ULL&&m.sequence==UINT32_MAX);}
  else{
   assert(LeaseStatus::decode(b.data(),b.size(),status));
   assert(status.boot==0xf123456789abcdefULL);
   uint8_t out[LeaseStatusSize];assert(status.encode(out)&&!memcmp(out,b.data(),b.size()));
   if(count==5)assert(status.id.master==0xfedcba9876543210ULL&&status.id.epoch==0x80000000u&&status.state==ManagedLease::State::LinkHold);
   if(count==6)assert(!status.id.master&&status.id.epoch==7);
  }
  for(size_t n=0;n<b.size();n++)assert(!Discovery::decode(b.data(),n,d)&&!Mode::decode(b.data(),n,m)&&!LeaseStatus::decode(b.data(),n,status));
  for(size_t bit=0;bit<b.size()*8;bit++){b[bit/8]^=1u<<(bit%8);assert(!Discovery::decode(b.data(),b.size(),d)&&!Mode::decode(b.data(),b.size(),m)&&!LeaseStatus::decode(b.data(),b.size(),status));b[bit/8]^=1u<<(bit%8);}
  b[1]=3;seal(b.data(),b.size());assert(!Discovery::decode(b.data(),b.size(),d)&&!Mode::decode(b.data(),b.size(),m)&&!LeaseStatus::decode(b.data(),b.size(),status));++count;
 }
 assert(count==9);
 Mode invalid;invalid.request.boot=1;invalid.sequence=1;uint8_t out[ModeSize];assert(!invalid.encode(out));
 LeaseStatus invalidStatus;invalidStatus.boot=1;invalidStatus.state=ManagedLease::State::LinkHold;
 uint8_t statusBytes[LeaseStatusSize];assert(!invalidStatus.encode(statusBytes));
 invalidStatus.state=ManagedLease::State::Autonomous;assert(invalidStatus.encode(statusBytes));
 statusBytes[LeaseStatusStateOffset]=255;seal(statusBytes,sizeof(statusBytes));
 assert(!LeaseStatus::decode(statusBytes,sizeof(statusBytes),invalidStatus));
 puts("PASS independent V2 golden vectors, full unsigned identities, truncation, every single-bit mutation, unknown version and invalid fields");
}
