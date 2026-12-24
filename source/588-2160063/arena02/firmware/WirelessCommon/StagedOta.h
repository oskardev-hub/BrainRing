#pragma once
#include "OtaFlash.h"
#include "ReleaseCrypto.h"
#include <Preferences.h>
namespace BrainOta {
#pragma pack(push,1)
struct StageRecord {
  uint32_t magic=0x32535442u,generation=0,address=0,size=0;
  uint8_t role=0,state=0,reserved[2]={};
  ApprovedRelease approval={};
  uint32_t crc=0;
};
#pragma pack(pop)
// The staging record lives in NVS, not in the partition it describes.
// State 1 = verified, not selected for boot. State 2 = activation requested.
class StagedOta {
  Writer writer;
  Preferences prefs;
  StageRecord record;
  bool storage=false,transferring=false,stageWriteAttempted=false;
  // Only reclaim the older replica after re-reading both generations.
  // Never erase the active record, release floor or unrelated settings.
  bool reclaimOlder(const char*key){
#if defined(ARDUINO_ARCH_ESP32) || defined(BR_TEST_NVS_RECLAIM)
    if(slot<0)return false;
    StageRecord copy;
    const char*active=slot==0?"a":"b";
    if(prefs.getBytes(active,&copy,sizeof(copy))!=sizeof(copy)||
       copy.generation!=record.generation||!valid(copy))return false;
    if(prefs.getBytes(key,&copy,sizeof(copy))!=sizeof(copy)||
       int32_t(record.generation-copy.generation)<=0||!valid(copy))return false;
    return prefs.remove(key);
#else
    (void)key;return false;
#endif
  }
  uint32_t runningRelease=0;
  uint8_t runningRole=0;
  int slot=-1;
  // Everything about a record except its signature, which costs a slow ECDSA.
  bool intact(const StageRecord&r)const{
    if(r.magic!=0x32535442u||r.crc!=checksum(&r,offsetof(StageRecord,crc)))return false;
    return r.state==3||(r.state>=1&&r.state<=2&&(r.role==1||r.role==2)&&!r.reserved[0]&&!r.reserved[1]);
  }
  bool valid(const StageRecord&r)const{return intact(r)&&(r.state==3||approvedRelease(r.approval));}
  bool persist(StageRecord next){
    if(!storage)return false;
    next.generation=record.generation+1;
    next.crc=checksum(&next,offsetof(StageRecord,crc));
    const char*key=slot==0?"b":"a";StageRecord check;
    if(prefs.putBytes(key,&next,sizeof(next))!=sizeof(next)){
      reclaimOlder(key);
      if(prefs.putBytes(key,&next,sizeof(next))!=sizeof(next))return false;
    }
    if(prefs.getBytes(key,&check,sizeof(check))!=sizeof(check)||memcmp(&next,&check,sizeof(next)))return false;
    record=next;slot=slot==0?1:0;return true;
  }
  const uint8_t*digest()const{return record.role==1?record.approval.manifest.lampHash:record.approval.manifest.buttonHash;}
  bool releaseAllowed(uint32_t release,uint8_t role){
    const uint32_t floor=prefs.getUInt("floor",0);
    // USB installs do not carry a signed activation record. The executing
    // image still sets a lower bound for its own role, without authorizing
    // that image or changing the persistent signed-release floor.
    return release>=floor&&(role!=runningRole||release>=runningRelease);
  }
public:
  bool open(const char*name,uint32_t installedRelease=0,uint8_t installedRole=0){
    if(installedRole>2||(installedRelease&&!installedRole))return false;
    runningRelease=installedRelease;runningRole=installedRole;
    storage=prefs.begin(name,false);if(!storage)return false;
    StageRecord a,b;bool av=prefs.getBytes("a",&a,sizeof(a))==sizeof(a)&&intact(a);
    bool bv=prefs.getBytes("b",&b,sizeof(b))==sizeof(b)&&intact(b);
    // Verify the newest replica only; the older one matters if that fails.
    // A button opens this record on every wake, before its radio starts.
    const bool bFirst=bv&&(!av||int32_t(b.generation-a.generation)>0);
    if(bFirst){bv=valid(b);if(!bv)av=av&&valid(a);}
    else{av=av&&valid(a);if(!av)bv=bv&&valid(b);}
    if(bv&&(bFirst||!av)){record=b;slot=1;}
    else if(av){record=a;slot=0;}
    else{record=StageRecord();slot=-1;}
    if(record.state==3)record.state=0; // durable tombstone supersedes older replicas
    return true;
  }
  bool begin(const ApprovedRelease&approval,uint8_t role){
    if(!storage||transferring||record.state||!approvedRelease(approval)||(role!=1&&role!=2))return false;
    // Persistent floor advances only after accepted activation. A newer USB
    // image also rejects an older approved image, even with empty NVS.
    if(!releaseAllowed(approval.manifest.release,role))return false;
    StageRecord next;next.generation=record.generation;next.role=role;next.approval=approval;
    const uint32_t n=role==1?approval.manifest.lampSize:approval.manifest.buttonSize;
    const uint8_t*hash=role==1?approval.manifest.lampHash:approval.manifest.buttonHash;
    if(!writer.begin(n,hash))return false;
    record=next;stageWriteAttempted=false;transferring=true;return true;
  }
  bool write(uint32_t offset,const void*data,size_t n){return transferring&&writer.write(offset,data,n);}
  bool stageWriteFailed()const{return transferring&&stageWriteAttempted;}
  bool finish(){
    if(!transferring||!writer.finish())return false;
    StageRecord next=record;next.state=1;next.address=writer.part->address;next.size=writer.total;
    stageWriteAttempted=true;
    // No commit here: old firmware and its boot selection remain in place.
    if(!persist(next))return false;
    transferring=false;return true;
  }
  const StageRecord&status()const{return record;}
  uint32_t offset()const{return transferring?writer.at:record.size;}
  const esp_partition_t*partition()const{
    if(!record.state)return nullptr;
    const esp_partition_t*p=nullptr;
    auto it=esp_partition_find(ESP_PARTITION_TYPE_APP,ESP_PARTITION_SUBTYPE_ANY,nullptr);
    while(it){p=esp_partition_get(it);if(p&&p->address==record.address){esp_partition_iterator_release(it);return p;}it=esp_partition_next(it);}
    return nullptr;
  }
  bool verify()const{
    const auto*p=partition();const auto*running=esp_ota_get_running_partition();
    return valid(record)&&p&&running&&p->address!=running->address&&record.size<=p->size&&
      hashPartition(p,record.size,digest());
  }
  bool activate(uint8_t expectedRole){
    if(transferring||record.role!=expectedRole||(record.state!=1&&record.state!=2)||
       !releaseAllowed(record.approval.manifest.release,record.role)||!verify())return false;
    StageRecord next=record;next.state=2;
    if(!persist(next))return false;
    if(esp_ota_set_boot_partition(partition())!=ESP_OK)return false;
    // Do not restart here. The caller owns maintenance/checkpoint admission.
    // A power-on after this point also boots the selected, verified image.
    return true;
  }
  enum class ActivationOutcome { Waiting, Accepted, Abandoned, StorageError };
  ActivationOutcome reconcileActivation(bool healthy,uint8_t expectedRole){
    if(!healthy||record.state!=2)return ActivationOutcome::Waiting;
    const auto*p=esp_ota_get_running_partition();
    if(!p||record.role!=expectedRole||!valid(record))return ActivationOutcome::StorageError;
    // Distinguish a confirmed mismatch from an unreadable flash block.
    const auto match=p->address!=record.address?PartitionDigest::Different:comparePartitionDigest(p,record.size,digest());
    if(match==PartitionDigest::Unreadable)return ActivationOutcome::StorageError;
    if(match==PartitionDigest::Match){
      const auto release=record.approval.manifest.release;
      const auto floor=prefs.getUInt("floor",0);
      if(release>floor&&(prefs.putUInt("floor",release)!=sizeof(uint32_t)||prefs.getUInt("floor",0)!=release))return ActivationOutcome::StorageError;
      return discard()?ActivationOutcome::Accepted:ActivationOutcome::StorageError;
    }
    // USB replacement, rollback, or interrupted boot selection. Retire only
    // the obsolete transaction, never advance the anti-rollback floor or
    // authorize the mismatched image as the signed release.
    return discard()?ActivationOutcome::Abandoned:ActivationOutcome::StorageError;
  }
  bool acceptRunning(bool healthy){
    const auto*p=esp_ota_get_running_partition();
    if(!healthy||!record.state||!p||p->address!=record.address||!valid(record)||!hashPartition(p,record.size,digest()))return false;
    const auto release=record.approval.manifest.release;
    const auto floor=prefs.getUInt("floor",0);
    if(release>floor&&(prefs.putUInt("floor",release)!=sizeof(uint32_t)||prefs.getUInt("floor",0)!=release))return false;
    return discard();
  }
  bool discard(){
    // A selected boot partition must be restored before clearing its record.
    const auto*running=esp_ota_get_running_partition();
    if(record.state==2&&(!running||esp_ota_set_boot_partition(running)!=ESP_OK))return false;
    writer.abort();
    // No durable record was touched for an interrupted download. Keep the
    // previous generation and avoid another NVS allocation during cleanup.
    if(transferring&&!stageWriteAttempted){
      transferring=false;
      const uint32_t gen=record.generation;record=StageRecord();record.generation=gen;
      return true;
    }
    transferring=false;
    // A durable tombstone survives interruption between clearing two replicas.
    StageRecord tombstone; tombstone.state=3;
    if(!persist(tombstone))return false;
    record.state=0;return true;
  }
};
}
