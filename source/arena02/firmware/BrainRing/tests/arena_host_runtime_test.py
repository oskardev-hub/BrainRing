"""Exercise actual RuntimeLoop physical host ingress at Arena boundaries."""
from pathlib import Path
import subprocess
import tempfile

runtime = Path(__file__).resolve().parents[1] / "src/runtime"
loop = (runtime / "RuntimeLoop.cpp").read_text()
host = loop[loop.index("  auto hostChange"):loop.index("  auto applyInput")]
held_start = loop.index("  if (!desktopActive() && !inputsBlocked && !lampMode && host.stable")
held = loop[held_start:loop.index("\n  }\n", held_start) + len("\n  }\n")]
fixture = r'''
#include "HostGesture.h"
#include "OperatorApi.h"
#include <cassert>

struct Input { bool raw=false, stable=false; uint32_t changed=0; } host;
ControllerCore core;
Arena::Game arena;
HostGesture hostGesture;
OperatorApi::ButtonCheck check;
bool inputsBlocked=false, lampMode=false, releasePending=false;
uint32_t now=0;
constexpr int lock=0, portMAX_DELAY=0;
struct Startup { void confirm(int,int) {} } startup;
void xSemaphoreTake(int,int) {}
void xSemaphoreGive(int) {}
bool desktopHost(bool,uint32_t) { return false; }
bool desktopActive() { return false; }
bool scenarioActiveLocked() { return false; }
int scenarioHostEdgeLocked(bool,uint32_t) { assert(false);return -1; }
int scenarioHostPollLocked(uint32_t) { assert(false);return -1; }
bool operatorCheckActive() { return check.active(core); }
void operatorCheckEnd() { check.end(); }
bool operatorArenaHostControlLocked() { return Arena::hostControlsGameplay(arena); }
bool operatorArenaActive() { return Arena::active(arena); }
bool operatorClassicActionAllowedLocked(uint8_t action) { return Arena::classicAllowed(arena,core,action); }
void operatorArenaSync(uint32_t at) { Arena::sync(arena,core,at); }
void event(uint8_t, bool, uint8_t, uint8_t) {}

int main() {
''' + host + r'''
  auto poll = [&](uint32_t t) {
    now=t;
''' + held + r'''
    Arena::sync(arena,core,now);
  };
  arena.stage=Arena::Final;
  arena.teams=core.teamCount;
  core.changeScore(1,250,ScoreJournal::Correct);
  core.finishGame(1000);
  hostChange(true,4000);
  hostChange(false,4050);
  poll(4050);
  assert(core.live.phase==7 && core.scores[1]==250 && core.scoreJournal.count==1);

  assert(check.begin(core,4100));
  hostChange(true,4200);
  hostChange(false,4250);
  assert(!check.on && core.live.phase==7 && core.scores[1]==250);

  arena.stage=Arena::Board;
  Arena::park(arena,core,5000);
  hostChange(true,5100);
  poll(8500);
  assert(!core.lamp.mode && core.scores[1]==250);
  arena.stage=Arena::Live;
  Arena::prepareBuzz(arena,core,9000);
  hostChange(false,9100);
  assert(core.live.phase==0 && core.scores[1]==250);
  hostChange(true,9300);
  hostChange(false,9350);
  assert(core.live.phase==2);

  core=ControllerCore();arena=Arena::Game();hostGesture=HostGesture();host=Input();
  Arena::defaults(arena);arena.teams=4;arena.stage=Arena::Live;arena.cat=arena.cell=0;
  Arena::prepareBuzz(arena,core,10000);
  core.changeScore(1,250,ScoreJournal::Correct);
  // Reading holds cannot restart the tournament, finish it or enter lamp mode.
  hostChange(true,11000);poll(14000);poll(18000);hostChange(false,18100);
  assert(core.live.phase==0 && !core.lamp.mode && core.scores[1]==250 && arena.played==0);
  hostChange(true,19000);hostChange(false,19100);assert(core.live.phase==2);
  assert(core.tick(49100)==4);operatorArenaSync(49100);
  assert(arena.result==4 && arena.stage==Arena::Live && core.live.phase==4);
  const auto waitingGeneration=core.generation;
  hostChange(true,51000);hostChange(false,51100);poll(51100);
  hostChange(true,52000);hostChange(false,52100);poll(52100);
  assert(arena.result==4 && core.live.phase==4 && core.generation==waitingGeneration);
  Arena::Args hint;
  assert(Arena::command(arena,core,Arena::Op::Hint,hint,53000,[]()->uint32_t{return 1;})==Arena::Res::Accepted);
  hostChange(true,54000);hostChange(false,54100);
  assert(core.press(0,54200)==1);
  hostChange(true,55000);hostChange(false,55100);
  // Award and Done are published inside the physical ingress lock. A second
  // queued tap cannot advance the classic core before Arena consumes a verdict.
  assert(arena.stage==Arena::Done && core.scores[0]==300 && core.question==2);
  const auto count=core.scoreJournal.count;
  hostChange(true,56000);hostChange(false,56100);
  assert(arena.stage==Arena::Done && core.scores[0]==300 && core.scoreJournal.count==count);

  arena.stage=Arena::Board;Arena::park(arena,core,57000);Arena::Args pick;pick.cat=1;pick.cell=0;
  assert(Arena::command(arena,core,Arena::Op::Pick,pick,58000,[]()->uint32_t{return 1;})==Arena::Res::Accepted);
  core.scores[0]=ControllerCore::ScoreMax;
  hostChange(true,59000);hostChange(false,59100);assert(core.press(0,59200)==1);
  hostChange(true,60000);hostChange(false,60100);
  assert(arena.stage==Arena::Live && core.live.phase==3 && core.scores[0]==ControllerCore::ScoreMax);
}
'''
with tempfile.TemporaryDirectory() as directory:
    source = Path(directory) / "arena_host.cpp"
    binary = Path(directory) / "arena_host"
    source.write_text(fixture)
    subprocess.run(["g++", "-std=c++11", "-I" + str(runtime), str(source),
                    "-o", str(binary)], check=True)
    subprocess.run([str(binary)], check=True)
print("PASS Arena physical ingress: final/parked holds, ladder hint gate, immediate award, double tap and checked score boundary")
