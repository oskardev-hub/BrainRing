#include "../src/runtime/ControllerCore.h"
#include <cassert>
#include <cstdio>
#include <initializer_list>
static void command(ControllerCore &c, int kind, int team, uint32_t now) {
 uint8_t p[20]={0x55,4};p[2]=kind;p[3]=team;p[4]=c.live.roundToken;p[5]=c.live.phase;p[6]=c.live.team;p[17]=1;
 ControllerCore::checksum(p);assert(c.accept(p,20,now));
}
int main(){
 ControllerCore late;
 late.answerSeconds=5;
 late.remoteEnabled=true;
 late.button(false,100);
 late.press(0,150);
 uint8_t verdict[20]={0x55,4,0,255,1,3,1};
 verdict[17]=1;
 ControllerCore::checksum(verdict);
 assert(late.tick(5150)==5);
 assert(late.accept(verdict,20,5200)&&late.scores[0]==1&&late.question==2);
 assert(late.accept(verdict,20,5250)&&late.scores[0]==1);
 for(uint32_t start: {1000u,0xfffffff0u}) {
  for(uint32_t age: {4999u,5000u,5001u}) {
   ControllerCore c;c.waitSeconds=5;c.button(false,start);
   int result=c.press(0,start+age);
   if(age<5000)assert(result==1&&c.live.phase==3);
   else {assert(result==-1&&c.live.phase==2&&c.live.team==0);assert(c.tick(start+age)==4&&c.question==2);assert(c.scores[0]==0);}
  }
  ControllerCore c;c.waitSeconds=5;c.maxQuestions=1;c.button(false,start);
  assert(c.press(0,start+5000)==-1&&c.tick(start+5000)==4&&c.live.phase==7&&c.scores[0]==0);
  c=ControllerCore();c.waitSeconds=5;c.remoteEnabled=true;command(c,0,255,start);
  assert(c.tick(start-1)==0&&c.live.phase==2&&c.frame(start-1).urgency==0);
  uint8_t p[20];c.snapshot(p,start-1);assert((p[7]|p[8]<<8)==50);
  assert(c.tick(start+4999)==0&&c.tick(start+5000)==4);
  c=ControllerCore();c.remoteEnabled=true;c.live.pin=48;c.button(false,start-100);command(c,2,0,start);
  assert(c.tick(start-1)==0&&c.live.phase==3&&c.frame(start-1).urgency==0);
  c.snapshot(p,start-1);assert((p[7]|p[8]<<8)==300);
  assert(c.tick(start+29999)==0&&c.tick(start+30000)==5&&c.live.phase==6);
 }
 ControllerCore unlimited;unlimited.button(false,0);assert(unlimited.press(0,100000)==1);
 puts("PASS timing order: exact/late press rejected, no phantom false start or score, final-question timeout, stale BLE timer time, snapshot/urgency, unlimited wait and real millis rollover");
}
