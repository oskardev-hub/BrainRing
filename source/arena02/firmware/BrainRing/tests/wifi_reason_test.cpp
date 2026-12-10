// Router failure classification shown in the app (BrainRing 530 audit).
#include "../src/runtime/WifiReason.h"
#include <cassert>
#include <cstdio>
#include <initializer_list>
int main() {
  using namespace WifiReason;
  for (uint16_t r : {2, 15, 23, 202, 204}) assert(classify(r) == Auth);
  assert(classify(201) == NotFound);
  for (uint16_t r : {3, 4, 8, 200, 205}) assert(classify(r) == SignalLost);
  assert(classify(0) == None && classify(1) == Other && classify(65535) == Other);
  assert(joinTimeout(0, true) == NoAddress && joinTimeout(202, true) == NoAddress);
  assert(joinTimeout(0, false) == Other && joinTimeout(202, false) == Auth && joinTimeout(201, false) == NotFound);
  assert(encode(Addressing, NoAddress) == 0x23 && encode(Idle, None) == 0 && encode(Associating, Auth) == 0x16 && encode(Idle, Password) == 1);
  puts("PASS Wi-Fi failure reasons: auth failure, missing network, no address, lost signal, legacy step encoding");
}
