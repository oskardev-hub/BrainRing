#pragma once
#include "OtaProtocol.h"
#include <esp_ota_ops.h>
#include <mbedtls/sha256.h>
namespace BrainOta {
inline void hashBytes(const void*p,size_t n,uint8_t*out){mbedtls_sha256_ret((const unsigned char*)p,n,out,0);}
enum class PartitionDigest { Unreadable, Different, Match };
inline PartitionDigest comparePartitionDigest(const esp_partition_t*p,uint32_t n,const uint8_t*expected){
 if(!p||!n||n>p->size)return PartitionDigest::Unreadable;mbedtls_sha256_context ctx;mbedtls_sha256_init(&ctx);mbedtls_sha256_starts_ret(&ctx,0);uint8_t block[1024],digest[32];bool ok=true;
 for(uint32_t at=0;at<n;){size_t len=n-at<sizeof(block)?n-at:sizeof(block);if(esp_partition_read(p,at,block,len)!=ESP_OK){ok=false;break;}mbedtls_sha256_update_ret(&ctx,block,len);at+=len;delay(0);}
 mbedtls_sha256_finish_ret(&ctx,digest);mbedtls_sha256_free(&ctx);return !ok?PartitionDigest::Unreadable:memcmp(digest,expected,32)?PartitionDigest::Different:PartitionDigest::Match;
}
inline bool hashPartition(const esp_partition_t*p,uint32_t n,const uint8_t*expected){return comparePartitionDigest(p,n,expected)==PartitionDigest::Match;}
inline bool validHeader(const Header&h){uint8_t digest[32];hashBytes(&h,128,digest);return headerShape(h)&&!memcmp(digest,h.headerHash,32);}
class Writer {
 esp_ota_handle_t handle=0;bool open=false,verified=false;
 public:const esp_partition_t*part=nullptr;uint32_t at=0,total=0;uint8_t hash[32]={};
 ~Writer(){abort();}
 void abort(){if(open)esp_ota_abort(handle);open=false;verified=false;at=total=0;part=nullptr;}
 bool begin(uint32_t size,const uint8_t*digest){abort();part=esp_ota_get_next_update_partition(nullptr);if(!part||size>part->size||size<65536)return false;total=size;memcpy(hash,digest,32);open=esp_ota_begin(part,size,&handle)==ESP_OK;return open;}
 bool write(uint32_t offset,const void*data,size_t n){if(!open||offset!=at||!n||n>total-at)return false;if(esp_ota_write(handle,data,n)!=ESP_OK)return false;at+=n;return true;}
 bool finish(){if(!open||at!=total||!hashPartition(part,total,hash))return false;esp_err_t e=esp_ota_end(handle);open=false;verified=e==ESP_OK;return verified;}
 bool commit(){return verified&&!open&&part&&at==total&&esp_ota_set_boot_partition(part)==ESP_OK;}
};
}
