#pragma once
#include "ScenarioCheckpoint.h"
#include "ScenarioJournal.h"
#include "ScenarioProjection.h"
#include "HardwareStatus.h"
#include "LegacyOriginal.h"
#include "../runtime/OperatorApi.h"

namespace Scenario {
struct Request {
  const char *method="GET",*route="",*query="",*body="";
  size_t length=0;uint32_t device=0,now=0;
  // Runtime-only boot guard. A Classic restart can clear this independently
  // of a damaged live scenario journal, which must remain latched.
  bool recoveryBlocked=false;
  // False when the caller has not taken the files lock. A command that does
  // need flash then answers NeedsFiles before it changes anything.
  bool files=true,relayWanted=false;
};
constexpr int NeedsFiles=0;
struct Response {
  int status=200;const char *type="application/json; charset=utf-8";
  TaskMemory::Buffer body;size_t length=0,total=Missing;
  char fallback[96]="{\"ok\":false,\"err\":\"memory\"}";
  const char *text()const{return body?body.get():fallback;}
};
inline Response response(Document &doc,int status=200) {
  Response out;out.status=status;out.length=measureJson(doc);
  if(doc.overflowed()||out.length>MaxProjection){out.status=503;out.length=0;return out;}
  out.body=TaskMemory::buffer(out.length+1);if(!out.body){out.status=503;out.length=0;return out;}
  serializeJson(doc,out.body.get(),out.length+1);return out;
}
inline Response error(const char *name,int status=400,uint32_t revision=0) {
  Document d(512);d["ok"]=false;d["err"]=name;if(revision)d["rev"]=revision;return response(d,status);
}
// Same machine code as before for older clients, plus which cause to explain.
inline Response refused(const char *why) {
  Document d(512);d["ok"]=false;d["err"]="locked";d["why"]=why;return response(d,409);
}
// Zero here specifically means "the template was deleted". An upload offset
// or client conflict is a different failure and must not offer a recreation.
inline Response sourceConflict(uint32_t revision) {
  Document d(512);d["ok"]=false;d["err"]="conflict";d["rev"]=revision;return response(d,409);
}
inline Response success(uint32_t rev=0,bool duplicate=false) {
  Response out;out.length=size_t(snprintf(out.fallback,sizeof(out.fallback),"{\"ok\":true,\"rev\":%lu,\"duplicate\":%s}",static_cast<unsigned long>(rev),duplicate?"true":"false"));return out;
}
inline bool queryText(const char *query,const char *key,char *out,size_t capacity){return OperatorApi::field(query,key,out,capacity);}
inline bool queryNumber(const char *query,const char *key,uint32_t &out,bool optional=false) {
  char text[16]={};if(!queryText(query,key,text,sizeof text)){
    // An oversized or malformed supplied value is not the same as omission.
    const size_t length=strlen(key);for(const char *at=query;at&&*at;){if(!strncmp(at,key,length)&&at[length]=='=')return false;at=strchr(at,'&');if(at)++at;}return optional;
  }
  if(!*text)return false;uint64_t n=0;for(const char *p=text;*p;++p){if(*p<'0'||*p>'9')return false;n=n*10+unsigned(*p-'0');if(n>UINT32_MAX)return false;}
  out=uint32_t(n);return true;
}
inline bool clientId(const char *id){if(!id||!*id||strlen(id)>32)return false;for(;*id;++id)if(!((*id>='a'&&*id<='z')||(*id>='A'&&*id<='Z')||(*id>='0'&&*id<='9')||*id=='-'||*id=='_'))return false;return true;}

// Shared service for the ESP adapter and native HTTP integration. The caller
// holds the independent storage lock, never the game mutex, on entry. Slow
// file validation happens outside the short mutation/snapshot critical section.
struct Service {
  using Acquire=bool(*)(void*);using Release=void(*)(void*);using Busy=bool(*)(void*);
  using Teams=bool(*)(void*,unsigned,bool);using Hash=bool(*)(const uint8_t*,size_t,uint8_t*);
  using Random=uint32_t(*)();using Devices=void(*)(void*,HardwareStatus&);
  Files &files;ControllerCore &core;Library library;Journal journal;
  TaskMemory::Object<Game> game;TaskMemory::Object<Package> package;
  CommandLedger ledger;
  uint32_t boot=1,committedRev=0,committedSession=0,committedSeq=1,observedGeneration=0,observedRevision=0;
  uint32_t observedFalseStarts=0;uint8_t observedPhase=0;
  // Revision of the newest accepted manual clock edit not yet in a verified
  // checkpoint. This fence is volatile; reboot reads only durable values.
  uint32_t timerCorrectionRev=0;
  // Set by the web adapter: another screen waits for a picture (MediaRelay.h).
  // Rides on the state poll, so an idle pult sends no extra requests.

  // A page game (web/arena/aigame.js) hears every contact, also those the
  // rules ignore, and decides itself what the host button does. Volatile: the
  // last eight contacts since boot, team index, 32 host, 33 host held.
  struct Taps{uint32_t count=0;uint8_t last[8]={};}taps;
  bool pageGame()const{return game&&Scenario::active(*game)&&game->state==Running&&!strcmp(game->scenario,"hra-vid-shi");}
  // The page's own controls for the phone remote: [0] what the page offers
  // (PUT), [1] what the phone chose (POST, contact code 34). Both opaque here.
  struct Panel{TaskMemory::Buffer body;size_t size=0;}panel[2];
  uint32_t panelRev=0;
  Response panelRequest(const Request &r,bool get) {
    Guard guard(*this);if(!guard.held)return error("busy",503);
    if(!pageGame())return error("bad_phase",409);
    auto &slot=panel[get?!strncmp(r.query,"choice",6):!strcmp(r.method,"POST")];
    if(get&&!slot.body)return error("not_found",404);
    if(!get&&(!r.length||r.length>ChunkSize))return error("bad_arg");
    auto copy=TaskMemory::buffer((get?slot.size:r.length)+1);if(!copy)return error("memory",503);
    const size_t n=get?slot.size:r.length;memcpy(copy.get(),get?slot.body.get():r.body,n);copy.get()[n]=0;
    if(get){Response out;out.length=n;out.body=std::move(copy);return out;}
    slot.body=std::move(copy);slot.size=n;if(&slot==panel)++panelRev;else tap(34);
    return success(panelRev);
  }
  bool tap(uint8_t code){if(!pageGame())return false;if(!game->paused)taps.last[taps.count++%8]=code;return true;}

  // Explicit audience clip intent, not clock/config/roster generation. It
  // lives for this boot only; a recovered scene must not replay audio.
  struct ClipCue {
    uint32_t sequence=0,session=0;
    uint8_t view=AutoView;
    int8_t team=-1;
    void clear(){session=0;}
    void start(const Game &g){
      if(!++sequence)++sequence;
      session=g.sessionId;view=g.view;team=g.view==TeamView?g.show.viewTeam:-1;
    }
    uint32_t id(const Game &g)const{
      return session&&session==g.sessionId&&view==g.view&&(view!=TeamView||team==g.show.viewTeam)?sequence:0;
    }
  } clipCue;
  bool storageOK=true,recoveryFailed=false,committedRehearsal=false;size_t freeBytes=0;
  Acquire acquire=nullptr;Release release=nullptr;Busy busy=nullptr,quiet=nullptr;Teams teamsAllowed=nullptr;Devices devices=nullptr;
  Hash hash=nullptr;Random random=nullptr;void *context=nullptr;
  Service(Files &f,ControllerCore &c,uint32_t b):files(f),core(c),library(f),journal(f),game(TaskMemory::make<Game>()),boot(b?b:1){freeBytes=f.free();observe();}
  struct Guard {
    Service &s;bool held;
    explicit Guard(Service &service):s(service),held(!s.acquire||s.acquire(s.context)){}
    ~Guard(){drop();}void drop(){if(held&&s.release)s.release(s.context);held=false;}
  };
  inline static Service *classicHall=nullptr; // the single live controller, never a detached copy
  void bindClassicHall() {
    classicHall=this;
    ControllerCore::hallPolicy=[](const ControllerCore &owner,ControllerCore::HallIntent intent){
      auto *s=classicHall;
      if(!s||&owner!=&s->core||!s->game||s->active()||s->game->show.closedHall!=1)return false;
      if(intent==ControllerCore::HallIntent::FreshClassic){
        s->game->show.closedHall=0;
        // newGame already advanced the physical/controller generation.
        if(!++s->game->rev)++s->game->rev;
        s->observe();
        return false;
      }
      return true;
    };
    ControllerCore::resultPolicy=[](const ControllerCore &owner)->uint32_t{
      auto *s=classicHall;
      return s&&&owner==&s->core&&s->game&&s->active()?resultLight(*s->game,owner):0;
    };
  }
  ~Service(){if(classicHall==this)classicHall=nullptr;}
  bool active()const{return game&&Scenario::active(*game);}
  bool sourceRetry()const{return active()&&game->state==Running&&!package&&!recoveryFailed;}
  bool current()const{return game&&!recoveryFailed&&storageOK&&game->rev==committedRev;}
  // A fresh zero-score game is not the default Close operation. Only a
  // verified non-rehearsal archive and this exact session may authorize it.
  bool classicReady()const{
    return active()&&package&&game->state==Finished&&!game->rehearsal&&current()&&
           committedSession==game->sessionId&&committedSeq==game->nextSeq;
  }
  bool room(unsigned count=2*MaxTeams+2)const {
    if(game&&!active())return true;
    return game&&game->nextSeq<=Journal::MaxEntries-count&&
      (!active()||game->sessionId!=committedSession?game->nextSeq-1:game->nextSeq-committedSeq)+count<JournalCapacity;
  }
  void observe(){
    observedGeneration=core.generation;observedRevision=game?game->rev:0;
    observedPhase=core.live.phase;observedFalseStarts=core.falseStartSeenMask;
  }
  void sync(uint32_t now) {
    if(!game)return;
    // A physical domain transition has already advanced Game.rev, even if a
    // checkpoint completed before the next HTTP snapshot. Persistence must not
    // manufacture a second revision and reject an otherwise fresh verdict.
    // Classic can open capture or register a false start without increasing
    // core.generation. Fence a stale session.start during source validation too.
    const bool classicChanged=!active()&&(core.live.phase!=observedPhase||core.falseStartSeenMask!=observedFalseStarts);
    if((classicChanged||core.generation!=observedGeneration)&&(game->rev==observedRevision||!active())){
      ++game->rev;if(!game->rev)++game->rev;
    }
    if(active()&&package)project(*game,core,now);
    observe();
  }
  bool scope(JsonObjectConst cmd)const {
    return game&&cmd["boot"].is<uint32_t>()&&cmd["boot"].as<uint32_t>()==boot&&
      cmd["session"].is<uint32_t>()&&cmd["session"].as<uint32_t>()==(active()?game->sessionId:0)&&
      cmd["expectedRev"].is<uint32_t>()&&cmd["expectedRev"].as<uint32_t>()==game->rev;
  }
  bool appendSnapshot(const Game &g,bool closing){
    // Settings captures under the game lock, then waits for the files lock.
    // A host may have archived and replaced that session in between. Never
    // truncate its newer journal or commit a checkpoint for the old board.
    uint32_t committed=0;
    {
      Guard guard(*this);
      if(!guard.held||!game||game->sessionId!=g.sessionId||active()!=Scenario::active(g)||
          (recoveryFailed&&active()))return false;
      if(active()&&committedSession==g.sessionId)committed=committedSeq-1;
    }
    // The files lock excludes other session changes until the write finishes.
    // Re-check actual flash bytes before releasing the host's live score.
    if(closing)journal.invalidate();
    return journal.append(g,committed);
  }
  bool archive(const Game &g,const ControllerCore &c,const Package *p,bool replaced=false) {
    if(!Scenario::active(g))return true;
    if(!appendSnapshot(g,true))return false;
    // Rehearsal needs the same power-loss recovery log while it is active,
    // but can never appear among finished, downloadable match histories.
    if(g.rehearsal)return true;
    Document doc(24*1024);if(!summary(doc,g,p,c))return false;
    doc["finished"]=true;doc["replaced"]=replaced;doc["rehearsal"]=g.rehearsal;doc["lastSeq"]=g.nextSeq-1;
    std::string text;serializeJson(doc,text);const auto path=summaryPath(g.sessionId),tmp=path+".tmp";
    // History is the host's final score sheet. Verify the staged bytes even
    // if a write returned the expected length; a changed digit is valid JSON.
    if(doc.overflowed()||text.empty()||text.size()!=measureJson(doc))return false;
    if(!files.write(tmp,text.data(),text.size())){files.remove(tmp);return false;}
    size_t count=0;auto verified=library.bytes(tmp,count);
    if(!verified||count!=text.size()||memcmp(verified.get(),text.data(),count)||!files.replace(tmp,path)){
      files.remove(tmp);return false;
    }
    return true;
  }
  bool save(const uint8_t *classic,const ControllerCore &captured,const Game &g,const CommandLedger &commands) {
    if(g.state==Running&&!package)return false; // no checkpoint of a temporary source fault
    if(g.state==Finished){
      if(!archive(g,captured,package.get()))return false;
    }else if(!appendSnapshot(g,false))return false;
    CheckpointStore checkpoint(files);if(!checkpoint.save(classic,g,commands))return false;
    // Immutable source is retained for the active session. Closed history
    // contains its complete score journal and roster; old question text is
    // already in the user-owned library file and is not duplicated forever.
    const uint32_t liveSession=Scenario::active(g)?g.sessionId:0;
    if(committedSession&&committedSession!=liveSession){
      files.remove(sourcePath(committedSession));
      // A transient summary open failure is not proof of a rehearsal.
      if(committedRehearsal)files.remove(journalPath(committedSession));
    }
    freeBytes=files.free();return true;
  }
  void stored(const Game &g,bool ok) {
    storageOK=ok;if(ok){
      committedRev=g.rev;committedSession=Scenario::active(g)?g.sessionId:0;committedSeq=g.nextSeq;committedRehearsal=g.rehearsal;
      // An older worker can finish after a second edit; only a snapshot
      // containing that edit (or a newer one in the same session) clears it.
      if(timerCorrectionRev&&game&&committedSession&&g.sessionId==game->sessionId&&
         int32_t(g.rev-timerCorrectionRev)>=0)timerCorrectionRev=0;
    }
  }
  // The template may have changed since the show started. Repair a damaged
  // immutable copy only when the *entire* original file is still available.
  // Neither an editor revision (CRC) nor a matching scenario id is enough.
  bool loadSessionSource(const Game &g,const ControllerCore &captured,Package &p,bool &journalOK) {
    if(!hash)return false;
    const auto path=sourcePath(g.sessionId);
    size_t n=0;auto raw=library.bytes(path,n);
    auto exact=[&](){
      uint8_t digest[32];
      return raw&&n&&hash(reinterpret_cast<const uint8_t*>(raw.get()),n,digest)&&!memcmp(digest,g.sourceDigest,32);
    };
    const bool original=exact();
    // A discarded rehearsal or an older checkpoint of a closed game must
    // never recreate its source or truncate an already archived score log.
    if(!original&&g.state==Running&&
       (!files.exists(journalPath(g.sessionId))||files.exists(summaryPath(g.sessionId))))return false;
    journal.invalidate();
    journalOK=journal.recover(g);
    if(original)return p.load(raw.get(),n);
    if(!journalOK||g.state!=Running||
       !memchr(g.scenario,0,sizeof g.scenario)||!identifier(g.scenario))return false;
    raw.reset();raw=library.bytes(packagePath(g.scenario),n);
    if(!exact()||!p.load(raw.get(),n)||!valid(g,p,captured)||
       files.free()<n+2*Checkpoint::Size+Journal::Record*(MaxTeams+2))return false;
    // Keep the current bytes until a staged replacement has been verified.
    // Package owns its parsed document; reuse the single 96 KiB input buffer.
    const auto tmp=path+".tmp";
    if(!files.write(tmp,raw.get(),n)){files.remove(tmp);return false;}
    memset(raw.get(),0,n);
    if(files.size(tmp)!=n||!files.read(tmp,0,raw.get(),n)||!exact()||!files.replace(tmp,path)){
      files.remove(tmp);return false;
    }
    return true;
  }
  bool restore(const Game &g,const CommandLedger &commands,uint32_t now) {
    if(!game)return false;*game=g;ledger=commands;package.reset();storageOK=true;recoveryFailed=false;timerCorrectionRev=0;clipCue.clear();
    committedRev=g.rev;committedSession=Scenario::active(g)?g.sessionId:0;committedSeq=g.nextSeq;committedRehearsal=g.rehearsal;
    if(Scenario::active(g)){
      bool journalOK=false;
      auto p=TaskMemory::make<Package>();
      if(p&&loadSessionSource(g,core,*p,journalOK)&&recover(*game,core,*p,now))package=std::move(p);
      if(!package){
        if(!g.paused){game->timerWasRunning=g.timer.running;game->consultWasRunning=g.consult.running;}
        game->paused=game->technical=true;game->timer.running=game->consult.running=false;
        core.live.phase=4;core.live.team=0;core.live.mask=0;core.cueActive=false;storageOK=false;
      }
      if(!journalOK){
        game->paused=game->technical=true;storageOK=false;recoveryFailed=true;
        // Preserve the original source and damaged journal for diagnosis even
        // after the host explicitly starts and saves a replacement game.
        committedSession=0;
      }
    }
    observe();freeBytes=files.free();return true;
  }
  Response readSlice(const std::string &path,uint32_t offset,const char *type) {
    const size_t total=files.size(path);if(total==Missing)return error("not_found",404);
    if(offset>total)return error("bad_arg");Response out;out.total=total;out.type=type;out.length=std::min(size_t(ChunkSize),total-offset);
    out.body=TaskMemory::buffer(out.length+1);if(!out.body)return error("memory",503);
    if(out.length&&!files.read(path,offset,out.body.get(),out.length))return error("storage",500);
    out.body.get()[out.length]=0;return out;
  }
  // Guarded by the independent files lock. Verify a snapshot once and keep
  // only twelve chunk checksums, not a second 96 KiB package or a file handle.
  struct Download {
    std::string path;uint32_t rev=0;size_t total=0;
    uint32_t crc[(MaxPackage+ChunkSize-1)/ChunkSize]={};uint8_t digest[32]={};
    static uint32_t checksum(const char *data,size_t n){return SettingsRecord::crc(reinterpret_cast<const uint8_t*>(data),n);}
  } download;
  Response slice(const std::string &path,uint32_t offset,const char *type,uint32_t expectedRev=0,const uint8_t *digest=nullptr) {
    if(!expectedRev&&!digest)return readSlice(path,offset,type);
    if(offset&&offset%ChunkSize==0&&offset<=download.total&&download.path==path&&download.rev==expectedRev&&
       (!digest||!memcmp(download.digest,digest,32))){
      auto part=readSlice(path,offset,type);
      if(part.status==200&&part.total==download.total&&
         (!part.length||Download::checksum(part.text(),part.length)==download.crc[offset/ChunkSize]))return part;
      // A file changed or a read failed. Never concatenate a questionable
      // fragment: re-check against the authoritative revision/digest.
      download.path.clear();
    }
    size_t total=0;auto checked=library.bytes(path,total);
    if(!checked){
      if(expectedRev&&!files.exists(path))return sourceConflict(0);
      return error("storage",500);
    }
    if(digest){
      uint8_t actual[32];
      if(!hash||!hash(reinterpret_cast<const uint8_t*>(checked.get()),total,actual)||memcmp(actual,digest,32))return error("storage",500);
    }else{
      const uint32_t current=Library::revisionOf(checked.get(),total);
      if(current!=expectedRev)return sourceConflict(current);
    }
    if(offset>total)return error("bad_arg");
    download.path=path;download.rev=expectedRev;download.total=total;
    if(digest)memcpy(download.digest,digest,32);
    for(size_t pos=ChunkSize;pos<total;pos+=ChunkSize)
      download.crc[pos/ChunkSize]=Download::checksum(checked.get()+pos,std::min(size_t(ChunkSize),total-pos));
    Response out;out.total=total;out.type=type;out.length=std::min(size_t(ChunkSize),total-offset);
    if(offset&&out.length)memmove(checked.get(),checked.get()+offset,out.length);
    checked.get()[out.length]=0;out.body=std::move(checked);return out;
  }
  // Closed journals are immutable. The first page resolves late corrections
  // and records a sparse seek table for the JSONL stream. Subsequent pages
  // still read and CRC-check their actual records, not a copy of the export.
  struct HistoryIndex {
    static constexpr uint32_t Step=64;
    static_assert(Journal::MaxEntries<=UINT16_MAX,"history sequence width");
    uint32_t session=0,count=0,summaryCrc=0;
    size_t logSize=0,total=0;
    uint32_t start[(Journal::MaxEntries+Step-1)/Step]={};
    uint8_t undone[Journal::MaxEntries/8+1]={};
    uint16_t voidThrough[MaxQuestions]={};
  };
  static_assert(sizeof(HistoryIndex)<=3072,"keep history export index bounded");
  TaskMemory::Object<HistoryIndex> historyIndex; // one paged export at a time
  Response history(uint32_t session,uint32_t offset) {
    const auto path=summaryPath(session);const size_t n=files.size(path);if(n==Missing||n>MaxProjection)return error("not_found",404);
    auto text=TaskMemory::buffer(n+1);if(!text)return error("memory",503);if(!files.read(path,0,text.get(),n))return error("storage",500);text.get()[n]=0;
    Document doc(24*1024);if(deserializeJson(doc,static_cast<const char*>(text.get()),n)||!doc["lastSeq"].is<uint32_t>()||doc["session"].as<uint32_t>()!=session)return error("storage",500);
    if(doc["rehearsal"]|false)return error("not_found",404);
    const uint32_t count=doc["lastSeq"];if(count>Journal::MaxEntries)return error("storage",500);
    const uint32_t crc=Download::checksum(text.get(),n);
    const size_t logSize=files.size(journalPath(session));
    const bool reuse=offset&&historyIndex&&historyIndex->session==session&&historyIndex->count==count&&
      historyIndex->summaryCrc==crc&&historyIndex->logSize==logSize;
    if(!reuse){
      historyIndex.reset();historyIndex=TaskMemory::make<HistoryIndex>();
      if(!historyIndex)return error("memory",503);
      if(count&&!journal.each(session,1,count,[&](const JournalEntry &e){
        if(e.target&&e.target<=count)historyIndex->undone[e.target/8]|=uint8_t(1u<<(e.target%8));
        if((e.kind==Void||e.kind==Reset)&&e.team==-1&&e.q>=0)historyIndex->voidThrough[e.q]=uint16_t(e.seq);
        return true;
      }))return error("storage",500);
    }
    auto &index=*historyIndex;
    Response out;out.type="application/x-ndjson; charset=utf-8";out.body=TaskMemory::buffer(ChunkSize+1);if(!out.body)return error("memory",503);
    size_t total=0,copied=0;
    auto emit=[&](const char *bytes,size_t length){
      if(total+length>4u*1024u*1024u)return false;
      if(total+length>offset&&copied<ChunkSize){const size_t start=offset>total?size_t(offset)-total:0;
        const size_t take=std::min(length-start,size_t(ChunkSize)-copied);memcpy(out.body.get()+copied,bytes+start,take);copied+=take;}
      total+=length;return true;
    };
    if(!emit(text.get(),n)||!emit("\n",1))return error("limit",413);
    uint32_t first=1,last=count;
    if(reuse){
      if(offset>index.total)return error("bad_arg");
      for(uint32_t seq=1;seq<=count;seq+=HistoryIndex::Step){
        const size_t pos=index.start[(seq-1)/HistoryIndex::Step];
        if(pos<=offset){first=seq;total=pos;}
        if(pos>=offset+ChunkSize){last=seq-1;break;}
      }
    }
    // LTO may inline this path into the shared HTTP handler. Keep its line
    // scratch off AsyncTCP's stack even when the handler is parsing a package.
    constexpr size_t LineCapacity=1024;
    auto line=TaskMemory::buffer(LineCapacity);if(!line)return error("memory",503);
    if(!journal.each(session,first,last,[&](const JournalEntry &saved){
      JournalEntry entry=saved;
      if((entry.seq-1)%HistoryIndex::Step==0){
        auto &start=index.start[(entry.seq-1)/HistoryIndex::Step];
        if(reuse&&start!=total)return false;
        start=uint32_t(total);
      }
      if(index.undone[entry.seq/8]&(1u<<(entry.seq%8)))entry.flags|=Undone;
      if(entry.q>=0&&entry.seq<index.voidThrough[entry.q]){
        if(entry.kind==Award||entry.kind==Penalty||entry.kind==FalseStart||entry.kind==Adjust)entry.flags|=Undone;
        else if(entry.kind==AbilityUse&&entry.delta)entry.flags|=ScoreReversed;
      }
      doc.clear();auto row=doc.to<JsonObject>();journalEntry(row,entry);row["undoable"]=false;
      const size_t bytes=measureJson(doc);if(doc.overflowed()||bytes>=LineCapacity)return false;
      serializeJson(doc,line.get(),LineCapacity);return emit(line.get(),bytes)&&emit("\n",1);
    }))return error("storage",500);
    if(!reuse){
      index.session=session;index.count=count;index.summaryCrc=crc;index.logSize=logSize;index.total=total;
    }
    if(offset>index.total)return error("bad_arg");
    if(copied!=std::min(ChunkSize,index.total-offset))return error("storage",500);
    out.total=index.total;out.length=copied;out.body.get()[copied]=0;
    if(offset+copied==out.total)historyIndex.reset();
    return out;
  }
  static constexpr size_t GameReserve=2*Checkpoint::Size+4*4096;
  // Settings the phone may change without touching the game revision.
  static uint32_t settingsMark(const ControllerCore &c) {
    uint32_t h=2166136261u;
    const auto mix=[&h](const void *data,size_t n){auto p=static_cast<const uint8_t*>(data);while(n--)h=(h^*p++)*16777619u;};
    uint8_t frame[20];
    for(const uint8_t kind:{0x46,0x47,0x48,0x74}){c.config(kind,frame);mix(frame,sizeof frame);}
    mix(c.profiles,sizeof c.profiles);mix(c.colors,sizeof c.colors);
    mix(&c.live.pin,sizeof c.live.pin);mix(&c.live.count,sizeof c.live.count);mix(&c.live.order,sizeof c.live.order);
    return h;
  }
  Response commandRequest(const Request &request);
  Response handle(const Request &r) {
    if(!game)return error("memory",503);
    const bool get=!strcmp(r.method,"GET"),put=!strcmp(r.method,"PUT"),del=!strcmp(r.method,"DELETE");
    if(get&&!strcmp(r.route,"hello")){Document d(1024);d["authorized"]=r.device!=0;d["boot"]=boot;auto caps=d.createNestedObject("caps");caps["scenarios"]=1;caps["maxPackage"]=MaxPackage;caps["maxQuestions"]=MaxQuestions;return response(d);}
    const bool publicRead=get&&!strcmp(r.route,"public");if(!r.device&&!publicRead)return error("unauthorized",401);
    if(!strcmp(r.route,"panel"))return panelRequest(r,get);
    if(get&&(publicRead||!strcmp(r.route,"state"))){
      Guard guard(*this);if(!guard.held)return error("busy",503);
      // The inactive generic mode normally projects the shared core. Do not
      // disclose another active mode's hidden score through this endpoint.
      if(quiet&&quiet(context)){
        if(!publicRead)return error("other_mode_active",409);
        Document d(512);d["mode"]="lamp";d["view"]="logo";d.createNestedArray("teams");
        d["quiet"]=true;d["boot"]=boot;d["session"]=0;d["rev"]=0;return response(d);
      }
      sync(r.now);
      // Cheap poll for slow links (BLE tunnel): `?rev=N[&boot=B]` answers a
      // tiny body while this boot's revision is unchanged. Timers are sent as
      // left/total, so clients count down locally between revisions.
      // Lenient by design: the shipped 588 consoles send rev=-1 on their
      // first poll. Anything that is not a plain number means "no rev".
      uint32_t knownRev=0,knownBoot=boot;
      if(!queryNumber(r.query,"rev",knownRev,true))knownRev=0;
      if(!queryNumber(r.query,"boot",knownBoot,true))knownBoot=0;
      // Flash commits can finish or fail without changing the game's revision.
      // New operators echo the last save status; old 588 consoles omit it.
      const bool failed=recoveryFailed||r.recoveryBlocked;
      const bool persisted=!failed&&current(),pending=storageOK&&!failed&&!persisted;
      const uint32_t saveStatus=pending?2u:persisted?1u:0u;
      uint32_t knownStatus=saveStatus;
      const bool sameSave=publicRead||(queryNumber(r.query,"persist",knownStatus,true)&&knownStatus==saveStatus);
      // A later hall cue can be pending even after the clock revision has
      // committed. Let new hosts refresh this independent save transition.
      const uint32_t timerPending=timerCorrectionRev?1:0;
      uint32_t knownTimer=timerPending;
      const bool sameTimer=publicRead||(queryNumber(r.query,"timerGate",knownTimer,true)&&knownTimer==timerPending);
      // A button that drops out does not touch the game either.
      HardwareStatus hardware;if(!publicRead&&devices)devices(context,hardware);
      const uint32_t hardwareSig=hardware.input?hardware.signature():0;
      uint32_t knownHardware=hardwareSig;
      const bool sameHardware=publicRead||(queryNumber(r.query,"hw",knownHardware,true)&&knownHardware==hardwareSig);
      uint32_t knownTaps=taps.count;
      uint32_t knownPanel=panelRev;
      const bool sameTaps=publicRead||(queryNumber(r.query,"taps",knownTaps,true)&&knownTaps==taps.count&&
        queryNumber(r.query,"panel",knownPanel,true)&&knownPanel==panelRev);
      if(knownRev&&knownRev==game->rev&&knownBoot==boot&&sameSave&&sameTimer&&sameHardware&&sameTaps){Response out;out.length=size_t(snprintf(out.fallback,sizeof(out.fallback),
        "{\"same\":true,\"rev\":%lu,\"boot\":%lu%s}",static_cast<unsigned long>(game->rev),static_cast<unsigned long>(boot),!publicRead&&r.relayWanted?",\"relay\":true":""));return out;}
      Document d(192*1024);
      const uint32_t cueId=failed?0:clipCue.id(*game);
      bool ok=publicRead?publicState(d,*game,package.get(),core,boot,r.now,cueId):
                         privateState(d,*game,package.get(),core,boot,r.now,persisted,freeBytes,pending,failed,timerPending!=0,cueId);
      if(!ok)return error("memory",503);
      if(!publicRead&&!failed&&sourceRetry()&&measureJson(d)+24<=MaxProjection)d["arena"]["canRecoverSource"]=true;
      if(!publicRead&&!failed&&classicReady()&&measureJson(d)+24<=MaxProjection)d["arena"]["canStartClassic"]=true;
      if(!publicRead&&r.relayWanted&&measureJson(d)+16<=MaxProjection)d["relay"]=true;
      if(!publicRead&&pageGame()&&measureJson(d)+64<=MaxProjection){
        d["panel"]=panelRev;auto out=d.createNestedArray("taps");out.add(taps.count);
        for(uint32_t i=taps.count>8?taps.count-8:0;i<taps.count;++i)out.add(taps.last[i%8]);
      }
      if(hardware.input&&measureJson(d)+HardwareStatus::MaxJson<=MaxProjection)hardware.write(d.createNestedObject("hardware"));
      return response(d);
    }
    if(get&&!strcmp(r.route,"scenarios")){
      uint32_t offset=0,limit=16;if(!queryNumber(r.query,"offset",offset,true)||!queryNumber(r.query,"limit",limit,true)||!limit||limit>16)return error("bad_arg");
      Document d(64*1024);auto rows=d.createNestedArray("scenarios");auto p=TaskMemory::make<Package>();if(!p)return error("memory",503);
      auto ids=library.ids();std::sort(ids.begin(),ids.end());if(offset>ids.size())return error("bad_arg");uint32_t at=offset;
      for(;at<ids.size()&&rows.size()<limit;++at){const auto &id=ids[at];size_t bytes=0;uint32_t rev=0;if(!library.load(id.c_str(),*p,&bytes,&rev))continue;auto row=rows.createNestedObject();row["id"]=id;auto meta=row.createNestedObject("meta");projectionText(meta,"title",p->title(),240);meta["questions"]=p->count;meta["size"]=bytes;meta["rev"]=rev;}
      if(at<ids.size())d["next"]=at;d["total"]=ids.size();
      freeBytes=files.free();d["storage"]["free"]=freeBytes;return response(d);
    }
    if(!strcmp(r.route,"scenario")){
      char upload[33]={};
      if(!strcmp(r.method,"POST")){
        uint32_t cancel=0;if(!queryNumber(r.query,"cancel",cancel)||cancel!=1||!queryText(r.query,"upload",upload,sizeof upload)||!clientId(upload))return error("bad_arg");
        if(library.owner==r.device&&!strcmp(library.uploadKey,upload))library.reset();return success();
      }
      char id[16]={};uint32_t offset=0,base=0,final=0;
      if(!queryText(r.query,"id",id,sizeof id)||!identifier(id)||!queryNumber(r.query,"offset",offset,true))return error("bad_arg");
      if(get){
        const char *type="application/x-ndjson; charset=utf-8";
        uint32_t session=0,requestedBoot=0;
        if(!queryNumber(r.query,"base",base,true)||!queryNumber(r.query,"session",session,true)||
           !queryNumber(r.query,"boot",requestedBoot,true))return error("bad_arg");
        if(!session&&!requestedBoot)return slice(packagePath(id),offset,type,base);
        if(!session||!requestedBoot||base)return error("bad_arg");
        uint8_t digest[32];
        {Guard guard(*this);if(!guard.held)return error("busy",503);
          if(!active()||session!=game->sessionId||requestedBoot!=boot||strcmp(id,game->scenario))return error("stale",409);
          memcpy(digest,game->sourceDigest,sizeof digest);
        }
        return slice(sourcePath(session),offset,type,0,digest);
      }
      if(!queryNumber(r.query,"base",base,put)||!queryNumber(r.query,"final",final,true)||final>1)return error("bad_arg");
      if(put){if(!queryText(r.query,"upload",upload,sizeof upload)||!clientId(upload))return error("bad_arg");
        // LittleFS hands out 4 KB blocks. A running game must keep its own room:
        // two checkpoint copies plus growth of the score journal.
        {Guard guard(*this);if(!guard.held)return error("busy",503);library.reserve=active()?GameReserve:4096;}
        const auto outcome=library.upload(r.device,id,offset,r.body,r.length,final!=0,base,r.now,upload);freeBytes=files.free();
        if(!outcome.ok()&&outcome.hasRevision)return sourceConflict(outcome.rev);
        if(final&&outcome.ok())download.path.clear();
        if(!outcome.ok())return error(outcome.error,!strcmp(outcome.error,"conflict")?409:!strcmp(outcome.error,"busy")||!strcmp(outcome.error,"memory")?503:400,outcome.rev);
        Document d(512);d["ok"]=true;d["rev"]=outcome.rev;d["questions"]=outcome.questions;return response(d);}
      if(del){char activeId[16]={};{Guard guard(*this);if(!guard.held)return error("busy",503);if(active())strcpy(activeId,game->scenario);}const auto outcome=library.erase(id,base,activeId);
        if(outcome.ok())download.path.clear();
        freeBytes=files.free();return outcome.ok()?success():error(outcome.error,!strcmp(outcome.error,"conflict")?409:400,outcome.rev);}
    }
    if(get&&!strcmp(r.route,"question")){
      uint32_t q=0,session=0,requestedBoot=0;if(!queryNumber(r.query,"q",q)||!queryNumber(r.query,"session",session)||!queryNumber(r.query,"boot",requestedBoot))return error("bad_arg");
      Guard guard(*this);if(!guard.held)return error("busy",503);if(!active()||session!=game->sessionId||requestedBoot!=boot)return error("stale",409);
      if(!package||q>=package->count)return error("bad_arg");
      Document d(64*1024);d["data"]=package->question(q);
      if(package->questions[q].type==Numeric)
        projectionNumber(d["data"].as<JsonObject>(),"target",package->question(q)["target"].as<double>());
      return response(d);
    }
    if(!strcmp(r.route,"history")){
      uint32_t file=0,offset=0;char fileText[16]={};const bool specific=queryText(r.query,"file",fileText,sizeof fileText);
      if(specific&&(!queryNumber(r.query,"file",file)||!file||!queryNumber(r.query,"offset",offset,true)))return error("bad_arg");
      if(specific){Guard guard(*this);if(!guard.held)return error("busy",503);if(active()&&game->sessionId==file&&(del||game->state!=Finished))return error("locked",409);guard.drop();
        if(get)return history(file,offset);
        if(del){
          // A failed history deletion must leave the 588 rollback copy intact.
          if(!files.remove(summaryPath(file))){
            if(file==LegacyOriginal::Session&&files.exists(summaryPath(file)))return error("storage",500);
            return error("not_found",404);
          }
          if(file==LegacyOriginal::Session&&!LegacyOriginal::forget(files)){
            LegacyOriginal::migrate(files); // if storage is still down, boot will retry from the intact OGS record
            return error("storage",500);
          }
          if(historyIndex&&historyIndex->session==file)historyIndex.reset();
          files.remove(journalPath(file));files.remove(sourcePath(file));freeBytes=files.free();return success();
        }
      }
      else if(get){uint32_t limit=16;if(!queryNumber(r.query,"offset",offset,true)||!queryNumber(r.query,"limit",limit,true)||!limit||limit>16)return error("bad_arg");Document d(128*1024);auto list=d.createNestedArray("games");uint32_t currentSession=0;{Guard guard(*this);if(!guard.held)return error("busy",503);if(active()&&game->state!=Finished)currentSession=game->sessionId;}
        auto paths=files.list("/sg-");std::sort(paths.begin(),paths.end());uint32_t seen=0;
        for(const auto &path:paths){if(path.size()<10||path.compare(path.size()-5,5,".json"))continue;size_t n=files.size(path);if(n>MaxProjection)continue;auto raw=TaskMemory::buffer(n+1);if(!raw)return error("memory",503);if(!files.read(path,0,raw.get(),n))continue;Document item(24*1024);if(deserializeJson(item,static_cast<const char*>(raw.get()),n)||item["session"].as<uint32_t>()==currentSession||(item["rehearsal"]|false))continue;
          if(seen++<offset)continue;auto row=list.createNestedObject();row["file"]=std::to_string(item["session"].as<uint32_t>());row["summary"]=item.as<JsonVariantConst>();
          if(d.overflowed()||measureJson(d)>MaxProjection-32){list.remove(list.size()-1);if(!list.size())return error("limit",413);d["next"]=seen-1;break;}
          if(list.size()>=limit){d["next"]=seen;break;}}
        return response(d);}
    }
    if(!strcmp(r.method,"POST")&&!strcmp(r.route,"cmd"))return commandRequest(r);
    return error("not_found",404);
  }
};

inline Response Service::commandRequest(const Request &request) {
  if(!request.length||request.length>ChunkSize||!utf8(request.body,request.length)||!validEscapes(request.body,request.length))return error("bad_arg");
  const size_t end=objectEnd(request.body,request.length);if(!end)return error("bad_arg");
  for(size_t i=end;i<request.length;++i)if(!whitespace(request.body[i]))return error("bad_arg");
  Document body(48*1024);if(deserializeJson(body,request.body,request.length)||!validStrings(body.as<JsonVariantConst>()))return error("bad_arg");
  const auto cmd=body.as<JsonObjectConst>();const char *cid=cmd["cid"]|"",*op=cmd["op"]|"";
  if(!clientId(cid)||!cmd["n"].is<uint32_t>()||cmd["n"].is<bool>()||!cmd["n"].as<uint32_t>()||!*op)return error("bad_arg");
  const uint32_t number=cmd["n"];uint8_t digest[32];if(!hash||!hash(reinterpret_cast<const uint8_t*>(request.body),request.length,digest))return error("memory",503);
  const bool fresh=!strcmp(op,"session.classic"),retry=!strcmp(op,"session.recover"),adjustClock=!strcmp(op,"timer.correct");
  const bool starting=!strcmp(op,"session.start"),closing=fresh||!strcmp(op,"session.close");
  const bool resume=!strcmp(op,"session.resume");
  if(!request.files&&(starting||closing||retry||(!strcmp(op,"select")&&cmd["replay"].as<bool>())))return error("busy",NeedsFiles);
  TaskMemory::Object<Game> nextGame;TaskMemory::Object<ControllerCore> nextCore;
  TaskMemory::Object<Game> oldGame;TaskMemory::Object<ControllerCore> oldCore;
  uint32_t settings=0;
  {
    Guard guard(*this);if(!guard.held)return error("busy",503);sync(request.now);
    const int duplicate=ledger.check(request.device,cid,number,digest);if(duplicate)return duplicate>0?success(game->rev,true):error("conflict",409);
    if(!scope(cmd))return error("stale",409);
    if((recoveryFailed||request.recoveryBlocked)&&!starting)return error("recovery",409);
    if(resume&&timerCorrectionRev)return error("timer_unsaved",409);
    if(fresh&&!classicReady())return error("locked",409);
    if(retry&&!sourceRetry())return error("bad_phase",409);
    if(busy&&busy(context))return refused("other_mode");
    if(starting&&teamsAllowed&&!teamsAllowed(context,core.teamCount,true))return refused("buttons");
    if(!room()&&!starting&&!closing&&!retry&&!adjustClock&&strcmp(op,"session.pause")&&strcmp(op,"session.finish")&&strcmp(op,"view"))return error("storage",409);
    nextGame=TaskMemory::make<Game>(*game);nextCore=TaskMemory::make<ControllerCore>(core);settings=settingsMark(core);
    if(active()&&(starting||closing)){oldGame=TaskMemory::make<Game>(*game);oldCore=TaskMemory::make<ControllerCore>(core);if(!oldGame||!oldCore)return error("memory",503);}
  }
  if(!nextGame||!nextCore)return error("memory",503);
  TaskMemory::Object<Package> nextPackage;uint32_t createdSession=0;
  Result result=BadArg;int64_t previousNet[MaxTeams]={};const uint32_t previousRev=nextGame->rev;
  if(starting){
    const char *id=cmd["scenario"]|"";if(!identifier(id)||!cmd["rehearsal"].is<bool>()||!cmd["epoch"].is<uint32_t>()||
       (cmd.containsKey("teams")&&!cmd["teams"].is<JsonArrayConst>()))return error("bad_arg");
    const bool replacing=Scenario::active(*nextGame)||recoveryFailed||request.recoveryBlocked||classicProgress(*nextCore);
    if(replacing&&(!cmd["replace"].is<bool>()||!cmd["replace"].as<bool>()))return error("locked",409);
    if(cmd.containsKey("scenarioRev")&&(!cmd["scenarioRev"].is<uint32_t>()||cmd["scenarioRev"].is<bool>()||
       !cmd["scenarioRev"].as<uint32_t>()))return error("bad_arg");
    const auto expected=cmd["scenarioRev"].as<uint32_t>();
    const auto templatePath=packagePath(id);size_t n=0;auto raw=library.bytes(templatePath,n);
    if(!raw){if(expected&&!files.exists(templatePath))return sourceConflict(0);return error("storage",500);}
    if(expected){const uint32_t actual=Library::revisionOf(raw.get(),n);if(actual!=expected)return sourceConflict(actual);}
    nextPackage=TaskMemory::make<Package>();if(!nextPackage)return error("memory",503);
    if(!nextPackage->load(raw.get(),n)||strcmp(nextPackage->id(),id))return error("invalid");
    if(!random)return error("memory",503);
    for(unsigned i=0;i<16;++i){
      const uint32_t candidate=random()|1u;
      if(candidate!=LegacyOriginal::Session&&candidate!=nextGame->sessionId&&
         !files.exists(sourcePath(candidate))&&!files.exists(summaryPath(candidate))&&!files.exists(journalPath(candidate))){
        createdSession=candidate;break;
      }
    }
    if(!createdSession)return error("busy",503);
    if(Scenario::active(*nextGame)){restoreClassic(*nextGame,*nextCore);nextGame->state=Finished;nextCore->live.phase=4;}
    result=start(*nextGame,*nextCore,*nextPackage,createdSession,cmd["epoch"].as<uint32_t>(),cmd["rehearsal"].as<bool>(),request.now,cmd["teams"].as<JsonArrayConst>());
    if(result!=Accepted)return error(resultName(result),409);
    if(!hash(reinterpret_cast<uint8_t*>(raw.get()),n,nextGame->sourceDigest))return error("memory",503);
    if(files.free()<n+GameReserve+Journal::Record*(MaxTeams+2))return error("storage",409);
    const auto path=sourcePath(createdSession),tmp=path+".tmp";
    if(!files.write(tmp,raw.get(),n)||!files.replace(tmp,path)){files.remove(tmp);return error("storage",500);}
    // Read-back evidence is part of source admission, before a score is reset.
    // Package::load takes const input and owns the parsed document. Reuse
    // the upload buffer for read-back instead of allocating a second 96 KiB.
    uint8_t verified[32];
    memset(raw.get(),0,n);
    if(files.size(path)!=n || !files.read(path,0,raw.get(),n) ||
       !hash(reinterpret_cast<uint8_t*>(raw.get()),n,verified) ||
       memcmp(verified,nextGame->sourceDigest,32)){
      files.remove(path);return error("storage",500);
    }
    raw.reset(); // release before archiving the previous session
    if(oldGame&&!recoveryFailed&&!request.recoveryBlocked&&!archive(*oldGame,*oldCore,package.get(),true)){files.remove(path);return error("storage",500);}
  }else if(Scenario::active(*nextGame)){
    if(retry){
      // The files lock covers the read, stage and commit. Work on the same
      // scoped copies as every other host command; never auto-resume a clock.
      nextPackage=TaskMemory::make<Package>();if(!nextPackage)return error("memory",503);
      bool journalOK=false;
      if(!loadSessionSource(*nextGame,*nextCore,*nextPackage,journalOK)||!journalOK||
         !recover(*nextGame,*nextCore,*nextPackage,request.now))return error("source_unavailable",409);
      result=Accepted;
    }else if(fresh){
      // Clear the candidate only. The live board stays unchanged unless the
      // old score can be archived again and the final scope check succeeds.
      restoreClassic(*nextGame,*nextCore);nextGame->state=Off;nextGame->show.closedHall=0;
      nextGame->paused=nextGame->technical=false;
      nextCore->newGame(request.now,true);result=Accepted;
    }else if(!package){
      if(!strcmp(op,"session.finish")){nextGame->state=Finished;nextGame->phase=Resolved;nextGame->paused=false;nextGame->timer.running=nextGame->consult.running=false;project(*nextGame,*nextCore,request.now);result=Accepted;}
      else if(closing&&nextGame->state==Finished){sealClosedHall(*nextGame,*nextCore);restoreClassic(*nextGame,*nextCore);nextGame->state=Off;result=Accepted;}
      else return error(adjustClock?"bad_phase":"invalid",409);
    }else{
      if(!strcmp(op,"select")&&cmd["replay"].as<bool>()){
        if(!integer(cmd["q"],0,nextGame->questions-1)||!journal.net(*nextGame,cmd["q"].as<unsigned>(),previousNet))return error("storage",500);
      }
      result=command(*nextGame,*nextCore,*package,cmd,request.now,!strcmp(op,"select")?previousNet:nullptr,random);
    }
    if(result==Accepted&&closing&&oldGame&&!archive(*oldGame,*oldCore,package.get()))return error("storage",500);
  }else{
    // The common roster editor remains useful before starting a scenario.
    // Core admission preserves all physical pairing and idle-state invariants.
    const int t=cmd["team"]|(-1);
    if(!strcmp(op,"team.rename")&&t>=0&&t<nextCore->teamCount&&cmd["name"].is<const char*>()){
      const char *name=cmd["name"];if(ControllerCore::validName(name,strlen(name))){strcpy(nextCore->teamNames[t],name);result=Accepted;}
    }else if(!strcmp(op,"team.color")&&t>=0&&t<nextCore->teamCount&&Package::validColor(cmd["color"])){
      nextCore->colors[t]=parseColor(cmd["color"]);result=Accepted;
    }else if(!strcmp(op,"team.active")&&t>=0&&t<nextCore->teamCount&&cmd["on"].is<bool>()){
      const uint32_t mask=cmd["on"].as<bool>()?(nextCore->activeMask|(1u<<t)):(nextCore->activeMask&~(1u<<t));
      if(mask&&(nextCore->live.phase==0||nextCore->live.phase==4||nextCore->live.phase==7)){nextCore->activeMask=mask;nextCore->refreshMask();result=Accepted;}
    }else if(!strcmp(op,"team.count")&&integer(cmd["count"],1,MaxTeams))result=nextCore->resizeTeams(cmd["count"])?Accepted:BadPhase;
    else if(!strcmp(op,"team.add")){
      const char *name=cmd["name"]|"";if(ControllerCore::validName(name,strlen(name))&&nextCore->teamCount<MaxTeams&&nextCore->resizeTeams(nextCore->teamCount+1)){strcpy(nextCore->teamNames[nextCore->teamCount-1],name);result=Accepted;}
    }
  }
  if(result!=Accepted){if(createdSession)files.remove(sourcePath(createdSession));return error(resultName(result),409);}
  // Withdrawing the currently presented team ends only that clip. Slot
  // admission/removal rules are unchanged. A later re-enable cannot revive
  // an old cue or give it to a different team's clip.
  if(!strcmp(op,"team.active")&&package&&stageHasClip(*nextGame,*package)&&
     !activeClipSubject(*nextGame,*nextCore)){
    nextGame->view=BlankView;nextGame->show.viewTeam=-1; // even a video logo must stay silent
  }
  Guard guard(*this);if(!guard.held){if(createdSession)files.remove(sourcePath(createdSession));return error("busy",503);}
  sync(request.now);if(!scope(cmd)||(busy&&busy(context))){guard.drop();if(createdSession)files.remove(sourcePath(createdSession));return error("stale",409);}
  // Checking a large source file takes a while. A setting the phone saved in
  // the meantime must survive: the client repeats a busy command by itself.
  if(settingsMark(core)!=settings){guard.drop();if(createdSession)files.remove(sourcePath(createdSession));return error("busy",503);}
  nextCore->lastSequence=core.lastSequence;nextCore->sequenceValid=core.sequenceValid;
  if(fresh&&!classicReady())return error("storage",409);
  // Starting a show may *park* unused hardware; it is not a permanent
  // roster edit. Recheck active pairing at commit, including equal sizes.
  if((starting||nextCore->teamCount!=core.teamCount)&&teamsAllowed&&!teamsAllowed(context,nextCore->teamCount,starting)){
    guard.drop();if(createdSession)files.remove(sourcePath(createdSession));return refused("buttons");
  }
  // A queued DOWN observed before its role entered this roster must
  // never turn into a false start, even in the very same reading phase.
  if(nextCore->inputRound==core.inputRound&&
     (nextCore->teamCount!=core.teamCount||nextCore->activeMask!=core.activeMask)){
    if(Scenario::active(*nextGame))boundary(*nextCore,request.now);
    else nextCore->inputBoundary(request.now);
  }
  // Every accepted intent changes the revision, even a presentation no-op.
  // This also protects commands whose older receipt has left the bounded table.
  if(nextGame->rev<=previousRev){nextGame->rev=previousRev+1;if(!nextGame->rev)++nextGame->rev;}
  nextCore->dirty=true;if(nextCore->generation==core.generation)++nextCore->generation;
  *game=*nextGame;core=*nextCore;ledger.record(request.device,cid,number,digest);
  if(!strcmp(op,"view")){
    if(package&&stageHasClip(*game,*package)&&activeClipSubject(*game,core))clipCue.start(*game);
    else clipCue.clear();
  }else if(!clipCue.id(*game)||starting||closing)clipCue.clear();
  if(adjustClock)timerCorrectionRev=game->rev;
  else if(starting||closing||game->state!=Running)timerCorrectionRev=0;
  if(starting||closing||retry)download.path.clear();
  if(starting||retry){package=std::move(nextPackage);recoveryFailed=false;}else if(closing)package.reset();
  if(retry)storageOK=true; // pending until this newer revision commits
  observe();return success(game->rev);
}
} // namespace Scenario
