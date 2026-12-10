#pragma once
#include <iostream>
#include <sstream>
#include <string>
#include <vector>

inline std::string frameHex(const uint8_t* bytes,size_t count) {
  static const char digits[]="0123456789abcdef";
  std::string result;result.reserve(count*2);
  for(size_t i=0;i<count;i++) {result+=digits[bytes[i]>>4];result+=digits[bytes[i]&15];}
  return result;
}
inline int hexDigit(char c) {
  if(c>='0'&&c<='9')return c-'0';
  if(c>='a'&&c<='f')return c-'a'+10;
  if(c>='A'&&c<='F')return c-'A'+10;
  return -1;
}
inline bool parseFrame(const std::string& hex,std::vector<uint8_t>& bytes) {
  if(hex.empty()||hex.size()%2)return false;
  bytes.clear();bytes.reserve(hex.size()/2);
  for(size_t i=0;i<hex.size();i+=2) {
    int high=hexDigit(hex[i]),low=hexDigit(hex[i+1]);
    if(high<0||low<0)return false;
    bytes.push_back(uint8_t((high<<4)|low));
  }
  return true;
}
inline void fixtureMac(unsigned slot,uint8_t (&mac)[6]) {
  const uint8_t prefix[6]={2,1,2,3,4,uint8_t(5+slot)};
  memcpy(mac,prefix,6);
}
