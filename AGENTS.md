# BrainRing development policy
- Continue the migration in actual production code, not a rewrite or parallel framework.
- Prioritize runtime ownership, typed domain contracts, communication and OTA, explicit state transitions. Do not expand the virtual lab unless requested; run focused compile and regression checks.
- Controller owns connected game state. Preserve compatibility and signed-update verification.
- After each coherent change, record evidence and limitations in V2-MIGRATION.md, commit and synchronize source to private oskardev-hub/BrainRing. Verify remote commit; report failures.
- Never commit signing keys, credentials, build caches, production artifacts or private device logs. OTA publication is separate.
