#pragma once
#include <stdint.h>
#include <stddef.h>
#include <stdio.h>
namespace BrDiag {
enum Code:uint8_t {Boot=1,CommandSend=2,CommandResult=3,GameState=4,Input=5,RadioEdge=6,Health=7,Storage=8,Power=9,Ota=10,Sync=11,Queue=12,Ui=13,RadioAck=14,Link=15};
struct Event {uint32_t ms,epoch,seq;uint8_t code;int32_t a,b,c;};
inline int format(char* out,size_t n,char role,uint32_t boot,const Event& e){return snprintf(out,n,"BRD1 %c %lu %lu %lu %lu %u %ld %ld %ld",role,(unsigned long)boot,(unsigned long)e.ms,(unsigned long)e.epoch,(unsigned long)e.seq,unsigned(e.code),(long)e.a,(long)e.b,(long)e.c);}
// Single owner, bounded RAM, oldest-first eviction; never allocates.
template<size_t N> struct Ring {Event items[N]={};size_t head=0,count=0;uint32_t lost=0;void push(Event e){if(count==N){head=(head+1)%N;--count;++lost;}items[(head+count)%N]=e;++count;}bool pop(Event& e){if(!count)return false;e=items[head];head=(head+1)%N;--count;return true;}};
}
