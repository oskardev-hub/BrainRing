"""Exercise the lamp's production wireless input dispatch and host deadlines."""
from pathlib import Path
import subprocess
import tempfile

root = Path(__file__).resolve().parents[2]
runtime = root / 'BrainRing/src/runtime'
production = (runtime / 'RuntimeLoop.cpp').read_text()
dispatch = production[production.index('  auto hostChange='):production.index('  auto enqueue=')]
held_start = production.index('  if (!desktopActive() && !inputsBlocked && !lampMode && host.stable')
held = production[held_start:production.index('\n  }\n', held_start) + len('\n  }\n')]

fixture=r'''
#define BRAINRING_WIRELESS 1
#define BRAINRING_FIXED_PIN 13
#define BRAINRING_FIXED_COUNT 56
#include "ControllerCore.h"
#include "HostGesture.h"
#include "InputTimeline.h"
#include "DiagnosticEvent.h"
#include <cassert>
#include <cstdio>
using namespace BrainRadio;
struct Input{bool raw=false,stable=false;uint32_t changed=0,downAt=0;}host;
ControllerCore core;HostGesture hostGesture;
bool wiredHostDown=false, radioHost=false;
struct Startup {void confirm(int,int){}}startup;
int lock,events=0,lastAction=-1;const int portMAX_DELAY=0;
uint32_t tick=0;uint32_t millis(){return tick;}
void xSemaphoreTake(int,int){}void xSemaphoreGive(int){}
bool desktopHost(bool,uint32_t){return false;}
bool desktopActive(){return false;}
bool operatorCheckActive(){return false;}
bool operatorArenaHostControlLocked(){return true;}
void operatorCheckEnd(){}
bool operatorCheckPress(uint8_t,uint32_t){return false;}
void recordIndicatorPress(uint8_t,bool,uint16_t,uint32_t){}
void quizDiag(uint8_t,uint32_t,uint32_t,int32_t,int32_t,int32_t){}
void quizLog(const char*,...){}
void event(int,bool,int,int action){++events;lastAction=action;}
void reset(){core=ControllerCore();hostGesture=HostGesture();host=Input();wiredHostDown=radioHost=false;events=0;lastAction=-1;}
'''
main=r'''
int main(){
 // A whole 8ms HOST tap has arrived before one loop: process down and up,
 // with their reception times; do not add a second 30ms debounce.
 InputEvent tap[]={{HOST_ROLE,true,100},{HOST_ROLE,false,108}};
 reset();step(tap,2,200);assert(core.live.phase==2&&events==1&&lastAction==3&&!host.stable);
 // Radio arrival order is also command order. HOST starts, TEAM answers,
 // HOST confirms: no false start and no replay.
 reset();InputEvent ordered[]={{HOST_ROLE,true,100},{HOST_ROLE,false,108},{1,true,110},{HOST_ROLE,true,400},{HOST_ROLE,false,408}};
 step(ordered,5,420);assert(core.scores[1]==1&&!host.stable);
 // In one receive batch the timestamp decides which team pressed first.
 reset();core.button(false,0);
 InputEvent reversed[]={{2,true,110},{1,true,100}};
 step(reversed,2,200);assert(core.live.team==2);
 // A team answer followed by short HOST confirmation belongs to that team.
 reset();core.button(false,0);InputEvent verdict[]={{2,true,100},{HOST_ROLE,true,101},{HOST_ROLE,false,109}};
 step(verdict,3,120);assert(core.scores[2]==1&&lastAction==6);
 // Hold deadline runs without requiring key-up and fires once.
 reset();core.button(false,0);core.press(0,1);InputEvent down[]={{HOST_ROLE,true,100}};
 step(down,1,100);step(nullptr,0,1099);assert(events==0);
 step(nullptr,0,1100);assert(events==1&&lastAction==7&&core.scores[0]==0);
 step(nullptr,0,5000);assert(events==1);
 // Receiver session expiry cancels the gesture: no verdict on reconnect.
 reset();core.button(false,0);core.press(0,1);step(down,1,100);
 host=Input();hostGesture=HostGesture();InputEvent up[]={{HOST_ROLE,false,500}};
 step(up,1,500);assert(events==0&&core.scores[0]==0);
 puts("PASS actual wireless input loop: 8ms HOST tap, no second debounce, ordered HOST/TEAM commands, short verdict, hold deadline, disconnect cancellation");
}
'''
with tempfile.TemporaryDirectory() as directory:
    stub = Path(directory) / 'input.cpp'
    binary = Path(directory) / 'input'
    stub.write_text(fixture + """
void step(const InputEvent *pending, int count, uint32_t now) {
  tick = now;
  MiniState state = core.live;
  bool inputsBlocked = false, lampMode = false, releasePending = false;
""" + dispatch + """
  InputTimeline timeline;
  for (int index = 0; index < count; ++index) assert(timeline.push(pending[index]));
  while (timeline.count) applyInput(timeline.take());
""" + held + '}\n' + main)
    subprocess.run(['g++', '-std=c++11', '-I' + str(runtime), '-I' + str(root / 'WirelessCommon'),
                    str(stub), '-o', str(binary)], check=True)
    subprocess.run([str(binary)], check=True)
