#include "../src/runtime/ControllerCore.h"
#include <cassert>
#include <cstdio>
#include <initializer_list>
int main(){
 for(int flags=0;flags<4;flags++){
  ControllerCore c;assert(c.waitSeconds==0);c.falseStartBlock=flags&1;c.falseStartPoint=flags&2;
  assert(c.press(0,0)==0);assert(c.scores[0]==(flags&2?-1:0));assert(c.eligible(0)==!(flags&1));
  // A second team is penalized even while the first team's warning owns the LEDs.
  assert(c.press(1,10)==0&&c.cueTeam==0);assert(c.scores[1]==(flags&2?-1:0));
  c.press(0,2000);assert(c.scores[0]==(flags&2?-1:0));
  uint8_t config[20];c.config(0x47,config);ControllerCore copy;config[17]=1;ControllerCore::checksum(config);assert(copy.accept(config,20,20));assert(copy.falseStartBlock==bool(flags&1)&&copy.falseStartPoint==bool(flags&2));
  assert(c.button(false,2100)==3);if(flags&1)assert(c.press(0,2200)==-1);else{assert(c.press(0,2200)==1);c.button(false,2300);}
  c.reading(true);assert(c.eligible(0)&&c.eligible(1));assert(c.press(0,3000)==0);
  assert(c.scores[0]==(flags&2?((flags&1)?-2:-1):(flags&1?0:1)));
 }
 ControllerCore all;all.falseStartBlock=all.falseStartPoint=true;for(int i=0;i<4;i++)assert(all.press(i,100+i)==0);assert(all.live.mask==0);assert(all.button(false,300)==-1&&all.question==1&&all.live.mask==0);assert(all.button(true,400)==2&&all.question==1&&all.live.mask==15);for(int i=0;i<4;i++)assert(all.scores[i]==-1&&all.eligible(i));
 ControllerCore variable;variable.falseStartPoint=true;variable.falseStartPenalty=7;variable.press(0,5);assert(variable.scores[0]==-7);variable.press(0,6);assert(variable.scores[0]==-7);variable.press(1,7);assert(variable.scores[1]==-7);uint8_t configured[20];variable.config(0x47,configured);assert(configured[16]==7);ControllerCore replica;configured[17]=8;ControllerCore::checksum(configured);assert(replica.accept(configured,20,8)&&replica.falseStartPenalty==7);
 ControllerCore floor;floor.falseStartPoint=floor.falseStartBlock=true;floor.scores[0]=ControllerCore::ScoreMin;assert(floor.press(0,0)==-1);assert(floor.scores[0]==ControllerCore::ScoreMin&&floor.eligible(0)&&!floor.falseStartSeenMask&&floor.scoreJournal.count==0);floor.newGame();assert(floor.scores[0]==0&&floor.falseStartPoint);
 ControllerCore waiting;waiting.button(false,100);for(uint32_t t:{100U,30100U,1000000U,0xfffffff0U})assert(waiting.tick(t)==0&&waiting.live.phase==2);waiting.waitSeconds=10;assert(waiting.tick(10100)==4);
 ControllerCore locked;uint8_t data[20];locked.config(0x47,data);data[15]=4;data[17]=1;ControllerCore::checksum(data);assert(!locked.accept(data,20,0));locked.button(false,1);locked.config(0x47,data);data[15]=1;ControllerCore::checksum(data);assert(!locked.accept(data,20,2)&&!locked.falseStartBlock);
 puts("PASS false-start rules: all four combinations, independent teams during cue, once per question, explicit all-blocked retry, score floor, packet guards and unlimited default wait");
}
