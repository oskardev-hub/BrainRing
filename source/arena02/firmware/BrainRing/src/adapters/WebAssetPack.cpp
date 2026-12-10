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
std::atomic<const uint8_t *> published{nullptr};
std::atomic<bool> pending{false};
TaskMemory::Buffer staged;
TaskMemory::Buffer allocate() {
  // No internal-heap fallback for a ~53 kB web pack.
  return TaskMemory::Buffer(static_cast<char*>(heap_caps_malloc(Arena::WebPackBytes,MALLOC_CAP_SPIRAM|MALLOC_CAP_8BIT)));
}
bool expected(const char *bytes,size_t len) {
  if(!bytes||len!=Arena::WebPackBytes)return false;
  uint8_t digest[32];
  return mbedtls_sha256_ret(reinterpret_cast<const uint8_t*>(bytes),len,digest,0)==0&&
         !memcmp(digest,Arena::WebPackDigest,sizeof digest);
}
bool transfer(File &file,char *data,bool writing,bool verify=false) {
  uint8_t block[512];
  for(size_t at=0;at<Arena::WebPackBytes;){
    const size_t n=std::min(sizeof block,Arena::WebPackBytes-at);
    if(writing){memcpy(block,data+at,n);if(file.write(block,n)!=n)return false;}
    else if(file.read(block,n)!=n)return false;
    else if(verify){if(memcmp(block,data+at,n))return false;}
    else memcpy(data+at,block,n);
    at+=n;
  }
  return true;
}
bool persist(char *bytes) {
  if(!quizFilesystemReady())return false;
  File file=LittleFS.open(Temporary,"w");if(!file)return false;
  bool ok=transfer(file,bytes,true);file.flush();ok=ok&&file.size()==Arena::WebPackBytes;file.close();
  if(ok){file=LittleFS.open(Temporary,"r");ok=file&&file.size()==Arena::WebPackBytes&&transfer(file,bytes,false,true);file.close();}
  if(ok)ok=LittleFS.rename(Temporary,Stored);
  if(!ok)LittleFS.remove(Temporary);
  return ok;
}
void publish(TaskMemory::Buffer bytes) {
  // This is immutable for the life of the firmware, including asynchronous
  // HTTP sends using these pointers. Never replace an active pack.
  published.store(reinterpret_cast<const uint8_t*>(bytes.release()),std::memory_order_release);
}
}
bool ready(){return published.load(std::memory_order_acquire)!=nullptr;}
bool busy(){return pending.load(std::memory_order_acquire);}
const uint8_t *data(const Arena::Asset &asset) {
  if(asset.data)return asset.data;
  const auto *bytes=published.load(std::memory_order_acquire);
  return bytes&&asset.packOffset<=Arena::WebPackBytes&&asset.length<=Arena::WebPackBytes-asset.packOffset?bytes+asset.packOffset:nullptr;
}
void begin() {
  if(ready()||!quizFilesystemReady())return;
  File file=LittleFS.open(Stored,"r");if(!file||file.size()!=Arena::WebPackBytes)return;
  auto bytes=allocate();
  if(bytes&&transfer(file,bytes.get(),false)&&expected(bytes.get(),Arena::WebPackBytes))publish(std::move(bytes));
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
  if(!expected(bytes,len))return 400;
  if(ready())return 200;
  using namespace BrainRingRuntime;
  if(!lock||xSemaphoreTake(lock,pdMS_TO_TICKS(25))!=pdTRUE)return 409;
  int status=409;
  if(ready())status=200;
  else if(!busy()&&!desktopActive()&&
          !managedBusy()&&!suiteActive()&&!sharedWorkBusy()&&settingsWorkerAvailable()&&
          core.live.phase!=2&&core.live.phase!=3&&core.live.phase!=6){
    auto copy=allocate();
    if(!copy)status=503;
    else {
      memcpy(copy.get(),bytes,len);staged=std::move(copy);pending.store(true,std::memory_order_release);
      if(scheduleOriginalWork())status=202;
      else {staged.reset();pending.store(false,std::memory_order_release);}
    }
  }
  xSemaphoreGive(lock);return status;
}
bool work() {
  if(!busy())return false;
  auto bytes=std::move(staged);
  if(bytes&&persist(bytes.get()))publish(std::move(bytes));
  pending.store(false,std::memory_order_release);
  return true;
}
size_t statusJson(char *out,size_t n){return snprintf(out,n,"{\"ready\":%s,\"bytes\":%u}",ready()?"true":"false",unsigned(Arena::WebPackBytes));}
}
