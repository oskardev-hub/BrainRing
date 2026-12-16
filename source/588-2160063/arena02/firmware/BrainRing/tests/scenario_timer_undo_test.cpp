#include "../src/arena/ScenarioEngine.h"
#include <cassert>
#include <cstdio>

using namespace Scenario;
namespace {
const char source[] = R"({
  "format":"brainring.arena","version":1,"id":"time","title":"Timer cards",
  "rules":{"captureSeconds":20,"answerSeconds":15,"queue":true,"attempts":2},
  "abilities":[
    {"id":"extra","effect":"extraTime","value":5,"grant":3},
    {"id":"help","effect":"consult","value":10,"grant":3}
  ],
  "blocks":[{"id":"round","questions":[
    {"id":"buzz","type":"buzzer","price":100},
    {"id":"cascade","type":"cascade","price":200,"rules":{"cascadeRestartTimer":false},
      "clues":[{"text":"A","price":200},{"text":"B","price":100}]}
  ]}]
})";

struct Round {
  Package p;
  Game g;
  ControllerCore c;
  uint32_t now=100;
  Round(int q=0) {
    assert(p.load(source,sizeof(source)-1));
    assert(start(g,c,p,123,0,false,now)==Accepted);
    assert(select(g,c,p,q,false,now)==Accepted && open(g,c,p,now)==Accepted);
  }
  uint32_t play(int card) {
    assert(ability(g,c,p,AbilityUse,0,card,1,now)==Accepted);
    return g.nextSeq-1;
  }
  void oldUndo(uint32_t seq) {
    const uint32_t rev=g.rev,n=g.nextSeq;
    const auto extra=g.cards[0][0].have,help=g.cards[0][1].have;
    const auto left=timerLeft(g.timer,now),consult=timerLeft(g.consult,now);
    assert(undo(g,c,p,seq,now)==Locked);
    assert(g.rev==rev && g.nextSeq==n && g.cards[0][0].have==extra && g.cards[0][1].have==help);
    assert(timerLeft(g.timer,now)==left && timerLeft(g.consult,now)==consult);
  }
};

void queuedAnswer() {
  Round r;
  assert(press(r.g,r.c,r.p,0,r.now)==1);
  const auto extra=r.play(0);
  assert(press(r.g,r.c,r.p,1,r.now)==0);
  assert(timerLeft(r.g.timer,r.now)==20000);
  assert(judge(r.g,r.c,r.p,0,0,false,++r.now)==Accepted && r.g.player==1);
  assert(timerLeft(r.g.timer,r.now)==15000);
  r.oldUndo(extra);
}
void captureAndReplay() {
  Round r;
  const auto capture=r.play(0);
  assert(press(r.g,r.c,r.p,0,++r.now)==1);
  r.oldUndo(capture);
  const auto answerTime=r.play(0);
  assert(judge(r.g,r.c,r.p,0,0,false,++r.now)==Accepted && r.g.phase==Open);
  r.oldUndo(answerTime);
  assert(press(r.g,r.c,r.p,0,++r.now)==1);
  const auto repeat=r.play(0);
  assert(judge(r.g,r.c,r.p,0,0,true,++r.now)==Accepted);
  assert(select(r.g,r.c,r.p,0,true,++r.now)==Accepted && open(r.g,r.c,r.p,r.now)==Accepted);
  r.oldUndo(repeat);
}
void consultation() {
  Round r;
  assert(press(r.g,r.c,r.p,0,r.now)==1);
  const auto answerTime=r.play(0),mentor=r.play(1),consultTime=r.play(0);
  r.now+=15000;
  assert(tick(r.g,r.c,r.p,r.now) && r.g.timer.running);
  const auto next=r.play(1);
  r.oldUndo(mentor);
  r.oldUndo(consultTime);
  assert(undo(r.g,r.c,r.p,next,r.now)==Accepted && r.g.timer.running);
  assert(undo(r.g,r.c,r.p,answerTime,r.now)==Accepted);
  assert(timerLeft(r.g.timer,r.now)==15000);
}
void continuingCountdown() {
  Round r(1);
  const auto extra=r.play(0);
  assert(clueNext(r.g,r.c,r.p,r.now+500)==Accepted);
  assert(undo(r.g,r.c,r.p,extra,r.now+700)==Accepted);
  assert(timerLeft(r.g.timer,r.now+700)==19300);
}
}
int main() {
  queuedAnswer(); captureAndReplay(); consultation(); continuingCountdown();
  puts("PASS time cards belong to one countdown across queued answers, repeats, consultations and clues");
}
