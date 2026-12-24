#include "../src/runtime/SoundCueRouting.h"
#include "../src/runtime/FalseStartCue.h"
#include "../src/runtime/ControllerCore.h"
#include <cassert>
#include <cstdio>
int main(){
 for(unsigned id=0;id<16;id++)assert(SoundCueRouting::automaticAudible(id)==((id>0&&id<=11)||id==14));
 const int expected[]={0,1,-1,6,7,-1,8,11,9,10};
 for(int scene=0;scene<10;scene++)if(scene!=2)assert(SoundCueRouting::sceneEvent(scene,0)==expected[scene]);
 for(int team=1;team<=32;team++)assert(SoundCueRouting::sceneEvent(2,team)==2+(team-1)%4);
 assert(SoundCueRouting::sceneEvent(2,0)==-1);
 for(unsigned ms=0;ms<1500;ms++){unsigned c=FalseStartCue::color(ms,0x123456);assert(c==(ms<720?(ms%240<120?0xff1218u:0u):0x123456u));}
 SoundCueRouting::Observer sound;
 assert(sound.observe(0,0,0,1,1,false)==0);
 assert(sound.observe(8,0,0,1,100,false)==9);
 assert(sound.observe(0,0,0,1,1,false)==-1);
 assert(sound.observe(1,0,2,1,1,false)==1);
 assert(sound.observe(2,1,3,1,2,false)==2);
 assert(sound.observe(4,1,3,1,300,false)==7);
 assert(sound.observe(2,2,3,1,3,false)==3);
 assert(sound.observe(3,2,0,2,500,false)==6);
 assert(sound.observe(0,0,0,2,4,false)==0);
 assert(sound.observe(1,0,2,2,4,false)==1);
 assert(sound.observe(2,2,3,2,5,false)==3);
 assert(sound.observe(6,2,6,2,5,false)==8);
 assert(sound.observe(4,2,4,2,1000,false)==7);
 assert(sound.observe(4,2,4,2,5,false)==-1);
 assert(sound.observe(7,2,7,2,6,false)==11);
 assert(sound.observe(0,0,0,3,7,true)==-1);
 assert(sound.observe(0,0,0,3,8,false)==-1);
 assert(sound.observe(1,0,2,3,8,false)==1);
 // A UI setting changes generation for stale-command fencing; it is not a
 // fresh game event. Use real core writes rather than a fabricated key alone.
 ControllerCore core;core.autoAdvance=false;core.attemptLimit=2;
 SoundCueRouting::Observer actual;
 auto observe=[&](uint32_t at){const auto f=core.frame(at);return actual.observe(f.scene,f.team,f.phase,f.roundToken,f.animationKey,core.lamp.mode);};
 assert(observe(1)==0);assert(core.button(false,10)>=0&&observe(10)==1);
 assert(core.press(0,20)==1&&observe(20)==2);
 uint8_t name[20]={0x4e,4,0,0,1,'R'};name[17]=1;ControllerCore::checksum(name);
 assert(core.accept(name,20,30)&&observe(30)==-1);
 uint8_t main[20]={0x49,4,2,69,140,37};main[17]=2;ControllerCore::checksum(main);
 assert(core.accept(main,20,31)&&observe(31)==-1);
 uint8_t extra[20]={0x4a,4,2,69,2};extra[17]=3;ControllerCore::checksum(extra);
 assert(core.accept(extra,20,32)&&observe(32)==-1);
 // A real second attempt by the same team may immediately replace the wrong
 // overlay without an observed OPEN frame. It still needs its winner cue.
 assert(core.button(true,40)==7&&observe(40)==7);
 assert(core.press(0,50)==1&&observe(50)==2);
 assert(observe(1000)==-1);
 core.finishGame(2000);assert(observe(2000)==11);
 assert(core.changeScore(0,5,ScoreJournal::Correct)&&observe(2001)==-1);
 puts("PASS routing of 16 sound events; false-start red pulses and team color");
 puts("PASS presentation edits stay silent; a real same-team second attempt still announces");
}
