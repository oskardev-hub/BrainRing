#include "../src/runtime/OperatorApi.h"
#include "../src/runtime/BleOutbox.h"
#include <cassert>
#include <cstdio>
#include <cstring>

static uint32_t randomWord() { return 1; }
struct Match {
  ControllerCore core;
  Arena::Game game;
  uint32_t now = 100;
  Arena::Res send(Arena::Op op, const Arena::Args &args = Arena::Args()) {
    const auto result = Arena::command(game,core,op,args,++now,randomWord);
    if(result==Arena::Res::Accepted) { Arena::touch(game); Arena::sync(game,core,now); }
    return result;
  }
  void ok(Arena::Op op, const Arena::Args &args = Arena::Args()) {
    assert(send(op,args)==Arena::Res::Accepted);
  }
  void enter() { ok(Arena::Op::Enter); }
  void start() { ok(Arena::Op::Start); }
  void next() { ok(Arena::Op::Next); if(game.stage==Arena::Break)ok(Arena::Op::Next); }
  void question() {
    assert(game.stage==Arena::Board);
    Arena::Args a;
    for(unsigned cat=0;cat<Arena::Categories&&a.cat<0;++cat)
      for(unsigned cell=0;cell<Arena::Cells;++cell)
        if(game.cats[cat].block==Arena::block(game)&&!Arena::used(game,Arena::cellIndex(cat,cell))) {
          a.cat=cat;a.cell=cell;break;
        }
    assert(a.cat>=0);
    const auto kind=game.cats[a.cat].kind;
    ok(Arena::Op::Pick,a);
    if(game.stage==Arena::Written) {
      a=Arena::Args();a.team=0;a.hasState=true;a.state=kind==Arena::Closest?Arena::Value:Arena::Right;
      a.hasValue=true;a.value=17;ok(Arena::Op::WriteEntry,a);
      a=Arena::Args();a.hasValue=true;a.value=17;ok(Arena::Op::WriteJudge,a);
    } else {
      assert(core.button(false,++now)==3 && core.press(0,++now)==1);
      assert(Arena::classicAllowed(game,core,1));
      assert(core.button(false,++now)==6 && Arena::sync(game,core,now));
    }
    assert(game.stage==Arena::Done);
    next();
  }
  void allIn() {
    assert(game.stage==Arena::Stakes);
    Arena::Args a;a.team=0;a.hasValue=true;a.value=core.scores[0];ok(Arena::Op::Stake,a);
    ok(Arena::Op::BiddingStart);
    a=Arena::Args();a.team=0;a.count=1;ok(Arena::Op::Bid,a);
    ok(Arena::Op::Sold);
    a=Arena::Args();a.hasState=true;a.state=Arena::Right;ok(Arena::Op::AuctionJudge,a);
    next();
  }
};

static void fullTournament(bool largest) {
  Match m;m.enter();
  if(largest) {
    for(int c=0;c<9;++c) {
      Arena::Args a;a.cat=c;for(auto &v:a.v)v=2000;m.ok(Arena::Op::CategorySet,a);
    }
    Arena::Args r;r.rule[6]=8;r.rule[7]=0;r.rule[8]=0;r.rule[9]=8;r.rule[10]=0;
    m.ok(Arena::Op::RulesSet,r);
  }
  m.start();
  while(m.game.stage==Arena::Board) {
    if(largest&&m.game.played==12) {
      for(unsigned i=0;i<8;++i){Arena::Args a;a.team=0;m.ok(Arena::Op::Buy,a);}
    }
    if(largest&&m.game.team[0].hand[Arena::Double]) {
      Arena::Args a;a.team=0;a.card=Arena::Double;m.ok(Arena::Op::Use,a);
    }
    m.question();
  }
  assert(m.game.played==36 && m.game.stage==Arena::Stakes);
  const int32_t expected=largest?88000:10200;
  assert(m.core.scores[0]==expected);
  for(unsigned i=0;i<4;++i)m.allIn();
  assert(m.game.stage==Arena::Reveal && m.core.scores[0]==expected*16);
  m.ok(Arena::Op::Reveal);
  assert(m.core.live.phase==7 && m.core.live.team==1);
  assert(m.core.scoreJournal.entries[m.core.scoreJournal.count-1].delta==expected*8);
  uint8_t encoded[Arena::RecordSize];Arena::capture(m.game,m.core);Arena::encode(m.game,encoded);
  ControllerCore restored;Arena::Game game;
  assert(Arena::decode(game,encoded,restored,2000) && restored.scores[0]==expected*16);
  uint8_t journal[ScoreJournal::Size];m.core.scoreJournal.encode(journal);
  ScoreJournal tail;assert(tail.decode(journal,4) && tail.matches(m.core.scoreJournal));
  assert(m.core.undoLastScore(++m.now) && m.core.scores[0]==expected*8);
  printf("PASS complete %s tournament: 36 questions + four all-in wins = %ld, exact recovery and undo\n",
         largest?"maximum configured":"default",long(expected*16));
}

int main() {
  int32_t signedValue=0;uint32_t unsignedValue=0;
  assert(OperatorApi::signedNumber("value=2147483647","value",signedValue)&&signedValue==ControllerCore::ScoreMax);
  assert(OperatorApi::signedNumber("value=-2147483647","value",signedValue)&&signedValue==ControllerCore::ScoreMin);
  assert(!OperatorApi::signedNumber("value=-2147483648","value",signedValue));
  assert(OperatorApi::number("n=4294967295","n",unsignedValue)&&unsignedValue==UINT32_MAX);
  assert(!OperatorApi::number("n=4294967296","n",unsignedValue));
  {
    ControllerCore c;OperatorApi::State st;Arena::defaults(st.arena);
    st.arena.rev=40;strcpy(st.arena.cats[0].name,"Previous template");st.arena.rules.cardPrice=500;
    auto result=OperatorApi::request(st,c,"cid=pc&n=1&op=a_enter&ar=40",true,100,randomWord);
    assert(result.result==OperatorApi::Result::Accepted && st.arena.rev==41);
    result=OperatorApi::request(st,c,"cid=pc&n=2&op=a_defaults&ar=41",true,200,randomWord);
    assert(result.result==OperatorApi::Result::Accepted && st.arena.rev==42 && st.arena.rules.cardPrice==300);
    assert(strcmp(st.arena.cats[0].name,"Previous template"));
    result=OperatorApi::request(st,c,"cid=oldtab&n=1&op=a_start&ar=41",true,201,randomWord);
    assert(result.result==OperatorApi::Result::Stale && st.arena.stage==Arena::Setup);
    result=OperatorApi::request(st,c,"cid=pc&n=3&op=a_exit&ar=42",true,300,randomWord);
    assert(result.result==OperatorApi::Result::Accepted && st.arena.rev==43);
    result=OperatorApi::request(st,c,"cid=pc&n=4&op=a_enter&ar=43",true,400,randomWord);
    assert(result.result==OperatorApi::Result::Accepted && st.arena.rev==44);
    result=OperatorApi::request(st,c,"cid=oldtab&n=2&op=a_start&ar=42",true,401,randomWord);
    assert(result.result==OperatorApi::Result::Stale && st.arena.stage==Arena::Setup);
    puts("PASS template/default resets preserve monotonic Arena revisions and reject earlier setup views");
  }
  fullTournament(false);fullTournament(true);
  {
    Match m;assert(m.core.resizeTeams(13));
    assert(m.send(Arena::Op::Enter)==Arena::Res::Invalid && m.game.stage==Arena::Off && m.core.teamCount==13);
    assert(m.core.resizeTeams(1));assert(m.send(Arena::Op::Enter)==Arena::Res::Invalid);
    assert(m.core.resizeTeams(4));m.enter();
    m.core.activeMask=1;m.core.refreshMask();
    assert(!strcmp(Arena::startError(m.game,m.core),"active") && m.send(Arena::Op::Start)==Arena::Res::Invalid);
    Arena::Args a;a.team=1;a.hasState=true;a.state=1;m.ok(Arena::Op::TeamName,a);
    assert(m.core.activeMask==3);m.start();
    a=Arena::Args();a.team=2;assert(m.send(Arena::Op::Chooser,a)==Arena::Res::Invalid);
    a=Arena::Args();a.cat=3;a.cell=0;m.ok(Arena::Op::Pick,a);
    a=Arena::Args();a.team=2;a.hasState=true;a.state=Arena::Value;a.hasValue=true;a.value=7;
    assert(m.send(Arena::Op::WriteEntry,a)==Arena::Res::Invalid && m.core.press(2,++m.now)==-1);
    assert(!Arena::award(m.game,m.core,2,100));
    puts("PASS roster admission: 2..12 slots, two active players, inactive teams cannot choose or answer");
  }
  {
    Match m;m.enter();Arena::Args a;a.rule[0]=2;m.ok(Arena::Op::RulesSet,a);
    assert(!strcmp(Arena::startError(m.game,m.core),"round-layout"));
    assert(m.send(Arena::Op::Start)==Arena::Res::Invalid && m.game.stage==Arena::Setup && m.core.question==1);
    a=Arena::Args();a.rule[2]=19;m.ok(Arena::Op::RulesSet,a);
    assert(!strcmp(Arena::startError(m.game,m.core),"block-layout"));
    assert(m.send(Arena::Op::Start)==Arena::Res::Invalid);
    a=Arena::Args();a.rule[1]=10;m.ok(Arena::Op::RulesSet,a);m.start();
    while(m.game.stage==Arena::Board)m.question();
    assert(m.game.played==36 && m.game.stage==Arena::Stakes && Arena::round(m.game)==19);
    // Even a resumed old configuration with an early auction round cannot
    // abandon unplayed ordinary cells.
    m.game.used0=m.game.used1=0;m.game.played=18;m.game.rules.auctionRound=10;
    assert(!Arena::auctionTime(m.game));
    puts("PASS setup validates round/block arithmetic and never skips remaining ordinary cells");
  }
  {
    Match m;m.enter();m.start();
    assert(m.core.changeScore(0,9800,ScoreJournal::Correct));
    assert(Arena::award(m.game,m.core,0,400));
    assert(m.core.scores[0]==10200 && m.game.team[0].award==400);
    assert(m.core.scoreJournal.entries[m.core.scoreJournal.count-1].delta==400);
    m.game.stage=Arena::Stakes;m.core.scores[0]=5500;
    Arena::Args stake;stake.team=0;stake.hasValue=true;stake.value=5500;m.ok(Arena::Op::Stake,stake);
    assert(m.game.team[0].stake==5500);
  }
  {
    Match m;m.enter();Arena::Args a;a.cat=9;a.kind=Arena::Buzz;a.blockNo=2;
    for(auto &v:a.v)v=100;m.ok(Arena::Op::CategorySet,a);m.start();
    assert(!Arena::hasAuction(m.game));
    while(m.game.stage==Arena::Board)m.question();
    assert(m.game.stage==Arena::Reveal && m.game.played==40 && !Arena::remaining(m.game,0));
    assert(m.core.scores[0]==10600 && m.game.aq==0);
    m.ok(Arena::Op::Reveal);assert(m.game.stage==Arena::Final);
    m.game.rules.perRound=1;assert(Arena::roundCount(m.game)==40);
    puts("PASS no-auction configuration: all 40 selected cells finish before reveal; no phantom stakes");
  }
  {
    Match m;m.enter();Arena::Args a;a.cat=3;a.v[0]=0;m.ok(Arena::Op::CategorySet,a);m.start();
    m.game.team[0].hand[Arena::Double]=2;a=Arena::Args();a.team=0;a.card=Arena::Double;m.ok(Arena::Op::Use,a);
    assert(m.send(Arena::Op::Use,a)==Arena::Res::Invalid && m.game.team[0].hand[Arena::Double]==1);
    a=Arena::Args();a.cat=3;a.cell=0;m.ok(Arena::Op::Pick,a);
    a=Arena::Args();a.team=0;a.hasState=true;a.state=Arena::Value;a.hasValue=true;a.value=7;m.ok(Arena::Op::WriteEntry,a);
    a=Arena::Args();a.hasValue=true;a.value=7;m.ok(Arena::Op::WriteJudge,a);
    assert(m.game.result==1 && m.game.awardMask==1 && m.core.scores[0]==0 && m.core.scoreJournal.count==0);
    a=Arena::Args();a.hasState=true;a.state=-1;assert(m.send(Arena::Op::Hide,a)==Arena::Res::Invalid);
    puts("PASS zero-point question retains its winner; duplicate card benefit does not consume another card");
  }
  {
    Match m;m.enter();m.start();Arena::Args a;a.cat=1;a.cell=0;m.ok(Arena::Op::Pick,a);
    assert(ClassicOperator::apply(m.core,ClassicOperator::Action::Skip,++m.now)==4);
    assert(Arena::sync(m.game,m.core,m.now) && m.game.stage==Arena::Done && m.game.played==1);
    assert(m.core.question==2 && m.core.scores[0]==0);
    m.next();a.cat=3;m.ok(Arena::Op::Pick,a);
    for(unsigned i=0;i<2;++i){Arena::Args entry;entry.team=i;entry.hasState=true;entry.state=Arena::Value;entry.hasValue=true;entry.value=5;m.ok(Arena::Op::WriteEntry,entry);}
    m.core.scores[1]=ControllerCore::ScoreMax;
    const auto generation=m.core.generation;const auto journal=m.core.scoreJournal.count;
    a=Arena::Args();a.hasValue=true;a.value=5;
    assert(m.send(Arena::Op::WriteJudge,a)==Arena::Res::Invalid);
    assert(m.core.scores[0]==0 && m.core.scores[1]==ControllerCore::ScoreMax && !m.game.answerSet);
    assert(m.core.generation==generation && m.core.scoreJournal.count==journal);
    puts("PASS skipped Arena cell closes exactly once; multi-winner overflow rejects before any award");
  }
  {
    Match m;m.enter();m.start();Arena::Args a;a.cat=a.cell=0;m.ok(Arena::Op::Pick,a);
    assert(m.core.button(false,1000)==3 && m.core.tick(31000)==4);
    assert(Arena::sync(m.game,m.core,31000) && m.game.result==4);
    uint8_t record[Arena::RecordSize];Arena::capture(m.game,m.core);Arena::encode(m.game,record);
    ControllerCore c;Arena::Game g;assert(Arena::decode(g,record,c,40000));
    assert(g.result==4 && c.live.phase==4 && !Arena::hostControlsGameplay(g) && c.press(0,40001)==-1);
    a=Arena::Args();assert(Arena::command(g,c,Arena::Op::Hint,a,41000,randomWord)==Arena::Res::Accepted);
    assert(c.live.phase==0 && g.level==1 && !g.result && Arena::cellValue(g)==300);
    puts("PASS reboot while awaiting ladder hint preserves blocked gameplay and explicit next hint");
  }
  {
    Match m;m.enter();m.start();Arena::Args a;a.cat=1;a.cell=0;m.ok(Arena::Op::Pick,a);
    assert(m.core.live.phase==0&&m.core.waitSeconds==30);
    a=Arena::Args();a.rule[11]=45;a.rule[12]=9;m.ok(Arena::Op::RulesSet,a);
    assert(m.core.waitSeconds==45&&m.core.answerSeconds==9);
    assert(m.core.button(false,1000)==3&&m.core.openedAt==1000);
    m.now=1100;a.rule[11]=60;a.rule[12]=11;m.ok(Arena::Op::RulesSet,a);
    assert(m.core.waitSeconds==45&&m.core.openedAt==1000&&m.core.answerSeconds==11);
    m.ok(Arena::Op::Extend);assert(m.core.waitSeconds==60);
    a=Arena::Args();a.rule[11]=90;m.ok(Arena::Op::RulesSet,a);
    assert(m.core.waitSeconds==60&&m.core.openedAt==1000);
    assert(m.core.tick(60999)==0&&m.core.live.phase==2);
    assert(m.core.tick(61000)==4&&Arena::sync(m.game,m.core,61000));
    assert(m.game.stage==Arena::Done);m.now=62000;m.next();
    a=Arena::Args();a.cat=1;a.cell=1;m.ok(Arena::Op::Pick,a);
    assert(m.core.live.phase==0&&m.core.waitSeconds==90);
    assert(m.core.button(false,70000)==3&&m.core.press(0,70001)==1);
    m.now=70100;a=Arena::Args();a.rule[12]=30;m.ok(Arena::Op::RulesSet,a);
    assert(m.core.answerSeconds==11&&m.core.wonAt==70001);
    assert(m.core.button(true,70200)==7);Arena::sync(m.game,m.core,70200);
    assert(m.core.live.phase==2&&m.core.answerSeconds==30);
    puts("PASS live timer edits: Reading uses next press limit; active open/+15 and answering deadlines preserved");
  }
  {
    ControllerCore c;c.remoteEnabled=true;c.autoAdvance=false;c.scores[0]=ControllerCore::ScoreMax;
    assert(c.button(false,1)==3 && c.press(0,2)==1);
    uint8_t command[20]={0x55,4,0};command[4]=c.live.roundToken;command[5]=c.live.phase;command[6]=c.live.team;command[17]=1;
    ControllerCore::checksum(command);const auto generation=c.generation;
    assert(!c.accept(command,20,3) && c.live.phase==3 && c.generation==generation && !c.sequenceValid);
    c.scores[0]=ControllerCore::ScoreMin;c.wrongPenalty=1;
    assert(c.button(true,4)==-1 && c.attempts[0]==0 && c.live.team==1 && c.scoreJournal.count==0);
  }
  {
    ControllerCore c;c.scores[0]=163200;c.scores[1]=-70000;c.scores[2]=ControllerCore::ScoreMax;c.scores[3]=ControllerCore::ScoreMin;
    uint8_t legacy[20],full[20];c.config(0x53,legacy);c.config(0x73,full);
    assert(ScoreJournal::get(legacy+2,2)==32767 && ScoreJournal::get(legacy+4,2)==32768);
    assert(full[0]==0x73 && full[18]==1);
    for(unsigned i=0;i<4;++i)assert(ScoreJournal::get(full+2+i*4,4)==uint32_t(c.scores[i]));
    uint8_t checksum=0;for(auto v:full)checksum^=v;assert(!checksum);
    BleOutbox out;assert(out.push(full,20,1));c.scores[0]=163201;c.config(0x73,full);
    assert(out.push(full,20,1) && out.count==1 && !memcmp(out.items[0].bytes,full,20));
    puts("PASS full signed32 BLE scores and telemetry replacement; old signed16 projection never wraps");
  }
  {
    Arena::LegacyGame530 old{};old.magic=Arena::LegacyMagic530;old.rev=7;old.stage=Arena::Board;old.teams=4;
    old.cat=old.cell=-1;old.scores[0]=5500;old.team[0].stake=5000;old.team[0].award=400;old.team[0].stakeSet=1;
    old.team[0].hand[Arena::Double]=1;old.played=12;old.used0=0xfff;
    ControllerCore c;old.roster=Arena::rosterId(c);
    Arena::Game defaults;Arena::defaults(defaults);old.rules=defaults.rules;memcpy(old.cats,defaults.cats,sizeof old.cats);
    uint8_t record[Arena::RecordSize];assert(Arena::migrateLegacy(reinterpret_cast<uint8_t*>(&old),record));
    Arena::Game migrated;assert(Arena::decode(migrated,record,c,100));
    assert(migrated.magic==Arena::Magic && migrated.rev==7 && migrated.stage==Arena::Board && c.scores[0]==5500);
    assert(migrated.team[0].stake==5000 && migrated.team[0].award==400 && migrated.team[0].hand[Arena::Double]==1);
    assert(migrated.used0==0xfff && migrated.played==12);
    old.magic^=1;assert(!Arena::migrateLegacy(reinterpret_cast<uint8_t*>(&old),record));
    puts("PASS immutable 530 Arena record migration preserves scores, stake, awards, cards and board");
  }
}
