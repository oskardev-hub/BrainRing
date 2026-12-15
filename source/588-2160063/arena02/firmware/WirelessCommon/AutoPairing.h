#pragma once
#include <stdint.h>
#include <string.h>
namespace BrainRadio {
struct AutoPairing {
  uint8_t mac[5][6] = {};
  uint8_t used = 0;
  static bool valid(const uint8_t *m) {
    uint8_t any=0; for(int i=0;i<6;++i) any|=m[i];
    return any && !(m[0]&1); // unicast hardware addresses only
  }
  int find(const uint8_t *m) const {
    for(int i=0;i<5;++i) if((used&(1<<i)) && !memcmp(mac[i],m,6)) return i;
    return -1;
  }
  bool load(int id,const uint8_t *m) {
    if(id<0 || id>4 || !valid(m) || find(m)>=0) return false;
    memcpy(mac[id],m,6); used|=1<<id; return true;
  }
  // Team firmware asks for 255; host asks for 4. Legacy fixed ids stay supported.
  int claim(const uint8_t *m,uint8_t requested) {
    if(!valid(m) || (requested>4 && requested!=255)) return -1;
    int prior=find(m);
    if(prior>=0) return (prior==4)==(requested==4) ? prior : -1;
    int id=-1;
    if(requested==4) { if(!(used&16)) id=4; }
    else if(requested<4 && !(used&(1<<requested))) id=requested;
    else for(int i=0;i<4;++i) if(!(used&(1<<i))) {id=i;break;}
    if(id>=0) load(id,m);
    return id;
  }
  void clear(int id) {used &= ~(1<<id);memset(mac[id],0,6);}
};
}
