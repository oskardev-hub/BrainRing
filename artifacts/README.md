# BrainRing Arena 0.2.16 — Stage 30

Original BrainRing architecture, no Gemini branch. Source: efb0542668997ab1cb6105bc9dc6e1ca704a24c3 (same source tree as local 47bcb8cda4b99886d6d0da5fc7f9cd0f70b10532). Freshly built 2026-12-05.

Stage 25–30 includes session/OTA ownership, recovery, abandoned activation reconciliation and precise OTA rejection diagnostics.

## Assets
- Android APK: versionCode 499, original package and signing certificate verified; same versionCode as previous OTA APK.
- ESP32-S3 4 MB controller and four-LED button: APP and complete USB images. FULL images include bootloader, partition table and OTA boot metadata; may overwrite existing stored data.
- SHA256SUMS.txt verifies all five build artifacts.

## Verification and limits
Both PlatformIO builds succeeded, APK compiled and signature verified; APP image checksums/hashes valid, merged image APP bytes verified. Earlier Stage 30 native regression report: 75/75. No new physical hardware or Android device test. Embedded firmware sequence remains 2160037, but the bytes are not the signed OTA bundle for that sequence. These development firmware images are USB-only, not approved OTA images. Existing OTA catalogue and stable builds are unchanged. No Windows build exists in this source tree.
