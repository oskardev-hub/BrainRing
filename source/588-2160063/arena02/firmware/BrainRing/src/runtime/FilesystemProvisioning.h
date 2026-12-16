#pragma once
#include <cstddef>
#include <cstdint>
namespace FilesystemProvisioning {
// Erased NOR reads as all ones. A partial scan or read error is not evidence
// that it is safe to initialize a partition. Encrypted flash is ambiguous.
template <typename Read>
bool erased(std::size_t length, bool encrypted, Read read) {
  if (encrypted || !length) return false;
  uint8_t block[256];
  for (std::size_t at = 0; at < length;) {
    const std::size_t remain = length-at;
    const std::size_t count = remain < sizeof(block) ? remain : sizeof(block);
    if (!read(at, block, count)) return false;
    for (std::size_t i = 0; i < count; ++i) if (block[i] != 0xff) return false;
    at += count;
  }
  return true;
}
}
