#define BRAINRING_WIRELESS 1
#include "../../BrainRing/src/runtime/ControllerCore.h"
#include "../../BrainRing/src/runtime/SettingsRecord.h"
#include <cassert>
#include <cstdio>
int main(){
 ControllerCore c;uint8_t p[20]={0x4c,4,0,0,100,0,0,0,0,10,40,0,55,0,0,15,1,1,0,0};
 ControllerCore::checksum(p);assert(c.accept(p,20,0));
 assert(c.live.pin==10 && c.live.count==40);
 uint8_t snapshot[20];c.snapshot(snapshot,0);
 assert(snapshot[6]==10 && snapshot[10]==40 && snapshot[11]==0);
 uint8_t record[SettingsRecord::SIZE];SettingsRecord::encode(c,record);
 ControllerCore restored;assert(SettingsRecord::decode(record,sizeof(record),restored));
 assert(restored.live.pin==10 && restored.live.count==40);
 puts("PASS wireless profile: legacy APK input, strip pin/count carried as configured (no fixed clamp; WLED owns the strip), compatible snapshot, persistence");
}
