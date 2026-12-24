#pragma once
#include "ScenarioEngine.h"
#include "ScenarioStore.h"
#include "../runtime/SessionProgress.h"

namespace Scenario {
struct CommandLedger {
  struct Client { uint32_t device=0,n=0;char id[33]={};uint8_t hash[32]={}; } clients[8];
  uint8_t next=0;
  // 1: the exact committed intent; -1: reused/stale sequence; 0: new intent.
  int check(uint32_t device,const char *id,uint32_t n,const uint8_t *hash)const {
    for(const auto &c:clients)if(c.device==device&&!strcmp(c.id,id)){
      if(n==c.n)return memcmp(c.hash,hash,32)?-1:1;
      return n<c.n?-1:0;
    }
    return 0;
  }
  void record(uint32_t device,const char *id,uint32_t n,const uint8_t *hash) {
    Client *slot=nullptr;
    for(auto &c:clients)if(c.device==device&&!strcmp(c.id,id)){slot=&c;break;}
    if(!slot){slot=&clients[next];next=uint8_t((next+1)%8);}
    *slot=Client();slot->device=device;slot->n=n;strncpy(slot->id,id,sizeof(slot->id)-1);memcpy(slot->hash,hash,32);
  }
  bool valid()const {
    if(next>=8)return false;
    for(const auto &c:clients)if(c.device&&(!c.n||!c.id[0]||strnlen(c.id,sizeof(c.id))>=sizeof(c.id)))return false;
    return true;
  }
};

// A new, explicit envelope retains the exact 532 session codec as its prefix.
// Older records are migrated by the runtime only when no 533 envelope exists.
// The two complete FS slots avoid squeezing a scenario into the board's 20 KiB
// NVS partition. No partition erase or old-record deletion is performed.
struct Checkpoint {
  static constexpr size_t CoreOffset=24,GameOffset=CoreOffset+SessionProgress::Size;
  static constexpr size_t LedgerOffset=GameOffset+sizeof(Game),Size=LedgerOffset+sizeof(CommandLedger)+4;
  // Firmware 2160063 (588) wrote the same envelope with the shorter Game.
  static constexpr size_t LegacyLedgerOffset=GameOffset+LegacyGameSize,LegacySize=LegacyLedgerOffset+sizeof(CommandLedger)+4;
  using Number=SettingsJournal<1>;
  static bool validLegacy(const uint8_t *p) {
    return !memcmp(p,"BRS2",4)&&Number::number(p+8)==SessionProgress::Size&&Number::number(p+12)==LegacyGameSize&&
      Number::number(p+16)==sizeof(CommandLedger)&&Number::number(p+20)==1&&
      Number::number(p+LegacySize-4)==SettingsRecord::crc(p,LegacySize-4);
  }
  // Re-encode a 588 record in the current layout. The appended show state
  // takes its neutral defaults; generation and every other byte are kept.
  static bool upgrade(const uint8_t *legacy,uint8_t *out) {
    if(!validLegacy(legacy))return false;
    auto game=TaskMemory::make<Game>();auto copy=TaskMemory::buffer(LegacySize);if(!game||!copy)return false;
    memcpy(copy.get(),legacy,LegacySize);const auto *in=reinterpret_cast<const uint8_t*>(copy.get());
    memcpy(static_cast<void*>(game.get()),in+GameOffset,LegacyGameSize);
    CommandLedger ledger;memcpy(&ledger,in+LegacyLedgerOffset,sizeof ledger);
    encode(in+CoreOffset,*game,ledger,Number::number(in+4),out);return true;
  }
  static void encode(const uint8_t *core,const Game &g,const CommandLedger &ledger,uint32_t generation,uint8_t *out) {
    memset(out,0,Size);memcpy(out,"BRS2",4);Number::putNumber(out+4,generation);
    Number::putNumber(out+8,SessionProgress::Size);Number::putNumber(out+12,sizeof(Game));
    Number::putNumber(out+16,sizeof(CommandLedger));Number::putNumber(out+20,1);
    memcpy(out+CoreOffset,core,SessionProgress::Size);memcpy(out+GameOffset,&g,sizeof(g));
    auto &storedView=out[GameOffset+offsetof(Game,view)];
    const auto showStart=GameOffset+offsetof(Game,show);
    // 603 redacts standings only in FinalView, even while rendering black.
    // Store that compatible scene for a held ceremony. A newer reader may
    // keep an intentional curtain; neither reader may replay a cutaway cue.
    const bool held=stagedFinal(g)&&g.show.finalShown<g.teams&&
      (g.state==Finished||g.view>=TeamView||g.view==BlankView||g.view==LogoView);
    if(held){
      storedView=FinalView;
      const uint8_t cover=g.view==BlankView?uint8_t(BlankView):g.view==LogoView||guestScene(g.view)?uint8_t(LogoView):uint8_t(AutoView);
      out[showStart+offsetof(Game::Show,checkpointCover)]=cover;
      Number::putNumber(out+showStart+offsetof(Game::Show,checkpointCoverRev),g.rev);
    }else if(guestScene(g.view)){
      // An older reader rejects unknown scene numbers. Card/lineup is
      // transient; reset to the splash rather than reopening the question.
      storedView=LogoView;
    }
    const bool closedHold=g.state==Off&&g.sessionId&&g.show.closedHall==1;
    out[showStart+offsetof(Game::Show,closedHall)]=closedHold?1:0;
    Number::putNumber(out+showStart+offsetof(Game::Show,checkpointClosedHallRev),closedHold?g.rev:0);
    memcpy(out+LedgerOffset,&ledger,sizeof(ledger));Number::putNumber(out+Size-4,SettingsRecord::crc(out,Size-4));
  }
  static bool valid(const uint8_t *p) {
    return !memcmp(p,"BRS2",4)&&Number::number(p+8)==SessionProgress::Size&&Number::number(p+12)==sizeof(Game)&&
      Number::number(p+16)==sizeof(CommandLedger)&&Number::number(p+20)==1&&
      Number::number(p+Size-4)==SettingsRecord::crc(p,Size-4);
  }
  static bool decode(const uint8_t *p,ControllerCore &core,ClassicProgress &classic,Arena::Game &arena,Game &game,CommandLedger &ledger,uint32_t now) {
    if(!valid(p))return false;
    memcpy(&game,p+GameOffset,sizeof(game));memcpy(&ledger,p+LedgerOffset,sizeof(ledger));
    if(game.magic!=GameMagic||game.version!=1||game.state>Finished||game.phase>Resolved||game.view>LastView||
       game.questions>MaxQuestions||game.journalCount>JournalCapacity||game.teams>MaxTeams||
       !game.nextSeq||!ledger.valid())return false;
    if(active(game)&&(!game.sessionId||!memchr(game.scenario,0,sizeof game.scenario)||!identifier(game.scenario)||game.q< -1||game.q>=int(game.questions)))return false;
    if(!SessionProgress::decode(p+CoreOffset,core,classic,arena,now))return false;
    // The retained curtain describes this exact snapshot, not a later show
    // operation written (as opaque reserved bytes) by an older firmware.
    const auto cover=game.show.checkpointCover;
    if(game.view==FinalView&&(cover==BlankView||cover==LogoView)&&
       Number::number(game.show.checkpointCoverRev)==game.rev)game.view=cover;
    game.show.checkpointCover=AutoView;
    memset(game.show.checkpointCoverRev,0,sizeof game.show.checkpointCoverRev);
    game.show.closedHall=game.state==Off&&game.sessionId&&game.show.closedHall==1&&
       Number::number(game.show.checkpointClosedHallRev)==game.rev;
    memset(game.show.checkpointClosedHallRev,0,sizeof game.show.checkpointClosedHallRev);
    // Generic and fixed tournaments may not simultaneously own the controller.
    if(active(game)&&(arena.stage!=Arena::Off||game.teams!=core.teamCount))return false;
    return true;
  }
};

struct CheckpointStore {
  Files &files;
  explicit CheckpointStore(Files &f):files(f){}
  static std::string path(unsigned slot){return std::string("/brainring-session2-")+char('0'+slot)+".bin";}
  int latest(uint8_t *best,uint8_t *scratch) {
    int selected=-1;
    for(unsigned slot=0;slot<2;++slot){for(unsigned replica=0;replica<2;++replica){
      const size_t stored=replica?0:files.size(path(slot));
      bool read=replica?files.readReplica(path(slot),scratch,Checkpoint::Size):
        stored==Checkpoint::Size&&files.read(path(slot),0,scratch,Checkpoint::Size);
      // A record from the previous firmware is upgraded in memory; the next
      // save writes the current layout into the other slot as usual.
      if(!read&&(replica?files.readReplica(path(slot),scratch,Checkpoint::LegacySize):
         stored==Checkpoint::LegacySize&&files.read(path(slot),0,scratch,Checkpoint::LegacySize)))
        read=Checkpoint::upgrade(scratch,scratch);
      if(!read||!Checkpoint::valid(scratch))continue;
      if(selected<0||int32_t(Checkpoint::Number::number(scratch+4)-Checkpoint::Number::number(best+4))>0){memcpy(best,scratch,Checkpoint::Size);selected=int(slot);}
    }
    }
    return selected;
  }
  // True when the newest saved generation is readable from the filesystem, so
  // every other copy of it is spare.
  bool filesHoldLatest() {
    auto memory=TaskMemory::buffer(Checkpoint::Size);if(!memory)return false;
    auto *record=reinterpret_cast<uint8_t*>(memory.get());bool found=false;uint32_t newest=0;
    for(unsigned slot=0;slot<2;++slot){
      if(files.size(path(slot))!=Checkpoint::Size||!files.read(path(slot),0,record,Checkpoint::Size)||!Checkpoint::valid(record))continue;
      const uint32_t generation=Checkpoint::Number::number(record+4);
      if(!found||int32_t(generation-newest)>0)newest=generation;
      found=true;
    }
    if(!found)return false;
    for(unsigned slot=0;slot<2;++slot)
      if(files.readReplica(path(slot),record,Checkpoint::Size)&&Checkpoint::valid(record)&&
         int32_t(Checkpoint::Number::number(record+4)-newest)>0)return false;
    return true;
  }
  bool exists(){return files.exists(path(0))||files.exists(path(1))||files.hasReplica(path(0))||files.hasReplica(path(1));}
  bool load(uint8_t *out) {
    auto scratch=TaskMemory::buffer(Checkpoint::Size);return scratch&&latest(out,reinterpret_cast<uint8_t*>(scratch.get()))>=0;
  }
  bool save(const uint8_t *core,const Game &game,const CommandLedger &ledger) {
    auto memory=TaskMemory::buffer(Checkpoint::Size*2);if(!memory)return false;
    auto *record=reinterpret_cast<uint8_t*>(memory.get()),*check=record+Checkpoint::Size;
    int previous=latest(record,check);uint32_t generation=previous<0?1:Checkpoint::Number::number(record+4)+1;
    Checkpoint::encode(core,game,ledger,generation,record);
    const auto destination=path(previous==0?1:0),temporary=destination+".tmp";
    const bool fs=files.write(temporary,record,Checkpoint::Size)&&files.read(temporary,0,check,Checkpoint::Size)&&
      !memcmp(record,check,Checkpoint::Size)&&files.replace(temporary,destination);
    const bool replica=files.writeReplica(destination,record,Checkpoint::Size)&&files.readReplica(destination,check,Checkpoint::Size)&&!memcmp(record,check,Checkpoint::Size);
    return fs||replica;
  }
};
} // namespace Scenario
