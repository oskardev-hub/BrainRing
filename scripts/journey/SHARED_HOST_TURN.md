# One turn, three screens

This test uses a synthetic Ukrainian two-question game. It never needs a real
lamp, phone, player names, game archive, hosted URL or release credentials.
Run from the repository root. Use one exact checkout for the simulator,
Web bundle and Android resources/tested sources. Use the normal offline
`android/run-ui-checks.py` setup for JDK, Android SDK 35, Robolectric native
graphics and cached test dependencies; have Python 3, Node, Playwright,
Chromium, C++17 and OpenSSL development files available. If needed, set
`NODE_PATH` for Playwright and `BR_CHROMIUM` for the executable. Point any
prebuilt Android resources at that checkout, not another version.

```sh
set -eu
unset BR_HOST_BASELINE
FW="$PWD/source/588-2160063/arena02/firmware/BrainRing"
OUT=$(mktemp -d)
g++ -std=c++17 -O1 -I"$FW/src/runtime" "$FW/tools/lamp-sim/lamp_sim.cpp" -lcrypto -o "$OUT/lamp"
scripts/journey/run_shared_host_turn.sh "$PWD" "$OUT/lamp" "$OUT"
echo "$OUT/shots"
```

For each run use a new output directory outside the checkout. The runner
stages Android and its test in a copy and starts two Chromium views against
one native C++ simulator. The optional last argument is the firmware directory
containing the matching web/arena assets. Android is a real native View tree
under Robolectric, not a physical device or Android system emulator.

Check for JUnit success, a single shared session with three distinct boots and
`shots/web-evidence.json`. The web host opens two cascade hints, the simulated
team buzzes with 300 points, then a simulated restart restores a technical
pause. Android resumes and awards 100. A second restart and a repeated
verdict must leave the score at 400. The browser resumes, deliberately
reveals the answer, then moves to the second question. At checkpoints the
public API and a separate projector DOM must not disclose the private note,
unused future hint or premature answer. The private stage label describes
the lamp's public state; it cannot certify a physical HDMI connection.

Compare the three screenshots with prefixes `02-before-reveal-technical` and
`03-after-android-verdict`. Also inspect the 320/360/390 px control captures.
`BR_HOST_BASELINE=1` is for old 605 comparison only: it relaxes the new UI
requirements and must not be used for acceptance. A simulated reboot verifies
the checkpoint, not flash durability or exact unsaved elapsed time. No radio,
physical buttons, phone or projector hardware are exercised.
