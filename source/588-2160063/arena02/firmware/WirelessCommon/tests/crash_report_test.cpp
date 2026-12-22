#include "../CrashReport.h"
#include <cassert>
#include <cstdio>
#include <cstring>
int main(){
  BrDiag::CrashReport r;char out[96];
  assert(!r.present()&&r.text(out,sizeof(out))==0&&!out[0]);
  strcpy(r.task,"loopTask");strcpy(r.build,"0a1b2c3d");r.cause=0x1d;
  r.add(0x42012345);r.add(0x42012345);r.add(0);r.add(0x40379f00);
  assert(r.count==2);
  assert(r.text(out,sizeof(out))==strlen(out));
  assert(!strcmp(out,"loopTask 1d 0a1b2c3d 42012345,40379f00"));
  // Only whole calls are written when space is short.
  const size_t one=strlen("loopTask 1d 0a1b2c3d 42012345");
  assert(r.text(out,one+1)==one&&!strcmp(out,"loopTask 1d 0a1b2c3d 42012345"));
  assert(r.text(out,one+5)==one);
  assert(r.text(out,one)==0&&!out[0]);
  // A damaged dump must not break the metadata JSON.
  strcpy(r.task,"a\"\\\n");strcpy(r.build,"zz\"");
  r.text(out,sizeof(out));
  assert(!strchr(out,'"')&&!strchr(out,'\\')&&!strchr(out,'\n'));
  memset(r.task,'x',sizeof(r.task));memset(r.build,'f',8);
  for(unsigned i=1;i<40;++i)r.add(0xf0000000u+i);
  assert(r.count==BrDiag::CrashReport::MaxCalls);
  char full[160];const size_t n=r.text(full,sizeof(full));
  assert(n==strlen(full)&&n<sizeof(full));
  puts("crash report: 8 checks passed");
}
