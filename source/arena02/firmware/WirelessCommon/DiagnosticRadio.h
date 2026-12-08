#pragma once
#include "DiagnosticPage.h"
namespace BrDiag {
constexpr uint8_t Request=5,CollectOp=15,RecordsMax=32,RadioRecords=6;
constexpr uint32_t RadioRelease=2160044;
constexpr size_t RadioHeader=20,RadioMax=RadioHeader+Record*RadioRecords;
inline bool radioMagic(const uint8_t*p,size_t n){return p&&n>=4&&!memcmp(p,"BRR1",4);}
inline uint32_t radioHash(const uint8_t*p,size_t n){uint32_t h=2166136261u;for(size_t i=0;i<n;i++){if(i>=16&&i<20)continue;h^=p[i];h*=16777619u;}return h;}
inline size_t radioFrame(uint8_t*out,uint32_t token,uint32_t wireBoot,uint8_t offset,uint8_t total,const uint8_t records[][Record]){uint8_t count=total-offset;if(count>RadioRecords)count=RadioRecords;memset(out,0,RadioHeader);memcpy(out,"BRR1",4);put32(out+4,token);put32(out+8,wireBoot);out[12]=offset;out[13]=total;out[14]=count;for(unsigned i=0;i<count;i++)memcpy(out+RadioHeader+i*Record,records[offset+i],Record);size_t n=RadioHeader+count*Record;put32(out+16,radioHash(out,n));return n;}
inline bool radioValid(const uint8_t*p,size_t n){if(!radioMagic(p,n)||n<RadioHeader||n>RadioMax||p[15]||!get32(p+4)||!get32(p+8)||p[13]>RecordsMax||p[12]>p[13]||p[14]>RadioRecords||p[14]>p[13]-p[12]||n!=RadioHeader+p[14]*Record||get32(p+16)!=radioHash(p,n))return false;if(p[14]==0&&p[13])return false;for(unsigned i=0;i<p[14];i++){char role;uint32_t boot;Event e;if(!decodeRecord(p+RadioHeader+i*Record,role,boot,e)||role!='B')return false;}return true;}
struct Relay {uint8_t records[RecordsMax][Record]={};uint32_t mask=0,token=0,wireBoot=0;uint8_t total=255;bool conflict=false;
 void reset(uint32_t t,uint32_t boot){mask=0;token=t;wireBoot=boot;total=255;conflict=false;}
 bool accept(const uint8_t*p,size_t n){if(conflict||!radioValid(p,n)||get32(p+4)!=token||get32(p+8)!=wireBoot)return false;if(total!=255&&total!=p[13]){conflict=true;return false;}total=p[13];for(unsigned i=0;i<p[14];i++){unsigned at=p[12]+i;const uint8_t*src=p+RadioHeader+i*Record;uint32_t bit=uint32_t(1)<<at;if(mask&bit){if(memcmp(records[at],src,Record)){conflict=true;return false;}}else{memcpy(records[at],src,Record);mask|=bit;}}return true;}
 bool complete()const{return !conflict&&total!=255&&mask==(total==32?UINT32_MAX:(uint32_t(1)<<total)-1);}
};
}
