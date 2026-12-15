#define main shared_record_test_main
#include "manual_pairing_test.cpp"
#undef main
int main(){
 using namespace BrainRadio;Store s;HostLightStore<Store> store(s);HostLight c;uint8_t p[20];
 c.period=10000;c.duration=10000;c.pressBrightness=100;c.gameOnly=false;
 for(int idle=0;idle<8;idle++)for(int press=0;press<8;press++){
  c.idle=idle;c.press=press;c.encode(p);HostLight d;assert(HostLight::decode(p,d)&&d.period==10000);
  for(int t=0;t<=10000;t+=50){uint32_t rgb=renderHost(t,c,true,0);assert(rgb<=0xffffff);}
 }
 c.idle=3;c.press=2;c.color=0x123456;c.encode(p);assert(store.save(c));HostLight d;HostLightStore<Store> reboot(s);assert(reboot.load(d)&&d.color==c.color);
 s.fail="all";c.color=0xabcdef;assert(!reboot.save(c));s.fail="";HostLightStore<Store> again(s);assert(again.load(d)&&d.color==0x123456);
 for(int i=0;i<20;i++){uint8_t old=p[i];p[i]^=1;assert(!HostLight::decode(p,d));p[i]=old;}
 assert(buttonLed(100,true,0,0xff0000,true,8,false)==0);
 assert(buttonLed(140,true,0,0x00ff00,true,0,false,true,100)==0x00ff00);
 assert(buttonLed(600,true,0,0x00ff00,true,0,false,true,100)==0x005e00);
 assert(buttonLed(1100,true,0,0x00ff00,true,0,false,true,100)==0);
 TeamPulse pulse;assert(pulse.start(100,true));
 for(uint32_t t=101;t<1100;t++)assert(!pulse.start(t,true));
 assert(pulse.at==100);assert(!pulse.start(1100,false));assert(pulse.start(1100,true));
 assert(pulse.start(0xfffffff0u,true));assert(!pulse.start(0x20,true));
 puts("PASS non-retriggering TEAM pulse, blocked attempts, millis wrap");
 puts("PASS all 64 HOST effect pairs, max duration without overflow, brightness/color, durable light journal and write rollback, CRC, TEAM strictly dark without press and 1000ms fade");
}
