# Android (workstream D) — journal

Tree: `source/588-2160063/arena02/android`. Branch `claude/project-thread-nodrgo`.
Package id and signing identity unchanged. No release built or published.

## 2026-12-15

Owner decisions this round:
- No built-in games. The owner loads or makes their own game file.
- The laptop is the main host console (thread E); its second window goes on the projector.
  The phone is an optional remote. A web page inside the APK was rejected ("колхоз").

What changed:
- «Гра» tab, when a lamp is connected, asks «Що граємо сьогодні?»: «Гра з питаннями»
  (runs on the laptop, phone is the remote) or «Лише кнопки» (classic game, unchanged).
- Embedded web console removed (ArenaModernConsole, ArenaConsole, Operator* document/media
  helpers, operator-android-local.js). Replaced by `RemoteConsole`, a native host remote:
  question + answer only the host sees, phase panel with live timer, team score grid
  (tap to adjust), big «Вірно / Невірно», one primary action whose labels mirror the laptop console.
  It talks to the lamp scenario API `/arena/scenarios/api/v1/` (state poll every 0.7 s with
  `?rev=` cheap poll, commands with cid/boot/session/expectedRev for exactly-once).
- Sign-in without typing: the BLE-paired phone uses the lamp's pairing code; the token is kept
  per lamp address so a process restart does not ask again.
- Lamp network (thread B's hotspot, BLE ops 11/12): `LampHotspot` reads SSID/password,
  «Гра на ноутбуці» shows them; `LampWifiJoin` joins it per app (WifiNetworkSpecifier, API 29+).
  Lamp sockets are bound to the Wi‑Fi network whose subnet holds the lamp, so a phone with
  mobile data still reaches a lamp on an offline router (591 finding).
- After 8 s without the lamp the remote says why («лампа не відповідає», «телефон не бачить
  мережу лампи», …) and the notice retries on tap. The lamp address is never forgotten on reboot.
- Remembered lamp is retried every 10 s while the app is open (was 30 s); the status line says
  «Лампа поки не відповідає · продовжуємо шукати» instead of giving up.
- Remote redraws only when state changes (it rebuilt every 0.7 s: TalkBack lost focus and
  UI automation never saw the screen idle). Timer ticks once per second.
- Help (assets/help/uk.txt): built-in tournament chapter replaced by «Гра з питаннями».
- Device page: «Спробувати без лампи» on the connect screen; button sleep/rebind hints (thread C).

Checks (all in GitHub Actions, `.github/workflows/android-preview.yml`):
- Real APK build (throwaway key, not the production key) + emulator API 34 tour against the
  lamp simulator (`tools/lamp-sim`): `tools/ui_tour.json` loads `docs/arena/examples/quick-quiz.json`,
  opens a question, a team presses, host judges, score menu. Screenshots come out of the job log.
- This is simulator + emulator only. Not tested on a real lamp or phone yet.

Open:
- Test-signed APKs cannot install over the owner's 588 (production key is on the owner's server).
  Needs the owner's decision with thread A; nothing changed here.
- After PR 7 lands: `test-ui` classes for the deleted console must go; four known-failing JVM
  tests (BleResources428Test, MiniBlePixelCompatTest, MiniBlePixelTest, MiniBleRecoveryTest) are D's.
- Lamp hotspot needs firmware from PR 6; on 588 firmware the app hides it (op 11 NACK).

## 2026-12-15 (continuation, thread acyqk6)

- Emulator run on dd14208 is green: the APK builds, starts cold and every screen of the tour renders
  (crash from r4 is gone; the only logcat crash is the emulator's own systemui).
- Tour finding (not an app bug): the slow emulator spent ~35 s between «Відкрити прийом відповідей»
  and the button press, so the 20 s capture timer of quick-quiz ran out and the lamp correctly
  closed the question («Питання завершено»). The tour now loads `tools/tour-quiz.json`
  (same game, capture 255 s, answer 600 s) and presses right after opening.
- Score menu is closed with «Закрити» in the tour (Back was not processed in time on the emulator).
- From thread B: engine on claude/project-thread-g83yhs adds Misha's auction with `auction.judge:"each"`
  (per-team mark, then `entries.commit`). The phone remote has no per-team ✅/❌ for that yet;
  to do once that engine is merged.
- Merged main (PR 7 CI). Removed tests of code this branch deleted: OperatorTextDocumentTest,
  test-ui/ArenaModernConsoleTest, operator-bridge533.test.cjs and the browser check
  original_reconnect_e2e (it injected assets/operator-android-local.js, the WebView bridge).
- The 4 known-failing BLE model tests stay XFAIL in test/KNOWN-FAILING.txt (owner D). MiniBleRecoveryTest's
  gap (MiniBle stops after ~85 s) is covered in practice by the 10 s remembered-lamp retry while the app is open;
  needs a real-lamp power-cycle test.
- Real bug found by the tour: 588 lamps never answer `{"same":true}`, so the remote replaced its state
  and rebuilt the whole screen on every 0.7 s poll. The emulator slowed to ~50 s per step and
  UI automation never saw an idle screen (earlier "passing" taps used a stale dump). Now the state is
  compared without running countdowns (`left`); the screen redraws only on a real change.
  Expect lower CPU/battery on a real phone and stable TalkBack focus (not measured on hardware).
