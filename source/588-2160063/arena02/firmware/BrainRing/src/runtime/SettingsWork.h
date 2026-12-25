#pragma once
#include <atomic>
#include <stdint.h>
// Loop is the sole producer/consumer. Worker owns the immutable snapshot
// between begin and complete. Ready result remains until its exact ACK drains.
struct SettingsWork {
 enum Phase:uint8_t {Idle,Writing,Succeeded,Failed};
 struct Ack {bool present;uint16_t sequence;uint32_t epoch;
  bool matches(bool pending,uint16_t seq,uint32_t peer)const{return present&&pending&&seq==sequence&&peer==epoch;}
 };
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
bool originalWorkBusy();
bool phoneWorkBusy();
inline bool persistenceWorkBusy(){return settingsWorkBusy()||wifiSettingsWorkBusy()||originalWorkBusy()||phoneWorkBusy();}
inline bool sharedWorkBusy(){return persistenceWorkBusy()||audioReadBusy();}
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
