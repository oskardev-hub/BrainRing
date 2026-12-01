#include "RuntimeContext.h"

// AI: acquire startup resources transactionally; a failed setup leaves no reserved GPIOs.
namespace BrainRingRuntime {
bool initializeResources() {
  const uint8_t pins[] = {0, QUIZ_HOST_PIN, 6, 7, 8, 9};
  for (uint8_t pin : pins)
    if (NativePins::isPinAllocated(pin))
      return false;
  lock = xSemaphoreCreateMutex();
  if (lock) eventQueue = xQueueCreate(32, sizeof(WireEvent));
  if (eventQueue) soundEventQueue = xQueueCreate(8, sizeof(uint8_t));
  if (soundEventQueue) commandQueue = xQueueCreate(CommandIngress::Capacity, sizeof(AudioRequest));
  size_t acquired = 0;
  if (commandQueue) {
    while (acquired < sizeof(pins) &&
           NativePins::allocatePin(pins[acquired], false, 0))
      acquired++;
    if (acquired == sizeof(pins)) return true;
  }
  while (acquired) NativePins::deallocatePin(pins[--acquired], 0);
  if (commandQueue) vQueueDelete(commandQueue);
  if (soundEventQueue) vQueueDelete(soundEventQueue);
  if (eventQueue) vQueueDelete(eventQueue);
  if (lock) vSemaphoreDelete(lock);
  commandQueue = soundEventQueue = eventQueue = nullptr;
  lock = nullptr;
  quizLog("ERROR low memory allocating runtime resources");
  return false;
}
} // namespace BrainRingRuntime
