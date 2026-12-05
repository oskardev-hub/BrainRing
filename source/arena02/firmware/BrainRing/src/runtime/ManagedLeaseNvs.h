#pragma once
#include "ManagedLease.h"
#include <nvs.h>
// One atomic NVS blob; missing is distinct from corruption, type mismatch,
// or an unavailable NVS partition. No settings-replica fallback to older
// ownership: an older valid lease is not a valid recovery authority.
struct ManagedLeaseNvs {
 ManagedLease::Read read(uint8_t* data,size_t size){
  nvs_handle_t h;esp_err_t e=nvs_open("brshowlease",NVS_READONLY,&h);
  if(e==ESP_ERR_NVS_NOT_FOUND)return ManagedLease::Read::Missing;
  if(e!=ESP_OK)return ManagedLease::Read::Error;
  size_t actual=size;e=nvs_get_blob(h,"lease1",data,&actual);nvs_close(h);
  if(e==ESP_ERR_NVS_NOT_FOUND)return ManagedLease::Read::Missing;
  return e==ESP_OK&&actual==size?ManagedLease::Read::Valid:ManagedLease::Read::Error;
 }
 bool write(const uint8_t* data,size_t size){
  if(size!=ManagedLease::Record::Size)return false;
  nvs_handle_t h;esp_err_t e=nvs_open("brshowlease",NVS_READWRITE,&h);
  if(e!=ESP_OK)return false;
  e=nvs_set_blob(h,"lease1",data,size);
  if(e==ESP_OK)e=nvs_commit(h);
  nvs_close(h);return e==ESP_OK;
 }
};
