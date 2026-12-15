#pragma once
#include <stdint.h>
#include <stddef.h>
#include <stdio.h>
#include <stdlib.h>
namespace BrDiag {
enum Code:uint8_t {Boot=1,CommandSend=2,CommandResult=3,GameState=4,Input=5,RadioEdge=6,Health=7,Storage=8,Power=9,Ota=10,Sync=11,Queue=12,Ui=13,RadioAck=14,Link=15};
struct Event {uint32_t ms,epoch,seq;uint8_t code;int32_t a,b,c;};
inline int format(char* out,size_t n,char role,uint32_t boot,const Event& e){return snprintf(out,n,"BRD1 %c %lu %lu %lu %lu %u %ld %ld %ld",role,(unsigned long)boot,(unsigned long)e.ms,(unsigned long)e.epoch,(unsigned long)e.seq,unsigned(e.code),(long)e.a,(long)e.b,(long)e.c);}
// Reads a line written by format(). Hand-written instead of sscanf: on the lamp
// sscanf alone pulled the whole scanf engine (~17 KB of flash) into the image.
inline bool parse(const char* p,char& role,uint32_t& boot,Event& e){
  if(!p||p[0]!='B'||p[1]!='R'||p[2]!='D'||p[3]!='1'||p[4]!=' '||!p[5]||p[6]!=' ')return false;
  role=p[5];p+=7;unsigned long u[5];long s[3];char* end;
  for(auto& v:u){if(*p<'0'||*p>'9')return false;v=strtoul(p,&end,10);if(end==p||(*end!=' '))return false;p=end+1;}
  for(int i=0;i<3;i++){if(!((*p>='0'&&*p<='9')||*p=='-'))return false;s[i]=strtol(p,&end,10);if(end==p||(i<2?*end!=' ':(*end&&*end!=' '&&*end!='\r'&&*end!='\n')))return false;p=end+1;}
  if(u[4]>255)return false;
  boot=uint32_t(u[0]);e={uint32_t(u[1]),uint32_t(u[2]),uint32_t(u[3]),uint8_t(u[4]),int32_t(s[0]),int32_t(s[1]),int32_t(s[2])};return true;
}
// Single owner, bounded RAM, oldest-first eviction; never allocates.
template<size_t N> struct Ring {Event items[N]={};size_t head=0,count=0;uint32_t lost=0;void push(Event e){if(count==N){head=(head+1)%N;--count;++lost;}items[(head+count)%N]=e;++count;}bool pop(Event& e){if(!count)return false;e=items[head];head=(head+1)%N;--count;return true;}};
}
