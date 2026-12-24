#include "../src/runtime/InputTimeline.h"
#include "../src/runtime/ControllerCore.h"
#include <cassert>
#include <cstdio>
#include <initializer_list>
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
 // Team 2 touched its button first, but its packet needed several radio retries.
 // Whatever the arrival gap inside the window, the earlier contact wins.
 for(uint32_t base:{1000u,0xfffffff0u})for(unsigned gap=1;gap<InputTimeline::RivalWindowMs;gap++){
  ControllerCore c;c.reading(false,base-100,true);c.button(false,base-10);
  InputTimeline q;const WiredCandidate none;bool sent=false;
  for(uint32_t now=base+1;now!=base+80;now++){
   if(now==base+1)assert(q.push({0,true,base+1}));
   if(!sent&&now==base+gap){sent=true;assert(q.push({1,true,base}));}
   while(q.count&&!q.awaitsRivals(now))c.press(q.items[0].id,q.items[0].at),q.take();
   if(q.count)assert(!q.permitsRemote(none,now));
  }
  assert(c.live.phase==3&&c.live.team==2);++cases;
 }
 { // The decision is never held longer than the window, nor is the host.
  InputTimeline q;assert(q.push({3,true,500}));
  assert(q.awaitsRivals(500)&&q.awaitsRivals(523)&&!q.awaitsRivals(524));
  q.clear();assert(q.push({BrainRadio::HOST_ROLE,true,500})&&!q.awaitsRivals(500));
  q.clear();assert(q.push({InputTimeline::WiredTeamBase,true,500})&&!q.awaitsRivals(500));
 }
 { // A contact made before the deadline survives while it waits for rivals.
  ControllerCore c;c.waitSeconds=5;c.reading(false,900,true);c.button(false,1000);
  InputTimeline q;const WiredCandidate none;assert(q.push({2,true,5995}));
  for(uint32_t now=5996;now<6040;now++){
   while(q.count&&!q.awaitsRivals(now)){c.press(q.items[0].id,q.items[0].at);q.take();}
   c.tick(c.live.phase==2?q.clockLimit(none,now):now);
  }
  assert(c.live.phase==3&&c.live.team==3);++cases;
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
