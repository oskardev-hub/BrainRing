package com.quizbuzzer.kolyademo;

/** Pure wireless-roster frame codec (no UI, no Android types): 20-byte frames, XOR checksum. */
final class WirelessProtocol {
  private WirelessProtocol() {}

  static boolean response(byte[] p) {
    if (p == null || p.length != 20 || ((p[0] & 255) != 0x6b && (p[0] & 255) != 0x6d && (p[0] & 255) != 0x72 && (p[0] & 255) != 0x6e) || p[1] != 4) return false;
    int sum = 0;
    for (byte b : p) sum ^= b & 255;
    return sum == 0 && ((p[2] & 255) < 128 || (p[2] & 255) == 255);
  }

  static byte[] packet(int kind, int slot, int role) {
    byte[] p = new byte[20];
    p[0] = 0x6a; p[1] = 4; p[2] = (byte) kind; p[3] = (byte) slot; p[4] = (byte) role;
    for (int i = 0; i < 19; i++) p[19] ^= p[i];
    return p;
  }
}
