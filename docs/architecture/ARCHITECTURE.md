# BrainRing architecture v1 — proposed decision baseline, 2026-12-01
Baselines: Android 498, controller/button 2160036. This is a migration candidate, not an approved OTA release. Preserve wire compatibility and persistent formats until a separately reviewed migration. No published files changed.

## ADR-01: One authority per state domain
Accepted in design: controller owns connected-match rules, ordering, score, phase, deadlines and device configuration; phone owns presentation, preferences and explicit local rehearsal. Server owns immutable release artifacts, not live games. Buttons own physical input and local power; controller owns team binding and authoritative feedback. No shared mutable state across module boundaries. Commands carry session/sequence and receive explicit outcome; snapshots carry generation and round, ordered by controller revision. Duplicate commands must not mutate twice; unknown outcomes trigger query/reconciliation rather than replay. Local rehearsal and remote match are disjoint. Keep ControllerCore and Game implementations initially, with shared conformance vectors, not a risky JNI rewrite.

## ADR-02: Controller realtime and IO
Use a single writer for game state, eventually a controller event loop with bounded ingress from BLE, radio and GPIO. Record clock domain and event timestamp; never compare remote clocks without synchronization. On queue saturation expose telemetry and deterministic handling; never silently award a different team. All slow I/O (flash, network, audio decoding) must have bounded work outside game-critical sections. Separate rendering, audio and notification consumers from rules. ESP32 memory stays bounded; no unnecessary task proliferation. Retain existing wire protocol and storage while extracting boundaries. Milestone: game remains autonomous under UI loss, internet loss and slow consumers.

## ADR-03: Radio and network ownership
ESP-NOW needs Wi-Fi RF; infrastructure STA association and radio availability are distinct. NetworkControl owns persistent router settings and published configuration snapshot; other modules cannot write it. Future RadioCoordinator arbitrates shared channel and exclusive maintenance leases: idle, gameplay, scan, infrastructure, OTA transition. BLE session lifecycle independent from game phase. Avoid implicit transport switching during active question. Maintain router association behavior of baseline in first change; later energy policy is explicit and measured. Wired/wireless selection explicit. Test radio collisions, reconnect, packet loss, wrong/stale epoch, channel change and load. Security migration: authenticated device pairing and messages, versioned capability negotiation and replay protection; old devices must not silently downgrade protected sessions.

## ADR-04: Android session and presentation
A process-scoped session repository/service owns BLE connection, command queue and lifecycle, not Activity. Immutable view state via a unidirectional flow; Activity and screens only render and dispatch intents. Transport operations and OTA use explicit executors; no UI thread network/disk. Use existing Java and native widgets first; avoid a UI framework rewrite. Keep geometry stable during status change; measure actual frame timing on target phone. Local rehearsal uses isolated repository and shared vectors. First migrate one screen, then connection ownership, then other screens; no parallel competing owners.

## ADR-05: OTA transaction
One orchestrator with operation ID, target role, compatibility, progress, explicit owner, cancellation and deadline. States: IDLE, PREFLIGHT, DOWNLOAD, VERIFY, STAGE, CHECKPOINT, ACTIVATE, BOOT_VERIFY, RESUME, COMPLETE; FAILURE, CANCELLED and RECOVERY are explicit outcomes. Preserve signed manifests, target identity, anti-rollback and staged activation. Retry transport only within same authorized transaction; verify outcome before retrying activation. Controller owns flash/checkpoint truth; UI reflects truth. Do not reboot controller in active scoring transition; keep other buttons playable only when radio/channel guarantees allow it. Persist resume state and verify boot before claiming success. Approved rollback requires explicit authorized compatible image; never bypass signature/anti-rollback. Existing automatic button updates remain subject to power/availability/round guards.

## ADR-06: Button firmware
Extract pure contact, debounce, power, indicator and radio session state machines from main.cpp; retain platform adapters for GPIO/ADC/RMT/ESP-NOW/NVS. Sleep/wake state and charging state are independent, with explicit arbitration with OTA. No sleeping with unsent accepted input. Do not claim exact current or SoC without hardware measurement. Verify wake latency and charger states on actual board.

## ADR-07: Release engineering
Canonical workspace with source revision, pinned toolchains, protocol fixtures and reproducible build manifests. Role-tagged signed artifacts, atomic catalog update and retention (current + 3 previous firmware releases unless owner changes policy). Telegram archive for source/artifacts per owner workflow; no unnecessary local historical copies. No production OTA publication from architecture branch. Gate on complete required test suites, build/signature checks, evidence labeled by environment; hardware-unverified releases remain candidates unless explicitly authorized and labeled. Audit rollback/restore before activation.

## ADR-08: Test and observability
Unit tests (pure algorithms), cross-language conformance, integration (actual runtime with simulated peripherals), full binary/Android integration when feasible, then physical tests. Deterministic event logs keyed by operation, device, session, generation and round, monotonic timestamps; redact credentials. Fault injection: BLE disconnect during each OTA phase, duplicate/late radio, lost ACK, NVS/flash failure, power interruption, pressure, low heap, channel change, app background/destruction. Keep recorded seeds and exact failing traces. Report per-layer coverage rather than inflated scenario counts. Hardware gates: latency distribution, fairness under simultaneous presses, RF range, power, frame timing, OTA recovery; no synthetic pass substitutes for physical evidence.

## Migration gates and status
P0 (started): network single owner; build native test baseline; no wire/persistent schema changes. P1: canonical state/event contracts and game conformance; extract one Android screen and service ownership with lifecycle tests. P2: unified OTA orchestrator over existing verified protocol; exhaustive transition and restart tests. P3: controller ingress/IO ownership and button state extraction; compatible authenticated radio migration. P4: real Android/ESP32 integration and hardware benchmarks before release. Each step uses a small reversible patch, baseline comparison, test evidence and no unrelated cosmetic churn.

Initial candidate deliberately preserves router setting behavior. Actual Wi-Fi energy policy, protocol security, service lifetime and OTA redesign remain unimplemented until validated in their own stages.

## Implementation evidence: Android foundation
- Extracted UpdatePhase transition/restore/timeout policy; existing plan uses it.
- Shared UpdateLane predicates across legacy updater, notice, activity and manual plan. This is not yet exclusive transactional ownership.
- Immutable ControllerSnapshot adapter at the UI boundary; full state repository and service ownership not yet migrated.
- Android source compilation passed; 169 transition combinations and snapshot test passed. No APK assembled, signed or published.

## Implementation evidence: OTA operation lifetime and transport UI boundary
- OperationEpoch invalidates retired manual OTA callbacks; checks expected phase and Activity destruction. Applied to APK progress/completion and lamp/button asynchronous exchanges. Reject button start when OTA HELLO is not accepted, and distinguish an unconfirmed start from a known rejection. Manual plan admission includes busy BLE OTA lane.
- TransportEvents detaches all five UI callback types at Activity destruction; MiniBle uses application context. This prevents late transport callbacks to the destroyed UI, but does not yet move persistent connection ownership to a service or support Activity destruction mid-transfer.
- Architecture smoke and new operation lifecycle tests passed. Not full release gate, APK packaging or physical tests. No publication.

## Manual V2 run: process ownership migration
See V2-MIGRATION.md for reopened acceptance matrix and reproducible test evidence. The real MainActivity path now acquires/releases a SessionRepository lease. A2 is not the end of the Android migration.

## Manual V2 run 02: transport-specific foreground lease and history
See V2-MIGRATION.md for evidence and remaining gaps. The active UI path uses session-specific listeners and historical events drain only on real GATT hydration. Service lease is now connected to repository ownership, not just a notification, but continuous background operations and OTA/state ownership remain unfinished.

## Manual V2 run 03: domain and persistence separation
ControllerSettingsReducer handles actual domain frames; current transport snapshot and game command admission belong to SessionRepository; GamePersistence serializes both recovery domains across UI lifetimes. UI still holds mutable Game/settings and several transport/configuration paths, so Android gate is not complete. See V2-MIGRATION.md and reports for evidence.

## Manual V2 run 04: roster and session command path
TransportEvents owns TeamRosterState, including bounded gap telemetry and name assembly. SessionRepository admits team and configuration commands and owns removal confirmation and reconnect scheduling. MainActivity/TeamScreen still hold mutable display/draft state and UI-derived permission policy. See V2-MIGRATION.md for passing regression evidence and unfinished work.

## Manual V2 run 05: APK transaction
ApkUpdateJob and AppInstaller now own the actual APK download/verification/handoff independent of Activity; UpdateLane, MainActivity, ManualUpdatePlan, SoftwareUpdateScreen, OtaNotice and ConnectionService consume that state. Firmware OTA still uses legacy Activity-owned jobs, so this is not a unified OTA engine. See V2-MIGRATION.md for test evidence and remaining limits.

## Manual V2 run 06: one update admission owner
UpdateCoordinator replaces per-screen registries for six categories of update jobs. It grants/revokes exact operation tickets. Existing firmware runners are still bound to Activity, and durable journal/verification are unfinished; see V2-MIGRATION.md.

## Manual V2 run 07: durable critical commands
OtaCommandJournal is integrated into actual activation and manual button-start paths. BUTTON_WAIT persists before sending and restores as read-only reconciliation, without replaying commands. Aggregate controller telemetry is not per-button installed-version proof. See V2-MIGRATION.md for evidence and limitations.

## Manual V2 run 08: read-only per-button OTA evidence
New controller capability and operation 41 expose captured bound roster and fresh version/boot telemetry by MAC. Android persists requested identities with operation UUID and reports exact/newer/older/unknown. Existing signed transfer/boot gates unchanged. Full controller build passed; evidence is not operation-specific attestation. See V2-MIGRATION.md.

## Manual V2 runs 09–10: loop-owned commands, asynchronous settings work
BLE command and lifecycle state mutations move into loop-owned dispatch, with bounded epoch-tagged ingress. Settings journal and team store save run on the existing shared OTA worker; loop owns snapshot/result/ACK. Full ESP32-S3 build passed. Not all I/O is isolated and actual real-time latency is unverified. See V2-MIGRATION.md.

## Manual V2 runs 13–14
Controller custom PCM read now uses the shared worker, LED projections avoid copying full game state. ButtonContact and ButtonDelivery replace loose contact and edge queue state in actual button firmware. OTA entry/exit clears old game input and exit establishes a new radio session. See V2-MIGRATION.md for verified build/test evidence and remaining work.

## Manual V2 run 15
ButtonRadioLane centralizes button TX admission, driver lifecycle, destination check, restart cooldown and RX epoch; ButtonChargeRuntime owns charge-only activation and critical-cell observation window. Current SDK callback correlation is not a unique wire-level TX ID. See V2-MIGRATION.md.

## Manual V2 run 16
RadioCoordinator gates controller Wi-Fi mutations across router maintenance, phone OTA, button AP OTA and channel restoration. Existing async scan/association gates remain; BLE and ESP-NOW traffic still share physical RF. Normal LAN output excludes temporary OTA interfaces. See V2-MIGRATION.md.

## Manual V2 run 17
Radio Slot tracks accepted contact separately from live hold. Button OTA authorization binds fragments to one session and image, queued packets to binding epoch. Signed native fixture executes current production staging and button queue/loop with actual baseline signature, simulated hardware. This is not full authentication of radio input or hardware proof. See V2-MIGRATION.md.

## Manual V2 run 18
Receiver neutral cancellation is scoped to suppressed contact; conflicting repeated DOWN remains invalid. Queue overload cancels ambiguous input batch and host hold, requires neutral contact before resuming. Current native receiver fixture and refreshed 148 Android tests passed; full-device integration still outstanding. Owner goal is all eight gates VERIFIED with reproducible evidence, not merely a percentage. See V2-MIGRATION.md.

## Manual V2 run 19
Native linked test exercises actual button loop and controller wireless receiver via a simulated bidirectional radio and peripheral SDK. Button RMT output no longer waits for driver readiness in a contact loop; pending frame service and rail timeout/recovery operate incrementally. Physical LED/RF/power behavior and full game/OTA/Android integration remain unverified. See V2-MIGRATION.md.

## Manual V2 run 20
Confirmed Wi-Fi staging uses a process-owned update runner, exact ticket-pinned transport, independent Handler and weak UI attachment. Explicit disconnect cancels; Activity replacement retains progress. Detached completion records diagnostic result, not install proof. Activation/manual plan and real network/device validation remain open. See V2-MIGRATION.md.

## Manual V2 runs 21–22
ACTIVATE holds a process update ticket and transport pin only after durable submission, survives Activity replacement, records response/timeout independently, and retires unowned transport on detached terminal outcome. Manual preparation plan may reattach only to matching live staging runner; no automatic restart of missing runner. Full Android 148 + repository 6 tests passed after fixture and lifecycle corrections. See V2-MIGRATION.md.

## Manual V2 run 23
SignedFirmwareUploader has process-pinned confirmed transfer lifetime, acknowledged cursor, verified local envelope and weak UI adapter. Current controller deliberately refuses old direct BLE BIN commands; current UI does not expose the legacy uploader. Its tests cover compatibility response handling, not a deployed BLE image path. Prioritize active Wi-Fi OTA and ManualUpdatePlan; see V2-MIGRATION.md.

## Manual V2 run 24
ManualUpdatePlan is process-owned with attach/detach lifecycle, stable UUID and bounded persisted phase deadlines. Stale UI callbacks cannot initiate successor commands. Detached staging completion is a diagnostic outcome requiring fresh verification, not automatic installation. Android regression 157/157 plus repository 6/6 passed. See V2-MIGRATION.md.

## Manual V2 run 26
Normal UI connection lifecycle and remembered-device persistence are admitted by the session lease owner. Pinned firmware operations cannot be interrupted by ordinary UI connection requests. Dedicated OTA recovery remains separate pending migration. Owner prioritizes runtime refactoring over expansion of the virtual lab.

## Manual V2 run 27
OTA transport recovery passes through the session owner with exact ticket, target and transport identity. Normal and update recovery have separate admission rules; stale ATT cleanup cannot retire a successor operation. Service lifecycle remains partly distributed.

## Manual V2 run 28
Boot verification, game restoration and resource budgets are distinct concerns. A fixed heap-size test no longer holds local game state hostage. Pending activation must be accepted and an imported checkpoint must be valid before automatic local resume. Current on-disk layout is preserved; migration to an explicit logical checkpoint schema remains open.

## Manual V2 run 29
Boot verification reconciles the OTA transaction with the running image. A verified mismatch retires the obsolete transaction without raising the anti-rollback floor. Valid local checkpoint restoration is separate from signed release acceptance. An unreadable partition is not a mismatch.

## ADR-09: Browser-first desktop (owner decision, 2026-12-06)

Supersedes the desktop packaging and Windows-only wording in Work P6/P7; it does not supersede controller authority, rules, privacy, hardware, or release gates. The primary desktop is local HTML/CSS/JS, usable on Windows, macOS and Linux without Electron, Node.js, account, external hosting or internet. Existing desktop UDP/console remains a compatibility/testing transport, not the browser API. Do not require an Electron wrapper.

- The controller's production application HTTP server serves a compact, versioned, same-origin web client and API over the configured LAN. Initial projector route is /arena/public; future operator/editor entry is /arena. Expose the LAN address in Android and support discovery only after verified. A router is required for this initial browser path; autonomous lamp/buttons and BLE Android do not require one. Do not reuse the temporary OTA AP or change Wi-Fi channels during a question.
- Browser and Android have equal default operator capabilities once authorized. Controller alone admits actions, checks permissions, session/boot/revision/question/attempt context and idempotency, and commits the journal. Add explicit local pairing, revocable operator sessions, permissions, origin/CSRF protection and a bounded ingress; do not expose the existing UDP lease as authentication. A browser cannot directly send the existing UDP/BLE protocol. HTTP snapshots and acknowledged commands are the baseline; WebSocket/deltas may optimize delivery only after the shared contract is proven. No client-owned scoring or automatic replay after uncertain command outcome.
- Separate public and private projections at the source. Public screen is an independent browser window, read-only and fail-closed, with fullscreen selected by the user. Keep actual answers, undisclosed scores, card identity, operator notes, credentials and device settings outside the public API. Do not implement privacy by CSS hiding.
- Reuse the original visual language and imported scenario content; migrate mechanics into controller-owned runtime rather than bringing back the original independent JS scoreboard. Full editor/rehearsal, question data, BIBLE ARENA scenes, sound/video and all original workflows remain required. Large images/videos stay on computers, not in ESP32 flash; browser-local content storage and media hash manifests require explicit import/validation. Same-profile tabs may share a verified local content cache; separate devices require verified matching media or a separately designed local distribution mechanism. Never silently reveal private scenario data to the projector.
- Limit network work and memory on the controller. Serve static shell from flash; capture bounded projections under the runtime lock without waiting on gameplay, serialize after release, and bound response sizes. Verify LAN/RF coexistence, Safari/Chrome/Edge, fullscreen/multi-display, offline media, stale screen blanking, reconnect, role enforcement, simultaneous actions and power loss. Preserve signed firmware and rollback gates; no App Store or platform-specific installer is required for the browser workflow.

Initial implementation: the production HTTP server now serves a standalone projector page and a read-only v1 public snapshot. Two public wire pages are captured atomically and decoded by the exact served JavaScript. This is the classic public path only; not a complete browser operator, editor, media system or Arena renderer.

## ADR-10: Organizers' LAN is the default (owner decision, 2026-12-06)

The venue router is the sole normal browser transport. Configure its 2.4 GHz network once in Android via the existing BLE Wi-Fi settings transaction; persist settings in the controller. Computers may use Ethernet, 2.4/5 GHz Wi-Fi on the same reachable LAN. The router never owns game state. Do not create a game AP, captive portal or require an internet connection. Keep temporary OTA AP isolated. The controller advertises brainring.local via mDNS after joining; register between questions, retire on loss/maintenance/address change. This is a convenience name, not authentication or a guaranteed DNS record: provide the current numeric address in Android, use that when mDNS is filtered or a second controller conflicts. A venue guest network with client isolation, captive portal or VLAN firewall may need a reachable trusted LAN; do not bypass network policies. No browser-based automatic connection to the venue Wi-Fi is assumed.

Android shows the public-screen URL only for a connected controller advertising the endpoint capability (Wi-Fi status byte 15 = 1); old firmware stays compatible. The local root and /arena currently redirect to /arena/public. The full operator/editor page will replace the /arena redirect only once controller-side authorization, revisioned commands and private state are integrated. Keep BLE fallback and button power policy unchanged. LAN loss blanks the remote screen, not the controller game; rejoin infrastructure at the existing safe phase boundary. No unsolicited diagnostics upload. Verify mDNS and RF coexistence on venue networking before production release.

## ADR-11: GitHub Releases as the OTA distribution authority (owner decision, 2026-12-06)

Status 2026-12-24: enabled in Android 629. The repository is public; `PUBLIC_REPOSITORY` pins `oskardev-hub/BrainRing`. When Latest lacks an asset or GitHub is unreachable, the app asks the earlier server. `tools/release/latest_assets.py` lays out the signed assets. The text below is the original decision.

Target: publish APK and approved signed lamp/button firmware exclusively as GitHub release assets. Android discovers the latest approved catalogue automatically, checks the package identity/version/certificate and digest, downloads the signed firmware envelope and exact immutable images, verifies ECDSA/SHA-256, then transfers using the existing controller-local OTA transaction. No firmware payload is taken from arbitrary release attachments or development USB candidates. No Internet is needed during gameplay. Current device-confirmation/update scheduling, battery/idle guards and rollback protections remain.

Deployment constraint: oskardev-hub/BrainRing is private. Anonymous clients cannot download its release assets. Do not expose source code, embed a GitHub credential, or disable verification to work around it. Preferred deployment is a separately authorized public binary-only GitHub repository, with no private source or secrets. Alternatively an explicitly authorized authenticated gateway can read private GitHub Releases, but that would not be direct GitHub-only delivery. Do not change repository visibility without owner approval. Until public distribution is provisioned, keep existing working OTA origin.

ReleaseAssetSource is the common Android HTTP transport for all existing logical catalogue routes and APK downloads. PUBLIC_REPOSITORY is intentionally empty in this commit; when a public distribution repository is provisioned, a subsequent verified build pins its owner/name and uses its releases/latest/download assets. Redirects are HTTPS-only and limited to the exact GitHub repository release path and known GitHub asset hosts; no credentials. Existing signed envelope, image verification and APK validation are retained. The current public-source adapter is prepared and tested, not yet live.

Publication contract: build approved release assets with release_gate.py using exact attested images and unique increasing firmware sequence. Name the versioned images BrainRing_OTA_<seq>_{manifest,lamp,button}.bin; optionally retain a validated bundle as BrainRing_OTA_current_package.brota. Existing app and recovery/button JSON schema and canonical APK filename remain unchanged. Use one immutable GitHub release per approved distribution, containing its full exact catalogue and retained previous compatible manifests/images (including the base releases needed for button compatibility). Verify all uploaded digests and signatures before making the release latest; do not clobber published firmware bytes or replace an approved latest release with a candidate. Advance latest only after all assets are present. Retention must keep exact installed releases needed for recovery/compatibility, not just a fixed count irrespective of users. No publication pipeline may manufacture a device-test attestation. Existing private-source development Release workflow stays separate until the authorized distribution repo and publishing credentials are configured server-side.
