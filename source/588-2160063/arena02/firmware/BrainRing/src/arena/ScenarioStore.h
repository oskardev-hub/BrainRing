#pragma once
#include "ScenarioPackage.h"
#include "../runtime/TaskMemory.h"
#include "../runtime/SettingsRecord.h"
#include <vector>

namespace Scenario {
// Only the adapter touches a filesystem. Writes must flush and close before
// returning true; replace() must be an atomic rename on the same filesystem.
// The caller serializes file operations independently of the game mutex.
struct Files {
  virtual ~Files()=default;
  virtual size_t size(const std::string &path)=0;
  virtual bool exists(const std::string &path){return size(path)!=SIZE_MAX;}
  virtual bool read(const std::string &path,size_t offset,void *out,size_t bytes)=0;
  virtual bool write(const std::string &path,const void *data,size_t bytes,bool append=false)=0;
  virtual bool replace(const std::string &from,const std::string &to)=0;
  virtual bool truncate(const std::string &path,size_t size)=0;
  virtual bool remove(const std::string &path)=0;
  virtual std::vector<std::string> list(const std::string &prefix)=0;
  virtual size_t free()=0;
  // Optional independent replica for the two fixed session paths. Other files
  // have no NVS replica. This keeps small Classic sessions redundant as before.
  virtual bool readReplica(const std::string &,void *,size_t){return false;}
  virtual bool writeReplica(const std::string &,const void *,size_t){return false;}
  virtual bool hasReplica(const std::string &){return false;}
};
constexpr size_t Missing=SIZE_MAX,ChunkSize=8192;
inline std::string packagePath(const char *id){return std::string("/sc-")+id+".jsonl";}
inline std::string journalPath(uint32_t session){return std::string("/sg-")+std::to_string(session)+".log";}
inline std::string summaryPath(uint32_t session){return std::string("/sg-")+std::to_string(session)+".json";}
inline std::string sourcePath(uint32_t session){return std::string("/sg-")+std::to_string(session)+".src";}

struct Library {
  Files &files;
  uint32_t owner=0,updated=0,base=0,uploadCrc=0;
  size_t written=0;
  size_t reserve=4096; // left free after an upload; larger while a game needs room to save
  char uploadId[16]={};
  char uploadKey[33]={};
  static constexpr const char *Stage="/scenario-upload.tmp";
  explicit Library(Files &f):files(f){}
  struct Reply { const char *error;uint32_t rev;unsigned questions;bool hasRevision;
    Reply(const char *e=nullptr):error(e),rev(0),questions(0),hasRevision(false){}
    Reply(const char *e,uint32_t r,unsigned q=0):error(e),rev(r),questions(q),hasRevision(true){}
    bool ok()const{return !error;} };
  TaskMemory::Buffer bytes(const std::string &path,size_t &n) {
    n=files.size(path);if(n==Missing||n>MaxPackage)return nullptr;
    auto result=TaskMemory::buffer(n+1);if(!result)return nullptr;
    if(n&&!files.read(path,0,result.get(),n))return nullptr;result.get()[n]=0;return result;
  }
  static uint32_t revisionOf(const char *data,size_t n) {
    const uint32_t crc=SettingsRecord::crc(reinterpret_cast<const uint8_t*>(data),n);
    return crc?crc:1;
  }
  uint32_t revision(const std::string &path) {
    size_t n=0;auto data=bytes(path,n);
    return data?revisionOf(data.get(),n):0;
  }
  bool load(const char *id,Package &p,size_t *length=nullptr,uint32_t *rev=nullptr) {
    if(!identifier(id))return p.fail("invalid scenario id");
    size_t n=0;auto data=bytes(packagePath(id),n);
    if(!data)return p.fail("scenario unavailable");
    if(!p.load(data.get(),n))return false;
    // Reuse this exact snapshot for the listing. No second full flash read.
    if(length)*length=n;
    if(rev)*rev=revisionOf(data.get(),n);
    return true;
  }
  void reset(){owner=updated=base=uploadCrc=0;written=0;uploadId[0]=uploadKey[0]=0;files.remove(Stage);}
  Reply upload(uint32_t device,const char *id,size_t offset,const char *data,size_t n,
               bool final,uint32_t expected,uint32_t now,const char *key="native") {
    if(!device||!identifier(id)||!data||!n||n>ChunkSize||offset>MaxPackage||n>MaxPackage-offset||!key||!*key||strlen(key)>32)return {"bad_arg"};
    if(owner&&uint32_t(now-updated)>=180000)reset();
    if(!offset){
      if(owner&&(owner!=device||strcmp(id,uploadId)||strcmp(key,uploadKey)))return {"busy"};
      if(files.free()<n+reserve)return {"storage"};
      if(!files.write(Stage,data,n)){reset();return {"storage"};}
      owner=device;strcpy(uploadId,id);strcpy(uploadKey,key);written=n;base=expected;updated=now;
    }else{
      if(owner!=device||strcmp(id,uploadId)||strcmp(key,uploadKey)||offset!=written||expected!=base)return {"conflict"};
      if(files.free()<n+reserve)return {"storage"};
      if(!files.write(Stage,data,n,true)){reset();return {"storage"};}
      written+=n;updated=now;
    }
    uploadCrc=SettingsRecord::crc(reinterpret_cast<const uint8_t*>(data),n,offset?uploadCrc:0);
    if(!final)return {};
    // `base` is checked at commit, not when an editor initially opened. Two
    // operators can never accidentally replace one another's newer document.
    const auto destination=packagePath(id);
    const uint32_t current=revision(destination);
    if(!current&&files.exists(destination)){reset();return {"storage"};}
    if(current!=base){reset();return {"conflict",current};}
    auto p=TaskMemory::make<Package>();size_t count=0;auto input=bytes(Stage,count);
    if(!p||!input){reset();return {"memory"};}
    // A changed digit can leave the JSON valid while changing a question's
    // price or answer. Verify all staged bytes against the received chunks.
    if(count!=written||SettingsRecord::crc(reinterpret_cast<const uint8_t*>(input.get()),count)!=uploadCrc){reset();return {"storage"};}
    if(!p->load(input.get(),count)||strcmp(p->id(),id)){reset();return {"invalid"};}
    const unsigned questions=p->count;
    const uint32_t crc=uploadCrc?uploadCrc:1;
    // LittleFS rename replaces the destination atomically. Never remove the
    // old source first: an interrupted upload must leave it playable.
    if(!files.replace(Stage,destination)){reset();return {"storage"};}
    owner=updated=base=uploadCrc=0;written=0;uploadId[0]=uploadKey[0]=0;
    return {nullptr,crc,questions};
  }
  Reply erase(const char *id,uint32_t expected,const char *activeId) {
    if(!identifier(id))return {"bad_arg"};
    if(activeId&&*activeId&&!strcmp(id,activeId))return {"locked"};
    const auto path=packagePath(id);const uint32_t rev=revision(path);
    if(!rev)return {"not_found"};if(rev!=expected)return {"conflict",rev};
    return files.remove(path)?Reply{}:Reply{"storage"};
  }
  std::vector<std::string> ids() {
    std::vector<std::string> out;
    for(const auto &path:files.list("/sc-")){
      if(path.size()<11||path.compare(path.size()-6,6,".jsonl"))continue;
      const auto id=path.substr(4,path.size()-10);if(identifier(id.c_str()))out.push_back(id);
    }
    return out;
  }
};
} // namespace Scenario
