#include <cassert>
#include <iostream>
#include "../src/runtime/ControllerCore.h"
int main(){
 ControllerCore first;first.lamp.mode=true;first.beginQuiz(100);assert(!first.lamp.mode&&first.live.phase==0&&first.question==1&&first.queueCount==0);
 ControllerCore manual;manual.autoAdvance=false;manual.button(false,10);manual.press(0,20);manual.button(false,30);assert(manual.live.phase==4&&manual.scores[0]==1&&manual.question==1);assert(manual.setLampMode(true,40));manual.beginQuiz(50);assert(manual.live.phase==0&&manual.scores[0]==1&&manual.question==2&&manual.cueAt==0);assert(manual.live.mask==15);
 ControllerCore reading;reading.question=7;reading.scores[2]=9;reading.remoteEnabled=true;assert(reading.setLampMode(true,1));reading.beginQuiz(2);assert(reading.question==7&&reading.scores[2]==9&&reading.live.phase==0&&!reading.remoteEnabled);
 ControllerCore final;final.maxQuestions=1;final.button(false,1);final.press(1,2);final.button(false,3);assert(final.live.phase==7);assert(final.setLampMode(true,4));final.beginQuiz(5);assert(final.live.phase==0&&final.question==1&&final.scores[1]==0);
 ControllerCore answering;answering.button(false,1);answering.press(2,2);assert(!answering.setLampMode(true,3));assert(answering.live.phase==3&&answering.live.team==3);
 std::cout<<"PASS quiz entry at boot, manual completion, reading, game over and active-answer mode guard\n";
}
