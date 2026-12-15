#include "../ButtonOptions.h"
#include <cassert>
int main(){using namespace BrainRadio;ButtonOptions o;assert(ButtonOptions::valid(o.p));assert(o.color(0,0xff0000,4)!=0);assert(o.color(100,0xff0000,4)==0);o.p[0]=0;assert(o.color(0,0xffffff,1)==0);o.p[0]=1;o.p[3]=12;assert(ButtonOptions::valid(o.p));o.p[3]=13;assert(!ButtonOptions::valid(o.p));}
