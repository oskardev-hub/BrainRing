#include "../src/runtime/ButtonOtaEvidence.h"
#include <assert.h>
#include <stdio.h>
using namespace ButtonOtaEvidence;
int main(){
 uint8_t b[20];memset(b,0xa5,20);
 header(b,128);assert(b[5]==1&&b[6]==128);
 const uint8_t mac[]={2,3,4,5,6,7};identity(b,mac);assert(!memcmp(b+5,mac,6));
 version(b,true,0x12345678,0xfedcba98);assert(b[5]==1&&b[6]==0x78&&b[9]==0x12&&b[10]==0x98&&b[13]==0xfe);
 for(unsigned i=0;i<5;i++)assert(b[i]==0xa5);
 for(unsigned i=14;i<19;i++)assert(b[i]==0xa5);
 for(unsigned age=0;age<60000;age++)assert(fresh(2160037,1,age)==(age<30000));
 assert(!fresh(0,1,1)&&!fresh(1,0,1));
 version(b,false,0,0);for(unsigned i=5;i<14;i++)assert(!b[i]);
 uint8_t first[128][6]={},second[128][6]={};for(unsigned i=0;i<128;i++){first[i][0]=second[i][0]=2;first[i][5]=second[i][5]=i;}
 assert(sameRoster(first,128,second,128));assert(!sameRoster(first,127,second,128));second[127][5]=0;assert(!sameRoster(first,128,second,128));
 puts("PASS button OTA evidence layout and 60000 freshness boundaries");
}
