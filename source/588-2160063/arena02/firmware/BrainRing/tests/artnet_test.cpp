#include "../src/runtime/ArtNetModel.h"
#include "../src/runtime/ControllerCore.h"
#include <cassert>
#include <cstdio>
int main() {
 ArtNetConfig c, d; c.pulseMs=300; uint8_t b[ArtNetConfig::SIZE]; c.enabled=true; c.channel[15]=512; c.value[15]=73; c.encode(b);
 assert(ArtNetConfig::decode(b,sizeof(b),d) && d.enabled && d.channel[15]==512 && d.value[15]==73);
 for(unsigned i=0;i<sizeof(b);i++) { b[i]^=1; ArtNetConfig out; assert(!ArtNetConfig::decode(b,sizeof(b),out)); b[i]^=1; }
 assert(!ArtNetConfig::decode(b,sizeof(b)-1,d)); c.universe=32768; assert(!c.valid()); c.universe=32767;
 ArtNetOutput out; out.push(15); out.tick(c,0); assert(out.data[511]==73);
 uint8_t packet[530]; out.packet(packet,c.universe); assert(!memcmp(packet,"Art-Net\0",8)); assert(packet[8]==0 && packet[9]==0x50 && packet[10]==0 && packet[11]==14); assert(packet[12]==1 && packet[14]==255 && packet[15]==127 && packet[16]==2 && packet[17]==0 && packet[529]==73);
 out.tick(c,299); assert(out.data[511]==73); out.tick(c,300); assert(!out.data[511]);
 out.push(15); out.tick(c,349); assert(!out.data[511]); out.tick(c,350); assert(out.data[511]==73);
 out.clear(); c.hold[0]=1; out.push(0); out.tick(c,0xfffffff0u); out.tick(c,900); assert(out.data[0]==255);
 out.push(0); out.tick(c,901); assert(!out.data[0]); out.tick(c,950); assert(!out.data[0]); out.tick(c,951); assert(out.data[0]==255);
 out.clear(); c.hold[0]=0; out.push(0); out.tick(c,0xfffffff0u); out.tick(c,283); assert(out.data[0]==255); out.tick(c,284); assert(!out.data[0]);
 out.clear(); out.push(0); out.tick(c,0); out.push(1); out.tick(c,49); assert(out.data[0]==255); out.tick(c,50); assert(out.data[0]==0 && out.data[1]==255);
 out.clear(); for(int i=0;i<32;i++) assert(out.push(i%16)); assert(!out.push(0) && out.dropped==1); out.clear();
 for(int i=0;i<1024;i++){out.packet(packet,64); assert(packet[12]!=0); assert(packet[14]==64 && packet[15]==0);}
 ControllerCore core; ArtNetObserver obs; core.lamp.mode=false; core.reading(false); assert(obs.observe(core.frame(0),false)==-1);
 core.button(false,10); assert(obs.observe(core.frame(10),false)==1);
 core.press(2,20); assert(obs.observe(core.frame(20),false)==4); assert(obs.observe(core.frame(21),false)==-1);
 core.press(1,22); assert(obs.observe(core.frame(22),false)==-1); // queued team is NOT the answering team
 core.button(true,30); assert(obs.observe(core.frame(30),false)==7); assert(obs.observe(core.frame(931),false)==3); // next queued team
 core.button(false,940); assert(obs.observe(core.frame(940),false)==6); assert(obs.observe(core.frame(1841),false)==0);
 core.press(0,1850); assert(obs.observe(core.frame(1850),false)==9);
 core.finishGame(4000); assert(obs.observe(core.frame(4000),false)==11);
 assert(obs.observe(core.frame(4001),true)==13); assert(obs.observe(core.frame(4002),false)==12);
 puts("PASS Art-Net: wire header, universe/sequence bounds, CRC, queue, repeat/gap/hold/clock wrap, real game events, queue suppression, verdicts and results");
}
