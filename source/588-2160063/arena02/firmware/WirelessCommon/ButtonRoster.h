#pragma once
#include "RadioProtocol.h"
namespace BrainRadio {
struct ButtonRoster {
  static constexpr unsigned CAPACITY=BUTTON_CAPACITY, BYTES=CAPACITY*7;
  uint8_t entries[CAPACITY][7]={}; // MAC, role+1 (zero means empty)
  static bool validMac(const uint8_t *m){uint8_t any=0;for(int i=0;i<6;i++)any|=m[i];return any&&!(m[0]&1);}
  int find(const uint8_t *m)const{for(unsigned i=0;i<CAPACITY;i++)if(entries[i][6]&&!memcmp(entries[i],m,6))return i;return -1;}
  int freeSlot()const{for(unsigned i=0;i<CAPACITY;i++)if(!entries[i][6])return i;return -1;}
  bool bind(unsigned slot,const uint8_t*m,uint8_t role){if(slot>=CAPACITY||role>HOST_ROLE||!validMac(m))return false;int old=find(m);if(old>=0&&unsigned(old)!=slot)memset(entries[old],0,7);memcpy(entries[slot],m,6);entries[slot][6]=role+1;return true;}
  bool decode(const uint8_t *p,size_t n){if(n!=BYTES)return false;ButtonRoster next;memcpy(next.entries,p,n);for(unsigned i=0;i<CAPACITY;i++){auto&e=next.entries[i];if(!e[6])continue;if(e[6]>HOST_ROLE+1||!validMac(e))return false;for(unsigned j=0;j<i;j++)if(next.entries[j][6]&&!memcmp(e,next.entries[j],6))return false;}*this=next;return true;}
};
}
