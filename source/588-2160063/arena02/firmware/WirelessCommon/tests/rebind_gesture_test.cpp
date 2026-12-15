#include "../RebindGesture.h"
#include <cassert>
#include <cstdio>
using namespace BrainRadio;
int main(){
 RebindGesture g;
 // Not eligible without a foreign pairing lamp.
 assert(!g.poll(0,true,true,false));assert(!g.poll(9000,true,true,false));g.poll(9100,false,true,false);
 // Foreign pairing seen, saved lamp never seen since boot: 5 s hold fires once.
 g.foreignPairingSeen(10000);assert(!g.poll(10000,true,true,false));
 g.foreignPairingSeen(12000);assert(g.progress(12000,4)>0);g.foreignPairingSeen(14000);
 assert(!g.poll(14999,true,true,false));assert(g.poll(15000,true,true,false));assert(!g.poll(16000,true,true,false));
 assert(g.progress(16000,4)==0);g.poll(16100,false,true,false);
 // Stale foreign beacon (3 s) stops eligibility.
 g.foreignPairingSeen(20000);g.poll(20000,true,true,false);assert(!g.poll(25000,true,true,false));g.poll(25100,false,true,false);
 // Saved lamp heard recently blocks it; after 3 s of silence it is allowed.
 g=RebindGesture();g.ownLampSeen(30000);g.foreignPairingSeen(30000);g.poll(30000,true,true,false);
 g.foreignPairingSeen(32900);assert(!g.eligible(32900));g.foreignPairingSeen(34000);assert(g.eligible(34000));assert(g.poll(35000,true,true,false));
 // Unbound or connected buttons never fire.
 g=RebindGesture();g.foreignPairingSeen(0);g.poll(0,true,false,false);assert(!g.poll(6000,true,false,false));
 g=RebindGesture();g.foreignPairingSeen(0);g.poll(0,true,true,true);assert(!g.poll(6000,true,true,true));
 // millis() wrap.
 g=RebindGesture();uint32_t t=0xffffff00u;g.foreignPairingSeen(t);g.poll(t,true,true,false);g.foreignPairingSeen(t+2000);g.foreignPairingSeen(t+4000);assert(g.poll(t+5000,true,true,false));
 puts("PASS rebind gesture: needs foreign pairing + silent saved lamp + 5 s hold, once per hold, never when unbound/connected, wraps");
}
