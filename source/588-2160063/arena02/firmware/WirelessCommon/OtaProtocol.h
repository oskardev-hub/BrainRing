#pragma once
#include <stdint.h>
#include <stddef.h>
#include <string.h>
namespace BrainOta {
constexpr uint16_t MAGIC=0x4f42;
enum Type:uint8_t {BEGIN=1,DATA=2,END=3,ACK=4,ABORT=5,CONFIRM=6,AUTHORIZE=7,INSTALL=8,QUERY_STAGE=9,WIFI_OFFER=10};
#pragma pack(push,1)
struct Packet {uint16_t magic=MAGIC;uint8_t version=1,type=0;uint32_t session=0,offset=0,total=0;uint8_t status=0,request=0;uint16_t length=0;uint8_t digest[32]={},data[192]={};uint32_t crc=0;};
struct Header {char magic[8];uint32_t headerSize,lampSize,buttonSize,build;uint8_t lampHash[32],buttonHash[32];uint32_t chip,protocol;uint8_t reserved[32],headerHash[32];};
struct FastOffer {
 char ssid[33]={},password[33]={};uint8_t token[16]={},address[4]={},channel=0;
};
#pragma pack(pop)
constexpr uint8_t FAST_CAPABILITY=0x57;
inline bool validFastOffer(const FastOffer& o){
 const char *s=(const char*)memchr(o.ssid,0,sizeof(o.ssid)),*p=(const char*)memchr(o.password,0,sizeof(o.password));
 uint8_t token=0;for(auto b:o.token)token|=b;
 return s&&p&&s-o.ssid>=1&&p-o.password>=16&&o.channel>=1&&o.channel<=13&&token&&o.address[0]==192&&o.address[1]==168;
}
static_assert(sizeof(FastOffer)<=192,"Fast offer fits control packet");
static_assert(sizeof(Packet)==248,"ESPNOW v1 limit");static_assert(sizeof(Header)==160,"Bundle format");
inline uint32_t checksum(const void*data,size_t n){uint32_t h=2166136261u;auto p=(const uint8_t*)data;while(n--)h=(h^*p++)*16777619u;return h;}
inline void seal(Packet&p){p.crc=checksum(&p,offsetof(Packet,crc));}
inline bool decode(const void*d,size_t n,Packet&p){if(!d||n!=sizeof(p))return false;memcpy(&p,d,n);return p.magic==MAGIC&&p.version==1&&p.type>=BEGIN&&p.type<=WIFI_OFFER&&p.length<=192&&p.crc==checksum(&p,offsetof(Packet,crc));}
inline bool headerShape(const Header&h){return !memcmp(h.magic,"BRUPD001",8)&&h.headerSize==160&&h.chip==9&&h.protocol==1&&h.lampSize>=65536&&h.buttonSize>=65536&&h.lampSize<=0x1b0000&&h.buttonSize<=0x140000;}
// Only cache a completed discard. Repeating the receipt must never discard a new image.
struct AbortReceipt {
 uint32_t epoch=0,session=0,total=0,at=0;uint8_t digest[32]={};
 void remember(const Packet&p,uint32_t source,uint32_t now){
  epoch=source;session=p.session;total=p.total;at=now;memcpy(digest,p.digest,32);
 }
 bool duplicate(const Packet&p,uint32_t source,uint32_t now)const{
  return session&&p.type==ABORT&&source==epoch&&p.session==session&&p.total==total&&
         uint32_t(now-at)<30000&&!memcmp(digest,p.digest,32);
 }
};
struct AuthRecovery {
 uint8_t retries=0;
 bool allow(){if(retries>=3)return false;++retries;return true;}
};
inline bool matches(const Packet&a,const Packet&b){return a.session==b.session&&a.total==b.total&&!memcmp(a.digest,b.digest,32);}
}
