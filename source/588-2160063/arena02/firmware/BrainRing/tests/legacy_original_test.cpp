// Audit 588->593 risk 2: an unfinished «Покоління» game of firmware 588 must
// survive the update. Builds real 588 checkpoints with the 588 structs and the
// 588 writer's layout, then checks: names and scores reach the history, the old
// files stay byte-identical (rollback to 588), a cut write or rename leaves the
// next boot to retry, repeated boots add nothing, and deleting the history
// record removes the old files.
#include "../src/arena/ScenarioService.h"
#include "ClassicProgress.h"
#include "legacy588/OriginalShow588.h"
#include <cassert>
#include <cstdio>
#include <map>
#include <string>
#include <vector>
using namespace Scenario;

struct MemoryFiles:Files {
  std::map<std::string,std::string> files;size_t writeBudget=SIZE_MAX;bool failRename=false;std::string failRemove;
  size_t size(const std::string &p)override{auto i=files.find(p);return i==files.end()?Missing:i->second.size();}
  bool read(const std::string &p,size_t o,void *out,size_t n)override{auto i=files.find(p);if(i==files.end()||o>i->second.size()||n>i->second.size()-o)return false;memcpy(out,i->second.data()+o,n);return true;}
  bool write(const std::string &p,const void *d,size_t n,bool append=false)override{if(!append)files[p].clear();size_t c=std::min(n,writeBudget);files[p].append(static_cast<const char*>(d),c);if(writeBudget!=SIZE_MAX)writeBudget-=c;return c==n;}
  bool replace(const std::string &a,const std::string &b)override{if(failRename||!files.count(a))return false;files[b]=files[a];files.erase(a);return true;}
  bool truncate(const std::string &p,size_t n)override{auto i=files.find(p);if(i==files.end()||n>i->second.size())return false;i->second.resize(n);return true;}
  bool remove(const std::string &p)override{
    if(p==failRemove)return false;
    return files.erase(p)>0;
  }
  std::vector<std::string> list(const std::string &prefix)override{std::vector<std::string> out;for(auto &v:files)if(v.first.rfind(prefix,0)==0)out.push_back(v.first);return out;}
  size_t free()override{return 400*1024;}
};

// The 588 writer (OriginalRuntime.cpp, OGS3) and its older record sizes.
constexpr size_t StateAt=8,NamesAt=StateAt+Show::RecordSize,ProgressAt=NamesAt+Show::Teams*97,
  SaveEnd1=ProgressAt+ClassicProgress::Size,TxAt=SaveEnd1,RoundAt=TxAt+sizeof(Show::TxLog),SaveEnd=RoundAt+sizeof(Show::RoundSnapshot);
static_assert(LegacyOriginal::RecordSize==Show::RecordSize&&LegacyOriginal::Teams==Show::Teams,"588 state");
static_assert(LegacyOriginal::NamesAt==NamesAt&&LegacyOriginal::ProgressAt==ProgressAt&&LegacyOriginal::ProgressSize==ClassicProgress::Size,"588 progress");
static_assert(LegacyOriginal::End1==SaveEnd1&&LegacyOriginal::RoundAt==RoundAt&&LegacyOriginal::End3==SaveEnd,"588 record sizes");

static std::string record588(unsigned version,const std::vector<std::pair<std::string,int32_t>> &teams){
  ControllerCore core;core.resizeTeams(teams.size());
  for(unsigned i=0;i<teams.size();++i){snprintf(core.teamNames[i],97,"%s",teams[i].first.c_str());core.scores[i]=teams[i].second;}
  Show::State st;st.active=1;st.rev=77;st.qid=0;const char doc[]="{\"title\":\"Покоління\"}";st.docLen=strlen(doc);memcpy(st.doc,doc,st.docLen+1);
  const size_t end=version==3?SaveEnd:version==2?RoundAt:SaveEnd1;
  std::vector<uint8_t> p(end+4,0);p[4]=core.teamCount;Show::encode(st,p.data()+StateAt);
  memcpy(p.data(),version==3?"OGS3":version==2?"OGS2":"OGS1",4);
  memcpy(p.data()+NamesAt,core.teamNames,core.teamCount*97);
  ClassicProgress::capture(core).encode(p.data()+ProgressAt,ClassicProgress::roster(core));
  if(version>=2){Show::TxLog tx;tx.id[0]=9;tx.rev[0]=77;tx.next=1;memcpy(p.data()+TxAt,&tx,sizeof tx);}
  ClassicProgress::Journal::putNumber(p.data()+end,SettingsRecord::crc(p.data(),end));
  return std::string(reinterpret_cast<char*>(p.data()),p.size());
}
static bool digest(const uint8_t *d,size_t n,uint8_t *out){memset(out,0,32);for(size_t i=0;i<n;++i)out[i%32]^=d[i];return true;}

int main(){
  const std::vector<std::pair<std::string,int32_t>> teams={{"Леви",1200},{"Орли",-100},{"Світло",300}};
  // 1. Update from 588 with an unfinished game: history record, old file untouched.
  {
    MemoryFiles fs;const std::string old=record588(3,teams);fs.files["/brainring-og.bin"]=old;fs.files["/brainring-ogc.bin"]="copy";
    assert(LegacyOriginal::migrate(fs)==LegacyOriginal::Converted);
    assert(fs.files["/brainring-og.bin"]==old&&fs.files["/brainring-ogc.bin"]=="copy");
    const std::string json=fs.files[summaryPath(LegacyOriginal::Session)];
    for(auto &t:teams){assert(json.find(t.first)!=std::string::npos);assert(json.find("\"score\":"+std::to_string(t.second))!=std::string::npos);}
    // 2. Boot again (re-enable): nothing new, nothing removed.
    assert(LegacyOriginal::migrate(fs)==LegacyOriginal::AlreadyKept&&fs.files.size()==3);
    // 3. The pult sees it in «Історія», can download it and delete it; deleting removes the old files.
    ControllerCore core;Service svc(fs,core,900);svc.hash=digest;
    Request list;list.route="history";list.query="";list.device=1;auto r=svc.handle(list);
    std::string text(r.text(),r.length?r.length:strlen(r.text()));assert(r.status==200&&text.find("Леви")!=std::string::npos&&text.find("\"legacy\":true")!=std::string::npos);
    std::string q="file="+std::to_string(LegacyOriginal::Session);Request one;one.route="history";one.query=q.c_str();one.device=1;
    auto got=svc.handle(one);assert(got.status==200);
    Request del;del.method="DELETE";del.route="history";del.query=q.c_str();del.device=1;assert(svc.handle(del).status==200);
    assert(!fs.files.count("/brainring-og.bin")&&!fs.files.count("/brainring-ogc.bin")&&!fs.files.count(summaryPath(LegacyOriginal::Session)));
    assert(LegacyOriginal::migrate(fs)==LegacyOriginal::None);
  }
  // 4. Power cut while writing, and a failed rename: no record, old file intact, next boot converts.
  {
    MemoryFiles fs;const std::string old=record588(3,teams);fs.files["/brainring-og.bin"]=old;
    fs.writeBudget=40;assert(LegacyOriginal::migrate(fs)==LegacyOriginal::StorageFailed);
    assert(!fs.files.count(summaryPath(LegacyOriginal::Session))&&fs.files["/brainring-og.bin"]==old);
    fs.writeBudget=SIZE_MAX;fs.failRename=true;assert(LegacyOriginal::migrate(fs)==LegacyOriginal::StorageFailed);
    for(auto &f:fs.files)assert(f.first.find(".tmp")==std::string::npos);
    fs.failRename=false;assert(LegacyOriginal::migrate(fs)==LegacyOriginal::Converted&&fs.files["/brainring-og.bin"]==old);
  }
  // 5. Older 588-line records (OGS1, OGS2) are read too.
  for(unsigned v:{1u,2u}){MemoryFiles fs;fs.files["/brainring-og.bin"]=record588(v,teams);assert(LegacyOriginal::migrate(fs)==LegacyOriginal::Converted);}
  // 6. A damaged record is never "repaired" or removed; it simply yields no history.
  {
    MemoryFiles fs;std::string bad=record588(3,teams);bad[NamesAt]^=1;fs.files["/brainring-og.bin"]=bad;
    assert(LegacyOriginal::migrate(fs)==LegacyOriginal::Unreadable&&fs.files["/brainring-og.bin"]==bad&&fs.files.size()==1);
    fs.files["/brainring-og.bin"]="short";assert(LegacyOriginal::migrate(fs)==LegacyOriginal::Unreadable);
  }
  // A stale history entry or a failed summary removal must not consume
  // the only valid rollback file. The host can retry once storage recovers.
  {
    MemoryFiles fs;const auto old=record588(3,teams);
    fs.files["/brainring-og.bin"]=old;fs.files["/brainring-ogc.bin"]="copy";
    ControllerCore c;Service svc(fs,c,900);svc.hash=digest;
    const auto q="file="+std::to_string(LegacyOriginal::Session);
    Request del;del.method="DELETE";del.route="history";del.query=q.c_str();del.device=1;
    fs.failRename=true;assert(LegacyOriginal::migrate(fs)==LegacyOriginal::StorageFailed);
    assert(svc.handle(del).status==404);
    assert(fs.files.count("/brainring-og.bin")&&fs.files.at("/brainring-og.bin")==old&&fs.files.at("/brainring-ogc.bin")=="copy");
    fs.failRename=false;assert(LegacyOriginal::migrate(fs)==LegacyOriginal::Converted);
    fs.failRemove=summaryPath(LegacyOriginal::Session);const auto before=fs.files;
    assert(svc.handle(del).status==500&&fs.files==before);
    fs.failRemove.clear();assert(svc.handle(del).status==200&&fs.files.empty());
    assert(svc.handle(del).status==404&&fs.files.empty());
    puts("PASS missing/failed history deletion retains 588 rollback until successful retry");
  }
  // A partial cleanup is not success: retain the canonical save, restore
  // the history item and let the host retry the same id.
  for(unsigned v:{1u,2u,3u})for(const char *blocked:LegacyOriginal::Paths){
    MemoryFiles fs;const auto old=record588(v,teams);
    for(const char *path:LegacyOriginal::Paths)fs.files[path]=old;
    const auto key=summaryPath(LegacyOriginal::Session);
    assert(LegacyOriginal::migrate(fs)==LegacyOriginal::Converted);
    const auto summary=fs.files.at(key);
    ControllerCore c;c.scores[0]=111;Service svc(fs,c,900);svc.hash=digest;
    const auto q="file="+std::to_string(LegacyOriginal::Session);
    Request del;del.method="DELETE";del.route="history";del.query=q.c_str();del.device=1;
    fs.failRemove=blocked;
    assert(svc.handle(del).status==500);
    assert(fs.files.at(key)==summary&&fs.files.at(LegacyOriginal::Paths[0])==old&&fs.files.at(blocked)==old);
    fs.failRemove.clear();assert(svc.handle(del).status==200&&fs.files.empty());
    assert(svc.handle(del).status==404&&fs.files.empty()&&c.scores[0]==111);
  }
  puts("PASS partial 588 cleanup: OGS1/2/3 x 4 paths retain primary, restore history, retry cleanly");
  // 7. No old game: nothing happens.
  {MemoryFiles fs;assert(LegacyOriginal::migrate(fs)==LegacyOriginal::None&&fs.files.empty());}
  puts("PASS 588 «Покоління» game kept: names/scores to history, old files untouched until deleted, cut write/rename retried, OGS1/2/3, damaged left alone");
}
