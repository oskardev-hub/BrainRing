# Native Android–lamp–button integration fixture

`VirtualArenaUiTest` and `ArenaObserverTest` run the actual Android views against
one native lamp process and two native wireless button processes. The fixture
builds the current repository sources, including `ControllerCore`,
`ControllerProtocol`, `WirelessRuntime.cpp` and `WirelessButtons/src/main.cpp`.
There is no alternate game or radio model. The existing linked radio harness
provides reusable SDK seams; its normal self-test still runs when invoked as a
script.

## Build and verify

Run from the repository root with Python 3 and a C++17 `g++` compiler. Choose an
output directory outside the source tree:

```sh
python3 tools/build-native-ui-bridge.py /tmp/brainring-native-ui --ubsan
python3 tests/native_ui_bridge_test.py /tmp/brainring-native-ui
export BR_VIRTUAL_LAB=/tmp/brainring-native-ui
```

Run the Android UI suite with that environment. The two Java consumers resolve
`$BR_VIRTUAL_LAB/tests/lamp_bridge` and `$BR_VIRTUAL_LAB/tests/sender`. An absent
fixture is an explicit test failure. Keep the generated `.cpp` files, executables
and `native-ui-manifest.json` with the validation output, outside Git. The manifest
records compiler, sanitizer and hashes of the production entry-point sources.
Rebuild after changing firmware.

The standalone smoke test verifies real HELLO/ACK binding, contact debounce,
two-team queueing, duplicate DOWN rejection, wrong/correct verdicts, automatic
question advance and lack of duplicate scoring. It also checks that malformed
Core commands are rejected. All state assertions read production Core state;
no expected state or radio response is hardcoded into the adapters.

## Boundaries

The fixture replaces ESP32 SDK calls, peripherals, NVS and time with local
adapters. Pairing is seeded through the real roster and binding codecs, then the
production session handshake and packets run normally. A `PRESS` first lets the
real button loop send its normal idle heartbeat, as it would between user actions
on hardware, before changing the GPIO down and up. Current context comes from
actual lamp beacons. Per-device virtual clocks permit deterministic UI steps;
this fixture does not measure radio latency or simultaneous physical arbitration.

`WRITE` calls the production `ControllerCore::accept` and returns a minimal ACK
or NACK for that result. This checks Android command encoding and the game
transition, not the full NimBLE service or the durable ACK/persistence worker.
Those boundaries have separate production runtime tests. `READ` calls the real
Core snapshot/config codecs. Radio commands pass unchanged through the actual
receiver callback, poll, input timeline and Core press method; button packets
come from the actual `setup`/`loop` implementation.

The fixture does not validate RF propagation, actual GPIO wiring, batteries,
display/audio hardware, OTA signing or physical tournament readiness.
