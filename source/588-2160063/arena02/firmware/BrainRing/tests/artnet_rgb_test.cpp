#include "../src/runtime/ArtNetRgb.h"
#include <cassert>
#include <cstdio>

int main() {
  ArtNetConfig config;
  ArtNetRgb rgb;
  MiniState frame; frame.count=40;
  LampState lamp; lamp.mode=true; lamp.effect=2; lamp.brightness=100;
  uint32_t colors[4]={0xff0000,0x00ff00,0x0000ff,0xffff00};
  uint8_t dmx[512]; memset(dmx,73,sizeof(dmx));
  rgb.render(frame,lamp,colors,100,0,30);
  assert(rgb.write(dmx,config));
  for(unsigned i=0;i<16;++i) assert(dmx[i]==73);
  for(unsigned i=52;i<512;++i) assert(dmx[i]==73);
  MiniState logical=frame; logical.count=12;
  for(unsigned i=0;i<12;++i) {
    RGB expected=stripPixel(logical,lamp,colors,i,0,100);
    assert(dmx[16+3*i]==expected.r);
    assert(dmx[17+3*i]==expected.g);
    assert(dmx[18+3*i]==expected.b);
  }
  // Independent logical pixels: rainbow spans all twelve external fixtures.
  assert(memcmp(dmx+16,dmx+19,3)!=0);
  uint8_t before[36]; memcpy(before,rgb.data,36);
  rgb.render(frame,lamp,colors,2100,0,30);
  assert(memcmp(before,rgb.data,36)!=0);
  // Pulse timeout/queue clear applies to events, never to the live RGB overlay.
  ArtNetOutput events; events.push(0); events.tick(config,0);
  events.tick(config,300); assert(events.data[0]==0);
  uint8_t packet[530]; events.packet(packet,64); rgb.write(packet+18,config);
  assert(!memcmp(packet+34,rgb.data,36));
  assert(packet[14]==64 && packet[15]==0 && packet[16]==2 && packet[17]==0);
  for(unsigned event=0;event<16;++event) {
    events.clear();events.push(event);events.tick(config,0);
    events.packet(packet,64);rgb.write(packet+18,config);
    for(unsigned channel=0;channel<16;++channel)
      assert(packet[18+channel]==(channel==event?255:0));
    assert(!memcmp(packet+34,rgb.data,36));
  }
  // Lamp power and brightness remain governed by the original renderer.
  lamp.on=false; rgb.render(frame,lamp,colors,2200,0,30);
  for(auto value:rgb.data) assert(value==0);
  // All quiz effects, scene transitions and clock rollover use the strip renderer.
  lamp.mode=false;
  for(int scene=0;scene<10;++scene) for(int fx=0;fx<13;++fx) {
    frame.scene=scene; frame.effect=fx; frame.r=120;frame.g=80;frame.b=40;
    frame.animationKey++; rgb.render(frame,lamp,colors,0xfffffff0u,0xfffffff0u,30);
    rgb.render(frame,lamp,colors,1000,0xfffffff0u,30);
    logical=frame; logical.count=12;
    uint32_t age=scene==2?answerLiquidClock(1016,30000):1016;
    for(unsigned i=0;i<12;++i) {
      RGB expected=stripPixel(logical,lamp,colors,i,age,uint32_t(1000-lamp.changedAt));
      assert(rgb.data[3*i]==expected.r && rgb.data[3*i+1]==expected.g && rgb.data[3*i+2]==expected.b);
    }
  }
  // Old custom event mappings are never silently overwritten by the RGB block.
  for(unsigned channel=17;channel<=52;++channel) {
    config.channel[15]=channel; memset(dmx,73,sizeof(dmx));
    assert(!rgb.write(dmx,config));
    for(auto value:dmx) assert(value==73);
  }
  config.channel[15]=512; assert(rgb.write(dmx,config));
  puts("PASS RGB channels 17-52: RGB order, 12 logical fixtures, effect timing, pulse independence, lamp off, all quiz effects, clock wrap, event collision protection");
}
