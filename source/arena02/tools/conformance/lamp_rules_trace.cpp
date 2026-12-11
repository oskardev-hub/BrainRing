#include "../../firmware/BrainRing/src/runtime/ControllerCore.h"
#include <cstdio>
static uint32_t st=1;static uint32_t rnd(){st=st*1664525u+1013904223u;return st>>8;}
int main(){
  for(int cfg=0;cfg<64;cfg++){
    for(int run=0;run<30;run++){
      st=cfg*1000+run+1;
      ControllerCore c;c.resizeTeams(4);c.activeMask=0xF;
      c.wrongMode=cfg&1;c.useQueue=(cfg>>1)&1;c.attemptLimit=(cfg&4)?2:1;c.wrongPenalty=(cfg&8)?1:0;
      c.falseStartBlock=(cfg>>4)&1;c.falseStartPoint=(cfg>>4)&1&&(cfg&32);c.falseStartPenalty=1;
      c.targetScore=(cfg&32)?3:0;c.maxQuestions=0;c.points=1;c.waitSeconds=0;c.answerSeconds=0;c.autoAdvance=true;
      c.reading(false,0,false);
      uint32_t now=1000;
      printf("# cfg %d run %d\n",cfg,run);
      for(int s=0;s<40;s++){
        now+=100;int a=rnd()%6;int t=rnd()%4;
        switch(a){case 0:if(c.live.phase==0)c.button(false,now);break;
          case 1:c.press(t,now);break;case 2:c.press(t,now);break;
          case 3:if(c.live.phase==3||c.live.phase==6)c.button(false,now);break;
          case 4:if(c.live.phase==3||c.live.phase==6)c.button(true,now);break;
          case 5:c.press(t,now);break;}
        printf("%d t%d q%d s%d,%d,%d,%d a%d,%d,%d,%d\n",c.live.phase,c.live.team-1,c.question,c.scores[0],c.scores[1],c.scores[2],c.scores[3],c.attempts[0],c.attempts[1],c.attempts[2],c.attempts[3]);
        if(c.live.phase==7)break;
      }
    }
  }
}
