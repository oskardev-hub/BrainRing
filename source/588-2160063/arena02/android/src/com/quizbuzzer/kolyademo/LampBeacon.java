package com.quizbuzzer.kolyademo;

/** Reads the connectionless status beacon from a raw advertisement (see firmware AdvBeacon.h). */
final class LampBeacon {
  static final int REQUEST = 1;
  static final int VERSION = 1;

  private LampBeacon() {}

  /** Returns the beacon flags, or -1 when the record has no valid BrainRing beacon. */
  static int flags(byte[] record) {
    if (record == null) return -1;
    int i = 0;
    while (i < record.length) {
      int len = record[i] & 255;
      if (len == 0 || i + 1 + len > record.length) return -1;
      // type 0xFF, company 0xFFFF, 'B','R', version, flags
      if (len >= 7 && (record[i + 1] & 255) == 0xFF && (record[i + 2] & 255) == 0xFF && (record[i + 3] & 255) == 0xFF
          && record[i + 4] == 'B' && record[i + 5] == 'R' && (record[i + 6] & 255) == VERSION)
        return record[i + 7] & 255;
      i += 1 + len;
    }
    return -1;
  }
}
