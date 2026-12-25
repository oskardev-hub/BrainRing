#include "QuizFeedback.h"
#include "ChargeIndicator.h"
#include "ControllerCore.h"
#include <cassert>
#include <cstdio>
int main(){using namespace BrainRadio;
 ControllerCore c;c.lamp.mode=false;c.attemptLimit=1;c.falseStartBlock=true;c.press(0,100);assert(quizFeedback(c,0,101)&2);c.finishGame(110);assert(quizFeedback(c,0,111)==0);c.newGame();assert(!(quizFeedback(c,0,112)&2));
 c.live.phase=2;c.press(0,200);assert(quizFeedback(c,0,201)&4);c.press(1,201);c.wrong(300);assert(c.live.team==2&&(quizFeedback(c,1,301)&4));assert((quizFeedback(c,0,301)&10)==10);
 c.live.phase=3;c.live.team=2;c.wonAt=1000;c.answerSeconds=1;c.tick(2000);assert(c.live.phase==6&&!(quizFeedback(c,1,2000)&4));
 QuizFeedbackLight l;ButtonOptions o;o.p[4]=100;
 assert(l.render(1000,0x0000ff,true,4,o,false,0)==0);assert(l.render(1300,0x0000ff,true,4,o,false,0)>0);
 for(unsigned i=0;i<6;i++){unsigned t=2000+i*150;uint32_t rgb=l.render(t,0x0000ff,true,10,o,false,0);assert(rgb==(i%2?0:0xff0000));}
 assert(l.render(2900,0x0000ff,true,10,o,false,0)!=0xff0000); // finite cue; persistent block resumes
 assert(l.render(3000,0x0000ff,false,2,o,false,0)==0); // stale block ignored after game
 for(unsigned i=0;i<6;i++)assert(l.render(4000+i*150,0x0000ff,false,64,o,false,0)==(i%2?0:0x00ff00));
 assert(l.render(4900,0x0000ff,false,64,o,false,0)==0);l.reset();o.p[0]=0;assert(l.render(5000,0xffffff,true,4|64,o,false,0)==0);
 o.p[0]=1;o.p[4]=20;l.reset();assert(l.render(6000,0xffffff,true,64,o,false,0)==0x003300);
 l.reset();o.p[4]=100;
 uint32_t frame[4];
 const unsigned expected[]={0,1,2,3,2,1};
 for(unsigned i=0;i<900;i++){
  unsigned now=7000+i*100;
  uint32_t col=l.render(now,0x0000ff,true,32|2,o,false,0,nullptr,i<15?0:2);
  assert(col==0xff0000&&l.falseStartFrame(now,col,frame,4));
  for(unsigned j=0;j<4;j++)assert(frame[j]==(j==expected[i%6]?0xff0000:0));
 }
 auto color=l.render(100000,0x0000ff,true,0,o,false,0);
 assert(!l.falseStartFrame(100000,color,frame,4));
 l.acknowledgeEarlyPress(101000);
 for(unsigned i=0;i<15;i++){unsigned now=101000+i*100;auto col=l.render(now,0x0000ff,true,0,o,false,0);assert(col==0xff0000&&l.falseStartFrame(now,col,frame,4));}
 color=l.render(102500,0x0000ff,true,0,o,false,0);assert(!l.falseStartFrame(102500,color,frame,4));
 l.acknowledgeEarlyPress(104000);color=l.render(104100,0x0000ff,true,0,o,false,0);assert(l.falseStartFrame(104100,color,frame,4));
 color=l.render(104200,0x0000ff,true,0,o,false,0,nullptr,2);assert(!l.falseStartFrame(104200,color,frame,4));
 l.reset();
 color=l.render(105000,0xffffff,true,32,o,false,0);assert(l.falseStartFrame(105000,color,frame,4));
 color=l.render(106500,0xffffff,true,32,o,false,0);assert(!l.falseStartFrame(106500,color,frame,4));
 l.reset();color=l.render(107000,0xffffff,true,32|2,o,false,0,nullptr,3);assert(l.falseStartFrame(107000,color,frame,4));
 color=l.render(107100,0xffffff,false,0,o,false,0);assert(!l.falseStartFrame(107100,color,frame,4));

 ControllerCore ordinary;ordinary.lamp.mode=false;ordinary.falseStartPoint=ordinary.falseStartBlock=false;
 ordinary.press(0,9000);assert(!(quizFeedback(ordinary,0,9001)&(32|8|2)));
 l.reset();auto flags=quizFeedback(ordinary,0,9001);
 assert(l.render(9001,0x0000ff,true,flags,o,true,9001)>0);
 ordinary.press(0,11000);assert(!(quizFeedback(ordinary,0,11001)&(32|8|2)));
 assert(l.render(11001,0x0000ff,true,quizFeedback(ordinary,0,11001),o,true,11001)>0);
 ordinary.falseStartBlock=true;ordinary.reading(true);ordinary.press(0,12000);assert((quizFeedback(ordinary,0,12001)&34)==34);ordinary.button(false,12100);assert((quizFeedback(ordinary,0,12101)&34)==34);ordinary.reading(true);assert(!(quizFeedback(ordinary,0,12200)&34));
 ChargeIndicator charge;
 uint32_t pixels[4]={};
 assert(!charge.poll(100,ChargeState::Charging));
 assert(!charge.render(150,pixels,4,50));
 assert(charge.poll(350,ChargeState::Charging));
 assert(charge.render(350,pixels,4,50));
 assert(pixels[0]==batteryColor(50)&&pixels[1]==0&&pixels[2]==0&&pixels[3]==0);
 assert(charge.render(530,pixels,4,50)&&pixels[0]==0&&pixels[1]==batteryColor(50));
 assert(charge.render(890,pixels,4,-1)&&pixels[3]==ChargeIndicator::unknownChargeColor);
 assert(charge.render(1070,pixels,4,20)&&pixels[2]==batteryColor(20)&&pixels[3]==0);
 // Charging during a game: always without a game, briefly between questions, never over a press.
 assert(charge.covers(350,false,false)&&charge.covers(400,true,false)&&!charge.covers(400,true,true));
 assert(!charge.covers(350+ChargeIndicator::shareMs,true,false)&&charge.covers(350+ChargeIndicator::sharePeriodMs,true,false));
 assert(!ChargeIndicator().covers(400,false,false));
 assert(!charge.poll(1100,ChargeState::Full));
 assert(charge.poll(1350,ChargeState::Full));
 assert(charge.render(1350,pixels,4,50)&&pixels[0]==0x000c00&&pixels[3]==pixels[0]);
 puts("PASS quiz feedback: results clear block, next team breathes, three red/green flashes, no repeated cue, master off and Eco cap");
}
