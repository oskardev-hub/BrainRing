#pragma once
#include <atomic>
#include <stdint.h>
// Loop is the sole producer/consumer. Worker owns the immutable snapshot
// between begin and complete. Ready result remains until its exact ACK drains.
struct SettingsWork {
 enum Phase:uint8_t {Idle,Writing,Succeeded,Failed};
 struct Ack {bool present;uint16_t sequence;uint32_t epoch;bool readOnly;
  Ack(bool p=false,uint16_t s=0,uint32_t e=0,bool read=false):present(p),sequence(s),epoch(e),readOnly(read){}
  bool matches(bool pending,uint16_t seq,uint32_t peer)const{return present&&pending&&seq==sequence&&peer==epoch;}
 };
 enum class Admission { Save, Ack, Reject };
 static Admission admit(Ack key,bool allowSave,bool dirty){
  if(key.present&&key.readOnly)return Admission::Ack;
  if(allowSave&&dirty)return Admission::Save;
  return allowSave||!dirty?Admission::Ack:Admission::Reject;
 }
 std::atomic<uint8_t> phase{Idle};
 Ack ack{false,0,0};
 bool busy()const{return phase.load()!=Idle;}
 bool begin(Ack key){if(busy())return false;ack=key;phase.store(Writing);return true;}
 void complete(bool ok){phase.store(ok?Succeeded:Failed);}
 void retire(){phase.store(Idle);}
};
namespace BrainRingRuntime {
bool settingsWorkBusy();
bool wifiSettingsWorkBusy();
bool audioReadBusy();
bool showLeaseWorkBusy();
inline bool persistenceWorkBusy(){return settingsWorkBusy()||wifiSettingsWorkBusy();}
inline bool sharedWorkBusy(){return persistenceWorkBusy()||audioReadBusy()||showLeaseWorkBusy();}
bool scheduleShowLeaseWork(uint32_t ticket);
void runShowLeaseWork(uint32_t ticket);
bool showLeaseWorkerAvailable();
bool scheduleAudioRead();
void runAudioRead();
bool scheduleWifiSettingsWork();
void runWifiSettingsWork();
void serviceWifiSettings();
bool settingsWorkerAvailable();
bool scheduleSettingsWork();
void runSettingsWork();
void serviceSettings(bool allowSave);
}
