#include "../LinkDisplay.h"
#include <cassert>
#include <cstdio>
using namespace BrainRadio;
int main(){
 LinkPresence p;
 assert(!p.update(true,5000));              // never heard recently: not on air
 assert(p.update(true,0));                  // heard: on air at once
 assert(p.update(true,1500)&&p.update(true,2999)); // short gaps do not blink
 assert(!p.update(true,3000));              // 3 s silence: lost
 assert(!p.update(true,1500));              // stays lost until heard within 1 s again
 assert(p.update(true,999));
 assert(!p.update(false,0));                // unpaired / announced sleep: immediately off
 BatteryDisplay b;
 assert(b.update(3800)==3800&&b.update(3815)==3800&&b.update(3790)==3800&&b.update(3776)==3800);
 assert(b.update(3775)==3775&&b.update(3800)==3800&&b.update(0)==0&&b.update(3700)==3700);
 puts("PASS link display: on air at once, lost after 3 s, no blink on short gaps; battery moves in 25 mV steps");
}
