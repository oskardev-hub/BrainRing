# Firmware semantic review for candidate 533

Status: implementation and native verification completed for this workstream;
final integrated artifacts and resource gates are tracked by the integration owner.
Baseline: main `d75d2a2b2789486d589faf2b10bf6e8ef5bc42b1`.
Scope: production lamp runtime/adapters (excluding generated web pages),
WirelessButtons, WirelessCommon and meaningful firmware regressions.
No device flash, physical RF/GPIO validation or production OTA is implied.

## Requirements read

- `AGENTS.md` and `BRAINRING_WORK_REQUIREMENTS.md` (requirements and original-source parity notes).
- Handoff v2 `НАЧНИ_ОТСЮДА.md` and `ОТЧЁТ-CODEX-И-РЕШЕНИЯ.md` as historical process evidence, not newer instructions.
- `docs/tournament/531-ARCHITECTURE.md` and `532-FIRMWARE-OPTIONS.md` against the production paths.
- `docs/arena/SCENARIO_FORMAT.md` and the agreed `533-SCENARIO-CONTRACT.md` for
  the restored generic scenario runtime. Historical documents naming absent
  `ArenaEngine` sources were treated as requirements evidence, not working code.

## Source read, including comments

- Game and ingress: `ControllerCore.h`, `ControllerProtocol.h`, `ScoreJournal.h`,
  `ClassicOperator.h`, `CommandIngress.h`, `ArenaTournament.h`.
- Recovery and roster: `ClassicProgress.h`, `SessionProgress.h`, `SessionNvs.h`,
  `SettingsRuntime.cpp`, `TeamRuntime.cpp`, `TeamStore.cpp`, `OperatorWeb.cpp`.
- Physical intent/order: `HostGesture.h`, `InputTimeline.h`, `RoundInputGuard.h`,
  `ModeGate.h`, `FalseStartCue.h`.
- BLE/runtime/audio: `RuntimeLoop.cpp`, `RuntimeState.cpp`, `BleStartup.cpp`, `BleTransport.cpp`, `BleServer.cpp`, `AudioRuntime.cpp`, `SoundProtocol.h`, `SoundCueRouting.h`, `RuntimeEvents.cpp`, `MiniState.h`, `ScopedBle.h`, `SessionMode.h`, `DurableClassicReceipt.h`.
- Radio/roster: `WirelessRuntime.cpp`, `RadioProtocol.h`, `ButtonInputRuntime.h`, `ButtonRadioLane.h`, `AutoPairing.h`, `PairingStore.h`, `ButtonRoster.h`.
- Transport and input support: `BleOutbox.h`, `BlePeer.h`, `BlePressureRecovery.h`,
  `BleSessionLease.h`, `RuntimeEventDelivery.h`, `FeedbackCadence.h`,
  `StartupGate.h`, `ButtonBank.h`, `WiredPull.h`, `NativeHardware.h`.
- Networking and setup: `NetworkControl.cpp`, `DesktopWifi.cpp`,
  `RadioCoordinator.h`, `WifiConfig.h`, `WifiReason.h`, `RuntimeContext.h`,
  `RuntimeResources.cpp`, `RuntimeSetup.cpp`, `LampAccessPoint.h`.
- Persistence support: `SettingsRecord.h`, `SettingsFiles.h`,
  `SettingsJournal.h`, `SettingsNvs.h`, `SettingsReplicas.h`,
  `SettingsStorage.h`, `SettingsWork.h`, `TaskMemory.h`,
  `WirelessOptionsTransaction.h`.
- Web boundary and disclosure: `OperatorApi.h` parser/command/serialization
  paths, `BrowserAccess.h`, `PublicProjection.h`, `WebPublic.h`, `WebPublic.cpp`,
  adapters `ArenaHttp.h`, `ArenaHttps.h`, `ArenaHttps.cpp`, `ArenaTlsIdentity.h`,
  `ArenaTlsIdentity.cpp`, `Esp32Platform.cpp`, `ArenaPublicPage.h`.
- Generic scenario runtime: `ScenarioPackage.h`, `ScenarioEngine.h`,
  `ScenarioStore.h`, `ScenarioJournal.h`, `ScenarioCheckpoint.h`,
  `ScenarioService.h`, `ScenarioHostGesture.h`, `ScenarioRuntime.cpp`,
  `ScenarioHttp.h`, `ScenarioHttp.cpp`; the private/public question, ability,
  entry and board projections in `ScenarioProjection.h` were cross-checked
  against engine state. The complete projection review belongs to the web lane.
- Relevant existing regression assertions were checked before changing behavior.

This is the actual reading inventory for this lane, not a claim of sole review
of the entire repository. `533-ANDROID-REVIEW.md` separately records complete
WirelessButtons/WirelessCommon, managed OTA/checkpoint, SuiteUpdate, lighting,
Art-Net and audio reading and its production-loop fixes. The integration owner
reviewed new package/runtime/settings/HTTP wiring; generated assets and complete
web/desktop sources are recorded in `533-WEB-DESKTOP-REVIEW.md`. No third-party
WLED/ESP SDK reading is claimed as a complete first-party source audit.

## Reproduced and fixed

### F533-1: removed roster slots resurrected live game state

**User-visible behavior:** reduce the Classic roster, then grow it again without
reboot. A reintroduced slot keeps the removed team's score, attempts and
false-start exclusion. Doing the same after reboot produces a fresh zero score;
the live and recovered behavior disagree. Shrinking/removing the winning slot or
deactivating it on the final screen also leaves the reported winner stale.

**Change:** count changes discard gameplay state outside the retained roster,
prune stale queue/cue references and recompute the final winner. Names/colors
remain saved presets. A no-op count change preserves revision and Undo history.
Participation changes/removals update the final winner through the shared mask
refresh path.

**Evidence:** `roster_resize_test.cpp` reproduced the score/attempt failure before
the change and separately reproduced the stale final winner on removal. The
revised test passes with UBSan, including a real SessionProgress encode/decode
comparison and the normal 20-byte participation command.

### F533-2: Reading hold and all-blocked Open destroyed host intent

The baseline 3-second hold in Reading finished a game, making the next tap start
an empty game. Open with every team false-start blocked silently skipped the
question. Reading hold now retries the same question: score, journal and question
number remain; attempts, false-start exclusions and queue reset; the input epoch
advances. An all-blocked Open is rejected in Reading with `openError`.
Explicit scoped web `retry` and existing BLE long-reading command share this
transition. Exact retries cannot remove a new false start. Arena rejects Classic
Retry, preserving Guard rules. Existing bounce thresholds and explicit Finish
remain. `classic_retry_test.cpp` verifies physical, BLE, web, stale/duplicate,
first-question adjustments, Lamp hold, history and durable receipt paths.

### F533-3: web roster shrink bypassed radio binding admission

Web `a_teams` now uses the same runtime admission callback as BLE. Bound removed
roles or a pending pairing for a removed role produce `roster_conflict`; delayed
CLAIM packets cannot bind outside the current roster. The production
`wireless_options_runtime_test.py` reproduced the pending-pairing bug before the
fix. `roster_admission_test.cpp` checks the pure API callback, refusal atomicity
and command ordering. Public Arena now exposes actual `shopPrice` for the UI.

### F533-4: generic scenarios had no active firmware engine

Implemented a bounded Arduino-independent engine for buzzer, cascade, written,
numeric, auction, manual and information questions. Package, block and question
rules resolve before play. The engine owns capture/answer/writing/consult timers,
attempts, circles, queues, eligibility, scoring, question status and explicit
finish/close. Core remains the common score/roster and visual/input projection;
the runtime routes generic input/tick/host actions directly and does not run the
Classic state machine concurrently.

The trivially copyable `Game` is 10,960 bytes in the native build, below the
12 KiB bound, with a chronological tail of 192 forty-byte journal entries.
Manual verdicts remain required after answer expiry. Cascade advances preserve
the capture budget when requested, clear stale answers/queue and do not replace
capture time with answer time. Written/numeric settlement validates all teams
before any score changes; numeric ranking handles ties and finite extreme
values. Auction bids remain private before close and top-bid ties require an
explicit choice; amount/funds and scoring are rechecked at settlement.

Configured abilities support multiplier, shield, extra attempt, extra time,
consult, bonus and manual effects with inventory, cost and usage limits. Undo
reverses only effects whose dependencies remain safe. Replaying a question loads
its complete durable aggregate net; void/reset compensates every scoring pass,
including amounts wider than one int32 delta, without refunding unrelated
session purchases. These configured effects do not invent a fourth fixed
physical card in the retained legacy tournament.

`scenario_engine_test.cpp`: six UBSan groups cover real phase/input transitions,
queued presses, all-blocked capture, stale verdicts, timer/counter rollover,
cascade, all seven formats, atomic overflow rejection, ties, cards, consumed
effects, consult recovery, full replay compensation, bounded tail, roster and
rehearsal. Existing Classic settings restore when the generic session closes.

### F533-5: atomic scenario recovery and full history needed durable boundaries

Reviewed and corrected Service/Store/Journal against the combined checkpoint.
The immutable source snapshot and digest are bound to the active session;
editing a library package never changes a live game. Commands validate current
boot/session/revision and retain idempotent client receipts in the atomic
checkpoint. Confirmed replacement prepares a candidate without modifying the
old live game before admission. Interrupted source creation removes staging
files; upload chunks must retain their original device, tab, base revision,
byte offset and content identity.

The full journal is appended and read back before checkpoint commit. Recovery
truncates a speculative suffix to the saved sequence; corruption of committed
records is rejected. A separate observed revision prevents an already-saved
physical press from manufacturing a second revision on the next HTTP request
and falsely rejecting the host's fresh verdict. Frozen timers recover in an
explicit technical pause; zero remaining finite timers do not become unlimited.

Missing/corrupt source with an intact checkpoint and journal retains scores and
permits explicit finish/close. Damaged committed checkpoint/journal instead sets
`persist.recoveryFailed`, keeps the damaged records untouched and allows only
an explicit new session. This is distinct from ordinary missing-package state.
The integration owner also prevents fallback to an older 532 record when a new
combined record exists but is invalid. Independent NVS replication is bounded;
large combined snapshots continue using the two verified filesystem slots.

Rehearsal retains the active recovery log but is excluded from completed history
and cleaned up after close/replacement. Completed history is paginated and
exported in bounded chunks. Browser E2E reproduced two ArduinoJson ownership
bugs: list summaries referenced destroyed temporary input, and export parsed a
mutable summary buffer before streaming that now-modified buffer. Both parses
now use owning const input; tests parse every exported JSONL line and large
paginated summaries after temporary buffers have been destroyed.

`scenario_service_checkpoint_test.cpp`: six UBSan groups cover authorization,
stale/duplicate/conflicting intent, immutable source, replacement, upload cuts,
combined-checkpoint faults and independent replicas, speculative truncation,
timer/score/receipt recovery, full history/rehearsal, and recovery admission.

### F533-6: full 32-team × 300-question history exceeded the raw record budget

The unpublished generic log now has an explicit `BRJ2` versioned header and
21–36-byte records instead of raw fixed-size C++ entries. Each record preserves
delta, target sequence, question, team, kind, count, ability, flags and the
entry's defined UTF-8-safe reason prefix (at most 15 bytes). Sequence is implicit
in its position and included with session ID in CRC. The engine-only `aux`
field remains in the atomic Undo tail; full audit/net replay does not require it.

The limit is 12,000 entries; admission reserves two actual combined checkpoints
and refuses further play safely if storage is insufficient. New entries are
written/flushed as one batch. Cached offsets and chunked scans avoid quadratic
file I/O. A native capacity test writes maximum-size package and immutable
source, two real checkpoint slots, and 9,600 awards for 32 × 300. The log uses
201,616 bytes, takes 300 batch writes, retains the checkpoint reserve and scans
net totals in fewer than 100 reads. Every byte cut in a multi-entry tail and a
corrupt committed record are covered. This is simulated filesystem capacity,
not flash-wear or power-cut acceptance on a board.

### F533-7: generic host gestures needed the same intent boundaries as Classic

`ScenarioHostGesture.h` captures session, question, player, input round, phase,
revision and core generation at DOWN. A tap/hold survives only the precise
answer-expiry transition: same identity, false→true `answerExpired`, exactly one
revision and generation increment. Other changes invalidate the old gesture.
Normal accepted actions debounce for 250 ms. The longer existing 1,500 ms
successor guard applies after verdict/skip before the next question, while the
next queued team in the same question remains usable after normal debounce.

Reading hold has no hidden finish/restart. Answer and Open holds act once; their
release cannot become a new tap. `scenario_host_gesture_test.cpp` has four UBSan
groups for expiry, exact stale scopes, queued cadence, millis/revision rollover,
backdated release and one-shot holds. Only host-related sections of
`ScenarioRuntime.cpp` were changed in this subtask.

## Compatibility and concrete resource review

- A diff check confirmed `ControllerCore` and fixed `ArenaTournament` edits
  change methods/admission only: no fields moved/added. `ClassicProgress`,
  `SessionProgress` and `ManagedCheckpointLegacy` codecs remain unchanged.
  The integration owner runs the frozen migration gate for the reviewed ABI
  fingerprint mapping. Generic checkpoint is a separate explicit schema.
- Inspected real Xtensa ELF stack frames rather than assuming host stack sizes.
  Before the final scratch move: Async HTTP handler 416 bytes, `scenarioWeb`
  2,512, command request 688, package load 1,664, JSON deserialize 144 and up to
  20 parser levels × 48. The native HTTP task is configured to 8,192 bytes; SDK
  HTTPS default is 10,240. Moved history's 1 KiB line scratch to the existing
  task allocator because LTO inlined it into the common handler frame used by
  uploads/start as well. The final integrated Xtensa link confirms
  `scenarioWeb` is now 1,488 bytes (1,024 bytes smaller); command request remains
  688 bytes and package load remains 1,664 bytes. Final firmware link PASS:
  flash 1,765,721 / 1,769,472 bytes, raw BIN 1,766,192 bytes (3,280 bytes spare),
  RAM 119,268 bytes. These build figures do not replace hardware stack testing.
- No partition resizing, signature bypass, release key changes or reduction of
  supported gameplay formats was made by this lane.

## Verification

- UBSan `roster_resize_test`: PASS after two independently observed baseline failures.
- UBSan `classic_retry_test`, `roster_admission_test`: PASS.
- Production `wireless_options_runtime_test.py`: PASS, including stale CLAIM.
- Initial full host gate: 73/74 PASS. The sole failure was an intentional old
  Reading-hold-is-Finish assertion in `field_regressions_test.cpp`; updated to
  safe Retry and its standalone UBSan run passes all seven groups.
- UBSan generic engine: 6/6 groups PASS; generic host gesture: 4/4 groups PASS.
- UBSan Service/checkpoint/journal: 6/6 groups PASS, including complete JSONL
  parsing after the browser-discovered history fixes and the final scratch-only
  allocator change.
- Final integrated host gate: **80/80 PASS**. Frozen ABI migration gate:
  **18/18 PASS**, as reported by the integration owner after the final link.
- Final integration/resource gates, actual ELF/BIN sizes and current canonical
  web/Android assets are reported by the integration owner. A native simulator
  cannot establish RF coexistence, 128-button congestion, long cable noise,
  physical pairing/holds, regulator/strip power, real flash wear or OTA rollback
  on hardware. These remain explicit hardware acceptance work.
