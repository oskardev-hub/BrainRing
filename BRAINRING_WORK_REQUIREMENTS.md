# BrainRing Arena Work — baseline and requirements
Date: 2026-12-06

## Source and verification
- Control snapshot: local Stage 30 `47bcb8cda4b99886d6d0da5fc7f9cd0f70b10532`. Source tree `f903c1b66e2350f5931f0174a0274244705c69e6` matches GitHub source commit `efb0542668997ab1cb6105bc9dc6e1ca704a24c3`. GitHub main was `6ec165ca83756b7c03921c68d0d16578d8ed8d96`. GitHub tag `dev-stage-30` points to artifact commit `26b838344a70a5d260dad6520bf097b2cf3aa7ed`.
- Original checkout kept at `793dffb`. Existing untracked `network-ownership.patch` SHA-256 `6008cdc090ed8ffeb58543318f877a0f1f3ee9dd03430bf9b7414ad7bb3e94a1`. Work in detached `brainring-arena-work-20261206`.
- Stage 30 is a software-verified development candidate. Original server reports record both ESP32-S3 builds and the APK signature. Rechecked five existing build artifacts against the local checksums and GitHub asset digests. Stage 30 APP images differ from OTA 2160037. Keep the existing signed release identity bound to its original bytes.
- Local baseline logs in ignored `reports/work-p0/`. Reproduce from the control commit with `python3 tests/run_native.py`, `bash check-architecture.sh`, `bash check-session-repository.sh` and `bash check-session-activity.sh`. Android harness uses the existing server JDK, SDK and Robolectric cache. Native OTA suite: 22 + 38 + 15 scenarios; architecture smoke, repository JUnit (10), and activity lifecycle JUnit (1) passed.
- Original archive SHA-256 `4d3e215b5c23114fe7c0fde3265c6a5fc6be4859b4f3795e2d1ac73ad6398d66`. Extracted 44 files: 6 HTML documents, 2 PDFs, 8 videos and 28 images. Media kept private. `game.html` and `текст.html` have identical question data, different team-presentation flows including team videos in `game.html`. Both carry the scoreboard in a JS variable and exchange scores/history with `admin.html` over BroadcastChannel. `inrto.html` is a standalone intro. The two card templates and 4/16-page PDFs have distinct print layouts; both confirm the same four card effects and mentor card. Reviewed 11 frames sampled from the broadcast.
- Original on-screen rules specify losing repeat eligibility after a wrong answer and cards before a new round, through round 9. The Work master takes precedence for second-pass timing and the actual selected-team auction settlement. Original JS exposes a manual per-team plus/minus auction form and accepts raw numeric stakes. Neither that form nor the print templates resolve live bid ties or autovalidate spoken bids.
- Stage 30 includes Android, lamp and button projects. No Windows app exists in its tree. Identified an older server Electron project in `brainring-pixel8-ble-20261126/source/arena02/app` to evaluate for reuse. V5 client-owned/lease game decisions are superseded by the Work master. Trace claims for the remaining V5/V6 code before reusing it.

## Acceptance register
Status applies to the specified behaviour as a whole. Existing evidence may cover individual paths.

| ID | Source | Expected behaviour | Runtime path or integration gap | Test or evidence | Status |
| --- | --- | --- | --- | --- | --- |
| BASE-01 | Work §0, P0 | Reproduce Stage 30; preserve checkout and release identities | Git, release checksums, build and test scripts | Work P0 logs and GitHub digests | Software verified |
| INPUT-01 | Work P1, original rules | First valid press wins; false starts, ties by arrival order, contact wake, retries, and duplicate frames handled | ControllerCore, InputTimeline, RuntimeLoop, RadioProtocol, WirelessButtons | Native input/radio harnesses and bench timestamps | Partial software coverage |
| INPUT-02 | Work P1 | Physical host gestures resolve the correct question and tolerate stale edges and rollover | RuntimeLoop and HostGesture | hold_deadline and host_wiring in smoke; physical remote pending | Software verified |
| INPUT-03 | Work P1 and P8 | Rebinding, battery/run/sleep/charge, wired fallback and real RF timing | WirelessButtons and WirelessRuntime | Radio harness; benchmark and physical tests | Pending hardware |
| SESSION-01 | Work §1/P2 | Lamp owns session; clients have equal default authority; only explicit start/stop | ControllerCore, BleServer and opt-in classic UDP; legacy Arena client still exclusive | Native classic BLE/UDP ordering, reconnect and explicit entry; Arena clients pending | Partial |
| SESSION-02 | Work P2 | Revisioned, scoped commands; idempotency, lost ACK recovery, caps, snapshot/deltas | CommandIngress, ControllerProtocol, negotiated Android BLE, and classic UDP v1 | Classic verdict ordering, scoped Android GATT, last accepted PC command stored atomically with classic progress and recoverable after reboot; multi-client durable ledger and Arena deltas pending | Partial |
| SESSION-03 | Work P2/P8 | Disconnect autonomy; reboot recovery waits for host; atomic score journal and undo | ControllerCore, bounded classic score journal with compensating undo, BCP3, ManagedCheckpoint | Native BLE/UDP, score reasons and compensation, interrupted checkpoint and migration, private PC history and scoped Android history/undo; full Arena event log and physical Android integration pending | Partial |
| SESSION-04 | Work P2/P6 | Projector payload filters answers, hidden scores and private operator data | Independent BRPUB001 classic read-only projection in DesktopWifi and local HTTP browser projector; Arena disclosure missing | Native UDP tests and browser decoder vectors for hidden scores, two-page consistency, timer, final paging and maintenance; physical fullscreen/reconnect pending | Partial |
| RULE-01 | Work P3/§10; game/текст rules | Versioned generic scenarios with variable rosters, blocks vs rounds, configurable selection and timers | ControllerCore fixed classic rules; scenario integration absent | New/custom preset, full original and classic traces | Pending |
| RULE-02 | Work P3; game/текст data | Buzzer and clues, 30s/5s, two attempts, timeout leaves human verdict pending | Classic ControllerCore; no clue cascade runtime | Rollovers, wrong answers, new clue, no auto-verdict | Pending |
| RULE-03 | Work P3/§10 | Written closest/ties and exact-order, multi-award, editable result/time | Scenario runtime missing | Late and tied answers, partial edits | Pending |
| RULE-04 | Work P3/§10 | Auction stake, topic, bids, selected entry, timed answer and settlement only for selected team | Scenario runtime missing | Out-of-order/retry/tie/manual settlement | Pending |
| CARD-01 | Work P4; both print sets | One physical card by default; charge 300 once; public receipt with private identity until reveal; four effects | Scenario runtime missing | Retry, negative balance policy, interrupted resolution, effect expiry | Pending |
| CARD-02 | Work P4; game/текст, print | One free mentor use, 30s, original timing, final-round restrictions | Scenario runtime missing | Button and written timing, card interaction | Pending |
| SHOW-01 | Work P4/P6; original HTML and media | Intro, teams, breaks, audience, no captains, dice, prizes, final and arbitrary cues | Classic public browser page only; full Arena scene renderer missing | Per-screen match and end-to-end cues | Pending |
| ANDROID-01 | Work P5 | Full control, status, history, settings and reliable reconnect | MainActivity, SessionRepository, BLE transport | JUnit baseline and end-to-end controller trace | Partial |
| ANDROID-02 | Work P5 | Validated editor and draft apply, import/export, rehearsal and deferred verified media | Android feature missing | Offline edit, interrupted media, apply and reconnect | Pending |
| WINDOWS-01 | Work P6; both editions plus admin | Dual windows and screen routing; fully capable PC-only control with original visual language | Browser-first per ADR-09; classic public page integrated; private operator and editor pending | Windows/macOS/Linux browsers, two displays; exact workflow and screen captures | Pending |
| WINDOWS-02 | Work P6/P8 | Media cache/cues; no duplicate audio; graceful projector/media loss | Full media renderer and cue integration missing | Disconnect, reconnect and orphaned media | Pending |
| PRESET-01 | Work P7; archive | Both blocks, 40 questions, all visuals and differences, repeatable BIBLE ARENA preset | Original data verified in archive; import absent | 40-question trace and parity table | Pending |
| LEGACY-01 | Work §1/P8 | Preserve standalone light/classic, settings, sound, existing buttons and no-internet play | ControllerCore, LED/audio/Art-Net, radio and settings | Classic physical play, RF/Art-Net/WLED/MagicQ bench | Partial |
| UPDATE-01 | Work P8/P9 | Exact APK identity, signed atomic firmware updates without interruption and safe rollback | ManagedOta, release gate, Android update coordinator | Existing stage logs; device install, safe rollback, signed future build | Partial |
| RELEASE-01 | Work P9 | Reproducible full release, same APK identity, unique OTA sequence; main only | GitHub and release gate | Hardware clearance, install tests and release verification | Pending |

## Original source parity notes

| Source | Verified behaviour | Arena implementation requirement |
| --- | --- | --- |
| game.html and текст.html | Identical gameData with 10 categories of 4 questions and 12 question media references. Both files resolve their local media references. | Import all 40 questions, including clues, formatting, written questions and media identifiers. |
| game.html team presentation | Individual clips finish into team cards. | Preserve video plus team-card presentation and fallbacks. |
| текст.html team presentation | The reveal sequence advances through individual cards to a grid. | Preserve the alternate card-first sequence as a selectable presentation. |
| Both play views | Progressive clues, page switch, score columns, manual scoring, card shop, mentor display, dice, and endgame prize reveal. | Match these flows with lamp-owned state and an independent public projection. |
| admin.html | Live score/history overlay with exact score and delta commands over BroadcastChannel. | Keep all adjustments, record reasons and confirmation, and source data from private operator state. |
| inrto.html | Standalone introduction with verse changes. | Carry the intro into the media and scene cue path. |
| Card HTML and PDFs | Two distinct print layouts, four Arena Cards and separate mentor cards. | Keep the physical layouts and operator reveal. Keep play effects in the lamp. |
| Video samples | Operator and teams at the tables, stage screen and branded interval slides were observed in 11 sampled frames. | Reproduce those scene transitions. Timing and live scoring details require targeted review. |

The historical Electron client includes a scenario editor, import/export and UDP control. Its transport can write an entire score array back to the lamp. Stage 30 rejects BLE core commands while that client has control. The Work classic UDP extension can coexist with Android on the classic controller path. These paths require the shared controller command contract before the historical client can serve as a co-operator. The later local SHA 793dffb includes ArenaScenario.h with no production callers and Android show storage. The Work implementation will retain the tested Stage 30 roots and can reuse compatible domain logic after linking it to a production command path.

## Desktop platform scope amendment (2026-12-06)
The owner chose HTML/browser as the primary computer interface instead of mandatory Electron. See ARCHITECTURE.md ADR-09. WINDOWS-01/02 remain stable tracking IDs but now cover Windows, macOS and Linux browsers. The public classic projection is a first slice; do not mark either desktop requirement complete.

LAN scope: ADR-10 chooses the existing venue LAN, no normal game AP. The controller advertises brainring.local; Android provides the current public-screen URL from the BLE network status capability. Real venue discovery and browser/operator integration remain open.

OTA scope amendment: ADR-11 selects GitHub Releases as the future distribution authority. Common Android release asset transport prepared; active source remains the legacy origin because the repository is private and no public binary-only distribution repository has been authorized/provisioned. UPDATE-01 and RELEASE-01 remain incomplete; signed exact firmware and approved publication are mandatory.
