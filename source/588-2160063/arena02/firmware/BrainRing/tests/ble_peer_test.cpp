#include <cassert>
#include <iostream>
#include "../src/runtime/BlePeer.h"
int main(){BlePeer peer;assert(peer.connect(1)==1);assert(peer.connect(1)==0);assert(peer.connect(2)==-1);assert(!peer.disconnect(2));assert(peer.owner==1);assert(peer.disconnect(1));assert(!peer.disconnect(1));assert(peer.connect(2)==1);assert(!peer.disconnect(1));assert(peer.owner==2);std::cout<<"PASS 10 BLE peer ownership and stale disconnect checks\n";}
