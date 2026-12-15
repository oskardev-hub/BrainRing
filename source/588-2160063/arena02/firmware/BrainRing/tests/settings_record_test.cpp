#include "../src/runtime/SettingsRecord.h"
#include <cassert>
#include <cstdio>
#include <cstring>
int main() {
  ControllerCore source; source.live.pin = 10; source.live.count = 333;
  source.falseStartBlock = source.falseStartPoint = true; source.falseStartPenalty = 7;
  source.waitSeconds = 0; source.answerSeconds = 45; source.colors[2] = 0x123abc;
  strcpy(source.teamNames[1], "Blue team");
  uint8_t record[SettingsRecord::SIZE], changed[SettingsRecord::SIZE];
  SettingsRecord::encode(source, record);
  source.question = 35; source.scores[0] = 500; source.live.phase = 3;
  SettingsRecord::encode(source, changed);
  assert(memcmp(record, changed, sizeof(record)) == 0);
  ControllerCore restored;
  assert(SettingsRecord::decode(record, sizeof(record), restored));
  assert(restored.live.pin == 10 && restored.live.count == 333);
  assert(restored.question == 1 && restored.scores[0] == 0 && restored.live.phase == 0);
  assert(restored.falseStartBlock && restored.falseStartPoint && restored.falseStartPenalty == 7);
  assert(restored.colors[2] == 0x123abc && !strcmp(restored.teamNames[1], "Blue team"));
  assert(restored.answerSeconds == 45 && restored.waitSeconds == 0 && !restored.sequenceValid);
  for (size_t i = 0; i < sizeof(record); i++) {
    for (uint8_t bit = 1; bit; bit <<= 1) {
      memcpy(changed, record, sizeof(record)); changed[i] ^= bit;
      ControllerCore sentinel; sentinel.colors[0] = 0x887766;
      assert(!SettingsRecord::decode(changed, sizeof(changed), sentinel));
      assert(sentinel.colors[0] == 0x887766);
    }
    assert(!SettingsRecord::decode(record, i, restored));
  }
  // Even a CRC-correct but invalid name must leave the entire core intact.
  memcpy(changed, record, sizeof(record)); memset(changed + 88, 0xff, 97);
  uint32_t crc = SettingsRecord::crc(changed, sizeof(changed) - 4);
  for (int i = 0; i < 4; i++) changed[sizeof(changed) - 4 + i] = crc >> (8 * i);
  assert(!SettingsRecord::decode(changed, sizeof(changed), restored));
  assert(restored.colors[2] == 0x123abc);
  puts("PASS atomic settings: roundtrip, settings-only record, 3840 bit corruptions, truncated writes and transactional rejection");
}
