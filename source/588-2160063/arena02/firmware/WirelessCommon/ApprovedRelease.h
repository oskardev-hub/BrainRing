#pragma once
#include <stdint.h>
#include <stddef.h>
#include <string.h>
namespace BrainOta {
// Exact on-wire bytes are signed, independently of transport and JSON parsers.
// New layouts require a new schema; old firmware must reject them.
#pragma pack(push,1)
struct ReleaseManifest {
  char magic[8];
  uint16_t schema,chip;
  uint32_t release,flags,lampMin,lampMax,buttonMin,buttonMax,lampSize,buttonSize;
  uint8_t lampHash[32],buttonHash[32],sourceHash[32],evidenceHash[32];
  uint32_t hardware;
  uint8_t reserved[16];
};
struct ApprovedRelease {ReleaseManifest manifest;uint16_t signatureSize;uint8_t signature[72];};
#pragma pack(pop)
static_assert(sizeof(ReleaseManifest)==192,"signed manifest layout");
static_assert(sizeof(ApprovedRelease)==266,"signed envelope layout");
constexpr uint32_t MANAGED_PROTOCOL=2;
// This ID describes S3/4MB and the current universal button board wiring.
constexpr uint32_t MANAGED_HARDWARE=0x53330401u;
inline bool nonzero(const uint8_t*p,size_t n){uint8_t v=0;while(n--)v|=*p++;return v!=0;}
inline bool releaseShape(const ApprovedRelease&r){
  const auto&m=r.manifest;
  if(memcmp(m.magic,"BRREL002",8)||m.schema!=2||m.chip!=9||!m.release||m.flags!=3||
     m.hardware!=MANAGED_HARDWARE||r.signatureSize<8||r.signatureSize>72||
     m.lampSize<65536||m.lampSize>0x1b0000||m.buttonSize<65536||m.buttonSize>0x140000||
     m.lampMin>MANAGED_PROTOCOL||m.lampMax<MANAGED_PROTOCOL||
     m.buttonMin>MANAGED_PROTOCOL||m.buttonMax<MANAGED_PROTOCOL||
     !m.lampMin||m.lampMin>m.lampMax||!m.buttonMin||m.buttonMin>m.buttonMax||
     !nonzero(m.lampHash,32)||!nonzero(m.buttonHash,32)||
     !nonzero(m.sourceHash,32)||!nonzero(m.evidenceHash,32))return false;
  if(nonzero(m.reserved,sizeof(m.reserved)))return false;
  // Canonical padding prevents multiple representations of one signature.
  return !nonzero(r.signature+r.signatureSize,72-r.signatureSize);
}
template<class Verify> bool approvedRelease(const ApprovedRelease&r,Verify verify){
  return releaseShape(r)&&verify(&r.manifest,sizeof(r.manifest),r.signature,r.signatureSize);
}
inline bool sameRelease(const ApprovedRelease&a,const ApprovedRelease&b){return !memcmp(&a,&b,sizeof(a));}
}
