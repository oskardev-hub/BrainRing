#include "RuntimeContext.h"
#include "BleOutbox.h"
#include "ScopedBle.h"
#if defined(USING_NIMBLE_ARDUINO_HEADERS)
#include "nimble/porting/nimble/include/os/os_mbuf.h"
#else
#include <os/os_mbuf.h>
#endif
// NimBLE 2.5.1 host ACL credit accounting (same pinned library as firmware).
extern "C" {
 extern uint16_t ble_hs_hci_avail_pkts;
 void ble_hs_lock(void);
 void ble_hs_unlock(void);
}
namespace BrainRingRuntime {
static unsigned aclCredits(){
 ble_hs_lock();unsigned n=ble_hs_hci_avail_pkts;ble_hs_unlock();return n;
}

std::atomic<uint32_t> bleNotifyIntervalMs{30};
std::atomic<bool> bleResetOutbox{false};
namespace {BleOutbox outbox;uint32_t lastEpoch=0,lastPressureLog=0;}
bool notifyFrame(const uint8_t*p,size_t n,uint32_t expectedEpoch){
 xSemaphoreTake(lock,portMAX_DELAY);
 bool online=connected&&statusSubscribed;uint32_t epoch=blePeer.epoch;
 const bool scope = scopedStatusSubscribed;
 xSemaphoreGive(lock);
 if(!online||!tx||(expectedEpoch!=UINT32_MAX&&epoch!=expectedEpoch))return false;
 if (p && n == 20 && (p[0] == 0x54 || p[0] == ScopedBle::Snapshot) &&
     (scope != (p[0] == ScopedBle::Snapshot))) return false;
 if(bleResetOutbox.exchange(false)||epoch!=lastEpoch){outbox.clear();lastEpoch=epoch;}
 return outbox.push(p,n,epoch);
}
void pumpNotifications(uint32_t now){
 xSemaphoreTake(lock,portMAX_DELAY);
 bool online=connected&&statusSubscribed;uint32_t epoch=blePeer.epoch;uint16_t handle=blePeer.owner;
 auto *target = scopedStatusSubscribed ? scopedTx : tx;
 xSemaphoreGive(lock);
 if(!online||!target){outbox.clear();return;}
 if(bleResetOutbox.exchange(false)||epoch!=lastEpoch){outbox.clear();lastEpoch=epoch;}
 outbox.pump(now,epoch,[&](const BleOutbox::Item &v){
  const int freeBlocks=os_msys_num_free();
  // Preserve the last few host buffers for ATT responses/control traffic.
  // Do not discard queued game events or acknowledgements.
  const unsigned credits=aclCredits();
  // notify() can return success while the host actually queues an ACL packet.
  // Never feed that queue when controller credits are exhausted; reserve
  // capacity for incoming ATT writes/reads and their responses.
  // credits==1 is the steady state on this controller: requiring >1 for ordinary
  // frames starved every status snapshot (only urgent ACKs were ever sent).
  const bool ok=freeBlocks>(v.urgent?2:4)&&credits>0u&&target->notify(v.bytes,size_t(v.size),handle);
  if(!ok&&(!lastPressureLog||uint32_t(now-lastPressureLog)>=3000)){
    lastPressureLog=now;
    Serial.printf("BR BLE PRESSURE msys=%d/%d credits=%u queue=%u heap=%u largest=%u ota=%u\n",
      freeBlocks,os_msys_count(),credits,outbox.count,
      unsigned(heap_caps_get_free_size(MALLOC_CAP_INTERNAL|MALLOC_CAP_8BIT)),
      unsigned(heap_caps_get_largest_free_block(MALLOC_CAP_INTERNAL|MALLOC_CAP_8BIT)),
      unsigned(managedLocalWifi()||managedButtonWifi()));
  }
  return ok;
 },bleNotifyIntervalMs.load());
}
}
