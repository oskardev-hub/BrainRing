#include "../src/runtime/OriginalShow.h"
#include <cassert>
#include <cstdio>
int main(){
 ControllerCore c; Show::State s{}; Show::enter(s,c,1);
 auto call=[&](const char *cmd,unsigned now){return Show::command(s,c,cmd,now)==Show::Res::Ok;};
 assert(call("op=question&q=32&blocked=8",10));
 assert(call("op=arm&qid=32",1000));
 assert(c.press(0,1100)>=0);
 assert(call("op=wrong&qid=32",1400));
 assert(!call("op=hold&qid=31",1500));
 assert(call("op=hold&qid=32",2000));
 assert(c.press(3,3000)<0 && c.press(0,3001)<0 && c.tested==9);
 assert(c.tick(60000)==0 && c.live.phase==2 && c.queueCount==0);
 assert(call("op=resume&qid=32",62000));
 assert(c.openedAt==61400 && c.live.mask==6);
 assert(c.press(0,62100)<0 && c.press(3,62200)<0);
 assert(c.press(1,62300)>=0 && c.press(2,62500)>=0);
 assert(c.queueCount==1);
 Show::RoundSnapshot snap{};snap.capture(c,63300);
 c.reading(false,0,true);snap.restore(c,100);
 assert(c.showHold && c.queueCount==1 && c.live.team==2);
 assert(call("op=resume&qid=32",4000));
 c.tick(7999);assert(c.live.phase==3);c.tick(8000);assert(c.live.phase==6);
 assert(call("op=wrong&qid=32",8010) && c.live.team==3);
 assert(call("op=question&q=33&blocked=8",9000));
 assert(call("op=arm&qid=33",9010));
 for(int i=0;i<3;++i){assert(c.press(i,9020+i*2)>=0);assert(call("op=wrong&qid=33",9021+i*2));}
 assert(c.live.phase==4 && c.live.mask==0);
 assert(!call("op=arm&qid=33",9100));
 assert(call("op=second&qid=33",9200));
 assert(c.live.mask==7 && !call("op=second&qid=33",9201));
 assert(call("op=question&q=34&written=1",9300));
 assert(c.press(0,9310)<0 && !c.falseStartSeenMask);
 assert(call("op=arm&qid=34",9400));
 assert(c.press(0,9500)<0 && c.live.phase==2);
 c.tick(39400);assert(c.live.phase==4);
 assert(call("op=question&q=35",40000));
 assert(call("op=arm&qid=35",40001));
 assert(c.press(1,40002)>=0);
 assert(!call("op=mentor&qid=35&t=1",40100));
 assert(call("op=mentor&qid=35&t=2",40100));
 assert(!call("op=mentor&qid=35&t=2",40120));
 c.tick(70099);assert(c.live.phase==3);
 c.tick(70100);assert(c.live.phase==6);
 assert(call("op=wrong&qid=35",70101));
 assert(c.answerSeconds==5);
 assert(c.press(0,70200)>=0);
 assert(!call("op=mentor&qid=35&t=1",75200));
 assert(call("op=question&q=36&blocked=8",76000)); assert(call("op=arm&qid=36",76001));assert(!call("op=arm&qid=36",76002));
 assert(c.press(0,76100)>=0);assert(call("op=wrong&qid=36",76200));assert(call("op=hold&qid=36",80000));
 assert(call("op=resume&qid=36&renew=1",91000));assert(c.openedAt==91000 && c.live.mask==6);assert(!call("op=resume&qid=36&renew=1",92000));
 puts("PASS R6 pause, eligibility, queue, recovery, deadline, second round, written");
}
