from pathlib import Path
import tempfile,subprocess
root=Path(__file__).resolve().parents[2]
u=root/'BrainRing/src/runtime'
production=(u/'RuntimeLoop.cpp').read_text()
loop=production[production.index('  for (int n = 0; n < count; n++) {'):production.index('  if (!inputsBlocked && !lampMode && edge(host,')]
hold=production[production.index('  if (!inputsBlocked && !lampMode && host.stable && host.raw) {'):production.index('#ifndef BRAINRING_WIRELESS\n  static int simulatedTeam')]
fixture=r'''
#define BRAINRING_WIRELESS 1
#define BRAINRING_FIXED_PIN 13
#define BRAINRING_FIXED_COUNT 56
#include "ControllerCore.h"
#include "HostGesture.h"
#include "RadioProtocol.h"
#include <cassert>
#include <cstdio>
using namespace BrainRadio;
struct Input{bool raw=false,stable=false;uint32_t changed=0,downAt=0;}host;
ControllerCore core;HostGesture hostGesture;
struct Startup {void confirm(int,int){}}startup;
int lock,events=0,lastAction=-1;const int portMAX_DELAY=0;
uint32_t tick=0;uint32_t millis(){return tick;}
void xSemaphoreTake(int,int){}void xSemaphoreGive(int){}
void event(int,bool,int,int action){++events;lastAction=action;}
void reset(){core=ControllerCore();hostGesture=HostGesture();host=Input();events=0;lastAction=-1;}
'''
main=r'''
int main(){
 // A whole 8ms HOST tap has arrived before one loop: process down and up,
 // with their reception times; do not add a second 30ms debounce.
 InputEvent tap[]={{4,true,100},{4,false,108}};
 reset();step(tap,2,200);assert(core.live.phase==2&&events==1&&lastAction==3&&!host.stable);
 // Radio arrival order is also command order. HOST starts, TEAM answers,
 // HOST confirms: no false start and no replay.
 reset();InputEvent ordered[]={{4,true,100},{4,false,108},{1,true,110},{4,true,400},{4,false,408}};
 step(ordered,5,420);assert(core.scores[1]==1&&!host.stable);
 // A team answer followed by short HOST confirmation belongs to that team.
 reset();core.button(false,0);InputEvent verdict[]={{2,true,100},{4,true,101},{4,false,109}};
 step(verdict,3,120);assert(core.scores[2]==1&&lastAction==6);
 // Hold deadline runs without requiring key-up and fires once.
 reset();core.button(false,0);core.press(0,1);InputEvent down[]={{4,true,100}};
 step(down,1,100);step(nullptr,0,1099);assert(events==0);
 step(nullptr,0,1100);assert(events==1&&lastAction==7&&core.scores[0]==0);
 step(nullptr,0,5000);assert(events==1);
 // Receiver session expiry cancels the gesture: no verdict on reconnect.
 reset();core.button(false,0);core.press(0,1);step(down,1,100);
 host=Input();hostGesture=HostGesture();InputEvent up[]={{4,false,500}};
 step(up,1,500);assert(events==0&&core.scores[0]==0);
 puts("PASS actual wireless input loop: 8ms HOST tap, no second debounce, ordered HOST/TEAM commands, short verdict, hold deadline, disconnect cancellation");
}
'''
with tempfile.TemporaryDirectory() as d:
 p=Path(d)/'input.cpp';p.write_text(fixture+'void step(InputEvent *pending,int count,uint32_t now){tick=now;MiniState state=core.live;bool inputsBlocked=false,lampMode=false;\n'+loop+hold+'}\n'+main)
 b=Path(d)/'input';subprocess.run(['g++','-std=c++11','-I'+str(u),'-I'+str(root/'WirelessCommon'),str(p),'-o',str(b)],check=True);subprocess.run([str(b)],check=True)
