#include "../src/arena/ScenarioHostGesture.h"
#include <cassert>
#include <cstdio>

using namespace Scenario;
static const char *text=R"({"format":"brainring.arena","version":1,"id":"host","rules":{"answerSeconds":2,"captureSeconds":20,"wrong":"price","queue":true},"blocks":[{"id":"round","questions":[{"id":"one","price":100},{"id":"two","price":200}]}]})";
struct World {
  Package p;Game g;ControllerCore c;Scenario::HostGesture gesture;
  World(){assert(p.load(text,strlen(text)));assert(start(g,c,p,123,0,false,0)==Accepted);}
  bool apply(Scenario::HostGesture::Intent intent,uint32_t at){if(intent==Scenario::HostGesture::None)return false;
    const auto before=g.phase;const auto result=host(g,c,p,intent==Scenario::HostGesture::Hold,at);
    if(result==Accepted)gesture.accepted(g,at,before);return result==Accepted;}
  bool tap(uint32_t down,uint32_t up){if(!gesture.begin(g,c,down))return false;return apply(gesture.release(g,c,up),up);}
  void answerAt(uint32_t at){assert(select(g,c,p,0,false,at)==Accepted);assert(open(g,c,p,at)==Accepted);assert(press(g,c,p,0,at)==1);}
};

static void cadenceAndNextGuard(){
  World w;assert(w.tap(0,0)&&w.g.phase==Ready);assert(!w.tap(249,249)&&w.g.phase==Ready);
  assert(w.tap(250,250)&&w.g.phase==Open); // normal navigation has only 250 ms debounce
  assert(press(w.g,w.c,w.p,0,300)==1);assert(w.tap(500,500)&&w.g.phase==Resolved&&w.c.scores[0]==100);
  assert(!w.tap(750,760)&&!w.tap(1999,1999)&&w.g.q==0); // no 450 ms successor accident
  assert(w.tap(2000,2000)&&w.g.q==1&&w.g.phase==Ready);
  assert(w.tap(2250,2250)&&w.g.phase==Open); // the next ordinary Open is not delayed another 1.5 s
  assert(w.g.state==Running);

  World queue;queue.answerAt(0);assert(press(queue.g,queue.c,queue.p,1,1)==0);
  assert(queue.gesture.begin(queue.g,queue.c,100));
  assert(queue.apply(queue.gesture.poll(queue.g,queue.c,1100),1100)&&queue.g.player==1&&queue.g.phase==Answer);
  assert(queue.gesture.release(queue.g,queue.c,1200)==Scenario::HostGesture::None);
  assert(queue.tap(1350,1350)&&queue.g.phase==Resolved&&queue.c.scores[1]==100); // another queued answer, same question
  puts("PASS scenario host cadence: 250 ms navigation, 1500 ms only before a successor question, queued-team verdict stays available");
}
static void expiryTolerance(){
  World held;held.answerAt(0);assert(held.gesture.begin(held.g,held.c,1500));
  assert(tick(held.g,held.c,held.p,2000)&&held.g.answerExpired);
  assert(held.gesture.poll(held.g,held.c,2499)==Scenario::HostGesture::None);
  assert(held.apply(held.gesture.poll(held.g,held.c,2500),2500));
  assert(held.c.scores[0]==-100&&held.g.phase==Open);
  assert(held.gesture.release(held.g,held.c,2600)==Scenario::HostGesture::None); // hold does not become another tap

  World tap;tap.answerAt(0);assert(tap.gesture.begin(tap.g,tap.c,1990));tick(tap.g,tap.c,tap.p,2000);
  assert(tap.apply(tap.gesture.release(tap.g,tap.c,2010),2010)&&tap.c.scores[0]==100);

  World extra;extra.answerAt(0);assert(extra.gesture.begin(extra.g,extra.c,1500));tick(extra.g,extra.c,extra.p,2000);
  ++extra.g.rev;++extra.c.generation;assert(extra.gesture.release(extra.g,extra.c,2500)==Scenario::HostGesture::None&&!extra.c.scores[0]);
  World already;already.answerAt(0);tick(already.g,already.c,already.p,2000);assert(already.gesture.begin(already.g,already.c,2100));
  ++already.g.rev;++already.c.generation;assert(already.gesture.release(already.g,already.c,2200)==Scenario::HostGesture::None);
  puts("PASS scenario host deadline crossing: tap/hold tolerate only this answer's single expiry transition");
}
static void identityAndRollovers(){
  for(unsigned changed=0;changed<6;++changed){World w;w.answerAt(0);assert(w.gesture.begin(w.g,w.c,1500));tick(w.g,w.c,w.p,2000);
    if(changed==0)++w.g.sessionId;if(changed==1)++w.g.q;if(changed==2)++w.g.player;if(changed==3)++w.c.inputRound;
    if(changed==4)w.g.paused=true;if(changed==5){++w.g.rev;++w.c.generation;}
    assert(w.gesture.release(w.g,w.c,2500)==Scenario::HostGesture::None&&!w.c.scores[0]);}
  World wrap;const uint32_t at=UINT32_MAX-1700;wrap.answerAt(at);
  assert(wrap.gesture.begin(wrap.g,wrap.c,UINT32_MAX-700));assert(tick(wrap.g,wrap.c,wrap.p,299));
  assert(wrap.apply(wrap.gesture.poll(wrap.g,wrap.c,299),299)&&wrap.c.scores[0]==-100);
  World revisions;revisions.answerAt(0);revisions.g.rev=UINT32_MAX;revisions.c.generation=UINT32_MAX;
  assert(revisions.gesture.begin(revisions.g,revisions.c,1500));tick(revisions.g,revisions.c,revisions.p,2000);
  assert(revisions.g.rev==1&&revisions.c.generation==0);
  assert(revisions.apply(revisions.gesture.release(revisions.g,revisions.c,2500),2500));
  World backward;backward.answerAt(0);assert(backward.gesture.begin(backward.g,backward.c,500));
  assert(backward.gesture.release(backward.g,backward.c,499)==Scenario::HostGesture::None);
  puts("PASS scenario host session/question/player/input boundary fence, stale extra changes, clock/revision rollover");
}
static void holdsAreExplicit(){
  World reading;assert(select(reading.g,reading.c,reading.p,0,false,0)==Accepted);
  reading.c.scores[0]=17;assert(reading.gesture.begin(reading.g,reading.c,100));
  assert(reading.gesture.poll(reading.g,reading.c,3100)==Scenario::HostGesture::None);
  assert(reading.gesture.release(reading.g,reading.c,7100)==Scenario::HostGesture::None);
  assert(reading.g.phase==Ready&&reading.g.q==0&&reading.c.scores[0]==17&&!reading.c.lamp.mode);
  World open;assert(select(open.g,open.c,open.p,0,false,0)==Accepted);assert(Scenario::open(open.g,open.c,open.p,0)==Accepted);
  assert(open.gesture.begin(open.g,open.c,100));assert(open.gesture.poll(open.g,open.c,3099)==Scenario::HostGesture::None);
  assert(open.apply(open.gesture.poll(open.g,open.c,3100),3100)&&open.g.phase==Resolved);
  assert(open.gesture.release(open.g,open.c,3200)==Scenario::HostGesture::None&&!open.tap(3500,3500));
  assert(open.tap(4600,4600)&&open.g.q==1&&open.g.phase==Ready);
  puts("PASS scenario host Reading hold is inert, Open hold closes once, release cannot open or skip the successor");
}
int main(){cadenceAndNextGuard();expiryTolerance();identityAndRollovers();holdsAreExplicit();}
