#pragma once
#include "AutoPairing.h"
#include <initializer_list>
namespace BrainRadio {
inline uint32_t recordCrc(const uint8_t *p,size_t n){uint32_t c=2166136261u;while(n--)c=(c^*p++)*16777619u;return c;}
struct PairingRecord {
  static constexpr size_t SIZE=44;
  static void encode(const AutoPairing &a,uint32_t generation,uint8_t *p){
    memset(p,0,SIZE);p[0]='B';p[1]='R';p[2]=1;p[3]=a.used;
    memcpy(p+4,&generation,4);memcpy(p+8,a.mac,30);
    uint32_t crc=recordCrc(p,40);memcpy(p+40,&crc,4);
  }
  static bool decode(const uint8_t *p,size_t n,AutoPairing &a,uint32_t &generation){
    if(n!=SIZE||p[0]!='B'||p[1]!='R'||p[2]!=1||p[3]>31)return false;
    uint32_t crc;memcpy(&crc,p+40,4);if(crc!=recordCrc(p,40))return false;
    AutoPairing candidate;
    for(int i=0;i<5;++i)if((p[3]&(1<<i))&&!candidate.load(i,p+8+i*6))return false;
    memcpy(&generation,p+4,4);a=candidate;return true;
  }
};
template<class Store> struct PairingJournal {
  Store &store;uint32_t generation=0;int active=0;
  explicit PairingJournal(Store &s):store(s){}
  bool load(AutoPairing &a){
    bool found=false;
    for(const char *key:{"map0","map1"}){
      uint8_t p[PairingRecord::SIZE];AutoPairing next;uint32_t gen;
      if(store.getBytesLength(key)==sizeof(p)&&store.getBytes(key,p,sizeof(p))==sizeof(p)&&PairingRecord::decode(p,sizeof(p),next,gen)&&(!found||int32_t(gen-generation)>0)){
        a=next;generation=gen;active=strcmp(key,"map0")?1:0;found=true;
      }
    }
    return found;
  }
  bool save(const AutoPairing &a){
    uint8_t p[PairingRecord::SIZE];uint32_t gen=generation+1;PairingRecord::encode(a,gen,p);
    // Never overwrite the newest valid replica until another verified copy exists.
    const char *first=active==0?"map1":"map0",*second=active==0?"map0":"map1";
    auto write=[&](const char *key){uint8_t check[PairingRecord::SIZE];return store.putBytes(key,p,sizeof(p))==sizeof(p)&&store.getBytes(key,check,sizeof(check))==sizeof(check)&&!memcmp(p,check,sizeof(p));};
    if(!write(first))return false;
    generation=gen;active=1-active;write(second);return true;
  }
};
inline bool assignManual(AutoPairing &a,int target,const uint8_t *mac){
  if(target<0||target>4||!AutoPairing::valid(mac))return false;
  int old=a.find(mac);if(old>=0)a.clear(old);a.clear(target);return a.load(target,mac);
}
}
