#include "../src/runtime/HostGesture.h"
#include "../src/runtime/MiniEffects.h"
#include <cassert>
#include <cstdio>
static uint32_t color(const MiniState &s) { return (uint32_t(s.r)<<16)|(uint32_t(s.g)<<8)|s.b; }
int main() {
  ControllerCore c; c.colors[0]=0xff0000;c.colors[1]=0x0000ff;c.colors[2]=0x00ff00;c.colors[3]=0xffff00;
  c.scores[0]=10;c.scores[1]=1;c.scores[2]=4;c.scores[3]=3;
  c.finishGame(100);assert(c.leadingTeams()==1&&c.live.team==1);
  for (int effect=0;effect<=12;effect++) {
    c.effects[7]=effect;
    for (unsigned t=0;t<20000;t+=37) {
      MiniState s=c.frame(100+t);assert(s.scene==7&&color(s)==0xff0000);
      RGB p=effectPixel(s,t%12,t);assert(p.r==255&&p.g==0&&p.b==0);
    }
  }
  c.scores[1]=10;c.activeMask=3;c.scores[2]=9999;c.scores[3]=9999;c.finishGame(500);
  assert(c.leadingTeams()==3&&c.live.team==0);
  assert(c.resultColor(500)==0xff0000&&c.resultColor(500+1199)==0xff0000);
  assert(c.resultColor(500+2800)==0x0000ff);
  uint32_t middle=c.resultColor(500+2000);assert((middle&0x00ff00)==0&&(middle>>16)>0&&(middle&255)>0);
  assert(c.resultColor(500+5600)==0xff0000);
  for (int count=3;count<=4;count++) {
    c.activeMask=(1<<count)-1;for(int i=0;i<count;i++)c.scores[i]=2;c.finishGame(1000);
    assert(c.leadingTeams()==c.activeMask);
    for(int i=0;i<count;i++) assert(c.resultColor(1000+i*2800)==(c.colors[i]&0xffffff));
    assert(c.resultColor(1000+count*2800)==0xff0000);
  }
  c.scores[0]=-5;c.scores[1]=-2;c.scores[2]=-2;c.scores[3]=-9;c.finishGame(0xfffffff0u);
  assert(c.leadingTeams()==6&&c.resultColor(uint32_t(0xfffffff0u+2800u))==0x00ff00);
  HostGesture host;host.down(c,1000);assert(host.release(c,1100)==-1&&c.live.phase==7);host.down(c,3000);assert(host.release(c,3100)==8);
  assert(c.live.phase==0&&c.question==1);for(int i=0;i<4;i++)assert(c.scores[i]==0);
  assert(host.release(c,3200)==-1);
  ControllerCore automatic;automatic.maxQuestions=1;automatic.scores[0]=10;automatic.colors[0]=0x123456;
  automatic.button(false,0);automatic.press(1,10);assert(automatic.button(false,20)==6);
  assert(automatic.live.phase==7&&automatic.live.team==1&&automatic.scores[1]==1);
  assert(color(automatic.frame(1000))==0x123456); // winner is not the last respondent
  assert(automatic.button(false,1010)==8&&automatic.live.phase==0);
  puts("PASS results: highest active score, exact unique winner across all effects, smooth 2/3/4-way ties, inactive/negative scores, clock wrap, automatic final and one-tap restart without repeated release");
}
