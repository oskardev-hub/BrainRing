#pragma once
#include <cstdint>
#include <cstring>
struct WifiConfig {
 bool enabled=false;uint8_t ssidLen=0,passLen=0;char ssid[33]={},password[65]={};
 static constexpr size_t SIZE=104;
 static uint32_t crc(const uint8_t *b,size_t n){uint32_t c=~0u;while(n--){c^=*b++;for(int i=0;i<8;i++)c=c&1?(c>>1)^0xedb88320u:c>>1;}return ~c;}
 bool valid()const{
  if(ssidLen>32||passLen>64||(!ssidLen&&enabled)||ssid[ssidLen]||password[passLen])return false;
  for(int i=0;i<ssidLen;i++)if(!ssid[i])return false;
  for(int i=0;i<passLen;i++)if(!password[i])return false;
  if(passLen>0&&passLen<8)return false;
  if(passLen==64)for(int i=0;i<64;i++)if(!((password[i]>='0'&&password[i]<='9')||(password[i]>='a'&&password[i]<='f')||(password[i]>='A'&&password[i]<='F')))return false;
  return true;
 }
 void encode(uint8_t *b)const{memset(b,0,SIZE);b[0]=1;b[1]=enabled;b[2]=ssidLen;b[3]=passLen;memcpy(b+4,ssid,ssidLen);memcpy(b+36,password,passLen);uint32_t c=crc(b,100);for(int i=0;i<4;i++)b[100+i]=c>>(8*i);}
 static bool decode(const uint8_t*b,size_t n,WifiConfig &out){if(n!=SIZE||b[0]!=1||b[1]>1)return false;uint32_t c=0;for(int i=0;i<4;i++)c|=uint32_t(b[100+i])<<(8*i);if(c!=crc(b,100)||b[2]>32||b[3]>64)return false;WifiConfig w;w.enabled=b[1];w.ssidLen=b[2];w.passLen=b[3];memcpy(w.ssid,b+4,w.ssidLen);memcpy(w.password,b+36,w.passLen);if(!w.valid())return false;out=w;return true;}
};
struct WifiUpload{
 uint8_t bytes[96]={},used=0,total=0,ssidLen=0,passLen=0;bool enabled=false,active=false;uint32_t epoch=0,at=0;
 void abort(){memset(bytes,0,sizeof(bytes));active=false;used=0;}
 bool begin(bool on,uint8_t s,uint8_t p,uint32_t e,uint32_t now){abort();if(s>32||p>64||!s)return false;enabled=on;ssidLen=s;passLen=p;total=s+p;epoch=e;at=now;active=true;return true;}
 bool chunk(uint8_t offset,const uint8_t*p,uint8_t n,uint32_t e,uint32_t now){if(!active||e!=epoch||uint32_t(now-at)>15000||!n||n>12||unsigned(offset)+n>total)return false;if(offset<used)return unsigned(offset)+n<=used&&memcmp(bytes+offset,p,n)==0;if(offset!=used)return false;memcpy(bytes+offset,p,n);used+=n;at=now;return true;}
 bool finish(WifiConfig &w,uint32_t e,uint32_t now){if(!active||epoch!=e||used!=total||uint32_t(now-at)>15000)return false;WifiConfig next;next.enabled=enabled;next.ssidLen=ssidLen;next.passLen=passLen;memcpy(next.ssid,bytes,ssidLen);memcpy(next.password,bytes+ssidLen,passLen);if(!next.valid())return false;w=next;return true;}
};
