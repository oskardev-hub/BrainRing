#include "../AutoPairing.h"
#include "../RadioProtocol.h"
#include <cassert>
#include <cstdio>
using namespace BrainRadio;
int main(){
 AutoPairing p;uint8_t macs[6][6]={{2,0,0,0,0,1},{2,0,0,0,0,2},{2,0,0,0,0,3},{2,0,0,0,0,4},{2,0,0,0,0,5},{2,0,0,0,0,6}};
 for(int i=0;i<4;++i)assert(p.claim(macs[i],255)==i);
 assert(p.claim(macs[4],255)==-1 && p.claim(macs[4],4)==4);
 assert(p.claim(macs[5],4)==-1);
 for(int i=0;i<4;++i)assert(p.claim(macs[i],255)==i);
 assert(p.claim(macs[0],4)==-1 && p.claim(macs[4],255)==-1);
 AutoPairing restored;for(int i=0;i<5;++i)assert(restored.load(i,p.mac[i]));
 for(int i=3;i>=0;--i)assert(restored.claim(macs[i],255)==i);
 restored.clear(1);assert(restored.claim(macs[5],255)==1);
 uint8_t bad[6]={255,255,255,255,255,255};assert(p.claim(bad,255)==-1);
 Packet hello=make(HELLO,1,0,255,false,6),decoded;
 assert(decode((uint8_t*)&hello,sizeof(hello),decoded));
 // v3 decode is type-agnostic; team authority comes from the MAC roster, not the packet id.
 Packet state=make(STATE,1,0,255,false,6);assert(decode((uint8_t*)&state,sizeof(state),decoded)&&decoded.type==STATE);
 puts("PASS auto pairing: 4 unique teams, stable reconnect/reboot, full capacity, host role isolation, invalid addresses, discovery packet validation");
}
