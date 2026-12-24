"""Exercise the production HTTP snapshot adapter with a fake runtime mutex."""
from pathlib import Path
import subprocess
import tempfile

runtime = Path(__file__).resolve().parents[1] / "src/runtime"
adapter = (runtime / "WebPublic.cpp").read_text().replace('#include "RuntimeContext.h"', '')
platform = r'''
#include "WebPublic.h"
#include <cassert>
constexpr int pdTRUE = 1;
int lock = 1;
bool busy = false, held = false;
int xSemaphoreTake(int handle, int timeout) {
  assert(handle == 1 && timeout == 0 && !held);
  if (busy) return 0;
  held = true;
  return pdTRUE;
}
void xSemaphoreGive(int handle) { assert(handle == 1 && held); held = false; }
uint32_t esp_random() { return 42; }
uint32_t millis() { return 100; }
namespace BrainRingRuntime {
ControllerCore core;
bool desktop = false, maintenance = false, tournament = false, unreadable = false;
bool sessionRecoveryBlockedLocked() { assert(held); return unreadable; }
uint32_t managedSnapshotTime(uint32_t t) { assert(held); return t; }
bool desktopActive() { assert(held); return desktop; }
bool suiteActive() { assert(held); return maintenance; }
bool operatorArenaActive() { assert(held); return tournament; }
}
'''
scenarios = r'''
int main() {
  using namespace BrainRingRuntime;
  char frame[WebPublic::TextSize];
  memset(frame,'x',sizeof(frame));
  busy=true;
  assert(!arenaPublicWeb(frame) && frame[0]=='x' && !held);
  busy=false; lock=0;
  assert(!arenaPublicWeb(frame) && frame[0]=='x' && !held);
  lock=1; core.lamp.mode=false;
  core.scores[0]=9;
  const auto rev=core.generation;
  assert(arenaPublicWeb(frame) && !held);
  assert(frame[22]=='0' && frame[23]=='1');
  assert(strlen(frame)==256 && core.scores[0]==9 && core.generation==rev);
  desktop=true;
  assert(arenaPublicWeb(frame) && frame[22]=='0' && frame[23]=='0');
  desktop=false;maintenance=true;
  assert(arenaPublicWeb(frame) && frame[22]=='0' && frame[23]=='0');
  maintenance=false;core.lamp.mode=true;
  assert(arenaPublicWeb(frame) && frame[22]=='0' && frame[23]=='0');
  core.lamp.mode=false;core.finishGame(100);tournament=true;
  assert(arenaPublicWeb(frame) && frame[22]=='0' && frame[23]=='0');
  puts("PASS public HTTP runtime adapter: nonblocking lock, no game mutation, maintenance, lamp and Arena owner redaction");
}
'''
with tempfile.TemporaryDirectory() as directory:
    src = Path(directory) / "test.cpp"
    exe = Path(directory) / "test"
    src.write_text(platform + adapter + scenarios)
    subprocess.run(["g++", "-std=c++11", "-O2", "-I", str(runtime), str(src), "-o", str(exe)], check=True)
    subprocess.run([str(exe)], check=True)
