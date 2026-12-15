#include "../src/runtime/SessionMode.h"
#include <cassert>
#include <cstdio>

int main() {
  ControllerCore core;
  core.lamp.mode = true;
  core.scores[0] = 9;
  const uint32_t idleGeneration = core.generation;

  SessionMode::connect(core);
  assert(core.lamp.mode && core.remoteEnabled && core.live.phase == 0);
  assert(core.generation == idleGeneration && core.scores[0] == 9);

  // The existing Android mode packet can explicitly leave light mode.
  uint8_t settings[20];
  core.config(0x48, settings);
  settings[2] = 0;
  settings[17] = 1;
  ControllerCore::checksum(settings);
  assert(core.accept(settings, sizeof(settings), 125) && !core.lamp.mode);
  core.beginQuiz(125);
  assert(core.scores[0] == 9);

  assert(core.button(false, 150) == 3 && core.press(2, 200) == 1);
  const uint32_t generation = core.generation;
  const uint32_t wonAt = core.wonAt;
  const uint16_t question = core.question;
  core.lostLink();
  assert(!core.remoteEnabled && core.live.phase == 3 && core.live.team == 3);

  SessionMode::connect(core);
  assert(core.live.phase == 3 && core.live.team == 3 && core.wonAt == wonAt);
  assert(core.question == question && core.generation == generation && core.remoteEnabled);

  core.button(false, 1100);
  assert(core.setLampMode(true, 1200));
  puts("PASS BLE subscription preserves light and active answer; explicit game entry and native lamp return");
}
