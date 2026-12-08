# BrainRing Arena 2.0 — requirements matrix
Source: BrainRing_Arena_2_0_MASTER_ARCHITECTURE_V5.md, §6.3, §13, appendix A §3.4.
Baseline: R1.5 (main 89242d0939664daf2cb24495d909e20db4b78c67).
Status of full contract, not percentage of lines or tests. NOT_DONE includes partial implementation.
TESTED means the specified acceptance evidence exists; HARDWARE_PENDING is separate.
Paths below relative to source/arena02 unless stated. L=firmware/BrainRing/src/runtime;
T=firmware/BrainRing/tests; A=android/src/com/quizbuzzer/kolyademo.
Never promote the entire row based on a unit test. Existing legacy features are not proof of V5.

| Contract | Goal from V5 | Current evidence / missing acceptance | Status |
|---|---|---|---|
| K01 | Authority/lease/render mode | L/ManagedLease.h, ShowAuthorityRuntime.cpp, AuthorityGate.h; T/show_authority_runtime_test.py. Secure remote owner/enter/resume not done; BOOT gesture deviates from original host HOLD_3S, provisional, physical acceptance pending | NOT_DONE |
| K02 | Full identity/wire registry | contracts/managed-v2-registry.json, L/ManagedWire.h, A/ManagedWire.java; seven frames; L/ManagedRoundExecutor.h and A/RoundWire.java; independent managed-round-golden.hex; physical MTU/negotiation, full capability/audio/fact-sync registry missing | NOT_DONE |
| K03 | Atomic policy | L/ManagedRound.h + ManagedRoundExecutor.h, T/managed_round_test.cpp + managed_round_executor_test.cpp, A/RoundWire.java; serialized executor and correlated ACK tested across JVM/C++; production authenticated ingress, radio/contact boundary and actual signal timing missing | NOT_DONE |
| K04 | ShowAction | L/ManagedRoundExecutor.h and ManagedRound.h, T/managed_round_executor_test.cpp, A/RoundWire.java; pause/resume/add time/verdict/manual/promotion/unblock, replay and scope tests; physical integration, operator audit/reasons and cue/result effects missing | NOT_DONE |
| K05 | Fact replay | L/HardwareFacts.h, T/managed_round_test.cpp (bounded RAM ring); A/HardwareFactStream.java + T/managed_fact_fixture.cpp + android/test/HardwareFactStreamTest.java validate C++ → Java and cursor contract with fake storage; production ShowStore, gap acceptance, transport and replay handshake missing | NOT_DONE |
| K06 | Commit + side effect | L/ManagedCommandLedger.h + ManagedRoundExecutor.h; exact cached command receipt test; Android ShowStore durable outbox, causal fact barrier and transaction recovery absent | NOT_DONE |
| K07 | FSM and timers | L/ManagedRound.h domain; production scheduling, heartbeat, full Android FSM missing | NOT_DONE |
| K08 | Recovery/failover | L/ShowAuthorityRuntime.cpp, T/show_authority_runtime_test.py; full reconcile/boot gap and operator decision missing | NOT_DONE |
| K09 | Undo/publicity | Existing legacy Game.java not V5 compensation; immutable facts and reveal barriers not integrated | NOT_DONE |
| K10 | LAN roles/security | Secure role credentials, DTO allowlist, pairing and private assets tests missing | NOT_DONE |
| K11 | Audio route | Existing SoundAudio.h, audio_runtime_test.cpp; independent route epoch and PA handoff missing | NOT_DONE |
| K12 | DesktopWifi migration | L/DesktopWifi.cpp, AuthorityGate.h; M1 partial; M2 replacements and inventory acceptance missing | NOT_DONE |
| K13 | OTA/compatibility | L/ManagedOta.cpp, existing signed release, host smoke; active managed mode and mixed-version/power-loss acceptance missing | NOT_DONE |
| K14 | Radio fairness | L/InputTimeline.h, RoundInputGuard.h, existing production radio tests; real contact/drift/jitter/tie measurements missing | NOT_DONE |
| K15 | Scale/resources | Existing build and bounded radio tests; maxLoopGap, heap/stack, soak and measured scale missing | NOT_DONE |
| K16 | Pack/content | Versioned package and migration/editor/security acceptance missing | NOT_DONE |
| K17 | Product rules | Legacy Game.java; universal QuestionSpec and preset mechanisms not implemented | NOT_DONE |
| K18 | UX/host | Existing screens and HostGesture.h, preliminary recovery gesture; three tabs, live console and real usage acceptance missing | NOT_DONE |

| Requirement | Goal | Contract links / required acceptance | Status |
|---|---|---|---|
| F01 | Team profile/roster/color/captain/mentor/icon | K16/K17; dynamic teams and shared color | NOT_DONE |
| F02 | Intro and summary | K10; public projection, no private fields | NOT_DONE |
| F03 | Without captains | K17; configurable preset flag and reminder | NOT_DONE |
| F04 | Unified start | K03/K07/K14; hardware OPEN and cue synchronization | NOT_DONE |
| F05 | False start | K03/K14; held contact, OPEN boundary, mask and fact | NOT_DONE |
| F06 | Capture and timer | K04/K05/K07/K14; queue/expiry and physical fairness | NOT_DONE |
| F07 | Verdict/light/audio | K04/K11/K17; exactly one score decision, no duplicate cue | NOT_DONE |
| F08 | Diagnostics | K13/K15/K18; separate rehearsal without live mutation | NOT_DONE |
| F09 | Multi-block board | K16/K17; 2x(5x4), arbitrary NxM, empty pack | NOT_DONE |
| F10 | Selection order | K17; separate from hardware queue, manual correction | NOT_DONE |
| F11 | Classic/props/retry | K10/K16/K17; private notes and attempts | NOT_DONE |
| F12 | Cascade | K16/K17; clues/prices, hidden future media | NOT_DONE |
| F13 | Simultaneous responses | K03/K07/K17; disabled buttons, Android hard cutoff, multiple winners | NOT_DONE |
| F14 | Auction | K06/K17; bids, quantity, leader-only stake outcome | NOT_DONE |
| F15 | Mentor | K07/K17; pause/resume, limits, final restriction | NOT_DONE |
| F16 | Cards | K06/K09/K17; four mechanics, privacy, duration, conflicts | NOT_DONE |
| F17 | Manual intervention | K04/K09/K17; reason/audit/compensation, no invented physical fact | NOT_DONE |
| F18 | Public Stage | K10/K11/K12; WS/HTTP/cache/IPC privacy, no hardware control | NOT_DONE |
| F19 | Recovery | K01/K05/K06/K08/K09; crash, replay/gap and reconnect | NOT_DONE |

Additional acceptance groups (§5, §12, §13): autonomous lamp/game, hardware binding,
WLED/Art-Net/custom PCM, signed OTA, legacy inventory and M2 replacements, Android
three tabs (Play/Scenarios/Arena), phase console, intervention drawer, rehearsal,
public stage/monitor, private Studio/import/export, accessibility, actual signed
builds and hardware bench. Full screen/endpoint inventory still to be audited.
No V5 release is claimed.
