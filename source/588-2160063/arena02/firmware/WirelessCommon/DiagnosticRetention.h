#pragma once
#include "DiagnosticPage.h"
namespace BrDiag {
inline bool important(const Event&e){return (e.code==CommandResult&&e.b!=0)||(e.code==Ota&&e.a!=0)||(e.code==Storage&&!e.a)||(e.code==Queue)||(e.code==Power&&e.c)||(e.code==Link&&e.a!=0&&e.a!=100);}
// POD for RTC_NOINIT; each entry committed last, torn records are ignored. Not flash storage.
struct Retained {struct Entry{uint32_t marker,ordinal;uint8_t bytes[Record];uint32_t hash;};Entry entries[8];
 static uint32_t digest(const Entry&e){uint32_t h=2166136261u;for(unsigned i=0;i<4;i++){h^=uint8_t(e.ordinal>>(8*i));h*=16777619u;}for(uint8_t v:e.bytes){h^=v;h*=16777619u;}return h;}
 static bool valid(const Entry&e){return e.marker==0x42524431u&&e.hash==digest(e);}
 uint32_t newest()const{uint32_t n=0;for(auto&e:entries)if(valid(e)&&(!n||int32_t(e.ordinal-n)>0))n=e.ordinal;return n;}
 void clear(){for(auto&e:entries)e.marker=0;}
 void save(char role,uint32_t boot,const Event&e){uint32_t n=newest()+1;if(!n)n=1;Entry&x=entries[(n-1)%8];x.marker=0;__atomic_thread_fence(__ATOMIC_SEQ_CST);x.ordinal=n;encodeRecord(x.bytes,role,boot,e);x.hash=digest(x);__atomic_thread_fence(__ATOMIC_SEQ_CST);x.marker=0x42524431u;}
 template<class F>void replay(F f)const{uint32_t n=newest();if(!n)return;for(unsigned back=8;back>0;--back){uint32_t k=n-(back-1);if(!k)continue;const Entry&x=entries[(k-1)%8];char role;uint32_t boot;Event e;if(valid(x)&&x.ordinal==k&&decodeRecord(x.bytes,role,boot,e))f(role,boot,e);}}
};
}
