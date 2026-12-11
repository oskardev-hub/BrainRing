package com.quizbuzzer.kolyademo;

/** Pure decision for the background "computer asks for access" notification. */
final class LampWatchPolicy {
  /** The lamp keeps a request for 3 minutes; do not repeat the alert inside that window. */
  static final long COOLDOWN_MS = 180000L;

  private LampWatchPolicy() {}

  static boolean shouldNotify(int beaconFlags, String address, String rememberedAddress, boolean remembered,
      boolean appVisible, boolean notificationsAllowed, long now, long lastNotifiedAt) {
    if (beaconFlags < 0 || (beaconFlags & LampBeacon.REQUEST) == 0) return false;
    if (!remembered || address == null || rememberedAddress == null || !address.equalsIgnoreCase(rememberedAddress)) return false;
    if (appVisible || !notificationsAllowed) return false;
    return lastNotifiedAt == 0 || now - lastNotifiedAt >= COOLDOWN_MS || now < lastNotifiedAt;
  }
}
