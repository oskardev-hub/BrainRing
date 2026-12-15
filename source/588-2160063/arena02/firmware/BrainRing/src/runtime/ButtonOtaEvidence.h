#pragma once
#include <stdint.h>
#include <string.h>
// Read-only extension to managed OTA response. Keep nonce, seq and ACK intact.
// 41/255 captures a bound roster; 41/index returns captured identity;
// 41/MAC returns current fresh release and boot identity for that bound device.
namespace ButtonOtaEvidence {
constexpr uint8_t OP=41,SCHEMA=1,HEADER=255;
inline void word(uint8_t* p,uint32_t n){for(unsigned i=0;i<4;i++)p[i]=uint8_t(n>>(8*i));}
inline void clear(uint8_t* b){memset(b+5,0,9);b[19]=0;}
inline void header(uint8_t* b,unsigned count){clear(b);b[5]=SCHEMA;b[6]=uint8_t(count);}
inline void identity(uint8_t* b,const uint8_t* mac){clear(b);memcpy(b+5,mac,6);}
inline void version(uint8_t* b,bool bound,uint32_t release,uint32_t boot){clear(b);b[5]=bound?1:0;word(b+6,release);word(b+10,boot);}
inline bool sameRoster(const uint8_t (*a)[6],unsigned n,const uint8_t (*b)[6],unsigned m){return n<=128&&m==n&&(!n||!memcmp(a,b,n*6));}
inline bool fresh(uint32_t release,uint32_t boot,uint32_t age){return release&&boot&&age<30000u;}
}
