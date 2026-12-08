#pragma once
#include <stdint.h>
struct WiredPull {
 static constexpr uint8_t Off=0, Up=1, Read=14, Write=13, Marker=0xa7;
 static constexpr uint8_t Success=1, Busy=2, Failed=3, Invalid=4;
 static bool valid(uint8_t mode){return mode<=Up;}
 static uint8_t sanitize(uint8_t mode){return valid(mode)?mode:Off;}
 template<class Store,class Apply> static bool change(uint8_t& current,uint8_t next,Store store,Apply apply){
  if(!valid(next))return false;
  if(current==next)return true;
  if(!apply(next)){apply(current);return false;}
  if(!store(next)){apply(current);store(current);return false;}
  current=next;return true;
 }
};
