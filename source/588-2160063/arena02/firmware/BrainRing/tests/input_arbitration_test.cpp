#include "../src/runtime/InputTimeline.h"
#include "../src/runtime/ControllerCore.h"
#include <cassert>
#include <cstdio>
static void remote(ControllerCore& c,uint8_t* p,uint8_t kind,uint8_t team,uint16_t seq){
 for(int i=0;i<20;i++)p[i]=0;
 p[0]=0x55;p[1]=4;p[2]=kind;p[3]=team;p[4]=c.live.roundToken;p[5]=c.live.phase;p[6]=c.live.team;p[17]=seq;p[18]=seq>>8;ControllerCore::checksum(p);
}
int main(){
 unsigned cases=0;
 for(unsigned wrap=0;wrap<2;wrap++)for(unsigned delay=0;delay<30;delay++)for(unsigned team=0;team<4;team++){
  uint32_t base=wrap?0xfffffff0u:1000u;
  ControllerCore c;c.remoteEnabled=true;c.reading(false,base-100,true);c.button(false,base-10);
  uint8_t p[20];remote(c,p,2,(team+1)%4,1);
  InputTimeline t;WiredCandidate w;w.consider(true,base);
  assert(!t.permitsRemote(w,base+delay));
  assert(t.push({uint8_t(InputTimeline::WiredTeamBase+team),true,base}));
  assert(!t.permitsRemote(w,base+30));
  auto e=t.take();assert(c.press(e.id-InputTimeline::WiredTeamBase,e.at)==1);
  assert(t.permitsRemote(w,base+30));assert(!c.accept(p,20,base+30));assert(c.live.team==team+1);
  ++cases;
 }
 // A false-start received before an open command cannot become a winner
 // simply because its debounce completes after that command arrived.
 for(unsigned delay=0;delay<30;delay++){
  ControllerCore c;c.remoteEnabled=true;c.falseStartPoint=true;c.reading(false,100,true);
  uint8_t p[20];remote(c,p,0,0,1);WiredCandidate w;w.consider(true,200);
  InputTimeline t;assert(!t.permitsRemote(w,200+delay));
  assert(t.push({0,true,200}));assert(c.press(t.take().id,200)==0);assert(c.scores[0]<0);
  assert(t.permitsRemote(w,230));assert(c.accept(p,20,230));assert(c.live.phase==2);assert(c.live.team==0);
  ++cases;
 }
 InputTimeline t;for(unsigned i=0;i<InputTimeline::Capacity;i++)assert(t.push({0,true,100+i}));
 assert(!t.push({1,true,99}));assert(!t.permitsRemote(WiredCandidate(),1000));
 assert(!t.push({2,true,98}));assert(t.discardOverflow());assert(!t.count&&t.permitsRemote(WiredCandidate(),1000));assert(!t.discardOverflow());
 // Duplicate sequence with changed lamp payload may be acknowledged as a retry,
 // but core must not mutate the originally accepted configuration.
 ControllerCore c;uint8_t lamp[20];c.config(0x48,lamp);lamp[3]=0;lamp[17]=1;ControllerCore::checksum(lamp);
 assert(c.accept(lamp,20,100));auto before=c.lamp.on;lamp[3]=1;ControllerCore::checksum(lamp);
 assert(c.accept(lamp,20,101));assert(c.lamp.on==before);
 printf("PASS %u input/remote ordering and wrap cases, overflow fail-closed, duplicate lamp replay\n",cases);
}
