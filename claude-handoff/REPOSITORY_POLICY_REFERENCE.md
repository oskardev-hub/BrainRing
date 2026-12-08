# BrainRing development policy
- Continue the original architecture migration in production code; do not use the Gemini branch.
- Prioritize runtime ownership, typed domain contracts, communication and OTA, explicit state transitions. Use focused build and regression checks.
- Controller owns connected game state. Preserve compatibility and signed-update verification.
- Record evidence and limitations in V2-MIGRATION.md. Commit source to private oskardev-hub/BrainRing on main only. Verify remote commit.
- Never commit unencrypted signing keys, credentials, build caches or private device logs. OTA publication is separate.

## Development build distribution
- Use only main. Do not create extra development, build, or preview branches or separate releases.
- Store current verified distributables in artifacts/ with README.md recording source revision, build results, embedded release identity and testing limits, and SHA256SUMS.txt. Replace obsolete artifacts on each update.
- Update the existing GitHub release (fixed tag dev-stage-30, title BrainRing — Latest) using the main workflow; keep one current release and verify all uploaded checksums. The GitHub Latest label does not imply physical validation or OTA approval.
- Preserve Android package com.quizbuzzer.kolyademo.arena.bletest and original signing certificate SHA-256 854feeb582140703c0e5ff018b6282c834e2089723085104abb1842bdd9f0b57. Increase versionCode for subsequent Android updates.
- Treat release sequence and exact signed image digests as immutable identity. Changed development BINs with an already-published sequence are USB-only. For OTA allocate a fresh release sequence, build matching images and use normal approval/signing gates. Never reuse a sequence for different signed bytes.
