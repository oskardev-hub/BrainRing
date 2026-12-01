#include "../src/runtime/ArtNetRgb.h"
#include <cassert>
#include <cstdio>
#include <initializer_list>
int main() {
 ArtNetConfig c,decoded; ArtNetRgb rgb; MiniState f; LampState lamp;
 uint32_t colors[4]={0xff0000,0x00ff00,0x0000ff,0xffff00};
 lamp.mode=true;lamp.on=true;lamp.effect=2;lamp.brightness=100;
 uint8_t b[ArtNetConfig::SIZE];
 for(unsigned count=1;count<=165;++count){
  c.fixtures=count;assert(c.valid());c.encode(b);
  assert(ArtNetConfig::decode(b,sizeof(b),decoded)&&decoded.fixtures==count);
  rgb.render(f,lamp,colors,1234,0,30,count);
  MiniState logical=f;logical.count=count;
  uint8_t guarded[514];memset(guarded,73,sizeof(guarded));uint8_t*dmx=guarded+1;
  assert(rgb.write(dmx,c));assert(guarded[0]==73&&guarded[513]==73);
  for(unsigned i=0;i<count;i++){
   RGB expected=stripPixel(logical,lamp,colors,i,0,1234);
   assert(dmx[16+3*i]==expected.r&&dmx[17+3*i]==expected.g&&dmx[18+3*i]==expected.b);
  }
  for(unsigned i=0;i<16;++i)assert(dmx[i]==73);
  for(unsigned i=16+count*3;i<512;++i)assert(dmx[i]==73);
  for(unsigned i=count*3;i<sizeof(rgb.data);i++)assert(!rgb.data[i]);
  c.channel[0]=16+count*3;assert(!ArtNetRgb::compatible(c));
  c.channel[0]=17+count*3;assert(ArtNetRgb::compatible(c));c.channel[0]=1;
 }
 for(unsigned count: {1u,6u,10u,20u,165u}) for(int scene=0;scene<10;scene++) for(int fx=0;fx<13;fx++) {
  f.scene=scene;f.effect=fx;f.animationKey++;lamp.mode=false;
  rgb.render(f,lamp,colors,0xfffffff0u,0xfffffff0u,30,count);
  rgb.render(f,lamp,colors,1234,0xfffffff0u,30,count);
  for(int lampFx=0;lampFx<=8;lampFx++) {lamp.mode=true;lamp.effect=lampFx;rgb.render(f,lamp,colors,1234,0,30,count);}
 }
 c.fixtures=0;assert(!c.valid());c.fixtures=166;assert(!c.valid());c.fixtures=12;
 c.pulseMs=49;assert(!c.valid());c.pulseMs=50;assert(c.valid());c.pulseMs=5000;assert(c.valid());c.pulseMs=5001;assert(!c.valid());
 // Original 84-byte NVS record: zeroed reserved bytes and old checksum.
 c.pulseMs=300;c.encode(b);b[13]=b[14]=b[15]=0;
 uint32_t hash=ArtNetConfig::hash(b,sizeof(b)-4);for(int i=0;i<4;++i)b[sizeof(b)-4+i]=hash>>(8*i);
 assert(ArtNetConfig::decode(b,sizeof(b),decoded)&&decoded.fixtures==12&&decoded.pulseMs==300);
 c.pulseMs=50;ArtNetOutput events;events.push(0);events.tick(c,0);assert(events.data[0]);
 events.tick(c,25);assert(events.data[0]);events.tick(c,50);assert(!events.data[0]);
 events.push(0);events.tick(c,75);assert(!events.data[0]);events.tick(c,99);assert(!events.data[0]);events.tick(c,100);assert(events.data[0]);
 puts("PASS RGB scaling: all counts 1..165, channel boundaries/canaries, endpoint renderer, retired pixels, legacy NVS, pulse 50ms/repeated edge");
}
