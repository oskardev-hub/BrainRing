#pragma once
#include <esp_ota_ops.h>
#include <stdint.h>
namespace BrainOta {
// Delay Arduino's automatic acceptance until the actual runtime has stayed up.
struct BootHealth {
 bool ready=false,timing=false;uint32_t since=0;
 bool pending()const{
  const esp_partition_t*p=esp_ota_get_running_partition();if(!p)return false;
  esp_ota_img_states_t state;
  return esp_ota_get_state_partition(p,&state)==ESP_OK&&state==ESP_OTA_IMG_PENDING_VERIFY;
 }
 void poll(bool healthy,uint32_t now){
  if(ready)return;
  if(!healthy){timing=false;return;}
  const esp_partition_t*p=esp_ota_get_running_partition();if(!p)return;
  esp_ota_img_states_t state;
  esp_err_t e=esp_ota_get_state_partition(p,&state);
  if(e==ESP_ERR_NOT_FOUND||(e==ESP_OK&&state!=ESP_OTA_IMG_PENDING_VERIFY)){ready=true;return;}
  if(e!=ESP_OK||state!=ESP_OTA_IMG_PENDING_VERIFY)return;
  if(!timing){timing=true;since=now;return;}
  if(uint32_t(now-since)<5000)return;
  if(esp_ota_mark_app_valid_cancel_rollback()==ESP_OK)ready=true;
 }
};
}
