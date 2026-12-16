#include "../src/runtime/SlotProfile.h"
#include <cassert>
int main(){
  SlotProfile slots[128];
  for(unsigned i=0;i<128;i++){
    auto &p=slots[i];
    memset(p.data+4,i,SlotProfile::End-4);
    p.seal(i);
  }
  for(unsigned i=0;i<128;i++){
    SlotProfile p=slots[i];
    assert(p.good(i)&&!p.good(i^1));
    for(unsigned k=0;k<sizeof(p.data);k++){
      p.data[k]^=1;
      assert(!p.good(i));
      p.data[k]^=1;
    }
  }
}
