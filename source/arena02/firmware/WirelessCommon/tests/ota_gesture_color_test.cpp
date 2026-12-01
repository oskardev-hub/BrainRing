#include "OtaGesture.h"
#include "BatteryLevel.h"
#include <cassert>
#include <cstdio>
using namespace BrainRadio;
void tap(OtaGesture &g,uint32_t at){assert(!g.poll(at,true,false));assert(!g.poll(at+100,false,false));}
int main(){
 OtaGesture g;tap(g,10);assert(g.pending());assert(!g.poll(200,true,false));assert(!g.poll(5199,true,false));assert(g.poll(5200,true,false));assert(!g.poll(5300,true,false));
 g=OtaGesture();assert(!g.poll(10,true,false));assert(!g.poll(6010,true,false));assert(!g.poll(6020,false,false));assert(!g.pending());
 g=OtaGesture();tap(g,10);assert(!g.poll(2111,false,false));assert(!g.pending());assert(!g.poll(2200,true,false));assert(!g.poll(8000,true,false));
 g=OtaGesture();tap(g,10);g.poll(200,true,false);g.poll(300,false,false);assert(!g.poll(6000,false,false));assert(!g.pending());
 g=OtaGesture();tap(g,10);g.poll(200,true,false);g.poll(400,true,true);assert(!g.poll(6000,true,false));assert(!g.poll(6100,false,false));assert(!g.pending());
 g=OtaGesture();g.poll(0,true,true);g.poll(50,true,false);g.poll(100,false,false);assert(!g.pending());
 g=OtaGesture();tap(g,0xfffff000u);g.poll(0xfffff100u,true,false);assert(g.poll(0x488u,true,false));
 assert(batteryColor(0)==0x300000&&batteryColor(10)==0x300000&&batteryColor(50)==0x303000&&batteryColor(100)==0x003000);
 uint32_t last=batteryColor(0);for(int p=1;p<=100;p++){uint32_t color=batteryColor(p);assert((color&255)==0);assert(((color>>8)&255)>=((last>>8)&255));assert((color>>16)<=(last>>16));last=color;}
 BatteryIndicator b;b.start(100);uint32_t pixels[4];for(int mv=2500;mv<=4500;mv++){assert(b.render(100,mv,pixels));for(auto c:pixels)assert(c==batteryColor(batteryPercent(mv)));}
 assert(b.render(350,3500,pixels));for(auto c:pixels)assert(c==0x300000);
 assert(!b.render(2100,4200,pixels));b.start(0xffffff00u);assert(b.active(0x100u)&&!b.active(0x800u));
 assert(b.render(0xffffff00u,0,pixels));for(auto c:pixels)assert(c==0x201000);
 puts("PASS disconnected short+5s gesture, cancel/reconnect/deadline/wrap, color anchors/monotonic gradient/all four pixels, unknown voltage/expiry");
}
