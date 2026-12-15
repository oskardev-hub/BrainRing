#include <cassert>
#include <iostream>
#include "../src/runtime/MiniEffects.h"
int main(){for(uint32_t color:{0xff0000U,0x00ff00U,0xff0033U,0x66ff00U,0xff8800U,0x00ffffU,0xff00ffU,0xffffffU,0x000000U})for(int effect=0;effect<13;effect++){MiniState s;s.r=color>>16;s.g=color>>8;s.b=color;s.effect=effect;s.brightness=100;s.scene=2;for(int scene:{3,4}){s.scene=scene;int runs=0;bool previous=false;for(uint32_t t=0;t<=900;t+=10){RGB c=effectPixel(s,0,t);bool on=c.r||c.g||c.b;if(on&&!previous)runs++;if(on){if(scene==3)assert(c.r==0&&c.g>c.b);else assert(c.r>c.g&&c.r>c.b);}previous=on;}assert(runs==(scene==3?1:2));assert(!previous);RGB first=effectPixel(s,0,0);assert(first.r==0&&first.g==0&&first.b==0);}}
std::cout<<"PASS fixed one/two signals and liquid answering for red, green, nearby hues and all13 configured effects\n";}
