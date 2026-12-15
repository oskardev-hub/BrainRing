#include "../src/runtime/WebPublic.h"
#include <cassert>
#include <cstdio>
int main() {
  ControllerCore core;
  assert(core.resizeTeams(32));
  core.lamp.mode = false;
  core.scores[0] = 123;
  core.scores[31] = -37;
  uint8_t frames[WebPublic::FrameSize];
  char out[WebPublic::TextSize];
  WebPublic::capture(frames,core,0,42,false);
  assert(frames[11]==1 && frames[75]==1);
  for(unsigned page=0;page<2;page++)
    for(unsigned i=31;i<63;i++) assert(frames[page*64+i]==0);
  WebPublic::hex(frames,out); puts(out);
  core.finishGame(1);
  WebPublic::capture(frames,core,1,42,false);
  assert(frames[11]==3 && frames[75]==3);
  WebPublic::hex(frames,out); puts(out);
  WebPublic::capture(frames,core,2,42,true);
  assert(frames[11]==0 && frames[75]==0);
  WebPublic::hex(frames,out); puts(out);
}
