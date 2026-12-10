#include <cassert>
#include <iostream>
#include "../src/runtime/HostGesture.h"
static int gesture(ControllerCore& c,HostGesture& host,uint32_t down,uint32_t duration){host.down(c,down);return host.release(c,down+duration);}
int main(){
 ControllerCore c;HostGesture host;c.live.pin=10;c.live.count=12;
 assert(gesture(c,host,1000,80)==3);assert(c.live.phase==2);
 assert(c.press(1,1500)==1);assert(gesture(c,host,2000,100)==6);assert(c.scores[1]==1&&c.question==2&&c.live.phase==0);
 assert(gesture(c,host,3000,80)==-1&&c.live.phase==0);assert(gesture(c,host,3600,80)==3);assert(c.press(0,3700)==1);assert(gesture(c,host,4000,3000)==7);assert(c.live.phase==2&&!(c.live.mask&1));
 assert(c.press(2,7300)==1);assert(gesture(c,host,7600,100)==6);assert(c.scores[2]==1&&c.question==3);
 assert(gesture(c,host,8000,3100)==-1&&c.live.phase==0);assert(gesture(c,host,9300,3100)==11);assert(c.question==3&&c.scores[1]==1&&c.scores[2]==1&&c.live.phase==7);
 uint8_t p[20];c.config(0x47,p);p[12]=2;p[13]=72;p[14]=90;p[17]=1;ControllerCore::checksum(p);assert(c.accept(p,20,12000));
 c.config(0x47,p);assert(p[12]==2&&p[13]==100&&p[14]==90);
 p[12]=3;p[17]=2;ControllerCore::checksum(p);assert(!c.accept(p,20,13000));assert(c.indicatorEffect==2);
 c.newGame();c.beginQuiz(15000);assert(gesture(c,host,16000,80)==3);assert(gesture(c,host,17000,5100)==11);assert(c.live.phase==7);
 std::cout<<"PASS host allow/correct/wrong/queue/reset workflow and indicator settings roundtrip\n";
}
