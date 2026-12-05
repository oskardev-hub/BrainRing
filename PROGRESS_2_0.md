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
