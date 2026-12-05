# BrainRing Arena 2.0 progress — V5
Full contract/product status: REQUIREMENTS_MATRIX_2_0.md.
Earlier R1.1–R1.5 evidence: V2-MIGRATION.md.
Do not turn a completed subtest into a completed contract.

## K03/K05/K07 domain and C++ → JVM slice (2026-12-05)
- V5 source §6.3, §K03–K07 and §13 checked before and after changes.
- Code: ManagedRound.h, HardwareFacts.h, HardwareFactWire.h, HardwareFactStream.java,
  generated registry; no new GATT write endpoint or UI redesign.
- Evidence: managed_round_test.cpp (including ASan/UBSan targeted run),
  managed_fact_fixture.cpp + HardwareFactStreamTest.java,
  check-architecture.sh final reports/v5-k03-k05-reviewed-host.log PASS.
  An earlier run during changes failed fixture consistency; final stable tree passed.
- K03: policy and masks tested, expected state revision checked, real ingress/ACK missing.
- K04/K07: core capture/queue/timers/pause/HOLD tested, full actions and live execution missing.
- K05: bounded fact retention and JVM contiguous consumer tested with fake durable store;
  production storage, loss acceptance, replay/ACK transport missing.
- All 18 K and 19 F rows remain NOT_DONE for full acceptance.
- Decisions: explicit OPEN preserve-timer update, no automatic queue promotion or HOLD resume;
  scoped fact sequence as state revision. These are documented implementation choices,
  not new product requirements. BOOT recovery gesture from R1.5 still provisional.
- Next vertical slice: authenticate/authorize managed ingress, implement full policy
  and action codec/ACK with the existing ledger, wire normalized contacts into the
  managed core and real fact delivery, then ShowStore adapter + ShowEngine.
  Independent offline scenario engine work is allowed by V5; avoid endless lease-only stages.
- No ESP32 firmware or APK release build for this domain slice; host compilation and
  all architecture smoke tests only. No physical rig verification, OTA/release unchanged.

## K02/K03/K04/K07 — command/receipt execution slice (2026-12-05)
- Re-read V5 K02–K04, K05–K07 and K06 causal commit requirements. Implemented
  RoundWire + ManagedRoundExecutor using existing ledger and round model;
  Java->C++->Java tests, independent golden frames and additional action tests.
- Full identity retained; 70-byte policy requires ATT MTU >=73. Separate V2
  lane must not collide with legacy Android internal 0x57 event.
- Added finite AddTime, manual capture provenance, close/verdict without
  score, explicit queue promotion with original fact, explicit unblock
  preserving held-contact fencing. Cached receipts do not reexecute.
- Review: K02/03/04/07 partial; K05 consumer still needs production durable
  store and transport; K06 commit/causal barrier not done. Authentication
  is an injection seam, not deployed secure pairing. No full contract promoted.
- Decisions: only positive bounded AddTime, strict eligibility for manual,
  explicit newer attempt for queue promotion, no automatic promotion.
  No new product rules invented. Scenario-level reasons, fx/cues and physical
  timing/MTU still require integration. No current release/OTA changes.
- Tests: targeted ASan/UBSan and Java/C++ roundtrip after final receipt checks;
  final architecture smoke. Next: actual ShowStore/causal outbox + ShowEngine
  offline track and protected live ingress. Do not mistake host test for
  operational BLE or hardware acceptance.
- Final evidence: reports/v5-k02-k04-final-host.log PASS and
  reports/v5-k02-k04-controller.log ESP32-S3 SUCCESS (1425837/1769472 flash,
  201092/327680 static RAM). Existing firmware compatibility build only:
  the new executor is not instantiated in the target runtime. No new APK,
  signed OTA, release or actual hardware test. Unrelated untracked
  network-ownership.patch left untouched.
