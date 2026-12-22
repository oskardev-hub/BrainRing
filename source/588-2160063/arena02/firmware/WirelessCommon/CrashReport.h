#pragma once
#include <stddef.h>
#include <stdint.h>
#include <string.h>
namespace BrDiag {
// Short text of the last firmware crash kept in the coredump partition:
// "task cause build pc,pc,..." (hex, innermost call first).
struct CrashReport {
 static constexpr unsigned MaxCalls=9;
 char task[16]={},build[9]={};
 uint32_t cause=0,calls[MaxCalls]={};
 uint8_t count=0;
 bool present()const{return count!=0;}
 void add(uint32_t pc){
  if(!pc||count==MaxCalls||(count&&calls[count-1]==pc))return;
  calls[count++]=pc;
 }
 // Writes as many calls as fit; returns the length, 0 when not even one does.
 size_t text(char*out,size_t size)const{
  if(size)out[0]=0;
  if(!present())return 0;
  static const char hex[]="0123456789abcdef";
  char head[48];size_t n=0;
  for(size_t i=0;i<sizeof(task)&&task[i];++i){
   const char c=task[i];
   head[n++]=(c>='0'&&c<='9')||(c>='a'&&c<='z')||(c>='A'&&c<='Z')||c=='-'||c=='_'?c:'?';
  }
  if(!n)head[n++]='?';
  head[n++]=' ';
  auto number=[&](uint32_t v,char*to){size_t w=0;bool on=false;for(int s=28;s>=0;s-=4){const unsigned d=(v>>s)&15;if(d||on||!s){to[w++]=hex[d];on=true;}}return w;};
  n+=number(cause,head+n);head[n++]=' ';
  for(size_t i=0;i<8&&build[i];++i)head[n++]=(build[i]>='0'&&build[i]<='9')||(build[i]>='a'&&build[i]<='f')?build[i]:'?';
  size_t used=n;unsigned written=0;
  if(n+1>=size)return 0;
  memcpy(out,head,n);
  for(unsigned i=0;i<count;++i){
   char pc[9];pc[0]=i?',':' ';const size_t w=1+number(calls[i],pc+1);
   if(used+w+1>size)break;
   memcpy(out+used,pc,w);used+=w;++written;
  }
  out[used]=0;
  if(!written){out[0]=0;return 0;}
  return used;
 }
};
}
