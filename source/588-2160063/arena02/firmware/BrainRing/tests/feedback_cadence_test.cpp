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

  // A game transition reaches the whole room at once, still paced in batches,
  // and does not leave a second refresh owed to silent slots.
  FeedbackCadence burst;
  uint32_t now=1000;
  for(;now<1400;now++)burst.poll(now,[](unsigned i){return i<8;});
  burst.expedite();
  const uint32_t changed=now;
  unsigned reached=0;
  bool told[8]={};
  for(;now<changed+20;now++){
    unsigned sent=0;
    burst.poll(now,[&](unsigned i){
      if(i>=8)return false;
      if(!told[i]){told[i]=true;++reached;}
      ++sent;
      return true;
    });
    assert(sent<=FeedbackCadence::batchLimit);
  }
  assert(reached==8);
}
