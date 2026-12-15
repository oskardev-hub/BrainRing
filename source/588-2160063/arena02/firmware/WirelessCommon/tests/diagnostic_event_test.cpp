#include "../DiagnosticEvent.h"
#include <cassert>
#include <cstring>
#include <cstdio>
int main(){BrDiag::Ring<3> ring;BrDiag::Event e;for(unsigned i=0;i<10;i++)ring.push({i,123,i,BrDiag::RadioEdge,1,0,0});assert(ring.count==3&&ring.lost==7);for(unsigned i=7;i<10;i++){assert(ring.pop(e)&&e.seq==i);}assert(!ring.pop(e));char line[112];e={4294967295u,4294967295u,4294967295u,BrDiag::CommandResult,INT32_MIN,INT32_MAX,-1};int n=BrDiag::format(line,sizeof(line),'L',4294967295u,e);assert(n>0&&n<(int)sizeof(line));assert(!strcmp(line,"BRD1 L 4294967295 4294967295 4294967295 4294967295 3 -2147483648 2147483647 -1"));puts(line);
 {char role=0;uint32_t boot=0;BrDiag::Event back{};assert(BrDiag::parse(line,role,boot,back));assert(role=='L'&&boot==4294967295u&&back.ms==e.ms&&back.epoch==e.epoch&&back.seq==e.seq&&back.code==e.code&&back.a==e.a&&back.b==e.b&&back.c==e.c);
  BrDiag::Event small={12,0,7,BrDiag::Link,-5,0,9};BrDiag::format(line,sizeof(line),'B',3,small);assert(BrDiag::parse(line,role,boot,back)&&role=='B'&&boot==3&&back.code==BrDiag::Link&&back.a==-5&&back.c==9);
  const char* bad[]={"","BRD1","BRD2 L 1 2 3 4 5 6 7 8","BRD1 L 1 2 3 4","BRD1 L x 2 3 4 5 6 7 8","BRD1 L 1 2 3 4 300 6 7 8","BRD1 L 1 2 3 4 5 6 7 8x"};
  for(const char* b:bad)assert(!BrDiag::parse(b,role,boot,back));}
 puts("PASS bounded native ring, exact worst-case schema and parse round trip");}
