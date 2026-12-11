# BrainRing V2 — acceptance matrix (2026-12-01, manual run)
All eight sections reopened; no section is VERIFIED. Previous Wi-Fi and OTA fixes are intermediate evidence. Baseline Android 498, firmware 2160036; no wire or durable schema changes yet.

| Block | State | Evidence / scope | Remaining acceptance criteria |
|---|---|---|---|
| Android | IN_PROGRESS | ControllerSnapshot, TransportEvents, SessionRepository migration | Service lifetime and background ownership; safe Activity recreation under all phases including active OTA; app-level state store, typed intents, render-only screens; recover history and roster; integrate with updater; run full actual APK and lifecycle tests; separate audit |
| Controller | IN_PROGRESS | NetworkControl ownership regression | Audit every core writer; single-writer event ingress, timing, bounded queues; independent audio, lighting, flash; preserve game and wire compatibility; full firmware build + load/fault tests; audit |
| OTA | IN_PROGRESS | UpdatePhase, UpdateLane, OperationEpoch; policy tests | Unify APK, lamp, button orchestration; durable operation journal and exclusive owner; recover commit/boot and unknown outcome; migrate UI and retire legacy paths; full integration and signed build checks; audit |
| Radio | IN_PROGRESS | NetworkControl single config owner | Distinguish RF and router association, coordinate BLE, ESP-NOW channels and Wi-Fi OTA; explicit leases/recovery and power policy; coexistence tests + hardware limits; audit |
| Button | IN_PROGRESS | Baseline tests only | Audit main.cpp; state machines for input, radio, power/charge, indicators, OTA; integrate actual runtime, wake/power and concurrent OTA tests; full firmware build; audit |
| Protocol | IN_PROGRESS | Baseline CRC/session tests only | Inventory contracts; typed version and capability negotiation; authenticated pairing and anti-replay without insecure downgrade; cross-language and old/new compatibility; audit |
| Lab | IN_PROGRESS | check-architecture.sh smoke; prior native/virtual lab | Canonical test harness using actual components together, deterministic clocks and fault traces; compare baseline/candidate, binary/Android integration and limits; audit |
| Release | IN_PROGRESS | Published baseline untouched | Canonical revision and reproducible build artifacts, gate/signature validation, archive/OTA atomicity and recovery, authorized publish dry run; audit |

## Android subtask plan
- A1 audit construction/close and listener lifetime: MainActivity owns MiniBle in baseline; ConnectionService only notification; AppInstaller, LocalWifiUpdater, ManagedUpdateScreen still UI-bound.
- A2 migrate actual construction/retirement to process repository, explicit lease and safe bounded handoff. This run implements only quiescent configuration recreation; rehydrate from controller before commands. No claim of full lifecycle independence.
- A3 independent service lease + app-owned state and event journal (no loss while UI absent), ownership of reconnect timers and commands; remove Activity-based transport ownership including failure paths. Handle local rehearsal separately.
- A4 move OTA job ownership and UI projection; process death / Activity replacement / user detach tests; eliminate static Activity-keyed maps.
- A5 migrate presentation and typed intents, settings, game and device workflows; compare full test/build evidence; independent verification on another run.

Next: A2 test actual lifecycle handoff; A3 persistent state/reconnect and service ownership. If a live game event arrives while no UI subscriber, current handoff does not preserve history; full event journal remains open. Normal destruction and active OTA still close existing session intentionally. Hardware, full firmware and APK packaging not confirmed.

## Manual run 01 evidence
- Reopened all eight blocks, 0 verified. A2 implementation: `SessionRepository.java` now constructs and retires MiniBle; `MainActivity.java` uses an explicit UI lease rather than new/close; `TransportEvents.java` allows subscriber replacement. During a quiescent configuration handoff the existing GATT is retained for at most 15 seconds, followed by fresh settings hydration. Busy/OTA sessions and normal destruction intentionally retain legacy close behavior pending A3/A4.
- `reports/v2-manual-run-01-smoke.log`: native selected regression suite + all Java source compilation passed.
- `reports/v2-session-robolectric.log`: 3/3 tests of actual repository code using Android 35 Robolectric GATT shadow (overlapping owners, safe handoff with same client, unsafe handoff rejection and timeout cleanup). Reproduce with `check-session-repository.sh`. This does not demonstrate a full Activity recreation, real radio, or an APK build.
- Next run: independent review of A2; integrate Activity recreation and rehydration tests, then extend service lifetime/state journal. Explicitly audit loss of transient hardware history during a subscriber gap, repeated resumes and UI-dependent OTA callbacks. Do not mark Android VERIFIED.

## Manual run 02 — lifecycle ownership and integration (2026-12-01)
A2 independently re-audited; expanded into A3 partial. Android remains IN_PROGRESS, 0/8 architectural gates VERIFIED.
- Actual runtime changes: SessionRepository, ConnectionService, MainActivity, TransportEvents, MiniBle, BleRecovery, BleGattCallbacks, new ControllerHardwareEvent. Unique transport generation and permanent retirement isolate late callbacks. Foreground service claims a transport-specific lease; healthy quiescent session may survive non-finishing Activity destruction while the service owns it, or for 15 seconds without service. Explicit finish closes GATT; service stop returns to bounded handoff. No new background connection or scan. Known-controller reconnect policy and timer now reside in repository, still invoked by UI ticker and gated on local/OTA/scan state.
- Bounded 150-entry in-memory UI-gap event journal, captures observed phase, drains exactly once only after actual settings hydration. Historical replay appends history, does not score or trigger live transient penalties; marks overflow or session-reset losses. No persistent journal or authoritative round history on process death yet; historical round unwrapping ambiguous over large gaps and current roster can differ. While existing Activity is merely paused it still owns its projection. SessionReset discards old session gap records rather than replaying across connections.
- Evidence: reports/v2-run-02-smoke-final.log PASS native suite and all Java compilation; reports/v2-run-02-session-final.log 6/6 API35 Robolectric repository tests; reports/v2-run-02-activity-regression.log 9/9 API35 actual Activity tests, including new SessionActivityLifecycleTest using GATT shadow and real characteristic callbacks to confirm same-client reattachment, fresh rules hydration, game-history replay, explicit finish cleanup. Reproduce using check-session-repository.sh and check-session-activity.sh com.quizbuzzer.kolyademo.SessionActivityLifecycleTest com.quizbuzzer.kolyademo.ActivitySmokeTest. UI test resource APK reused from Android 498, resources unchanged; Robolectric emitted Invalid ID diagnostics but tests passed. No complete APK/BIN packaging, signatures, physical radio or OTA integration verified. No release publication.
- Next: review A3 service-loss and actual foreground-service lifecycle (current service ownership test directly calls lease API; Android service start/stop delivery not yet proven), user detach, event chronology/persistence and reconnect clock independent of UI. Migrate app-owned controller projection and command dispatch, then OTA lifecycle ownership. Busy/active OTA still deliberately uses legacy teardown. Other seven gates retain previous status. Ended this manual session after completing connected lifecycle/event slice and regression tests; do not interpret as Android completion.

## Manual run 03 — domain reducer, command admission, process persistence (2026-12-01)
Android remains IN_PROGRESS, 0/8 architectural gates VERIFIED. A3 expanded; not a full immutable-state migration.
- ControllerSettingsReducer now executes actual decoding of controller rules, effects, colors, lamp settings, names, profiles and scores without Activity/prefs/views. ControllerEvents validates/dispatches and retains presentation/persistence effects; wireless/Wi-Fi/ArtNet/audio/extended roster paths remain legacy. Reducer mutates legacy Game/Led/Light model until complete projection migration.
- TransportEvents retains immutable latest ControllerSnapshot per transport and clears it on reset/retirement. MainActivity consumes this snapshot through the lease; SessionRepository.gameCommand admits/rejects commands using lease, mode and current snapshot. QuizGameScreen and team long press route through it; wire packet encoding and transport ACK/retry remain existing verified path. Other commands/configuration paths still need migration. Legacy game-mode fallback is preserved where no snapshot is available; admission is not proof of controller acceptance.
- GamePersistence owns one ordered GameRepository writer per process and persistence domain (demo/rehearsal), leases reject retired screen saves, restore reads through the same queue as pending saves. Existing format/backup semantics preserved. MainActivity no longer constructs/closes writers; release drops failure callback. Old direct-writer test adjusted to use supported flush. Current restore and synchronous saves wait on the queue, and mutable UI Game still remains; move to asynchronous state projection in next stage.
- Evidence: reports/v2-run-03-domain-regression.log 39/39 API35 Robolectric tests (ControllerDomainTest, SessionActivityLifecycleTest, ActivitySmokeTest, FullAuditRegressionTest, ReworkSessionTest, AuditBoundaryTest); reports/v2-run-03-session-final.log 6/6 repository tests; reports/v2-run-03-smoke-final.log passed selected native regressions and full Java compilation. Reproduce via check-session-activity.sh with these six class names, check-session-repository.sh, check-architecture.sh. Resource-only baseline APK reused; no new packaged APK or physical RF/OTA verification. No release.
- Next: review independent process state projection, migrate TeamExtension roster/queue and settings commands, move periodic recovery scheduling and actual background service lifecycle to repository; replace remaining Activity-owned OTA jobs. Verify full builds, API-level variants, and fault injection before release. Ended after completing coherent inbound-state/command/persistence slice and automated regression suite; other gates untouched.

## Manual run 04 — roster, command ownership and recovery scheduling (2026-12-01)
Android A3 IN_PROGRESS; no architectural gate marked VERIFIED. Implemented another connected slice on the actual runtime path:
- TeamRosterState is now owned by TransportEvents per physical transport, not Activity. Validates extended rows, queue bounds, name fragment length/offset and session resets. Accumulates at most one deferred name and row per team during UI gap; on hydration drains rows before names, avoids replaying old-round rows and preserves fresh base-four scores/read names. TeamExtension is only a compatibility projection adapter. Legacy protocol lacks full revisions; deferred extended-team telemetry may still be older than later live updates; controller retransmissions remain authoritative.
- SessionRepository owns pending team-removal transaction, generation guard and confirmation; TeamScreen no longer stores pending index/count/address. Normal team/name/settings requests from game/settings/team/effect screens pass through current UI lease, not direct MiniBle state calls. Legacy mutation of screen Game and ACK/protocol paths remain; confirmation uses count/generation, not a wire-level transaction ID. Late/lost removal ACK remains a reconciliation concern.
- Recovery timer now runs in the repository on its own Handler (1s poll), UI supplies permission based on current foreground/local/OTA/scan state. Stops on pause/release/retire; no new background scanning or reconnect authorized. Existing UI supplies flags during ticker for compatibility, so complete independent service policy is still pending.
- Test evidence: reports/v2-run-04-roster-final.log 49/49 API35 Robolectric cases across eight classes, including TeamRosterStateTest, real Activity/GATT hydration with team 32 name/score and history, confirmed deletion UI, storage and prior regressions. First extended run 45/49; failures were legacy chrome-padding expectation (498 already uses root margins, source compared) and unclosed Activity fixtures causing stale receiver registration. Updated fixture teardown and geometric assertion, not production UI behavior. reports/v2-run-04-smoke-final.log passed Java compilation + native regressions; reports/v2-run-04-session-final.log 6/6 session tests. Reproduce via check-session-activity.sh with TeamRosterStateTest TeamRemovalAndSystemBars398Test ControllerDomainTest SessionActivityLifecycleTest ActivitySmokeTest FullAuditRegressionTest ReworkSessionTest AuditBoundaryTest (fully qualified), check-architecture.sh and check-session-repository.sh. Resources reused from 498; no packaged APK/BIN, physical test, release or full OTA verification.
- Next: actual foreground-service start/stop delivery and recovery permission tests; app-owned controller projection and transport configuration/OTA state (not just adapter); unify command outcomes and recovery. Review gap telemetry versioning and late roster confirmation. Continue other unfinished gates; do not mark Android complete.

## Manual run 05 — process-owned APK update transaction (2026-12-01)
Android A4 started; OTA IN_PROGRESS; no architectural gate VERIFIED.
- AppInstaller now runs actual HTTPS download and cache verification using application Context, independent process main Handler, immutable ApkUpdateJob.State and per-operation/phase validation. Removed static running/pending/permission flags and caller-specific listeners; MainActivity observes state, ManualUpdatePlan/OtaNotice/SoftwareUpdateScreen consume the same transaction. Worker progress and completion no longer capture Activity or use its handler. READY/VERIFY/VERIFIED/PERMISSION/HANDED_OFF/FAILED transitions explicit; duplicate starts and late callbacks rejected. Existing HTTPS restrictions, max size/deadline, SHA, package/version and signer equality validation kept. Cache journal is restored on launch and verified off UI thread before standard Android installer; permission uses Activity result and current owner, no automatic install or bypass. Handoff is not success; ManualUpdatePlan still checks installed version.
- UpdateLane distinguishes firmware work from APK job. ConnectionService may continue for an APK worker after UI/BLE owner teardown; APK-only worker stops its foreground service when idle and no live BLE/OTA transport. MainActivity can retain quiescent BLE during non-finishing Activity recreation for APK-only/APP_WAIT cases. Actual Android foreground service process priority and package installation success not demonstrated by this lab; interrupted HTTP download on process death is not resumed byte-for-byte. Verified cache metadata persists until handing off, not a general durable multi-target job journal.
- Evidence: reports/v2-run-05-apk-lifecycle.log 4/4 focused Robolectric tests (operation transitions, actual stale-version worker failure across Activity replacement, cache corruption, denied install permission); reports/v2-run-05-full-regression.log 130/130 API35 tests across 15 classes (including OTA fault, checkpoint recovery, managed OTA, software update UI, catalog, previous Android regressions). Resource APK from 498 unchanged. No real HTTPS success or physical installation tested; no package/firmware build or signature of candidate produced. reports/v2-run-05-smoke-final.log selected native/Java smoke PASS; reports/v2-run-05-session-final.log 6/6.
- Remaining: independent review APK worker/service and successful signed APK handoff/cancellation/process-death behavior; move LocalWifiUpdater, ManagedUpdateScreen and ManualUpdatePlan ownership off Activity to durable common orchestrator; retain controller-specific checkpoint recovery and safe activation. Other architecture gates remain open. No production publication. Stopped this cycle after APK lifecycle slice and broad regression tests; next hourly task should continue unfinished architecture.

## Manual run 06 — unified update admission and cleanup (2026-12-01)
OTA and Android A4 remain IN_PROGRESS. No architecture gate VERIFIED.
- UpdateCoordinator now grants a single process-wide capability for APK, lamp staging, button staging, managed activation/recovery, signed upload and legacy upload. Removed four Activity-keyed mutable registries; UI reads the current typed owner. Claim rejects conflicting jobs and retired Activities; release is capability-specific and cannot clear a successor. APK claims across download, restore, verify and handoff; BLE acquisition blocks during APK job. Existing ATT ownership still serializes lower-level transfers and manual-plan probes.
- Firmware runners still retain their Activity and are cancelled/cleaned on destruction; no claim of independent firmware OTA lifetime. Managed activation close explicitly releases its operation synchronously on teardown; local transfer captures the requested button release and uses application context for bundle lookup. Destroyed local UI reports interruption rather than success and does not issue new cancellation commands on retiring BLE. A prepared controller must still be reconciled before retry; manual-plan and firmware checkpoint policy remain intact.
- Evidence: reports/v2-run-06-ota-regression.log 84/84 API35 tests across eight OTA-related classes; UpdateCoordinatorTest covers all 36 conflicting kind pairs, stale release, stage vs APK/activation, actual screen destruction/replacement. An older test fixture intentionally ran simultaneous activation/staging; it now closes activation first to match the exclusive slot. Native/Java smoke and BLE repository tests in reports/v2-run-06-smoke-final.log and reports/v2-run-06-session-final.log. No new APK/BIN build, physical install or release. Resources from 498 reused.
- Remaining: persistent operation journal and controller-side reconciliation, actual worker/service ownership for local Wi-Fi transfer/activation, manual-plan transaction across restart, button completion verification, successful signed APK integration. Need review cancellation cleanup and old in-flight ATT callbacks, address/version binding across reconnect. Next cycle should continue these or another open architecture block. Coordinator is admission layer, not complete OTA orchestrator.

## Manual run 07 — durable OTA command journal and read-only button reconciliation (2026-12-01)
OTA and Android A4 remain IN_PROGRESS; no full architectural gate VERIFIED.
- OtaCommandJournal stores the latest critical activation/button-start record per controller and operation kind in private SharedPreferences. A UUID, target release, selected button identity, submitted-unknown phase and observed status are persisted; synchronous write-ahead success is required before the actual commit/start commands. Exact ID guards acknowledgments; accepted is distinct from observed status and never itself means installation succeeded. Unknown/accepted records cannot be replaced without reconciliation from fresh current-controller telemetry. Corrupt records fail closed. This is not a complete multi-target historical ledger; older records for the same controller/kind are replaced after reconciliation.
- ManualUpdatePlan now persists BUTTON_WAIT before op26/27, reads status after successful or lost ACK, restores this phase after Activity/process replacement, and polls without resubmitting the start. Fresh status before start validates controller identity/version, idle state and quiet OTA state. Wait is bounded by existing plan TTL and ten-minute phase deadline, cancellation only stops observation, not physical controller work. Reports explicitly say individual button versions are not confirmed; pending count includes all roster entries, not necessarily just selected devices. Removed unused direct op23 retry path. Firmware wire format unchanged.
- ManagedUpdateScreen journals op24 before sending; failed plan persistence marks not-sent, actual ACK records acceptance/rejection. Recovery and status reads reconcile records without claiming install success. Existing checkpoint persistence and signed activation gates retained. Status observations alone cannot prove exact operation causality; no wire-level transaction identifier added. Need review correlation, durable per-button target/boot identity telemetry, queue completion and full independent firmware OTA lifetime.
- Evidence: reports/v2-run-07-full-regression.log 139/139 API35 Robolectric tests across 17 classes, including six OtaCommandJournalTest tests (durability, controller isolation, stale ACK, failed persistence, actual button-start lost-ACK then new Activity read-only status recovery, activation journal before actual command and ACK not success, invalid restored target); focused initial four passed. GATT simulated with real FirmwareBleLink command path, not physical radio. reports/v2-run-07-smoke-final.log selected native/Java smoke PASS; reports/v2-run-07-session-final.log 6/6. Resource APK from 498 reused. No full APK/BIN packaging, hardware or publication. Next: independently review journal and add controller per-button completion contract, migrate OTA workers off Activity; other gates remain open.

## Manual run 08 — per-button OTA target and version evidence (2026-12-01)
OTA, Android and controller protocol remain IN_PROGRESS; no architectural gate VERIFIED.
- Real controller BLE path SuiteUpdate.cpp adds read-only op41 and HELLO capability marker 0xe1. Captures bound MAC roster per HELLO, returns captured identities by index and current fresh release/boot ID for a bound MAC. Rejects start-all if roster has changed since snapshot; old clients without capture retain existing behavior. WirelessRuntime.cpp suiteNodeEvidence returns zero if not bound in live radio session, boot absent, release unknown or report >=30s old. No unsigned installation or existing signed-image/activation policy altered. Native contract helper ButtonOtaEvidence.h tests payload boundaries, freshness and roster comparison.
- Android ButtonOtaTargets captures requested MAC set before start, validates uniqueness and capacity, journals list with operation UUID, restores exact UUID in BUTTON_WAIT and queries each MAC read-only after quiet status. Exact target, newer, older and unknown versions distinguished. Per-MAC release and boot reports persisted in journal; UI currently presents aggregate counters, not a new individual list screen. Old controller without capability keeps aggregate unconfirmed fallback. Requested roster includes sleeping/not-eligible devices and may differ from accepted eligible subset. Telemetry is evidence of reported version, not proof of that specific operation installing each device or cryptographically attested identity. Controller existing signed-image boot verification remains. Need operation-specific accepted-target/result persistence in firmware and stronger correlation; this is not completed all-button OTA.
- Tests: reports/v2-run-08-evidence-focused.log 9/9; final reports/v2-run-08-full-final.log 142/142 API35 Robolectric tests, including exact captured list, lost ACK/recreated Activity, mixed versions and unbound target, duplicate rejection and full roster validation; reports/v2-run-08-session-final.log 6/6; reports/v2-run-08-smoke-final.log PASS including 60000 freshness boundary cases and roster comparison. First concurrent full UI run timed out (exit124); serial rerun with 180s budget passed. Test resources reused baseline 498; GATT shadow and native tests not physical RF.
- Full ESP32-S3 controller clean build succeeded, then incremental rebuild after roster guard also passed (reports/v2-run-08-lamp-final.log). Static RAM 214532/327680, Flash 1416425/1769472. Private development artifact at source/arena02/firmware/BrainRing/.pio/build/brainring_s3/firmware.bin SHA256 258f7223af096e8bcbcec65cee92df1b6ed10a161e5d1f8dfec5a7af29f114e7. Candidate intentionally retains baseline version label 2160036; not a releasable new version, not signed, not flashed. No APK/button BIN build this cycle. No production publication.
- Next: independently audit contract and controller accepted-target/boot verification ledger; migrate firmware OTA workers off Activity and complete process service lifetime. Other architecture gates still open.

## Manual runs 09–10 — controller command ownership and asynchronous settings persistence (2026-12-01)
Controller architecture IN_PROGRESS; no complete architectural gate VERIFIED.
- Run 09: CommandIngress.h and unified bounded eight-frame commandQueue replace direct BLE host mutations and the separate auxiliary request queue. BLE callbacks enqueue fixed-size command/epoch; loop reconciles session and drains stale epochs, processes at most one valid request per iteration and waits for pending ACK/reject. Core command validation and application execute on loop; auxiliary wireless/audio/Art-Net/Wi-Fi path also uses the same FIFO. BLE connect/disconnect/subscription callbacks retain peer/transport ownership but no longer directly invoke core.lostLink or SessionMode::connect. Overflow is observable in health log, existing bounded phone retry handles missing ACK. Input ordering relative to BLE ingress is still loop-order, not a unified hardware-timestamp timeline; event emission immediately after core lock release still requires epoch audit. Run 09 full build passed (reports/v2-run-09-lamp-build.log).
- Run 10: SettingsRuntime.cpp and SettingsWork.h move actual replicated NVS/LittleFS journal validation/save/read-back and extra-team persistence to existing shared OTA task via OTA_SETTINGS notification. The loop owns immutable snapshot capture and result consumption, worker owns snapshot while writing. Exactly one write in flight, no extra worker stack allocated, new dirty state retained separately. Result (success or storage error) keyed by ACK sequence/peer epoch, retained until notification accepted or peer retired; unsubscribe retires undeliverable ACK. No ACK success on worker allocation/scheduling failure or unexpected unsaved dirty state in maintenance. Normal commands wait while write/result pending; physical inputs remain on normal loop. OTA admission and checkpoint barrier guard outstanding storage work/commands/dirty state; worker cannot start during held/reboot/upload/button/local transfer. Existing boot/settings ABI and signature policy unchanged. Other audio, radio, Wi-Fi, Art-Net, OTA metadata saves, network and LED operations still synchronous; ESP flash cache/driver effects may pause real-time input even when task is separate.
- Evidence: reports/v2-run-10-smoke-final.log PASS, actual native settings journal/replica/storage tests (failed/partial/corrupt writes, read-back, previous committed recovery), new command_ingress_test 10000 reused-handle transitions, settings_work_test 65536 identities/result retention. These parameterized cases are not physical timing tests. Full Java compilation and prior native smoke passed; no new Android source changes and Android UI suite not rerun this cycle. Full controller build and final incremental rebuild succeeded (reports/v2-run-10-lamp-final.log); Flash 1417069/1769472. Stack usage report: SettingsRecord::decode 7296 bytes static, SettingsJournal::save 1488, runSettingsWork 64; shared task stack 12288 bytes, real stack high-water and flash pause not measured. Latest private unsigned BIN SHA256 22147f081fb6fc43e9003d1f2e77ef04cada963c415336a70ae492c9b84c9d49. Baseline release label 2160036 retained; not published/flashed. 
- Next: independently review ACK and session race, runtime native fixture integration and worker starvation; separate remaining synchronous auxiliary storage/network I/O, measure loop deadline and queue backpressure, review actual hardware-timestamp ordering. Other architecture gates still open. No release.

## Manual run 11 — input arbitration (2026-12-01)
- RuntimeLoop.cpp drains admitted physical input and due timer transitions before one queued BLE command; unresolved wired debounce and deferred input prevent remote admission. InputTimeline overflow discards ambiguous batch and cancels host hold instead of forcing premature input. RuntimeEvents scopes BLE-originated game events to originating epoch; remove redundant lamp payload side effect. Health diagnostics include input overflow and max loop gap. This is loop-priority arbitration, not globally timestamped ordering of all transports. Overflow means lost edges; physical measurement remains outstanding.
- Evidence: v2-run-11-smoke.log PASS (270 timing/order/wrap cases), v2-run-11-timing-extra.log PASS (timing, host holds, rules, 115200 protocol mutations), v2-run-11-lamp-build.log SUCCESS, Flash 1416929/1769472 and RAM 214548/327680. No published candidate.

## Manual run 12 — deferred Wi-Fi persistence and active-round maintenance (2026-12-01)
- NetworkControl.cpp captures immutable Wi-Fi configuration into its SettingsWork transaction; shared OTA task executes NVS write/read-back via OTA_WIFI_SETTINGS. Loop consumes result and only then publishes config and scoped ACK. Durable success remains applied if originating BLE peer disconnects, without delivering its ACK to successor. Failure or refused scheduling leaves live configuration unchanged. SettingsWork.h, SettingsRuntime.cpp, BleServer.cpp, ManagedOta.cpp, RuntimeLoop.cpp use mutual exclusion for persistence and OTA/command admission; no extra task stack.
- New router association/restart/retry and scan launch deferred outside active game phases; active or scheduled scan canceled when game becomes active. Existing link retained; in-flight association already started may complete. Read-only status remains available and pending restart reports connecting instead of stale IP. No RF driver timing guarantee; network SDK calls and auxiliary audio/Art-Net/roster writes still synchronous. No wire/storage schema change.
- Evidence: v2-run-12-network-final.log PASS actual NetworkControl runtime with SDK/NVS mocks: deferred commit, old peer, competing command, failure/no worker, phase change during write, router loss, deferred restart, canceled pending/in-flight scan; corrected fixture stale scanResult after first failed assertion. v2-run-12-smoke-final.log PASS; v2-run-12-lamp-build.log and v2-run-12-lamp-final.log SUCCESS. Final development BIN SHA256 f17fe89f3adb4de5b560cafad445aca6e02023eab43a75cb61be3daf6424bce9; Flash 1417821/1769472. Not signed, flashed or published; Android UI tests not rerun (Java compilation passed). No gate marked VERIFIED.
- Next: audit explicit radio leases and shared task lifecycle, decouple remaining synchronous audio/LED/network workloads and pairing persistence; test integrated runtime under load. Button firmware and release engineering still open. No physical measurements.

## Manual run 13 — audio read executor and lighting projection (2026-12-01)
- SoundAudio custom PCM read and normalization move to shared worker; loop alone starts hardware playback, suppresses superseded/expired reads, retains built-in fallback. Shared executor admission prevents competing persistence/OTA jobs. Sound file writes/deletion and WLED rendering remain synchronous.
- LightingProjection and MarkerProjection replace full ControllerCore copies in LED output. Native sizes 7112/68/20 bytes; production LED backend still serial on Arduino loop.
- Evidence: reports/v2-run-13-smoke-final.log PASS including production audio, cue routing and lighting projection tests; reports/v2-run-13-lamp-build.log SUCCESS (Flash 1418025/1769472; RAM 200436/327680). No physical timing/LED tests or publication.

## Manual run 14 — button contact and delivery ownership (2026-12-01)
- WirelessCommon/ButtonInputRuntime.h implements loop-owned ButtonContact and bounded eight-edge ButtonDelivery; main.cpp migrates contact debounce, suppression, wake replay, HELLO handshake, FIFO, heartbeat displacement, ACK matching and expiry, maintenance edge clearing. No packet or stored config format change.
- ButtonOta.h uses suspendGameInput() on actual transfer/activation entry; active OTA loop discards queued game packets on entry and exit, resets contact and creates a fresh radio session on return. Held contact suppressed until release; binding and approved-release signature/activation checks unchanged. No claim of hardware timing or delivery under RF interference.
- Evidence: reports/v2-run-14-smoke.log PASS, including 10128 new native contact/delivery scenarios, existing radio, indicator, ECO and Java smoke. Full button_4led_s3 firmware build SUCCESS (reports/v2-run-14-button-build.log, Flash 783673/1310720, RAM 47540/327680). Private BIN SHA256 78d46bf3f1276119f1225ae9426ba26b53d825175bba372f00433dd49d657fef. Full OTA native fixture blocked at missing mbedtls/pk.h (reports/v2-run-14-ota.log); its input hook adapted but fixture not passed. No hardware tests, Android full suite not rerun, no signed release or publication.
- Remaining: production button loop fixture updated to current hardware/runtime (existing sender fixtures have old stub assumptions), independent review of input/wake/OTA transitions, radio TX ownership/coexistence, power/charge and indicator lifecycle, full end-to-end OTA verification. No architectural gate VERIFIED. Hourly automation paused by owner; manual work only.

## Manual run 15 — button radio lane and charge-only lifecycle (2026-12-01)
- ButtonRadioLane.h owns atomic offline/idle/busy state, monotonic local tickets and exact destination MAC check, immediate send failure retirement, timeout, 500ms quiet interval after driver deinitialization, RX epoch and counters. Actual main.cpp submitRaw/sent/startRadio/stopRadio/receive/search/HELLO/OTA/sleep paths migrated. ESP-NOW callback lacks packet identifier; a delayed same-MAC callback delivered after new admission cannot be distinguished; quiet interval mitigates, does not prove absence. RX overflow detected, clears ambiguous game queue and initiates fresh input/link handshake. Old driver epochs filtered. OTA shares TX admission, fast Wi-Fi begin defers while slot unavailable; full radio/channel ownership on controller and OTA RX epoch remain open.
- ButtonChargeRuntime.h owns charge-only activation and bounded critical-cell charge window, preserving existing voltage thresholds and RTC blocked state. Held contact at recovery is consumed until release; USB activation does not replay a held contact. Hardware sleep and LED rail policy retained; power/current and wake sources not physically validated.
- Evidence: reports/v2-run-15-smoke.log PASS with 10004 radio/charge scenarios, previous 10128 contact/delivery cases, existing native and Java smoke. Both actual button builds succeeded; final reports/v2-run-15-button-final.log Flash 784609/1310720, RAM 47564/327680. Private unsigned development BIN SHA256 1da72d039bc93a9e0018970b4b3073817ea3e8868c16d65df2c7ce3d09027543. No physical RF, charge, sleep measurements. Native full OTA fixture still blocked on missing mbedtls/pk.h; no complete end-to-end button loop fixture. No release or gate VERIFIED.
- Next: current hardware/runtime fixture for actual button loop, independent audit of new radio state transitions, OTA receive queue/restart correlation and controller radio coordination; power/LED integration and remaining gates. Automation remains disabled.

## Manual run 16 — controller radio mutation coordinator (2026-12-01)
- RadioCoordinator.h provides exclusive tokenized Router/PhoneOta/ButtonOta ownership with Restore handoff. NetworkControl.cpp runs router maintenance inside a short lease and rejects config commands during OTA; existing async association/scan flags still gate OTA admission. ManagedOta.cpp acquires on actual phone/AP worker launch, releases exact ticket after cleanup or launch failure. Phone worker records previous channel and requests restoration even if its entire lifetime falls between loop ticks. Loop retries failed channel restoration and defers ordinary router association until idle. BLE and ordinary ESP-NOW traffic are not globally serialized by this lease.
- WirelessRuntime.cpp defers driver recovery during temporary Wi-Fi ownership and drops ambiguous game frames/cancels host hold during phone takeover/restoration; ButtonOta same-channel control plane retains its existing behavior. DesktopWifi.cpp and ArtNetRuntime.cpp use routerTrafficAllowed() to prevent ordinary LAN commands/output on OTA networks, including suppression of transient IP in Art-Net status. No wire format, signature, authorization or OTA partition checks changed.
- Evidence: reports/v2-run-16-smoke.log PASS includes 10000 lease cycles, production NetworkControl runtime mocked SDK paths for full worker lifetime between ticks, competing operation, previous-channel restoration failure/retry, active-question defer and AP return. reports/v2-run-16-artnet-final.log PASS actual Art-Net runtime fixture with real coordinator and SDK mocks, temporary network isolation and clean return. Initial extra fixture failed because its added send was too close to existing 25ms cadence assertion; corrected timestamps and reran. Full ESP32-S3 controller build SUCCESS in reports/v2-run-16-lamp-build.log: Flash 1418941/1769472, RAM 200444/327680. Private unsigned BIN SHA256 8ae6d0c30f087eb33f708923208d3d0972f5def5c93760c5f8730c8badc81676. No physical radio tests or Android full regression rerun; Java smoke passed.
- Remaining: full lifecycle ownership of asynchronous router operations and ESP-NOW recovery, native integrated desktop and OTA/physical RF scenario tests, current full button loop fixture and signed release tests. No guarantee of packet delivery or timing during real RF channel changes. All architectural gates remain open. No publication; hourly task disabled.

## Manual run 17 — replay consistency and signed button OTA integration (2026-12-01)
- RadioProtocol.h Slot separates last accepted contact from current hold (which can expire); rejects contradictory same-sequence state without refreshing liveness, rejects zero boot HELLO. WirelessRuntime.cpp initializes accepted contact on actual pairing. Wire bytes unchanged; compatibility of neutral heartbeat after suppression with old button firmware still requires integrated receiver/sender testing. This is replay consistency, NOT cryptographic authentication of radio game packets.
- ButtonOta.h queued incoming frames carry source binding epoch; genuine source change clears authorization and retires active nonactivated transfer before processing TCP/queue. Repeated same-source refresh preserves authorization. Authorization fragments now require consistent session, source, total, digest and onboarding intent, reject malformed size/intent, exact retries retain success/failure verdict, delayed first fragment cannot erase completed authorization. Existing signed manifest, role, flash and rollback checks retained. Binding epochs do not solve on-air spoofing or all driver-generation replay.
- Replaced obsolete unsigned OTA fixture assumptions for this test path with signed_button_runtime_test.py (standalone actual StagedOta and ButtonOta receive/queue/loop, real OpenSSL ECDSA/SHA via mbedTLS ABI adapter, unchanged production public key, existing signed 2160036 manifest and matching APP as inputs; mocked NVS/flash/radio, no new approval or test evidence presented as hardware). 24/24 scenarios passed under UBSan, including corrupt signature/flash, interrupted NVS, rollback floor, explicit install, duplicate fragments, inconsistent metadata, stale binding queue and interrupted transfer. See reports/v2-run-17-signed-final.log. Legacy ota_test.py remains outdated and is not counted as passing; new fixture provides the relevant signed coverage.
- reports/v2-run-17-smoke.log PASS. Both private unsigned development builds SUCCESS: reports/v2-run-17-button-build.log Flash 785077/1310720 RAM 47612/327680 SHA256 04e4cae9edbff9439603c81336d9e45603e4da79f4f064029bc79aa4a5f6b4ef; reports/v2-run-17-lamp-build.log Flash 1419145/1769472 RAM 200956/327680 SHA256 717928424ad1af163b97faefeefb443d8e6a4854d7854781ac541e8128033a59. No physical tests or full Android rerun. No signing, release or publication.
- Next: restore current controller+button integrated runtime fixtures, audit neutral heartbeat/release compatibility and transport recovery, then remaining Android OTA process ownership and release gates. All eight architectural gates remain open. Hourly automation disabled.

## Manual run 18 — receiver compatibility, overload recovery and refreshed regression evidence (2026-12-01)
- Owner goal: 100% completion of all eight acceptance blocks, not counts of generated cases. Keep each block open until actual runtime migration, independent verification, integration and relevant hardware evidence are complete. No automated hourly task reactivation.
- RadioProtocol Slot permits same-sequence neutral cancellation only under explicit suppression (no actionable UP); conflicting DOWN remains rejected. WirelessRuntime uses suppression/maintenance/release gate, avoids re-latching rejected stale DOWN after neutral cancellation. Restores compatibility with neutral heartbeats of legacy senders without permitting new scoring edges. No wire layout change.
- Actual receiver queue reports drops, discards ambiguous batch, cancels host and requires neutral state from previously bound sessions; checks overflow before and after batch drain. Deliberate conservative loss of ambiguous edges; not a guarantee of no loss under overload.
- New current_receiver_test.py compiles actual WirelessRuntime with SDK mocks and current ButtonContact/ButtonDelivery types. Exercises suppressed neutral, duplicate DOWN, new contact, HOST cancellation, actual bounded queue overflow and fresh input after release. Initial fixture crashed because receiver initialization requires first poll to register callback; fixed fixture initialization and reran. This is not yet full button main.cpp + controller + Android integration. Added to check-architecture.sh.
- Evidence: reports/v2-run-18-receiver-final.log and v2-run-18-smoke.log PASS. Button build SUCCESS (unchanged binary SHA256 04e4cae9edbff9439603c81336d9e45603e4da79f4f064029bc79aa4a5f6b4ef; RAM 47612/327680, Flash 785077/1310720). Controller SUCCESS (reports/v2-run-18-lamp-build.log, RAM 200964/327680, Flash 1419449/1769472, SHA256 dda27baf5216bd885e96b23350ecf47c79ca3b9471c44ba1b09763cff15869ce). Fresh full Android Robolectric API35 regression 142/142 (reports/v2-run-18-android-full.log), repository 6/6 (reports/v2-run-18-session.log), resources from baseline 498; no real APK packaging or device tests. No signing/publication.
- Prioritize next: production full button loop fixture and shared transport event traces; process-owned Android firmware OTA execution with durable operation lifecycle, then remaining synchronous IO and canonical repository/release gate. All eight gates IN_PROGRESS; no hardware proof, no 100% claim.

## Manual run 19 — linked sender/receiver runtime and nonblocking button LED output (2026-12-01)
- Added WirelessCommon/tests/full_radio_runtime_test.py: current button main.cpp setup/loop and actual controller WirelessRuntime compiled as separate translation units and linked in a single native executable. Shared simulated monotonic time; bidirectional real packet bytes, actual receiver and button state machines, bounded queues. SDK, peripheral, and OTA adapters mocked. Exercises short contact, deterministic packet/ACK loss, TX completion timeout, link/channel recovery, held contact across simulated maintenance/OTA, button queue overflow, critical battery cutoff and sleep wake probe. Not complete ControllerCore game loop, real RF, actual deep-sleep reboot or Android integration. First fixture link failed on duplicate lampChannel symbol; corrected fixture linkage.
- Button main.cpp replaces busy-wait awaitPixels (up to 20ms) with deferred latest-frame output; services pending RMT frame in normal and charge/OTA branches, disables rail on timeout and retries routing after recovery interval. Sleep clears pending output. Existing 2ms rail settling delay retained; no hardware latency guarantee. Initial recovery regression exposed repeated deadline reset during persistent RMT stall; fixed and reran linked test. Tests verify contact reaches real receiver while RMT readiness is stalled, rail cutoff and recovery. Hardware LED timing, dark frame/rail sequence and current still need physical verification.
- Evidence: reports/v2-run-19-radio-integration-final.log PASS before LED changes; reports/v2-run-19-smoke.log PASS after changes, includes linked fixture in check-architecture.sh and explicit RMT stall assertions. Button ESP32-S3 build SUCCESS (reports/v2-run-19-button-build.log; RAM 47620/327680, Flash 785181/1310720; SHA256 ebcac5c02e8793275bbd34f6d7cb2a0645409e8342187bfefb5717653082f44e). Controller unchanged since successful run 18 build, Android Java smoke passed; full Android 148 tests last verified run 18. No physical tests, signing or publication.
- Next: process-owned Android firmware OTA lifecycle; extend linked harness with actual controller core decisions, real OTA adapter/transactions and app events. Remaining IO/LED lifecycle, radio/authentication and release engineering gates still open. All eight sections IN_PROGRESS. Hourly automation remains disabled.

## Manual run 20 — process-owned Wi-Fi OTA staging (2026-12-01)
- LocalWifiUpdater owns application Context, MiniBle, SessionRepository and independent main-thread Handler. Weak Activity attachment and detached dialog cleanup replace strong UI ownership. After confirmation and permission, the exact update ticket pins the repository transport; Activity destruction no longer cancels the transfer, new Activity attaches to same operation and progress, including a busy transport. Repository retains pinned session, blocks conflicting recovery/handoff, refreshes after completion, and retires disconnected orphan. Foreground service start requested while UI visible; existing service lifetime used. Explicit user disconnect now cancels rather than detaches. Ten-minute watchdog and user-detach check added.
- Runtime phase checks use repository's immutable snapshot where available. Existing signature checks, transfer protocol and conservative ambiguous START handling unchanged. No automatic activation after UI-free completion: scoped diagnostic receipt only, shown once same controller/version reconnects. Manual multi-stage plan is still UI-owned and may require restarting its observation after recreation. Process death, real hotspot/TCP/Android foreground-service behavior remain unverified; activation and legacy BLE uploads not migrated.
- Evidence: reports/v2-run-20-smoke.log PASS before final lifecycle refinements, final focused tests 26/26 in reports/v2-run-20-lifecycle-final2.log. Initial test compilation required declared exception; then orphan transport leaked in a test after UI-free completion, corrected retirement and explicit cancel path. Full Android Robolectric API35 regression 145/145 (reports/v2-run-20-android-full.log) plus repository 6/6 (reports/v2-run-20-session.log); 151 tests total. Uses baseline APK resources and simulated transport/lifecycle, not actual transfer on device. No APK packaged, firmware unchanged, no signing or publication.
- Next: process-owned activation, legacy signed BLE upload and durable plan orchestration; actual hotspot/TCP fault tests and unified device integration. All eight sections remain IN_PROGRESS. Hourly automation remains disabled.

## Manual runs 21–22 — activation lifetime, restoration and regression closure (2026-12-01)
- ManagedUpdateScreen retains the exact process-owned update ticket and transport from durable ACTIVATE journal submission through the response or timeout. Prior to submission, UI ownership and mandatory game checkpoint persistence remain required. Activity replacement detaches old dialog and attaches the same in-flight operation, disabling controls while awaiting outcome; explicit user detach remains a cancel, not retry. ACK/rejection updates the exact journal entry even without UI; detached completion stores diagnostic receipt, not proof of installation. No new activation on a lost response. MainActivity and UpdateLane recognize retained activation and staging.
- ManualUpdatePlan restores LAMP_DOWNLOAD or BUTTON_DOWNLOAD only while the matching confirmed live LocalWifiUpdater exists for same address/role/target. Otherwise existing process-death restoration remains observation-only; the full plan is still Activity-owned.
- Initial run21 targeted 42/42 before added tests; 43/45 after new lifecycle cases. Diagnostic report v2-run-21-diagnostics.log showed ShadowBluetoothGatt echoing outgoing 8-byte writes as synthetic read callbacks instead of the explicitly delivered 20-byte protocol responses. Fixed the fixture to disable auto-echo callbacks only for the explicit response/timeout test; production response validation unchanged. Remaining orphan cleanup exposed by regression: SessionRepository.finishDetachedUpdate retires transport when no UI owner and no pin remain; activation and staging use it on detached completion. Test now asserts actual transport retirement and exercises production 10-second command timeout after Activity recreation, without automatic resubmission.
- Final targeted suite 45/45 (reports/v2-run-22-activation-final.log), full Android regression 148/148 (reports/v2-run-22-android-full.log), session repository 6/6 (reports/v2-run-22-session.log). Tests run with Robolectric API35 and baseline resource APK, simulated BLE. Not a physical OTA or process-death installation test. Firmware unchanged, no APK packaging, signing, publication. All eight acceptance blocks remain IN_PROGRESS.
- Next: independent signed BLE staging runner, legacy compatibility path audit without loosening release approval, durable manual plan orchestration and live integration tests. Automation remains disabled.

## Manual run 23 — signed BLE staging ownership and compatibility audit (2026-12-01)
- SignedFirmwareUploader now holds application context, exact process update ticket, MiniBle transport and independent main Handler; weak Activity attachment for progress/cancel. File choice/download remain foreground admission, confirmed signed transfer pins transport and survives Activity destruction/replacement. Explicit disconnect retires operation. Bounded 30min overall deadline; per-exchange timeout retained. Local imports verify the unchanged server ECDSA trust key before BLE admission. Cursor advances only on matching acknowledged metadata/image offset; mismatch aborts only after metadata ownership confirmed. Stage completion never auto-activates, detached outcome diagnostic only, orphan transport retired.
- Compatibility caveat: current ManagedOta.cpp rejects direct BLE image operations 32/34/35/36 (error 5), using signed Wi-Fi staging via 38–40 instead. No live call to SignedFirmwareUploader.pick/download or SuiteUpdater.legacyPicker found in current Java tree. This work hardens a dormant compatibility implementation, not a new production OTA route. Current firmware guard, signature and role authorization unchanged. Do not re-enable the old protocol solely to make a test pass; assess removal of unused adapters after compatibility review.
- Evidence: reports/v2-run-23-smoke.log PASS. Four new Robolectric cases use genuine approved 2160036 envelope + both APPs with real Java signature validation and explicitly simulated BLE responses: reject unsupported op32 without sending cancel or activation, retain acknowledged cursor and cancel after recreation, offset mismatch during UI gap and retirement, corrupted signature never opens BLE lane. Targeted suite 42/42 reports/v2-run-23-signed-lifecycle.log; complete Android regression 152/152 reports/v2-run-23-android-full.log; session repository 6/6 reports/v2-run-23-session.log. Not a full legacy image transfer or live hardware OTA. No APK packaging, firmware edits, signing or publication.
- Next prioritize active ManualUpdatePlan process ownership and signed Wi-Fi OTA/activation lifecycle rather than further polishing unreachable legacy upload. Audit stale Activity callbacks and exact operation IDs, target identity, deadline preservation, immutable progress and read-only recovery. All eight acceptance gates IN_PROGRESS; automation remains disabled.

## Manual run 24 — process-owned multi-stage plan and bounded recovery (2026-12-01)
- ManualUpdatePlan now has one process-scoped owner per application context, attached after SessionRepository acquisition. Activity retirement invalidates preflight callback epochs, removes pending retries and detaches the UI; the next Activity reattaches the same plan object and preserves target, identity, progress and monotonic deadlines. New commands require an attached foreground UI; uncertain submitted commands remain journaled and are not automatically repeated.
- Durable plan records include UUID, phase expiry and earliest observation time. Restore rejects expired or invalid deadlines instead of extending a phase; older records use a bounded compatibility fallback. Detached plan expiry clears authorization. If staging completes without an attached screen, only the matching plan UUID, address and role may retire that plan. A diagnostic receipt is retained, not authorization to activate an unverified cached image.
- Evidence: target regression 74/74 (reports/v2-run-24-plan-final.log), full Android 157/157 (reports/v2-run-24-android-full.log), repository 6/6 (reports/v2-run-24-session.log). New scenarios cover unchanged plan identity/deadlines, detached expiry, retired preflight and stale outcome isolation. Simulated Android/BLE; no hardware validation or release packaging. Firmware unchanged.
- Next: fresh cached signed-image identity verification across reconnection, safe continuation after detached staging, and end-to-end verification of the active OTA route. No automatic publication or automation reactivation. All acceptance gates remain IN_PROGRESS.

## Owner-authorized OTA candidate 2160037 / Android 499 (2026-12-01)
- User requested OTA publication after manual run 24. Existing release-control policy allowed owner-authorized-test; no gate or signature bypass. Rebuilt both ESP32-S3 images at sequence 2160037. Adapted old release fixtures to current queue and radio restoration ownership; all 56 mandatory and 15 additional native cases passed. Full Android regression 157/157 with newly built resource APK; previous repository 6/6. APK 499 signed with same certificate/package as published 498, verified v1/v2/v3. Upgraded local D8 tool to existing 8.3.37 to resolve packaging error; compiled generated R IDs matched tested sources.
- Published via existing candidate and Android publisher, verified exact repository bytes and catalogue pointers. Evidence hardware_tested=false. No physical RF, power or installed-device validation. Reports: native.log, release-2160037-native-expanded.log, build-lamp.log, build-button.log, release-499-android.log, apk499-signature.log, release-public-verification.log. Automation remains disabled; all eight architecture gates remain IN_PROGRESS.

- Delivery verification: public requests from server returned HTTP 403 (see release-public-verification.log); local TLS checks recorded in release-local-verification.log. Device download not confirmed.

## Manual run 25 — exact OTA operation correlation and phase expiry (2026-12-01)
- Stage results are correlated to the originating plan UUID, controller address, device role and exact requested release. The current notice projection no longer directly advances or cancels an unrelated manual plan. Live staging restore requires matching plan identity. Button target is captured when the updater is constructed, not read from a potentially replaced plan during download.
- Phase expiry bounds detached authorization and blocks successor transitions and button command submission. Late staging results cannot grant authorization after expiry; attached plan requires same controller. Detached completion remains diagnostic only, not authority for activation.
- Evidence: targeted Android 77/77, full Android 160/160 against release 499 resources, repository 6/6, native OTA/runtime 71/71 and architecture smoke PASS. Reports v2-run-25-{targeted,android-full,session,native,smoke}.log. No production package built or published, firmware unchanged, hardware untested. All eight architecture gates remain IN_PROGRESS.
- Remaining priorities: verify cached signed image identity after reconnect and safe continuation after detached staging; migrate direct Activity transport/state ownership, audit runtime shared global state and controller deadlines; canonical revision control, device integration, public OTA access.

## Manual run 26 — UI connection lifecycle ownership (2026-12-01)
- Owner directs runtime architecture work, not expansion of the virtual lab. Existing checks remain available; focused build/regression checks are used for each changed path.
- SessionRepository now admits UI scan, device selection, saved-address reconnection, pause/resume, explicit disconnect and remembering the connected controller. MainActivity and DeviceScreen delegate these transport changes to the current session lease. Retired/null leases cannot mutate a later session; ordinary scan/reconnect cannot interrupt firmware ownership or an OTA pin. Explicit user disconnect remains possible after existing update cancellation hooks and clears remembered controller and pending removal.
- Existing BLE implementation, protocol and firmware unchanged. Dedicated OTA runner reconnect paths, full screen-to-state separation and physical BLE timing remain to migrate/verify.
- Evidence: Java source compilation and 8/8 repository regressions passed (reports/v2-run-26-session-final.log), including stale UI and pinned update admission. No full lab expansion, physical test, APK packaging or OTA publication. All eight acceptance gates remain IN_PROGRESS; lab expansion deferred by owner.
- Imported 721-file stage-25 baseline to private GitHub main at a0537b5a165fe4f574395f82a8c4c6dff47fd769. Continue each coherent stage with an independent source commit, excluding secrets, build products and logs.

## Manual run 27 — OTA transport recovery ownership (2026-12-01)
- Moved firmware recovery reconnect requests from LocalWifiUpdater, ManagedUpdateScreen, ManualUpdatePlan and legacy SuiteUpdater cleanup into SessionRepository. Firmware recovery requires the exact current ticket, physical transport, controller address and current UI lease or pinned operation. Reject stale tickets, detached users, wrong peers, active connections and conflicting ATT exchanges. Throttle repeated update reconnect attempts. Ordinary recovery uses the same normal connection admission boundary.
- Late uncertain-transfer cleanup now checks the original GATT and generation and refuses to disrupt a replacement connection or successor update. Wi-Fi stage records its requested button release in the ticket. Post-stage discovery pause is scoped to the current transport/lease.
- Evidence: all Java sources compile; repository 10/10, existing focused OTA/lifecycle regression 49/49, git diff --check clean. Reports v2-run-27-session.log and v2-run-27-ota.log. No lab expansion, firmware changes, APK packaging, real-device tests or OTA publication.
- Remaining: centralize service stop/start policy, remove remaining UI-driven settings/command mutations, then controller runtime ownership. Protocol and physical radio performance are not certified.

## Manual run 28 — independent boot verification and game recovery (2026-12-01)
- Owner reports release 2160033 may be installed, healthy BLE but 13092 bytes free heap and failed game restoration. Confirmed the archived release-33 source and current release-37 source both gate BootHealth on free heap >24000 bytes. If health was not already latched, a functioning low-heap controller could never accept a boot or resume the checkpoint. Physical device version and exact failure state are not independently confirmed.
- BootHealth now uses initialized BLE/radio services, OTA/NVS storage and successful checkpoint import rather than a fixed free-heap threshold. Existing pending-image verification interval and signed-image validation remain. Local autonomous game restoration is independent of transport readiness after pending activation has been accepted, or if no activation is pending. Removed fixed 15-second recovery delay. No automatic activation of staged images.
- Checkpoint validity is explicit: desktop import failure or corrupted data blocks resumption and retains the file. Existing persisted header and ControllerCore layout are unchanged; exact reviewed implementation hash maps to prior ABI, retaining known release-29 and release-32/33 migrations. No change to the BLE wire protocol.
- Evidence: native signed flash/OTA and runtime cases 73/73 (reports/v2-run-28-native.log), including automatic post-activation restore, desktop import failure and offline resume; ESP32-S3 development build SUCCESS (reports/v2-run-28-lamp.log, static RAM 200956/327680, flash 1419565/1769472). Static RAM did not improve; real heap remains to measure. This build retains the development release number and is NOT a new signed/published release. No device flashing.
- Remaining: versioned logical checkpoint codec independent of raw object representation, bounded persistent-storage failure recovery, desktop lease recovery and recovery after rollback to a different partition; no guarantee of surviving arbitrary power loss after checkpoint deletion. Separate OTA resource admission and memory budget audit. A release-33 device with an unlatched boot-health gate may need a supervised recovery/install path rather than ordinary OTA.

## Manual run 29 — reconcile abandoned OTA after USB or rollback (2026-12-01)
- Owner reports stage-28 BIN loaded but the app still waits for controller readiness with saved game. Identified unresolved state-2 OTA journal if a different image is running after USB replacement, rollback or interrupted boot selection. Exact on-device cause remains unconfirmed without a new serial log.
- Compare actual running partition and digest only after boot readiness; distinguish unreadable flash from verified mismatch. Retire abandoned activation without advancing anti-rollback floor, without reporting the old image installed, and without erasing the checkpoint. Keep signed acceptance and monotonic floor for exact image match. Limit failed reconciliation attempts to once per five seconds. Resume imported local checkpoint after reconciliation. Preserve checkpoint ABI and protocol. Add stage-29 boot marker and checkpoint/activation diagnostics.
- Evidence: 75/75 native checks including USB replacement and rollback preservation, build SUCCESS (RAM 200964/327680 static, flash 1420017/1769472). Hardware remains unverified, development image retains release number 2160037, not signed OTA. If recovery still stalls, inspect BR DEV STAGE 29 and checkpoint/activation diagnostic lines before any destructive action.

## Manual run 30 — precise OTA launch refusal (2026-12-01)
- Stage 29 serial log confirms the new image booted and no checkpoint is currently held. BLE connected; heap around 25 KB; separate radio overflow observed. User reports OTA command 40 rejected with result 6.
- Published release 2160037 controller digest cdc8f7080237f8c03f19279afdef475a3c1781502879c97b66d23f5de0fb2bd7 differs from development stage 29 digest fce7bfb4301b8cf4d4a5974e5014d98b427af835b4bb4a7a446f7a7d7d34924d despite same embedded sequence. Button OTA requires exact signed controller digest; controller OTA requires a newer release. This is a likely explanation, not proof of which rejection branch ran on the device.
- Preserve wire result 6 and integrity gates, add distinct status detail and serial diagnostic for incomplete metadata, signature, release and running-image mismatch. Android renders these reasons and a legacy fallback instead of generic command failure. Existing 75 native checks pass, including three exact rejection reason assertions. Record immutable version/digest rule in AGENTS.md. No new signed release or development BIN/APK built in this stage.

## V5 R1.1 — neutral connection and legacy authority fencing (2026-12-05)

- Runtime `SessionMode::connect` preserves ambient mode, score, active answer, generation and input boundary. Explicit physical/0x48/startup entry uses the existing `beginQuiz` path. No new wire opcodes.
- `AuthorityGate.h`, `CommandIngress::Session`, BLE and DesktopWifi enforce the temporary M1 compatibility boundary. A valid explicit phone game mutation claims control for the subscribed peer epoch; passive observation does not. Active PC control rejects phone core mutations and auxiliary writes but permits the audited auxiliary reads. Legacy PC acquisition is rejected when the phone lease is active, and OTA admission is checked before `beginControl` (which can reset game state). Subscription cancellation rotates the epoch and fences queued work. Legacy phone ownership is volatile, not the V5 durable managed-show lease.
- `check-architecture.sh` passed (native production receiver/radio, controller policy, audio, storage, Java compilation/architecture/OTA smoke); added authority and quiz-entry tests, including 10,000 reused BLE handles and all enumerated legacy admission cases. PlatformIO `brainring_s3` release-mode build succeeded: RAM 200964/327680 bytes, Flash 1420881/1769472 bytes. Tests/build are software evidence, not a physical hardware test.
- The generated checkpoint source ABI changed to e98302f3be1e0bf5a96133e4fd1f80af. Do not whitelist it or activate OTA without explicit checkpoint compatibility/recovery evidence. This development build still embeds release 2160037 and is USB-only; do not replace published signed images or claim a new release.
- Remaining R1: durable authenticated MANAGED_SHOW lease/fencing and boot recovery, complete v2 wire registry, hardware facts/policies/reconciliation and independent audio route. R2-R5 (scenario engine, Android integration, Windows stage/editor and full hardware acceptance) not implemented by this checkpoint. Existing legacy game behavior outside the fenced transitions remains intact by design.

## V5 R1.2 — durable authority domain and negotiated protocol foundation (2026-12-05)

- Added ManagedLease and native NVS adapter: versioned CRC record, non-wrapping epoch,
  explicit consent/owner/reconcile admission, atomic commit plus readback, reboot/link
  HOLD and fail-closed ambiguous storage outcomes. Domain fault-injection tests pass.
  These are not yet wired to the production game authority or NVS worker.
- Added strict C++/Java wire codecs and shared independent golden vectors, tested
  unsigned IDs, truncation, single-bit mutations and unknown versions.
- Production read-only discovery on GATT 91510018; Android handles absent, unverified,
  invalid and valid discovery separately and retires boot identity with the GATT.
  Flags are deliberately zero. There is no managed-write characteristic and no
  implied permission to enter managed show. Existing legacy transport remains intact.
- Fixed focused BLE test runner to compile the actual full app against the API and
  overlay deterministic fakes; 97 transport scenarios and resource retry suite passed.
  Architecture smoke and ESP32-S3 build passed; RAM 200972/327680, Flash 1421321/1769472.
  Native NVS fault behavior is simulated at the backend boundary; no hardware proof.
- Remaining K01/K02: secure owner binding/local confirmation, real runtime HOLD/input
  fencing, persistent worker/boot load, status/replay/dedup, and full registry.
  See source/arena02/contracts/managed-v2.md. Existing release and OTA unchanged.

## V5 R1.3 — boot authority connected to production runtime (2026-12-05)

- Load ManagedLeaseNvs in production setup before BLE/radio input; one boot
  identity shared with discovery. Durable active lease => LINK_HOLD; corrupt
  or unreadable marker => STORAGE_FAULT. New show writes remain disabled.
- Independent show and OTA guards on legacy BLE/UDP, physical/radio inputs,
  pending pairing/OTA, cue/lighting projection, signed image activation and
  automatic checkpoint resume. Read-only diagnostics stay available. A
  separately classified diagnostic ACK never confirms a settings write.
- Android observes the controller authority via existing metadata, retires the
  observation on disconnect, rejects legacy writes while held, and preserves
  diagnostics and old-firmware compatibility. No app design replacement.
- Actual boot adapter + fake NVS fault tests (including all 192 single-bit
  corruptions), production radio receiver HOLD, legacy admission, lighting
  projection, storage/ACK classification, full architecture smoke, 128 Android
  BLE transport scenarios and resource retry checks passed.
- ESP32-S3 release-mode build passed: RAM 201036/327680, Flash 1423225/1769472.
  Generated checkpoint ABI 1233ede010ac4f1d59103e85ecf07dad is conservative;
  no whitelist or signed OTA changes. Build retains release 2160037 and is
  development evidence, not an install recommendation or a new release.
- Not complete: authenticated owner/physical confirmation, verified recovery
  and repair action, durable runtime lease transitions, heartbeat/HOLD from
  RUNNING, RoundPolicy/facts/dedup/replay and hardware-in-loop. An erased
  NVS partition cannot be distinguished from new commissioning by this
  marker alone. No managed-write endpoint until these gates are complete.

## V5 R1.4 — asynchronous durable transitions and binary authority status (2026-12-05)

- Replaced synchronous lease mutation API with begin / worker runCommit /
  loop finish. Pending blocks inputs, immutable records cross the worker
  boundary, exact non-reusing tickets reject delayed notifications, and
  ambiguous write/readback never publishes the old owner as valid.
- Added bounded command receipt ledger: full verified scope, exact payload
  comparison, cached final result, high-watermark, one inflight, retry
  reservation, stale/evicted rejection and no wrap. Tested blocked worker,
  lost ACK, stale worker tickets, 10,000 exact replays, changed body, scope
  isolation and sequence exhaustion. Test instance ~4.9 KiB on host; not yet
  allocated in the live controller dispatcher.
- Added actual read-only LeaseStatus GATT 91510019 (26 bytes), shared boot,
  full master and epoch, explicit pending/fault state. Android requires the
  matching discovery boot, blocks legacy writes on invalid/unavailable status
  when the characteristic exists, and retires the view on disconnect.
  No mutation characteristic and no managed capability flag.
- Partial machine-generated V2 registry now owns opcode, lengths, offsets,
  UUIDs and authority-state constants for all three implemented frames.
  Nine independent Python-generated golden vectors and C++/Java corruption
  and semantic checks; 155 Android BLE transport scenarios + resource retries.
- Security audit confirmed NimBLE has the required link-security APIs but no
  application owner-binding implementation. Authenticated pairing, local
  consent/recovery, production durable worker submission, integrated command
  dispatcher, full capability/ACK registry, RoundPolicy and HardwareFact
  replay remain open. No changes to signed OTA or app design.
- Final host smoke and ESP32-S3 build passed: RAM 201060/327680, Flash
  1423833/1769472. Same checkpoint ABI as R1.3. Hardware ATT long-read,
  power-loss and pairing tests are still required; no OTA release is created.

## V5 R1.5 — live local recovery transaction and shared storage lane (2026-12-05)

- Connected the exact-ticket asynchronous lease transaction to the actual
  shared static worker. The only enabled transition is explicit physical
  emergency exit from a valid disconnected LinkHold. No remote managed writes.
- Provisional local confirmation: on-board pulled-up BOOT input, fresh
  five-second hold/release and separate two-second hold/release within a
  bounded confirmation window, cyan indication. Rejected the initial
  two-contact design after inspecting the external host GPIO configuration:
  recovery must not require a wired host in radio mode. No change to normal
  host/BOOT behavior outside HOLD.
- Before commit: freeze ownership, reject new BLE admission, prevent competing
  OTA/settings/audio jobs. After verified inactive tombstone: clear prior
  game/score/input/command state, retain hardware/team settings, return to
  lamp mode and a fresh separate autonomous game. No old session restoration.
- Production LeaseStatus read encodes the current view under the runtime
  mutex. No stale boot-only status after local transition.
- Host tests cover all pre-threshold interruptions, rollover, held input,
  confirmation expiry, loop stalls, OTA/peer loss, scheduler rejection,
  actual shared-worker admission, late tickets, actual core reset, ambiguous
  storage outcomes and persistent tombstone. Legacy architecture regressions
  retained.
- Remaining: physically verify timing/LED/GPIO/NVS on the actual assembly;
  protected owner commissioning/pairing, durable principal binding, remote
  mode dispatcher, integrated receipt ledger, reconciliation and hardware
  RoundPolicy/facts. StorageFault recovery and BLE denial-of-service-resistant
  service recovery still need explicit design. No new signed release or OTA.
- Final clean architecture smoke and ESP32-S3 build passed: RAM
  201092/327680, Flash 1425837/1769472. Checkpoint ABI unchanged. Existing
  signed OTA remains unchanged; development firmware is not a release.

## Active source line

BrainRing Arena Work continues from the verified Stage 30 source. The earlier V5 entries above describe the historical V5 line. The Work acceptance register records current behaviour and verification.

## Work P1 (2026-12-06)
- Ported the HostGesture timestamp fix and regression from f282dc8. Confirmed the Stage 30 control and the original patch parent contained identical gesture and test files. The new regression fails on Stage 30 before the patch and passes after it. Hold deadlines use the existing wrap-safe elapsed helper, and a stale release cannot become a tap or verdict. The host wiring and hold tests run in the architecture smoke suite, which passed. No physical test or publication in this checkpoint.

## Work P2 entry and recovery checkpoint (2026-12-06)
- BLE subscription enables the existing Android remote while leaving light mode, scores and game state intact. The existing explicit Android mode command enters the quiz. Connecting during an OTA checkpoint hold now enables remote control when the hold is cleared on the same transport epoch.
- The legacy desktop runtime checks HOLD before it can acquire game control. Configuration or start rejected during HOLD leaves the lamp mode, score, question and generation intact. Stale physical releases are discarded before creating desktop events, with timer rollover covered. Desktop persistence layout is unchanged, and the exact reviewed source digest is pinned to the Stage 30 checkpoint ABI.
- Evidence: reports/work-p0/architecture-final.log, native-p2.log, repository.log, activity.log, signed-reference.log, controller-build-verified.log, button-build.log and apk-build.log. Native OTA (75), architecture smoke, Android repository (10) and activity (1), both ESP32-S3 builds, and a fresh Android 499 build passed. The signed reference manifest validates against the firmware public key and both exact OTA APP files. The fresh candidate still uses the development identities 2160037 and 499. Production publication requires fresh version identity and physical acceptance.
- The legacy desktop client still uses exclusive control and a writable scoreboard. Equal authorities, an event journal, public data filtering, new Arena rules, the full Windows product and physical validation remain open.

## Work P2 classic co-operator checkpoint (2026-12-06)
- Added classic UDP v1 in the existing desktop loop and a Node.js desktop link and operator console under source/arena02/desktop. Acquiring this link observes the controller. Open, verdict, next, skip, finish and restart use ControllerCore under its existing lock. Physical and Android action paths remain available alongside the new path. The historical Arena desktop client still has its exclusive legacy control mode.
- A classic UDP action scopes boot, generation, full question number, token, phase and actor. The same attempt can be judged across its timer expiry. Exact retransmission returns the last outcome with the current snapshot. Conflicting sequence reuse, stale views, and mutations during update or recovery are rejected. Loss of the classic PC transport does not end or reset the question. The receipt lives in RAM for the active desktop session. Android still uses the installed BLE format and is not a participant in the new revisioned transport format.
- No checkpoint structures or serializers changed. The build generator maps the reviewed desktop-runtime digest to the existing persisted ABI. This candidate is for development and retains embedded sequence 2160037.
- Evidence: reports/work-p2/desktop-final.log, client-udp.log, architecture-final.log, native-final.log and controller-final.log. The compiled desktop runtime scenarios cover both operator orderings, exact and modified retry, stale boot and attempt, answer expiry, checkpoint hold, button update, and PC disconnect. The Node client passed a local UDP test with a dropped reply. The architecture smoke and 75 OTA native scenarios passed. The ESP32-S3 build contains the existing checkpoint marker, with APP SHA-256 2e26fb6fbd53d77f8a064fa790a5ea91c81de8e53728561206e50368b764eb53. Physical Wi-Fi, BLE and Windows execution remain unverified.

## Work P2 scoped BLE checkpoint (2026-12-06)
- Android discovers the optional scoped status characteristic (91510019). The lamp emits a 20-byte status frame with the existing UI fields, full question number and 32-bit controller generation. It uses a separate subscription and leaves the original status characteristic available to existing Android versions. The new Android client selects the original format when it discovers older firmware.
- Scoped Android commands carry generation, full question, token, phase and actor. PC and Android compare the common classic context under the same controller lock. A verdict can cross expiry for the same attempt. A previous attempt of the same team is rejected. An exact accepted-command retransmission is acknowledged within the current BLE epoch.
- Android command 0x55 uses little-endian generation at bytes 7–10, full question at 11–12 and scope version 1 at 13. Its packet size, existing ATT sequence and ACK envelope are preserved. Scoped notifications coalesce in the status outbox. Recovery snapshots freeze the same timer over GATT reads and notifications.
- Verified C++ snapshot to Java command to C++ execution, old-format fallback, reattempt and token rollover scope, expired-answer judgment, exact and altered repeat, and GATT discovery, subscription and ACK with Android fakes. Software evidence is in reports/work-ble. The full Arena rules, durable command journal and real radio verification remain open.
- Build and regression evidence: controller-final.log, architecture.log, native.log, gatt-final.log, repository.log and activity.log. ESP32-S3 built with the original checkpoint marker. The development APP SHA-256 is 74e2723f8ac5720d8583aff376574e74a4904060b85d5ce5a87fc0a1ae37b467. Native OTA 75/75 and Android repository/activity 11/11 passed. This build still carries development sequence 2160037. No APK release or OTA activation in this checkpoint.

## Work P2 classic power-loss recovery (2026-12-06)
- The lamp uses separate CRC-checked classic progress records in rotating NVS and LittleFS slots. Stored data includes the full question, scores, completed result screens, attempts and recorded false starts. The stored roster identifier prevents applying scores to a different roster. Classic restoration leaves the lamp in its normal startup mode until the host returns to the game. An unfinished timed question restores to reading, without restoring a winner, a running timer, or queued input edges.
- The existing storage worker captures progress without doing flash I/O in the real-time loop. A score-changing Android command waits for successful read-back before its ACK is sent. The classic PC adapter retains an accepted command while withholding its reply; a retry of that exact command returns acceptance after the checkpoint without applying the score again. Physical score changes are checkpointed asynchronously. Legacy exclusive desktop play and the OTA checkpoint format stay separate.
- The recovery test drives the production storage worker with simulated short writes and reboot. It verifies the surviving earlier slot, fallback to one healthy medium, stale-peer ACK fencing, timer behavior, and manual and final result preservation. A durable Arena event journal and undo are still pending.
- Evidence in reports/work-recovery: final controller build with the existing OTA checkpoint marker, architecture smoke, desktop UDP retry, and 75 native OTA cases passed. APP SHA-256 e1ac574c44315b7f0044abcc20732ea39af34a7d5500db25339a28f14e278ffa. Hardware power-loss and wear tests are pending. The image retains the existing development sequence and is not an OTA release.

## Work P2 public classic projection (2026-12-06)
- Added an independent read-only UDP request/reply to the production lamp transport. The public packet is constructed from explicitly selected public fields, not copied from the operator snapshot. Public polling does not acquire or refresh the operator lease, acknowledge operator cues, or dispatch commands. Legacy operator packets are unchanged.
- BRPUB001 v1, UDP 48539, 64 bytes, little endian. Request: bytes 0–7 magic, 8=1, 9=1, 10=score page 0/1, 11=0, 12–15 nonzero request ID, 16–62=0, 63 XOR checksum. Reply: 8=2, 9=1, 10 page, 11 flags (bit 0 classic active, bit 1 scores revealed), 12–15 echoed request ID, 16–19 boot ID, 20–23 generation, 24–25 question, 26 phase, 27 public team index (1-based, 0 none), 28–29 remaining tenths of seconds, 30 team count, 31–62 sixteen signed 16-bit scores for the requested page only when revealed, 63 XOR checksum. All omitted fields are zero. Blank in lamp mode, legacy desktop-controlled game, or maintenance. Classic projection reveals scores only at final results. A client must discard stale responses, blank on loss and collect pages from the same boot/generation; Arena disclosure events and actual Windows renderer remain to be implemented.
- The native production UDP harness exercises a separate IP/port, malformed packets, absence of lease changes, hidden scores on both pages, active timer, signed final scores and maintenance blanking. This is a scoped public data contract, not authentication or a security boundary for legacy operator endpoints. Full projector privacy and Arena visibility policy remain open.
- Checkpoint binary layout/import/export unchanged; preserved the existing compatible checkpoint marker after reviewing the exact DesktopWifi change. No OTA activation or release.
- Evidence: reports/work-public/desktop.log, architecture.log, native.log, controller.log. Architecture smoke and native OTA 75/75 passed; ESP32-S3 build succeeded (flash 80.6%). Development APP SHA-256 bf5c9ac72ca8b064fcb7b2e57e293c676410aca227ab0ec03e5702b0df713835; existing sequence 2160037 retained, not a published OTA image.

## Work P2 durable classic PC command receipt (2026-12-06)
- Fixed a stop-and-wait correctness gap: a classic PC acceptance previously lived in a volatile lease receipt, which was discarded on disconnect/reboot, and a later command could overwrite it before flash commit. The last accepted PC command now stores its session ID, sequence and exact 16-byte scoped body (including boot ID) alongside the same classic game progress transaction. Exact retry under the original session returns historical acceptance without applying a new transition, including after boot change; altered retry conflicts. Earlier sequences are fenced. New classic mutations and legacy ownership transitions cannot replace an uncommitted receipt. A transient Unavailable while waiting for durability is not recorded, so a client can retry.
- BCP2 extends BCP1 by a 24-byte receipt. The two alternating CRC journal slots retain their generation across migration: a reader validates a legacy slot, translates its payload in memory, and the next normal commit writes the new representation to the other slot. NVS and LittleFS still share the same journal generation. Existing managed OTA checkpoint layout is unchanged; no change to ControllerCore data representation.
- Verified exact and altered retry, disconnect/reacquire, simulated boot identity change, deferred ACK, blocked new action and legacy takeover during pending persistence, torn write, one healthy storage replica, restoration of receipt and score together, and reading/migrating BCP1. The protocol remains a one-outstanding-command classic PC contract; Windows still needs a client that retains the exact request and session over reconnect. Durable Android identity, full Arena command/event history and compensating undo are not implemented by this checkpoint.
- A legacy firmware that only understands BCP1 cannot be assumed to read BCP2 ordinary recovery slots. Do not activate OTA or downgrade on this development checkpoint; migration/rollback clearance remains an explicit release gate.
- Evidence: reports/work-receipt/desktop.log, recovery.log, architecture.log, native.log, controller.log. Architecture smoke and native OTA 75/75 passed; ESP32-S3 build succeeded. Development APP SHA-256 8b947d5751e44de6d03f68204889f5804c15890c06bcc910dedd4d197a62ce6e; existing sequence 2160037 retained, no OTA publication.

## Work P2 classic score journal and compensation (2026-12-06)
- ControllerCore now records actual score deltas for correct answers, wrong-answer penalties and false starts at their existing production mutation points. The bounded 16-entry audit tail has monotonic IDs, question and team index, signed actual delta, reason, and compensation reference. Score clamping is performed before recording. The journal is not a second source of scores. New game or roster identity change clears the tail; legacy full-score-array overwrite explicitly invalidates the tail. No claim of full event history or persistence of old sessions.
- Classic operator action 7 is UndoScore: only latest uncompensated score change, only stable reading/result/final phase, revision-scoped, no rewind of question, attempt eligibility, timer, or old effects. Compensation appends an inverse delta referencing the original event; a second undo is rejected until a new score mutation. Final winner is recalculated. Existing durable PC command receipt covers the action and exact retry. A future full Arena event journal must support richer compensation semantics.
- Operator UDP history op 16 (existing acquired operator session/IP/port), request byte 30 page 0..7, byte 31 version 1; reply kind 4, byte 9 version, 10 result, 11 echoed page, 12..15 sequence, 16..19 session, 20..23 boot, 24..27 generation, 28 retained count, 29 start index, 30 returned count, 31..58 up to two 14-byte records, 59 checkpoint-current flag, 63 XOR checksum. Record LE fields: event ID u32, target ID u32, question u16, actual delta i16, team index u8 (zero based), reason u8 (1 correct, 2 wrong, 3 false start, 4 compensation). This data is not on the public projection. Legacy transport ownership is not authentication; role/authentication and actual Android/Windows UI remain pending.
- BCP3 adds a 229-byte encoded tail alongside score and last command receipt. Both old BCP1 and BCP2 slots migrate in memory preserving generation; next normal write uses the opposite slot. Managed OTA raw ControllerCore layout grows from 7112 to 7376 bytes; new ABI is deliberately distinct, and prior 7112-byte checkpoint imports with empty history. Old firmware cannot be assumed to restore new checkpoints. No OTA activation or downgrade clearance.
- Focused tests cover actual deltas and clamping, false-start deduplication, bounded history and invalid serialization, compensation and repeat rejection, roster/new-game reset, private operator history, BCP1/BCP2 migration, reboot and torn storage writes.
- Evidence: reports/work-score-journal/architecture.log, native.log, controller.log. Architecture smoke, native OTA/checkpoint 76/76 and ESP32-S3 build passed; flash 80.9%. Development APP SHA-256 3c4797ee0f44fcf83d157cc3f2afd91f670b96bbc48ed960a7d1208703fcbf80; sequence 2160037 retained, no OTA publication.

## Work 2026-12-06 — browser-first desktop and classic projector

Owner explicitly chose HTML as primary computer client; ADR-09 supersedes the Windows/Electron packaging assumption while preserving the Work controller authority, original content and privacy requirements. Updated desktop acceptance scope (stable requirement IDs).

- Production applicationServer in Esp32Platform (not the dormant WLED server) now serves /arena/public and /arena/api/v1/public. The HTML is self-contained in flash. The API captures both BRPUB001 pages under a nonblocking runtime lock and serializes the bounded result outside it. No public operator lease, mutations, private scores or configuration data. Maintenance, legacy exclusive control and lamp mode blank the projection. Browser checks framing, version, checksum, page consistency and disclosure; failed request blanks the screen.
- Evidence: bash check-web-public.sh PASS (actual controller C++ vectors into served JS decoder; native production adapter with simulated mutex, redaction and no mutation). Full brainring_s3 development build PASS, 185.24 s, RAM 61.9%, Flash 81.3%; this worktree build includes separately pending Android history firmware changes and is not an exact clean build of this web-only commit. Logs reports/work-web-public/. Original obsolete WLED-route attempt was discarded; final build uses actual applicationServer.
- Limits: classic public screen only; browser operator/authenticated command API, editor, media, full Arena projection and physical Windows/macOS/Linux browser and RF tests pending. Existing configured LAN required for browser path; no installation/Node required. No radio/OTA change, no hardware test, no OTA publication. This development image retains the existing release identity and must not be distributed as that signed OTA.

## Work 2026-12-06 — organizers' LAN, Android journal and upgrade candidate 501

Owner selected the venue router as normal browser transport (ADR-10), not a game AP. Controller starts/stops mDNS brainring.local around reachable configured LAN and maintenance, registers at idle phase, root redirects to the classic public screen. Android Wi-Fi status capability byte 15 advertises the endpoint; Wi-Fi screen offers the numeric address, copy/open, and hides the action for older firmware or an offline status. The lamp remains authoritative and button firmware/radio power policy unchanged. Real venue mDNS/RF and browser tests pending.

Completed the separately pending classic score-history UI and scoped BLE compensation path: 238-byte private read, version and durability checks, exact revision/context undo and confirmed journal export. Last 16 score operations only, not full Arena event log; older firmware/local rehearsal fallbacks retained. Long GATT read and physical reconnection not yet proven.

Evidence: check-web-public.sh PASS; check-architecture.sh PASS (includes cross-language score compensation fixture); tests/run_native.py PASS 22+38+16; WiFiScreenTest + SessionActivityLifecycleTest 12/12; ESP32-S3 full build PASS 251.26s RAM 62.5%, Flash 82.6%. Android APK 501 built; package and signing certificate independently verified against exact published APK 499 (digest 2098b0e67d59a6559890140699d291403e902599098bfbfc8d7e7cd3c2ab650e). APK SHA256 b851ab53cda0ac70496505a4ff5dee03bd6ff551ecf6d6052b026e4d50f6f9c6. Logs reports/work-lan-desktop/. Controller build retains release sequence 2160037: development USB-only, not the original signed OTA bytes. No production OTA or hardware acceptance, full browser operator/editor and Arena runtime remain pending. Do not replace the previous verified release artifacts with this candidate.

## Work 2026-12-06 — GitHub Releases OTA source preparation

Owner requested direct automatic OTA discovery and download from GitHub Releases. Confirmed the source repository is private. Added ReleaseAssetSource shared by production PhoneOtaCatalog and AppInstaller, canonical asset mapping and bounded allowlisted HTTPS redirects; existing signature, version, hash and Android package checks remain unchanged. Added ADR-11 and architecture smoke tests for exact-release mappings, candidate rejection, malicious redirects and legacy compatibility. Architecture suite PASS including full Android Java compilation and new routing test. GitHub transport is intentionally not enabled until an authorized public binary-only distribution repository is provisioned; current OTA origin remains active. No release rebuilt or published, no private source visibility change, no credentials embedded, no approved firmware overwritten. Direct GitHub end-to-end OTA remains unverified.

## Work 2026-12-10 — tournament candidate 531 / 2160048

Owner explicitly requested implementation of the full 530 audit and preparation for a real tournament. The working baseline is exact 530 source commit `d9d01c75f7ceb5a64ffcfc534861e48c538f694d`. Missing WirelessButtons and desktop source files were restored from official 529 commit `04bb834c624ca2ae7cc23c1b17f74e2900560d82`, checked against Git blob hashes. Main history and unrelated documentation are preserved. Source release identity advances to Android 0.4.0 (531), firmware 2160048; this does not approve production OTA or claim physical tournament acceptance.

### Implemented corrections

- Scores, stakes, awards and journal deltas use signed 32-bit values end to end, with checked 64-bit intermediate arithmetic and validation before state mutation. A full default tournament can legitimately reach 163200; the maximum tested configuration reaches 1408000. BLE full-score packets and journal BJ2, UDP journal v2, Android cache/model/UI, Arena ANA2 and ordinary BCP4 recovery preserve exact values. Old 16-bit projections keep their original packet layout and bounded values; unrepresentable legacy history returns Unavailable. Accurate wide scores require a current client.
- Ordinary durable recovery is now one versioned session containing settings, full roster and names, Classic progress/receipt/journal and Arena progress. Both alternating NVS/LittleFS slots carry one generation and CRC; readers select one complete valid record. The worker captures under the runtime lock, validates against a fresh Core, writes and verifies storage, then acknowledges durability. Failed or torn writes retain the last complete generation and keep the new receipt pending for retry. NVS zero-run compression fits normal sessions in the installed partition without erasing historical journals. BCP1/2/3 and ANA1 migrate explicitly. Roster restore order handles cold boot with 8 or 32 configured teams and high active-mask bits. Renaming preserves score and journal identity.
- Arena and Core synchronize immediately after physical, BLE and UDP ingress. Ladder wait-for-hint survives host input and reboot; destructive long Classic gestures are blocked during Arena ownership. Skip closes the cell consistently. Start validates team count, active teams, round arithmetic, ordinary cells, auction position and breaks. Active-match roster/rule structure is locked. Inactive teams do not receive written awards or consume turn/stake/card choices. Zero-value wins, repeated cards, malformed hide flags and final winner correction are handled explicitly. Arena revision remains monotonic across Enter and Defaults.
- The reachable Android modern console implements system media selection with correct cancellation, lifecycle and MIME/URI validation. The browser ignores game shortcuts in dialogs and focused controls. Media blobs persist in IndexedDB; an explicit owner tab and spectator acknowledgement prevent passive controllers from clearing a live presentation. Reopen, reload, transfer of ownership, question change and screen reset are covered. Files remain local to the presentation device/browser/origin.
- Firmware capability parsing accepts real ACCESS_USB version labels while signed OTA name/digest checks stay strict. USB firmware sets the effective anti-rollback floor as well as the stored floor. BRGAME03 maintenance recovery covers Core, raw Arena and desktop state under one CRC; pause/resume shifts both Core and Arena timers. Frozen old Core layouts are imported explicitly. An old BRGAME02 with an active Arena cannot provide missing timer state and remains held invalid; finish old maintenance before upgrading. SettingsRecord validation now allocates its 7504-byte temporary Core on the internal heap instead of the small worker stack. Xtensa stack-usage evidence is 192 bytes for SettingsRecord decode and 320 bytes for the corrected frozen-layout importer; its previous 7568-byte temporary was removed by reconstructing the provided scratch object in place.
- Restored source builds the wireless button and desktop helper. Desktop ZIP packaging uses Python standard library, verifies macOS executable permissions and includes Windows/macOS instructions. A portable regression runner and read-only GitHub Actions workflow accompany the changes. Generated distributables, signing keys and private logs are excluded from source.

### Automated evidence

- `python3 scripts/check-tournament.py`: 79/79 programs PASS (71 lamp domain/runtime/storage programs, five web/desktop checks, one complete radio check, two native signing/migration suites). The native suites contain 84 OTA/runtime and 18 checkpoint-migration scenarios. They exercise actual production handlers with simulated peripherals/storage; this is not hardware acceptance.
- Session tests interrupt every envelope byte, interrupt compressed writes, retain one healthy replica, preserve command receipt/score/rename/undo together, reject malformed records, and exercise the production persistence worker. Frozen old 530 bytes independently verify legacy migration. Deterministic mixed-action scenarios, full tournament transcripts and large-score cases pass under relevant native sanitizer checks.
- Android: production Java/resource/D8/alignment compilation PASS; 59 JVM programs PASS; selected SDK35 Robolectric UI suite 58/58 PASS. System document-provider behavior and physical BLE remain hardware checks.
- Real compatible Chromium with the current lamp simulator: keyboard, media persistence/ownership/readiness, confirmation scope and poll/POST race suites PASS. The media fixture uses a valid PNG; canonical HTML, firmware gzip pages and Android exports agree. Browser tests use real focus, IndexedDB and BroadcastChannel.
- Release counter check PASS (previous 530 / 2160047 to 531 / 2160048). `git diff --check` is clean. Managed checkpoint ABI: `65728fd8114ff198de568a6075f09f27`; all 18 frozen-layout migration scenarios were repeated successfully after regenerating this marker.

### Delivery and acceptance limits

Final image sizes, digests and build results are recorded in the current [tournament preparation guide](../tournament/531-TOURNAMENT.md) and delivered checksums. The current Android package is `com.quizbuzzer.kolyademo.brainring`; established production certificate SHA-256 is `85b8d0700bac8d823403d4060d61a70f754279c4e423d0db92af60f988d498df`, independently verified against the exact published 529 APK. A candidate must use this signer to upgrade that installation. An automatic approval review blocked a command that searched private signing configurations and extracted password values. It did not run, was not retried, and was submitted through the required device review flow. Pending authorized signing, an unsigned APK is explicitly not an installable update; no replacement key or application identity is created.

No lamp or button was flashed; no production OTA package/catalog approval was issued. Real radio arbitration, range, batteries, simultaneous button presses, venue Wi-Fi, Android file-provider selection, projector/audio and power-loss rehearsal require the acceptance steps in the guide. Ordinary unexpected reboot resumes a safe gameplay phase; exact live timers are the separate BRGAME03 maintenance contract. Score Undo compensates the retained last score operation and does not rewind every card/question action; the journal tail remains bounded to 16 entries. Desktop cross-build does not assert execution on physical Windows/macOS.

### Build-tool compatibility follow-up — Python gzip metadata

GitHub Actions run `48488699742` for source commit `6669fc70eaea6d8d2cd02255dfb6190f107aaff7` passed 77/79 checks on the new Ubuntu 26.04 runner. Both failures invoked the same generated-page parity check. Python 3.13+ changes `gzip.compress(..., mtime=0)` header byte 9 from Unix (3) to unknown (255); the HTML, compressed payload and checksum were identical.

The generator now fixes this informational byte to the existing canonical value 3. Complete gzip streams and generated C++/header text were compared through both the local Python 3.12 path and upstream CPython 3.14 compression implementation. Existing `OperatorPages.cpp/.h` bytes remain unchanged; no firmware, APK or desktop artifact is rebuilt or relabelled by this tool-only correction. The previous source/build provenance and artifact digests remain applicable.

## Work 2026-12-10 — 532 firmware option contracts

The owner expanded preparation to every reachable product option. The firmware inventory, ranges, readback, durable acceptance and maintenance restrictions are recorded in [532-FIRMWARE-OPTIONS.md](../tournament/532-FIRMWARE-OPTIONS.md), alongside separate Android/game matrices. This pass preserves 531 atomic session recovery, exact signed32 scoring, signed update validation and the existing wire formats.

- Arena now retains mode/rule ownership through Setup, board, written and final stages: the legacy lamp/startup routes cannot suspend the tournament. Mixed Classic0x47 is rejected throughout Arena;0x46 keeps presentation-only compatibility when wait/answer/autoAdvance remain unchanged. Dedicated0x74 format1 configures wired indicator effect/speed/brightness100 independently, with READ UUID suffix23 and an explicit capability. Its ACK waits for verified ordinary session storage; WLED0x49 remains a staging ACK followed by durable0x4a and fresh profile readback.
- Radio options now commit one BOP1 transaction containing logical slot, physical MAC and all13 target option bytes before updating the two historical keys. Alternating37-byte CRC/generation records are the commit point. Failed replicas keep target RAM/readback and accepted status; boot/idle retry replay the old keys and verified clear marker. New settings/rebinding wait for cleanup. Slot appearance and MAC pull retain their original separate identities; no partition erase or arbitrary roster migration. Host stage-style writes/readback now include stored HOST_ROLE+1; a malformed duplicate read cannot index outside the style table.
- Art-Net winner cues cover all32 teams using the same four repeating winner groups as sound. Presentation-only generation changes (rename/WLED settings/score correction) no longer replay existing winner/open/final cues. A real subsequent attempt still produces its cue. The team metadata stream detects name changes on an existing connection and restarts a chunked name coherently if renamed during transfer.
- Arena pressSeconds edits during Live/Reading now feed the next Open; an active countdown and explicit+15s extension retain their established limit. Active answer/mentor timing remains unchanged by future-rule edits. The only changed ABI-input code is this sync method: no Core/Arena member or serialization changed. Exact source hash4942eef9046a2d934f28d7eea0612dd3 is explicitly mapped to reviewed 531 BRGAME03 ABI65728fd8114ff198de568a6075f09f27; other source hashes remain distinct.

Focused automated evidence: production ingress/boot radio test passes178 byte-cut boundaries (initial and alternating journals), persistent base/pull/clear failures, accepted-target recovery, rebind blocking/identity, legacy fallback, external roster replacement, Host style save/read/reboot and malformed reply bounds under UBSan. Actual current receiver and linked production sender/receiver tests pass. Actual Arena BLE/audio/web mode guards, independent indicator storage retry/cold restore,32-team Art-Net, sound cue routing, name stream and full tournament timer regressions pass. `scripts/check-tournament.py` includes the new radio fault harness; the integrated532 gate/build/UI/browser results are recorded by the release integration pass.

No physical GPIO/RF/audio/projector acceptance, flash/power wear rehearsal or production OTA publication is implied by these tests. Native tests replace peripherals/storage. The signing and source-transfer approval limitations are reported in the release handoff; no alternative signer, application identity, unsigned OTA path or unapproved source export is introduced.

### 532 reproducible native Android integration fixture

`tools/build-native-ui-bridge.py` now builds the two external UI fixtures directly from current `ControllerCore`/`ControllerProtocol`, `WirelessRuntime.cpp` and the actual wireless button `main.cpp`. `tests/native-ui` contains only SDK/stdin adapters. `full_radio_runtime_test.py` exposes its existing source generators through a main guard; its original linked production radio scenario still passes. Build instructions and exact simulation boundaries are in `tests/native-ui/README.md`.

The standalone fixture regression passes under UBSan: two real sender processes complete HELLO/session admission, GPIO down/up, duplicate rejection, queue handoff, wrong/correct verdicts, score and next question, with20 actual radio frames. Malformed Core commands reject, repeated accepted verdicts do not score again, and an old DOWN does not revive the previous question. The fixture emits no invented game state or radio ACK. Its minimal BLE WRITE wrapper reports Core admission; production durable storage/ACK, NimBLE, RF timing and hardware are covered separately or remain physical acceptance steps. Android observer/UI results are recorded by the final Android gate, not inferred from this native smoke.


## Work 2026-12-10 — 532 complete option and operator integration

The owner requested a complete pass over Android and all current product options. The four linked option matrices in [532-TOURNAMENT.md](../tournament/532-TOURNAMENT.md) enumerate reachable controls, real handlers, validation, confirmed state and recovery rather than counting dormant code as a working feature.

- Android exposes the missing Classic rules, separate local rehearsal entry and bounded JSON import/export, local question-title editing, ordinary WLED lamp entry, independent indicator settings and the existing signed `.brota` route. Rehearsal model/backup/cache commit before publication, failure keeps the old game, and scoped confirmations cannot undo a newer action. Document I/O is cancellable/bounded and does not announce success before close. APK download percentage uses long arithmetic.
- Connected Classic rule changes use a MAC/lease-scoped draft and the narrow 0x46/0x47 route. Settings Save, navigation Save, Save+NewGame and dashboard limit must retain the authoritative game until settled ACK and fresh readback. Storage NACK preserves the candidate for explicit retry; Activity replacement does not replay it automatically. Settings, audio, Art-Net, wireless, team and lamp editors retain drafts on failure and reject stale session/dialog results. Rendering a readback or changing a WLED profile cannot seize Arena mode or rewrite unrelated rules.
- Canonical web setup uses independent row drafts and compares each baseline with real readback. Saving one row cannot clear another; conflicts from another operator are explicit; lost POST replies reconcile without repeating the action. Active written/stake/bid drafts are separately scoped to the game/question/stage, reject blank/fractional/out-of-range numeric input, preserve other rows and guard transitions. All six live timer controls are reachable. Existing countdowns/extensions remain intact. Poll/ACK ordering no longer leaves buttons disabled or replaces a clicked Start during an unchanged poll.
- The projector guidance points to the real localhost helper or manual window movement. BibleArenaLocal1.0.2 validates target host/port, saves via atomic rename before changing the live target, detects its own existing process with a bounded identity check, rejects conflicting listeners and retains an explicitly selected lamp rather than silently discovering a different one.
- Android UI tests now enumerate all runnable classes, record SDK selection/manifests and support isolated build directories. Old fixtures were updated to actual current protocol opcodes, package/certificate and layout contracts; actual GATT callbacks are used for session hydration. No missing native integration class is silently skipped. The reusable native bridge now builds from the current button and receiver/Core sources and is included in portable CI with UBSan.

Final local portable gate: **84/84 PASS**, including the standalone two-button native bridge and the production radio/storage/OTA/checkpoint suites. Final real Chromium gate: **9/9 PASS**, including independent setup/active drafts, keyboard/media/confirmation/poll races, Classic, HTTP failure recovery, localhost stage helper and a two-operator full36+4 tournament with hidden public data and return to Classic. Go tests and Windows/macOS1.0.2 cross-build pass. Both ESP32-S3 images fit the existing partition maps; exact final digests and build limits are in [532-BUILD.md](../tournament/532-BUILD.md).

Final Android evidence on the frozen 532 production source: **632 unique UI invocations, zero failures**. The complete inventory of 78 runnable classes passes **622/622** with Robolectric 4.16.1 on actual SDK 23/26/32/35/36 runtimes; a separate Robolectric 4.18.1 SDK 37 run passes **10/10** (`ActivityModernTest`, `BleFrameworkContractTest`). These final groups do not overlap by SDK. Both external native lamp/button UI integrations are included in the 622, each with 20 actual radio frames through current production source and explicit SDK/GPIO/storage seams. **60/60 JVM model programs** pass. Runtime SDK support is recorded separately from compile API 37; no missing runtime or native fixture is skipped or relabelled as another SDK.

The final negative cases include durable-storage NACK followed by matching RAM readback, an Android ATT callback still pending after NACK, explicit retry without automatic replay, a MAC-scoped connected rules draft surviving Activity replacement, stale editor/session callbacks and cancelled or failing document providers. The model remains authoritative until confirmed controller readback. The full runner records class inventory, actual SDK filter, Java/test source SHA256, dependency/resource/fixture hashes and the exact JUnit command. Results are `ui-532-all.log`, `ui-532-sdk37.log`, `jvm-532-release.log` and `532-android-validation-summary.json`; reproducible commands and boundaries are in [532-ANDROID-OPTIONS.md](../tournament/532-ANDROID-OPTIONS.md).

Fresh resources, all 134 production Java files, D8 and alignment checks pass with the exact official compile API 37 JAR. The final Java source hashes match both final UI manifests and the APK build manifest. Canonical Android web assets match final `OperatorPages.cpp` SHA256 `e70f713a8a0ba25e575bfca126606e8bb8302c831b310b5b60cd52cc71970f54` byte for byte. The final **unsigned, non-installable** `BrainRing_Android_0.4.0_532_UNSIGNED-NOT-INSTALLABLE.apk` is 558333 bytes, SHA256 `c3e4cbacdedd2284c8782c141695a60ef57019358f73019afee34201dbe0baa0`; it replaces the provisional build evidence, not a signed release. No signing credentials were accessed or substitute key generated.

The final builds run locally. A separate source-transfer request to zoom-vnic was blocked by automatic approval review; that transfer was not executed or bypassed. The earlier private APK signing-configuration search remains blocked. The unsigned APK is not an installable update; no replacement key/package, production OTA package/catalog or physical acceptance is implied. Actual USB/NVS/RF/GPIO/battery/phone/provider/projector/OS checks remain the explicit equipment rehearsal in the tournament guide. The historical arbitrary JSON/JSONL scenario editor is not the current fixed tournament engine; local Classic rehearsal JSON is documented separately.

## Work 2026-12-10 — 533 scenario integration and complete semantic repair

The owner explicitly requested implemented fixes and semantic reading of working code/comments,
not another readiness report. The review inventories and concrete defects are recorded in
[533-ANDROID-REVIEW.md](533-ANDROID-REVIEW.md), [533-FIRMWARE-REVIEW.md](533-FIRMWARE-REVIEW.md)
and [533-WEB-DESKTOP-REVIEW.md](533-WEB-DESKTOP-REVIEW.md). These identify actual reviewed paths;
vendor code and missing original media are not claimed as reconstructed project intent.

The previously disconnected generic editor now has a production controller path beside Classic
and fixed Bible Arena: validated Package, pure Engine, transactional Library, Service, compact
Journal, combined Checkpoint, physical HostGesture, explicit private/public projections, HTTP/TLS
adapters and RuntimeLoop/SettingsRuntime integration. The route is `/arena/scenarios`, with the
existing BrowserAccess authority. No second pairing authority or client-owned scoring was added.
Seven question types, layered rules, bounded32-team/300-question packages, ability effects,
manual verdicts, numeric/auction settlement, full-question replay compensation and rehearsal are
controller decisions. Immutable source SHA, boot/session/revision scope and a persisted bounded
command ledger fence old/duplicate commands. Library uploads use device+attempt+base on every
chunk; partial transfer cannot replace the existing package.

Ordinary persistence now stores the original SessionProgress prefix, generic Game and command
ledger in a BRS2 envelope with checked generation/CRC and read-back. Source and compact BRJ2
journal are validated on recovery; speculative suffixes are truncated to the confirmed checkpoint.
Missing source yields a technical pause; corrupted committed data blocks ordinary mutation and
preserves evidence until explicit new start. New-record corruption cannot fall back silently to
stale532 scores. Running timers are captured on a copy and recover paused.9600 awards consume
201616 bytes in300 batches. History is bounded/chunked and two ArduinoJson string-lifetime bugs
found by real browser export are covered by regression tests.

Classic fixes include same-question Retry without score/history loss, refusal of all-blocked Open,
clean removed roster state, updated final winner and shared radio/pairing admission. Generic host
intent tolerates only the precise current-answer expiry transition, rejects unrelated revisions,
and uses250ms debounce plus1500ms guard only after verdict/skip. Team names consistently admit
40 Unicode codepoints/96 UTF-8 bytes; older Android writes remain capability-gated.

Android now uses document/generation-scoped HTTP replies, exact bounded byte transfer, system
text-document import/export and native queued cancellation. A late READ cannot regress a newer
NOTIFY. Stale button/settings confirmations reject against current MAC/connection/generation.
The visible signed `.brota` entry now uses the existing authenticated LAN uploader rather than
rejected legacy BLE image opcodes; signature/role/version checks and explicit activation remain.
Button StagedOta reconciliation handles proven USB replacement/rollback without advancing the
acceptance floor or treating storage errors as success. Active generic gameplay blocks local OTA,
button transfer and activation, including the asynchronous checkpoint admission race; active OTA
work also blocks scenario start. A merely cached verified file does not block normal play.

Canonical web handles drafts, typed editor values, cancellation, multi-client conflicts, finished
history and32-team Classic results. Public DTOs allowlist disclosed content; media elements survive
score-only polls and stop on disconnect. The browser caught a focused-button destruction race:
a later Space could become Next. Unchanged-revision polls now update timer anchors without
replacing controls; the regression waits900ms before keyboard activation. The local PC helper
retains an explicit lamp and validates cross-origin mutation before proxying.

Final evidence: host80/80, web9/9, real Chromium11/11, radio3/3; actual signed staging/button26,
managed/checkpoint60 and frozen migrations18; scenario Engine6/Service6/Host4 UBSan groups.
Android final production Java passes61 JVM programs, all79 UI classes pass639 cases on SDK23/26/32/35,
and an independent SDK36/37 group passes18. Targeted retries are not counted again. Android resources,
D8, official compile API37 and alignment pass; current Windows/macOS1.0.3 cross-builds and Go tests pass.
Final artifact checksums and environment boundaries are in [533-BUILD.md](../tournament/533-BUILD.md).

Lamp2160050 fits the unchanged app slot: raw BIN1766192/1769472,3280 bytes spare; static RAM119268.
LTO is enabled at compile and link; pinned canonical minification and a single shared asset definition
avoid duplicate bytes. The unstarted WLED legacy WebSocket server is excluded; BrainRing HTTP/TLS is
unchanged in ownership. Large history scratch moved to TaskMemory, reducing the real scenarioWeb
frame2512→1488 bytes. This does not establish hardware stack high-water or RF/heap/power robustness.
BRGAME03 fields/codecs are unchanged; exact reviewed source hash0bb2664e753f8dbd5f25e8378f686020 maps
to ABI65728fd8114ff198de568a6075f09f27. Active generic sessions cannot use that older maintenance codec.

The final APK533 is explicitly unsigned and non-installable until signed with the established
production certificate. No alternate key, production OTA approval or physical flashing occurred.
The original four ARENA-card effects and complete original media archive remain unavailable;
configurable examples remain labelled templates. The owner subsequently explicitly authorized
source publication and the full release in the existing private oskardev-hub/BrainRing repository.
The recovered local commit is 0d1897b69fb7e75f0ebb6b7b894559ab4010a1e7. Its final artifact and
verification-manifest hashes match the recovered source. Publication preserves the remote main
history and other repository files; the repository visibility and signing identities stay unchanged.

## Work 2026-12-10 — original board workflow and presentation

The owner supplied the original «Покоління 12–18» archive and clarified that the
priority is preserving its category/price grid, deliberate question selection,
question/answer view and return to the same board. The generic scenario console
at `/arena/scenarios` now follows that structure, with full-width board pages,
teams below, focused questions and a separate host-answer disclosure. It keeps
ScenarioService/Engine as the authority; fixed tournament and Classic rules
were not replaced with a browser-owned game. See [ORIGINAL_BOARD.md](../arena/ORIGINAL_BOARD.md).

Board mode no longer uses `next` as a return or automatic cell choice. An untouched
selection uses `unselect`; resolved questions use the current `block`; an active
question requires confirmation, then `question.close` and a freshly scoped `block`.
The continuation checks boot/session, question, block, phase and acknowledged
revision. A physical press or another operator changing state during confirmation
prevents stale closure. Sequence advancement, scoring, persistence and command
deduplication remain existing controller decisions. Local answer disclosure does
not reveal an answer to the audience. Host/answer media stay inside that disclosure.

The original mystery cells use additive, allowlisted projection fields. Only the
literal `?` and strict `hide_points:true` cross the boundary; unknown extensions,
arbitrary labels and host notes do not. Existing tuple prefixes are unchanged.
Older controller versions retain normal prices and the operator can read display
metadata once through its existing authorized scenario download. The public screen
never downloads that private package. Exact public labels require the updated
projection. The original final all-team stakes remain explicit manual settlement
in the separately delivered content package; opponent-blocking cards are not
claimed as implemented generic effects.

Validated content: exactly 40 original questions, two complete 5×4 boards and all
12 byte-identical question images. The original numbers category remains buzzer
questions; clue prices are 400/300/200/100; the time-machine category retains 400
for every row. The JSON passes the published APK534 validator with zero errors
and warnings and survives its JSONL round trip. Imported/saved/started the package
through the real UI and prepared all 12 images; an image rendered on operator and
public pages. Source ambiguity remains explicit in host notes. No private portraits
or introduction videos were copied into the scenario package.

Local verification on canonical minified content:

- `scenario_board_e2e.cjs`: PASS against the current C++ lamp simulator and real
  Chromium. Covers two fields, selection/unselect, guarded active close, stale
  confirmation after simulated physical press, resolved return without `next`,
  private disclosure/public reveal, keyboard focus, polling retention and 412 px
  layout. Included in the normal browser gate.
- Existing `scenario_e2e.cjs`: PASS for import/editor/save conflicts, sequence,
  numeric/auction scoring, media caching, focus, duplicate/stale commands and history.
- `scenario_client_test.cjs`: PASS. Native `scenario_projection_test.cpp`: PASS,
  including invalid presentation values, original privacy cases and both new fields
  on all 300 questions with 32 teams inside the bounded projection.
- Original-content browser run: 40 questions/12 images, zero page JavaScript errors.
  At 1440×900, all four board team cards fit. Question toolbar bottom 312.69 px and
  host-answer summary bottom 780.17 px are above the action dock at 798 px. At
  412×915, the board and expanded notes have no horizontal document overflow.
- Both canonical asset generators and their `--check` pass. Android's complete
  `export-operator-assets.py` passes. All 17 gzip payloads decompress to their exact
  canonical inputs. Repeated compressed bytes are deterministic; whitespace and
  JavaScript syntax checks pass.

To respect the tight flash budget, both firmware web generators share pinned
Zopfli0.4.0/15-iteration compression with a zero timestamp and fixed gzip header.
This changes compression only, not decoded pages or the Android exports. The build
dependency is lazy and explicitly installed by CI into RUNNER_TEMP using the same
Python interpreter as the gate. Final gzip payloads: scenario62026 + fixed52316 =
114342 bytes, only794 bytes more than release533's113548. This saves about4.2 KiB
compared with regular gzip on the changed pages. It does not prove a full BIN fits.

Source is based on the verified release head f8f3e805df4d99cb173e1d2e78fa35f57c71038e
(Android versionCode534). At preparation time main d75d2a2b2789486d589faf2b10bf6e8ef5bc42b1
was a direct ancestor, so the release fixes can be preserved without rewriting
history. An attempted transfer to zoom-vnic was rejected before transfer; testing
and generation were completed locally instead. No APK/BIN, signing identity,
firmware sequence or production OTA catalogue was changed. Pixel8 Android17,
BLE/radio stability, physical lamp/display behavior and final device-image size
remain unverified; no hardware fix or new installable release is claimed.



### BrainRing Original Show web integration

Integrated the operator's newer game library and setup wizard into the current
lamp/Android web sources. The version-2 browser database migrates the previous
single-game store. Exported games carry a stable library ID so the lamp's
audience projection can select a matching local game. The projection exposes
that ID alongside the existing limited view, while wagers, score drafts and
unrevealed answers stay outside the audience payload.

The controller still decides which press counts and when the button window
closes. The operator and hall render the same timer from controller snapshots.
The countdown keeps its DOM node and stops at zero. The answering team lights
the hall background only while it has the floor. The question and team row
keep their positions. The hall honors the browser's reduced-motion setting.

Verification on the local C++ lamp simulator with Chromium:
- Original Show smoke passed pairing, import, wizard, a separate browser
  profile for the hall, countdown, false starts, winning press, reduced motion,
  answer reveal, stale document revision, points, timeout and resume.
- The full-show and editor regressions passed 26 and 10 assertions, including
  card effects, auction, final scores, restart recovery and live editor changes.
- A full visual walkthrough captured the library, wizard, question, answer,
  cards, auction, presentations, dice, the finale, prizes and intro video.
- The 98-check portable gate passed. The final Android asset export and all
  three Android original-mode bridge tests passed. The final shared web pack
  is 60,169 bytes under the 65,536-byte limit.

Still to verify on hardware: physical buzz ordering and false starts, the
hall's readability and motion on the projector, Android WebView and connected
use, the lamp's memory and Wi-Fi stability under the hall/pult workload, and
lamp power-loss recovery. No installable firmware or APK was built or delivered.

### Release 535 web-sync follow-up

Base: `release/535-web-sync` at `d1f28203da9688816a7cbd4bd7b493c2afefcf1c`.
The archived working snapshot matched the 1,037 files in the supplied
535 source ZIP. Git blob IDs for the thirteen edited existing files also
matched the immutable GitHub commit. Work took place in an isolated copy.

- The native Original Show operator now starts the existing v2 browser-access
  request when no paired cookie exists. It displays the comparison code, opens
  the existing native approval screen and waits for approval before rechecking
  operator access. The audience cannot open that approval screen.
- A background Bluetooth disconnect and radio restart now keep the existing
  bounded recovery rounds for a remembered controller. The test reproduced
  early abandonment before the change and exercises the end of the deadline.
- The firmware leaves DHCP time to renew on an associated router link. A loss
  of association during that renewal now starts the ordinary backoff promptly.
  Tests verify that loss of IP prevents router traffic and that reassociation
  remains deferred during active gameplay.
- The paired, digest-pinned hall web pack rechecks the lamp after transient
  LAN errors within the existing bounded retry schedule. Each retry checks
  readiness before sending bytes, including after a lost upload response.

The headless stage test exits document and browser fullscreen before resizing
the test window. This is fixture setup for the mocked external display.

Local evidence: 98/98 portable checks, 62/62 Android JVM models, Chromium
Original Show operator/hall smoke and Chromium native-bridge first access,
plus the historic signed button transport suite (29 model cases).
All 138 Android Java sources compiled against API 37 and produced DEX.
The exported web pack was 60,818 bytes. The rebuilt ESP32-S3 lamp APP
was 1,760,208 bytes, leaving 9,264 bytes in its unchanged 1,769,472-byte
OTA slot. The partition-table binary matched the 535 build. Both button
profiles rebuilt to 788,848 bytes each with 1,310,720-byte OTA slots.

Development binaries retain their existing sequence numbers. The signed
manifest is separate from the APP bytes, and its verified hashes bind the
exact lamp image and one exact button variant. A new rollout needs a fresh
sequence, the production approval signature, and exact device-test
attestation. Pixel 8 foreground/background behavior, DHCP after actual
router/Wi-Fi loss with live ESP-NOW buttons, and OTA activation, reconnect
and power-loss recovery on real hardware remain unverified.

### Original Show score recovery after 536

Baseline `release/536-integrated` at `5d295d4a10b944cdd6181a018b35434cf62e6826`,
tree `d795dd08dc6812f7c78f7b747617f3f19563f1a0`. Reconstructed all 1,045
tracked blobs and verified the recursive Git tree hash. This commit omits
`web/original/index.html`. Restoring the canonical entry from the earlier
private source archive reproduced the exact baseline generated assets before
changes (`arena_web_build.py --check`).

When the score command reached the lamp and its HTTP response was lost, the
operator could see the old revealed question and score it again. Reproduced
200 becoming 400 through the Android JavaScript bridge in Chromium with the
release-derived C++ lamp simulator. For firmware advertising `scoreDoc`,
the revision-checked document write now applies validated score deltas and
stores the next screen and history under the same runtime lock. A stale
revision applies neither change. The operator waits for a fresh lamp snapshot
after a lost response. It does not resend the action. A wrong-answer verdict
from a new client references the controller generation. Replaying it after
the answering team changes leaves the new team in control. Older firmware
still uses its existing score command and does not gain these guarantees.

The Chromium match verified loss before send and after receipt, stale
replay, an intervening queued team, reload, both scores and the winner on
the separate hall page. The Android socket and hardware were modeled. The
production Original runtime fixture verified that both the document and
score survive together in the last complete checkpoint and that an
interrupted checkpoint write preserves the earlier one. The portable gate
passed 100/100 and Android JVM suite passed 62/62, including BLE background
retention and bounded reconnect. Android export and the regenerated lamp
manifest agree on a 61,116-byte web pack.

The signed OTA host models exercised activation, rollback, interrupted BLE
and Wi-Fi transfers, and persisted checkpoints without changing a channel.
Physical advertising and reconnection after the lamp reboot, real switch or
router interruption, and behavior on the Pixel 8 and projector remain
unverified. No production rollout or device build was performed here.

## Candidate Android 537 and firmware 2160053

The candidate is based on release/536-integrated (5d295d4a10b944cdd6181a018b35434cf62e6826) and includes the Original Show revision-checked score and document transaction. The WebPack endpoint serves verified 60,249-byte and 60,818-byte fallback packs. It accepts the 61,116-byte pack through native negotiation and verifies each exact SHA-256 before writing to LittleFS. A successful upgrade keeps in-flight asset responses valid and keeps the current pack active when an older Android reconnects.

The host regression reproduced Android 536 rejecting a lamp that advertised only 61,116 bytes. The exact 535 and 536 Android pack selection code could provision lamp 2160053 after the fix, and Android 537 could provision lamps 2160051, 2160052 and 2160053. Mixed operator and hall versions completed a match in Chromium with scores 150:200. The full 537 pair also passed loss before a score request, loss after commit and duplicate delivery. The separate hall converged on the lamp's score and match state.

The Android 537 package was built and aligned using compile SDK 37. The release signing configuration was unavailable in this environment. Physical Pixel, radio, LittleFS and OTA activation remain outside this run. Tests and build logs are kept with the candidate handoff.
