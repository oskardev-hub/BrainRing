#include "../src/runtime/FeedbackCadence.h"
#include <cassert>

int main() {
  FeedbackCadence dense;
  uint32_t recent[FeedbackCadence::capacity]={};
  for(uint32_t now=200;now<2400;now++) {
    unsigned sent=0;
    dense.poll(now,[&](unsigned i) {
      assert(!recent[i] || now-recent[i]>=200);
      recent[i]=now;
      ++sent;
      return true;
    });
    assert(sent<=4);
    if(now>=400)
      for(auto last:recent)
        assert(now-last<205);
  }

  FeedbackCadence sparse;
  unsigned receiverUpdates=0;
  for(uint32_t now=200;now<1200;now++)
    sparse.poll(now,[&](unsigned i) {
      if(i!=127)return false;
      ++receiverUpdates;
      return true;
    });
  assert(receiverUpdates==5);
}
