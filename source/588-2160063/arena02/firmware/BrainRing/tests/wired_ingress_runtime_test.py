"""A fresh GPIO sample, not elapsed CPU time, resolves an input candidate."""
from pathlib import Path
import subprocess
import tempfile

runtime = Path(__file__).resolve().parents[1] / "src/runtime"
loop = (runtime / "RuntimeLoop.cpp").read_text()
sample = loop[loop.index("  int pending[4];"):loop.index("  auto hostChange")]
deliver = loop[loop.index("  for(int i=0;i<count;i++)enqueue"):loop.index("  if(inputs.discardOverflow()")]
dispatch = loop[loop.index("  const bool race="):loop.index("  const bool releasePending")]
tick = loop[loop.index("  int timerAction;"):loop.index("  xSemaphoreTake(lock,portMAX_DELAY);", loop.index("  processCommands(now,!inputs."))]
fixture = r'''
#include "InputTimeline.h"
#include "ButtonBank.h"
#include "ControllerCore.h"
#include "../arena/ScenarioEngine.h"
#include <cassert>
#include <cstdio>
#include <initializer_list>
#include <vector>
constexpr int lock=0,portMAX_DELAY=0;
void xSemaphoreTake(int,int) {}
void xSemaphoreGive(int) {}
void operatorArenaSync(uint32_t) {}

void event(int,bool,int,int) {}
namespace BrDiag { enum { Input }; }
void quizDiag(int,int,int,int,int,int) {}
struct Input { bool raw=false,stable=false; uint32_t changed=0; } wiredHost;
bool edge(Input &,bool,uint32_t) { return false; }
struct Harness {
  InputTimeline inputs;
  ButtonBank buttonBank;
  ControllerCore core;
  Scenario::Game g;
  Scenario::Package package;
  bool scenarioActiveLocked() { return Scenario::active(g); }
  int scenarioTickLocked(uint32_t at) {return Scenario::tick(g,core,package,at)?3:0;}
  void startScenario(uint32_t at) {
    static const char text[]=R"({"format":"brainring.arena","version":1,"id":"wired","title":"Input","rules":{"captureSeconds":2,"answerSeconds":5},"blocks":[{"id":"round","questions":[{"id":"q","type":"buzzer","price":100}]}]})";
    assert(package.load(text,sizeof(text)-1));
    assert(Scenario::start(g,core,package,1234,100000,false,at-10)==Scenario::Accepted);
    assert(Scenario::select(g,core,package,0,false,at-5)==Scenario::Accepted);
    assert(Scenario::open(g,core,package,at)==Scenario::Accepted);
    assert(core.waitSeconds==0 && g.timer.remaining==2000);
  }
  uint32_t clock=0;
  std::vector<BrainRadio::InputEvent> radio;
  uint8_t packet[20]={0x55,4,2,1};
  bool queued=false,accepted=false;
  uint32_t millis() {return clock;}
  void processCommands(uint32_t now,bool settingsOnly) {
    if (!queued || settingsOnly) return;
    accepted=core.accept(packet,sizeof(packet),now);queued=false;
  }
  bool wiredHostDown=false,radioHost=false;unsigned cancelled=0;
  void cancelHost(){++cancelled;}
  void queueRemote() {
    packet[4]=core.live.roundToken;
    packet[5]=core.live.phase;
    packet[6]=core.live.team;
    ScoreJournal::put(packet+7,core.generation,4);
    ScoreJournal::put(packet+11,core.question,2);
    packet[13]=1;packet[17]=1;ControllerCore::checksum(packet);
    queued=true;
  }
  void step(uint8_t rawMask,uint32_t now,uint32_t finish) {
    clock=finish;
    for(const auto &e:radio)assert(inputs.push(e));radio.clear();
    const bool useWired=true,inputsBlocked=false,lampMode=false,rawHost=false,connected=true;
    auto state=core.live;auto question=core.question;
    auto enqueue=[&](BrainRadio::InputEvent e){assert(inputs.push(e));};
    auto applyInput=[&](BrainRadio::InputEvent e){
      unsigned team=e.id>=InputTimeline::WiredTeamBase?e.id-InputTimeline::WiredTeamBase:e.id;
      if(scenarioActiveLocked())Scenario::press(g,core,package,team,e.at);
      else core.press(team,e.at);
    };
''' + sample + deliver + dispatch + tick + r'''
  }
};

int main() {
  // Radio contact 1 ms before the answer deadline of another team, with the
  // answer queue on: the timer must not swallow a press its button has an ACK for.
  for(uint32_t end: {20000u,0xfffffffbu}) {
    Harness h;h.core.useQueue=true;h.core.answerSeconds=5;h.core.wrongMode=1;h.core.waitSeconds=30;
    h.core.button(false,end-6000);assert(h.core.press(0,end-5000)==1&&h.core.live.phase==3);
    h.radio.push_back({1,true,end-1});h.step(0,end-1,end-1);
    for(uint32_t t=end;t!=end+40;++t)h.step(0,t,t);
    assert(h.core.live.team==2||h.core.queueCount||h.core.live.phase==6);
    bool waiting=h.core.live.team==2;for(unsigned i=0;i<h.core.queueCount;++i)waiting|=h.core.queue[i]==1;
    assert(waiting);
  }
  // A contact made before the capture deadline arrives a few ms after it.
  for(uint32_t end: {20000u,3u}) {
    Harness h;h.core.waitSeconds=5;h.core.button(false,end-5000);
    for(uint32_t t=end-5;t!=end+40;++t){if(t==end+7)h.radio.push_back({2,true,end-2});h.step(0,t,t);}
    assert(h.core.live.phase==3&&h.core.live.team==3);
    Harness none;none.core.waitSeconds=5;none.core.button(false,end-5000);
    for(uint32_t t=end-5;t!=end+40;++t){if(t==end+7)none.radio.push_back({2,true,end+1});none.step(0,t,t);}
    assert(none.core.question==2&&!none.core.live.team);
  }
  unsigned remoteFailures=0,timerFailures=0,scenarioFailures=0,cases=0;
  for(uint32_t press: {10000u,0xfffffff0u}) for(uint32_t elapsed: {30u,31u,75u}) {
    Harness remote;
    remote.core.live.pin=48;
    remote.core.button(false,press-500);
    remote.step(1,press,press);
    remote.queueRemote();
    // The lock is acquired late, after the debounce window but before a new scan.
    remote.step(1,press+29,press+elapsed);
    remote.step(1,press+elapsed+1,press+elapsed+1);
    if(remote.accepted || remote.core.live.team!=1 || remote.queued) ++remoteFailures;

    for(uint32_t early: {1u,5u,29u}) {
      Harness timer;
      timer.core.waitSeconds=5;
      timer.core.button(false,press+early-5000);
      timer.step(1,press,press);
      timer.step(1,press+29,press+early+elapsed);
      timer.step(1,press+early+elapsed+1,press+early+elapsed+1);
      if(timer.core.live.team!=1 || timer.core.live.phase!=3 || timer.core.question!=1) ++timerFailures;
      Harness show;
      show.startScenario(press+early-2000);
      show.step(1,press,press);
      show.step(1,press+29,press+early+elapsed);
      show.step(1,press+early+elapsed+1,press+early+elapsed+1);
      if(show.g.phase!=Scenario::Answer || show.g.player!=0 || show.g.captureRemaining!=early) ++scenarioFailures;
      ++cases;
    }
    // A normal one-millisecond loop: the Scenario timer used to close at
    // 2,000 while the 1,999 ms physical edge was still in debounce.
    Harness normal;
    normal.startScenario(press+1-2000);
    for (unsigned i=0;i<=30;++i) normal.step(1,press+i,press+i);
    assert(normal.g.phase==Scenario::Answer && normal.g.captureRemaining==1);
    Harness bounce;
    bounce.core.waitSeconds=5;
    bounce.core.button(false,press+1-5000);
    bounce.step(1,press,press);
    bounce.step(0,press+2,press+2);
    bounce.step(0,press+30,press+30); // the clock waits one radio window
    assert(bounce.core.question==2 && !bounce.core.live.team);

    Harness lateShow;
    lateShow.startScenario(press-2000);
    lateShow.step(1,press,press+elapsed);
    lateShow.step(1,press+elapsed+1,press+elapsed+1);
    assert(lateShow.g.phase!=Scenario::Answer && lateShow.g.player==-1);
    Harness late;
    late.core.waitSeconds=5;
    late.core.button(false,press-5000);
    late.step(1,press,press+elapsed);
    late.step(1,press+elapsed+1,press+elapsed+1);
    assert(late.core.question==2 && !late.core.live.team);
  }
  printf("wired contact vs scoped BLE: %u reversed / 6; before deadline: Classic %u and Scenario %u lost / %u each; bounce, late and wrap tested\n",
         remoteFailures,timerFailures,scenarioFailures,cases);
  return (remoteFailures||timerFailures||scenarioFailures)?1:0;
}
'''
with tempfile.TemporaryDirectory() as tmp:
    source=Path(tmp)/"wired.cpp"
    output=Path(tmp)/"wired"
    source.write_text(fixture)
    subprocess.run(["g++", "-std=c++17", "-I"+str(runtime), str(source), "-o",str(output)],check=True)
    subprocess.run([str(output)],check=True)
