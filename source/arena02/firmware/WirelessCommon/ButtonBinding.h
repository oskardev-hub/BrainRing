#pragma once
#include "PairingStore.h"
#include "Capacity.h"
namespace BrainRadio {
struct ButtonBinding {
 uint32_t color=0xffffff;bool valid=false;uint8_t id=255,channel=6,mac[6]={};
 template<class Store>bool load(Store &s){
  uint8_t p[20];uint32_t crc;
  if(s.getBytesLength("binding")!=20||s.getBytes("binding",p,20)!=20)return false;
  memcpy(&crc,p+16,4);
  if(p[0]!='B'||p[1]!='K'||(p[2]!=2&&p[2]!=3)||(p[3]>HOST_ROLE&&p[3]!=255)||p[4]<1||p[4]>13||!AutoPairing::valid(p+5)||crc!=recordCrc(p,16))return false;
  id=p[2]==2&&p[3]==4?HOST_ROLE:p[3];channel=p[4];color=(uint32_t(p[11])<<16)|(uint32_t(p[12])<<8)|p[13];memcpy(mac,p+5,6);valid=true;return true;
 }
 template<class Store>bool save(Store &s,const uint8_t *address,uint8_t role,uint8_t ch,uint32_t rgb=0xffffff){
  if(valid&&id==role&&channel==ch&&color==rgb&&!memcmp(mac,address,6))return true;
  uint8_t p[20]={uint8_t('B'),uint8_t('K'),3,role,ch},check[20];memcpy(p+5,address,6);p[11]=rgb>>16;p[12]=rgb>>8;p[13]=rgb;uint32_t crc=recordCrc(p,16);memcpy(p+16,&crc,4);
  if(s.putBytes("binding",p,20)!=20||s.getBytes("binding",check,20)!=20||memcmp(p,check,20))return false;
  valid=true;id=role;channel=ch;color=rgb;memcpy(mac,address,6);return true;
 }
};
}
