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
