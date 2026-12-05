#include "../src/runtime/ShowRecoveryGesture.h"
#include <cassert>
#include <cstdio>
int main(){
 ShowRecoveryGesture g;uint32_t now=UINT32_MAX-1000;
 auto sample=[&](bool ok,bool down,unsigned dt=20){now+=dt;return g.sample(now,ok,down);};
 auto feed=[&](unsigned n,bool ok,bool down){for(unsigned i=0;i<n;i++)assert(!sample(ok,down));};
 auto arm=[&](){feed(5,true,false);};
 auto first=[&](){feed(252,true,true);assert(g.confirmed());feed(5,true,false);assert(g.confirmed());};
 auto second=[&](){feed(102,true,true);assert(g.confirmed());feed(3,true,false);assert(sample(true,false));assert(!g.confirmed());};
 // No held-at-boot or one continuous long hold can confirm.
 feed(500,true,true);assert(!g.confirmed());
 arm();feed(800,true,true);assert(!g.confirmed());
 arm();feed(100,true,true);feed(5,true,false);assert(!g.confirmed());
 // Scheduling stall invalidates observed continuity.
 arm();feed(100,true,true);assert(!sample(true,true,4000));assert(!g.confirmed());feed(400,true,true);assert(!g.confirmed());
 // Peer or OTA loss invalidates the whole gesture.
 arm();first();assert(!sample(false,true));assert(!g.confirmed());feed(400,true,true);feed(5,true,false);
 // Second confirmation deadline, incomplete or bounced second press.
 arm();first();feed(760,true,false);assert(!g.confirmed());
 arm();first();feed(50,true,true);feed(5,true,false);assert(!g.confirmed());
 arm();first();feed(102,true,true);assert(!sample(true,false));assert(!sample(true,true));assert(!g.confirmed());
 arm();first();second();feed(20,true,false);
 // All interruptions before the first and second hold thresholds.
 for(unsigned n=0;n<250;n++){g.reset();arm();feed(n,true,true);feed(8,true,false);assert(!g.confirmed());}
 for(unsigned n=1;n<100;n++){g.reset();arm();first();feed(n,true,true);feed(8,true,false);assert(!g.confirmed());}
 puts("PASS physical recovery: rollover, fresh release, two independent holds, interrupted holds, loop stall, OTA/peer loss, confirmation expiry, debounce, exactly-once release");
}
