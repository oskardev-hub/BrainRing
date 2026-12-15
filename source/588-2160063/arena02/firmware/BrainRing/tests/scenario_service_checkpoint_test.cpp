#include "../src/arena/ScenarioService.h"
#include <cassert>
#include <cstdio>
#include <map>
#include <set>
#include <string>
#include <vector>

using namespace Scenario;
struct MemoryFiles:Files {
  std::map<std::string,std::string> files,replicas;
  size_t capacity=512*1024,writeBudget=SIZE_MAX,reads=0,writes=0;
  bool failRename=false,replicaEnabled=false;
  size_t size(const std::string &p)override{auto i=files.find(p);return i==files.end()?Missing:i->second.size();}
  bool read(const std::string &p,size_t offset,void *out,size_t n)override{
    ++reads;auto i=files.find(p);if(i==files.end()||offset>i->second.size()||n>i->second.size()-offset)return false;memcpy(out,i->second.data()+offset,n);return true;
  }
  bool write(const std::string &p,const void *data,size_t n,bool append=false)override{
    ++writes;if(!append)files[p].clear();const size_t count=std::min(n,writeBudget);
    if(count>free())return false;files[p].append(static_cast<const char*>(data),count);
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

static void commandsSourceAndReplay(){
  Harness h;assert(h.get("state","",0).status==401);assert(h.get("public","",0).status==200);
  h.core.scores[0]=8956;h.svc.quiet=[](void *){return true;};
  auto quiet=h.get("public","",0);
  assert(quiet.status==200&&quiet.text.find("8956")==std::string::npos&&quiet.text.find("score")==std::string::npos);
  assert(h.get("state").status==409);
  h.svc.quiet=nullptr;h.core.scores[0]=0;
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

static void combinedCheckpointRecovery(){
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
  h.begin();h.ok("{\"op\":\"next\"}");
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
static void recoveryFaultAdmission(){
  Harness missing;missing.begin();missing.ok("{\"op\":\"score.adjust\",\"team\":0,\"delta\":7}");assert(missing.persist());
  Game saved=*missing.svc.game;prepareCheckpoint(saved,missing.now);const auto commands=missing.svc.ledger;
  missing.fs.files[sourcePath(saved.sessionId)]="corrupt source";
  ControllerCore copy=missing.core;Service withoutPackage(missing.fs,copy,701);withoutPackage.hash=digest;withoutPackage.random=randomWord;
  assert(withoutPackage.restore(saved,commands,0)&&!withoutPackage.package&&!withoutPackage.recoveryFailed&&copy.scores[0]==7);
  assert(!recoveredCommand(withoutPackage,"session.resume").ok);
  assert(recoveredCommand(withoutPackage,"session.finish").ok&&copy.scores[0]==7);
  assert(recoveredCommand(withoutPackage,"session.close").ok&&!withoutPackage.active());

  Harness damaged;damaged.begin();damaged.ok("{\"op\":\"score.adjust\",\"team\":0,\"delta\":9}");assert(damaged.persist());
  Game old=*damaged.svc.game;prepareCheckpoint(old,damaged.now);auto &bytes=damaged.fs.files[journalPath(old.sessionId)];bytes[Journal::Header+1]^=1;const std::string retained=bytes;
  ControllerCore score=damaged.core;Service fault(damaged.fs,score,702);fault.hash=digest;fault.random=randomWord;
  assert(fault.restore(old,damaged.svc.ledger,0)&&fault.recoveryFailed&&!fault.current());
  assert(recoveredCommand(fault,"score.adjust").error=="recovery"&&score.scores[0]==9&&bytes==retained);
  Request state;state.route="state";state.device=11;const auto response=reply(fault.handle(state));Document d(64*1024);assert(!deserializeJson(d,response.text)&&d["persist"]["recoveryFailed"].as<bool>());
  assert(recoveredCommand(fault,"session.start",true).ok&&!fault.recoveryFailed&&score.scores[0]==0);
  puts("PASS missing-source safe finish vs damaged-journal recovery admission; failed records remain untouched before explicit replacement");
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

int main(){lateConfirmationOnReplacedGame();commandsSourceAndReplay();transactionalUploadAndFaults();combinedCheckpointRecovery();compactJournalAndCapacity();rehearsalsHistoryAndPages();recoveryFaultAdmission();}
