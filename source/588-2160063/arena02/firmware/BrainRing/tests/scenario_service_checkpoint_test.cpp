#include "../src/arena/ScenarioService.h"
#include "../src/runtime/WebPublic.h"
#include <cassert>
#include <cstdio>
#include <map>
#include <set>
#include <string>
#include <vector>

using namespace Scenario;
struct MemoryFiles:Files {
  std::map<std::string,std::string> files,replicas;
  size_t capacity=512*1024,writeBudget=SIZE_MAX,reads=0,writes=0,readBytes=0;
  bool failRename=false,replicaEnabled=false,alterSummary=false,alterSource=false,replaceTemplateOnWrite=false;
  std::string unreadable;
  size_t size(const std::string &p)override{if(p==unreadable)return Missing;auto i=files.find(p);return i==files.end()?Missing:i->second.size();}
  bool read(const std::string &p,size_t offset,void *out,size_t n)override{
    ++reads;readBytes+=n;auto i=files.find(p);if(i==files.end()||offset>i->second.size()||n>i->second.size()-offset)return false;memcpy(out,i->second.data()+offset,n);return true;
  }
  bool write(const std::string &p,const void *data,size_t n,bool append=false)override{
    ++writes;if(!append)files[p].clear();const size_t count=std::min(n,writeBudget);
    if(count>free())return false;files[p].append(static_cast<const char*>(data),count);
    if(replaceTemplateOnWrite&&p.find(".src.tmp")!=std::string::npos)files[packagePath("demo")]="different template";
    if(alterSource&&p.find(".src.tmp")!=std::string::npos&&count)files[p][0]^=1;
    if(alterSummary&&p.find(".json.tmp")!=std::string::npos){
      auto at=files[p].find("\"score\":7");assert(at!=std::string::npos);files[p][at+8]='9';
    }
    if(writeBudget!=SIZE_MAX)writeBudget-=count;return count==n;
  }
  bool replace(const std::string &a,const std::string &b)override{if(failRename||!files.count(a))return false;files[b]=files[a];files.erase(a);return true;}
  bool truncate(const std::string &p,size_t n)override{auto i=files.find(p);if(i==files.end()||n>i->second.size())return false;i->second.resize(n);return true;}
  bool remove(const std::string &p)override{return files.erase(p)>0;}
  std::vector<std::string> list(const std::string &prefix)override{std::vector<std::string> out;for(auto &v:files)if(v.first.rfind(prefix,0)==0)out.push_back(v.first);return out;}
  size_t free()override{size_t used=0;for(auto &v:files)used+=v.second.size();return used<capacity?capacity-used:0;}
  bool readReplica(const std::string &p,void *out,size_t n)override{auto i=replicas.find(p);if(i==replicas.end()||i->second.size()!=n)return false;memcpy(out,i->second.data(),n);return true;}
  bool writeReplica(const std::string &p,const void *data,size_t n)override{if(!replicaEnabled)return false;replicas[p]=std::string(static_cast<const char*>(data),n);return true;}
  bool hasReplica(const std::string &p)override{return replicas.count(p)!=0;}
};
static const char *source=R"({"format":"brainring.arena","version":1,"id":"demo","title":"Турнір","rules":{"answerSeconds":10,"captureSeconds":10},"blocks":[{"id":"main","questions":[{"id":"one","price":100,"text":"Публічний текст","answer":"Секрет","notes":"Нотатка"},{"id":"two","type":"written","price":200}]}]})";
// The production adapter supplies SHA-256. This deterministic test digest only
// makes distinct request bytes and immutable-source changes observable here.
static bool digest(const uint8_t *data,size_t n,uint8_t *out){for(unsigned k=0;k<8;++k){uint32_t h=2166136261u+k*97u;for(size_t i=0;i<n;++i)h=(h^data[i])*16777619u;ScoreJournal::put(out+4*k,h,4);}return true;}
static uint32_t randomWord(){static uint32_t n=100;return ++n;}
static std::vector<uint8_t> classicBytes(const ControllerCore &live,const Game &g){
  ControllerCore settings=live;if(active(g))restoreClassic(g,settings);
  const auto progress=ClassicProgress::capture(live);Arena::Game arena;uint8_t a[Arena::RecordSize];Arena::encode(arena,a);
  std::vector<uint8_t> bytes(SessionProgress::Size);SessionProgress::encode(settings,progress,a,bytes.data());return bytes;
}
struct Reply {int status;std::string text;bool ok=false,duplicate=false;std::string error;};
static Reply reply(Response &&r){Reply out{r.status,std::string(r.text(),r.length?r.length:strlen(r.text()))};
  StaticJsonDocument<2048> d;if(!deserializeJson(d,out.text)){out.ok=d["ok"]|false;out.duplicate=d["duplicate"]|false;out.error=d["err"]|"";}return out;}
struct Harness {
  MemoryFiles fs;ControllerCore core;Service svc;uint32_t now=100,n=0;std::string last;
  Harness():svc(fs,core,700){svc.hash=digest;svc.random=randomWord;fs.files[packagePath("demo")]=source;}
  Reply raw(const std::string &body,uint32_t device=11){Request r;r.method="POST";r.route="cmd";r.body=body.data();r.length=body.size();r.device=device;r.now=now;return reply(svc.handle(r));}
  Reply cmd(const char *body){Document d(2048);assert(!deserializeJson(d,body));d["cid"]="pc";d["n"]=++n;d["boot"]=svc.boot;d["session"]=svc.active()?svc.game->sessionId:0;d["expectedRev"]=svc.game->rev;last.clear();serializeJson(d,last);return raw(last);}
  void ok(const char *body){auto r=cmd(body);if(!r.ok){fprintf(stderr,"%s -> %d %s\n",body,r.status,r.text.c_str());abort();}}
  Reply get(const char *route,const std::string &query="",uint32_t device=11){Request r;r.route=route;r.query=query.c_str();r.device=device;r.now=now;return reply(svc.handle(r));}
  void begin(bool rehearsal=false){ok(rehearsal?"{\"op\":\"session.start\",\"scenario\":\"demo\",\"epoch\":1000,\"rehearsal\":true}":"{\"op\":\"session.start\",\"scenario\":\"demo\",\"epoch\":1000,\"rehearsal\":false}");}
  bool persist(){Game snapshot=*svc.game;prepareCheckpoint(snapshot,now);auto bytes=classicBytes(core,snapshot);const bool saved=svc.save(bytes.data(),core,snapshot,svc.ledger);svc.stored(snapshot,saved);return saved;}
  void hit(int t){assert(Scenario::press(*svc.game,core,*svc.package,t,now)==1);}
};

static void classicReplacement(){
  // A phone-hosted game is not the home screen, even though no scenario
  // is active. Neither a quick game nor a rehearsal may silently wipe it.
  Harness h;
  const char *start=R"({"op":"session.start","scenario":"demo","epoch":3000,"rehearsal":false})";
  const char *rehearse=R"({"op":"session.start","scenario":"demo","epoch":3000,"rehearsal":true,"replace":false})";
  const char *replace=R"({"op":"session.start","scenario":"demo","epoch":3000,"rehearsal":false,"replace":true})";
  h.core.scores[0]=600;h.core.scores[1]=300;h.core.scores[2]=h.core.scores[3]=400;
  h.core.question=38;h.core.lamp.mode=false;
  h.get("state");assert(h.cmd(start).error=="locked"&&h.cmd(rehearse).error=="locked");
  assert(h.cmd(R"({"op":"session.start","scenario":"demo","epoch":3000,"rehearsal":true,"replace":1})").error=="locked");
  assert(!h.svc.active()&&h.core.scores[0]==600&&h.core.scores[1]==300&&h.core.scores[2]==400&&h.core.scores[3]==400);
  Document d(16*1024);
  assert(!deserializeJson(d,h.get("state").text)&&d["classicProgress"]==true&&d["question"]==38);
  assert(h.get("public","",0).text.find("classicProgress")==std::string::npos);
  const auto rev=h.svc.game->rev;
  h.core.button(false,++h.now); // opening does not increment core.generation
  assert(h.cmd(replace).error=="stale"&&h.svc.game->rev!=rev&&h.core.live.phase==2);
  assert(h.core.scores[0]==600&&!h.svc.active());
  h.core.finishGame(++h.now);h.get("state");h.ok(replace);assert(h.svc.active()&&h.core.scores[0]==0);
  Harness zero;zero.core.question=2;zero.get("state");
  assert(zero.cmd(start).error=="locked"&&!zero.svc.active()); // scoreless but in progress
  Harness clean;assert(!deserializeJson(d,clean.get("state").text)&&d["classicProgress"]==false);
  clean.ok(start);assert(clean.svc.active());
  Harness blocked;blocked.svc.recoveryFailed=true;
  assert(blocked.cmd(start).error=="locked"&&!blocked.svc.active());blocked.ok(replace);
  // The host opens a question during storage admission. Do not apply a
  // snapshot of a reading game over that already open capture window.
  Harness race;race.core.lamp.mode=false;race.get("state");
  struct Race {int calls=0;Harness *target;} flags{0,&race};
  race.svc.context=&flags;race.svc.acquire=[](void *context){
    auto &state=*static_cast<Race*>(context);
    if(++state.calls==2)state.target->core.button(false,++state.target->now);
    return true;
  };
  assert(race.cmd(start).error=="stale"&&!race.svc.active()&&race.core.live.phase==2);
  // The phone saves a setting while the lamp checks a large source file.
  Harness late;late.core.lamp.mode=false;late.get("state");
  Race setting{0,&late};late.svc.context=&setting;late.svc.acquire=[](void *context){
    auto &state=*static_cast<Race*>(context);
    if(++state.calls==2){state.target->core.points=7;state.target->core.lastSequence=77;state.target->core.sequenceValid=true;}
    return true;
  };
  {const auto r=late.cmd(start);assert(r.status==503&&r.error=="busy"&&!late.svc.active()&&late.core.points==7);}
  for(const auto &f:late.fs.files)assert(f.first.find(".src")==std::string::npos);
  late.svc.acquire=nullptr;assert(late.raw(late.last).ok&&late.svc.active()&&late.core.lastSequence==77);
  late.ok(R"({"op":"session.finish"})");late.ok(R"({"op":"session.close"})");assert(late.core.points==7);
  puts("PASS Classic replacement: protected scores and progress, recovery, late confirmation, phase race and clean start");
}

static void commandsSourceAndReplay(){
  classicReplacement();
  Harness h;assert(h.get("state","",0).status==401);assert(h.get("public","",0).status==200);
  h.core.scores[0]=8956;h.svc.quiet=[](void *){return true;};
  auto quiet=h.get("public","",0);
  assert(quiet.status==200&&quiet.text.find("8956")==std::string::npos&&quiet.text.find("score")==std::string::npos);
  {StaticJsonDocument<512> d;assert(!deserializeJson(d,quiet.text));
   assert(d["quiet"]==true&&d["boot"]==700&&d["rev"]==0&&d["session"]==0&&d["teams"].size()==0);}
  assert(h.get("state").status==409);
  h.svc.quiet=nullptr;
  for(bool lamp:{false,true}){
    // The Classic v2 endpoint alone knows whether scores are visible. A
    // parallel poll must not leak names/scores or mimic active quiet mode.
    h.core.lamp.mode=lamp;auto standby=h.get("public","",0);
    StaticJsonDocument<4096> d;assert(!deserializeJson(d,standby.text));
    assert(standby.text.find("8956")==std::string::npos&&d["teams"].is<JsonArray>()&&d["teams"].size()==0);
    assert(!strcmp(d["mode"]|"",lamp?"lamp":"classic")&&!d.containsKey("quiet"));
    assert(d["boot"]==700&&d["session"]==0&&d.containsKey("rev"));
    auto host=h.get("state");assert(host.text.find("8956")!=std::string::npos);
  }
  h.core.lamp.mode=false;h.core.scores[0]=0;
  assert(h.raw("{}").status==400);h.begin();const uint32_t session=h.svc.game->sessionId;
  assert(h.fs.files[sourcePath(session)]==source&&h.svc.package&&h.svc.active());assert(h.persist());
  h.ok("{\"op\":\"next\"}");h.ok("{\"op\":\"next\"}");h.hit(0);
  h.ok("{\"op\":\"judge\",\"q\":0,\"team\":0,\"ok\":true}");const auto accepted=h.last;
  assert(h.core.scores[0]==100&&h.raw(accepted).duplicate&&h.core.scores[0]==100);
  auto altered=accepted;const auto at=altered.find("\"ok\":true");assert(at!=std::string::npos);altered.replace(at,9,"\"ok\":false");assert(h.raw(altered).error=="conflict");
  assert(h.persist());
  // Editing the library template cannot change the active source or answer.
  std::string changed=source;auto price=changed.find("\"price\":100");changed.replace(price,11,"\"price\":999");h.fs.files[packagePath("demo")]=changed;
  assert(h.svc.package->questions[0].price==100&&h.fs.files[sourcePath(session)]==source);
  assert(h.get("question","q=0&session="+std::to_string(session)+"&boot=699").error=="stale");
  assert(h.get("question","q=0&session="+std::to_string(session)+"&boot=700").text.find("Секрет")!=std::string::npos);
  assert(h.get("public","",0).text.find("Секрет")==std::string::npos);
  h.ok("{\"op\":\"select\",\"q\":1}");h.ok("{\"op\":\"question.close\",\"q\":1}");
  h.ok("{\"op\":\"select\",\"q\":0,\"replay\":true}");h.ok("{\"op\":\"next\"}");h.hit(0);
  h.ok("{\"op\":\"judge\",\"q\":0,\"team\":0,\"ok\":true}");assert(h.core.scores[0]==200);
  h.ok("{\"op\":\"question.void\",\"q\":0}");assert(h.core.scores[0]==0&&h.svc.game->questionNet[0]==0);assert(h.persist());
  h.ok("{\"op\":\"session.start\",\"scenario\":\"demo\",\"epoch\":2000,\"rehearsal\":false,\"replace\":true}");
  assert(h.svc.game->sessionId!=session&&h.svc.package->questions[0].price==999&&h.core.scores[0]==0);
  assert(h.fs.files.count(summaryPath(session)));assert(h.persist());assert(!h.fs.files.count(sourcePath(session)));
  puts("PASS service authorization/scoping, duplicate and conflicting intent, immutable source, replay full net, explicit replacement");
}

static void transactionalUploadAndFaults(){
  MemoryFiles files;files.files[packagePath("demo")]=source;Library library(files);const uint32_t base=library.revision(packagePath("demo"));
  assert(library.upload(1,"demo",0,source,30,false,base,1,"pc-a").ok());
  assert(!library.upload(2,"demo",30,source+30,strlen(source)-30,true,base,2,"pc-a").ok());
  assert(!library.upload(1,"demo",30,source+30,strlen(source)-30,true,base,2,"other-tab").ok());
  assert(!library.upload(1,"demo",30,source+30,strlen(source)-30,true,base+1,2,"pc-a").ok());
  assert(files.files[packagePath("demo")]==source);
  std::string newer=source;newer.insert(newer.size()-1,",\"author\":\"other\"");files.files[packagePath("demo")]=newer;
  const auto conflict=library.upload(1,"demo",30,source+30,strlen(source)-30,true,base,3,"pc-a");assert(!conflict.ok()&&!strcmp(conflict.error,"conflict")&&files.files[packagePath("demo")]==newer);
  const auto newBase=library.revision(packagePath("demo"));
  assert(library.upload(1,"demo",0,source,30,false,newBase,4,"next").ok());files.writeBudget=12;
  assert(!library.upload(1,"demo",30,source+30,strlen(source)-30,true,newBase,5,"next").ok());
  assert(files.files[packagePath("demo")]==newer&&!files.files.count(Library::Stage));
  files.writeBudget=SIZE_MAX;files.failRename=true;assert(!library.upload(1,"demo",0,source,strlen(source),true,newBase,6,"rename").ok());assert(files.files[packagePath("demo")]==newer);
  Harness h;h.fs.failRename=true;assert(!h.cmd("{\"op\":\"session.start\",\"scenario\":\"demo\",\"epoch\":1000,\"rehearsal\":false}").ok);
  assert(!h.svc.active());for(const auto &file:h.fs.files)assert(file.first.find(".src.tmp")==std::string::npos);
  assert(h.get("scenarios","offset=123456789012345678901234567890").status==400);
  puts("PASS upload client/tab/base fences, partial/rename cuts preserve prior package, failed source admission leaves no orphan");
}

static void editorRevisionFences(){
  Harness h;const auto path=packagePath("demo");
  std::string a=source;a.insert(a.size()-1,",\"extension\":\""+std::string(ChunkSize,'a')+"\"");
  std::string b=a;b.replace(b.find("\"price\":100")+8,3,"999");assert(a.size()==b.size());
  h.fs.files[path]=a;const auto base=h.svc.library.revision(path);
  const auto read="id=demo&base="+std::to_string(base);
  assert(h.get("scenario",read).text==a.substr(0,ChunkSize));
  h.begin();const uint32_t session=h.svc.game->sessionId;
  h.ok(R"({"op":"score.adjust","team":0,"delta":41})");
  h.fs.files[path]=b;const auto latest=h.svc.library.revision(path);
  const auto confirm="{\"op\":\"session.start\",\"scenario\":\"demo\",\"epoch\":8,\"rehearsal\":false,\"replace\":true,\"scenarioRev\":";
  const auto action=std::string(confirm)+std::to_string(base)+"}";
  const auto conflict=h.get("scenario",read+"&offset="+std::to_string(ChunkSize));
  assert(conflict.status==409&&conflict.error=="conflict"&&conflict.text.find(std::to_string(latest))!=std::string::npos);
  assert(h.cmd(action.c_str()).error=="conflict"&&h.core.scores[0]==41&&h.svc.game->sessionId==session);
  const auto active="id=demo&session="+std::to_string(session);
  assert(h.get("scenario",active+"&boot=700").text==a.substr(0,ChunkSize));
  const auto tail="&offset="+std::to_string(ChunkSize);
  h.fs.readBytes=0;
  assert(h.get("scenario",active+"&boot=700"+tail).text==a.substr(ChunkSize));
  assert(h.fs.readBytes==a.size()-ChunkSize);
  const auto updated="id=demo&base="+std::to_string(latest);
  assert(h.get("scenario",updated).text==b.substr(0,ChunkSize));
  h.fs.readBytes=0;assert(h.get("scenario",updated+tail).text==b.substr(ChunkSize));
  assert(h.fs.readBytes==b.size()-ChunkSize);
  h.fs.files[path][ChunkSize+1]='x';assert(h.get("scenario",updated+tail).error=="conflict");
  h.fs.files[path]=b;
  assert(h.get("scenario",active+"&boot=699").error=="stale");
  assert(h.get("scenario",active).error=="bad_arg");
  assert(h.get("scenario","id=other&session="+std::to_string(session)+"&boot=700").error=="stale");
  assert(h.get("scenario","id=demo").text==b.substr(0,ChunkSize)); // 588 client
  assert(h.get("scenario",active+"&boot=700",0).status==401);
  const auto accepted=std::string(confirm)+std::to_string(latest)+"}";
  h.ok(accepted.c_str());assert(h.svc.package->questions[0].price==999);
  assert(h.get("scenario",active+"&boot=700").error=="stale");
  // Another editor removed the template. Report the actual revision 0 on
  // conflict, but never claim deletion for an unrelated wrong upload key.
  h.fs.files.erase(path);
  const auto gone=h.cmd(accepted.c_str());assert(gone.status==409&&gone.text.find("\"rev\":0")!=std::string::npos);
  assert(h.get("scenario",read).text.find("\"rev\":0")!=std::string::npos);
  Request put;put.method="PUT";put.route="scenario";put.device=11;put.now=100;put.body=source;put.length=strlen(source);
  auto query=read+"&upload=edit&final=1&offset=1";put.query=query.c_str();
  auto wrong=reply(h.svc.handle(put));assert(wrong.error=="conflict"&&wrong.text.find("\"rev\"")==std::string::npos);
  query=read+"&upload=edit&final=1&offset=0";put.query=query.c_str();
  auto removed=reply(h.svc.handle(put));assert(removed.status==409&&removed.text.find("\"rev\":0")!=std::string::npos);
  assert(!h.fs.files.count(path));
  puts("PASS editor: no mixed chunks, stale start, or substituted session source; deletion conflict reports rev 0");
}

static void partialFinalRecovery(){
  Harness h;h.begin();h.ok(R"({"op":"score.adjust","team":0,"delta":100})");
  h.ok(R"({"op":"view","view":"final"})");h.ok(R"({"op":"session.finish"})");
  h.ok(R"({"op":"final.next"})");assert(h.persist()&&h.svc.current());
  const auto id=h.svc.game->sessionId;
  for(unsigned n=0;n<2;++n){
    std::vector<uint8_t> bytes(Checkpoint::Size);
    assert(CheckpointStore(h.fs).load(bytes.data()));
    ControllerCore core;ClassicProgress classic;Arena::Game arena;Game game;CommandLedger ledger;
    assert(Checkpoint::decode(bytes.data(),core,classic,arena,game,ledger,0));
    Service reboot(h.fs,core,701+n);reboot.hash=digest;reboot.random=randomWord;
    assert(reboot.restore(game,ledger,30)&&reboot.package);
    assert(reboot.game->sessionId==id&&reboot.game->state==Finished&&core.scores[0]==100);
    assert(reboot.game->view==FinalView&&reboot.game->show.finalShown==1);
    // SettingsRuntime sees !scenarioCurrentLocked() after recover() and
    // schedules this new revision without waiting for another host command.
    assert(reboot.storageOK&&!reboot.current());
    Game copy=*reboot.game;prepareCheckpoint(copy,40);
    auto settings=classicBytes(core,copy);
    const bool ok=reboot.save(settings.data(),core,copy,reboot.ledger);
    reboot.stored(copy,ok);assert(ok&&reboot.current());
  }
}
static void combinedCheckpointRecovery(){
  partialFinalRecovery();
  Harness h;h.begin();h.ok("{\"op\":\"next\"}");h.ok("{\"op\":\"next\"}");h.hit(0);h.now+=3000;
  assert(h.persist());const uint32_t session=h.svc.game->sessionId;
  std::vector<uint8_t> original(Checkpoint::Size);CheckpointStore checkpoint(h.fs);assert(checkpoint.load(original.data()));
  Game committed;ControllerCore restored;ClassicProgress classic;Arena::Game arena;CommandLedger ledger;
  assert(Checkpoint::decode(original.data(),restored,classic,arena,committed,ledger,0));
  assert(committed.timer.remaining==7000&&committed.timer.running&&restored.scores[0]==0);
  h.ok("{\"op\":\"judge\",\"q\":0,\"team\":0,\"ok\":true}");assert(h.core.scores[0]==100);
  // Journal flush succeeds, but the newer checkpoint has not committed yet.
  assert(h.svc.journal.append(*h.svc.game));assert(h.fs.size(journalPath(session))>Journal::Header);
  Service reboot(h.fs,restored,701);reboot.hash=digest;reboot.random=randomWord;
  assert(reboot.restore(committed,ledger,30));assert(reboot.game->paused&&reboot.game->technical&&!reboot.game->timer.running);
  assert(restored.scores[0]==0&&reboot.game->phase==Answer&&reboot.game->timer.remaining==7000);
  assert(h.fs.size(journalPath(session))==Journal::Header); // speculative award was truncated
  StaticJsonDocument<256> resume;resume["op"]="session.resume";
  assert(Scenario::command(*reboot.game,restored,*reboot.package,resume.as<JsonObjectConst>(),40)==Accepted);
  assert(timerLeft(reboot.game->timer,40)==7000);

  // A completely written record is either old or new across every critical
  // envelope boundary, including a failure of the atomic final rename.
  Game next=committed;next.rev+=7;auto settings=classicBytes(restored,next);
  const auto baseline=h.fs;std::vector<size_t> cuts={0,1,3,4,23,24,Checkpoint::CoreOffset+20,Checkpoint::GameOffset-1,Checkpoint::GameOffset,Checkpoint::LedgerOffset,Checkpoint::Size-4,Checkpoint::Size-1};
  for(size_t cut:cuts){MemoryFiles cutFs=baseline;cutFs.writeBudget=cut;CheckpointStore store(cutFs);assert(!store.save(settings.data(),next,ledger));std::vector<uint8_t> actual(Checkpoint::Size);assert(store.load(actual.data()));assert(actual==original);}
  MemoryFiles renamed=baseline;renamed.failRename=true;CheckpointStore noRename(renamed);assert(!noRename.save(settings.data(),next,ledger));std::vector<uint8_t> actual(Checkpoint::Size);assert(noRename.load(actual.data())&&actual==original);
  MemoryFiles redundant=baseline;redundant.replicaEnabled=true;redundant.writeBudget=0;CheckpointStore replicas(redundant);assert(replicas.save(settings.data(),next,ledger));assert(replicas.load(actual.data()));assert(Checkpoint::Number::number(actual.data()+4)>Checkpoint::Number::number(original.data()+4));
  // CRC and bounded identifier checks reject damage before a package is used.
  auto corrupt=original;corrupt[Checkpoint::GameOffset+10]^=1;assert(!Checkpoint::valid(corrupt.data()));
  Game malformed=committed;memset(malformed.scenario,'x',sizeof malformed.scenario);Checkpoint::encode(settings.data(),malformed,ledger,4,corrupt.data());
  assert(!Checkpoint::decode(corrupt.data(),restored,classic,arena,next,ledger,0));
  puts("PASS combined checkpoint atomic cuts, independent replica, speculative log truncation, timer/score/ledger recovery");
}

static void compactJournalAndCapacity(){
  MemoryFiles files;files.files[packagePath("large")]=std::string(MaxPackage,'x');files.files[sourcePath(77)]=std::string(MaxPackage,'x');
  // Both session slots coexist with the maximum package and its immutable copy.
  files.files[CheckpointStore::path(0)]=std::string(Checkpoint::Size,'x');files.files[CheckpointStore::path(1)]=std::string(Checkpoint::Size,'x');
  Game g;g.state=Running;g.sessionId=77;g.teams=32;g.questions=300;
  Journal journal(files);assert(journal.append(g));
  const auto before=files.writes;
  for(unsigned q=0;q<300;++q){for(unsigned t=0;t<32;++t)append(g,Award,int(t),int(q),100);assert(journal.append(g));}
  assert(g.nextSeq==9601&&files.writes-before==300); // one flush per complete settlement, not 32
  assert(files.size(journalPath(77))==Journal::Header+9600*Journal::MinRecord);
  assert(files.free()>=2*Checkpoint::Size);
  const auto reads=files.reads;int64_t net[MaxTeams];assert(journal.net(g,0,net));for(auto score:net)assert(score==100);
  assert(files.reads-reads<100); // chunked scan, not one file-open per record
  Journal cold(files);assert(cold.recover(g));JournalEntry entry;assert(cold.read(77,9600,entry)&&entry.seq==9600&&entry.team==31&&entry.q==299&&entry.delta==100);

  // A host downloading the scores must not make the flash scan and render
  // all 9,600 verdicts twice for every 8 KiB page. Late corrections still
  // affect earlier pages, including rows crossing a response boundary.
  append(g,Undo,11,9,-100,300,"Перегляд");append(g,Void,-1,95);assert(journal.append(g));
  files.files[summaryPath(77)]=R"({"session":77,"lastSeq":9602})";
  ControllerCore core;Service service(files,core,911);const size_t start=files.readBytes;
  std::string rows;size_t total=0;
  do{
    auto part=service.history(77,uint32_t(rows.size()));
    assert(part.status==200&&part.length&&(!total||total==part.total));
    total=part.total;rows.append(part.text(),part.length);
  }while(rows.size()<total);
  assert(rows.size()==total&&total>64*ChunkSize);
  const size_t bytesRead=files.readBytes-start;
  assert(bytesRead<10*files.size(journalPath(77))&&!service.historyIndex);
  for(size_t offset:{size_t(0),19*ChunkSize+47,size_t(9),ChunkSize,31*ChunkSize-1}){
    auto part=service.history(77,uint32_t(offset));
    assert(part.status==200&&part.total==total&&part.length==ChunkSize);
    assert(!memcmp(part.text(),rows.data()+offset,part.length));
  }
  auto &lastByte=files.files[journalPath(77)].back();lastByte^=1;
  assert(service.history(77,uint32_t(total-1)).status==500);
  lastByte^=1;
  auto tail=service.history(77,uint32_t(total-17));
  assert(tail.status==200&&tail.length==17&&!memcmp(tail.text(),rows.data()+total-17,17));
  size_t at=rows.find('\n')+1;
  for(unsigned seq=1;seq<g.nextSeq;++seq){
    const auto end=rows.find('\n',at);assert(end!=std::string::npos);
    StaticJsonDocument<1024> row;assert(!deserializeJson(row,rows.data()+at,end-at));
    assert(row["seq"]==seq&&row["undoable"]==false);
    assert(row["undone"]==(seq==300||(seq-1)/32==95));at=end+1;
  }
  assert(at==total);
  printf("PASS paged history: %zu B JSONL, %zu B read from flash; out-of-order seeks, late undo/void and CRC\n",total,bytesRead);

  // Every cut in a multirecord append can be retried; committed prefix remains
  // valid, and no sequence is silently skipped or duplicated.
  MemoryFiles small;Game base;base.state=Running;base.sessionId=9;base.teams=4;base.questions=3;
  Journal original(small);append(base,Award,0,0,10);assert(original.append(base));const auto preserved=small;
  Game extended=base;append(extended,Adjust,1,0,-3,0,"Причина");append(extended,Award,2,1,25);
  const size_t added=2*Journal::MinRecord+strlen(extended.journal[1].reason);
  for(size_t cut=0;cut<added;++cut){MemoryFiles broken=preserved;broken.writeBudget=cut;Journal writer(broken);assert(!writer.append(extended));broken.writeBudget=SIZE_MAX;assert(writer.append(extended));Journal verify(broken);assert(verify.recover(extended));assert(verify.read(9,3,entry)&&entry.delta==25);}
  // Reordering complete records is detected by sequence-bound CRC, even though
  // the sequence number itself is implicit in the compact file format.
  small=preserved;Journal writer(small);assert(writer.append(extended));auto &raw=small.files[journalPath(9)];raw[Journal::Header+1]^=1;Journal bad(small);assert(!bad.recover(extended));
  printf("PASS compact journal: 9600 awards in %zu bytes, batch flush/read, every torn-tail byte, committed CRC refusal\n",Journal::Header+9600*Journal::MinRecord);
}

static void rehearsalsHistoryAndPages(){
  Harness h;h.begin(true);const auto rehearsal=h.svc.game->sessionId;assert(h.persist());
  h.ok("{\"op\":\"score.adjust\",\"team\":0,\"delta\":5}");h.ok("{\"op\":\"session.finish\"}");assert(h.persist());
  assert(!h.fs.files.count(summaryPath(rehearsal)));assert(h.get("history","file="+std::to_string(rehearsal)).status==404);
  h.ok("{\"op\":\"session.close\"}");assert(h.persist());assert(!h.fs.files.count(journalPath(rehearsal))&&!h.fs.files.count(sourcePath(rehearsal)));
  assert(h.core.scores[0]==5); // closing a rehearsal does not erase its board
  h.ok(R"({"op":"session.start","scenario":"demo","epoch":1000,"rehearsal":false,"replace":true})");h.ok(R"({"op":"next"})");
  for(unsigned i=0;i<210;++i){h.ok("{\"op\":\"score.adjust\",\"q\":0,\"team\":0,\"delta\":1,\"reason\":\"Correction\"}");if(i%20==0)assert(h.persist());}
  h.ok("{\"op\":\"question.close\",\"q\":0}");h.ok("{\"op\":\"question.void\",\"q\":0}");h.ok("{\"op\":\"session.finish\"}");assert(h.persist());
  const uint32_t session=h.svc.game->sessionId;const auto first=reply(h.svc.history(session,0));assert(first.status==200&&first.text.size()==ChunkSize);
  std::string exported;size_t offset=0,total=0;do{auto part=h.svc.history(session,uint32_t(offset));assert(part.status==200);if(!total)total=part.total;assert(total==part.total);exported.append(part.text(),part.length);offset+=part.length;}while(offset<total);
  assert(exported.size()==total&&total>ChunkSize&&exported.find("\"undone\":true")!=std::string::npos);
  size_t lines=0;for(char c:exported)if(c=='\n')++lines;assert(lines==h.svc.game->nextSeq); // summary plus every audit entry
  size_t lineStart=0;unsigned lineIndex=0;
  while(lineStart<exported.size()){const size_t end=exported.find('\n',lineStart);assert(end!=std::string::npos);Document parsed(24*1024);
    assert(!deserializeJson(parsed,exported.data()+lineStart,end-lineStart));
    if(!lineIndex)assert(parsed["session"].as<uint32_t>()==session);else assert(parsed["seq"].as<uint32_t>()==lineIndex);
    ++lineIndex;lineStart=end+1;}
  assert(h.svc.history(session,uint32_t(total+1)).status==400);
  // History rows must own copied strings after each temporary source buffer
  // has been destroyed. Multiple pages exercise allocator reuse and bounds.
  const std::string summary=h.fs.files[summaryPath(session)];std::string wideName;for(unsigned i=0;i<40;++i)wideName+="Ж";
  for(unsigned i=0;i<22;++i){Document item(24*1024);assert(!deserializeJson(item,summary));item["session"]=9000+i;auto teams=item["teams"].to<JsonArray>();
    for(unsigned t=0;t<32;++t){auto team=teams.createNestedObject();team["name"]=wideName;team["color"]="#ffaabb";team["score"]=int(t);}
    std::string row;serializeJson(item,row);h.fs.files[summaryPath(9000+i)]=row;}
  std::set<uint32_t> histories;uint32_t historyPage=0;
  do{const auto r=h.get("history","offset="+std::to_string(historyPage));assert(r.status==200&&r.text.size()<=MaxProjection);Document d(96*1024);assert(!deserializeJson(d,r.text));
    for(JsonObjectConst row:d["games"].as<JsonArrayConst>()){const uint32_t id=row["summary"]["session"];assert(histories.insert(id).second);
      if(id>=9000)assert(!strcmp(row["summary"]["teams"][31]["name"].as<const char*>(),wideName.c_str()));}
    if(!d.containsKey("next"))break;const uint32_t next=d["next"];assert(next>historyPage);historyPage=next;
  }while(true);assert(histories.size()==23);
  // Library listing pages are bounded even with long UTF-8 titles.
  for(unsigned i=0;i<35;++i){Document doc(4096);assert(!deserializeJson(doc,source));const auto id="p"+std::to_string(100+i);doc["id"]=id;doc["title"]=std::string(500,'a');std::string text;serializeJson(doc,text);h.fs.files[packagePath(id.c_str())]=text;}
  std::set<std::string> ids;uint32_t page=0;do{const auto r=h.get("scenarios","offset="+std::to_string(page));assert(r.status==200&&r.text.size()<=MaxProjection);Document d(24*1024);assert(!deserializeJson(d,r.text));for(JsonObjectConst row:d["scenarios"].as<JsonArrayConst>()){assert(strlen(row["meta"]["title"].as<const char*>())<=240);assert(ids.insert(row["id"].as<const char*>()).second);}if(!d.containsKey("next"))break;const uint32_t next=d["next"];assert(next>page);page=next;}while(true);assert(ids.size()==36);
  puts("PASS rehearsal exclusion/cleanup, chunked complete history with compensations, bounded paginated scenario library");
}

static Reply recoveredCommand(Service &service,const char *op,bool replacement=false){
  Document d(1024);d["op"]=op;d["cid"]="recovered";d["n"]=uint32_t(service.game->rev+1000);d["boot"]=service.boot;
  d["session"]=service.active()?service.game->sessionId:0;d["expectedRev"]=service.game->rev;
  if(!strcmp(op,"session.start")){d["scenario"]="demo";d["epoch"]=3000;d["rehearsal"]=false;d["replace"]=replacement;}
  if(!strcmp(op,"score.adjust")){d["team"]=0;d["delta"]=10;}
  std::string body;serializeJson(d,body);Request r;r.method="POST";r.route="cmd";r.body=body.data();r.length=body.size();r.device=11;r.now=100;return reply(service.handle(r));
}
static void recoverExactSessionSource(){
  Harness h;const auto item=packagePath("demo");
  std::string original=source;original.insert(original.size()-1,",\"extension\":\""+std::string(ChunkSize,'a')+"\"");
  h.fs.files[item]=original;
  h.begin();h.ok(R"({"op":"score.adjust","team":0,"delta":7})");
  h.ok(R"({"op":"next"})");h.ok(R"({"op":"next"})");h.hit(1);h.now+=2345;
  assert(h.persist());
  Game saved=*h.svc.game;prepareCheckpoint(saved,h.now);const auto path=sourcePath(saved.sessionId);
  const auto history=journalPath(saved.sessionId);
  for(int fault=0;fault<=9;++fault){
    MemoryFiles fs=h.fs;
    if(!fault)fs.files.erase(path);else fs.files[path]="broken session";
    if(fault==1)fs.replaceTemplateOnWrite=true;
    if(fault==2)fs.writeBudget=23;
    if(fault==3)fs.failRename=true;
    if(fault==4)fs.unreadable=path+".tmp";
    if(fault==5)fs.alterSource=true;
    if(fault==6)fs.files[history][Journal::Header+1]^=1;
    if(fault==7)fs.files[summaryPath(saved.sessionId)]="closed session";
    if(fault==8)fs.files.erase(item);
    if(fault==9)fs.capacity-=fs.free()-original.size(); // enough for this copy, not for the next checkpoint
    const auto before=fs.files;
    ControllerCore copy=h.core;Service reboot(fs,copy,701);reboot.hash=digest;reboot.random=randomWord;
    assert(reboot.restore(saved,h.svc.ledger,30));
    assert(reboot.game->paused&&reboot.game->technical&&!reboot.game->timer.running);
    assert(copy.scores[0]==7&&reboot.game->q==0&&reboot.game->player==1&&reboot.game->timer.remaining==7655);
    assert(!fs.files.count(path+".tmp")&&fs.files.at(history)==before.at(history));
    if(fault>=2){
      assert(!reboot.package&&!reboot.storageOK&&!recoveredCommand(reboot,"session.resume").ok);
      assert(fs.files==before);continue;
    }
    assert(reboot.package&&reboot.storageOK&&fs.files.at(path)==original&&fs.files.at(item)==(fault?"different template":original));
    fs.files.erase(item); // future edits cannot affect the recovered show's source
    std::string all;
    for(size_t offset=0;offset<original.size();offset+=ChunkSize){
      const auto query="id=demo&boot=701&session="+std::to_string(saved.sessionId)+"&offset="+std::to_string(offset);
      Request r;r.route="scenario";r.query=query.c_str();r.device=11;r.now=40;
      auto out=reply(reboot.handle(r));assert(out.status==200);all+=out.text;
    }
    assert(all==original&&recoveredCommand(reboot,"session.resume").ok);
    assert(timerLeft(reboot.game->timer,100)==7655&&reboot.game->timer.running);
    assert(reboot.game->sessionId==saved.sessionId&&copy.scores[0]==7&&reboot.game->nextSeq==saved.nextSeq);
  }
  puts("PASS exact session source recovery: missing/corrupt copy, 2 chunks, frozen answer + scores, TOCTOU + 8 faults");
}

static void recoveryFaultAdmission(){
  Harness missing;missing.begin();missing.ok("{\"op\":\"score.adjust\",\"team\":0,\"delta\":7}");assert(missing.persist());
  Game saved=*missing.svc.game;prepareCheckpoint(saved,missing.now);const auto commands=missing.svc.ledger;
  missing.fs.files[sourcePath(saved.sessionId)]="corrupt source";
  // Same name, id, size and valid format; a new price is a different show.
  auto &changed=missing.fs.files[packagePath("demo")];changed.replace(changed.find("100"),3,"101");
  ControllerCore copy=missing.core;Service withoutPackage(missing.fs,copy,701);withoutPackage.hash=digest;withoutPackage.random=randomWord;
  assert(withoutPackage.restore(saved,commands,0)&&!withoutPackage.package&&!withoutPackage.recoveryFailed&&copy.scores[0]==7);
  assert(!recoveredCommand(withoutPackage,"session.resume").ok);
  assert(recoveredCommand(withoutPackage,"session.finish").ok&&copy.scores[0]==7);
  assert(recoveredCommand(withoutPackage,"session.close").ok&&!withoutPackage.active());
  assert(copy.scores[0]==7&&missing.fs.files.at(summaryPath(saved.sessionId)).find("\"score\":7")!=std::string::npos);
  auto finished=classicBytes(copy,*withoutPackage.game);
  assert(withoutPackage.save(finished.data(),copy,*withoutPackage.game,withoutPackage.ledger));
  std::vector<uint8_t> buffer(Checkpoint::Size);CheckpointStore store(missing.fs);assert(store.load(buffer.data()));
  ControllerCore after;ClassicProgress classic;Arena::Game arena;Game closed;CommandLedger receipts;
  assert(Checkpoint::decode(buffer.data(),after,classic,arena,closed,receipts,0));
  assert(!active(closed)&&after.scores[0]==7);

  Harness damaged;damaged.begin();damaged.ok("{\"op\":\"score.adjust\",\"team\":0,\"delta\":9}");assert(damaged.persist());
  Game old=*damaged.svc.game;prepareCheckpoint(old,damaged.now);auto &bytes=damaged.fs.files[journalPath(old.sessionId)];bytes[Journal::Header+1]^=1;const std::string retained=bytes;
  ControllerCore score=damaged.core;Service fault(damaged.fs,score,702);fault.hash=digest;fault.random=randomWord;
  assert(fault.restore(old,damaged.svc.ledger,0)&&fault.recoveryFailed&&!fault.current());
  assert(recoveredCommand(fault,"score.adjust").error=="recovery"&&score.scores[0]==9&&bytes==retained);
  auto fresh=classicBytes(score,*fault.game);
  assert(!fault.save(fresh.data(),score,*fault.game,fault.ledger)&&bytes==retained);
  Request state;state.route="state";state.device=11;const auto response=reply(fault.handle(state));Document d(64*1024);assert(!deserializeJson(d,response.text)&&d["persist"]["recoveryFailed"].as<bool>());
  assert(recoveredCommand(fault,"session.start",true).ok&&!fault.recoveryFailed&&score.scores[0]==0);
  fresh=classicBytes(score,*fault.game);
  assert(fault.save(fresh.data(),score,*fault.game,fault.ledger));
  assert(damaged.fs.files.at(journalPath(old.sessionId))==retained&&damaged.fs.files.at(sourcePath(old.sessionId))==source);
  puts("PASS missing-source safe finish vs damaged-journal recovery admission; failed records survive save and explicit replacement");
}

static void archiveIntegrity(){
  Harness h;h.fs.files[journalPath(17)]="unattached history";
  h.svc.random=[]()->uint32_t{static uint32_t value=15;return value+=2;};
  h.begin();const uint32_t id=h.svc.game->sessionId;assert(id!=17);
  h.ok(R"({"op":"score.adjust","team":0,"delta":7})");
  assert(h.persist());h.ok(R"({"op":"session.finish"})");
  h.fs.alterSummary=true;
  assert(!h.persist()&&!h.fs.files.count(summaryPath(id)));
  assert(h.cmd(R"({"op":"session.close"})").error=="storage"&&h.svc.active());
  assert(h.core.scores[0]==7&&h.fs.files.at(journalPath(17))=="unattached history");
  h.fs.alterSummary=false;assert(h.persist());
  const auto good=h.fs.files.at(summaryPath(id));assert(good.find("\"score\":7")!=std::string::npos);
  h.fs.alterSummary=true;assert(!h.persist()&&h.fs.files.at(summaryPath(id))==good);
  puts("PASS verified archive before rename, old archive retained, orphan log never reused");
}

// Audit 588->593 risk 1: a confirmation decided on game A must never act on
// game B that replaced it (other pult, phone, restart). Only A's scope is sent.
static Reply scoped(Harness &h,const char *op,uint32_t boot,uint32_t session,uint32_t rev,const char *extra=""){
  std::string body=std::string("{\"cid\":\"phone\",\"n\":")+std::to_string(++h.n)+",\"op\":\""+op+"\",\"boot\":"+std::to_string(boot)+
    ",\"session\":"+std::to_string(session)+",\"expectedRev\":"+std::to_string(rev)+extra+"}";
  h.last=body;return h.raw(body,12);
}
static void lateConfirmationOnReplacedGame(){
  Harness h;h.begin();h.ok("{\"op\":\"score.adjust\",\"team\":0,\"delta\":30}");
  const uint32_t boot=h.svc.boot,a=h.svc.game->sessionId,aRev=h.svc.game->rev;
  h.ok("{\"op\":\"session.start\",\"scenario\":\"demo\",\"epoch\":2000,\"rehearsal\":false,\"replace\":true}");
  const uint32_t b=h.svc.game->sessionId,bRev=h.svc.game->rev;assert(a!=b&&h.core.scores[0]==0);
  auto finish=scoped(h,"session.finish",boot,a,aRev);assert(finish.status==409&&finish.error=="stale");
  auto adjust=scoped(h,"score.adjust",boot,a,aRev,",\"team\":0,\"delta\":100,\"q\":-1");assert(adjust.error=="stale");
  assert(h.svc.game->state==Running&&h.svc.game->sessionId==b&&h.svc.game->rev==bRev&&h.core.scores[0]==0);
  // A revision older than B's latest is stale too (late reply, second pult acted).
  h.ok("{\"op\":\"score.adjust\",\"team\":1,\"delta\":5}");
  assert(scoped(h,"score.adjust",boot,b,bRev,",\"team\":0,\"delta\":100,\"q\":-1").error=="stale"&&h.core.scores[0]==0);
  // A restarted lamp (new boot) refuses the old boot even for the same session.
  assert(scoped(h,"session.finish",boot+1,b,h.svc.game->rev).error=="stale"&&h.svc.game->state==Running);
  // The current scope works, once; the repeated identical body is a duplicate, not a second action.
  auto now=scoped(h,"score.adjust",boot,b,h.svc.game->rev,",\"team\":0,\"delta\":7,\"q\":-1");assert(now.ok&&h.core.scores[0]==7);
  auto again=h.raw(h.last,12);assert(again.ok&&again.duplicate&&h.core.scores[0]==7);
  puts("PASS late confirmation: replaced game, old revision and old boot refused; current scope accepted once");
}

static void persistencePoll(){
  Harness h;h.begin();const auto rev=h.svc.game->rev;
  const auto query="rev="+std::to_string(rev)+"&boot=700&persist=";
  Document d(64*1024);
  auto poll=[&](int previous){const auto out=h.get("state",query+std::to_string(previous));assert(out.status==200&&!deserializeJson(d,out.text));};
  poll(1);assert(d["persist"]["pending"]==true&&d["persist"]["ok"]==false);
  poll(2);assert(d["same"]==true);
  h.fs.failRename=true;assert(!h.persist());
  poll(2);assert(d["persist"]["pending"]==false&&d["persist"]["ok"]==false);
  poll(0);assert(d["same"]==true);
  h.fs.failRename=false;assert(h.persist());
  poll(0);assert(d["persist"]["pending"]==false&&d["persist"]["ok"]==true);
  poll(1);assert(d["same"]==true&&h.svc.game->rev==rev);
  puts("PASS persistence status refresh after async failure/retry without invalidating the game revision");
}

static void archiveHandoff(){
  Harness h;h.begin();h.ok(R"({"op":"score.adjust","team":0,"delta":7})");assert(h.persist());
  h.ok(R"({"op":"score.adjust","team":0,"delta":2})");
  // The settings worker has captured +9 but has not acquired the files lock.
  Game old=*h.svc.game;prepareCheckpoint(old,h.now);const auto commands=h.svc.ledger;
  const auto oldCore=h.core;auto bytes=classicBytes(oldCore,old);const auto id=old.sessionId;
  h.ok(R"({"op":"score.adjust","team":0,"delta":3})");
  h.ok(R"({"op":"session.start","scenario":"demo","epoch":1000,"rehearsal":false,"replace":true})");
  const auto archived=h.fs.files.at(journalPath(id));assert(h.svc.history(id,0).status==200);
  const auto saved=h.fs.files.at(summaryPath(id));assert(saved.find("\"score\":12")!=std::string::npos);
  const bool ok=h.svc.save(bytes.data(),oldCore,old,commands);h.svc.stored(old,ok);
  assert(!ok&&h.fs.files.at(journalPath(id))==archived);
  // Retry the current board with a temporarily unreadable old summary.
  h.fs.unreadable=summaryPath(id);assert(h.persist());h.fs.unreadable.clear();
  assert(h.fs.files.at(journalPath(id))==archived&&h.fs.files.at(summaryPath(id))==saved);
  assert(h.svc.history(id,0).status==200&&h.svc.current());
  puts("PASS late settings worker and temporary summary read failure cannot destroy a replaced game's journal");
}

static void explicitClassicRestart(){
  archiveHandoff();
  // A close on its own must keep scores, as on 602. Starting from zero
  // requires a distinct intent and an already durable non-rehearsal result.
  Harness preserve;preserve.begin();
  preserve.ok(R"({"op":"score.adjust","team":0,"delta":7})");
  preserve.ok(R"({"op":"session.finish"})");assert(preserve.persist());
  preserve.ok(R"({"op":"session.close"})");assert(preserve.core.scores[0]==7&&!preserve.svc.active());

  Harness h;h.core.points=2;h.core.answerSeconds=12;h.begin();
  const auto id=h.svc.game->sessionId,boot=h.svc.boot;
  auto start=[&](){return scoped(h,"session.classic",boot,id,h.svc.game->rev);};
  auto offered=[&](){const auto r=h.get("state");Document d(64*1024);assert(r.status==200&&!deserializeJson(d,r.text));return d["arena"]["canStartClassic"].as<bool>();};
  h.ok(R"({"op":"score.adjust","team":0,"delta":7})");
  h.ok(R"({"op":"session.pause"})");
  assert(!offered()&&!start().ok&&h.svc.game->paused&&h.core.scores[0]==7);
  h.ok(R"({"op":"session.finish"})");
  assert(!offered()&&!start().ok&&h.svc.active()&&h.core.scores[0]==7);
  h.fs.failRename=true;assert(!h.persist());assert(!offered()&&!start().ok);
  h.fs.failRename=false;assert(h.persist()&&offered());
  assert(h.get("public","",0).text.find("canStartClassic")==std::string::npos);
  const auto saved=h.fs.files.at(summaryPath(id));assert(saved.find("\"score\":7")!=std::string::npos);
  const auto rev=h.svc.game->rev;
  assert(scoped(h,"session.classic",boot+1,id,rev).error=="stale");
  assert(scoped(h,"session.classic",boot,id+1,rev).error=="stale");
  assert(scoped(h,"session.classic",boot,id,rev-1).error=="stale");
  h.fs.alterSummary=true;
  assert(start().error=="storage"&&h.svc.active()&&h.core.scores[0]==7);
  assert(h.fs.files.at(summaryPath(id))==saved);
  h.fs.alterSummary=false;
  const auto log=journalPath(id);const auto original=h.fs.files.at(log);
  h.fs.files.at(log).back()^=1;const auto damaged=h.fs.files.at(log);
  assert(start().error=="storage"&&h.svc.active()&&h.core.scores[0]==7);
  assert(h.fs.files.at(log)==damaged&&h.fs.files.at(summaryPath(id))==saved);
  h.fs.files.at(log)=original;h.fs.unreadable=log;
  assert(start().error=="storage"&&h.svc.active()&&h.core.scores[0]==7);
  h.fs.unreadable.clear();assert(h.fs.files.at(log)==original);
  const std::string name=h.core.teamNames[0];const auto mask=h.core.activeMask;
  const auto issued=start();assert(issued.ok&&!issued.duplicate);
  assert(!h.svc.active()&&!h.core.live.phase&&h.core.question==1&&h.core.points==2&&h.core.answerSeconds==12);
  assert(h.core.scores[0]==0&&h.core.activeMask==mask&&name==h.core.teamNames[0]);
  const auto receipt=h.last;
  assert(h.persist()&&h.fs.files.at(summaryPath(id))==saved);
  // A delayed retry cannot clear points earned in the new classic game.
  h.core.scores[0]=11;
  assert(h.raw(receipt,12).duplicate&&h.core.scores[0]==11);
  assert(scoped(h,"session.classic",boot,id,rev).error=="stale"&&h.core.scores[0]==11);

  Harness rehearsal;rehearsal.begin(true);rehearsal.ok(R"({"op":"session.finish"})");
  assert(rehearsal.persist());assert(!rehearsal.cmd(R"({"op":"session.classic"})").ok&&rehearsal.svc.active());
  puts("PASS explicit zero-score classic start requires a durable result; legacy close preserves scores, archive failures and stale retries never clear them");
}


static void closedHallPolicy(){
  Harness h;h.svc.bindClassicHall();h.begin();
  h.ok(R"({"op":"score.adjust","q":-1,"team":0,"delta":100})");
  h.ok(R"({"op":"view","view":"final"})");h.ok(R"({"op":"session.finish"})");
  h.ok(R"({"op":"view","view":"blank"})");
  h.ok(R"({"op":"session.close"})");
  const uint32_t id=h.svc.game->sessionId;
  assert(!h.svc.active()&&h.core.hallHeld()&&h.core.scores[0]==100&&h.persist());
  assert(h.fs.files.at(summaryPath(id)).find("\"score\":100")!=std::string::npos);

  ControllerCore detached=h.core;detached.newGame(101,true);
  assert(!detached.hallHeld()&&h.core.hallHeld()&&h.core.scores[0]==100);
  h.core.finishGame(102);
  uint8_t frames[WebPublic::FrameSize];
  WebPublic::capture(frames,h.core,102,42,false);
  for(unsigned page=0;page<2;++page){ // same encoder used for read-only UDP
    auto frame=frames+page*PublicProjection::Size;assert(frame[11]==0);
    for(unsigned i=20;i<63;++i)assert(!frame[i]);
  }
  assert(h.persist());
  std::vector<uint8_t> data(Checkpoint::Size);CheckpointStore store(h.fs);
  assert(store.load(data.data()));
  auto cold=TaskMemory::make<ControllerCore>();auto g=TaskMemory::make<Game>();
  ClassicProgress classic;Arena::Game arena;CommandLedger ledger;
  assert(Checkpoint::decode(data.data(),*cold,classic,arena,*g,ledger,103));
  Service restored(h.fs,*cold,701);restored.bindClassicHall();
  assert(restored.restore(*g,ledger,103)&&cold->hallHeld()&&cold->scores[0]==100);
  assert(cold->button(false,104)==8&&!cold->hallHeld()&&cold->scores[0]==0);
  // A fully revealed final is public under the usual Classic policy. Active
  // team count can be smaller than the count of physical role slots.
  Harness full;full.svc.bindClassicHall();full.begin();
  full.ok(R"({"op":"team.active","team":2,"on":false})");
  full.ok(R"({"op":"team.active","team":3,"on":false})");
  full.ok(R"({"op":"view","view":"final"})");full.ok(R"({"op":"session.finish"})");
  full.ok(R"({"op":"final.next"})");full.ok(R"({"op":"final.next"})");
  full.ok(R"({"op":"session.close"})");assert(!full.core.hallHeld());
  puts("PASS closed final hold: raw public frames, detached reset, real checkpoint, host restart, fully revealed active lineup");
}

static void timerCorrection(){
  const char *fixture=R"({"format":"brainring.arena","version":1,"id":"demo",
    "rules":{"answerSeconds":120,"captureSeconds":120,"writeSeconds":120,"queue":true},
    "abilities":[{"id":"help","effect":"consult","value":10,"grant":1}],
    "blocks":[{"id":"main","questions":[{"id":"buzz","type":"buzzer","price":100},
      {"id":"write","type":"written","price":200},{"id":"bid","type":"auction","price":100,
       "auction":{"stake":"points","win":"price+bid","min":50,"max":1000}}]}]})";
  const auto cold=[](Harness &after,const Harness &before,uint32_t boot){
    after.now=500000;after.n=before.n;after.fs=before.fs;after.svc.boot=boot;
    ClassicProgress progress;Arena::Game arena;Game g;CommandLedger ledger;
    std::vector<uint8_t> bytes(Checkpoint::Size);CheckpointStore store(after.fs);
    assert(store.load(bytes.data())&&Checkpoint::decode(bytes.data(),after.core,progress,arena,g,ledger,after.now));
    assert(after.svc.restore(g,ledger,after.now));
  };
  const auto inspect=[](Harness &h,const char *lane,uint32_t cap,uint32_t remaining,bool pending){
    Document doc(64*1024);
    assert(!deserializeJson(doc,h.get("state").text));
    const auto arena=doc["arena"].as<JsonObjectConst>();
    auto caps=arena["timerCorrection"].as<JsonObjectConst>();
    assert(caps.size()==1&&caps[lane]==cap);
    const auto clock=arena[!strcmp(lane,"consult")?"consult":"timer"].as<JsonObjectConst>();
    assert(clock["running"]==false&&clock["left"]==remaining&&clock["total"]==cap);
    assert(doc["persist"]["pending"]==pending);
    assert(h.get("public","",0).text.find("timerCorrection")==std::string::npos);
  };
  const auto correct=[](int q,const char *lane,const char *value){
    return std::string("{\"op\":\"timer.correct\",\"q\":")+std::to_string(q)+",\"clock\":\""+lane+
            "\",\"remainingMs\":"+value+"}";
  };
  for(Phase ph:{Open,Answer,Writing,Bidding})for(bool consult:{false,true}){
    if(consult&&ph==Open)continue;
    Harness live;live.fs.files[packagePath("demo")]=fixture;live.begin();
    live.ok(R"({"op":"score.adjust","q":-1,"team":0,"delta":211})");
    live.ok(R"({"op":"score.adjust","q":-1,"team":1,"delta":63})");
    const int q=ph==Writing?1:ph==Bidding?2:0,other=q==2?0:q+1;
    const auto select=std::string("{\"op\":\"select\",\"q\":")+std::to_string(q)+"}";
    live.ok(select.c_str());live.ok(R"({"op":"next"})");
    if(ph==Answer){live.hit(1);assert(Scenario::press(*live.svc.game,live.core,*live.svc.package,2,live.now)==0);}
    assert(live.svc.game->phase==ph);
    assert(live.cmd(correct(q,"main","5000").c_str()).error=="bad_phase");
    if(consult)live.ok(R"({"op":"ability.use","team":1,"ability":"help"})");
    assert(live.persist());
    const char *lane=consult?"consult":"main",*otherLane=consult?"main":"consult";
    const uint32_t cap=consult?10000:120000;
    const auto room=live.svc.game->timer.remaining;
    const auto id=live.svc.game->sessionId,next=live.svc.game->nextSeq,mask=live.core.activeMask;
    const auto owner=live.svc.game->player,chooser=live.svc.game->chooser;
    const auto queued=live.svc.game->queueCount;
    assert(live.cmd(correct(q,lane,"0").c_str()).error=="bad_phase");
    live.ok(R"({"op":"session.pause"})");
    assert(live.cmd(correct(q,lane,"2000").c_str()).error=="bad_phase"); // manual pause
    assert(live.get("state").text.find("timerCorrection")==std::string::npos);

    Harness h;cold(h,live,701);
    inspect(h,lane,cap,cap,true);
    assert(h.svc.game->q==q&&h.svc.game->phase==ph&&h.svc.game->player==owner&&h.core.activeMask==mask);
    assert(h.cmd(correct(other,lane,"0").c_str()).error=="stale");
    assert(h.cmd(correct(q,otherLane,"0").c_str()).error=="bad_phase");
    for(const char *v:{"-1","true","1.5","\"7000\"","null","86400001"})
      assert(h.cmd(correct(q,lane,v).c_str()).error=="bad_arg");
    assert(h.cmd(correct(q,"unknown","123").c_str()).error=="bad_arg");
    const auto sourceName=sourcePath(id);
    assert(h.fs.files.count(sourceName));const auto src=h.fs.files.at(sourceName);
    h.fs.files.erase(sourceName);h.fs.files.erase(packagePath("demo"));
    Harness missing;cold(missing,h,701);
    assert(!missing.svc.package&&missing.get("state").text.find("timerCorrection")==std::string::npos);
    assert(missing.cmd(correct(q,lane,"0").c_str()).error=="bad_phase");
    h.fs.files[sourceName]=src;

    const auto writes=h.fs.writes;
    h.ok(correct(q,lane,"0").c_str());inspect(h,lane,cap,0,true);
    h.ok(correct(q,lane,std::to_string(cap).c_str()).c_str());inspect(h,lane,cap,cap,true);
    h.ok(correct(q,lane,"0").c_str());const auto receipt=h.last;
    assert(h.fs.writes==writes&&h.svc.game->nextSeq==next&&!h.svc.current());
    assert(h.raw(receipt).duplicate); // retry of the exact POST before flush
    Document stale(2048);assert(!deserializeJson(stale,receipt));stale["n"]=++h.n;
    std::string late;serializeJson(stale,late);
    assert(h.raw(late).error=="stale");
    assert(h.persist()&&h.svc.current());
    inspect(h,lane,cap,0,false);
    assert(h.fs.writes==writes+1); // one real checkpoint, no synthetic score/journal entry
    Harness first;cold(first,h,702);inspect(first,lane,cap,0,true);
    assert(first.raw(receipt).duplicate&&first.persist()); // lost ACK across reboot
    Harness second;cold(second,first,703);inspect(second,lane,cap,0,true);
    assert(second.svc.game->technical&&second.svc.game->phase==ph&&second.svc.game->sessionId==id&&
           second.svc.game->q==q&&second.svc.game->player==owner&&second.svc.game->chooser==chooser&&
           second.svc.game->queueCount==queued&&second.svc.game->nextSeq==next&&second.core.activeMask==mask);
    assert(second.core.scores[0]==211&&second.core.scores[1]==63);
    assert(!tick(*second.svc.game,second.core,*second.svc.package,second.now));
    second.ok(R"({"op":"session.resume"})");
    assert(tick(*second.svc.game,second.core,*second.svc.package,second.now));
    assert(!tick(*second.svc.game,second.core,*second.svc.package,second.now));
    assert(second.svc.game->nextSeq==next&&second.core.scores[0]==211&&second.core.scores[1]==63);
    if(consult){
      assert(second.svc.game->consultTeam==-1&&!second.svc.game->consult.running);
      assert(second.svc.game->phase==ph&&second.svc.game->timer.running&&
             timerLeft(second.svc.game->timer,second.now)==room);
    }else{
      assert(!second.svc.game->timer.running&&second.svc.game->timer.remaining==0);
      assert(second.svc.game->phase==(ph==Open?Resolved:ph==Writing?Entry:ph));
      if(ph==Answer)assert(second.svc.game->answerExpired);
      if(ph==Bidding)assert(!second.svc.game->bidsClosed);
    }
  }
  puts("PASS scoped timer correction: active lanes, stale/malformed/missing source, consult 0→max→0, pending and replay, two cold restores, one expiry without scoring");
}

static void timerSaveFence(){
  Harness h;h.begin();h.ok(R"({"op":"score.adjust","q":-1,"team":0,"delta":7})");
  h.ok(R"({"op":"next"})");h.ok(R"({"op":"next"})");h.hit(1);assert(h.persist());
  const auto restoreFromRunning=[&]{
    Game snapshot=*h.svc.game;prepareCheckpoint(snapshot,h.now);
    assert(h.svc.restore(snapshot,h.svc.ledger,++h.now)&&h.svc.game->technical);
  };
  const auto get=[&](const std::string &query=""){
    Document d(64*1024);assert(!deserializeJson(d,h.get("state",query,12).text));return d;
  };
  const auto pending=[&]{
    auto d=get();const auto gate=d["arena"]["timerCorrectionPending"];
    assert(gate.is<bool>());return gate.as<bool>();
  };
  const auto resume=[&](uint32_t device,const char *cid,uint32_t rev){
    Document d(1024);d["op"]="session.resume";d["cid"]=cid;d["n"]=++h.n;
    d["boot"]=h.svc.boot;d["session"]=h.svc.game->sessionId;d["expectedRev"]=rev;
    std::string bytes;serializeJson(d,bytes);return h.raw(bytes,device);
  };
  const auto flush=[&](Game g,const CommandLedger &ledger){
    prepareCheckpoint(g,h.now);const auto bytes=classicBytes(h.core,g);
    const bool ok=h.svc.save(bytes.data(),h.core,g,ledger);h.svc.stored(g,ok);assert(ok);
  };
  h.ok(R"({"op":"session.pause"})");assert(!h.svc.current());
  h.ok(R"({"op":"session.resume"})"); // manual pause does not depend on flash
  restoreFromRunning();assert(!h.svc.current()&&!pending());
  h.ok(R"({"op":"session.resume"})"); // neither does a plain, durable cold restore
  restoreFromRunning();

  const Game beforeEdit=*h.svc.game;
  const auto beforeReceipt=h.svc.ledger;
  h.ok(R"({"op":"timer.correct","q":0,"clock":"main","remainingMs":2487})");
  const auto firstReceipt=h.last; const Game first=*h.svc.game;const auto firstLedger=h.svc.ledger;
  assert(pending()&&h.raw(firstReceipt).duplicate);
  assert(resume(12,"other",beforeEdit.rev).error=="stale");
  assert(resume(12,"other",first.rev).error=="timer_unsaved");
  flush(beforeEdit,beforeReceipt);
  assert(pending()&&resume(12,"other",first.rev).error=="timer_unsaved");
  h.fs.writeBudget=0;assert(!h.persist());h.fs.writeBudget=SIZE_MAX;
  assert(pending()&&!h.svc.storageOK&&resume(12,"other",first.rev).error=="timer_unsaved");

  // A second accepted edit remains blocked after a successful older flush.
  h.ok(R"({"op":"timer.correct","q":0,"clock":"main","remainingMs":0})");
  flush(first,firstLedger);
  assert(pending()&&h.svc.game->timer.remaining==0);
  const auto zero=*h.svc.game;const auto zeroLedger=h.svc.ledger;
  h.ok(R"({"op":"view","view":"blank"})");
  const auto statusRev="rev="+std::to_string(h.svc.game->rev)+"&persist=2";
  assert(get(statusRev+"&timerGate=1")["same"]==true);
  flush(zero,zeroLedger); // same timer saved, newer unrelated scene still pending
  assert(!h.svc.current()&&!pending());
  auto refreshed=get(statusRev+"&timerGate=1");
  assert(refreshed["persist"]["pending"]==true&&!refreshed["arena"]["timerCorrectionPending"].as<bool>());
  assert(get(statusRev+"&timerGate=0")["same"]==true);
  assert(get(statusRev)["same"]==true); // old clients keep their status semantics
  assert(get(statusRev+"&timerGate=2")["same"].isNull()); // outside the boolean range isn't an acknowledgement
  assert(get(statusRev+"&timerGate=true")["same"].isNull());
  assert(h.get("state","timerGate=1",0).status==401);
  Document hall(1024);assert(!deserializeJson(hall,h.get("public",statusRev+"&timerGate=2",0).text));
  assert(hall["same"]==true&&h.get("public","",0).text.find("timerCorrectionPending")==std::string::npos);
  assert(resume(12,"other",h.svc.game->rev).ok);
  assert(tick(*h.svc.game,h.core,*h.svc.package,h.now)&&!tick(*h.svc.game,h.core,*h.svc.package,h.now));
  assert(h.core.scores[0]==7&&h.svc.game->answerExpired);

  // A discarded pending edit doesn't leak into a different session. A late
  // callback from the retired session can't acknowledge the new clock edit.
  h.ok(R"({"op":"judge","q":0,"team":1,"ok":true})");
  h.ok(R"({"op":"next"})");h.ok(R"({"op":"next"})");assert(h.persist());restoreFromRunning();
  h.ok(R"({"op":"timer.correct","q":1,"clock":"main","remainingMs":3000})");
  assert(pending());const auto abandoned=*h.svc.game;
  h.ok(R"({"op":"session.finish"})");assert(!h.svc.timerCorrectionRev);
  h.ok(R"({"op":"session.start","scenario":"demo","epoch":1001,"rehearsal":false,"replace":true})");
  h.ok(R"({"op":"next"})");h.ok(R"({"op":"next"})");h.hit(1);assert(h.persist());
  restoreFromRunning();assert(!pending());
  h.ok(R"({"op":"timer.correct","q":0,"clock":"main","remainingMs":1500})");
  h.svc.stored(abandoned,true);
  assert(pending()&&resume(13,"next",h.svc.game->rev).error=="timer_unsaved");
  assert(h.persist()&&!pending()&&resume(13,"next",h.svc.game->rev).ok);
  puts("PASS authoritative clock fence: normal cold/manual, other client, stale/failed saves, view after durable, zero and replacement");
}

static void explicitClipCue(){
  const char *fixture=R"({"format":"brainring.arena","version":1,"id":"demo",
    "intro":{"type":"video","src":"opening.mp4"},"logo":{"type":"video","src":"opening.mp4"},
    "teams":[{"name":"Хвиля","video":{"type":"video","src":"wave.mp4"},"photo":{"type":"video","src":"wave.mp4"}},
             {"name":"Обрій","video":{"type":"video","src":"horizon.mp4"}},{"name":"Соколи"}],
    "blocks":[{"id":"main","questions":[{"id":"one","price":100,"text":"Питання","answer":"HOST_SECRET"}]}]})";
  Harness h;h.fs.files[packagePath("demo")]=fixture;h.begin();
  const auto open=R"({"op":"view","view":"intro"})",team=R"({"op":"view","view":"team","team":0})";
  const auto read=[](Harness &v,bool hall,const std::string &query=""){
    Document d(64*1024);const auto r=v.get(hall?"public":"state",query,hall?0:11);
    assert(r.status==200&&!deserializeJson(d,r.text));
    if(hall)assert(r.text.find("HOST_SECRET")==std::string::npos);return d;
  };
  const auto cue=[](const Document &d,bool hall){
    const auto node=hall?d["stage"]["cueId"]:d["arena"]["stage"]["cueId"];
    return node.as<uint32_t>();
  };
  auto prior=read(h,true);assert(!cue(prior,true));
  assert(prior["stage"]["cueSupported"].isNull()&&read(h,false)["arena"]["stage"]["cueSupported"]==true);
  h.ok(open);const auto first=read(h,true);const auto original=cue(first,true);const auto receipt=h.last;
  assert(original&&cue(read(h,false),false)==original&&first["stage"]["intro"]["src"]=="opening.mp4");
  assert(h.raw(receipt).duplicate&&cue(read(h,true),true)==original);
  // Lost poll responses, other host activity and roster updates can advance
  // the read revision without issuing another clip cue.
  h.ok(R"({"op":"score.adjust","q":-1,"team":0,"delta":100})");
  h.ok(R"({"op":"team.rename","team":1,"name":"Новий обрій"})");
  h.ok(R"({"op":"team.active","team":2,"on":false})");
  const auto changed=read(h,true);
  assert(changed["rev"]!=first["rev"]&&cue(changed,true)==original);
  assert(cue(read(h,true,"rev="+std::to_string(changed["rev"].as<uint32_t>()-1)),true)==original);

  h.ok(open);const auto replayed=read(h,true);
  assert(cue(replayed,true)>original&&replayed["stage"]["intro"]["src"]=="opening.mp4");
  h.ok(team);const auto introTeam=read(h,true);const auto wave=cue(introTeam,true);
  assert(wave>cue(replayed,true)&&introTeam["stage"]["team"]["video"]["src"]=="wave.mp4");
  h.ok(R"({"op":"team.color","team":0,"color":"#112233"})");
  h.ok(R"({"op":"team.active","team":2,"on":true})");
  const auto newColor=read(h,true);assert(cue(newColor,true)==wave&&newColor["stage"]["team"]["color"]=="#112233");
  h.ok(R"({"op":"session.pause"})");
  auto held=read(h,true);
  assert(held["view"]=="pause"&&!cue(held,true)&&held["stage"]["team"]["video"].isNull()&&
         held["logo"].isNull()&&held["stage"]["team"]["photo"].isNull());
  assert(cue(read(h,false),false)==wave);
  h.ok(R"({"op":"session.resume"})");assert(cue(read(h,true),true)==wave);
  h.ok(team);const auto teamReplay=cue(read(h,true),true);assert(teamReplay>wave);
  assert(h.cmd(R"({"op":"team.count","count":2})").error=="bad_phase");
  assert(h.cmd(R"({"op":"team.remove","team":0})").error=="bad_arg");
  h.ok(R"({"op":"team.active","team":0,"on":false})");
  const auto withdrawn=read(h,true);
  assert(withdrawn["view"]=="blank"&&!cue(withdrawn,true)&&withdrawn["stage"]["team"].isNull()&&withdrawn["logo"].isNull());
  assert(withdrawn["teams"][0]["name"]=="Хвиля"&&withdrawn["teams"][1]["name"]=="Новий обрій");
  h.ok(team);assert(!cue(read(h,true),true)&&read(h,true)["stage"]["team"].isNull());
  h.ok(R"({"op":"team.active","team":0,"on":true})");assert(!cue(read(h,true),true));
  h.ok(team);const auto reselected=read(h,true);
  assert(cue(reselected,true)>teamReplay&&reselected["stage"]["team"]["video"]["src"]=="wave.mp4");
  assert(h.raw(h.last).duplicate&&cue(read(h,true),true)==cue(reselected,true));
  h.ok(R"({"op":"session.pause"})");h.ok(R"({"op":"view","view":"blank"})");
  auto curtain=read(h,true);
  assert(curtain["view"]=="blank"&&!cue(curtain,true)&&curtain["stage"]["intro"].isNull());
  h.ok(R"({"op":"session.resume"})");assert(!cue(read(h,true),true));
  h.ok(open);const auto later=cue(read(h,true),true);assert(later>teamReplay);

  // A BRS2 boot can recover scene, time and scores, but not permission to
  // replay a clip. A new cue on the new boot explicitly authorizes playback.
  assert(h.persist());
  const auto id=h.svc.game->sessionId;
  Harness cold;cold.fs=h.fs;cold.n=h.n;cold.svc.boot=703;
  ClassicProgress classic;Arena::Game arena;Game g;CommandLedger ledger;
  std::vector<uint8_t> bytes(Checkpoint::Size);
  CheckpointStore store(cold.fs);
  assert(store.load(bytes.data())&&Checkpoint::decode(bytes.data(),cold.core,classic,arena,g,ledger,1000));
  assert(cold.svc.restore(g,ledger,1000));
  assert(cold.svc.game->view==IntroView&&cold.svc.game->technical&&cold.core.scores[0]==100&&cold.svc.game->sessionId==id);
  auto after=read(cold,true);
  assert(after["view"]=="pause"&&!cue(after,true)&&after["stage"]["intro"].isNull());
  assert(!cue(read(cold,false),false)&&read(cold,false)["arena"]["stage"]["cueSupported"]==true);
  cold.ok(R"({"op":"session.resume"})");after=read(cold,true);
  assert(cold.svc.game->view==IntroView&&!cue(after,true)&&after["stage"]["intro"].isNull()&&after["logo"].isNull());
  cold.ok(open);after=read(cold,true);
  assert(after["boot"]==703&&after["session"]==id&&cue(after,true)&&after["stage"]["intro"]["src"]=="opening.mp4");
  cold.ok(R"({"op":"session.start","scenario":"demo","epoch":2001,"rehearsal":false,"replace":true})");
  const auto fresh=read(cold,true);assert(fresh["session"]!=id&&!cue(fresh,true));
  cold.ok(open);assert(cue(read(cold,true),true)>cue(after,true));
  puts("PASS scoped explicit clip cue: duplicate, roster/rev, repeats, pause/blank, no replay on BRS2 boot, separate sessions");
}

static void blindAuctionReveal(){
  const char *fixture=R"({"format":"brainring.arena","version":1,"id":"demo",
    "rules":{"answerSeconds":30,"writeSeconds":30},
    "blocks":[{"id":"auction","kind":"sequence","questions":[{
      "id":"raise","type":"auction","title":"SEALED_TITLE","text":"SEALED_TEXT",
      "notes":"HOST_NOTES","answer":"SEALED_ANSWER","price":100,
      "media":[{"type":"image","src":"secret-q.png","show":"question"},
               {"type":"image","src":"secret-answer.png","show":"answer"},
               {"type":"image","src":"secret-host.png","show":"host"}],
      "auction":{"stake":"points","win":"bid","step":1}}]}]})";
  const auto view=[](Harness &h,bool hall){
    Document d(64*1024);const auto wire=h.get(hall?"public":"state","",hall?0:11);
    assert(wire.status==200&&!deserializeJson(d,wire.text));
    if(hall)assert(wire.text.find("HOST_NOTES")==std::string::npos&&wire.text.find("secret-host.png")==std::string::npos);
    return d;
  };
  const auto wireQuestion=[](Harness &h,uint32_t device=11){
    return h.get("question","q=0&boot="+std::to_string(h.svc.boot)+"&session="+std::to_string(h.svc.game->sessionId),device);
  };
  const auto assertSealed=[&](Harness &h,Phase expected){
    const auto doc=view(h,true),priv=view(h,false);
    assert(doc["phase"]==phaseName(expected)&&priv["arena"]["phase"]==phaseName(expected));
    const auto q=doc["question"];
    assert(q["index"]==0&&q["sealed"]==true&&q["title"].isNull()&&q["text"].isNull()&&
           q["answer"].isNull()&&q["clues"].isNull()&&q["media"].size()==0&&doc["bid"].isNull()&&doc["bids"].isNull());
    assert(priv["arena"]["questionSealed"]==true&&priv["arena"]["textShown"]==false&&priv["arena"]["answerShown"]==false);
    const auto rev=h.svc.game->rev;
    assert(h.cmd(R"({"op":"reveal","text":true,"answer":true})").error=="bad_phase"&&h.svc.game->rev==rev);
    assert(wireQuestion(h).text.find("SEALED_TEXT")!=std::string::npos&&wireQuestion(h,0).status==401);
  };
  struct Variant { bool hidden,each,pass;int explicitBlind;const char *mode; };
  for(const auto &test:{Variant{true,true,false,-1,"onSelect"},Variant{true,true,true,-1,"onOpen"},
                       Variant{true,false,false,-1,"onOpen"},Variant{true,false,false,-1,"manual"},
                       Variant{true,true,false,0,"onSelect"},Variant{false,false,false,-1,"onOpen"},
                       Variant{false,true,false,1,"manual"}}){
    const bool sealed=test.explicitBlind<0?test.hidden:bool(test.explicitBlind);
    Document custom(16*1024);assert(!deserializeJson(custom,fixture));
    custom["rules"]["reveal"]=test.mode;auto b=custom["blocks"][0];if(test.hidden)b["hidden"]=true;
    auto spec=b["questions"][0]["auction"];
    if(test.each)spec["judge"]="each";
    if(test.explicitBlind>=0)spec["blind"]=bool(test.explicitBlind);
    std::string src;serializeJson(custom,src);Harness h;h.fs.files[packagePath("demo")]=src;
    h.begin();h.ok(R"({"op":"score.adjust","q":-1,"team":0,"delta":200})");
    h.ok(R"({"op":"score.adjust","q":-1,"team":1,"delta":200})");
    h.ok(R"({"op":"next"})");const auto full=wireQuestion(h).text;
    if(sealed)assertSealed(h,Ready);
    else assert(view(h,false)["arena"]["questionSealed"].isNull());
    h.ok(R"({"op":"next"})");
    if(sealed)assertSealed(h,Bidding);
    else assert(view(h,true)["question"]["text"]=="SEALED_TEXT");
    if(!test.each){
      assert(h.cmd(R"({"op":"bids.close","q":0,"team":-1})").error=="waiting");
      if(sealed)assertSealed(h,Bidding);
    }
    if(!test.pass){
      h.ok(R"({"op":"bid","q":0,"team":0,"value":100})");h.ok(R"({"op":"bid","q":0,"team":1,"value":100})");
      if(test.each)assert(h.cmd(R"({"op":"bids.close","q":0,"team":0})").error=="bad_arg");
      else{
        assert(h.cmd(R"({"op":"bids.close","q":0,"team":-1})").error=="tie");
        assert(h.cmd(R"({"op":"bids.close","q":0,"team":2})").error=="bad_arg");
      }
      if(sealed)assertSealed(h,Bidding);
    }
    if(test.pass){
      h.now+=30000;assert(tick(*h.svc.game,h.core,*h.svc.package,h.now));
      assert(h.svc.game->phase==Bidding&&!h.svc.game->bidsClosed);
      assertSealed(h,Bidding); // countdown expiry is not a successful bid close
    }
    // A 604 checkpoint may already contain early text/answer flags. The hall
    // still cannot see them, and restored controls don't inherit them.
    if(sealed){h.svc.game->textShown=h.svc.game->answerShown=true;assertSealed(h,Bidding);}
    assert(h.persist());
    Harness cold;cold.fs=h.fs;cold.n=h.n;cold.svc.boot=701; // real checkpoint decoder, fresh service
    ClassicProgress classic;Arena::Game arena;Game g;CommandLedger ledger;
    std::vector<uint8_t> bytes(Checkpoint::Size);CheckpointStore store(cold.fs);
    assert(store.load(bytes.data())&&Checkpoint::decode(bytes.data(),cold.core,classic,arena,g,ledger,cold.now));
    assert(cold.svc.restore(g,ledger,cold.now)&&cold.svc.game->technical);
    if(sealed)assert(!cold.svc.game->textShown&&!cold.svc.game->answerShown);
    cold.ok(R"({"op":"session.resume"})");
    if(sealed)assertSealed(cold,Bidding);
    assert(full==wireQuestion(cold).text); // immutable authenticated 604 cache
    cold.ok(test.each?R"({"op":"bids.close","q":0,"team":-1})":R"({"op":"bids.close","q":0,"team":0})");
    assert(cold.raw(cold.last).duplicate&&cold.svc.game->bidsClosed);
    assert(cold.core.scores[0]==200&&cold.core.scores[1]==200);
    assert(cold.svc.game->phase==(test.pass?Resolved:test.each?Entry:Answer));
    const auto shown=view(cold,true);assert(shown["question"]["sealed"].isNull()&&view(cold,false)["arena"]["questionSealed"].isNull());
    assert(shown["question"]["answer"].isNull());
    if(!strcmp(test.mode,"manual")){
      assert(shown["question"]["title"].isNull()&&shown["question"]["text"].isNull()&&shown["question"]["media"].size()==0);
      cold.ok(R"({"op":"reveal","text":true})");
    }
    auto text=view(cold,true);
    assert(text["question"]["title"]=="SEALED_TITLE"&&text["question"]["text"]=="SEALED_TEXT");
    assert(text["question"]["media"].size()==1&&text["question"]["media"][0]["src"]=="secret-q.png");
    cold.ok(R"({"op":"reveal","answer":true})");auto answer=view(cold,true);
    assert(answer["question"]["answer"]=="SEALED_ANSWER"&&answer["question"]["media"].size()==2);
    if(!test.pass){
      if(test.each){
        cold.ok(R"({"op":"mark","q":0,"team":0,"mark":"correct"})");
        cold.ok(R"({"op":"mark","q":0,"team":1,"mark":"wrong"})");
        cold.ok(R"({"op":"entries.commit","q":0})");
      }else cold.ok(R"({"op":"judge","q":0,"team":0,"ok":true})");
    }
    assert(cold.svc.game->phase==Resolved&&cold.persist());
    const int s0=test.pass?200:300,s1=!test.pass&&test.each?100:200;
    assert(cold.core.scores[0]==s0&&cold.core.scores[1]==s1);
    Harness result;result.fs=cold.fs;result.n=cold.n;result.svc.boot=702;
    CheckpointStore final(result.fs);assert(final.load(bytes.data())&&
      Checkpoint::decode(bytes.data(),result.core,classic,arena,g,ledger,result.now)&&result.svc.restore(g,ledger,result.now));
    assert(result.svc.game->phase==Resolved&&result.svc.game->bidsClosed&&result.svc.game->technical&&
           result.core.scores[0]==s0&&result.core.scores[1]==s1);
    result.ok(R"({"op":"session.resume"})");
    auto restored=view(result,true);assert(restored["question"]["sealed"].isNull()&&restored["question"]["text"]=="SEALED_TEXT"&&
      restored["question"]["answer"]=="SEALED_ANSWER"&&result.core.scores[0]==s0&&result.core.scores[1]==s1);
  }
  // Merely skipping a sealed question isn't a successful bid close.
  Document custom(16*1024);assert(!deserializeJson(custom,fixture));custom["blocks"][0]["hidden"]=true;
  std::string src;serializeJson(custom,src);Harness skip;skip.fs.files[packagePath("demo")]=src;
  skip.begin();skip.ok(R"({"op":"next"})");skip.ok(R"({"op":"question.close","q":0})");
  assertSealed(skip,Resolved);
  custom["blocks"][0]["questions"][0]["auction"]["blind"]="false";src.clear();serializeJson(custom,src);
  Package invalid;assert(!invalid.load(src.data(),src.size()));
  puts("PASS blind auctions: original/winner gates, failed close/tie, no bids, explicit/manual reveal, old checkpoint/cache and custom opt-out");
}

static void preciseNumericWireValues(){
  // A pult re-saves numbers from its last received state. Never collapse
  // separately ranked answers in the JSON it actually receives.
  Harness h;
  h.fs.files[packagePath("demo")]=R"({"format":"brainring.arena","version":1,"id":"demo","blocks":[{"id":"b","questions":[{"id":"q","type":"numeric","target":0.30000000002,"awards":[300,200,100]}]}]})";
  h.begin();h.ok(R"({"op":"next"})");h.ok(R"({"op":"next"})");
  const std::string session=std::to_string(h.svc.game->sessionId);
  const char *numbers[]={"0.3","0.30000000001","0.30000000002","0.3000000000000001"};
  auto enter=[&](int team,const std::string &value){
    // Send untouched JSON, not Harness::cmd's parse/serialize round trip.
    auto result=h.raw(R"({"op":"value","q":0,"team":)"+std::to_string(team)+R"(,"value":)"+value+
                       R"(,"cid":"pc","n":)"+std::to_string(++h.n)+R"(,"boot":700,"session":)"+session+
                       R"(,"expectedRev":)"+std::to_string(h.svc.game->rev)+"}");
    assert(result.ok);
  };
  for(int i=0;i<4;++i)enter(i,numbers[i]);
  const std::string host=h.get("state").text;
  for(int i=0;i<4;++i){
    const std::string key=R"("team":)"+std::to_string(i)+R"(,"value":)";
    auto at=host.find(key);assert(at!=std::string::npos);
    std::string token=host.substr(at+key.size(),host.find(',',at+key.size())-at-key.size());
    assert(token==numbers[i]);enter(i,token);
  }
  const auto privateQ=h.get("question","q=0&session="+session+"&boot=700").text;
  assert(privateQ.find(R"("target":0.30000000002)")!=std::string::npos);
  assert(h.get("public","",0).text.find("0.30000000002")==std::string::npos);
  h.ok(R"({"op":"next"})");h.ok(R"({"op":"entries.commit","q":0})");
  assert(h.core.scores[2]==300&&h.core.scores[1]==200&&h.core.scores[3]==100&&h.core.scores[0]==0);
  const auto shown=h.get("public","",0).text;
  for(auto value:numbers)assert(shown.find(std::string(R"("value":)")+value+"}")!=std::string::npos);
  puts("PASS numeric values stay distinct on private state, re-save, score and reveal");
}

static void gameKeepsRoomToSave(){
  // Uploading another scenario during a game must not take the space that the
  // game needs for its checkpoints; without a game the same upload is fine.
  Harness h;h.begin();std::string big=source;big.insert(big.size()-1,",\"extra\":\""+std::string(3000,'x')+"\"");
  const auto put=[&](const char *key){Request r;r.method="PUT";r.route="scenario";const std::string q=std::string("id=demo2&offset=0&final=0&base=0&upload=")+key;
    r.query=q.c_str();r.device=11;r.now=++h.now;r.body=big.data();r.length=big.size();return reply(h.svc.handle(r));};
  h.fs.capacity-=h.fs.free()-(big.size()+2*Checkpoint::Size);
  assert(put("one").error=="storage");
  h.fs.capacity+=5*4096;assert(put("one").ok);
  printf("PASS storage reserve of a running game: %u bytes\n",unsigned(Service::GameReserve));
}
int main(){gameKeepsRoomToSave();preciseNumericWireValues();blindAuctionReveal();explicitClipCue();timerSaveFence();timerCorrection();closedHallPolicy();explicitClassicRestart();editorRevisionFences();persistencePoll();lateConfirmationOnReplacedGame();commandsSourceAndReplay();transactionalUploadAndFaults();combinedCheckpointRecovery();compactJournalAndCapacity();rehearsalsHistoryAndPages();recoverExactSessionSource();recoveryFaultAdmission();archiveIntegrity();}
