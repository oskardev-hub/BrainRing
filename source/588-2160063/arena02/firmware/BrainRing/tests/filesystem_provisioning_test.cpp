#include "../src/runtime/FilesystemProvisioning.h"
#include <array>
#include <cassert>
#include <cstring>
#include <iostream>
int main(){
 std::array<uint8_t,777> blocks;blocks.fill(0xff);
 unsigned calls=0, formats=0;bool readOk=true;
 auto consider=[&](bool encrypted){
  if(FilesystemProvisioning::erased(blocks.size(),encrypted,[&](std::size_t at,uint8_t *out,std::size_t count){
    ++calls;if(!readOk)return false;assert(at+count<=blocks.size());std::memcpy(out,blocks.data()+at,count);return true;
  }))++formats;
 };
 consider(false);assert(formats==1&&calls==4);
 blocks.front()=0; calls=0;consider(false);assert(formats==1&&calls==1);
 blocks.front()=0xff;blocks.back()=0;calls=0;consider(false);assert(formats==1&&calls==4);
 blocks.back()=0xff;readOk=false;calls=0;consider(false);assert(formats==1&&calls==1);
 calls=0;consider(true);assert(formats==1&&calls==0);
 assert(!FilesystemProvisioning::erased(0,false,[](std::size_t,uint8_t*,std::size_t){return true;}));
 std::cout<<"PASS preserve non-erased, unreadable and encrypted partitions; provision only proven erased\n";
}
