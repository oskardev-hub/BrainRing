#include <cassert>
#include <iostream>
#include "../src/runtime/StripLayout.h"
static bool same(RGB a,RGB b){return a.r==b.r&&a.g==b.g&&a.b==b.b;}
int main(){
 MiniState s;s.pin=10;s.count=12;LampState lamp;uint32_t colors[4]={0xff0000,0x00ff00,0x0000ff,0xff00ff};int checks=0;assert(TEAM_LED_COUNT==5&&TEAM_LED_GAP==2);
 RGB physical[TEAM_LED_COUNT]={};for(uint8_t team=0;team<4;team++)physical[teamLedOffset(team)]=teamIndicatorPixel(colors[team],team,0,100,45,0);
 assert(same(physical[0],teamIndicatorPixel(colors[0],0,0,100,45,0)));
 assert(same(physical[1],teamIndicatorPixel(colors[1],1,0,100,45,0)));
 assert(same(physical[2],RGB{0,0,0}));
 assert(same(physical[3],teamIndicatorPixel(colors[2],2,0,100,45,0)));
 assert(same(physical[4],teamIndicatorPixel(colors[3],3,0,100,45,0)));
 for(int mode=0;mode<2;mode++)for(int scene=0;scene<10;scene++)for(int fx=0;fx<13;fx++)for(uint32_t age: {0u,100u,400u,850u,3000u})for(int i=0;i<12;i++){
  lamp.mode=mode;s.scene=scene;s.effect=fx;RGB expected=mode?lamp.pixel(i,12,age):effectPixel(s,i,age);
  assert(same(stripPixel(s,lamp,colors,i,age,age),expected));checks++;
 }
 for(int fx=0;fx<3;fx++)for(int speed: {1,45,100})for(uint32_t now=0;now<12000;now+=17)for(int t=0;t<4;t++){
  RGB c=teamIndicatorPixel(colors[t],t,fx,100,speed,now);
  // No marker turns off or swaps hue while identifying its physical socket.
  assert((c.r>0)==bool(colors[t]&0xff0000));assert((c.g>0)==bool(colors[t]&0x00ff00));assert((c.b>0)==bool(colors[t]&0xff));
  if(t==3)assert(c.r==c.b);if(fx==0)assert(same(c,teamIndicatorPixel(colors[t],t,fx,100,speed,0)));checks++;
 }
 assert(!same(teamIndicatorPixel(colors[0],0,1,100,45,0),teamIndicatorPixel(colors[0],0,1,100,45,1000)));
 std::cout<<"PASS "<<checks<<" full 12-pixel main strip and independent hue-preserving indicator checks\n";
}
