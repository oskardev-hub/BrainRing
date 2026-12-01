#include <cassert>
#include <iostream>
#include "../src/runtime/BlePeer.h"
int main(){
 BlePeer peer;assert(peer.connect(0)==1);uint32_t old=peer.epoch;
 assert(peer.current(old));assert(peer.connect(0)==0&&peer.epoch==old);
 assert(peer.connect(1)==-1&&peer.current(old));assert(!peer.disconnect(1)&&peer.current(old));
 assert(peer.disconnect(0));assert(!peer.current(old));assert(peer.connect(0)==1);
 assert(!peer.current(old));assert(peer.current(peer.epoch));
 // Reused native connection handles and identical sequence numbers must not validate old flash-commit ACKs.
 unsigned checked=0;for(unsigned i=0;i<100000;i++){
  uint32_t ticket=peer.epoch;uint16_t sequence=1,pendingSequence=1;
  peer.disconnect(0);peer.connect(0);
  assert(!(sequence==pendingSequence&&peer.current(ticket)));checked++;
 }
 std::cout<<"PASS "<<checked<<" reused-handle/session ACK and event isolation checks\n";
}
