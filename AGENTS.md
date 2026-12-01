# BrainRing development policy
- Continue the migration in actual production code, not a rewrite or parallel framework.
- Prioritize runtime ownership, typed domain contracts, communication and OTA, explicit state transitions. Do not expand the virtual lab unless requested; run focused compile and regression checks.
- Controller owns connected game state. Preserve compatibility and signed-update verification.
- After each coherent change, record evidence and limitations in V2-MIGRATION.md, commit and synchronize source to private oskardev-hub/BrainRing. Verify remote commit; report failures.
- Never commit signing keys, credentials, build caches, production artifacts or private device logs. OTA publication is separate.

## Development build distribution
- After every successful build, archive generated BIN/APK/EXE/BROTA and other requested distributables in a dedicated `builds/stage-N` branch with `artifacts/README.md` recording source revision, embedded release identity, build results and test limitations, plus `artifacts/SHA256SUMS.txt`. Keep binaries off main.
- Publish the matching GitHub prerelease through the build publishing workflow when authorized. Verify the release assets before reporting success; if release publication is unavailable, provide the verified branch download and disclose the blocker. Never label unsigned or untested development images as production OTA releases, and never silently replace release assets.

- Treat release sequence and exact signed image digests as one immutable identity. A changed development BIN with an existing published release sequence is USB-only and must be explicitly marked as incompatible with that release’s signed OTA bundle. Before OTA-capable distribution, allocate a fresh release sequence and build the controller and matching button package under it; require the normal approval and publication gate. Never reuse an existing sequence for different signed bytes.
