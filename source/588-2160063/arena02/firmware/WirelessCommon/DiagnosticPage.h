#pragma once
#include "DiagnosticEvent.h"
#include <string.h>
namespace BrDiag {
constexpr uint8_t PageStart=1,PageEnd=2,PageGap=4,PageBusy=8;
constexpr size_t Header=28,Record=30,PerPage=7,PageMax=Header+Record*PerPage;
inline void put32(uint8_t*p,uint32_t v){for(int i=0;i<4;i++)p[i]=uint8_t(v>>(8*i));}
inline uint32_t get32(const uint8_t*p){return uint32_t(p[0])|uint32_t(p[1])<<8|uint32_t(p[2])<<16|uint32_t(p[3])<<24;}
inline void encodeRecord(uint8_t*p,char role,uint32_t boot,const Event&e){p[0]=role;put32(p+1,boot);put32(p+5,e.ms);put32(p+9,e.epoch);put32(p+13,e.seq);p[17]=e.code;put32(p+18,uint32_t(e.a));put32(p+22,uint32_t(e.b));put32(p+26,uint32_t(e.c));}
inline bool decodeRecord(const uint8_t*p,char&role,uint32_t&boot,Event&e){role=char(p[0]);boot=get32(p+1);e={get32(p+5),get32(p+9),get32(p+13),p[17],int32_t(get32(p+18)),int32_t(get32(p+22)),int32_t(get32(p+26))};return (role=='L'||role=='B')&&boot&&e.code>=1&&e.code<=15;}
inline void header(uint8_t*p,uint32_t boot,uint32_t first,uint32_t next,uint32_t stop,uint8_t flags,uint8_t count,uint32_t tag=0){memset(p,0,Header);memcpy(p,"BRP1",4);put32(p+4,boot);put32(p+8,first);put32(p+12,next);put32(p+16,stop);p[20]=flags;p[21]=count;put32(p+24,tag); }
struct Cursor {uint32_t epoch=0,next=0,stop=0,last=0;bool active=false;};
// Snapshot stops at the original end. A producer overwriting unseen records is explicitly reported.
template<class Read> size_t page(uint8_t*out,Cursor&c,uint32_t epoch,uint32_t now,uint32_t boot,uint32_t written,uint32_t oldest,Read read){uint8_t flags=0;if(!c.active||c.epoch!=epoch||uint32_t(now-c.last)>5000){c.epoch=epoch;c.next=oldest;c.stop=written;c.active=true;flags|=PageStart;}c.last=now;uint32_t first=c.next;if(int32_t(oldest-c.next)>0){flags|=PageGap;c.next=int32_t(oldest-c.stop)>0?c.stop:oldest;}uint8_t count=0;while(c.next!=c.stop&&count<PerPage){char role;uint32_t id;Event e;uint32_t index=c.next++;if(read(index,role,id,e)){encodeRecord(out+Header+count*Record,role,id,e);count++;}}if(c.next==c.stop){flags|=PageEnd;c.active=false;}header(out,boot,first,c.next,c.stop,flags,count);return Header+count*Record;}
}
