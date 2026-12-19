#include "../src/arena/ScenarioEngine.h"
#include <cassert>
#include <cstdio>
#include <cstring>
#include <string>
#include <limits>

using namespace Scenario;
static const char *packageText=R"JSON({
 "format":"brainring.arena","version":1,"id":"engine","title":"Native tournament",
 "rules":{"captureSeconds":2,"answerSeconds":2,"writeSeconds":3,"attempts":1,"queue":true,"correct":"price","wrong":"price","falseStart":"block+penalty","falseStartPenalty":10,"reveal":"onOpen"},
 "abilities":[
  {"id":"double","effect":"multiplier","value":2,"grant":1,"limit":1},
  {"id":"shield","effect":"shield","grant":1},
  {"id":"again","effect":"extraAttempt","grant":1},
  {"id":"time","effect":"extraTime","value":5,"grant":1},
  {"id":"mentor","effect":"consult","value":3,"grant":1,"limit":1},
  {"id":"bonus","effect":"bonus","value":50,"cost":25,"grant":1},
  {"id":"manual","effect":"manual","grant":1}],
 "blocks":[{"id":"round","rules":{"chooser":"lastCorrect"},"questions":[
  {"id":"buzz","type":"buzzer","price":100},
  {"id":"clue","type":"cascade","price":300,"rules":{"attempts":2,"cascadeRestartTimer":false},"clues":[{"text":"A","price":300},{"text":"B","price":200},{"text":"C","price":100}]},
  {"id":"write","type":"written","price":200},
  {"id":"number","type":"numeric","target":100,"awards":[300,200,100]},
  {"id":"bid","type":"auction","price":100,"auction":{"stake":"points","win":"price+bid","min":50,"max":1000}},
  {"id":"props","type":"manual"},
  {"id":"notice","type":"info","text":"Break"}]}]
})JSON";

struct World {
  Package p;Game g;ControllerCore c;uint32_t now=100;
  explicit World(const char *source=packageText,bool rehearsal=false) {
    if(!p.load(source,strlen(source))){fprintf(stderr,"package: %s\n",p.error.c_str());abort();}
    c.points=7;c.answerSeconds=42;c.waitSeconds=3;c.falseStartPenalty=4;
    assert(Scenario::start(g,c,p,1234,100000,rehearsal,now)==Accepted);
  }
  Result cmd(const char *json) {
    StaticJsonDocument<1024> d;assert(!deserializeJson(d,json));
    if(!d.containsKey("session"))d["session"]=g.sessionId;
    if(!d.containsKey("expectedRev"))d["expectedRev"]=g.rev;
    return Scenario::command(g,c,p,d.as<JsonObjectConst>(),now);
  }
  void ok(const char *json) {const auto r=cmd(json);if(r!=Accepted){fprintf(stderr,"command %s -> %s phase=%s\n",json,resultName(r),phaseName(Phase(g.phase)));abort();}}
  void pick(int q,bool replay=false,const int64_t *net=nullptr) {assert(Scenario::select(g,c,p,q,replay,now,net)==Accepted);}
  void go() {assert(Scenario::host(g,c,p,false,now)==Accepted);}
  void open(int q) {pick(q);go();}
  void step(uint32_t ms) {now+=ms;Scenario::tick(g,c,p,now);}
  int hit(int t){return Scenario::press(g,c,p,t,now);}
  void judge(int t,bool correct){assert(Scenario::judge(g,c,p,g.q,t,correct,now)==Accepted);}
};

static void physicalAndCompensation() {
  World w;
  assert(sizeof(Game)<=12*1024 && sizeof(JournalEntry)==40);
  assert(w.g.state==Running&&w.g.phase==Idle&&w.g.q==-1&&w.c.points==0);
  w.go();assert(w.g.q==0&&w.g.phase==Ready&&!w.g.textShown);
  assert(w.g.rules.captureSeconds==2&&w.g.rules.chooser==1); // package then block
  assert(w.hit(2)==0&&w.c.scores[2]==-10&&!eligible(w.g,w.c,2));
  assert(w.hit(2)==-1&&w.c.scores[2]==-10);
  assert(w.cmd("{\"op\":\"unselect\"}")==Locked); // a penalized question cannot disappear
  ++w.now;w.go();assert(w.g.phase==Open&&w.g.textShown);
  assert(Scenario::press(w.g,w.c,w.p,0,w.now-1)==-1);
  assert(w.hit(0)==1);const auto inputRound=w.c.inputRound;
  assert(w.hit(1)==0&&w.hit(3)==0&&w.g.queueCount==2&&w.c.inputRound==inputRound);
  const auto oldRev=w.g.rev;
  w.judge(0,false);assert(w.g.phase==Answer&&w.g.player==1&&w.c.scores[0]==-100);
  w.judge(1,true);assert(w.g.phase==Resolved&&w.g.status[0]==1&&w.g.chooser==1&&w.c.scores[1]==100);
  StaticJsonDocument<256> stale;stale["op"]="judge";stale["q"]=0;stale["team"]=1;stale["ok"]=true;stale["expectedRev"]=oldRev;
  assert(Scenario::command(w.g,w.c,w.p,stale.as<JsonObjectConst>(),w.now)==Stale&&w.c.scores[1]==100);
  const uint32_t award=w.g.journal[w.g.journalCount-1].seq;
  assert(Scenario::undo(w.g,w.c,w.p,award,w.now)==Accepted&&w.c.scores[1]==0&&w.g.phase==Resolved);
  assert(Scenario::undo(w.g,w.c,w.p,award,w.now)==Locked);
  w.ok("{\"op\":\"question.void\",\"q\":0}");
  for(unsigned t=0;t<w.g.teams;++t)assert(!w.c.scores[t]&&!w.g.questionNet[t]);
  assert(w.g.status[0]==2&&w.g.phase==Resolved);
  w.ok("{\"op\":\"question.reset\",\"q\":0}");assert(!w.g.status[0]&&w.g.q==-1&&w.g.phase==Idle);
  w.go();assert(w.g.q==0);
  for(int t=0;t<4;++t)assert(w.hit(t)==0);
  const auto rev=w.g.rev;
  assert(Scenario::open(w.g,w.c,w.p,w.now)==Waiting&&w.g.phase==Ready&&w.g.q==0&&w.g.rev==rev);
  assert(Scenario::host(w.g,w.c,w.p,true,w.now)==Accepted&&w.g.phase==Resolved&&w.g.state==Running);
  puts("PASS scenario physical flow, simultaneous queue, no hidden skip, scoped verdict, compensating undo/void/reset");
}

static void timersCirclesAndCascade() {
  World w;w.open(0);assert(w.hit(0)==1);w.step(2000);
  assert(w.g.phase==Answer&&w.g.answerExpired&&w.c.live.phase==6&&!w.c.scores[0]);
  w.judge(0,true);assert(w.c.scores[0]==100); // timeout awaits human verdict
  w.pick(1);assert(w.g.rules.attempts==2&&w.g.price==300);w.go();w.step(500);assert(w.hit(0)==1);
  w.step(500);w.ok("{\"op\":\"clue.next\"}");
  assert(w.g.clue==1&&w.g.price==200&&w.g.phase==Open&&timerLeft(w.g.timer,w.now)==1500);
  assert(Scenario::judge(w.g,w.c,w.p,1,0,true,w.now)==BadPhase); // old clue's verdict
  w.step(1500);assert(w.g.phase==Ready&&w.g.clue==1); // another clue is available
  w.ok("{\"op\":\"clue.next\"}");assert(w.g.clue==2&&w.g.price==100&&w.g.phase==Ready);
  w.go();assert(w.hit(1)==1);w.judge(1,true);assert(w.g.status[1]==1&&w.c.scores[1]==100);

  World rounds;rounds.pick(0);rounds.g.rules.circles=2;rounds.g.rules.queue=false;rounds.go();
  for(int pass=1;pass<=2;++pass){for(int t=0;t<4;++t){assert(rounds.hit(t)==1);rounds.judge(t,false);}
    if(pass==1){assert(rounds.g.phase==Ready&&rounds.g.circle==2);rounds.go();}}
  assert(rounds.g.phase==Resolved);for(int t=0;t<4;++t)assert(rounds.c.scores[t]==-200);

  World rollover;rollover.now=UINT32_MAX-1000;rollover.open(0);rollover.step(1999);assert(rollover.g.phase==Open);
  rollover.step(1);assert(rollover.g.phase==Resolved);
  puts("PASS scenario deadlines, rollover, timeout without auto-verdict, circles and clue capture context");
}

static void entriesNumericAndAtomicity() {
  World written;written.open(2);
  written.ok("{\"op\":\"mark\",\"q\":2,\"team\":0,\"mark\":\"correct\"}");
  written.ok("{\"op\":\"mark\",\"q\":2,\"team\":1,\"mark\":\"wrong\"}");
  written.ok("{\"op\":\"mark\",\"q\":2,\"team\":2,\"mark\":\"points\",\"points\":12345}");
  assert(written.cmd("{\"op\":\"entries.commit\",\"q\":2}")==BadPhase);
  written.step(3000);assert(written.g.phase==Entry);
  written.ok("{\"op\":\"entries.commit\",\"q\":2}");
  assert(written.c.scores[0]==200&&written.c.scores[1]==-200&&written.c.scores[2]==12345&&written.g.entriesCommitted);
  assert(written.cmd("{\"op\":\"entries.commit\",\"q\":2}")==BadPhase);
  assert(written.cmd("{\"op\":\"mark\",\"q\":2,\"team\":0,\"mark\":\"wrong\"}")==BadPhase);

  for(bool tieAll:{true,false}){
    World numeric;numeric.open(3);numeric.g.rules.numericTieAll=tieAll;
    for(int t=0;t<4;++t){char json[128];const int values[]={98,102,105,120};snprintf(json,sizeof json,"{\"op\":\"value\",\"q\":3,\"team\":%d,\"value\":%d}",t,values[t]);numeric.ok(json);}
    numeric.go();numeric.ok("{\"op\":\"entries.commit\",\"q\":3}");
    assert(numeric.c.scores[0]==(tieAll?300:0)&&numeric.c.scores[1]==(tieAll?300:0)&&numeric.c.scores[2]==100&&!numeric.c.scores[3]);
  }
  const auto a=distance(-std::numeric_limits<double>::max(),std::numeric_limits<double>::max());
  const auto b=distance(0,std::numeric_limits<double>::max());assert(a.half&&compare(a,b)>0);

  World overflow;overflow.open(2);overflow.go();overflow.c.scores[1]=ControllerCore::ScoreMax;
  overflow.ok("{\"op\":\"mark\",\"q\":2,\"team\":0,\"mark\":\"correct\"}");
  overflow.ok("{\"op\":\"mark\",\"q\":2,\"team\":1,\"mark\":\"correct\"}");
  const auto rev=overflow.g.rev;const auto logs=overflow.g.journalCount;
  assert(overflow.cmd("{\"op\":\"entries.commit\",\"q\":2}")==Limit);
  assert(!overflow.c.scores[0]&&overflow.c.scores[1]==ControllerCore::ScoreMax&&overflow.g.rev==rev&&overflow.g.journalCount==logs&&!overflow.g.entriesCommitted);
  puts("PASS written/manual entries, numeric ties and competition places, cutoff, finite extremes, atomic overflow refusal");
}

static void auctionAndAllTypes() {
  World w;w.c.scores[0]=500;w.c.scores[1]=500;w.open(4);
  w.ok("{\"op\":\"bid\",\"q\":4,\"team\":0,\"value\":300}");
  w.ok("{\"op\":\"bid\",\"q\":4,\"team\":1,\"value\":300}");
  assert(w.cmd("{\"op\":\"bids.close\",\"q\":4,\"team\":-1}")==Tie&&!w.g.bidsClosed);
  assert(w.cmd("{\"op\":\"bids.close\",\"q\":4,\"team\":2}")==BadArg);
  assert(w.cmd("{\"op\":\"bid\",\"q\":4,\"team\":0,\"value\":600}")==Funds);
  w.ok("{\"op\":\"bids.close\",\"q\":4,\"team\":1}");
  assert(w.g.player==1&&w.g.bidsClosed&&w.c.scores[0]==500&&w.c.scores[1]==500);
  assert(w.cmd("{\"op\":\"bid\",\"q\":4,\"team\":0,\"value\":400}")==BadPhase);
  w.judge(1,false);assert(w.c.scores[0]==500&&w.c.scores[1]==200);
  w.pick(4,true);w.go();w.ok("{\"op\":\"bid\",\"q\":4,\"team\":0,\"value\":100}");
  w.ok("{\"op\":\"bids.close\",\"q\":4,\"team\":-1}");w.judge(0,true);assert(w.c.scores[0]==700);
  w.open(5);assert(w.g.phase==Entry);
  w.ok("{\"op\":\"mark\",\"q\":5,\"team\":0,\"mark\":\"points\",\"points\":-123}");
  w.ok("{\"op\":\"entries.commit\",\"q\":5}");assert(w.c.scores[0]==577);
  w.open(6);assert(w.g.phase==Resolved&&w.g.status[6]==1);
  assert(Scenario::next(w.g,w.c,w.p,w.now)==Waiting&&w.g.state==Running);
  w.ok("{\"op\":\"session.finish\"}");assert(w.g.state==Finished&&w.c.live.phase==7);
  w.ok("{\"op\":\"view\",\"view\":\"scores\"}");
  assert(w.cmd("{\"op\":\"score.adjust\",\"team\":0,\"delta\":1}")==NotRunning);
  w.ok("{\"op\":\"session.close\"}");assert(!active(w.g)&&w.c.points==7&&w.c.answerSeconds==42&&w.c.waitSeconds==3&&w.c.falseStartPenalty==4);
  puts("PASS auction ties and selected-only settlement, manual/info types, explicit finish and original Classic restoration");
}

static void cardsAndRecovery() {
  World w;w.pick(0);
  assert(w.cmd("{\"op\":\"ability.buy\",\"team\":0,\"ability\":\"bonus\"}")==Funds);
  w.ok("{\"op\":\"ability.use\",\"team\":0,\"ability\":\"bonus\"}");assert(w.c.scores[0]==50);
  const auto bonus=w.g.journal[w.g.journalCount-1].seq;
  w.ok("{\"op\":\"ability.buy\",\"team\":0,\"ability\":\"bonus\"}");assert(w.c.scores[0]==25&&w.g.cards[0][5].have==1);
  const auto purchase=w.g.journal[w.g.journalCount-1].seq;
  assert(Scenario::undo(w.g,w.c,w.p,purchase,w.now)==Accepted&&w.c.scores[0]==50&&!w.g.cards[0][5].have);
  w.ok("{\"op\":\"ability.use\",\"team\":0,\"ability\":\"double\"}");
  const auto multiplier=w.g.journal[w.g.journalCount-1].seq;
  assert(Scenario::undo(w.g,w.c,w.p,multiplier,w.now)==Accepted&&w.g.effects[0].multiplier==1&&w.g.cards[0][0].have==1);
  w.ok("{\"op\":\"ability.use\",\"team\":0,\"ability\":\"double\"}");
  w.ok("{\"op\":\"ability.use\",\"team\":0,\"ability\":\"shield\"}");const auto shield=w.g.journal[w.g.journalCount-1].seq;
  w.go();assert(w.hit(0)==1);w.judge(0,false);assert(w.c.scores[0]==50&&!w.g.effects[0].shield&&!eligible(w.g,w.c,0));
  assert(Scenario::undo(w.g,w.c,w.p,shield,w.now)==Locked);
  w.ok("{\"op\":\"ability.use\",\"team\":0,\"ability\":\"again\"}");assert(eligible(w.g,w.c,0));
  assert(w.hit(0)==1);w.judge(0,true);assert(w.c.scores[0]==250&&w.g.effects[0].multiplier==1);
  w.ok("{\"op\":\"question.void\",\"q\":0}");assert(!w.c.scores[0]);
  assert(Scenario::undo(w.g,w.c,w.p,bonus,w.now)==Accepted&&!w.c.scores[0]&&w.g.cards[0][5].have==1); // void already reversed bonus score

  World help;help.open(0);assert(help.hit(0)==1);
  help.ok("{\"op\":\"ability.use\",\"team\":0,\"ability\":\"time\"}");assert(timerLeft(help.g.timer,help.now)==7000);
  const auto extra=help.g.journal[help.g.journalCount-1].seq;help.step(1000);
  assert(Scenario::undo(help.g,help.c,help.p,extra,help.now)==Accepted&&timerLeft(help.g.timer,help.now)==1000);
  help.ok("{\"op\":\"ability.use\",\"team\":0,\"ability\":\"mentor\"}");
  assert(help.g.consult.running&&!help.g.timer.running&&help.g.consultSuspends);
  help.step(500);help.ok("{\"op\":\"session.pause\"}");
  const auto left=timerLeft(help.g.consult,help.now);help.step(5000);assert(timerLeft(help.g.consult,help.now)==left);
  assert(help.hit(1)==-1);
  Game checkpoint=help.g;prepareCheckpoint(checkpoint,help.now);ControllerCore restored=help.c;
  assert(Scenario::recover(checkpoint,restored,help.p,30)&&checkpoint.technical&&checkpoint.paused&&!checkpoint.consult.running);
  StaticJsonDocument<128> resume;resume["op"]="session.resume";
  assert(Scenario::command(checkpoint,restored,help.p,resume.as<JsonObjectConst>(),30)==Accepted);
  assert(timerLeft(checkpoint.consult,30)==left&&checkpoint.consult.running&&!checkpoint.timer.running);
  assert(Scenario::tick(checkpoint,restored,help.p,30+left)&&checkpoint.consultTeam==-1&&timerLeft(checkpoint.timer,30+left)==1000);
  assert(Scenario::tick(checkpoint,restored,help.p,30+left+1000)&&checkpoint.answerExpired&&checkpoint.phase==Answer);
  assert(!restored.scores[0]);

  World zero;zero.open(0);zero.now+=2000;Game due=zero.g;prepareCheckpoint(due,zero.now);
  assert(!due.timer.remaining&&due.timer.running);assert(Scenario::recover(due,zero.c,zero.p,0));
  assert(Scenario::command(due,zero.c,zero.p,resume.as<JsonObjectConst>(),0)==Accepted);
  Scenario::tick(due,zero.c,zero.p,0);assert(due.phase==Resolved); // zero remaining is not an unlimited timer
  puts("PASS card inventory/cost/limits, effect-aware Undo, score-only compensation, consult pause and restart recovery");
}

static void historyReplayRosterAndManualCapture() {
  World w;w.open(0);assert(w.hit(0)==1);w.judge(0,true);assert(w.c.scores[0]==100);
  w.open(6);int64_t previous[MaxTeams]={100};w.pick(0,true,previous);w.go();assert(w.hit(0)==1);w.judge(0,true);
  assert(w.c.scores[0]==200&&w.g.questionNet[0]==200);
  w.ok("{\"op\":\"question.void\",\"q\":0}");assert(!w.c.scores[0]);
  w.pick(5);w.go();
  for(unsigned i=0;i<260;++i)w.ok("{\"op\":\"score.adjust\",\"q\":5,\"team\":0,\"delta\":1,\"reason\":\"Виправлення\"}");
  assert(w.g.journalCount==JournalCapacity&&w.g.questionNet[0]==260);
  assert(Scenario::undo(w.g,w.c,w.p,1,w.now)==Locked);
  for(unsigned i=1;i<w.g.journalCount;++i)assert(w.g.journal[i].seq==w.g.journal[i-1].seq+1);
  assert(utf8(w.g.journal[w.g.journalCount-1].reason,strlen(w.g.journal[w.g.journalCount-1].reason)));
  w.ok("{\"op\":\"question.close\",\"q\":5}");w.ok("{\"op\":\"question.reset\",\"q\":5}");assert(!w.c.scores[0]);
  w.ok("{\"op\":\"team.add\",\"name\":\"New team\"}");assert(w.g.teams==5&&w.c.teamCount==5&&w.g.cards[4][0].have==1);
  assert(w.cmd("{\"op\":\"team.count\",\"count\":2}")==BadPhase);
  w.pick(0,true);w.g.rules.buzzer=false;w.go();assert(w.hit(0)==-1);
  w.ok("{\"op\":\"judge\",\"q\":0,\"team\":4,\"ok\":true}");assert(w.c.scores[4]==100&&w.g.phase==Resolved);
  std::string longName;for(unsigned i=0;i<40;++i)longName+="Ж";
  assert(validTeamName(longName.c_str()));longName+="Ж";assert(!validTeamName(longName.c_str()));
  assert(valid(w.g,w.p,w.c));
  World rehearsal(packageText,true);assert(rehearsal.g.rehearsal);rehearsal.ok("{\"op\":\"session.finish\"}");assert(rehearsal.g.rehearsal&&rehearsal.g.state==Finished);
  printf("PASS replay aggregate, bounded journal drain contract, 32-team-safe roster, manual capture, rehearsal; Game=%zu bytes\n",sizeof(Game));
}

static void oneShotExtraAttempts() {
  constexpr auto use=R"({"op":"ability.use","team":0,"ability":"again"})";
  auto wrong=[](World &w){assert(w.hit(0)==1);w.judge(0,false);};
  // A spent card doesn't refresh with the ordinary attempt budget, whether
  // the circle ends via timeout or after all teams exhaust their attempts.
  for(bool timeout:{false,true}){
    World w;w.pick(0);w.g.rules.circles=2;w.go();wrong(w);w.ok(use);
    const auto spent=w.g.nextSeq-1;wrong(w);
    if(timeout)w.step(2000);
    else for(int t=1;t<4;t++){assert(w.hit(t)==1);w.judge(t,false);}
    assert(w.g.circle==2&&w.g.phase==Ready);
    // Reboot and resume must preserve this same budget.
    Game snapshot=w.g;prepareCheckpoint(snapshot,w.now);w.g=snapshot;w.now=15;
    assert(recover(w.g,w.c,w.p,w.now));w.ok(R"({"op":"session.resume"})");
    w.go();wrong(w);assert(w.hit(0)==-1);
    assert(undo(w.g,w.c,w.p,spent,w.now)==Locked);
  }
  // A later, still-unused card survives the reset and remains refundable.
  World stack;stack.pick(0);stack.g.rules.circles=2;stack.go();wrong(stack);stack.ok(use);wrong(stack);
  stack.ok(R"({"op":"ability.grant","team":0,"ability":"again","count":1})");
  stack.ok(use);const auto unused=stack.g.nextSeq-1;
  stack.ok(R"({"op":"capture.close"})");stack.go();wrong(stack);assert(eligible(stack.g,stack.c,0));
  assert(undo(stack.g,stack.c,stack.p,unused,stack.now)==Accepted&&!eligible(stack.g,stack.c,0));
  // The same rule applies when a clue, rather than the clock, starts the
  // next capture, including a clue that interrupts a bonus answer.
  for(bool interrupted:{false,true})for(bool reset:{false,true}){
    World w;w.pick(1);w.g.rules.attempts=1;w.g.rules.cascadeResetAttempts=reset;
    w.go();wrong(w);w.ok(use);const auto spent=w.g.nextSeq-1;assert(w.hit(0)==1);
    if(!interrupted)w.judge(0,false);
    w.ok(R"({"op":"clue.next"})");
    if(reset)wrong(w);
    assert(w.hit(0)==-1&&undo(w.g,w.c,w.p,spent,w.now)==Locked);
  }
  // Older firmware saved *all* grants after resetting a circle's attempts.
  // Its complete receipt list distinguishes a spent grant from another
  // team's unused grant; a truncated history cannot and is left unchanged.
  World old;old.pick(0);old.g.rules.circles=2;old.go();wrong(old);old.ok(use);wrong(old);
  old.ok(R"({"op":"ability.use","team":1,"ability":"again"})");
  old.ok(R"({"op":"capture.close"})");old.g.effects[0].extraAttempts=1; // exact old-writer value
  Game truncated=old.g;
  memmove(truncated.journal,truncated.journal+1,--truncated.journalCount*sizeof(JournalEntry));
  ControllerCore copy=old.c;
  assert(recover(truncated,copy,old.p,15)&&truncated.effects[0].extraAttempts==1);
  assert(recover(old.g,old.c,old.p,15)&&!old.g.effects[0].extraAttempts&&old.g.effects[1].extraAttempts==1);
  // A winning response on a second chance used the card, too.
  World win;win.open(0);wrong(win);win.ok(use);const auto spent=win.g.nextSeq-1;
  assert(win.hit(0)==1&&undo(win.g,win.c,win.p,spent,win.now)==Locked);
  win.judge(0,true);assert(undo(win.g,win.c,win.p,spent,win.now)==Locked);
  puts("PASS one-shot extra attempts across circle, clue, queue-independent verdict and reboot");
}

static void questionScopedAdjustments() {
  World w;w.pick(0);
  w.ok(R"({"op":"score.adjust","team":0,"delta":25,"q":-1})");
  w.ok(R"({"op":"unselect"})");w.pick(0);
  w.ok(R"({"op":"score.adjust","team":0,"delta":50,"q":0})");
  assert(w.cmd(R"({"op":"unselect"})")==Locked);
  const auto rev=w.g.rev;
  assert(w.cmd(R"({"op":"score.adjust","team":0,"delta":100,"q":1})")==Stale);
  assert(w.g.rev==rev&&w.c.scores[0]==75&&w.g.questionNet[0]==50);
  w.ok(R"({"op":"question.close","q":0})");
  w.ok(R"({"op":"question.void","q":0})");
  assert(w.c.scores[0]==25&&!w.g.questionNet[0]);
  puts("PASS global corrections survive void; a question correction cannot be orphaned by unselect");
}

static void recoveredEntriesAndTimers(){
  World w;w.open(0);assert(w.hit(0)==1);w.step(500);w.judge(0,true);
  w.pick(2);assert(!w.g.timer.total&&!w.g.timer.remaining&&!w.g.captureRemaining);
  w.go();w.go();
  w.g.show.sitOut=2;w.g.entries[1].mark=CorrectMark;
  assert(w.cmd(R"({"op":"entries.commit","q":2})")==Waiting);
  w.ok(R"({"op":"mark","q":2,"team":0,"mark":"correct"})");
  w.ok(R"({"op":"entries.commit","q":2})");
  assert(w.c.scores[0]==300&&w.c.scores[1]==0);
  w.open(3);w.go();
  w.g.show.sitOut=2;w.g.entries[1].hasValue=true;w.g.entries[1].value=100;
  w.ok(R"({"op":"value","q":3,"team":0,"value":99})");
  w.ok(R"({"op":"entries.commit","q":3})");
  assert(w.c.scores[0]==600&&w.c.scores[1]==0&&!w.g.entries[1].hasValue);
  puts("PASS fresh question clocks and stale ineligible written/numeric entries ignored");
}

static void decimalNumericTies() {
  // Real JSON package and operator commands. Reversing the order must not
  // affect either a split prize or the next competition place.
  struct Pair {const char *target,*first,*second,*third;};
  for(const Pair &pair : {Pair{"0.2","0.1","0.3","0.300001"},
                         {"0.3","0.35","0.25","0.249999"},
                         {"-125.75","-125.66","-125.84","-125.840001"},
                         {"0.00000002","0.00000003","0.00000001","0.000000031"}})
    for(bool tieAll:{true,false}){
      const auto source = std::string(R"({"format":"brainring.arena","version":1,"id":"fraction","rules":{"numericTie":")")
        + (tieAll?"all":"none") + R"("},"blocks":[{"id":"b","questions":[{"id":"q","type":"numeric","target":)"
        + pair.target + R"(,"awards":[300,200,100]}]}]})";
      World w(source.c_str());w.open(0);
      unsigned team=0;
      for(const char *v:{pair.first,pair.second,pair.third}){
        char json[128];snprintf(json,sizeof json,R"({"op":"value","q":0,"team":%u,"value":%s})",team++,v);
        w.ok(json);
      }
      w.go();w.ok(R"({"op":"entries.commit","q":0})");
      assert(w.c.scores[0]==(tieAll?300:0)&&w.c.scores[1]==(tieAll?300:0)&&w.c.scores[2]==100);
    }
  assert(compare(distance(1e15-0.125,1e15),distance(1e15+0.25,1e15))<0);
  assert(compare(distance(0.3,0.2),distance(0.3000000000001,0.2))<0);
  assert(compare(distance(10000000000000.0,0),distance(10000000000000.002,0))<0);
  const char *close=R"({"format":"brainring.arena","version":1,"id":"close","blocks":[{"id":"b","questions":[{"id":"q","type":"numeric","target":0,"awards":[300,200,100]}]}]})";
  World precise(close);precise.open(0);
  precise.ok(R"({"op":"value","q":0,"team":0,"value":0.3})");
  precise.ok(R"({"op":"value","q":0,"team":1,"value":0.3000000000000001})");
  precise.ok(R"({"op":"value","q":0,"team":2,"value":0.3000000000000002})");
  precise.go();precise.ok(R"({"op":"entries.commit","q":0})");
  assert(precise.c.scores[0]==300&&precise.c.scores[1]==200&&precise.c.scores[2]==100);
  puts("PASS decimal distances, both tie policies, competition rank, close distinct answers and large values");
}

int main() {
  oneShotExtraAttempts();decimalNumericTies();
  questionScopedAdjustments();recoveredEntriesAndTimers();
  physicalAndCompensation();timersCirclesAndCascade();entriesNumericAndAtomicity();
  auctionAndAllTypes();cardsAndRecovery();historyReplayRosterAndManualCapture();
}
