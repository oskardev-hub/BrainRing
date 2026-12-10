#pragma once
#include "RuntimeContext.h"
#include "CheckpointAbi.h"
#include "TaskMemory.h"
#include "ManagedCheckpointLegacy.h"
#include "ArenaTournament.h"
#include "OperatorWeb.h"
#include <type_traits>
namespace BrainRingRuntime {
namespace ManagedCheckpoint {
static_assert(std::is_trivially_copyable<ControllerCore>::value,"checkpoint requires plain state");
// This intentionally conservative ABI guard refuses unknown layouts. An update
// that changes the game representation needs an explicit migration first.
static constexpr char ABI_MARKER[]="BR_CHECKPOINT_ABI:" BRAINRING_CHECKPOINT_ABI;
// Release 2160032 prefix layout reviewed: new fields are appended, no existing offsets change.
static constexpr char LEGACY_MARKER[]="BR_CHECKPOINT_ABI:adb9dffdc90cb224712ab5d28631595e";
// 2160029: exact same 7100-byte prefix and desktop checkpoint serialization.
static constexpr char LEGACY29_MARKER[]="BR_CHECKPOINT_ABI:ee5c453aaaaa3223a127da03cf7f0ac4";
static constexpr size_t LEGACY_BYTES=7100;
static constexpr size_t PRE_JOURNAL_BYTES=7112;
// Advertise this exact supported import ABI to the older updater.
static constexpr char PRE_JOURNAL_MARKER[]="BR_CHECKPOINT_ABI:90581a45fe2fabcfcf4e4255d59ec8a5";
static constexpr const char* PRE_JOURNAL_ABI=PRE_JOURNAL_MARKER+18;
// These markers are also present in the image for the older updater's import
// compatibility scan. They advertise explicit decoding, not layout equality.
static constexpr char LEGACY530_MARKER[]="BR_CHECKPOINT_ABI:a10ac9e64cf279fb1fcbfd6347a5eb5c";
static constexpr char JOURNAL_MARKER[]="BR_CHECKPOINT_ABI:f9a821cbe058278576eb9b98daffe74d";
static constexpr size_t LEGACY530_BYTES=ManagedCheckpointLegacy::Bytes;
static_assert(alignof(ControllerCore)==4,"checkpoint alignment changed");
struct Header {char magic[8];uint32_t bytes,captured,desktopBytes;char abi[33];uint8_t state;uint16_t reserved;uint32_t crc;};
// LittleFS I/O still uses internal RAM, but only for an active checkpoint operation.
struct Scratch {ControllerCore saved;Arena::Game arena;uint8_t desktop[1024];bool hasArena=false;};
static Header header={};
static std::atomic<bool> held{false};
// Runtime recovery outcome; not part of the persisted format or core layout.
static bool restored=false;
inline uint32_t crc(const void*data,size_t n){return BrainOta::checksum(data,n);}
inline bool validArena(const Arena::Game&arena,const ControllerCore&saved){
  if(arena.magic!=Arena::Magic||arena.stage>Arena::Final||arena.teams>Arena::MaxTeams||arena.timerKind>3)return false;
  if(arena.stage==Arena::Off)return true;
  if(arena.teams!=saved.teamCount||arena.roster!=Arena::rosterId(saved))return false;
  for(unsigned i=0;i<arena.teams;++i)if(arena.scores[i]!=saved.scores[i])return false;
  return true;
}
inline bool read(Scratch &scratch){
  auto &saved=scratch.saved;auto &desktop=scratch.desktop;
  File f=LittleFS.open("/managed-game.bin","r");
  if(!f)return false;
  if(f.size()<sizeof(Header)||f.read(reinterpret_cast<uint8_t*>(&header),sizeof(header))!=sizeof(header)||
     header.state!=1||header.reserved||header.desktopBytes>sizeof(desktop))return false;
  const bool oldFormat=!memcmp(header.magic,"BRGAME02",8);
  const bool current=!memcmp(header.magic,"BRGAME03",8)&&header.bytes==sizeof(saved)+sizeof(scratch.arena)&&!memcmp(header.abi,BRAINRING_CHECKPOINT_ABI,33);
  const bool legacy=oldFormat&&header.bytes==LEGACY_BYTES&&(!memcmp(header.abi,LEGACY_MARKER+18,33)||!memcmp(header.abi,LEGACY29_MARKER+18,33));
  const bool preJournal=oldFormat&&header.bytes==PRE_JOURNAL_BYTES&&!memcmp(header.abi,PRE_JOURNAL_ABI,33);
  const bool legacy530=oldFormat&&header.bytes==LEGACY530_BYTES&&(!memcmp(header.abi,LEGACY530_MARKER+18,33)||!memcmp(header.abi,JOURNAL_MARKER+18,33));
  if((!current&&!legacy&&!preJournal&&!legacy530)||f.size()!=sizeof(Header)+header.bytes+header.desktopBytes)return false;
  saved.~ControllerCore();new (&saved) ControllerCore();
  scratch.hasArena=current;
  if(!current){
    // Flash I/O remains in internal RAM; release this transient DTO after the
    // exact old bytes have passed CRC and a field-wise conversion.
    auto old=TaskMemory::makeInternal<ManagedCheckpointLegacy::Core>();
    if(!old||f.read(reinterpret_cast<uint8_t*>(old.get()),header.bytes)!=header.bytes||f.read(desktop,header.desktopBytes)!=header.desktopBytes)return false;
    if(header.crc!=(crc(&header,offsetof(Header,crc))^crc(old.get(),header.bytes)^crc(desktop,header.desktopBytes)))return false;
    return ManagedCheckpointLegacy::import(*old,header.bytes,saved);
  }
  if(f.read(reinterpret_cast<uint8_t*>(&saved),sizeof(saved))!=sizeof(saved)||
     f.read(reinterpret_cast<uint8_t*>(&scratch.arena),sizeof(scratch.arena))!=sizeof(scratch.arena)||
     f.read(desktop,header.desktopBytes)!=header.desktopBytes)return false;
  return header.crc==(crc(&header,offsetof(Header,crc))^crc(&saved,sizeof(saved))^crc(&scratch.arena,sizeof(scratch.arena))^crc(desktop,header.desktopBytes))&&validArena(scratch.arena,saved);
}
inline bool read(){auto scratch=TaskMemory::makeInternal<Scratch>();return scratch&&read(*scratch);}
inline bool capture(uint32_t now){
  auto scratch=TaskMemory::makeInternal<Scratch>();if(!scratch)return false;
  auto &saved=scratch->saved;auto &desktop=scratch->desktop;
  xSemaphoreTake(lock,portMAX_DELAY);saved=core;operatorArenaCheckpointCaptureLocked(scratch->arena);xSemaphoreGive(lock);
  if(!validArena(scratch->arena,saved))return false;
  header=Header();memcpy(header.magic,"BRGAME03",8);header.bytes=sizeof(saved)+sizeof(scratch->arena);header.captured=now;
  memcpy(header.abi,BRAINRING_CHECKPOINT_ABI,33);header.state=1;header.desktopBytes=desktopCheckpointExport(desktop,sizeof(desktop));if(!header.desktopBytes)return false;header.crc=crc(&header,offsetof(Header,crc))^crc(&saved,sizeof(saved))^crc(&scratch->arena,sizeof(scratch->arena))^crc(desktop,header.desktopBytes);
  File f=LittleFS.open("/managed-game.tmp","w");
  if(!f)return false;
  bool ok=f.write(reinterpret_cast<const uint8_t*>(&header),sizeof(header))==sizeof(header)&&
    f.write(reinterpret_cast<const uint8_t*>(&saved),sizeof(saved))==sizeof(saved)&&
    f.write(reinterpret_cast<const uint8_t*>(&scratch->arena),sizeof(scratch->arena))==sizeof(scratch->arena)&&
    f.write(desktop,header.desktopBytes)==header.desktopBytes;
  f.flush();f.close();
  if(!ok)return false;
  // Atomic rename never removes the old checkpoint before the new one exists.
  if(!LittleFS.rename("/managed-game.tmp","/managed-game.bin"))return false;
  if(!read(*scratch))return false;
  restored=true;held=true;return true;
}
inline bool recover(){
  restored=false;
  if(!LittleFS.exists("/managed-game.bin"))return false;
  // Even an unreadable or incompatible checkpoint holds gameplay. It must never
  // silently become permission to start a new game or install another image.
  held=true;
  auto scratch=TaskMemory::makeInternal<Scratch>();
  if(!scratch||!read(*scratch))return true;
  xSemaphoreTake(lock,portMAX_DELAY);const bool missingArena=!scratch->hasArena&&operatorArenaActive();xSemaphoreGive(lock);
  // BRGAME02 never stored Arena's running timers. Refuse to pretend an exact
  // active-tournament restore is possible from its core-only checkpoint.
  if(missingArena||!desktopCheckpointImport(scratch->desktop,header.desktopBytes,millis()))return true;
  xSemaphoreTake(lock,portMAX_DELAY);core=scratch->saved;if(scratch->hasArena)operatorArenaCheckpointRestoreLocked(scratch->arena);xSemaphoreGive(lock);restored=true;return true;
}
inline bool resume(uint32_t now){
  if(!held||!restored)return false;
  auto scratch=TaskMemory::makeInternal<Scratch>();if(!scratch||!read(*scratch))return false;
  auto &saved=scratch->saved;
  // Remove the durable pause marker before mutating live state; a power loss
  // before removal stays paused. Normal live-game persistence is independent.
  if(!LittleFS.remove("/managed-game.bin"))return false;
  const uint32_t shift=now-header.captured;
  saved.openedAt+=shift;saved.wonAt+=shift;saved.cueAt+=shift;saved.resultsAt+=shift;saved.lamp.changedAt+=shift;
  if(scratch->hasArena){
    auto &arena=scratch->arena;
    if(arena.timerAt){arena.timerAt+=shift;if(!arena.timerAt)arena.timerAt=1;}
    if(arena.pastorTeam)arena.pastorAt+=shift;
  }
  saved.inputBoundary(now);
  saved.sequenceValid=false; // old ATT command counters cannot reapply actions
  xSemaphoreTake(lock,portMAX_DELAY);core=saved;if(scratch->hasArena)operatorArenaCheckpointRestoreLocked(scratch->arena);xSemaphoreGive(lock);
  restored=false;held=false;return true;
}
inline bool compatibleImage(const esp_partition_t*p,uint32_t n){
  uint8_t buffer[1024+sizeof(ABI_MARKER)];unsigned tail=0;
  for(uint32_t at=0;at<n;){unsigned count=n-at<1024?n-at:1024;
    if(esp_partition_read(p,at,buffer+tail,count)!=ESP_OK)return false;
    unsigned span=tail+count;
    for(unsigned i=0;i+sizeof(ABI_MARKER)-1<=span;i++)if(!memcmp(buffer+i,ABI_MARKER,sizeof(ABI_MARKER)-1))return true;
    tail=span<sizeof(ABI_MARKER)-1?span:sizeof(ABI_MARKER)-1;memmove(buffer,buffer+span-tail,tail);at+=count;delay(0);
  }
  return false;
}
}
}
