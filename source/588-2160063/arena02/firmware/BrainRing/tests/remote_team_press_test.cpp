#include "../src/runtime/ControllerCore.h"
#include <cassert>

static void command(ControllerCore& core, uint8_t* packet, uint8_t team, uint8_t sequence) {
  packet[0]=0x55; packet[1]=4; packet[2]=2; packet[3]=team;
  packet[4]=core.live.roundToken; packet[5]=core.live.phase; packet[6]=core.live.team;
  packet[17]=sequence;
  ControllerCore::checksum(packet);
}

int main() {
  ControllerCore core;
  core.remoteEnabled=true;
  assert(core.resizeTeams(32));
  uint8_t packet[20]={};
  int accepted;
  command(core, packet, 31, 1);
  assert(core.accept(packet,20,100,&accepted) && accepted==0 && core.cueTeam==31);
  assert(core.accept(packet,20,101,&accepted) && accepted==-1);
  core.button(false,110);
  command(core, packet, 31, 2);
  assert(core.accept(packet,20,120,&accepted) && accepted==1 && core.live.team==32);
  command(core, packet, 31, 3);
  assert(!core.accept(packet,20,122,&accepted) && accepted==-1);
  command(core, packet, 32, 4);
  assert(!core.accept(packet,20,125,&accepted));
  core.live.pin=10;
  command(core, packet, 4, 5);
  assert(!core.accept(packet,20,126,&accepted));
}
