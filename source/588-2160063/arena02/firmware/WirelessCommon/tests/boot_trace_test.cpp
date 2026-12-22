#include "../BootTrace.h"
#include <assert.h>
#include <stdio.h>
#include <string.h>
int main(){
 BrDiag::BootTrace t;memset(&t,0xa5,sizeof(t)); // RTC memory is random after power loss
 auto s=t.boot(true,false);assert(s.previousSeconds==0&&s.unplanned==0);
 t.alive(15400);s=t.boot(false,false);assert(s.previousSeconds==15&&s.unplanned==1);
 t.alive(5000);s=t.boot(false,true);assert(s.previousSeconds==5&&s.unplanned==1); // planned restart
 s=t.boot(false,false);assert(s.previousSeconds==0&&s.unplanned==2);
 t.alive(400000000u);s=t.boot(false,false);assert(s.previousSeconds==99999&&s.unplanned==3);
 for(int i=0;i<200;i++)s=t.boot(false,false);assert(s.unplanned==99);
 t.alive(9000);t.seconds^=4;s=t.boot(false,false);assert(s.previousSeconds==0&&s.unplanned==1); // torn record
 s=t.boot(true,false);assert(s.unplanned==0);
 puts("PASS boot trace");
}
