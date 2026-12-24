#include "../src/runtime/ScopedBle.h"
#include "../src/runtime/CommandIngress.h"
#include "../src/runtime/BleOutbox.h"
#include <cassert>
#include <cstdio>

static ControllerCore activeAttempt() {
  ControllerCore core;
  core.live.pin = 10;
  core.live.count = 2048;
  core.live.order = 1;
  core.live.speed = 63;
  core.live.brightness = 90;
  core.live.releaseMask = 9;
  core.question = 321;
  core.live.roundToken = 65;
  core.generation = 0xa7654320u;
  core.answerSeconds = 5;
  core.attemptLimit = 2;
  core.remoteEnabled = true;
  core.teamCount = ControllerCore::TEAMS;
  core.button(false, 90);
  assert(core.press(1, 100) == 1);
  assert(core.press(3, 110) == 0);
  assert(core.press(0, 120) == 0);
  return core;
}

static void verdict(uint8_t *p, const ControllerCore &core, uint16_t seq) {
  memset(p, 0, 20);
  p[0] = 0x55;
  p[1] = 4;
  p[4] = core.live.roundToken;
  p[5] = core.live.phase;
  p[6] = core.live.team;
  for (unsigned i = 0; i < 4; ++i) p[7 + i] = uint8_t(core.generation >> (i * 8));
  p[11] = uint8_t(core.question);
  p[12] = uint8_t(core.question >> 8);
  p[13] = 1;
  p[17] = uint8_t(seq);
  p[18] = uint8_t(seq >> 8);
  ControllerCore::checksum(p);
}

static void phoneSettingsLimits(){
  // The phone disconnects on a settings read outside its limits.
  ControllerCore c;c.waitSeconds=215;c.answerSeconds=600;uint8_t p[20],raw[20];
  ScopedBle::config(c,0x46,p,false);uint8_t sum=0;for(uint8_t b:p)sum^=b;
  assert(!sum&&p[14]==120&&p[15]==44&&p[16]==1&&c.waitSeconds==215);
  c.answerSeconds=2;ScopedBle::config(c,0x46,p,false);assert(p[15]==3&&!p[16]);
  c.waitSeconds=30;c.answerSeconds=0;ScopedBle::config(c,0x46,p,false);c.config(0x46,raw);assert(!memcmp(p,raw,20));
}
int main(int argc, char **argv) {
  phoneSettingsLimits();
  ControllerCore core = activeAttempt();
  uint8_t packet[20];
  if (argc == 2 && !strcmp(argv[1], "snapshot")) {
    ScopedBle::snapshot(core, packet, 400);
    for (uint8_t byte : packet) printf("%02x", byte);
    puts("");
    return 0;
  }
  if (argc == 2) {
    assert(strlen(argv[1]) == 40);
    for (unsigned i = 0; i < 20; ++i) {
      unsigned v;
      assert(sscanf(argv[1] + i * 2, "%2x", &v) == 1);
      packet[i] = uint8_t(v);
    }
    assert(core.accept(packet, sizeof(packet), 410));
    assert(core.scores[1] == 1 && core.question == 322);
    puts("PASS firmware accepts the verdict encoded by Android from its scoped snapshot");
    return 0;
  }

  // Same team, phase and round token can recur during a retry of one question.
  verdict(packet, core, 7);
  auto sameRound = core;
  sameRound.useQueue = false;
  sameRound.wrong(500);
  assert(sameRound.press(1, 600) == 1);
  assert(sameRound.question == core.question && sameRound.live.team == core.live.team &&
         sameRound.live.phase == core.live.phase && sameRound.generation != core.generation);
  assert(!sameRound.accept(packet, sizeof(packet), 650));
  assert(!sameRound.scores[1]);
  verdict(packet, sameRound, 8);
  assert(sameRound.accept(packet, sizeof(packet), 655) && sameRound.scores[1] == 1);

  verdict(packet, core, 9);
  auto laterQuestion = core;
  laterQuestion.question += 256;
  assert(!laterQuestion.accept(packet, sizeof(packet), 450));
  assert(laterQuestion.live.roundToken == core.live.roundToken);
  auto timedOut = core;
  assert(timedOut.tick(5100) == 5 && timedOut.accept(packet, sizeof(packet), 5101));
  assert(timedOut.scores[1] == 1);

  CommandIngress::ScopedReceipt receipt;
  CommandIngress::Frame frame;
  assert(CommandIngress::encode(frame, packet, sizeof(packet), 13));
  assert(!receipt.permits(frame, true, true));
  assert(!receipt.permits(frame, false, false));
  assert(receipt.permits(frame, true, false));
  receipt.remember(frame);
  assert(receipt.permits(frame, true, true));
  frame.packet[2] = 1;
  assert(!receipt.permits(frame, true, true));
  frame.packet[2] = 0;
  frame.epoch = 14;
  assert(!receipt.permits(frame, true, true));
  frame.packet[13] = 0;
  assert(!receipt.permits(frame, true, false) && receipt.permits(frame, false, false));

  BleOutbox outbox;
  ScopedBle::snapshot(core, packet, 400);
  assert(outbox.push(packet, sizeof(packet), 13));
  core.button(false, 401);
  ScopedBle::snapshot(core, packet, 402);
  assert(outbox.push(packet, sizeof(packet), 13));
  assert(outbox.count == 1 && !memcmp(outbox.items[0].bytes, packet, sizeof(packet)));
  puts("PASS scoped BLE rejects an earlier attempt and question, preserves expiry and deduplicates exact retries");
}
