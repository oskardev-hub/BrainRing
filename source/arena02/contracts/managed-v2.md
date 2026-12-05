# Managed protocol V2 — R1.2 contract

Status: read-only discovery is connected to the production ESP32 and Android BLE
handshake. Mode command codec and durable lease domain/storage adapter are
implemented; mode mutation is NOT exposed on GATT yet. No MANAGED_SHOW feature
bit is advertised. This is not the complete K01/K02 contract.

All frames use opcode:u8, version:u8 (2), payload_length:u8, exact payload,
CRC16-CCITT-FALSE (poly 0x1021, init 0xffff, no reflection, xorout=0), little
endian CRC and integers. No padding, no reinterpret_cast of C++ structs.
CRC is integrity checking, not authentication. Max payload 239 bytes.

## Discovery, 0x5B (19 bytes total)
Read-only GATT characteristic 91510018-19aa-4410-b503-74da6065c010, existing
BrainRing service. Fits ATT MTU 23. Boot identity is generated once per firmware
boot; a BLE reconnection does not rotate it. Offsets: 0..2 header, 3 min protocol,
4 max protocol, 5..12 boot:u64, 13..16 features:u32 (must be zero in this
revision; no managed mutation capability), 17..18 CRC. Unknown feature bits or
version rejected by current decoder. Missing characteristic is established
only by successful service discovery; a failed read is unverified, malformed
data invalid, and a disconnected client retains no verified boot identity.

## Mode control, 0x5A (38 bytes total)
Reserved for the dedicated future write characteristic. Not accepted by the
legacy RX lane. ATT MTU >=64 required before transmission. Offsets:
3 action (1 enter, 2 exit, 3 takeover, 4 resume), 4..11 expected boot:u64,
12..19 current master:u64, 20..23 current lease epoch:u32,
24..31 successor master:u64 (nonzero only for enter/takeover),
32..35 cmd_seq:u32 (nonzero), 36..37 CRC. Master IDs are unsigned opaque
bit strings. No wrap of lease epoch is allowed. Golden frames are stored in
managed-v2-golden.hex (independent Python struct + binascii.crc_hqx reference).
The codec does not itself execute commands or implement replay/dedup ACKs.

## Durable authority record, schema 1
NVS namespace brshowlease, key lease1, 24 bytes: BRL1 magic, schema=1, active
flag, two zero reserved bytes, master:u64, epoch:u32, CRC32/IEEE over first
20 bytes. An inactive committed tombstone retains the last epoch. Never
fall back to an older lease on corrupt current record. Storage errors and
ambiguous commit/readback enter StorageFault. Active record on boot enters
LinkHold. Running is RAM only; entering/taking over persists the new lease
and enters LinkHold. Resume requires authenticated owner and completed
reconcile. Exit requires authenticated owner and local consent in LinkHold.
Auth/consent/owner are trusted runtime admission facts, NOT wire flags.
The single NVS commit is the durability boundary; the domain verifies
exact readback before reporting Applied. A genuinely missing record is
the unprovisioned case; physical partition loss/erase is outside this
marker's detection capability and must be handled by commissioning policy.

## Activation requirements
Do not enable mode writes until protected pairing/owner binding, one runtime
admission path, all physical/legacy/OTA fences, asynchronous durable worker,
command digest/sequence/ACK and recovery status are implemented and tested.
The new model is not used to grant authority in the existing legacy game.

## R1.3 runtime boot HOLD integration
Setup loads the durable marker after Wi-Fi STA initialization and before wireless
game input and BLE start. Discovery and authority use the same boot ID. In this
revision authority is an immutable observation for the entire running boot;
mode writes, live takeover/resume, authenticated owner binding and the durable
commit worker are still disabled. No UI or protocol action can create a lease.

Metadata adds showAuthorityState (0 autonomous, 1 link hold, 2 running,
3 storage fault); 2 is reserved until managed execution is connected. Android
retains diagnostics, rejects legacy mutations on a known hold/fault/invalid
state, and clears its observation on GATT retirement. Missing extension is
compatible with old firmware. This JSON observation is not an authorization
credential or a substitute for complete v2 reconciliation.

On a held boot the serialized loop skips legacy inputs and timers, cancels
host gestures and pending game audio, projects steady amber/neutral buttons,
and filters BLE/legacy UDP. The preexisting OTA checkpoint is independent;
automatic resume, new image activation and button scheduling are fenced.
Diagnostic ACKs carry an explicit read-only classification, never a blanket
storage success based on HOLD. Actual power-loss hardware tests and secure
recovery/commissioning are required before allowing creation of lease records.
The release/OTA ABI must be reviewed before activation.

## R1.4: asynchronous transition contract, command receipts and authority status

The canonical partial registry is managed-v2-registry.json. Generate the C++
and Java opcode, size, field-offset, characteristic and authority-state
constants with generate-managed-registry.py; --check is part of the smoke suite.
It currently covers Mode, Discovery and LeaseStatus, not the entire K02 registry.

LeaseStatus (0x5C) is a 26-byte, read-only characteristic
91510019-19aa-4410-b503-74da6065c010. Header 0..2; boot:u64 at 3,
master:u64 at 11, epoch:u32 at 19, state:u8 at 23, CRC at 24..25.
It requires a long read at the default ATT MTU 23 (or MTU >=27 for a single
read response); no managed write capability is advertised. The controller
publishes the immutable boot view. Autonomous has master=0 and can have a
nonzero tombstone epoch; HOLD/RUNNING have nonzero master and epoch.
StorageFault hides untrusted ownership (master=epoch=0). CommitPending (4)
is defined for the future live executor; it blocks all legacy/managed input.
A zero boot ID cannot be encoded. This is authority-only, not complete
CAPABILITY_STATUS, and is not a credential. Android accepts it only when its
boot matches verified Discovery from the same GATT generation. If the new
characteristic exists, missing/malformed/mismatched data stays blocked;
older firmware without the characteristic retains the metadata/legacy path.

Authority transition is now explicitly asynchronous:
- Loop validates boot, expected identity, admission facts and state in begin.
  A durable enter/takeover/exit stages an immutable record, publishes
  CommitPending and returns Pending, not Applied.
- Worker claims the exact non-reusing 29-bit ticket using one lock-free atomic
  word (ticket + phase); writes and reads back the exact record without
  touching game state. Late notification or completion cannot affect a newer
  ticket. Cancellation is only possible before that ticket is claimed.
- Loop finishes the exact ticket after verified completion. Successful enter/
  takeover lands in LinkHold; exit lands in Autonomous; uncertain storage
  becomes StorageFault. Pending cannot reopen inputs or be rebooted in place.
  Actual power loss still requires rereading NVS on the next physical boot.
- The production boot adapter uses the revised Authority, but the worker
  submission and authenticated mode dispatcher are not activated. This
  revision cannot create a lease over BLE.

ManagedCommandLedger is a bounded loop-owned receipt cache (16 by default,
244 exact wire bytes per entry, one pending command, high-watermark).
Scope includes verified principal, full boot and lease; the principal is
resolved by the future authentication adapter, never taken from a wire ID.
An exact duplicate while pending returns Pending; after completion it replays
the original outcome without execution. A same-sequence different body is
Conflict. Busy before side effects preserves the exact retry reservation.
Evicted commands are stale forever in their scope, including after reconnect.
A new sequence is strictly above the watermark, never wraps. Scope can advance
only within the same boot to a strictly newer epoch, with no pending command;
a physical reboot constructs a new ledger. Completion/retry also checks scope.
Cross-lease mode receipt retrieval requires explicit authenticated reconcile;
the generic ledger cannot authorize an old owner or execute a transition.
The ledger has not yet been instantiated in the production command dispatcher.

Security review: the vendored NimBLE API exposes getIdAddress, isBonded,
isEncrypted, isAuthenticated, getSecKeySize, setSecurityAuth, setSecurityIOCap
and authentication callbacks. Existing application connection handling uses
none of those to establish authorized show ownership. Encrypted Just Works
alone is not authenticated ownership. Before enabling managed mode, implement
and test a usable local confirmation/pairing procedure, persistent authorized
identity binding, revocation and recovery, and validate security at execution
rather than trusting a stale connection handle. Do not globally change legacy
pairing UX or advertise mode writes before that contract is complete.

## R1.5: local recovery and actual shared durable worker

The authority storage worker is now connected to the existing static shared
task (high-bit notification namespace + the exact 29-bit lease ticket). A
show transaction excludes settings, Wi-Fi persistence, audio read, OTA and
new BLE admission until the loop finalizes it. No new task, no flash write
in the input loop. Normal mode writes still have no exposed endpoint.

Explicit local recovery is separate from an authenticated BLE owner
assertion. It is allowed only in LinkHold with a valid active record,
no connected legacy phone, no desktop controller, and no OTA or storage
job reserving the worker. It cannot clear StorageFault, resume a managed
round, or grant a new owner. The service path uses only the on-board BOOT
GPIO with its existing pull-up. A released input (60 ms) is required after
entry, followed by a fresh five-second hold and release, followed by a fresh
two-second hold and release within the 15-second confirmation window.
The first hold must be released within ten seconds of confirmation.
A loop sample gap over 250 ms, interruption, link/OTA admission loss,
expired window or second-release bounce cancels. Cyan local projection
indicates confirmation; ordinary HOLD remains amber. These timing and
visibility choices are provisional until tested on the real assembly.
The external wired HOST GPIO and RF host are deliberately not used.

On confirmation the loop stages an inactive tombstone at the next lease
epoch and enters CommitPending. Scheduler rejection cancels the exact
unclaimed ticket without changing the lease. Verified durable completion
clears the legacy round/score/queue/attempts/false-start masks/cues and
pending input/command events, invalidates remote session drafts and
returns to lamp mode with a fresh autonomous game; physical configuration
and team names/colors remain. Ambiguous commit remains StorageFault in this
boot; actual reboot interprets only the last durable record. The local
gesture cannot be used to repair corrupt or erased NVS. Active BLE links
must be disconnected for local recovery; automatic reconnect may interrupt
confirmation. This is a service fallback, not complete availability
protection against an unwanted persistent BLE connection.

LeaseStatus is now encoded from the current loop-owned authority under the
runtime mutex on GATT read; the old boot-only cached payload is no longer the
authoritative value. Boot identity still does not change on local exit.
Remote enter/takeover/resume, secure owner binding and command ledger
integration remain disabled. The local recovery path is exercised with
production function bodies and deterministic platform stubs; it is not a
physical NVS or electrical hardware acceptance test.

## K03/K05/K07 — managed round and fact domain slice

This is a domain and cross-language contract implementation, not activated
hardware control. The existing autonomous ControllerCore, InputTimeline and
radio protocol remain intact. ManagedRound has no scenario score, media or
Android product-rule authority. Its caller must supply authenticated, serialized,
debounced contacts with provenance, full lease fencing and monotonic ordering.
No production input adapter or authenticated write endpoint has been added.

RoundPolicy validates expected round/attempt/policy generation/phase and
state revision, next monotonic policy generation, roster mask, duration and
attempt limits. Policy updates in OPEN explicitly preserve the existing wait
timer; new attempts cannot jump directly to OPEN. False-start blocks survive
updates in the same round. Explicit new-attempt reset clears attempt counters,
not hardware false-start blocks; fresh round clears them. Contacts held at a
boundary must release. The domain retains queued fact IDs, does not automatically
promote a queued team, and never awards score. Pause/resume preserves the timer
and actor. Link loss freezes input (also unlimited waits); no implicit HOLD
resume. Finite, unlimited, not-started and expired clocks are distinct.
These initial transition choices must be revisited with full ShowAction,
RoundPolicy ACK and scenario integration; queue promotion, manual capture,
add time, administrative unblock, explicit reconciliation/restore, heartbeat,
and physical OPEN signal ordering remain open.

HardwareFact (0x58) uses the same V2 framing, full boot/master/epoch,
event sequence, round/attempt/policy revision, fact-derived state revision,
timestamp, remaining milliseconds, auxiliary, type/source/actor/phase.
Generated registry defines 61-byte total length (fits ATT MTU 64, physical
transport not tested). Original proposed fact IDs 1..7 are retained; 8 LinkHold
and 9 ActionApplied are new domain values. The numeric source enum distinguishes
wired edge, radio arrival, manual and queue promotion; no claim of measured
contact accuracy. Journal is scoped to boot and lease (64 facts, fixed RAM);
no ACK through a lost range. Overflow freezes the game and identifies the
missing overflow/cancellation record, not an invented winner. No gap acceptance
or replay transport is implemented yet. The Android consumer checks full scope,
CRC and field constraints, buffers up to 64 sequence positions, detects conflicting
duplicates, and advances only after its injected Store confirms append. Unknown
write outcome blocks this consumer until a fresh durable cursor is read. Test
Store is a deterministic fake, not the production ShowStore or a disk durability
claim. Existing discovery flags remain zero. ACK wire, replay handshake,
independent golden vectors for the fourth frame, durable ShowStore adapter,
and physical input/output integration are still required.

## K02/K03/K04/K07 — round command and receipt slice

SetRoundPolicy 0x56 (70 bytes), ShowAction 0x57 (56 bytes), RoundAck 0x5D
(62 bytes) extend the generated registry. The previous 64-byte MTU threshold
continues to describe the previously implemented mode/fact lane; this full
round lane needs ATT MTU >=73. 0x57 is also an existing internal legacy Android
event kind, so these bytes must use a distinct negotiated V2 characteristic
and never enter the legacy decoder. No new characteristic is exposed yet.
The policy/action common prefix contains boot, master, epoch, command
sequence, expected round/attempt/policy generation/state revision and phase.
CRC is transport integrity only. Caller must authenticate the principal and
verify the active lease at actual execution. No raw packet supplies principal.

ManagedRoundExecutor combines the serialized round and exact-payload receipt
ledger. New accepted command uses the current monotonic time (deadline before
command); the cached receipt repeats byte-for-byte even if state advances.
Different payload at the same sequence is a conflict. Bad CRC/truncation and
wrong authenticated scope get no trusted ACK. Java verifies scope, operation,
sequence, resulting target round/attempt/revision and causal watermark.
The old cached receipt is not a current status snapshot. No event notification
or UI publication is implied by receiving an ACK.

Implemented domain actions: pause/resume, positive AddTime capped to 600 s
for a finite current clock (including paused), correct/wrong closes the
attempt without scoring, manual capture only for eligible actor, close,
explicit queue promotion with recorded queued fact ID and a newer attempt,
administrative unblock only in reading/idle while keeping held-release fencing.
The Android scenario chooses an eligible queued candidate; promotion is
not a new physical contact. New explicit reading/attempt clears the old queue.
The exact numeric action IDs 0..6 and proposed extensions 10/11 are documented
in the registry. Effects/cue/result actions 7..9 and policy fx override are
not implemented; no silent acceptance. Manual override beyond eligibility,
operator reason/audit, scene/audio routing, full event ACK/replay, heartbeat,
reconciliation and actual GPIO/radio/lighting adapters remain open.
The bounded executor is 4696 bytes in the host fixture (not a live ESP heap
measurement). Authentication in the test is an injected verified scope,
not implementation of protected BLE pairing.

Acceptance: Java emits command frames checked against independent Python
struct/CRC golden bytes; C++ runs the actual executor with normalized contacts;
Java correlates resulting ACKs; malformed/truncated, wrong principal/boot,
replay of manual capture and time addition, conflict, pause, queue provenance,
invalid time and explicit false-start unblocking are tested. ASan/UBSan
targeted checks and full host architecture smoke are required. Existing
autonomous core and OTA behavior are unchanged. No managed writes advertised.
