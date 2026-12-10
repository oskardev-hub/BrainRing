#pragma once
#include "SettingsJournal.h"
#include "TaskMemory.h"

// The installed boards have a 20 KiB NVS partition shared with radio/config.
// Fixed-width name/category fields contain many zero bytes. Compress only the
// NVS replica; the logical CRC-protected journal and filesystem copy stay exact.
// No partition change, erase or deletion of pre-upgrade recovery data is needed.
template<class Backend> struct SessionNvs {
  Backend &backend;
  explicit SessionNvs(Backend &value) : backend(value) {}

  static size_t pack(const uint8_t *source, size_t size, uint8_t *out) {
    memcpy(out, "BCZ1", 4);
    SettingsJournal<1>::putNumber(out + 4, size);
    size_t pos = 0, written = 8;
    while (pos < size) {
      size_t zeros = 0;
      while (pos + zeros < size && !source[pos + zeros] && zeros < 127) ++zeros;
      if (zeros >= 3) { out[written++] = uint8_t(128 | zeros); pos += zeros; continue; }
      const size_t start = pos++;
      while (pos < size && pos - start < 127) {
        if (!source[pos] && pos + 2 < size && !source[pos + 1] && !source[pos + 2]) break;
        ++pos;
      }
      out[written++] = uint8_t(pos - start);
      memcpy(out + written, source + start, pos - start);
      written += pos - start;
    }
    return written;
  }

  static bool unpack(const uint8_t *source, size_t size, uint8_t *out, size_t expected) {
    if (size < 8 || memcmp(source, "BCZ1", 4) || SettingsJournal<1>::number(source + 4) != expected) return false;
    size_t at = 8, produced = 0;
    while (at < size) {
      const uint8_t token = source[at++];
      const size_t count = token & 127;
      if (!count || count > expected - produced) return false;
      if (token & 128) memset(out + produced, 0, count);
      else {
        if (count > size - at) return false;
        memcpy(out + produced, source + at, count); at += count;
      }
      produced += count;
    }
    return produced == expected;
  }

  bool read(int slot, uint8_t *data, size_t size) {
    const size_t stored = backend.readSize(slot);
    if (!stored || stored > size + (size + 126) / 127 + 8) return false;
    auto memory = TaskMemory::internalBuffer(stored);
    if (!memory) return false;
    auto *packed = reinterpret_cast<uint8_t *>(memory.get());
    if (!backend.read(slot, packed, stored)) return false;
    if (stored == size && memcmp(packed, "BRJ1", 4) == 0) {
      memcpy(data, packed, size); return true;
    }
    return unpack(packed, stored, data, size);
  }

  bool write(int slot, const uint8_t *data, size_t size) {
    // A zero run always saves space; otherwise at most one token per127 bytes.
    auto memory = TaskMemory::internalBuffer(size + (size + 126) / 127 + 8);
    if (!memory) return false;
    auto *packed = reinterpret_cast<uint8_t *>(memory.get());
    const size_t bytes = pack(data, size, packed);
    return bytes < size ? backend.write(slot, packed, bytes) : backend.write(slot, data, size);
  }
};
