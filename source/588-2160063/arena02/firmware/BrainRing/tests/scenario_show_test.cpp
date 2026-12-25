// Full Bible Arena («Покоління 12–18») game on the universal engine, through
// the same Service the lamp's HTTP adapter uses: team presentation, locked
// pages, cards (shop, Щит віри, Свята варта across two questions, ×2),
// mentor, cascade, numeric, auction with step, finish, final reveal, prize,
// dice, cheap polling and a 588 checkpoint upgrade.
#include "../src/arena/ScenarioService.h"
#include <cassert>
#include <cstdio>
#include <fstream>
#include <map>
#include <sstream>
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
static bool digest(const uint8_t *data,size_t n,uint8_t *out){for(unsigned k=0;k<8;++k){uint32_t h=2166136261u+k*97u;for(size_t i=0;i<n;++i)h=(h^data[i])*16777619u;ScoreJournal::put(out+4*k,h,4);}return true;}
static uint32_t randomWord(){static uint32_t n=100;return ++n;}
static std::vector<uint8_t> classicBytes(const ControllerCore &live,const Game &g){
  ControllerCore settings=live;if(active(g))restoreClassic(g,settings);
  const auto progress=ClassicProgress::capture(live);Arena::Game arena;uint8_t a[Arena::RecordSize];Arena::encode(arena,a);
  std::vector<uint8_t> bytes(SessionProgress::Size);SessionProgress::encode(settings,progress,a,bytes.data());return bytes;
}

struct Reply {int status;std::string text;Document json{192*1024};bool ok=false;std::string error;};
static Reply reply(Response &&r){Reply out;out.status=r.status;out.text=std::string(r.text(),r.length?r.length:strlen(r.text()));
  if(!deserializeJson(out.json,out.text)){out.ok=out.json["ok"]|false;out.error=out.json["err"]|"";}return out;}
static std::string readPackage(const char *root){
  for(const char *base:{root,"../../../../..","../../..","."}){if(!base)continue;std::ifstream f(std::string(base)+"/docs/arena/examples/bible-arena.json",std::ios::binary);
    if(f.good()){std::stringstream s;s<<f.rdbuf();return s.str();}}
  fprintf(stderr,"bible-arena.json not found; pass the repository root\n");abort();
}
struct Harness {
  MemoryFiles fs;ControllerCore core;Service svc;uint32_t now=100,n=0;std::string last;
  explicit Harness(const std::string &pkg):svc(fs,core,700){svc.hash=digest;svc.random=randomWord;fs.files[packagePath("bible-arena")]=pkg;}
  Reply cmd(const std::string &body){Document d(4096);assert(!deserializeJson(d,body));d["cid"]="op";d["n"]=++n;d["boot"]=svc.boot;
    d["session"]=svc.active()?svc.game->sessionId:0;d["expectedRev"]=svc.game->rev;last.clear();serializeJson(d,last);
    return resend();}
  Reply resend(){Request r;r.method="POST";r.route="cmd";r.body=last.data();r.length=last.size();r.device=11;r.now=now;return reply(svc.handle(r));}
  void reboot(){
    Game snapshot=*svc.game;prepareCheckpoint(snapshot,now);
    const auto bytes=classicBytes(core,snapshot);
    assert(svc.save(bytes.data(),core,snapshot,svc.ledger));svc.stored(snapshot,true);
    CheckpointStore store(fs);std::vector<uint8_t> record(Checkpoint::Size);assert(store.load(record.data()));
    ControllerCore next;ClassicProgress progress;Arena::Game arena;Game recovered;CommandLedger commands;
    now=1;++svc.boot;svc.journal.invalidate();
    assert(Checkpoint::decode(record.data(),next,progress,arena,recovered,commands,now));
    core=next;
    assert(svc.restore(recovered,commands,now)&&svc.package&&!svc.recoveryFailed&&svc.game->technical&&svc.game->paused);
    assert(svc.game->q==snapshot.q&&svc.game->phase==snapshot.phase&&svc.game->timer.remaining==snapshot.timer.remaining);
    // Recover the receipt as well as the points. A lost reply retried after
    // boot must not reapply a verdict or take the game out of technical pause.
    auto duplicate=resend();assert(duplicate.ok&&duplicate.json["duplicate"]==true&&svc.game->paused);
    ok(R"({"op":"session.resume"})");
  }
  void ok(const std::string &body){auto r=cmd(body);if(!r.ok){fprintf(stderr,"%s -> %d %s\n",body.c_str(),r.status,r.text.c_str());abort();}}
  void refused(const std::string &body,const char *why){auto r=cmd(body);if(r.ok||r.error!=why){fprintf(stderr,"%s -> %d %s (wanted %s)\n",body.c_str(),r.status,r.text.c_str(),why);abort();}}
  Reply get(const char *route,const std::string &query=""){Request r;r.route=route;r.query=query.c_str();r.device=11;r.now=now;return reply(svc.handle(r));}
  int press(int t){return Scenario::press(*svc.game,core,*svc.package,t,now);}
  int score(int t){return core.scores[t];}
  Game &g(){return *svc.game;}
  void pick(int q){ok("{\"op\":\"select\",\"q\":"+std::to_string(q)+"}");}
  void judge(int t,bool right){ok("{\"op\":\"judge\",\"q\":"+std::to_string(g().q)+",\"team\":"+std::to_string(t)+",\"ok\":"+(right?"true":"false")+"}");}
  void buzz(int q,int t){pick(q);ok("{\"op\":\"next\"}");assert(press(t)==1);judge(t,true);}
  void skip(int q){pick(q);ok("{\"op\":\"question.close\",\"q\":"+std::to_string(q)+"}");}
  void use(int t,const char *card,int target=-1){ok(std::string("{\"op\":\"ability.use\",\"team\":")+std::to_string(t)+",\"ability\":\""+card+"\""+(target>=0?",\"target\":"+std::to_string(target):"")+"}");}
  void buy(int t,const char *card){ok(std::string("{\"op\":\"ability.buy\",\"team\":")+std::to_string(t)+",\"ability\":\""+card+"\"}");}
  uint32_t lastSeq(){return g().journal[g().journalCount-1].seq;}
};

// Any converted game (argv[2..], game.json from a .brainring file) must load
// on the lamp and play from the first question to the announced winners.
static void playThrough(const char *path){
  std::ifstream f(path,std::ios::binary);if(!f.good()){fprintf(stderr,"%s: not found\n",path);abort();}
  std::stringstream text;text<<f.rdbuf();const std::string pkg=text.str();
  Package p;if(!p.load(pkg.data(),pkg.size())){fprintf(stderr,"%s: %s\n",path,p.error.c_str());abort();}
  if(strcmp(p.id(),"bible-arena")){fprintf(stderr,"%s: expected id bible-arena\n",path);abort();}
  Harness h(pkg);h.ok("{\"op\":\"session.start\",\"scenario\":\"bible-arena\",\"epoch\":1,\"rehearsal\":false}");
  unsigned buzzed=0,written=0,auctions=0,reboots=0;
  int32_t expected[MaxTeams]={};
  for(unsigned q=0;q<p.count;++q){
    if(p.questions[q].block!=h.g().block)h.ok("{\"op\":\"block\",\"block\":"+std::to_string(p.questions[q].block)+"}");
    const auto type=p.questions[q].type;const unsigned team=q%h.core.teamCount;
    const auto index=std::to_string(q),id=std::to_string(team);
    h.pick(q);h.ok(R"({"op":"next"})");
    if(type==Buzzer||type==Cascade){
      if(type==Cascade&&h.g().clues>1)h.ok(R"({"op":"clue.next"})");
      h.now+=200;assert(h.press(team)==1);
      if(q==0){h.now+=300;h.reboot();++reboots;assert(h.g().player==int(team)&&h.g().timer.running);}
      expected[team]+=h.g().price;h.judge(team,true);++buzzed;
    }else if(type==Written){
      h.ok(R"({"op":"next"})");
      h.ok("{\"op\":\"mark\",\"q\":"+index+",\"team\":"+id+",\"mark\":\"correct\"}");
      if(!written){h.reboot();++reboots;}
      h.ok("{\"op\":\"entries.commit\",\"q\":"+index+"}");
      expected[team]+=p.questions[q].price;++written;
    }else if(type==Auction){
      const bool each=auctionEach(p,int(q));const int amount=each?131:150;
      h.ok("{\"op\":\"bid\",\"q\":"+index+",\"team\":0,\"value\":"+std::to_string(amount)+"}");
      h.ok("{\"op\":\"bid\",\"q\":"+index+",\"team\":1,\"value\":100}");
      h.ok("{\"op\":\"bids.close\",\"q\":"+index+",\"team\":-1}");
      if(!auctions){h.reboot();++reboots;}
      if(each){
        h.ok("{\"op\":\"mark\",\"q\":"+index+",\"team\":0,\"mark\":\"correct\"}");
        h.ok("{\"op\":\"mark\",\"q\":"+index+",\"team\":1,\"mark\":\"wrong\"}");
        h.ok("{\"op\":\"entries.commit\",\"q\":"+index+"}");
        expected[1]-=100;
      }else h.judge(0,true);
      expected[0]+=amount;++auctions;
    }else if(h.g().phase!=Resolved)h.ok("{\"op\":\"question.close\",\"q\":"+index+"}");
    assert(h.g().phase==Resolved);
    const auto rev=h.g().rev;
    assert(h.resend().json["duplicate"]==true&&h.g().rev==rev);
    if(q==19||q+1==p.count){h.reboot();++reboots;}
    for(unsigned t=0;t<h.core.teamCount;++t)assert(h.score(t)==expected[t]);
  }
  h.ok("{\"op\":\"session.finish\"}");for(unsigned t=0;t<h.core.teamCount;++t)h.ok("{\"op\":\"final.next\"}");
  auto pub=h.get("public");assert(pub.json["stage"]["final"]["ranking"].size()==h.core.teamCount);
  printf("PASS %s: %u questions in %u blocks, %u button/cascade, %u written, %u auctions, %u recoveries, winners announced\n",
         path,p.count,p.blocks,buzzed,written,auctions,reboots);
}

// The lamp and Art-Net follow the reveal instead of naming the winner early.
static void finalLight(const std::string &pkg){
  Harness h(pkg);h.svc.bindClassicHall();h.ok("{\"op\":\"session.start\",\"scenario\":\"bible-arena\",\"epoch\":1,\"rehearsal\":false}");const auto &c=h.core;const uint32_t all=(1u<<c.teamCount)-1;assert(c.teamCount==4);
  for(const char *body:{"{\"op\":\"score.adjust\",\"team\":1,\"delta\":200,\"q\":-1}","{\"op\":\"score.adjust\",\"team\":2,\"delta\":200,\"q\":-1}"})h.ok(body);
  h.ok("{\"op\":\"view\",\"view\":\"final\"}");h.ok("{\"op\":\"session.finish\"}");
  assert(c.live.phase==7&&c.live.team==0&&c.leadingTeams()==6&&c.resultTeams()==all);
  // A curtain or dice over the hidden places tells no more than the hall.
  h.ok("{\"op\":\"view\",\"view\":\"blank\"}");assert(c.resultTeams()==all);
  for(unsigned t:{3u,0u,2u}){h.ok("{\"op\":\"final.next\"}");assert(c.resultTeams()==(1u<<t)&&c.live.team==t+1&&c.resultColor(h.now+5000)==(c.colors[t]&0xffffff));}
  h.ok("{\"op\":\"final.next\"}");assert(c.resultTeams()==6&&c.live.team==0);
  h.ok("{\"op\":\"final.prev\"}");assert(c.resultTeams()==4);
  h.ok("{\"op\":\"view\",\"view\":\"auto\",\"publishFinal\":true}");assert(c.resultTeams()==6);
  h.ok("{\"op\":\"session.close\"}");
  // The winner may take several prizes; both are named and shown.
  Document two(256*1024);assert(!deserializeJson(two,pkg));auto prizes=two["final"]["prizes"].as<JsonArray>();
  prizes[1]["place"]=1;prizes[1]["title"]="Толстовка";std::string doubled;serializeJson(two,doubled);
  Harness gifts(doubled);gifts.ok("{\"op\":\"session.start\",\"scenario\":\"bible-arena\",\"epoch\":1,\"rehearsal\":false}");
  gifts.ok("{\"op\":\"view\",\"view\":\"final\"}");gifts.ok("{\"op\":\"session.finish\"}");for(unsigned i=0;i<4;++i)gifts.ok("{\"op\":\"final.next\"}");
  {auto pub=gifts.get("public");assert(!strcmp(pub.json["stage"]["final"]["ranking"][0]["prize"],"Головний приз + Толстовка"));}
  gifts.ok("{\"op\":\"view\",\"view\":\"prize\",\"place\":1}");
  {auto pub=gifts.get("public");assert(pub.json["stage"]["prizes"].size()==2);}
  // Without a staged final the winner lights at once, as before.
  Harness plain(pkg);plain.svc.bindClassicHall();plain.ok("{\"op\":\"session.start\",\"scenario\":\"bible-arena\",\"epoch\":1,\"rehearsal\":false}");plain.ok("{\"op\":\"score.adjust\",\"team\":3,\"delta\":100,\"q\":-1}");
  plain.ok("{\"op\":\"session.finish\"}");assert(plain.core.resultTeams()==8&&plain.core.live.team==4);
  Service::classicHall=nullptr;ControllerCore::hallPolicy=nullptr;ControllerCore::resultPolicy=nullptr;
}
int main(int argc,char **argv){
  for(int i=2;i<argc;++i)playThrough(argv[i]);
  const std::string pkg=readPackage(argc>1?argv[1]:nullptr);
  {Package p;if(!p.load(pkg.data(),pkg.size())){fprintf(stderr,"package: %s\n",p.error.c_str());return 1;}
   assert(p.count==40&&p.blocks==4&&p.abilityCount==5); /* 2 boards x 20 incl. 4 auction questions, as in the original */}
  finalLight(pkg);
  Harness h(pkg);
  h.ok("{\"op\":\"session.start\",\"scenario\":\"bible-arena\",\"epoch\":1,\"rehearsal\":false}");
  assert(h.core.teamCount==4&&h.g().block==0);
  // Team presentation and intro video are lamp-owned scenes all screens share.
  h.ok("{\"op\":\"view\",\"view\":\"team\",\"team\":1}");
  {auto pub=h.get("public");auto team=pub.json["stage"]["team"];assert(!strcmp(pub.json["view"],"team"));
   assert(team["index"]==1&&!strcmp(team["name"],"Команда 2")&&!strcmp(team["photo"]["src"],"team2.jpg")&&!strcmp(team["video"]["src"],"team2.mp4"));
   assert(team["members"].size()==4&&!strcmp(team["mentor"]["name"],"Наставник"));}
  h.ok("{\"op\":\"view\",\"view\":\"intro\"}");
  {auto pub=h.get("public");assert(!strcmp(pub.json["view"],"intro")&&!strcmp(pub.json["stage"]["intro"]["src"],"intro.mp4"));}
  h.refused("{\"op\":\"view\",\"view\":\"team\",\"team\":9}","bad_arg");
  // The two presentation routes share one game. A card never starts
  // a clip; the common frame has only active teams' names and photos.
  assert(h.get("state").json["arena"]["stage"]["lineupSupported"]==true);
  h.refused(R"({"op":"view","view":"card","team":-1})","bad_arg");
  h.ok(R"({"op":"view","view":"card","team":1})");
  {auto pub=h.get("public");auto team=pub.json["stage"]["team"];
   assert(pub.json["view"]=="logo"&&pub.json["stage"]["view"]=="card"&&team["index"]==1);
   assert(team["photo"]["src"]=="team2.jpg"&&!team.containsKey("video")&&!team.containsKey("score"));
   assert(h.get("state").json["arena"]["view"]=="card");}
  {Harness restored(pkg);restored.ok(R"({"op":"session.start","scenario":"bible-arena","epoch":1,"rehearsal":false})");
   for(const auto scene:{R"({"op":"view","view":"card","team":1})",R"({"op":"view","view":"lineup"})"}){
     restored.ok(scene);restored.reboot();assert(restored.g().view==LogoView&&restored.g().block==0);
   }}
  h.core.activeMask&=~(1u<<1);
  h.refused(R"({"op":"view","view":"card","team":1})","bad_arg");
  h.ok(R"({"op":"view","view":"lineup"})");
  {auto pub=h.get("public");auto rows=pub.json["stage"]["lineup"];
   assert(pub.json["view"]=="logo"&&pub.json["stage"]["view"]=="lineup");
   assert(rows.size()==3&&rows[1]["index"]==2&&rows[1]["photo"]["src"]=="team3.jpg");
   assert(!rows[0].containsKey("video")&&!pub.json["teams"][0].containsKey("score"));}
  h.core.activeMask|=1u<<1;
  // Moving on in the game ends the scene by itself.
  h.ok("{\"op\":\"next\"}");assert(h.g().block==1&&h.g().view==AutoView);
  h.ok("{\"op\":\"view\",\"view\":\"dice\"}");h.pick(0);assert(h.g().view==AutoView);h.ok("{\"op\":\"unselect\"}");
  h.ok("{\"op\":\"view\",\"view\":\"scores\"}");h.pick(0);assert(h.g().view==AutoView);h.ok("{\"op\":\"unselect\"}"); // a score table gives way to the new question
  h.ok("{\"op\":\"view\",\"view\":\"logo\"}");h.pick(0);assert(h.g().view==LogoView);h.ok("{\"op\":\"unselect\"}"); // a deliberate splash stays
  h.ok("{\"op\":\"view\",\"view\":\"auto\"}");
  // Page 2 and the auction stay closed until enough questions are played.
  h.refused("{\"op\":\"select\",\"q\":20}","locked");h.refused("{\"op\":\"block\",\"block\":2}","locked");
  {auto st=h.get("state");auto blocks=st.json["arena"]["header"]["blocks"];assert(blocks[2]["locked"]==true&&blocks[3]["hidden"]==true&&blocks[1]["locked"]==false);}
  assert(h.g().block==1&&h.g().q==-1);
  h.buzz(0,0);h.buzz(1,0);h.buzz(2,1);h.buzz(3,1);
  assert(h.score(0)==300&&h.score(1)==700);
  // Shop: 300 points for a card, once per card.
  h.buy(0,"shield");assert(h.score(0)==0);h.refused("{\"op\":\"ability.buy\",\"team\":0,\"ability\":\"shield\"}","funds");
  // Щит віри: all opponents sit this question out.
  h.pick(4);h.use(0,"shield");
  {auto pub=h.get("public");assert(pub.json["teams"][1]["blocked"]==true&&pub.json["teams"][0]["blocked"].isNull());}
  h.ok("{\"op\":\"next\"}");assert(h.press(1)==-1&&h.press(3)==-1&&h.press(0)==1);h.judge(0,true);assert(h.score(0)==100);
  // Свята варта: one chosen opponent misses this and the next question.
  h.buy(1,"guard");assert(h.score(1)==400);
  h.pick(5);assert(eligible(h.g(),h.core,3));
  h.refused("{\"op\":\"ability.use\",\"team\":1,\"ability\":\"guard\",\"target\":1}","bad_arg"); // not yourself
  h.use(1,"guard",3);assert(!eligible(h.g(),h.core,3)&&h.g().show.blockLeft[3]==1);
  h.ok("{\"op\":\"undo\",\"seq\":"+std::to_string(h.lastSeq())+"}");
  assert(eligible(h.g(),h.core,3)&&h.g().show.blockLeft[3]==0&&h.g().cards[3][0].have==1);
  h.use(1,"guard",3);const uint32_t guardSeq=h.lastSeq();
  h.ok("{\"op\":\"next\"}");h.refused("{\"op\":\"undo\",\"seq\":"+std::to_string(guardSeq)+"}","locked");assert(h.press(3)==-1);assert(h.press(2)==1);h.judge(2,false);
  assert(h.press(1)==1);h.judge(1,true);assert(h.score(1)==600);
  {auto st=h.get("state");assert(st.json["teams"][3]["blockedFor"]==1);}
  h.pick(6);assert(!eligible(h.g(),h.core,3)&&h.g().show.blockLeft[3]==0);
  h.ok("{\"op\":\"unselect\"}");assert(h.g().show.blockLeft[3]==1&&h.g().show.sitOut==0); // an untouched pick costs no blocked turn
  h.pick(6);assert(!eligible(h.g(),h.core,3)&&h.g().show.blockLeft[3]==0);h.ok("{\"op\":\"next\"}");assert(h.press(3)==-1&&h.press(0)==1);h.judge(0,true);assert(h.score(0)==400);
  h.pick(7);assert(eligible(h.g(),h.core,3)&&h.g().show.sitOut==0);
  // Подвійне благословення: ×2 on a correct answer.
  h.buy(1,"double");assert(h.score(1)==300);h.refused("{\"op\":\"ability.buy\",\"team\":1,\"ability\":\"double\"}","limit");h.use(1,"double");h.ok("{\"op\":\"next\"}");assert(h.press(1)==1);h.judge(1,true);assert(h.score(1)==1100);
  // «Хто я?» cascade with clues, then mentor help during the 5-second answer.
  // Clues «400: …» … «100: …»: the price follows the open clue (RULES-DECISIONS #6).
  h.pick(8);assert(h.g().price==400);h.ok("{\"op\":\"next\"}");h.ok("{\"op\":\"clue.next\"}");assert(h.g().clue==1&&h.g().price==300);assert(h.press(2)==1);h.judge(2,true);assert(h.score(2)==300);
  h.pick(9);h.ok("{\"op\":\"next\"}");assert(h.press(3)==1);h.use(3,"mentor");assert(h.g().consultTeam==3);h.judge(3,true);assert(h.score(3)==400);
  h.refused("{\"op\":\"select\",\"q\":9}","locked");
  h.skip(10);h.skip(11);
  // «Числа»: closest written number wins.
  h.pick(12);h.ok("{\"op\":\"next\"}");assert(h.g().phase==Writing);
  h.ok("{\"op\":\"value\",\"q\":12,\"team\":0,\"value\":16}");h.ok("{\"op\":\"value\",\"q\":12,\"team\":1,\"value\":30}");
  h.ok("{\"op\":\"next\"}");h.ok("{\"op\":\"entries.commit\",\"q\":12}");assert(h.score(0)==500&&h.score(1)==1100);
  for(int q=13;q<19;++q)h.skip(q);
  h.refused("{\"op\":\"block\",\"block\":2}","locked");
  h.skip(19);h.ok("{\"op\":\"block\",\"block\":2}");assert(h.g().block==2);
  for(int q=20;q<35;++q)h.skip(q);
  {auto st=h.get("state");auto qs=st.json["arena"]["questions"];assert(!strcmp(qs[28][5]|"","?")&&qs[28][6]==true);}
  h.refused("{\"op\":\"block\",\"block\":3}","locked");h.skip(35);
  h.ok("{\"op\":\"block\",\"block\":3}");
  {auto pub=h.get("public");assert(!strcmp(pub.json["scenario"]["blocks"][3]["title"],"Аукціон"));}
  // Auction as Misha plays it (RULES-DECISIONS #3-5): any whole bid 0..score,
  // passing allowed, every bid judged on its own, several teams may win.
  h.pick(36);h.ok("{\"op\":\"next\"}");assert(h.g().phase==Bidding);
  {const int s0=h.score(0),s1=h.score(1),s2=h.score(2),s3=h.score(3);
   h.refused("{\"op\":\"bid\",\"q\":36,\"team\":3,\"value\":"+std::to_string(s3+1)+"}","funds");
   h.refused("{\"op\":\"mark\",\"q\":36,\"team\":1,\"mark\":\"correct\"}","bad_phase");
   h.ok("{\"op\":\"bid\",\"q\":36,\"team\":1,\"value\":130}");h.ok("{\"op\":\"bid\",\"q\":36,\"team\":0,\"value\":100}");
   h.ok("{\"op\":\"bid\",\"q\":36,\"team\":3,\"value\":75}"); // step 1: any whole number
   h.refused("{\"op\":\"bids.close\",\"q\":36,\"team\":1}","bad_arg");
   h.ok("{\"op\":\"bids.close\",\"q\":36,\"team\":-1}");assert(h.g().phase==Entry&&h.g().player==-1);
   {auto pub=h.get("public");auto bids=pub.json["bids"];assert(bids.size()==3&&bids[0]["team"]==0&&bids[0]["value"]==100&&bids[0]["ok"].isNull());}
   h.refused("{\"op\":\"mark\",\"q\":36,\"team\":2,\"mark\":\"correct\"}","bad_phase"); // team 2 passed
   h.refused("{\"op\":\"mark\",\"q\":36,\"team\":1,\"mark\":\"points\",\"points\":5}","bad_arg");
   h.ok("{\"op\":\"mark\",\"q\":36,\"team\":1,\"mark\":\"correct\"}");h.ok("{\"op\":\"mark\",\"q\":36,\"team\":0,\"mark\":\"wrong\"}");
   h.refused("{\"op\":\"entries.commit\",\"q\":36}","waiting"); // team 3 not judged yet
   h.ok("{\"op\":\"mark\",\"q\":36,\"team\":3,\"mark\":\"correct\"}");
   h.ok("{\"op\":\"entries.commit\",\"q\":36}");
   assert(h.score(1)==s1+130&&h.score(0)==s0-100&&h.score(3)==s3+75&&h.score(2)==s2&&h.g().phase==Resolved);
   {auto pub=h.get("public");auto bids=pub.json["bids"];assert(bids[0]["ok"]==false&&bids[1]["ok"]==true&&bids[2]["ok"]==true);}
   h.refused("{\"op\":\"mark\",\"q\":36,\"team\":0,\"mark\":\"correct\"}","bad_phase");
   // A mis-judged auction is taken back whole: every bid's score returns.
   h.ok("{\"op\":\"question.reset\",\"q\":36}");assert(h.score(0)==s0&&h.score(1)==s1&&h.score(3)==s3&&h.g().status[36]==0);
   // Everybody passes: the topic opens, nobody's score moves.
   const int t0=h.score(0),t1=h.score(1),t2=h.score(2),t3=h.score(3);
   h.pick(37);h.ok("{\"op\":\"next\"}");h.ok("{\"op\":\"bids.close\",\"q\":37,\"team\":-1}");
   assert(h.g().phase==Resolved&&h.score(0)==t0&&h.score(1)==t1&&h.score(2)==t2&&h.score(3)==t3);}
  // Cheap poll: unchanged revision answers a tiny body.
  {auto st=h.get("state");const uint32_t rev=st.json["rev"];auto same=h.get("state","rev="+std::to_string(rev));
   assert(same.json["same"]==true&&same.text.size()<64);auto pubSame=h.get("public","rev="+std::to_string(rev)+"&boot=700");assert(pubSame.json["same"]==true);
   assert(h.get("state","rev="+std::to_string(rev)+"&boot=699").json["same"].isNull());
   // 588 consoles poll with rev=-1 first: a full state, never bad_arg.
   for(const char *q:{"rev=-1","rev=abc","rev=","rev=1&boot=-1"}){auto old=h.get("public",q);assert(old.status==200&&old.json["same"].isNull()&&old.json["rev"]==rev);}}
  // Finish, then reveal the places from last to first.
  h.ok("{\"op\":\"view\",\"view\":\"team\",\"team\":1}");
  h.ok("{\"op\":\"session.finish\"}");
  {auto pub=h.get("public");assert(!strcmp(pub.json["view"],"results") && pub.json["ranking"].size()==4);
   assert(!pub.json.containsKey("question")&&!pub.json["stage"].containsKey("team"));}
  h.ok("{\"op\":\"final.next\"}");h.ok("{\"op\":\"final.next\"}");
  {auto pub=h.get("public");auto ranking=pub.json["stage"]["final"]["ranking"];assert(!strcmp(pub.json["view"],"final")&&ranking.size()==2);
   assert(!pub.json.containsKey("ranking") && !pub.json["teams"][1].containsKey("score"));
   assert(h.get("state").json["teams"][1]["score"]==h.score(1));
   assert(ranking[1]["place"]==4&&ranking[0]["place"]==3);}
  h.ok("{\"op\":\"final.next\"}");h.ok("{\"op\":\"final.next\"}");h.refused("{\"op\":\"final.next\"}","limit");
  {auto pub=h.get("public");auto ranking=pub.json["stage"]["final"]["ranking"];assert(ranking.size()==4&&ranking[0]["team"]==1&&ranking[0]["place"]==1&&!strcmp(ranking[0]["prize"],"Головний приз"));}
  h.ok("{\"op\":\"view\",\"view\":\"prize\",\"place\":1}");
  {auto pub=h.get("public");auto prizes=pub.json["stage"]["prizes"];assert(prizes.size()==1&&!strcmp(prizes[0]["image"]["src"],"prize1.jpg"));}
  h.ok("{\"op\":\"dice.roll\",\"count\":2}");
  {auto pub=h.get("public");auto dice=pub.json["stage"]["dice"];assert(!strcmp(pub.json["view"],"dice")&&dice["values"].size()==2);
   for(int v:dice["values"].as<JsonArrayConst>())assert(v>=1&&v<=6);}
  // A 588 checkpoint (shorter Game) is upgraded on load instead of lost.
  {Game snapshot=h.g();prepareCheckpoint(snapshot,h.now);std::vector<uint8_t> progress(SessionProgress::Size,0);
   std::vector<uint8_t> modern(Checkpoint::Size);Checkpoint::encode(progress.data(),snapshot,h.svc.ledger,9,modern.data());
   std::vector<uint8_t> legacy(Checkpoint::LegacySize);memcpy(legacy.data(),modern.data(),Checkpoint::GameOffset+LegacyGameSize);
   memcpy(legacy.data()+Checkpoint::LegacyLedgerOffset,modern.data()+Checkpoint::LedgerOffset,sizeof(CommandLedger));
   Checkpoint::Number::putNumber(legacy.data()+12,LegacyGameSize);
   Checkpoint::Number::putNumber(legacy.data()+Checkpoint::LegacySize-4,SettingsRecord::crc(legacy.data(),Checkpoint::LegacySize-4));
   assert(Checkpoint::validLegacy(legacy.data())&&!Checkpoint::valid(legacy.data()));
   MemoryFiles files;files.files[CheckpointStore::path(0)]=std::string(legacy.begin(),legacy.end());
   CheckpointStore store(files);std::vector<uint8_t> loaded(Checkpoint::Size);assert(store.load(loaded.data())&&Checkpoint::valid(loaded.data()));
   Game restored;memcpy(static_cast<void*>(&restored),loaded.data()+Checkpoint::GameOffset,sizeof restored);
   assert(!memcmp(&restored,&snapshot,LegacyGameSize)&&restored.show.viewTeam==-1&&restored.show.diceSides==6&&restored.show.sitOut==0);
   assert(Checkpoint::Number::number(loaded.data()+4)==9);}
  printf("PASS Bible Arena full game on the universal engine: presentation, locked pages, shop, shield/guard/double cards, mentor, cascade, numeric, per-bid auction with passes, final reveal, prize, dice, cheap poll, 588 checkpoint upgrade\n");
  return 0;
}
