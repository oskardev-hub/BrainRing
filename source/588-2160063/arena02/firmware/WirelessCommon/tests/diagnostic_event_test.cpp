#include "../DiagnosticEvent.h"
#include <cassert>
#include <cstring>
#include <cstdio>
int main(){BrDiag::Ring<3> ring;BrDiag::Event e;for(unsigned i=0;i<10;i++)ring.push({i,123,i,BrDiag::RadioEdge,1,0,0});assert(ring.count==3&&ring.lost==7);for(unsigned i=7;i<10;i++){assert(ring.pop(e)&&e.seq==i);}assert(!ring.pop(e));char line[112];e={4294967295u,4294967295u,4294967295u,BrDiag::CommandResult,INT32_MIN,INT32_MAX,-1};int n=BrDiag::format(line,sizeof(line),'L',4294967295u,e);assert(n>0&&n<(int)sizeof(line));assert(!strcmp(line,"BRD1 L 4294967295 4294967295 4294967295 4294967295 3 -2147483648 2147483647 -1"));puts(line);puts("PASS bounded native ring and exact worst-case schema");}
