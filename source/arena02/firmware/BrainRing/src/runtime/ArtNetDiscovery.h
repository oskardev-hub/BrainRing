#pragma once
#include <cstdint>
#include <cstddef>
#include <cstring>
// Bounded ArtPollReply subscription table. No allocations or advertised-IP trust.
struct ArtNetDiscovery {
 struct Peer{uint8_t ip[4]={},mac[6]={};uint8_t bind=0;uint32_t at=0;bool used=false;} peers[8];
 static bool header(const uint8_t*p,size_t n,uint16_t op){return n>=10&&!memcmp(p,"Art-Net\0",8)&&(p[8]|uint16_t(p[9])<<8)==op;}
 bool receive(const uint8_t*p,size_t n,const uint8_t*source,uint16_t universe,uint32_t now){
  if(!header(p,n,0x2100)||n<207)return false;unsigned ports=(unsigned(p[172])<<8)|p[173];if(ports>4)ports=4;bool match=false;
  for(unsigned i=0;i<ports;i++){unsigned base=((p[18]&127)<<8)|((p[19]&15)<<4);if((p[174+i]&0x40)&&((base|(p[186+i]&15))==universe))match=true;if((p[174+i]&0x80)&&((base|(p[190+i]&15))==universe))match=true;}
  if(!match||source[0]==0||source[0]>=224)return false;
  uint8_t bind=n>211?p[211]:0;bool hasMac=false;for(int i=0;i<6;i++)hasMac|=p[201+i]!=0;
  Peer*slot=nullptr;
  for(auto &v:peers)if(v.used&&(!memcmp(v.ip,source,4)||(hasMac&&v.bind==bind&&!memcmp(v.mac,p+201,6)))){slot=&v;break;}
  if(!slot)for(auto&v:peers)if(!v.used||uint32_t(now-v.at)>10000){slot=&v;break;}
  if(!slot)return false;memcpy(slot->ip,source,4);memcpy(slot->mac,p+201,6);slot->bind=bind;slot->at=now;slot->used=true;return true;
 }
 void expire(uint32_t now){for(auto&v:peers)if(v.used&&uint32_t(now-v.at)>10000)v.used=false;}
 void clear(){for(auto&v:peers)v.used=false;}
};
