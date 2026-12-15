#include "RuntimeContext.h"

namespace BrainRingRuntime {
std::atomic<uint8_t> bleStartupState{0};

static void bleStartupTask(void *) {
  // Keep controller initialization away from
  // main setup/loop and local inputs; no runtime mutex is held here.
  quizLog("BLE init task started NimBLE 2.5.1");
  bool ok = setupBle();
  bleStartupState.store(ok ? 2 : 4);
  quizLog("BLE init task completed success=%u", unsigned(ok));
  vTaskDelete(nullptr);
}

void startBle() {
  uint8_t idle = 0;
  if (!bleStartupState.compare_exchange_strong(idle, 1))
    return;
  // Transient stack is freed when startup completes. Core 0 also hosts NimBLE;
  // the main loop remains on core 1. No core mutex is held across BLE startup.
  if (xTaskCreatePinnedToCore(bleStartupTask, "quizBleStart", 8192, nullptr,
                            tskIDLE_PRIORITY, nullptr, 0) != pdPASS) {
    bleStartupState.store(3);
    quizLog("BLE ERROR startup task allocation failed");
  }
}
} // namespace BrainRingRuntime
