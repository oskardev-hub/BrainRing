#include "../src/runtime/AdvBeacon.h"
#include <assert.h>
#include <stdio.h>
#include <string.h>
int main(){
 uint8_t b[AdvBeacon::Size];
 AdvBeacon::encode(0,b);
 assert(b[0]==AdvBeacon::Size-1&&b[1]==0xFF&&b[2]==0xFF&&b[3]==0xFF&&b[4]=='B'&&b[5]=='R'&&b[6]==AdvBeacon::Version&&b[7]==0);
 AdvBeacon::encode(AdvBeacon::flagsFor(1),b);assert(b[7]==AdvBeacon::FlagBrowserRequest);
 AdvBeacon::encode(AdvBeacon::flagsFor(3),b);assert(b[7]==AdvBeacon::FlagBrowserRequest);
 AdvBeacon::encode(0xFF,b);assert(b[7]==AdvBeacon::Allowed); // unknown bits never leave the lamp
 assert(AdvBeacon::flagsFor(0)==0);
 // flags(3)+128-bit service UUID(18)+beacon must fit a 31-byte legacy advertisement
 assert(3+18+AdvBeacon::Size<=31);
 puts("PASS adv beacon layout, flags and 31-byte budget");return 0;}
