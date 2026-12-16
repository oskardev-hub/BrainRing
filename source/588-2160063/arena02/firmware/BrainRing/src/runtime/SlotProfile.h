#pragma once
#include <stdint.h>
#include <string.h>

// One record per logical slot. Physical pull mode remains MAC-specific.
// Exact wire bytes; no compiler padding or checkpoint layout dependencies.
struct SlotProfile {
  enum { Options=4, Effects=17, Styles=31, End=159, Size=163 };
  uint8_t data[Size]={ 'B','P',1,0 };
  uint32_t checksum() const {
    uint32_t v=~0u;
    for(unsigned i=0;i<End;++i){
      v^=data[i];
      for(int k=0;k<8;++k)v=(v>>1)^(0xedb88320u & (0u-(v&1)));
    }
    return ~v;
  }
  void seal(uint8_t slot){
    data[3]=slot;
    const auto crc=checksum();
    memcpy(data+End,&crc,4);
  }
  bool good(uint8_t slot)const{
    uint32_t crc;
    memcpy(&crc,data+End,4);
    return data[0]=='B'&&data[1]=='P'&&data[2]==1&&data[3]==slot&&crc==checksum();
  }
};
#if defined(ARDUINO) && !defined(BR_NATIVE_LOCAL_FIXTURE)
namespace SlotFiles {
inline void path(char *name,unsigned slot){snprintf(name,24,"/brp%03u.bin",slot);}
inline bool read(const char *name,unsigned slot,SlotProfile &p){
  File file=LittleFS.open(name,"r");
  return file && file.size()==sizeof(p.data) && file.read(p.data,sizeof(p.data))==sizeof(p.data) && p.good(slot);
}
inline bool save(unsigned slot,SlotProfile &p){
  if(!quizFilesystemReady())return false;
  char name[24];path(name,slot);
  p.seal(slot);
  SlotProfile check;
  if(LittleFS.exists(name)&&read(name,slot,check)&&!memcmp(check.data,p.data,sizeof(p.data)))return true;
  const char *tmp="/brp.tmp";
  File f=LittleFS.open(tmp,"w");
  if(!f)return false;
  const auto n=f.write(p.data,sizeof(p.data));f.close();
  if(n!=sizeof(p.data)||!read(tmp,slot,check)||memcmp(check.data,p.data,sizeof(p.data)))return false;
  return LittleFS.rename(tmp,name);
}
}
#endif
