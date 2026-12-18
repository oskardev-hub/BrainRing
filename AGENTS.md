# BrainRing development policy

Start with [the shared project handoff](docs/development/START-HERE.md): live sources, builds, release/OTA boundaries, and the handoff template for Claude and ChatGPT.

- Use main only. Preserve controller ownership, protocol compatibility, signed-update verification and the existing source paths.
- Record evidence and limitations in docs/development/DEV-JOURNAL.md (short entries, newest first) and update docs/development/COVERAGE.md. V2-MIGRATION.md is historical. Do not equate a successful build with physical testing.
- Keep source in source/, documentation in docs/, checks in scripts/, tests in tests/, release tooling in tools/.
- Do not commit private keys, credentials, build caches, private logs, backup archives or generated distributables. Store installable files in GitHub Releases, not the source tree.
- Publish new versioned releases with short artifact names and SHA256SUMS.txt; verify exact checksums. Mark the newest approved distribution Latest without claiming physical testing. Preserve prior releases/tags for recovery.
- Preserve the current Android528+ package com.quizbuzzer.kolyademo.brainring and its established signing certificate SHA-256 85b8d0700bac8d823403d4060d61a70f754279c4e423d0db92af60f988d498df. The older .arena.bletest/854feeb5 lineage is historical; do not silently change identity or generate a replacement signing key. Increase versionCode for subsequent Android updates.
- Treat release sequence and exact signed image digests as immutable. Changed development BINs with an already-published sequence are USB-only. Allocate a fresh release sequence and use normal approval/signing gates for OTA. Never reuse a sequence for different signed bytes.
- Do not deploy the historical server snapshot as live catalog state. Retired files are documented in docs/history/README.md.
