package com.quizbuzzer.kolyademo;

import java.io.ByteArrayOutputStream;

public class LampWatchTest {
  static void ok(boolean b, String m) { if (!b) throw new AssertionError(m); }

  /** Same layout the lamp advertises: flags, 128-bit service UUID, beacon (firmware AdvBeacon.h). */
  static byte[] payload(int flags, boolean beacon, int version) {
    ByteArrayOutputStream o = new ByteArrayOutputStream();
    o.write(2); o.write(1); o.write(6);
    o.write(17); o.write(7); for (int i = 0; i < 16; i++) o.write(i);
    if (beacon) { o.write(7); o.write(0xFF); o.write(0xFF); o.write(0xFF); o.write('B'); o.write('R'); o.write(version); o.write(flags); }
    return o.toByteArray();
  }

  public static void main(String[] a) {
    ok(payload(0, true, 1).length == 29, "payload fits one legacy advertisement with the 3+18 byte header");
    ok(LampBeacon.flags(payload(1, true, 1)) == 1, "request flag read");
    ok(LampBeacon.flags(payload(0, true, 1)) == 0, "idle beacon reads zero");
    ok(LampBeacon.flags(payload(1, false, 1)) == -1, "old lamp without a beacon is ignored");
    ok(LampBeacon.flags(payload(1, true, 2)) == -1, "unknown beacon version is ignored");
    ok(LampBeacon.flags(null) == -1 && LampBeacon.flags(new byte[0]) == -1, "empty record");
    byte[] truncated = payload(1, true, 1); truncated = java.util.Arrays.copyOf(truncated, truncated.length - 3);
    ok(LampBeacon.flags(truncated) == -1, "truncated structure is rejected without an exception");
    ok(LampBeacon.flags(new byte[]{5, (byte) 0xFF}) == -1, "overlong length is rejected");

    String lamp = "AA:BB:CC:DD:EE:FF";
    long t = 1_000_000L;
    ok(LampWatchPolicy.shouldNotify(1, lamp, lamp, true, false, true, t, 0), "known lamp with a request notifies");
    ok(LampWatchPolicy.shouldNotify(1, lamp.toLowerCase(), lamp, true, false, true, t, 0), "address case does not matter");
    ok(!LampWatchPolicy.shouldNotify(1, "11:22:33:44:55:66", lamp, true, false, true, t, 0), "a lamp never connected before stays silent");
    ok(!LampWatchPolicy.shouldNotify(1, lamp, lamp, false, false, true, t, 0), "user disconnected the lamp: no alerts");
    ok(!LampWatchPolicy.shouldNotify(1, lamp, "", true, false, true, t, 0), "nothing remembered");
    ok(!LampWatchPolicy.shouldNotify(0, lamp, lamp, true, false, true, t, 0), "no request, no alert");
    ok(!LampWatchPolicy.shouldNotify(-1, lamp, lamp, true, false, true, t, 0), "no beacon, no alert");
    ok(!LampWatchPolicy.shouldNotify(1, lamp, lamp, true, true, true, t, 0), "no alert while the app is on screen");
    ok(!LampWatchPolicy.shouldNotify(1, lamp, lamp, true, false, false, t, 0), "notifications disabled");
    ok(!LampWatchPolicy.shouldNotify(1, lamp, lamp, true, false, true, t, t - 1000), "repeat inside the request window is suppressed");
    ok(LampWatchPolicy.shouldNotify(1, lamp, lamp, true, false, true, t, t - LampWatchPolicy.COOLDOWN_MS), "alert again after the window");
    ok(LampWatchPolicy.shouldNotify(1, lamp, lamp, true, false, true, t, t + 5000), "clock moved back: do not stay silent forever");
    System.out.println("PASS lamp beacon parser, watch policy and 29-byte advertisement budget");
  }
}
