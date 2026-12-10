# Public Android update test fixtures

These inputs exercise the existing production certificate and firmware signature
verification. They do not generate signing keys, approve a new OTA release, or
make a USB development image eligible for OTA.

## Android identity

`brainring-transition-public.der.b64` contains only the public X.509 certificate
from `META-INF/BRAINRIN.RSA` in the published Android 529 APK.

- Repository source: commit `04bb834c624ca2ae7cc23c1b17f74e2900560d82`,
  `release-payloads/529/app.apk` in `oskardev-hub/BrainRing`.
- APK SHA256: `e425b7225ee48a7a8508247295f3000deb3a8a8c96fc7bbe56a30162f65f8178`.
- Public certificate DER: 1049 bytes, SHA256
  `85b8d0700bac8d823403d4060d61a70f754279c4e423d0db92af60f988d498df`.
- `LegacyMigrationUiTest` uses this certificate to represent the recognized
  transition lineage. Unknown certificates and a non-lower version remain rejected.

`BR_PUBLIC_CERT` or `-Dbr.public.cert` can select a DER copy; the helper requires
the same fingerprint before running the trust checks.

## Signed firmware transport

`OtaCommandJournalTest` requires the unchanged historical 2160037 signed archive.
The prior test hard-coded another machine's 2160036 directory; the portable test
now accepts `BR_SIGNED_FIXTURE` (or `-Dbr.signed.fixture`). Its exact input hash is
checked before the normal `SignedFirmwareFile` image hashes and ECDSA verification.

The archived bytes are present at the same pinned repository commit under
`server/brainring-ota/repository/2160037/`. Retrieve these existing public artifacts
with the normal authenticated GitHub reader for this private repository:

| File | Bytes | SHA256 |
|---|---:|---|
| `manifest.bin` | 266 | `cab3d114cc2472d8cccda7846be56fc8cbef0ec21e18515955a271b11f614f9b` |
| `lamp.bin` | 1419920 | `cdc8f7080237f8c03f19279afdef475a3c1781502879c97b66d23f5de0fb2bd7` |
| `button.bin` | 785616 | `c27b1365ef6068a03a3a96fa031a1b6ed4428d68f71692b1015bd0ba99e21c19` |

Concatenate in **manifest, lamp, button** order. The resulting 2205802-byte
`BrainRing_2160037_SIGNED_ARCHIVE.brota` has SHA256
`afd2338d88d24858b2a3044ced40f95ba0b7e44a5df8c41f68aa0ed68fe45fd6`, also recorded
on historical GitHub archive asset 841939146. Store these binary test inputs in a
local/CI cache outside the source checkout. Missing or differing inputs fail with
an explicit error; tests are not silently skipped and no unsigned substitute is
accepted.

The release list currently places that archive in the historical draft
`dev-stage-30`. The test uses its authentic existing bytes solely as a transport
and signature fixture, without claiming current release approval. Simulated ATT
responses test updater acknowledgement, persistence, cancellation and recreation;
they do not demonstrate a physical OTA install.
