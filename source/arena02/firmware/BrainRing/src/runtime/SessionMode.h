#pragma once
#include "ControllerCore.h"

// A BLE subscription grants remote control without changing the lamp or game mode.
struct SessionMode {
  static void connect(ControllerCore &core) {
    core.remoteEnabled = true;
  }
};
