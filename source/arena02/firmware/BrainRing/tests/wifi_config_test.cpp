#include "../src/runtime/WifiConfig.h"
#include "../src/runtime/ArtNetModel.h"
#include <cassert>
#include <cstdio>
int main(){
 WifiConfig w;w.enabled=true;w.ssidLen=8;memcpy(w.ssid,"QuizWiFi",8);w.passLen=8;memcpy(w.password,"test1234",8);assert(w.valid());
 uint8_t b[104];w.encode(b);WifiConfig read;assert(WifiConfig::decode(b,104,read));assert(read.enabled&&!strcmp(read.ssid,"QuizWiFi")&&!strcmp(read.password,"test1234"));
 for(int i=0;i<104;i++){b[i]^=1;WifiConfig unchanged=read;assert(!WifiConfig::decode(b,104,unchanged));assert(!strcmp(unchanged.ssid,"QuizWiFi"));b[i]^=1;}
 WifiUpload upload;assert(upload.begin(true,8,8,10,100));const uint8_t data[]="QuizWiFitest1234";
 assert(!upload.chunk(1,data+1,4,10,101));assert(!upload.chunk(0,data,12,11,101));assert(upload.chunk(0,data,12,10,102));assert(upload.chunk(0,data,12,10,103));
 assert(!upload.chunk(0,(const uint8_t*)"OtherWiFi123",12,10,104));assert(!upload.finish(read,10,105));assert(upload.chunk(12,data+12,4,10,106));assert(upload.finish(read,10,107));assert(!strcmp(read.password,"test1234"));
 assert(!upload.finish(read,11,108));assert(!upload.finish(read,10,16000));upload.abort();for(uint8_t c:upload.bytes)assert(c==0);
 assert(!upload.begin(true,33,8,10,1));assert(!upload.begin(true,1,65,10,1));assert(upload.begin(true,32,64,10,1));
 WifiConfig maximum;maximum.enabled=true;maximum.ssidLen=32;memset(maximum.ssid,'s',32);maximum.passLen=64;memset(maximum.password,'a',64);assert(maximum.valid());maximum.password[2]='z';assert(!maximum.valid());maximum.passLen=7;maximum.password[7]=0;assert(!maximum.valid());
 WifiConfig empty;assert(empty.valid());empty.enabled=true;assert(!empty.valid());w.passLen=0;memset(w.password,0,65);assert(w.valid());
 ArtNetConfig art;assert(!art.discovery&&!art.broadcast);uint8_t a[84];art.encode(a);ArtNetConfig decoded;assert(ArtNetConfig::decode(a,84,decoded)&&!decoded.discovery);a[3]=0;uint32_t h=ArtNetConfig::hash(a,80);for(int i=0;i<4;i++)a[80+i]=h>>(8*i);assert(ArtNetConfig::decode(a,84,decoded)&&!decoded.broadcast); // 3.65 migration remains unicast.
 puts("PASS Wi-Fi CRC corruption, max byte lengths, open/WPA/hex keys, ordered and duplicate chunks, session epochs, timeout, secret wipe, Art-Net legacy migration");
}
