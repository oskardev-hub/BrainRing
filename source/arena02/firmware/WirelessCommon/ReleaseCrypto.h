#pragma once
#include "ApprovedRelease.h"
#include "TrustedReleaseKey.h"
#include <mbedtls/pk.h>
#include <mbedtls/sha256.h>
namespace BrainOta {
inline bool verifyReleaseSignature(const void*data,size_t size,const uint8_t*signature,size_t signatureSize){
  uint8_t digest[32];
  if(mbedtls_sha256_ret(static_cast<const uint8_t*>(data),size,digest,0))return false;
  mbedtls_pk_context key;mbedtls_pk_init(&key);
  const int parsed=mbedtls_pk_parse_public_key(&key,reinterpret_cast<const uint8_t*>(APPROVAL_PUBLIC_KEY),sizeof(APPROVAL_PUBLIC_KEY));
  const bool valid=!parsed&&mbedtls_pk_can_do(&key,MBEDTLS_PK_ECDSA)&&
    !mbedtls_pk_verify(&key,MBEDTLS_MD_SHA256,digest,sizeof(digest),signature,signatureSize);
  mbedtls_pk_free(&key);return valid;
}
inline bool approvedRelease(const ApprovedRelease&r){return approvedRelease(r,verifyReleaseSignature);}
}
