# BrainRing development policy

- Use main only. Preserve controller ownership, protocol compatibility, signed-update verification and the existing source paths.
- Record evidence and limitations in docs/development/V2-MIGRATION.md. Do not equate a successful build with physical testing.
- Keep source in source/, documentation in docs/, checks in scripts/, tests in tests/, release tooling in tools/.
- Do not commit private keys, credentials, build caches, private logs, backup archives or generated distributables. Store installable files in GitHub Releases, not the source tree.
- Publish new versioned releases with short artifact names and SHA256SUMS.txt; verify exact checksums. Mark the newest approved distribution Latest without claiming physical testing. Preserve prior releases/tags for recovery.
- Preserve Android package com.quizbuzzer.kolyademo.arena.bletest and the established signing certificate SHA-256 854feeb582140703c0e5ff018b6282c834e2089723085104abb1842bdd9f0b57. Increase versionCode for subsequent Android updates.
- Treat release sequence and exact signed image digests as immutable. Changed development BINs with an already-published sequence are USB-only. Allocate a fresh release sequence and use normal approval/signing gates for OTA. Never reuse a sequence for different signed bytes.
- Do not deploy the historical server snapshot as live catalog state. Retired files are documented in docs/history/README.md.
