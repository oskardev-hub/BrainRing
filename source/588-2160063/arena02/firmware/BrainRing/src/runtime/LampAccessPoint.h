#pragma once
// The lamp's own Wi-Fi network for a hall without a router: the projector
// laptop, a TV and the host phone join "BrainRing-XXXX" and open
// http://192.168.4.1/ (same HTTP API as through a router).
//
// Pure decisions only; NetworkControl.cpp owns the radio. The mode is a
// one-time setting from the phone (BLE wifi request 12), stored on the lamp:
//  * off  (default after an update: behaviour of 2160063 is unchanged);
//  * on   hotspot always, next to the router connection if there is one;
//  * auto (recommended):
//  * no router configured                  -> start at the first idle moment;
//  * router configured but not online 20 s -> start, and stop retrying the
//    router until reboot or new router settings. A station join scans other
//    channels and would move the hotspot (and the ESP-NOW buttons) away
//    from its clients in the middle of a game;
//  * router online first                   -> no hotspot (the hall network is used).
// Once started, the hotspot stays up until reboot or new router settings, so
// the hall screen never loses its network during a game.
#include <stddef.h>
#include <stdint.h>
#include <stdio.h>
#include <string.h>

struct LampAccessPoint {
  static constexpr uint32_t RouterGraceMs = 20000;
  static constexpr uint8_t Channel = 6;      // ESP-NOW channel when no router is configured
  static constexpr uint8_t MaxClients = 4;   // phone + laptop + hall TV + spare
  static constexpr size_t SsidCapacity = 16, PasswordLength = 10;

  // "BrainRing-" + last two MAC bytes: stable, distinguishable between lamps.
  static void ssid(const uint8_t mac[6], char out[SsidCapacity]) {
    snprintf(out, SsidCapacity, "BrainRing-%02X%02X", mac[4], mac[5]);
  }
  // WPA2 needs >= 8 characters. Ten digits are easy to type on a TV remote.
  static bool validPassword(const char *s) {
    if (!s || strlen(s) != PasswordLength) return false;
    for (size_t i = 0; i < PasswordLength; ++i) if (s[i] < '0' || s[i] > '9') return false;
    return true;
  }
  static void makePassword(uint32_t a, uint32_t b, char out[PasswordLength + 1]) {
    uint64_t v = (uint64_t(a) << 32) | b;
    for (size_t i = 0; i < PasswordLength; ++i) { out[i] = char('0' + v % 10); v /= 10; }
    out[PasswordLength] = 0;
  }

  enum Mode : uint8_t { Off = 0, Auto = 1, On = 2 };
  struct Policy {
    uint8_t mode = Off;
    bool started = false;      // hotspot was brought up (sticky until reset())
    bool routerSeen = false;   // the router delivered an address before the hotspot
    uint32_t offlineSince = 0; // first tick without a router address
    bool timing = false;
    void reset() { const uint8_t keep = mode; *this = Policy(); mode = keep; }
    // Called every loop tick. Returns true when the hotspot should be up.
    bool wanted(bool routerConfigured, bool routerOnline, uint32_t now) {
      if (mode == Off) return false;
      if (started || mode == On) return true;
      if (routerOnline) { routerSeen = true; timing = false; return false; }
      if (!routerConfigured) return true;
      if (!timing) { timing = true; offlineSince = now; }
      // A router that was working and dropped mid-game reconnects by itself;
      // only a venue where it never appeared gets the hotspot.
      return !routerSeen && uint32_t(now - offlineSince) >= RouterGraceMs;
    }
    // While the hotspot is up, router association attempts are suspended.
    bool routerJoinAllowed() const { return !started || mode == On; }
  };
};
