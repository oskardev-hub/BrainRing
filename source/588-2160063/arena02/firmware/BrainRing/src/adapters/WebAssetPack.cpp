#include "WebAssetPack.h"
#include "../runtime/RuntimeContext.h"
#include "../runtime/OriginalRuntime.h"
#include "../runtime/ScenarioRuntime.h"
#include "../runtime/SettingsWork.h"
#include <mbedtls/sha256.h>
#include <atomic>

namespace WebAssetPack {
namespace {
constexpr char Stored[]="/br-web-v1.pack", Temporary[]="/br-web-v1.tmp";
// Layouts and hashes from the shipped 2160051, 2160052 and 2160053 ArenaAssets manifests.
// rank orders them, so a lamp only replaces a cached pack with a newer one.
struct Format {
  size_t size;
  const uint8_t *digest;
  size_t scriptLength, styleLength;
  int rank;
};
constexpr uint8_t Digest51[]={0x44,0x03,0x6a,0x21,0x30,0x7c,0x0e,0x83,0x28,0x21,0x31,0xce,0xdc,0xe4,0x35,0x9e,0x2c,0x7d,0x2e,0x0e,0x81,0xd6,0x28,0x0f,0x07,0xd1,0x61,0x42,0x45,0x1c,0x98,0x06};
constexpr uint8_t Digest52[]={0x5c,0x20,0x45,0xbc,0x7b,0x6e,0x6d,0x58,0xc3,0xed,0xd5,0x69,0xf9,0x4d,0x32,0x36,0x3d,0x0e,0xe4,0xb9,0x28,0x9b,0x15,0x8a,0x0e,0x75,0xea,0x5c,0x19,0x85,0xd2,0x2b};
constexpr uint8_t Digest53[]={0xc6,0xb2,0x97,0xb2,0x67,0x34,0xac,0xf7,0x5e,0xa0,0x48,0xf3,0xfb,0x8e,0xdf,0xde,0x08,0x67,0xb1,0xfa,0x2a,0x8c,0x4a,0x68,0x29,0xdb,0x1d,0x45,0x46,0xcb,0x41,0xc9};
constexpr Format Legacy51{60249,Digest51,24862,7132,1};
constexpr Format Legacy52{60818,Digest52,25406,7157,2};
constexpr Format Legacy53{61116,Digest53,25704,7157,3};
const Format Current{Arena::WebPackBytes,Arena::WebPackDigest,0,0,4};

struct Slot {
  const Format *format;
  const uint8_t *bytes;
};
Slot slots[4]{};  // one per rank: promotion never rewrites a slot another request may read
std::atomic<const Slot *> published{nullptr};
std::atomic<bool> pending{false};
TaskMemory::Buffer staged;
const Format *stagedFormat=nullptr;

const Format *formatFor(size_t len) {
  if(len==Current.size)return &Current;
  if(len==Legacy51.size)return &Legacy51;
  if(len==Legacy53.size)return &Legacy53;
  return len==Legacy52.size?&Legacy52:nullptr;
}

TaskMemory::Buffer allocate(size_t len) {
  return TaskMemory::Buffer(static_cast<char*>(heap_caps_malloc(len,MALLOC_CAP_SPIRAM|MALLOC_CAP_8BIT)));
}

bool expected(const char *bytes,const Format &format) {
  uint8_t digest[32];
  return bytes&&mbedtls_sha256_ret(reinterpret_cast<const uint8_t*>(bytes),format.size,digest,0)==0&&
         !memcmp(digest,format.digest,sizeof digest);
}

bool transfer(File &file,char *data,size_t len,bool writing,bool verify=false) {
  uint8_t block[512];
  for(size_t at=0;at<len;){
    const size_t n=std::min(sizeof block,len-at);
    if(writing){memcpy(block,data+at,n);if(file.write(block,n)!=n)return false;}
    else if(file.read(block,n)!=n)return false;
    else if(verify){if(memcmp(block,data+at,n))return false;}
    else memcpy(data+at,block,n);
    at+=n;
  }
  return true;
}

bool persist(char *bytes,size_t len) {
  if(!quizFilesystemReady())return false;
  File file=LittleFS.open(Temporary,"w");if(!file)return false;
  bool ok=transfer(file,bytes,len,true);file.flush();ok=ok&&file.size()==len;file.close();
  if(ok){file=LittleFS.open(Temporary,"r");ok=file&&file.size()==len&&transfer(file,bytes,len,false,true);file.close();}
  if(ok)ok=LittleFS.rename(Temporary,Stored);
  if(!ok)LittleFS.remove(Temporary);
  return ok;
}

void publish(TaskMemory::Buffer bytes,const Format &format) {
  // Asynchronous responses may still hold the old bytes after promotion.
  Slot &slot=slots[format.rank-1];
  slot={&format,reinterpret_cast<const uint8_t*>(bytes.release())};
  published.store(&slot,std::memory_order_release);
}

bool alreadyServed(const Format &format) {
  const auto *slot=published.load(std::memory_order_acquire);
  return slot&&slot->format->rank>=format.rank;
}
}

bool ready(){return published.load(std::memory_order_acquire)!=nullptr;}
bool busy(){return pending.load(std::memory_order_acquire);}
bool supportsSize(size_t len){return formatFor(len)!=nullptr;}

Content content(const Arena::Asset &asset) {
  if(asset.data)return {asset.data,asset.length};
  const auto *slot=published.load(std::memory_order_acquire);
  if(!slot)return {};
  size_t offset=asset.packOffset,len=asset.length;
  if(slot->format!=&Current){
    // The marker introduced for the embedded single-game UI is absent from
    // all historical packs. Never serve a truncated slice of old JS as gzip.
    if(!strcmp(asset.path,"/arena/og/pack.txt"))return {};
    // Historical packs share this layout; only the og script and style lengths differ.
    if(!strcmp(asset.path,"/arena/scenarios/console.js")){offset=0;len=19689;}
    else if(!strcmp(asset.path,"/arena/scenarios/editor.js")){offset=19689;len=8334;}
    else if(!strcmp(asset.path,"/arena/og")||!strcmp(asset.path,"/arena/og/hall")){offset=28023;len=232;}
    constexpr size_t scriptOffset=28255;
    if(!strcmp(asset.path,"/arena/og/app.js")){offset=scriptOffset;len=slot->format->scriptLength;}
    if(!strcmp(asset.path,"/arena/og/app.css")){offset=scriptOffset+slot->format->scriptLength;len=slot->format->styleLength;}
  }
  return offset<=slot->format->size&&len<=slot->format->size-offset?Content{slot->bytes+offset,len}:Content{};
}

void begin() {
  if(ready()||!quizFilesystemReady())return;
  File file=LittleFS.open(Stored,"r");
  if(!file)return;
  const Format *format=formatFor(file.size());
  if(format){
    auto bytes=allocate(format->size);
    if(bytes&&transfer(file,bytes.get(),format->size,false)&&expected(bytes.get(),*format))publish(std::move(bytes),*format);
  }
  file.close();
}

bool allowed(const char *token,bool marker,OperatorWeb::Peer peer,const char *origin,const char *host) {
  if(!marker)return false;
  if(origin&&*origin){
    const char *scheme=peer.tls?"https://":"http://";const size_t n=strlen(scheme);
    if(!host||!*host||strncmp(origin,scheme,n)||strcmp(origin+n,host))return false;
  }
  return BrainRingRuntime::operatorAuthorizedDevice(token,peer)!=0;
}
int accept(const char *bytes,size_t len) {
  const Format *format=formatFor(len);
  if(!format||!expected(bytes,*format))return 400;
  if(alreadyServed(*format))return 200;
  using namespace BrainRingRuntime;
  if(!lock||xSemaphoreTake(lock,pdMS_TO_TICKS(25))!=pdTRUE)return 409;
  int status=409;
  if(alreadyServed(*format))status=200;
  else if(!busy()&&!desktopActive()&&
          !managedBusy()&&!suiteActive()&&!sharedWorkBusy()&&settingsWorkerAvailable()&&
          core.live.phase!=2&&core.live.phase!=3&&core.live.phase!=6){
    auto copy=allocate(len);
    if(!copy)status=503;
    else {
      memcpy(copy.get(),bytes,len);staged=std::move(copy);stagedFormat=format;
      pending.store(true,std::memory_order_release);
      if(scheduleOriginalWork())status=202;
      else {staged.reset();pending.store(false,std::memory_order_release);}
    }
  }
  xSemaphoreGive(lock);return status;
}
bool work() {
  if(!busy())return false;
  auto bytes=std::move(staged);
  const Format &format=*stagedFormat;
  if(bytes&&persist(bytes.get(),format.size))publish(std::move(bytes),format);
  pending.store(false,std::memory_order_release);
  return true;
}

int statusClient(const char *version,const char *pack) {
  if(!version||strcmp(version,"2"))return 0;
  return pack&&!strcmp(pack,"3")?3:2;
}

size_t statusJson(char *out,size_t n,int client) {
  const auto *slot=published.load(std::memory_order_acquire);
  // 2160051 is the shared asset both older Android versions can provision.
  if(client<2)return snprintf(out,n,"{\"ready\":%s,\"bytes\":%u}",slot?"true":"false",unsigned(Legacy51.size));
  // Android 537 asks with v=2 and carries only the 2160053 pack; newer Android adds p=3.
  const Format &offered=client>=3?Current:Legacy53;
  char hex[65];
  constexpr char digits[]="0123456789abcdef";
  for(size_t i=0;i<32;++i){
    hex[i*2]=digits[offered.digest[i]>>4];
    hex[i*2+1]=digits[offered.digest[i]&15];
  }
  hex[64]=0;
  return snprintf(out,n,"{\"ready\":%s,\"bytes\":%u,\"sha256\":\"%s\"}",
                  slot&&slot->format->rank>=offered.rank?"true":"false",unsigned(offered.size),hex);
}
}
