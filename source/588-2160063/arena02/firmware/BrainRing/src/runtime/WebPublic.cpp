#include "RuntimeContext.h"
#include "WebPublic.h"
#include "OperatorWeb.h"

namespace BrainRingRuntime {
bool arenaPublicWeb(char *out) {
  // The asynchronous HTTP callback must not delay the game loop.
  if (!lock || xSemaphoreTake(lock, 0) != pdTRUE) return false;
  static uint32_t webBoot = esp_random() | 1;
  uint8_t frames[WebPublic::FrameSize];
  WebPublic::capture(frames, core, managedSnapshotTime(millis()), webBoot,
                     desktopActive() || suiteActive() || operatorArenaActive() ||
                     sessionRecoveryBlockedLocked()); // unreadable, not a 0:0 final
  xSemaphoreGive(lock);
  WebPublic::hex(frames, out);
  return true;
}
}
