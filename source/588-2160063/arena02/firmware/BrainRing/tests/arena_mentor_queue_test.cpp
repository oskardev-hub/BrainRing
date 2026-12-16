#include "../src/runtime/OperatorApi.h"
#include <cassert>
#include <cstdio>
#include <cstring>

namespace {
uint32_t randomWord() { return 1; }
struct Tournament {
  ControllerCore core;
  OperatorApi::State state;
  uint32_t now=100, seq=0;

  void send(const char *op) {
    char body[192];
    int n=snprintf(body,sizeof(body),"cid=table&n=%u&g=%u&q=%u&ph=%u&tm=%u&tk=%u&ar=%u&op=%s",
                   ++seq,core.generation,core.question,core.live.phase,core.live.team,
                   core.live.roundToken,state.arena.rev,op);
    assert(n>0 && size_t(n)<sizeof(body));
    assert(OperatorApi::request(state,core,body,true,++now,randomWord).result==OperatorApi::Result::Accepted);
  }
  Tournament() { send("a_enter"); send("a_start"); }
  void pick() {
    send("a_pick&cat=1&cell=0");
    send("open");
    assert(core.press(0,++now)==1);
    send("a_pastor&team=1");
    assert(core.answerSeconds==30 && state.arena.pastorTeam==1);
  }
  void checkPastor(bool visible) {
    char json[16384];
    OperatorApi::Out out(json,sizeof(json));
    OperatorApi::publicState(out,state,core,now,OperatorApi::Flags());
    assert(!out.overflow && strstr(json,visible?"\"pastor\":{\"team\":1":"\"pastor\":null"));
  }
};
void directHandoff(bool expired) {
  Tournament t;
  if(expired)t.now=UINT32_MAX-1000u;
  t.pick();
  assert(t.core.press(1,++t.now)==0);
  const uint32_t start=t.core.wonAt;
  t.send("a_rules&answerSeconds=7");
  assert(t.core.answerSeconds==30 && t.core.wonAt==start);
  t.checkPastor(true);
  if(expired) {
    t.now=start+30000u;
    assert(t.core.tick(t.now)==5 && t.core.live.phase==6);
    OperatorApi::arenaSync(t.state,t.core,t.now);
  }
  t.send("wrong");
  assert(t.core.live.phase==3 && t.core.live.team==2 && t.core.wonAt==t.now);
  assert(t.core.answerSeconds==7 && t.state.arena.pastorTeam==0);
  assert(t.state.arena.team[0].pastorUsed && !t.state.arena.team[1].pastorUsed);
  t.checkPastor(false);
  uint32_t left,total;
  OperatorApi::timer(t.core,t.now,left,total);
  assert(total==7000 && left==7000);
  assert(!t.core.tick(t.now+6999u) && t.core.tick(t.now+7000u)==5);
  t.now+=7000u;
  t.send("correct");
  assert(t.core.scores[1]==100 && !t.core.scores[0] && t.state.arena.played==1);
}
}

int main() {
  directHandoff(false);
  directHandoff(true);
  Tournament empty;
  empty.pick();
  assert(empty.core.button(true,++empty.now)==7); // physical host, empty queue
  OperatorApi::arenaSync(empty.state,empty.core,empty.now);
  assert(empty.core.live.phase==2 && empty.core.answerSeconds==5);
  empty.checkPastor(false);
  Tournament written;
  written.send("a_pick&cat=3&cell=0");
  written.send("a_pastor&team=1");
  OperatorApi::arenaSync(written.state,written.core,++written.now);
  written.checkPastor(true);
  puts("PASS Arena mentor timer belongs to this answer only, including direct queued handoff and rollover");
}
