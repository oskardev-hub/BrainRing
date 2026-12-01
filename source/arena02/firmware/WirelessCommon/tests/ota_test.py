from pathlib import Path
import subprocess,sys,tempfile
root=Path(__file__).resolve().parents[2]
common=root/'WirelessCommon'
# Compile production flash writer and production button OTA state machine against
# fault-injectable flash and queue drivers. Hashes use OpenSSL's real SHA256.
stub=r'''
#include <cstdint>
#include <atomic>
#include <cstring>
#include <cstdio>
#include <cassert>
#include <vector>
#include <deque>
#include <map>
#include <functional>
#include <fstream>
#include <iterator>
#include <string>
#include <algorithm>
#include <openssl/sha.h>
#include "Capacity.h"
#include "BatteryLevel.h"
struct { bool visible() const {return false;} } chargeIndicator;
bool radioTxBusy(){return false;}
uint16_t batteryMv=4000;bool modelPlaying=false;bool playing(){return modelPlaying;}void writeButtonLeds(uint32_t){}
using std::size_t;
#define ESP_OK 0
#define pdTRUE 1
#define WIFI_IF_STA 0
#define WIFI_STA 1
#define WIFI_AP_STA 3
#define WIFI_SECOND_CHAN_NONE 0
#define portMAX_DELAY 1
uint32_t clockMs=1000;uint32_t millis(){return clockMs;}void delay(int){}
struct esp_partition_t {uint32_t size=0x1b0000;std::vector<uint8_t>bytes;esp_partition_t():bytes(size,255){}};
esp_partition_t running,spare;const esp_partition_t*selected=&running;bool failWrite=false;int restarts=0,runningReads=0;
using esp_ota_handle_t=int;using esp_err_t=int;
const esp_partition_t*esp_ota_get_running_partition(){return &running;}
const esp_partition_t*esp_ota_get_next_update_partition(void*){return &spare;}
int esp_partition_read(const esp_partition_t*p,uint32_t at,void*d,size_t n){if(p==&running)++runningReads;if(at+n>p->size)return -1;memcpy(d,p->bytes.data()+at,n);return 0;}
int esp_partition_write(const esp_partition_t*p,uint32_t at,const void*d,size_t n){if(failWrite||at+n>p->size)return -1;memcpy(const_cast<esp_partition_t*>(p)->bytes.data()+at,d,n);return 0;}
int esp_partition_erase_range(const esp_partition_t*p,uint32_t at,size_t n){if(at+n>p->size)return -1;memset(const_cast<esp_partition_t*>(p)->bytes.data()+at,255,n);return 0;}
uint32_t writeAt=0;int esp_ota_begin(const esp_partition_t*p,size_t n,int*h){writeAt=0;*h=1;return esp_partition_erase_range(p,0,(n+4095)&~4095u);}
int esp_ota_write(int,const void*d,size_t n){int e=esp_partition_write(&spare,writeAt,d,n);if(!e)writeAt+=n;return e;}
int esp_ota_abort(int){return 0;}int esp_ota_end(int){return spare.bytes[0]==0xe9?0:-1;}
int esp_ota_set_boot_partition(const esp_partition_t*p){selected=p;return 0;}
using mbedtls_sha256_context=SHA256_CTX;
void mbedtls_sha256_init(SHA256_CTX*){}void mbedtls_sha256_free(SHA256_CTX*){}
int mbedtls_sha256_starts_ret(SHA256_CTX*p,int){return SHA256_Init(p)?0:-1;}
int mbedtls_sha256_update_ret(SHA256_CTX*p,const uint8_t*b,size_t n){return SHA256_Update(p,b,n)?0:-1;}
int mbedtls_sha256_finish_ret(SHA256_CTX*p,uint8_t*b){return SHA256_Final(b,p)?0:-1;}
int mbedtls_sha256_ret(const uint8_t*b,size_t n,uint8_t*out,int){SHA256(b,n,out);return 0;}
struct Q {size_t size;std::deque<std::vector<uint8_t>>items;};using QueueHandle_t=Q*;
Q*xQueueCreate(int,size_t n){return new Q{n,{}};}
int xQueueSend(Q*q,const void*p,int){q->items.emplace_back((const uint8_t*)p,(const uint8_t*)p+q->size);return 1;}
int xQueueReceive(Q*q,void*p,int){if(q->items.empty())return 0;memcpy(p,q->items.front().data(),q->size);q->items.pop_front();return 1;}
struct SerialStub {void println(const char*){}}Serial;
struct Esp {void restart(){++restarts;}}ESP;
uint8_t remote[6]={2,1,2,3,4,5};
struct Binding {bool valid=true;uint8_t id=4,mac[6]={2,1,2,3,4,5};}binding;
bool otaBootReady(uint32_t){return true;}
struct BootHealthStub {bool ready=true;}bootHealth;
void suspendGameInput(uint32_t){}
void neopixelWrite(int,int,int,int){}void dropLink(uint32_t,const char*){}
bool peer(const uint8_t*){return true;}
std::vector<uint8_t>lastRadio;int esp_now_send(const uint8_t*,const uint8_t*p,size_t n){lastRadio.assign(p,p+n);return 0;}
'''
stub+='\nint submitRaw(const uint8_t*m,const void*p,size_t n,uint32_t){return esp_now_send(m,(const uint8_t*)p,n); }\n'
button=(root/'WirelessButtons/src/ButtonOta.h').read_text().replace('#pragma once','').replace('#include "OtaFlash.h"','')
main=r'''
using namespace BrainOta;
Packet feed(Packet p){lastRadio.clear();seal(p);assert(ButtonOta::receive(remote,(const uint8_t*)&p,sizeof(p)));ButtonOta::loop(++clockMs);Packet a;if(!decode(lastRadio.data(),lastRadio.size(),a)){fprintf(stderr,"ACK missing op=%u session=%u offset=%u\n",p.type,p.session,p.offset);abort();}return a;}
int main(int argc,char**argv){
 if(argc==3){
  for(int i=1;i<argc;i++){
   std::ifstream file(argv[i],std::ios::binary);
   std::vector<uint8_t> contents((std::istreambuf_iterator<char>(file)),std::istreambuf_iterator<char>());
   assert(contents.size()>=65536&&contents.size()<=spare.size);
   std::copy(contents.begin(),contents.end(),spare.bytes.begin());
   assert(ButtonOta::isButtonImage(&spare,contents.size())==(i==1));
  }
  puts("PASS actual APP images: button accepted, genuine lamp rejected by the button reader");
 }
 std::vector<uint8_t>image(66017);for(size_t i=0;i<image.size();i++)image[i]=(i*31+11)&255;image[0]=0xe9;image[12]=9;image[13]=0;
 const uint8_t descriptor[]={0x32,0x54,0xcd,0xab};memcpy(image.data()+32,descriptor,4);
 const char role[]="BRAINRING_ROLE_BUTTON_S3_V1";memcpy(image.data()+1018,role,sizeof(role));
 uint8_t digest[32];hashBytes(image.data(),image.size(),digest);
 // Inactive-only writes, bounds, incomplete and corrupted image rejection.
 Writer w;assert(!w.begin(spare.size+1,digest));assert(w.begin(image.size(),digest));assert(!w.write(1,image.data(),1));assert(w.write(0,image.data(),100));assert(!w.finish());assert(selected==&running);w.abort();
 assert(w.begin(image.size(),digest));auto bad=image;bad[300]^=1;assert(w.write(0,bad.data(),bad.size()));assert(!w.finish());assert(selected==&running);w.abort();
 assert(w.begin(image.size(),digest));failWrite=true;assert(!w.write(0,image.data(),100));failWrite=false;w.abort();assert(selected==&running);
 ButtonOta::setup();ButtonOta::setSource(remote);Packet begin;begin.type=BEGIN;begin.session=42;begin.total=image.size();memcpy(begin.digest,digest,32);
 // Unpaired sender, corrupt wire packet, and future offset do not write.
 Packet wire=begin;seal(wire);wire.crc^=1;assert(!ButtonOta::receive(remote,(uint8_t*)&wire,sizeof(wire)));
 bootHealth.ready=false;auto busy=feed(begin);assert(busy.status==3&&!ButtonOta::active);bootHealth.ready=true;
 modelPlaying=true;assert(feed(begin).status==4);modelPlaying=false;
 batteryMv=3599;assert(feed(begin).status==4);batteryMv=4000;
 auto a=feed(begin);assert(a.status==0&&a.offset==0&&ButtonOta::active);assert(selected==&running);
 Packet conflicting=begin;conflicting.session++;
 assert(feed(conflicting).status==3&&ButtonOta::transfer.session==begin.session);
 Packet data=begin;data.type=DATA;data.offset=192;data.length=192;memcpy(data.data,image.data()+192,192);a=feed(data);assert(a.offset==0);
 // Loss of an ACK: replay exact same DATA, never write twice.
 for(uint32_t at=0;at<image.size();){data.offset=at;data.length=std::min(size_t(192),image.size()-at);memcpy(data.data,image.data()+at,data.length);a=feed(data);assert(a.offset==at+data.length);auto again=feed(data);assert(again.offset==a.offset);at=a.offset;if(at==192){auto resumed=feed(begin);assert(resumed.offset==192);}}
 Packet end=begin;end.type=END;a=feed(end);assert(a.status==0&&selected==&spare);a=feed(end);assert(a.status==0);
 Packet lateAbort=begin;lateAbort.type=ABORT;seal(lateAbort);
 assert(ButtonOta::receive(remote,(const uint8_t*)&lateAbort,sizeof(lateAbort)));
 ButtonOta::loop(++clockMs);assert(ButtonOta::finished&&selected==&spare);
 clockMs+=501;ButtonOta::loop(clockMs);assert(restarts==1);
 // Simulated reboot: confirm exact running bytes, not just a successful send.
 running.bytes=spare.bytes;selected=&running;ButtonOta::active=false;ButtonOta::finished=false;ButtonOta::rebootAt=0;
 Packet confirm=begin;confirm.type=CONFIRM;clockMs+=3000;a=feed(confirm);assert(a.status==0);
 const int reads=runningReads;
 for(unsigned retry=0;retry<12;retry++)assert(feed(confirm).status==0);
 assert(runningReads==reads);
 a=feed(begin);assert(a.status==2&&!ButtonOta::active);
 running.bytes[100]^=1;clockMs+=3000;a=feed(confirm);assert(a.status==1);
 Packet truncated=confirm;truncated.total=8;assert(feed(truncated).status==1);
 // Explicit cancel aborts the active writer; stale-session ABORT cannot cancel a new transfer.
 begin.session++;a=feed(begin);assert(ButtonOta::active);Packet abort=begin;abort.type=ABORT;a=feed(abort);assert(!ButtonOta::active&&selected==&running);
 begin.session++;a=feed(begin);assert(ButtonOta::active);seal(abort);lastRadio.clear();
 assert(ButtonOta::receive(remote,(const uint8_t*)&abort,sizeof(abort)));
 ButtonOta::loop(++clockMs);assert(ButtonOta::active&&lastRadio.empty());
 // Power interruption / silence leaves current boot selected and retry starts clean.
 begin.session++;a=feed(begin);assert(ButtonOta::active);clockMs+=30001;ButtonOta::loop(clockMs);assert(!ButtonOta::active&&selected==&running);
 uint8_t unknown[6]={3,1,2,3,4,5};seal(begin);ButtonOta::receive(unknown,(uint8_t*)&begin,sizeof(begin));assert(ButtonOta::queue->items.empty());ButtonOta::loop(++clockMs);assert(!ButtonOta::active);
 // Matching checksum alone must not permit an image for the lamp or a FULL/incorrect APP header.
 const auto rejectImage=[&](std::vector<uint8_t> imageBytes){
  Packet invalid=begin;invalid.session+=100;hashBytes(imageBytes.data(),imageBytes.size(),invalid.digest);
  assert(feed(invalid).status==0);
  Packet part=invalid;part.type=DATA;
  for(unsigned at=0;at<imageBytes.size();at+=part.length){
   part.offset=at;part.length=std::min(size_t(192),imageBytes.size()-at);
   memcpy(part.data,imageBytes.data()+at,part.length);
   assert(feed(part).offset==at+part.length);
  }
  invalid.type=END;assert(feed(invalid).status==1);
  assert(selected==&running&&!ButtonOta::active&&!ButtonOta::finished);
 };
 auto wrongRole=image;
 const char lampRole[]="BR_FIRMWARE_ROLE_V2:LAMP";memcpy(wrongRole.data()+2040,lampRole,sizeof(lampRole));
 rejectImage(wrongRole);
 auto invalidHeader=image;invalidHeader[32]=0;rejectImage(invalidHeader);
 // A queued frame becomes ineligible immediately after binding changes.
 Packet oldOwner=begin;oldOwner.session+=1000;seal(oldOwner);
 assert(ButtonOta::receive(remote,(const uint8_t*)&oldOwner,sizeof(oldOwner)));
 binding.mac[0]=4;ButtonOta::loop(++clockMs);assert(!ButtonOta::active);
 binding.mac[0]=2;
 puts("PASS production OTA writer/button: SHA256 corruption, bounds, flash failure, inactive-only writes, incomplete image, duplicate DATA/END/BEGIN, lost ACK, resume, post-reboot confirmation, already-current skip, timeout, outdated binding, conflicting sessions, role and header validation, cached confirmation, wire CRC");
}
'''
with tempfile.TemporaryDirectory() as d:
 p=Path(d);(p/'esp_ota_ops.h').write_text('');(p/'mbedtls').mkdir();(p/'mbedtls/sha256.h').write_text('')
 cpp=p/'ota.cpp';cpp.write_text(stub+'\n#include "OtaFlash.h"\n'+button+main)
 subprocess.run(['g++','-std=c++11','-Wno-deprecated-declarations','-I'+str(p),'-I'+str(common),str(cpp),'-lcrypto','-o',str(p/'ota')],check=True)
 subprocess.run([str(p/'ota'),*sys.argv[1:]],check=True)
