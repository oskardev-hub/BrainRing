package com.quizbuzzer.kolyademo;

import java.nio.charset.StandardCharsets;

/**
 * The lamp's own Wi‑Fi network ("BrainRing-XXXX", lamp at 192.168.4.1), read by
 * the Bluetooth owner. Contract: docs/arena/GAME-PACKAGE.md §5.
 *
 * Request: Wi‑Fi settings frame 0x66 0x04, op 11 with p[3] = part (0, 1 = name,
 * 2 = password); op 12 with p[3] = mode (0 off, 1 auto, 2 on).
 * Reply: 0x67 0x04 0x04, b[3] part, b[4] bit0 = network up, bits1-2 = mode,
 * b[5] full field length, b[6..17] up to 12 bytes (part 1 = bytes 12…).
 * Lamps before this feature reject op 11; then {@link #unsupported} is set and
 * the app never asks again during this connection.
 */
final class LampHotspot {
  static final String ADDRESS = "192.168.4.1";
  static final int OFF = 0, AUTO = 1, ON = 2;
  static final int OP_READ = 11, OP_MODE = 12;

  boolean known, up, unsupported;
  int mode = -1;
  String ssid = "", password = "";
  private final byte[] name = new byte[24];
  private int nameLength = -1, nameParts;
  long observedAt;

  static byte[][] readAll() {
    return new byte[][]{WifiSettings.packet(OP_READ, 0, 0), WifiSettings.packet(OP_READ, 1, 0), WifiSettings.packet(OP_READ, 2, 0)};
  }

  static byte[] setMode(int mode) {
    if (mode < OFF || mode > ON) throw new IllegalArgumentException("mode");
    return WifiSettings.packet(OP_MODE, mode, 0);
  }

  static boolean response(byte[] p) {
    return WifiSettings.response(p) && p[2] == 4;
  }

  /** Applies one reply part; returns true when what the user can see changed. */
  boolean update(byte[] p, long now) {
    if (!response(p)) return false;
    int part = p[3] & 255, length = p[5] & 255;
    if (part > 2 || length > 32) return false;
    boolean wasUp = up, wasKnown = known; int wasMode = mode; String wasSsid = ssid, wasPassword = password;
    up = (p[4] & 1) != 0;
    mode = (p[4] >> 1) & 3;
    known = true; unsupported = false; observedAt = now;
    int offset = part == 1 ? 12 : 0, n = Math.max(0, Math.min(12, length - offset));
    if (part < 2) {
      if (nameLength != length) { nameLength = length; nameParts = 0; }
      if (length <= name.length) {
        System.arraycopy(p, 6, name, offset, n);
        nameParts |= 1 << part;
        int needed = length > 12 ? 3 : 1;
        if ((nameParts & needed) == needed) ssid = new String(name, 0, length, StandardCharsets.UTF_8);
      }
    } else {
      password = new String(p, 6, Math.min(12, length), StandardCharsets.US_ASCII);
    }
    return wasUp != up || wasKnown != known || wasMode != mode || !wasSsid.equals(ssid) || !wasPassword.equals(password);
  }

  /** The phone can join: the network is up and both name and password are known. */
  boolean joinable() {
    return known && up && !ssid.isEmpty() && password.length() >= 8;
  }

  void reset() {
    known = up = unsupported = false; mode = -1; ssid = ""; password = ""; nameLength = -1; nameParts = 0; observedAt = 0;
  }
}
