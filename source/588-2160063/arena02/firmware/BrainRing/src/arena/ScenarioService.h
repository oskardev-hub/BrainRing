#pragma once
#include "ScenarioCheckpoint.h"
#include "ScenarioJournal.h"
#include "ScenarioProjection.h"
#include "LegacyOriginal.h"
#include "../runtime/OperatorApi.h"

namespace Scenario {
struct Request {
  const char *method="GET",*route="",*query="",*body="";
  size_t length=0;uint32_t device=0,now=0;
};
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
  using Teams=bool(*)(void*,unsigned);using Hash=bool(*)(const uint8_t*,size_t,uint8_t*);
  using Random=uint32_t(*)();
  Files &files;ControllerCore &core;Library library;Journal journal;
  TaskMemory::Object<Game> game;TaskMemory::Object<Package> package;
  CommandLedger ledger;
  uint32_t boot=1,committedRev=0,committedSession=0,committedSeq=1,observedGeneration=0,observedRevision=0;
  bool storageOK=true,recoveryFailed=false;size_t freeBytes=0;
  Acquire acquire=nullptr;Release release=nullptr;Busy busy=nullptr,quiet=nullptr;Teams teamsAllowed=nullptr;
  Hash hash=nullptr;Random random=nullptr;void *context=nullptr;
  Service(Files &f,ControllerCore &c,uint32_t b):files(f),core(c),library(f),journal(f),game(TaskMemory::make<Game>()),boot(b?b:1){freeBytes=f.free();observedGeneration=c.generation;}
  struct Guard {
    Service &s;bool held;
    explicit Guard(Service &service):s(service),held(!s.acquire||s.acquire(s.context)){}
    ~Guard(){drop();}void drop(){if(held&&s.release)s.release(s.context);held=false;}
  };
  bool active()const{return game&&Scenario::active(*game);}
  bool current()const{return game&&!recoveryFailed&&storageOK&&game->rev==committedRev;}
  bool room(unsigned count=2*MaxTeams+2)const {
    if(game&&!active())return true;
    return game&&game->nextSeq<=Journal::MaxEntries-count&&
      (!active()||game->sessionId!=committedSession?game->nextSeq-1:game->nextSeq-committedSeq)+count<JournalCapacity;
  }
  void sync(uint32_t now) {
    if(!game)return;
    // A physical domain transition has already advanced Game.rev, even if a
    // checkpoint completed before the next HTTP snapshot. Persistence must not
    // manufacture a second revision and reject an otherwise fresh verdict.
    if(core.generation!=observedGeneration){if(game->rev==observedRevision||!active()){++game->rev;if(!game->rev)++game->rev;}}
    if(active()&&package)project(*game,core,now);
    observedGeneration=core.generation;observedRevision=game->rev;
  }
  bool scope(JsonObjectConst cmd)const {
    return game&&cmd["boot"].is<uint32_t>()&&cmd["boot"].as<uint32_t>()==boot&&
      cmd["session"].is<uint32_t>()&&cmd["session"].as<uint32_t>()==(active()?game->sessionId:0)&&
      cmd["expectedRev"].is<uint32_t>()&&cmd["expectedRev"].as<uint32_t>()==game->rev;
  }
  bool archive(const Game &g,const ControllerCore &c,const Package *p,bool replaced=false) {
    if(!Scenario::active(g))return true;
    if(!journal.append(g))return false;
    // Rehearsal needs the same power-loss recovery log while it is active,
    // but can never appear among finished, downloadable match histories.
    if(g.rehearsal)return true;
    Document doc(24*1024);if(!summary(doc,g,p,c))return false;
    doc["finished"]=true;doc["replaced"]=replaced;doc["rehearsal"]=g.rehearsal;doc["lastSeq"]=g.nextSeq-1;
    std::string text;serializeJson(doc,text);const auto path=summaryPath(g.sessionId),tmp=path+".tmp";
    return files.write(tmp,text.data(),text.size())&&files.replace(tmp,path);
  }
  bool save(const uint8_t *classic,const ControllerCore &captured,const Game &g,const CommandLedger &commands) {
    if(!journal.append(g))return false;
    if(g.state==Finished&&!archive(g,captured,package&&active()&&game->sessionId==g.sessionId?package.get():nullptr))return false;
    CheckpointStore checkpoint(files);if(!checkpoint.save(classic,g,commands))return false;
    // Immutable source is retained for the active session. Closed history
    // contains its complete score journal and roster; old question text is
    // already in the user-owned library file and is not duplicated forever.
    const uint32_t liveSession=Scenario::active(g)?g.sessionId:0;
    if(committedSession&&committedSession!=liveSession){
      files.remove(sourcePath(committedSession));
      if(files.size(summaryPath(committedSession))==Missing)files.remove(journalPath(committedSession));
    }
    freeBytes=files.free();return true;
  }
  void stored(const Game &g,bool ok) {
    storageOK=ok;if(ok){committedRev=g.rev;committedSession=Scenario::active(g)?g.sessionId:0;committedSeq=g.nextSeq;}
  }
  bool restore(const Game &g,const CommandLedger &commands,uint32_t now) {
    if(!game)return false;*game=g;ledger=commands;package.reset();storageOK=true;recoveryFailed=false;
    committedRev=g.rev;committedSession=Scenario::active(g)?g.sessionId:0;committedSeq=g.nextSeq;
    if(Scenario::active(g)){
      size_t n=0;auto bytes=library.bytes(sourcePath(g.sessionId),n);auto p=TaskMemory::make<Package>();uint8_t digest[32];
      if(bytes&&p&&hash&&hash(reinterpret_cast<uint8_t*>(bytes.get()),n,digest)&&!memcmp(digest,g.sourceDigest,32)&&p->load(bytes.get(),n)&&recover(*game,core,*p,now))package=std::move(p);
      if(!package){game->paused=game->technical=true;game->timer.running=game->consult.running=false;core.live.phase=4;core.live.team=0;core.live.mask=0;core.cueActive=false;storageOK=false;}
      if(!journal.recover(*game)){game->paused=game->technical=true;storageOK=false;recoveryFailed=true;}
    }
    observedGeneration=core.generation;observedRevision=game->rev;freeBytes=files.free();return true;
  }
  Response slice(const std::string &path,uint32_t offset,const char *type) {
    const size_t total=files.size(path);if(total==Missing)return error("not_found",404);
    if(offset>total)return error("bad_arg");Response out;out.total=total;out.type=type;out.length=std::min(size_t(ChunkSize),total-offset);
    out.body=TaskMemory::buffer(out.length+1);if(!out.body)return error("memory",503);
    if(out.length&&!files.read(path,offset,out.body.get(),out.length))return error("storage",500);
    out.body.get()[out.length]=0;return out;
  }
  Response history(uint32_t session,uint32_t offset) {
    const auto path=summaryPath(session);const size_t n=files.size(path);if(n==Missing||n>MaxProjection)return error("not_found",404);
    auto text=TaskMemory::buffer(n+1);if(!text)return error("memory",503);if(!files.read(path,0,text.get(),n))return error("storage",500);text.get()[n]=0;
    Document doc(24*1024);if(deserializeJson(doc,static_cast<const char*>(text.get()),n)||!doc["lastSeq"].is<uint32_t>()||doc["session"].as<uint32_t>()!=session)return error("storage",500);
    if(doc["rehearsal"]|false)return error("not_found",404);
    const uint32_t count=doc["lastSeq"];if(count>Journal::MaxEntries)return error("storage",500);
    auto marks=TaskMemory::buffer(size_t(count)+1);if(!marks)return error("memory",503);
    memset(marks.get(),0,size_t(count)+1);
    // Keep the uint32 table aligned independently of the byte marks.
    auto voidMemory=TaskMemory::buffer(MaxQuestions*sizeof(uint32_t));if(!voidMemory)return error("memory",503);
    auto *voidThrough=reinterpret_cast<uint32_t*>(voidMemory.get());memset(voidThrough,0,MaxQuestions*sizeof(uint32_t));
    if(count&&!journal.each(session,1,count,[&](const JournalEntry &entry){
      if(entry.target&&entry.target<=count)marks.get()[entry.target]=1;
      if((entry.kind==Void||entry.kind==Reset)&&entry.team==-1&&entry.q>=0)voidThrough[entry.q]=entry.seq;return true;
    }))return error("storage",500);
    Response out;out.type="application/x-ndjson; charset=utf-8";out.body=TaskMemory::buffer(ChunkSize+1);if(!out.body)return error("memory",503);
    size_t total=0,copied=0;
    auto emit=[&](const char *bytes,size_t length){
      if(total+length>4u*1024u*1024u)return false;
      if(total+length>offset&&copied<ChunkSize){const size_t start=offset>total?size_t(offset)-total:0;
        const size_t take=std::min(length-start,size_t(ChunkSize)-copied);memcpy(out.body.get()+copied,bytes+start,take);copied+=take;}
      total+=length;return true;
    };
    if(!emit(text.get(),n)||!emit("\n",1))return error("limit",413);
    // LTO may inline this path into the shared HTTP handler. Keep its line
    // scratch off AsyncTCP's stack even when the handler is parsing a package.
    constexpr size_t LineCapacity=1024;
    auto line=TaskMemory::buffer(LineCapacity);if(!line)return error("memory",503);
    if(count&&!journal.each(session,1,count,[&](const JournalEntry &saved){
      JournalEntry entry=saved;
      if(marks.get()[entry.seq])entry.flags|=Undone;
      if(entry.q>=0&&entry.seq<voidThrough[entry.q]){
        if(entry.kind==Award||entry.kind==Penalty||entry.kind==FalseStart||entry.kind==Adjust)entry.flags|=Undone;
        else if(entry.kind==AbilityUse&&entry.delta)entry.flags|=ScoreReversed;
      }
      doc.clear();auto row=doc.to<JsonObject>();journalEntry(row,entry);row["undoable"]=false;
      const size_t bytes=measureJson(doc);if(doc.overflowed()||bytes>=LineCapacity)return false;
      serializeJson(doc,line.get(),LineCapacity);return emit(line.get(),bytes)&&emit("\n",1);
    }))return error("storage",500);
    if(offset>total)return error("bad_arg");out.total=total;out.length=copied;out.body.get()[copied]=0;return out;
  }
  Response commandRequest(const Request &request);
  Response handle(const Request &r) {
    if(!game)return error("memory",503);
    const bool get=!strcmp(r.method,"GET"),put=!strcmp(r.method,"PUT"),del=!strcmp(r.method,"DELETE");
    if(get&&!strcmp(r.route,"hello")){Document d(1024);d["authorized"]=r.device!=0;d["boot"]=boot;auto caps=d.createNestedObject("caps");caps["scenarios"]=1;caps["maxPackage"]=MaxPackage;caps["maxQuestions"]=MaxQuestions;return response(d);}
    const bool publicRead=get&&!strcmp(r.route,"public");if(!r.device&&!publicRead)return error("unauthorized",401);
    if(get&&(publicRead||!strcmp(r.route,"state"))){
      Guard guard(*this);if(!guard.held)return error("busy",503);
      // The inactive generic mode normally projects the shared core. Do not
      // disclose another active mode's hidden score through this endpoint.
      if(quiet&&quiet(context)){
        if(!publicRead)return error("other_mode_active",409);
        Response out;strcpy(out.fallback,R"({"mode":"lamp","view":"logo","teams":[]})");
        out.length=strlen(out.fallback);return out;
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
      if(knownRev&&knownRev==game->rev&&knownBoot==boot){Response out;out.length=size_t(snprintf(out.fallback,sizeof(out.fallback),
        "{\"same\":true,\"rev\":%lu,\"boot\":%lu}",static_cast<unsigned long>(game->rev),static_cast<unsigned long>(boot)));return out;}
      Document d(192*1024);
      bool ok=publicRead?publicState(d,*game,package.get(),core,boot,r.now):privateState(d,*game,package.get(),core,boot,r.now,current(),freeBytes);
      if(!publicRead)d["persist"]["recoveryFailed"]=recoveryFailed;
      if(!ok)return error("memory",503);return response(d);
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
      if(get)return slice(packagePath(id),offset,"application/x-ndjson; charset=utf-8");
      if(!queryNumber(r.query,"base",base,put)||!queryNumber(r.query,"final",final,true)||final>1)return error("bad_arg");
      if(put){if(!queryText(r.query,"upload",upload,sizeof upload)||!clientId(upload))return error("bad_arg");
        const auto outcome=library.upload(r.device,id,offset,r.body,r.length,final!=0,base,r.now,upload);freeBytes=files.free();
        if(!outcome.ok())return error(outcome.error,!strcmp(outcome.error,"conflict")?409:!strcmp(outcome.error,"busy")||!strcmp(outcome.error,"memory")?503:400,outcome.rev);
        Document d(512);d["ok"]=true;d["rev"]=outcome.rev;d["questions"]=outcome.questions;return response(d);}
      if(del){char activeId[16]={};{Guard guard(*this);if(!guard.held)return error("busy",503);if(active())strcpy(activeId,game->scenario);}const auto outcome=library.erase(id,base,activeId);freeBytes=files.free();return outcome.ok()?success():error(outcome.error,!strcmp(outcome.error,"conflict")?409:400,outcome.rev);}
    }
    if(get&&!strcmp(r.route,"question")){
      uint32_t q=0,session=0,requestedBoot=0;if(!queryNumber(r.query,"q",q)||!queryNumber(r.query,"session",session)||!queryNumber(r.query,"boot",requestedBoot))return error("bad_arg");
      Guard guard(*this);if(!guard.held)return error("busy",503);if(!active()||session!=game->sessionId||requestedBoot!=boot)return error("stale",409);
      if(!package||q>=package->count)return error("bad_arg");Document d(64*1024);d["data"]=package->question(q);return response(d);
    }
    if(!strcmp(r.route,"history")){
      uint32_t file=0,offset=0;char fileText[16]={};const bool specific=queryText(r.query,"file",fileText,sizeof fileText);
      if(specific&&(!queryNumber(r.query,"file",file)||!file||!queryNumber(r.query,"offset",offset,true)))return error("bad_arg");
      if(specific){Guard guard(*this);if(!guard.held)return error("busy",503);if(active()&&game->sessionId==file&&(del||game->state!=Finished))return error("locked",409);guard.drop();
        if(get)return history(file,offset);if(del){if(file==LegacyOriginal::Session)LegacyOriginal::forget(files);if(!files.remove(summaryPath(file)))return error("not_found",404);files.remove(journalPath(file));files.remove(sourcePath(file));freeBytes=files.free();return success();}}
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
  const bool starting=!strcmp(op,"session.start"),closing=!strcmp(op,"session.close");
  TaskMemory::Object<Game> nextGame;TaskMemory::Object<ControllerCore> nextCore;
  TaskMemory::Object<Game> oldGame;TaskMemory::Object<ControllerCore> oldCore;
  {
    Guard guard(*this);if(!guard.held)return error("busy",503);sync(request.now);
    const int duplicate=ledger.check(request.device,cid,number,digest);if(duplicate)return duplicate>0?success(game->rev,true):error("conflict",409);
    if(!scope(cmd))return error("stale",409);
    if(recoveryFailed&&!starting)return error("recovery",409);
    if(busy&&busy(context))return error("locked",409);
    if(!room()&&!starting&&!closing&&strcmp(op,"session.pause")&&strcmp(op,"session.finish")&&strcmp(op,"view"))return error("storage",409);
    nextGame=TaskMemory::make<Game>(*game);nextCore=TaskMemory::make<ControllerCore>(core);
    if(active()&&(starting||closing)){oldGame=TaskMemory::make<Game>(*game);oldCore=TaskMemory::make<ControllerCore>(core);if(!oldGame||!oldCore)return error("memory",503);}
  }
  if(!nextGame||!nextCore)return error("memory",503);
  TaskMemory::Object<Package> nextPackage;uint32_t createdSession=0;
  Result result=BadArg;int64_t previousNet[MaxTeams]={};const uint32_t previousRev=nextGame->rev;
  if(starting){
    const char *id=cmd["scenario"]|"";if(!identifier(id)||!cmd["rehearsal"].is<bool>()||!cmd["epoch"].is<uint32_t>()||
       (cmd.containsKey("teams")&&!cmd["teams"].is<JsonArrayConst>()))return error("bad_arg");
    if(Scenario::active(*nextGame)&&(!cmd["replace"].is<bool>()||!cmd["replace"].as<bool>()))return error("locked",409);
    nextPackage=TaskMemory::make<Package>();size_t n=0;auto raw=library.bytes(packagePath(id),n);
    if(!nextPackage||!raw)return error("storage",500);
    if(!nextPackage->load(raw.get(),n)||strcmp(nextPackage->id(),id))return error("invalid");
    if(!random)return error("memory",503);for(unsigned i=0;i<16;++i){uint32_t candidate=random()|1u;if(files.size(sourcePath(candidate))==Missing&&files.size(summaryPath(candidate))==Missing){createdSession=candidate;break;}}
    if(!createdSession)return error("busy",503);
    if(Scenario::active(*nextGame)){restoreClassic(*nextGame,*nextCore);nextGame->state=Finished;nextCore->live.phase=4;}
    result=start(*nextGame,*nextCore,*nextPackage,createdSession,cmd["epoch"].as<uint32_t>(),cmd["rehearsal"].as<bool>(),request.now,cmd["teams"].as<JsonArrayConst>());
    if(result!=Accepted)return error(resultName(result),409);
    if(!hash(reinterpret_cast<uint8_t*>(raw.get()),n,nextGame->sourceDigest))return error("memory",503);
    if(files.free()<n+2*Checkpoint::Size+Journal::Record*(MaxTeams+2))return error("storage",409);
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
    if(oldGame&&!recoveryFailed&&!archive(*oldGame,*oldCore,package.get(),true)){files.remove(path);return error("storage",500);}
  }else if(Scenario::active(*nextGame)){
    if(!package){
      if(!strcmp(op,"session.finish")){nextGame->state=Finished;nextGame->phase=Resolved;nextGame->paused=false;nextGame->timer.running=nextGame->consult.running=false;project(*nextGame,*nextCore,request.now);result=Accepted;}
      else if(closing&&nextGame->state==Finished){restoreClassic(*nextGame,*nextCore);nextGame->state=Off;result=Accepted;}
      else return error("invalid",409);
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
  Guard guard(*this);if(!guard.held){if(createdSession)files.remove(sourcePath(createdSession));return error("busy",503);}
  sync(request.now);if(!scope(cmd)||(busy&&busy(context))){guard.drop();if(createdSession)files.remove(sourcePath(createdSession));return error("stale",409);}
  if(nextCore->teamCount!=core.teamCount&&teamsAllowed&&!teamsAllowed(context,nextCore->teamCount)){guard.drop();if(createdSession)files.remove(sourcePath(createdSession));return error("locked",409);}
  // Every accepted intent changes the revision, even a presentation no-op.
  // This also protects commands whose older receipt has left the bounded table.
  if(nextGame->rev<=previousRev){nextGame->rev=previousRev+1;if(!nextGame->rev)++nextGame->rev;}
  nextCore->dirty=true;if(nextCore->generation==core.generation)++nextCore->generation;
  *game=*nextGame;core=*nextCore;ledger.record(request.device,cid,number,digest);
  if(starting){package=std::move(nextPackage);recoveryFailed=false;}else if(closing)package.reset();
  observedGeneration=core.generation;observedRevision=game->rev;return success(game->rev);
}
} // namespace Scenario
