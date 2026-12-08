#pragma once
#include <Arduino.h>
#include "TaskMemory.h"

namespace ArenaTlsIdentity {
struct Identity {
  TaskMemory::Buffer bytes;
  size_t certSize=0, keySize=0;
  const uint8_t *certificate() const { return reinterpret_cast<const uint8_t *>(bytes.get()+4); }
  const uint8_t *privateKey() const { return certificate()+certSize; }
};
bool exists();
bool load(Identity &identity);
void pollUsb(bool idle);
}
