#include "../src/runtime/CommandIngress.h"
#include "../src/runtime/SessionMode.h"
#include <cassert>
#include <cstdio>
int main(){
 ControllerCore c;c.lamp.mode=true;BlePeer peer;CommandIngress::Session s;
 unsigned starts=0;auto enter=[&]{++starts;SessionMode::connect(c);};
 assert(peer.connect(1)==1);s.reconcile(c,peer,true,false,false,enter);assert(starts==0);
 s.reconcile(c,peer,true,true,true,enter);assert(starts==0&&!c.remoteEnabled&&c.lamp.mode);
 s.reconcile(c,peer,true,true,false,enter);assert(starts==1&&c.lamp.mode);
 c.beginQuiz(125);
 c.button(false,150);c.press(2,200);auto generation=c.generation;
 uint8_t p[20]={0x55,4};CommandIngress::Frame old;assert(CommandIngress::encode(old,p,20,peer.epoch));
 assert(!CommandIngress::encode(old,p,19,peer.epoch));
 for(unsigned i=0;i<10000;i++){
  assert(peer.disconnect(1));assert(peer.connect(1)==1);
  assert(!CommandIngress::current(old,peer,true));s.reconcile(c,peer,true,true,false,enter);
  assert(c.generation==generation&&c.live.team==3);s.reconcile(c,peer,true,true,false,enter);
 }
 assert(starts==10001);
 p[0]=0x62;p[2]=0;assert(CommandIngress::encode(old,p,20,peer.epoch));assert(CommandIngress::allowedWhileHeld(old));p[2]=1;CommandIngress::encode(old,p,20,peer.epoch);assert(!CommandIngress::allowedWhileHeld(old));
 puts("PASS 10000 reused-handle session transitions and preserved live game");
}
