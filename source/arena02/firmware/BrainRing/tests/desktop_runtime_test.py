from pathlib import Path
import subprocess
import tempfile


runtime = Path(__file__).resolve().parents[1] / "src/runtime"
desktop = (runtime / "DesktopWifi.cpp").read_text()
desktop = "\n".join(line for line in desktop.splitlines() if not line.startswith("#include"))

platform = r'''
#include "HostGesture.h"
#include "ClassicOperator.h"
#include <algorithm>
#include <array>
#include <atomic>
#include <cassert>
#include <cstdio>

constexpr int lock = 0;
constexpr int portMAX_DELAY = 0;
void xSemaphoreTake(int, int) {}
void xSemaphoreGive(int) {}
uint32_t clockMs = 100;
uint32_t millis() { return clockMs; }
uint32_t esp_random() { return 123; }
int constrain(int v, int lo, int hi) { return std::max(lo, std::min(v, hi)); }
struct IPAddress {
  uint32_t value;
  IPAddress(uint32_t v = 0) : value(v) {}
  explicit operator uint32_t() const { return value; }
  bool operator!=(IPAddress other) const { return value != other.value; }
  bool operator==(IPAddress other) const { return value == other.value; }
};
using Datagram = std::array<uint8_t, 64>;
Datagram request{}, response{};
bool requestPending = false;
struct WiFiUDP {
  bool begin(unsigned) { return true; }
  void stop() {}
  size_t parsePacket() { return requestPending ? request.size() : 0; }
  bool available() { return false; }
  int read() { return -1; }
  void read(uint8_t *data, size_t size) {
    assert(size == request.size());
    memcpy(data, request.data(), size);
    requestPending = false;
  }
  IPAddress remoteIP() { return IPAddress(42); }
  uint16_t remotePort() { return 48539; }
  void beginPacket(IPAddress, uint16_t) {}
  void write(const uint8_t *data, size_t size) {
    assert(size == response.size());
    // The periodic legacy status may follow the command reply in this loop.
    if (response[8] != ClassicOperator::Reply || data[8] == ClassicOperator::Reply)
      memcpy(response.data(), data, size);
  }
  void endPacket() {}
};
struct WifiMock {
  void macAddress(uint8_t *mac) { memset(mac, 0, 6); }
} WiFi;
namespace BrainRingRuntime {
struct Input {};
Input host;
HostGesture hostGesture;
ControllerCore core;
bool hold = false;
bool checkpointCurrent = true;
bool classicCheckpointCurrentLocked() { return checkpointCurrent; }
bool buttonUpdate = false;
bool routerTrafficAllowed() { return true; }
bool managedHeld() { return hold; }
bool suiteActive() { return hold || buttonUpdate; }
uint32_t managedSnapshotTime(uint32_t now) { return now; }
void managedStatus(uint8_t *data) { data[5] = 16; }
uint32_t managedCheckpointToken() { return 1; }
uint8_t managedDesktopCommand(uint8_t, uint32_t) { return 0; }
unsigned emitted = 0;
void event(uint8_t, bool, uint8_t, uint8_t) { ++emitted; }
}
'''

scenarios = r'''
using namespace BrainRingRuntime;

uint32_t sequence = 0;
Datagram frame(uint8_t op) {
  Datagram p{};
  memcpy(p.data(), "BRTST002", 8);
  p[8] = 1;
  p[9] = op;
  const uint32_t session = 7;
  ++sequence;
  memcpy(p.data() + 12, &sequence, 4);
  memcpy(p.data() + 16, &session, 4);
  return p;
}

uint8_t exchange(Datagram packet, uint8_t kind) {
  packet[63] = 0;
  for (unsigned i = 0; i < 63; ++i) packet[63] ^= packet[i];
  request = packet;
  response.fill(0);
  requestPending = true;
  desktopLoop(++clockMs);
  assert(!requestPending);
  if (!kind) {
    assert(response[8] != ClassicOperator::Reply);
    return 0;
  }
  assert(response[8] == kind);
  uint8_t checksum = 0;
  for (auto byte : response) checksum ^= byte;
  assert(!checksum);
  return response[10];
}

uint8_t send(uint8_t op, uint8_t value = 0) {
  auto packet = frame(op);
  packet[28] = value;
  packet[29] = 15;
  packet[30] = 30;
  packet[31] = 5;
  return exchange(packet, 2);
}

Datagram classicState() {
  auto p = frame(ClassicOperator::Read);
  p[31] = ClassicOperator::Version;
  assert(exchange(p, ClassicOperator::Reply) == 0);
  assert(response[9] == p[31] && response[11] == p[9]);
  assert(!memcmp(response.data() + 12, p.data() + 12, 8));
  return response;
}

Datagram command(const Datagram &snapshot, ClassicOperator::Action action) {
  auto p = frame(ClassicOperator::Command);
  memcpy(p.data() + 20, snapshot.data() + 24, 6);
  p[26] = snapshot[31];
  p[27] = snapshot[32];
  p[28] = uint8_t(action);
  p[29] = snapshot[30];
  p[31] = ClassicOperator::Version;
  memcpy(p.data() + 32, snapshot.data() + 20, 4);
  return p;
}

void androidVerdict(bool wrong, uint8_t token, uint16_t seq, bool expected) {
  uint8_t p[20] = {0x55, 4, uint8_t(wrong), 0, token, 3, 1};
  p[17] = uint8_t(seq);
  p[18] = uint8_t(seq >> 8);
  ControllerCore::checksum(p);
  assert(core.accept(p, sizeof(p), ++clockMs) == expected);
}

int main() {
  core.lamp.mode = true;
  core.question = 8;
  core.scores[0] = 42;
  const auto generation = core.generation;
  hold = true;

  assert(send(0) == 0 && !desktopActive());
  assert(send(8, 1) == 8);
  assert(!desktopActive() && core.lamp.mode && core.question == 8);
  assert(core.scores[0] == 42 && core.generation == generation);
  assert(send(11, 1) == 8);
  assert(!desktopActive() && core.scores[0] == 42);

  hold = false;
  assert(send(8, 1) == 0 && desktopActive() && !core.lamp.mode);
  assert(send(2) == 0 && core.press(0, ++clockMs) == 1);

  assert(desktopHost(true, 1200));
  assert(desktopHost(false, 1199));
  assert(send(0) == 0 && response[52] == 0);

  assert(desktopHost(true, 0xfffffff0u));
  assert(desktopHost(false, 0x00000020u));
  assert(send(0) == 0 && response[52] == 2 && response[53] == 3);
  puts("PASS desktop recovery guard and physical host timestamp rollover");

  using ClassicOperator::Action;
  using ClassicOperator::Reply;
  using ClassicOperator::Result;
  assert(send(9) == 0);
  assert(send(0) == 0 && !desktopActive());
  assert(core.setLampMode(false, ++clockMs));
  core.newGame(++clockMs, true);
  core.remoteEnabled = true;
  core.wrongPenalty = 1;
  core.answerSeconds = 5;
  core.waitSeconds = 30;

  const auto reading = classicState();
  const auto open = command(reading, Action::Open);
  assert(exchange(open, Reply) == uint8_t(Result::Accepted) && core.live.phase == 2);
  auto invalid = command(classicState(), Action::Correct);
  assert(exchange(invalid, Reply) == uint8_t(Result::Invalid));
  assert(core.press(0, ++clockMs) == 1);
  const auto answering = classicState();
  const auto correct = command(answering, Action::Correct);
  clockMs += 3000;
  classicState();
  clockMs += 2000;
  assert(core.tick(clockMs) == 5);
  checkpointCurrent = false;
  exchange(correct, 0);
  assert(!desktopActive() && core.scores[0] == 1 && core.question == 2);
  const auto eventCount = emitted;
  exchange(correct, 0);
  assert(emitted == eventCount && core.scores[0] == 1);
  checkpointCurrent = true;
  assert(exchange(correct, Reply) == uint8_t(Result::Accepted) && emitted == eventCount);
  auto altered = correct;
  altered[28] = uint8_t(Action::Wrong);
  assert(exchange(altered, Reply) == uint8_t(Result::Conflict) && emitted == eventCount);
  assert(exchange(open, Reply) == uint8_t(Result::OutOfOrder));
  androidVerdict(false, answering[30], 1, false);
  assert(core.scores[0] == 1);

  assert(exchange(command(classicState(), Action::Open), Reply) == 0);
  assert(core.press(0, ++clockMs) == 1);
  const auto pending = command(classicState(), Action::Correct);
  androidVerdict(true, pending[29], 2, true);
  assert(exchange(pending, Reply) == uint8_t(Result::Stale) && core.scores[0] == 0);
  assert(core.live.phase == 2);

  assert(core.press(1, ++clockMs) == 1);
  const auto scoped = classicState();
  auto wrongBoot = command(scoped, Action::Correct);
  wrongBoot[32] ^= 1;
  assert(exchange(wrongBoot, Reply) == uint8_t(Result::Stale) && core.scores[1] == 0);
  const auto duringHold = command(scoped, Action::Correct);
  hold = true;
  assert(exchange(duringHold, Reply) == uint8_t(Result::Unavailable));
  hold = false;
  assert(exchange(duringHold, Reply) == uint8_t(Result::Unavailable));
  buttonUpdate = true;
  assert(exchange(command(scoped, Action::Correct), Reply) == uint8_t(Result::Unavailable));
  buttonUpdate = false;
  assert(exchange(command(scoped, Action::Correct), Reply) == 0 && core.scores[1] == 1);

  const auto question = core.question;
  const auto revision = core.generation;
  clockMs += 5001;
  desktopLoop(clockMs);
  assert(!desktopActive() && core.generation == revision && core.question == question);
  assert(core.scores[0] == 0 && core.scores[1] == 1);
  puts("PASS classic UDP and Android ordering, lost ACK and altered retry, timeout, HOLD, disconnect");
}
'''

with tempfile.TemporaryDirectory() as directory:
    source = Path(directory) / "desktop_runtime.cpp"
    binary = Path(directory) / "desktop_runtime"
    source.write_text(platform + desktop + scenarios)
    subprocess.run(
        ["g++", "-std=c++11", "-O1", "-fsanitize=undefined", "-I" + str(runtime),
         str(source), "-o", str(binary)], check=True
    )
    subprocess.run([str(binary)], check=True)
