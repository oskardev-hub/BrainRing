#include "../src/runtime/WiredPull.h"
#include <cassert>
#include <cstdio>
// Pull-up is fixed in firmware: only Up is an acceptable write.
int main(){
 assert(WiredPull::valid(WiredPull::Up));
 assert(!WiredPull::valid(WiredPull::Off));
 assert(!WiredPull::valid(2)&&!WiredPull::valid(255));
 puts("PASS wired pull fixed to pull-up");
}
