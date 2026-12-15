#pragma once
#include <stdint.h>
#include <stddef.h>
namespace BrainRadio {
// ESP32-S3 application header + first segment's app descriptor (not bootloader/FULL).
struct AppImageGuard {
 uint8_t header[36]={};size_t used=0;bool failed=false,ready=false;
 bool accept(const uint8_t*data,size_t n){
  if(failed)return false;
  for(size_t i=0;i<n&&used<sizeof(header);i++)header[used++]=data[i];
  if(used==sizeof(header)){
   ready=true;
   failed=header[0]!=0xe9||header[12]!=9||header[13]!=0||header[32]!=0x32||header[33]!=0x54||header[34]!=0xcd||header[35]!=0xab;
  }
  return !failed;
 }
};
}
