#pragma once
#include <stdint.h>
#include <string.h>

namespace LampReset {
constexpr uint8_t Operation=30;
inline bool confirmed(const uint8_t *payload, unsigned length, uint32_t nonce) {
  return length==8 && !memcmp(payload,&nonce,4) && !memcmp(payload+4,"BRFR",4);
}

// The marker is committed before the BLE receipt. Run before any clients open
// NVS or LittleFS. All steps may repeat after power loss, including formatting.
enum class State { Clean, Pending, Error };
template<class Store> bool resume(Store &store) {
  const State state=store.state();
  if(state!=State::Pending) return state==State::Clean;
  const char *const userData[]={
    "quizstrip","brconfig45","brsession1","brsession2","brgame1","brarena1",
    "brwifi367","brap","brartnet","brsound","braudio45","br-teams381",
    "br-radio375","bropr","br-pin"
  };
  for(const char *name:userData) if(!store.clear(name)) return false;
  // Preserve roster-rel, lamp OTA floor and TLS identity. LampPin::prepare
  // creates a new pending PIN and activate clears bonds before enabling BLE.
  return store.forgetNodes() && store.resetFiles() && store.finish();
}
}

#if defined(ARDUINO) && !defined(BR_NATIVE_LOCAL_FIXTURE)
#include <nvs.h>
#include <esp_littlefs.h>
namespace LampReset {
struct Flash {
  static constexpr const char *marker="br-reset";
  State state() {
    nvs_handle_t h;
    esp_err_t e=nvs_open(marker,NVS_READONLY,&h);
    if(e==ESP_ERR_NVS_NOT_FOUND) return State::Clean;
    if(e!=ESP_OK) return State::Error;
    uint8_t value=0;
    e=nvs_get_u8(h,"pending",&value);
    nvs_close(h);
    if(e==ESP_ERR_NVS_NOT_FOUND) return State::Clean;
    return e==ESP_OK && value==1 ? State::Pending : State::Error;
  }
  bool arm() {
    nvs_handle_t h;
    if(nvs_open(marker,NVS_READWRITE,&h)!=ESP_OK) return false;
    const bool ok=nvs_set_u8(h,"pending",1)==ESP_OK && nvs_commit(h)==ESP_OK;
    nvs_close(h);
    return ok && state()==State::Pending;
  }
  static bool eraseKey(nvs_handle_t h,const char *key) {
    const esp_err_t e=nvs_erase_key(h,key);
    return e==ESP_OK || e==ESP_ERR_NVS_NOT_FOUND;
  }
  bool clear(const char *name,bool nodes=false) {
    nvs_handle_t h;
    // Do not allocate an empty namespace when resetting an older device.
    const esp_err_t e=nvs_open(name,NVS_READONLY,&h);
    if(e==ESP_ERR_NVS_NOT_FOUND) return true;
    if(e!=ESP_OK) return false;
    nvs_close(h);
    if(nvs_open(name,NVS_READWRITE,&h)!=ESP_OK) return false;
    const bool erased=nodes ? eraseKey(h,"schema") && eraseKey(h,"pending")
                            : nvs_erase_all(h)==ESP_OK;
    const bool ok=erased && nvs_commit(h)==ESP_OK;
    nvs_close(h);
    return ok;
  }
  bool forgetNodes() { return clear("br-ota-nodes",true); }
  bool resetFiles() {
    // The partition called spiffs contains LittleFS. Web assets live in the app.
    return esp_littlefs_format("spiffs")==ESP_OK;
  }
  bool finish() { return clear(marker) && state()==State::Clean; }
};
}
#endif
