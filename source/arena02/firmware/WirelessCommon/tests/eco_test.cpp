#include "../BatteryLevel.h"
#include "../ButtonPower.h"
#include <cassert>
#include <cstdio>
using namespace BrainRadio;
int main(){
 assert(batteryPercent(0)==-1&&batteryPercent(2499)==-1&&batteryPercent(4501)==-1);
 assert(batteryPercent(3000)==0&&batteryPercent(3500)==10&&batteryPercent(3600)==20&&batteryPercent(4200)==100);
 int last=-1;for(int mv=2500;mv<=4500;mv++){int p=batteryPercent(mv);assert(p>=last&&p<=100);last=p;}
 assert(batteryColor(10)==0x300000&&batteryColor(50)==0x303000&&batteryColor(100)==0x003000);
 BatteryIndicator b;b.start(100);uint32_t pixels[4];
 assert(b.render(100,4200,pixels));for(auto c:pixels)assert(c==0x003000);
 assert(b.render(100,3500,pixels));for(auto c:pixels)assert(c==0x300000);
 assert(b.render(350,3500,pixels));for(auto c:pixels)assert(c==0x300000);
 assert(b.render(100,0,pixels)&&pixels[0]==0x201000&&pixels[1]==0x201000);
 assert(b.active(2099)&&!b.active(2100));b.start(0xffffff00u);assert(b.active(0x100u)&&!b.active(0x800u));
 assert(!batteryEconomy(false,3501));assert(!batteryEconomy(false,3598));assert(batteryEconomy(false,3500));assert(batteryEconomy(false,3499));assert(batteryEconomy(true,3520));assert(!batteryEconomy(true,3550));assert(batteryEconomy(true,0));
 assert(batteryCritical(false,3300));assert(!batteryCritical(false,3400));assert(batteryCritical(true,3400));assert(!batteryCritical(true,3500));assert(batteryCritical(true,0));
 ButtonPower p;
 assert(!p.sleep(0,false,false,false,false,false,false,false));assert(!p.sleep(29999,false,false,false,false,false,false,false));assert(p.sleep(30000,false,false,false,false,false,false,false));
 p=ButtonPower();p.sleep(0,false,false,false,false,false,false,true);assert(!p.sleep(9999,false,false,false,false,false,false,true));assert(p.sleep(10000,false,false,false,false,false,false,true));
 p=ButtonPower();p.sleep(0,true,false,false,false,false,true,true);assert(!p.sleep(15000,true,false,false,false,false,true,true));
 for(int i=0;i<5;i++){p=ButtonPower();p.sleep(0,true,false,false,false,false,false,true);assert(!p.sleep(100000,i==0,i==1,i==2,i==3,i==4,true,true));assert(!p.counting);}
 puts("PASS ECO curve, all LED thresholds, unknown/low battery blink, indication expiry/wrap, contact-only storage, bounded search, low-battery idle, game/USB/contact/maintenance guards");
}
