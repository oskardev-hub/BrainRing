#include "../src/arena/ScenarioProjection.h"
#include <cassert>
#include <cstdio>

using namespace Scenario;
namespace {
const char scenario[] = R"({
  "format":"brainring.arena", "version":1, "id":"auction", "title":"Auction",
  "abilities":[{"id":"guard","effect":"block","target":"chosen","questions":2,"grant":1}],
  "blocks":[{"id":"round","questions":[
    {"id":"single","type":"auction","auction":{"judge":"best","stake":"points"}},
    {"id":"multi","type":"auction","auction":{"judge":"each","stake":"points"}},
    {"id":"count","type":"auction","auction":{"judge":"each","stake":"count","lose":30}}
  ]}]
})";

struct Match {
  Package p;
  Game g;
  ControllerCore c;
  uint32_t now = 100;
  Match() {
    assert(p.load(scenario, sizeof(scenario)-1));
    assert(start(g,c,p,123,0,false,now)==Accepted);
    c.scores[0]=c.scores[1]=c.scores[2]=500;
  }
  void begin(int q, bool block = false) {
    assert(select(g,c,p,q,false,++now)==Accepted);
    if (block) assert(ability(g,c,p,AbilityUse,0,0,1,++now,1)==Accepted);
    assert(open(g,c,p,++now)==Accepted);
  }
  Result offer(int t, int32_t value) {return bid(g,c,p,g.q,t,false,value,++now);}
  Result close(int t = -1) {return bidsClose(g,c,p,g.q,t,++now);}
  Result commit() {return entriesCommit(g,c,p,g.q,++now);}
  Result cmd(const char *body) {
    StaticJsonDocument<512> d;
    assert(!deserializeJson(d,body));
    return command(g,c,p,d.as<JsonObjectConst>(),++now);
  }
  void recoverOldBid(int32_t value) {
    // Older builds allowed a bid from a team under the Block card.
    g.entries[1].hasBid=true;
    g.entries[1].bid=value;
    prepareCheckpoint(g,++now);
    assert(recover(g,c,p,++now));
    assert(cmd(R"({"op":"session.resume"})")==Accepted);
  }
};
void blockedTeamCannotWin() {
  Match m; m.begin(0,true);
  const auto rev=m.g.rev, seq=m.g.nextSeq;
  assert(m.cmd(R"({"op":"bid","q":0,"team":1,"value":500})")==Locked);
  assert(!m.g.entries[1].hasBid && m.g.rev==rev && m.g.nextSeq==seq);
  assert(m.offer(0,100)==Accepted);
  m.recoverOldBid(500);
  assert(m.close(1)==BadArg && !m.g.bidsClosed);
  assert(m.close()==Accepted && m.g.player==0);
  assert(judge(m.g,m.c,m.p,0,0,true,++m.now)==Accepted);
  assert(m.c.scores[0]==600 && m.c.scores[1]==500);
  m.begin(1);
  assert(m.offer(1,400)==Locked);
  assert(m.offer(2,100)==Accepted);
  m.recoverOldBid(400);
  const auto before=m.g.nextSeq;
  assert(m.close()==Accepted && m.g.phase==Entry && m.g.nextSeq==before+1);
  assert(m.cmd(R"({"op":"mark","q":1,"team":1,"mark":"correct"})")==Locked);
  assert(m.commit()==Waiting);
  assert(m.cmd(R"({"op":"mark","q":1,"team":2,"mark":"correct"})")==Accepted);
  assert(m.commit()==Accepted && m.c.scores[2]==600 && m.c.scores[1]==500);
  assert(m.commit()==BadPhase && m.c.scores[2]==600);
  m.begin(2);
  assert(m.offer(1,10)==Accepted); // exactly two questions of exclusion
}
void lockedRosterAndAtomicClose() {
  Match m; m.begin(1);
  assert(m.offer(0,100)==Accepted && m.offer(1,400)==Accepted);
  assert(m.cmd(R"({"op":"score.adjust","team":1,"delta":-200})")==Accepted);
  const auto rev=m.g.rev, seq=m.g.nextSeq;
  assert(m.close()==Funds && m.g.phase==Bidding && !m.g.bidsClosed);
  assert(m.g.rev==rev && m.g.nextSeq==seq && m.c.scores[0]==500 && m.c.scores[1]==300);
  assert(m.offer(1,300)==Accepted && m.close()==Accepted);
  assert(m.cmd(R"({"op":"team.active","team":1,"on":false})")==BadPhase);
  assert(m.cmd(R"({"op":"mark","q":1,"team":0,"mark":"wrong"})")==Accepted);
  assert(m.commit()==Waiting);
  assert(m.cmd(R"({"op":"mark","q":1,"team":1,"mark":"correct"})")==Accepted);
  assert(m.commit()==Accepted && m.c.scores[0]==400 && m.c.scores[1]==600);
  assert(m.cmd(R"({"op":"team.active","team":1,"on":false})")==Accepted);
  m.begin(2);
  assert(m.offer(3,10)==Accepted && m.close()==Accepted); // count bids do not spend points
}
void allPassedWithBlockedLegacyBid() {
  Match m; m.begin(1,true);
  m.recoverOldBid(500);
  assert(m.close()==Accepted && m.g.phase==Resolved);
  assert(m.c.scores[1]==500 && m.g.entriesCommitted);
  Document pub(64*1024);assert(publicState(pub,m.g,&m.p,m.c,1,m.now));
  assert(pub["bids"].size()==0);
  Match absent;absent.begin(1);
  assert(absent.offer(1,120)==Accepted);
  assert(absent.cmd(R"({"op":"team.active","team":1,"on":false})")==Accepted);
  assert(absent.close()==Accepted);
  assert(absent.cmd(R"({"op":"team.active","team":1,"on":true})")==Accepted);
  assert(publicState(pub,absent.g,&absent.p,absent.c,1,absent.now)&&pub["bids"].size()==0);
  assert(!pub["journal"].size());
  Document host(64*1024);assert(privateState(host,absent.g,&absent.p,absent.c,1,absent.now,true,10000));
  assert(host["arena"]["journal"].size()==1&&host["arena"]["journal"][0]["undoable"]==false);
}
}
int main() {
  blockedTeamCannotWin();
  lockedRosterAndAtomicClose();
  allPassedWithBlockedLegacyBid();
  puts("PASS scenario auction guards, recovered bids, stable verdicts, funds and count bids");
}
