#include "../src/runtime/SoundCueRouting.h"
#include "../src/runtime/FalseStartCue.h"
#include <cassert>
#include <cstdio>
int main(){
 for(unsigned id=0;id<16;id++)assert(SoundCueRouting::automaticAudible(id)==(id<=11||id==14));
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
 puts("PASS routing of 16 sound events; false-start red pulses and team color");
}
