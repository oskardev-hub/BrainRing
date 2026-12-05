#include "RuntimeContext.h"
#include "SettingsWork.h"
namespace BrainRingRuntime {
namespace {
SettingsWork work;
// Same two scratch objects as the former synchronous loop.
ControllerCore saved,validation;
bool sendResult(const SettingsWork::Ack& key,bool ok){
 if(!key.present)return true;
 xSemaphoreTake(lock,portMAX_DELAY);
 bool current=connected&&blePeer.current(key.epoch)&&key.matches(pendingAck,pendingSequence,pendingAckEpoch);
 if(current&&!statusSubscribed){pendingAck=false;current=false;}
 xSemaphoreGive(lock);
 if(!current)return true;
 uint8_t frame[5]={uint8_t(ok?0x41:0x45),4,uint8_t(key.sequence),uint8_t(key.sequence>>8),2};
 if(!notifyFrame(frame,ok?4:5,key.epoch))return false;
 xSemaphoreTake(lock,portMAX_DELAY);
 if(key.matches(pendingAck,pendingSequence,pendingAckEpoch))pendingAck=false;
 xSemaphoreGive(lock);
 return true;
}
}
bool settingsWorkBusy(){return work.busy();}
void runSettingsWork(){
 static uint8_t record[SettingsRecord::SIZE];
 SettingsRecord::encode(saved,record);
 validation=saved;validation.live.phase=0;validation.live.team=0;
 const bool valid=SettingsRecord::decode(record,sizeof(record),validation);
 SettingsFiles files("/brainring-config-");SettingsNvs nvs("brconfig45");
 SettingsReplicas<SettingsRecord::SIZE,SettingsNvs,SettingsFiles> replicas(nvs,files);
 bool stored=valid&&SettingsJournal<SettingsRecord::SIZE>::save(replicas,record)&&saveExtraTeams(saved);
 quizLog("SETTINGS worker=%s nvs=%u fs=%u seq=%u valid=%u",stored?"PASS":"FAIL",unsigned(replicas.primaryWritten),unsigned(replicas.secondaryWritten),unsigned(work.ack.sequence),unsigned(valid));
 // Publish only after all writes and read-back checks finish.
 work.complete(stored);
}
void serviceSettings(bool allowSave){
 if(wifiSettingsWorkBusy()||audioReadBusy()||showLeaseWorkBusy())return;
 auto phase=work.phase.load();
 if(phase==SettingsWork::Writing)return;
 if(phase!=SettingsWork::Idle){
  bool ok=phase==SettingsWork::Succeeded;
  settingsState=ok?2:3;
  if(sendResult(work.ack,ok))work.retire();
  return;
 }
 xSemaphoreTake(lock,portMAX_DELAY);
 SettingsWork::Ack key{pendingAck,pendingSequence,pendingAckEpoch,pendingAckReadOnly};
 bool dirty=core.dirty||(key.present&&settingsState.load()==3);
 const auto admission=SettingsWork::admit(key,allowSave,dirty);
 if(admission==SettingsWork::Admission::Save){
  if(!settingsWorkerAvailable()){
   xSemaphoreGive(lock);
   // No durable acknowledgement for an unavailable storage worker.
   // OTA temporarily owns it; wait for that operation to yield.
   return;
  }
  saved=core;desktopPersistentSettings(saved);core.dirty=false;
  work.begin(key);
  xSemaphoreGive(lock);
  if(!scheduleSettingsWork())work.complete(false);
  return;
 }
 xSemaphoreGive(lock);
 // A read-only ACK is independent of unrelated pending settings. Mutations
 // still require the storage path whenever dirty state exists.
 sendResult(key,admission==SettingsWork::Admission::Ack);
}
}
