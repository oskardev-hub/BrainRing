# BrainRing Arena — LAN501 development candidate (2026-12-06)

New optional test builds, source b988fb46be3178251057bbae3c418314d2681df8. Existing Stage 30 files are retained.

- **BrainRing_Android_LAN501_CANDIDATE.apk**: versionCode 501, same package and certificate as the exact published APK 499; supports in-place update subject to device installation. New LAN public-screen address and controller-owned classic score history/undo.
- **BrainRing_Controller_LAN501_CANDIDATE_USB_APP.bin**: ESP32-S3 controller APP image, USB-only development image; **NOT a signed OTA**. Embedded sequence 2160037 is unchanged, so this is not the existing signed image for that sequence. Hardware and rollback validation remain pending. Existing button firmware unchanged.
- Configure the organizers' LAN in Android Wi-Fi settings. Open http://brainring.local/ or the numeric address shown in Android. Public classic projector only; complete browser operator/editor and Arena scenario features remain under development.
- Build/test evidence: Android APK signed, ESP32-S3 full build succeeded, Android UI 12/12, native simulated OTA/recovery 76/76, architecture and browser protocol tests passed. No physical hardware, RF or actual Mac/Windows browser acceptance yet. No OTA catalogue change. Do not treat these files as a completed production Arena release.

---

# BrainRing Arena 0.2.16 — Stage 30

Original BrainRing architecture, no Gemini branch. Source: efb0542668997ab1cb6105bc9dc6e1ca704a24c3 (same source tree as local 47bcb8cda4b99886d6d0da5fc7f9cd0f70b10532). Freshly built 2026-12-05.

Stage 25–30 includes session/OTA ownership, recovery, abandoned activation reconciliation and precise OTA rejection diagnostics.

## Assets
- Android APK: versionCode 499, original package and signing certificate verified; same versionCode as previous OTA APK.
- ESP32-S3 4 MB controller and four-LED button: APP and complete USB images. FULL images include bootloader, partition table and OTA boot metadata; may overwrite existing stored data.
- SHA256SUMS.txt verifies all five build artifacts.

## Verification and limits
Both PlatformIO builds succeeded, APK compiled and signature verified; APP image checksums/hashes valid, merged image APP bytes verified. Earlier Stage 30 native regression report: 75/75. No new physical hardware or Android device test. Embedded firmware sequence remains 2160037, but the bytes are not the signed OTA bundle for that sequence. These development firmware images are USB-only, not approved OTA images. Existing OTA catalogue and stable builds are unchanged. No Windows build exists in this source tree.

## Archived signed firmware pair (2160037)

`BrainRing_2160037_SIGNED_ARCHIVE.brota` contains the existing 2026-12-01 signed envelope and its exact lamp/button APP images. ECDSA signature and both SHA-256 image hashes verified using the controller trusted public key and Android production parser. Historical owner-authorized test package, not newly device-tested or a newer LAN501 build. Provided for archival/manual retrieval only, subject to normal device compatibility and monotonic version checks. This upload does not change the automatic OTA catalogue or approve the LAN501 USB candidate.
