#include <cassert>
#include <initializer_list>
#include "../src/runtime/MiniEffects.h"
int main() {
  for (uint32_t duration : {1000U, 5000U, 30000U, 0U}) {
    uint32_t previous = 0;
    for (uint32_t t=0;t<40000;t++) {
      uint32_t clock=answerLiquidClock(t,duration);
      assert(clock>=previous && clock-previous<=5);
      previous=clock;
    }
    if(duration) {
      assert(answerLiquidClock(duration,duration)==duration+(duration<5000?duration:5000));
      assert(answerLiquidClock(duration,duration)-answerLiquidClock(duration-100,duration)>350);
    }
  }
  MiniState s; s.scene=2; s.count=12; s.r=255; s.g=100; s.b=0;
  s.team=1;
  assert(effectPixel(s,0,450).r==255&&effectPixel(s,3,900).g==100);
  s.scene=6;
  int low=255,high=0;
  for(int t=0;t<1800;t+=20){
    RGB c=effectPixel(s,0,t);
    assert(c.r>=65&&c.g==c.r*100/255&&!c.b);
    if(c.r<low)low=c.r;
    if(c.r>high)high=c.r;
  }
  assert(high-low>150);
  s.scene=2;s.team=0;
  bool spatial=false, temporal=false;
  RGB first=effectPixel(s,0,0);
  for(uint32_t t=0;t<20000;t+=30) for(int i=0;i<12;i++) {
    RGB c=effectPixel(s,i,t);
    assert(c.r>=132 && c.r<=255 && c.b==0);
    assert(c.g==uint16_t(100)*c.r/255);
    if(i && c.r!=effectPixel(s,0,t).r) spatial=true;
    if(c.r!=first.r) temporal=true;
  }
  assert(spatial && temporal);
  for (int count : {1,12,40,2048}) {
    int brightest=0,dimmest=255;
    for(uint32_t t=0;t<24000;t+=30) for(int i=0;i<count;i+=(count>40?29:1)) {
      int level=lavaLevel(count,i,t),next=lavaLevel(count,i,t+30);
      assert(level>=132&&level<=255);
      int delta=level>next?level-next:next-level;assert(delta<=45);
      if(level>brightest)brightest=level;
      if(level<dimmest)dimmest=level;
    }
    assert(brightest-dimmest>60);
  }
  s.count=1;
  assert(effectPixel(s,0,100).r!=effectPixel(s,0,3000).r);
}
