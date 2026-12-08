#include "../src/runtime/BleOutbox.h"
#include <cassert>
#include <cstdio>
int main(){BleOutbox b;uint8_t a[20]={0x6b,4,255};uint8_t reply[20]={0x6b,4,255};reply[14]=0xa7;reply[15]=1;assert(b.push(reply,20,1));assert(b.push(a,20,1));assert(b.count==2);a[3]=1;assert(b.push(a,20,1));assert(b.count==2);assert(b.items[0].bytes[14]==0xa7&&b.items[0].bytes[15]==1&&b.items[1].bytes[3]==1);puts("PASS wired pull readback cannot be overwritten by roster telemetry");}
