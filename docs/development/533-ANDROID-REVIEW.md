# Android 533 implementation and semantic review

This ledger records complete semantic reading of the Android production sources and the concrete changes made from GitHub baseline `d75d2a2b2789486d589faf2b10bf6e8ef5bc42b1` (Android 532). Source review and automated checks do not establish physical-device acceptance. No production signing credentials were accessed; no release package was signed or installed.

## Intended behavior and reviewed architecture

The controller owns live games. Android mirrors authoritative snapshots, and local rehearsals remain independent. Reading a question, opening buzzers, retrying the same question, skipping, and finishing a game are distinct actions. An established BLE session may remain alive while the screen is backgrounded; restored UI must wait for current controller context. Android and PC use the same canonical Arena web application. Ordinary venue Wi-Fi remains sufficient; browser trust uses approval from the paired controller.

Read `AGENTS.md`, `docs/development/BRAINRING_WORK_REQUIREMENTS.md`, `docs/architecture/ARCHITECTURE.md`, `docs/tournament/531-ARCHITECTURE.md`, `docs/arena/ARCHITECTURE_IMPLEMENTED.md`, `docs/arena/SCENARIO_FORMAT.md`, Android tournament requirements and the prior handoff. The older implemented-architecture document describes historical ArenaEngine files that were absent from the baseline; it is not evidence that the generic scenario runtime already existed.

## Concrete fixes and regression coverage

| User-visible failure or missing path | Implementation | Regression evidence |
| --- | --- | --- |
| A reloaded WebView could accept an old HTTP response under a reused JavaScript request ID; queued writes could survive abort or the old document. | HTTP replies, queued writes, cookies, document callbacks and public-window actions are scoped to document generation, WebView and controller target. Abort/timeout cancel the native queued FutureTask; reload/detach retire old jobs. An already transmitted command remains unconfirmed and is never automatically retried. | `ArenaModernConsoleTest` stale reply and blocked-worker cancellation/reload regression; actual-shim AbortSignal check. |
| Modern host had no usable scenario import/export. | Async `brAndroidFiles.open/save`, system picker, strict UTF-8, 1 MiB import / 4 MiB export, one pending picker, background I/O and deadline, explicit cancel/error, success after flush and close. | `OperatorTextDocumentTest`; UI provider-close failure, cancel, reload, stale URI, Unicode roundtrip and output bound. |
| Generic scenario chunks could split a multibyte UTF-8 sequence; form-only transport did not preserve bytes or response headers. | Separate scenario API lane, raw 8 KiB request chunks, 128 KiB response cap, exact Base64 transport, `X-Total` and content type. Public lane permits only its matching public snapshot. Own-upload cancellation is explicitly allowed. | `ArenaOperatorLanTest`; `test/operator-bridge533.test.cjs` actual-shim byte, abort, malformed-response and route checks. |
| Generic audio/text and public-screen local media could not be selected. Generic public container also matched the classic projector-button click hook. | Scoped image/audio/video/text picker on generic operator/public documents, explicit MIME validation and no capture intent; public assets include `api.js`; click hook matches `button#screen`. | 17 `ArenaModernConsoleTest` cases and Node shim regression. |
| All false-start-blocked teams caused a hidden skip. No explicit safe same-question retry existed. | Reading remains on the same question; explicit Retry requires firmware `classicRetry`, current authoritative context and Classic rules. Local retry preserves question, scores, history and manual blocks. Full team eligibility uses current hydrated roster. | `ClassicRetry533Test`, updated model false-start and Game tests; firmware contract coordinated separately. |
| A BLE read initiated before a new notification could later roll back the displayed phase. | Count authoritative notifications when a read actually begins; discard an older read after a newer authoritative notify. | `ClassicRetry533Test` stale read/context checks. |
| Long scenario names were silently narrowed to legacy 24 codepoints. | Decode/persist 40 codepoints and 96 UTF-8 bytes; writes use metadata `teamNameCodepoints:40`, otherwise legacy 24. Input filtering preserves whole Unicode codepoints and actual byte limit. | `TeamNamesTest` emoji, byte limits, malformed Unicode, persistence/rehearsal and UI roster flows. |
| A late wireless-options reply or stale browser-access approval could target a replacement connection/device. | Capture controller connection generation and selected MAC. Browser approval/revoke validates current generation; venue URL prefers a fresh numeric private IP. | `WirelessScreenTest`, `BrowserAccessScreenTest`. |
| Solid effect 0 existed in the firmware runtime but was excluded from Android's active effect list. | Include Solid as ID 0; retain the complete registered catalog. | `WledProfilesTest`; firmware `backends/wled/FX.cpp` registers `mode_static` before `addEffect`. |
| Update screen called all buttons current based only on an empty queue/cache, and promised automatic continuation that was disabled. | Separate controller/app currency from unverified button versions; text explains explicit lamp installation and button update actions. | `SoftwareUpdateUiTest` empty-queue assertion. |
| Active `.brota` import used retired BLE image commands that current firmware always rejects. | Verified selected file enters existing LocalWifiUpdater (38/33/39/40 and TCP), with current-controller/preflight/permission gates and no catalogue substitution. Explicit prepared-file result remains reachable, and activation still requires APK compatibility verification plus separate confirmation. | `SignedFileEntryTest` actual picker → signed public fixture → local staging, stale-controller rejection and prepared-file UI; OTA suite 96/96 passed. |

## Verification status

- Final full JVM runner: **61 passed, 0 failed**, including bounded 4 MiB output and Solid effect.
- Final full UI inventory: **639 passed, 0 failed**, 79 selected classes, explicit runtime SDK filter **23, 26, 32, 35**. This includes game, lifecycle, layout, browser access, wireless options, document/media handling, update UI and native integration. The old layout/preview fixtures now enter options through a real captured-MAC request rather than assigning `awaiting` directly; production freshness checks were retained.
- Separate modern-runtime group: **18 passed, 0 failed** with Robolectric 4.18.1: **8** activity cases on SDK 36; **10** cases on SDK 37, including actual framework `BluetoothGattConnectionSettings` reflection. These are reported separately from the 639-case run.
- Actual Android JavaScript shim Node contract: **passed** on the final adapter source.
- Rebuilt current native UI bridge with UBSan: **passed**, 20 production radio frames across two senders. The final Android suite uses this freshly compiled fixture and records its source/binary hashes.
- Production Java compiles against the official API 37 jar. Android **533 / 0.4.0** unsigned APK builds with verified zip alignment and all **20** packaged assets, including the final scenario polling/focus correction.

Final artifact: `BrainRing_Android_0.4.0_533_UNSIGNED-NOT-INSTALLABLE.apk`, **566,633 bytes**, SHA-256 `4b2ed55c0e82d0f8ffa24ec3b1e118d1d3e7112838bb5f7f5947adc91fef1be4`. It is explicitly unsigned and not installable. `verification-summary.json`, `artifact-manifest.json`, the UI manifests, `java-source-sha256.json`, `resource-inputs.json` and the native fixture manifest record the exact inputs. A final verification compared these recorded hashes with the current source tree and the packaged ZIP bytes.

## Actual remaining acceptance limits

The generic operator entry now connects to the integrated firmware route and final canonical assets; broad UI checks and final web asset repacking are complete. Signing and device installation are outside the authorized work. Physical Android/OEM background BLE, real document providers, venue Wi-Fi, projector attachment, ESP-NOW/GPIO/power behavior and flashed-device update success remain hardware acceptance work; no simulator result is presented as those observations. No known reproducible software blocker remains in the reviewed Android workflows.

Historical `ArenaConsole`/`ArenaTunnel`, `SuiteUpdater` and retired signed BLE transfer helpers were read, but were not reactivated as the modern user path. The modern app remains a bounded WebView host over the canonical implementation.

## Complete production reading inventory

All **139 Java production files (19,879 lines)** below were read completely and semantically, including nested generated R constants. Manifest, all 7 resource XML files, help copy and the Android bridge were also read. Generated canonical web assets are reviewed in the web/desktop workstream; third-party SDK/dependency sources are not counted as first-party application reading.

| Production file | Lines | Reviewed |
| --- | ---: | --- |
| `src/com/quizbuzzer/kolyademo/AccessNotifications.java` | 55 | yes |
| `src/com/quizbuzzer/kolyademo/AmbientBackground.java` | 7 | yes |
| `src/com/quizbuzzer/kolyademo/ApkIdentity.java` | 10 | yes |
| `src/com/quizbuzzer/kolyademo/ApkUpdateJob.java` | 30 | yes |
| `src/com/quizbuzzer/kolyademo/AppInstaller.java` | 216 | yes |
| `src/com/quizbuzzer/kolyademo/AppUpdateCatalog.java` | 36 | yes |
| `src/com/quizbuzzer/kolyademo/AppUpdateProvider.java` | 29 | yes |
| `src/com/quizbuzzer/kolyademo/ArenaConsole.java` | 362 | yes |
| `src/com/quizbuzzer/kolyademo/ArenaModernConsole.java` | 362 | yes |
| `src/com/quizbuzzer/kolyademo/ArenaOperatorLan.java` | 130 | yes |
| `src/com/quizbuzzer/kolyademo/ArenaScreen.java` | 260 | yes |
| `src/com/quizbuzzer/kolyademo/ArenaTunnel.java` | 150 | yes |
| `src/com/quizbuzzer/kolyademo/ArtNetScreen.java` | 219 | yes |
| `src/com/quizbuzzer/kolyademo/ArtNetSettings.java` | 53 | yes |
| `src/com/quizbuzzer/kolyademo/BatteryLevel.java` | 11 | yes |
| `src/com/quizbuzzer/kolyademo/BleConnector.java` | 34 | yes |
| `src/com/quizbuzzer/kolyademo/BleDiscovery.java` | 221 | yes |
| `src/com/quizbuzzer/kolyademo/BleGattCallbacks.java` | 471 | yes |
| `src/com/quizbuzzer/kolyademo/BleHandshake.java` | 214 | yes |
| `src/com/quizbuzzer/kolyademo/BlePolicy.java` | 19 | yes |
| `src/com/quizbuzzer/kolyademo/BleReadGate.java` | 30 | yes |
| `src/com/quizbuzzer/kolyademo/BleRecovery.java` | 367 | yes |
| `src/com/quizbuzzer/kolyademo/BleScanBudget.java` | 29 | yes |
| `src/com/quizbuzzer/kolyademo/BleTransactions.java` | 509 | yes |
| `src/com/quizbuzzer/kolyademo/BrowserAccessFrame.java` | 36 | yes |
| `src/com/quizbuzzer/kolyademo/BrowserGuide.java` | 21 | yes |
| `src/com/quizbuzzer/kolyademo/BuildInfo.java` | 8 | yes |
| `src/com/quizbuzzer/kolyademo/ButtonOtaTargets.java` | 66 | yes |
| `src/com/quizbuzzer/kolyademo/CheckpointRecovery.java` | 54 | yes |
| `src/com/quizbuzzer/kolyademo/ColorWheel.java` | 150 | yes |
| `src/com/quizbuzzer/kolyademo/ColorWheelModel.java` | 64 | yes |
| `src/com/quizbuzzer/kolyademo/ConnectionArtwork.java` | 16 | yes |
| `src/com/quizbuzzer/kolyademo/ConnectionService.java` | 42 | yes |
| `src/com/quizbuzzer/kolyademo/ControllerEvents.java` | 94 | yes |
| `src/com/quizbuzzer/kolyademo/ControllerHardwareEvent.java` | 20 | yes |
| `src/com/quizbuzzer/kolyademo/ControllerRulesDraft.java` | 56 | yes |
| `src/com/quizbuzzer/kolyademo/ControllerScoreHistory.java` | 58 | yes |
| `src/com/quizbuzzer/kolyademo/ControllerSettingsReducer.java` | 58 | yes |
| `src/com/quizbuzzer/kolyademo/ControllerSnapshot.java` | 12 | yes |
| `src/com/quizbuzzer/kolyademo/ControllerState.java` | 20 | yes |
| `src/com/quizbuzzer/kolyademo/DeviceScreen.java` | 190 | yes |
| `src/com/quizbuzzer/kolyademo/DeviceSettingsRequest.java` | 102 | yes |
| `src/com/quizbuzzer/kolyademo/DiagnosticArchive.java` | 10 | yes |
| `src/com/quizbuzzer/kolyademo/DiagnosticCapture.java` | 16 | yes |
| `src/com/quizbuzzer/kolyademo/DiagnosticJournal.java` | 11 | yes |
| `src/com/quizbuzzer/kolyademo/EdgeFadeScrollView.java` | 14 | yes |
| `src/com/quizbuzzer/kolyademo/EffectEditor.java` | 144 | yes |
| `src/com/quizbuzzer/kolyademo/EffectProfile.java` | 16 | yes |
| `src/com/quizbuzzer/kolyademo/ExpressiveProgress.java` | 23 | yes |
| `src/com/quizbuzzer/kolyademo/FirmwareBleLink.java` | 143 | yes |
| `src/com/quizbuzzer/kolyademo/FirmwareFile.java` | 44 | yes |
| `src/com/quizbuzzer/kolyademo/FirmwareVersion.java` | 35 | yes |
| `src/com/quizbuzzer/kolyademo/FloatingPageLayout.java` | 56 | yes |
| `src/com/quizbuzzer/kolyademo/FrameDiagnosticSample.java` | 7 | yes |
| `src/com/quizbuzzer/kolyademo/FrameRatePolicy.java` | 22 | yes |
| `src/com/quizbuzzer/kolyademo/Game.java` | 927 | yes |
| `src/com/quizbuzzer/kolyademo/GameCodec.java` | 206 | yes |
| `src/com/quizbuzzer/kolyademo/GamePersistence.java` | 41 | yes |
| `src/com/quizbuzzer/kolyademo/GameRepository.java` | 55 | yes |
| `src/com/quizbuzzer/kolyademo/GameScreen.java` | 91 | yes |
| `src/com/quizbuzzer/kolyademo/GameStateJournal.java` | 97 | yes |
| `src/com/quizbuzzer/kolyademo/GlassDrawable.java` | 42 | yes |
| `src/com/quizbuzzer/kolyademo/HelpScreen.java` | 222 | yes |
| `src/com/quizbuzzer/kolyademo/IndicatorSettingsEditor.java` | 80 | yes |
| `src/com/quizbuzzer/kolyademo/JournalScreen.java` | 171 | yes |
| `src/com/quizbuzzer/kolyademo/KnowledgeBase.java` | 115 | yes |
| `src/com/quizbuzzer/kolyademo/LampNetwork.java` | 33 | yes |
| `src/com/quizbuzzer/kolyademo/LampScreen.java` | 8 | yes |
| `src/com/quizbuzzer/kolyademo/LedEngine.java` | 185 | yes |
| `src/com/quizbuzzer/kolyademo/LedLayout.java` | 18 | yes |
| `src/com/quizbuzzer/kolyademo/LedPreview.java` | 73 | yes |
| `src/com/quizbuzzer/kolyademo/LedSettings.java` | 107 | yes |
| `src/com/quizbuzzer/kolyademo/LegacyBrainRing.java` | 47 | yes |
| `src/com/quizbuzzer/kolyademo/LightSettings.java` | 100 | yes |
| `src/com/quizbuzzer/kolyademo/LocalWifiUpdater.java` | 603 | yes |
| `src/com/quizbuzzer/kolyademo/MainActivity.java` | 1386 | yes |
| `src/com/quizbuzzer/kolyademo/ManagedUpdateScreen.java` | 322 | yes |
| `src/com/quizbuzzer/kolyademo/ManualUpdatePlan.java` | 359 | yes |
| `src/com/quizbuzzer/kolyademo/MiniBle.java` | 789 | yes |
| `src/com/quizbuzzer/kolyademo/MiniPacket.java` | 254 | yes |
| `src/com/quizbuzzer/kolyademo/Motion.java` | 47 | yes |
| `src/com/quizbuzzer/kolyademo/NavCapsuleDrawable.java` | 61 | yes |
| `src/com/quizbuzzer/kolyademo/OperationEpoch.java` | 8 | yes |
| `src/com/quizbuzzer/kolyademo/OperatorDocumentFiles.java` | 128 | yes |
| `src/com/quizbuzzer/kolyademo/OperatorMediaPicker.java` | 77 | yes |
| `src/com/quizbuzzer/kolyademo/OperatorTextDocument.java` | 49 | yes |
| `src/com/quizbuzzer/kolyademo/OtaCommandJournal.java` | 92 | yes |
| `src/com/quizbuzzer/kolyademo/OtaNotice.java` | 302 | yes |
| `src/com/quizbuzzer/kolyademo/OtaSendPacing.java` | 8 | yes |
| `src/com/quizbuzzer/kolyademo/PanelChrome.java` | 10 | yes |
| `src/com/quizbuzzer/kolyademo/PhoneOtaCatalog.java` | 92 | yes |
| `src/com/quizbuzzer/kolyademo/ProductChoices.java` | 41 | yes |
| `src/com/quizbuzzer/kolyademo/ProductDialog.java` | 257 | yes |
| `src/com/quizbuzzer/kolyademo/ProductIcon.java` | 129 | yes |
| `src/com/quizbuzzer/kolyademo/ProductMark.java` | 38 | yes |
| `src/com/quizbuzzer/kolyademo/ProductScrollView.java` | 30 | yes |
| `src/com/quizbuzzer/kolyademo/QuizGameScreen.java` | 894 | yes |
| `src/com/quizbuzzer/kolyademo/R.java` | 30 | yes |
| `src/com/quizbuzzer/kolyademo/RehearsalFile.java` | 163 | yes |
| `src/com/quizbuzzer/kolyademo/RehearsalScreen.java` | 244 | yes |
| `src/com/quizbuzzer/kolyademo/ReleaseAssetSource.java` | 81 | yes |
| `src/com/quizbuzzer/kolyademo/ScanMatch.java` | 18 | yes |
| `src/com/quizbuzzer/kolyademo/SceneFocus.java` | 53 | yes |
| `src/com/quizbuzzer/kolyademo/SeasonPalette.java` | 69 | yes |
| `src/com/quizbuzzer/kolyademo/SessionRepository.java` | 275 | yes |
| `src/com/quizbuzzer/kolyademo/SettingsScreen.java` | 549 | yes |
| `src/com/quizbuzzer/kolyademo/SignedFirmwareFile.java` | 38 | yes |
| `src/com/quizbuzzer/kolyademo/SignedFirmwareUploader.java` | 239 | yes |
| `src/com/quizbuzzer/kolyademo/SkyAtmosphere.java` | 39 | yes |
| `src/com/quizbuzzer/kolyademo/SnowCapDrawable.java` | 83 | yes |
| `src/com/quizbuzzer/kolyademo/SoftwareUpdateScreen.java` | 371 | yes |
| `src/com/quizbuzzer/kolyademo/SoundImport.java` | 161 | yes |
| `src/com/quizbuzzer/kolyademo/SoundPcm.java` | 30 | yes |
| `src/com/quizbuzzer/kolyademo/SoundSettings.java` | 65 | yes |
| `src/com/quizbuzzer/kolyademo/SoundTransfer.java` | 74 | yes |
| `src/com/quizbuzzer/kolyademo/SoundUi.java` | 448 | yes |
| `src/com/quizbuzzer/kolyademo/SuiteUpdater.java` | 193 | yes |
| `src/com/quizbuzzer/kolyademo/TeamExtension.java` | 35 | yes |
| `src/com/quizbuzzer/kolyademo/TeamNameFilter.java` | 21 | yes |
| `src/com/quizbuzzer/kolyademo/TeamNames.java` | 63 | yes |
| `src/com/quizbuzzer/kolyademo/TeamRosterState.java` | 96 | yes |
| `src/com/quizbuzzer/kolyademo/TeamScreen.java` | 618 | yes |
| `src/com/quizbuzzer/kolyademo/TransportEvents.java` | 70 | yes |
| `src/com/quizbuzzer/kolyademo/UiPalette.java` | 9 | yes |
| `src/com/quizbuzzer/kolyademo/UiSpacing.java` | 10 | yes |
| `src/com/quizbuzzer/kolyademo/UiWidgets.java` | 206 | yes |
| `src/com/quizbuzzer/kolyademo/UpdateCoordinator.java` | 42 | yes |
| `src/com/quizbuzzer/kolyademo/UpdateLane.java` | 9 | yes |
| `src/com/quizbuzzer/kolyademo/UpdatePhase.java` | 23 | yes |
| `src/com/quizbuzzer/kolyademo/WeatherBackdrop.java` | 105 | yes |
| `src/com/quizbuzzer/kolyademo/WeatherFeed.java` | 55 | yes |
| `src/com/quizbuzzer/kolyademo/WeatherState.java` | 57 | yes |
| `src/com/quizbuzzer/kolyademo/WeatherTheme.java` | 55 | yes |
| `src/com/quizbuzzer/kolyademo/WifiScreen.java` | 586 | yes |
| `src/com/quizbuzzer/kolyademo/WifiSettings.java` | 18 | yes |
| `src/com/quizbuzzer/kolyademo/WirelessProtocol.java` | 20 | yes |
| `src/com/quizbuzzer/kolyademo/WirelessScreen.java` | 487 | yes |
| `src/com/quizbuzzer/kolyademo/WledCatalog.java` | 21 | yes |
| `src/com/quizbuzzer/kolyademo/rgb165/R.java` | 24 | yes |
| `AndroidManifest.xml` | 27 | yes |
| `res/anim/dialog_enter.xml` | 1 | yes |
| `res/anim/dialog_exit.xml` | 1 | yes |
| `res/drawable/dialog_background.xml` | 1 | yes |
| `res/drawable/ic_launcher.xml` | 9 | yes |
| `res/values/colors.xml` | 1 | yes |
| `res/values/styles.xml` | 4 | yes |
| `res/values/update_panel.xml` | 1 | yes |
| `assets/help/uk.txt` | 324 | yes |
| `assets/operator-android-local.js` | 68 | yes |

## Additional firmware islands reviewed

All production headers in `WirelessCommon/`, `WirelessButtons/src/main.cpp`, `ButtonOta.h`, `LedPowerSwitch.h`, `WifiUpdate.h` and button PlatformIO configuration were read completely. Also read the lamp managed-update/checkpoint implementation and the production lighting, Art-Net and audio paths listed below. The retired `DirectOta` and legacy Wi-Fi shim were traced as historical paths, not re-enabled.

**Confirmed and fixed:** after USB replacement or rollback, a button retained an old `StageRecord.state=2` forever because `acceptRunning(true)` returned false for the new running image. The loop now calls `reconcileActivation(true,2)` after boot, bounded to once per five seconds, and never while the old process awaits its explicit INSTALL reboot. A proven mismatch writes a tombstone without advancing the signed floor; unreadable flash or failed NVS writes leave the record for retry.

**Verification:** 29 production button queue/loop and staging cases passed with the existing genuinely signed public fixture, real OpenSSL SHA-256/ECDSA and UBSan. New cases cover same-partition USB replacement, rollback to the other partition, read error and retry, tombstone write failure. Cached PlatformIO S3 button build passed: flash 788,369 / 1,310,720 bytes, RAM 49,796 / 327,680 bytes. This is an unsigned developer BIN, not a signed OTA release or flashed-device observation.

**UI correction from audio review:** firmware deliberately drives built-in tones at fixed 50% duty; only PCM volume is variable. Android now labels that slider “Гучність файлів” and explains the fixed built-in level instead of claiming a general volume control.

**Suite/update integration:** `SuiteUpdate.cpp` was read in full and its declarations/callers traced. No alternate activation route was found: commit requires a durable held checkpoint and its matching token; retired unsigned launch and BLE image commands remain rejected. A confirmed generic-session conflict was fixed in `ManagedOta.cpp`: local Wi-Fi staging and button admission now reject active generic sessions even when their projected legacy phase appears idle. The checkpoint barrier rechecks generic activity immediately before setting `held`. The exported `managedBusy()` predicate distinguishes active maintenance from a harmless prepared cache and uses atomic flags where the asynchronous web handler observes it; the runtime owner integrated that predicate in scenario command admission.

**Suite regression evidence:** the actual managed runtime passed **60 scenarios** (44 required + 16 additional) with real crypto and UBSan. Three new cases exercise generic session blocking of Wi-Fi/button updates, activation refusal, and a session that starts between the barrier checks. Existing staged OTA/header tests passed 26 cases plus the newer-USB floor case. These tests use isolated test keys and simulated flash/NVS, never production release approval or hardware evidence.

| Additional reviewed production source | Lines |
| --- | ---: |
| `source/arena02/firmware/WirelessCommon/AppImageGuard.h` | 18 |
| `source/arena02/firmware/WirelessCommon/ApprovedRelease.h` | 43 |
| `source/arena02/firmware/WirelessCommon/AutoPairing.h` | 34 |
| `source/arena02/firmware/WirelessCommon/BatteryLevel.h` | 69 |
| `source/arena02/firmware/WirelessCommon/BatterySleep.h` | 13 |
| `source/arena02/firmware/WirelessCommon/ButtonBinding.h` | 21 |
| `source/arena02/firmware/WirelessCommon/ButtonChargeRuntime.h` | 31 |
| `source/arena02/firmware/WirelessCommon/ButtonEffects.h` | 67 |
| `source/arena02/firmware/WirelessCommon/ButtonGamma.h` | 33 |
| `source/arena02/firmware/WirelessCommon/ButtonInputRuntime.h` | 65 |
| `source/arena02/firmware/WirelessCommon/ButtonLed.h` | 21 |
| `source/arena02/firmware/WirelessCommon/ButtonOptions.h` | 55 |
| `source/arena02/firmware/WirelessCommon/ButtonPower.h` | 37 |
| `source/arena02/firmware/WirelessCommon/ButtonRadioLane.h` | 39 |
| `source/arena02/firmware/WirelessCommon/ButtonRoster.h` | 13 |
| `source/arena02/firmware/WirelessCommon/ButtonVersion.h` | 16 |
| `source/arena02/firmware/WirelessCommon/Capacity.h` | 3 |
| `source/arena02/firmware/WirelessCommon/ChargeIndicator.h` | 80 |
| `source/arena02/firmware/WirelessCommon/DiagnosticEvent.h` | 11 |
| `source/arena02/firmware/WirelessCommon/DiagnosticPage.h` | 15 |
| `source/arena02/firmware/WirelessCommon/DiagnosticRadio.h` | 16 |
| `source/arena02/firmware/WirelessCommon/DiagnosticRetention.h` | 14 |
| `source/arena02/firmware/WirelessCommon/DirectOta.h` | 101 |
| `source/arena02/firmware/WirelessCommon/GameIndicator.h` | 59 |
| `source/arena02/firmware/WirelessCommon/HostLight.h` | 51 |
| `source/arena02/firmware/WirelessCommon/ManagedAdmission.h` | 26 |
| `source/arena02/firmware/WirelessCommon/OtaBootHealth.h` | 26 |
| `source/arena02/firmware/WirelessCommon/OtaFlash.h` | 25 |
| `source/arena02/firmware/WirelessCommon/OtaGesture.h` | 22 |
| `source/arena02/firmware/WirelessCommon/OtaLed.h` | 16 |
| `source/arena02/firmware/WirelessCommon/OtaProtocol.h` | 28 |
| `source/arena02/firmware/WirelessCommon/PairingStore.h` | 47 |
| `source/arena02/firmware/WirelessCommon/QuizFeedback.h` | 77 |
| `source/arena02/firmware/WirelessCommon/RadioProtocol.h` | 115 |
| `source/arena02/firmware/WirelessCommon/ReleaseCrypto.h` | 17 |
| `source/arena02/firmware/WirelessCommon/ReleaseVersion.h` | 12 |
| `source/arena02/firmware/WirelessCommon/StagedOta.h` | 139 |
| `source/arena02/firmware/WirelessCommon/TrustedReleaseKey.h` | 8 |
| `source/arena02/firmware/WirelessCommon/WakePress.h` | 20 |
| `source/arena02/firmware/WirelessButtons/src/ButtonOta.h` | 285 |
| `source/arena02/firmware/WirelessButtons/src/LedPowerSwitch.h` | 35 |
| `source/arena02/firmware/WirelessButtons/src/WifiUpdate.h` | 9 |
| `source/arena02/firmware/WirelessButtons/src/main.cpp` | 954 |
| `source/arena02/firmware/BrainRing/src/runtime/ManagedOta.cpp` | 852 |
| `source/arena02/firmware/BrainRing/src/runtime/SuiteUpdate.cpp` | 83 |
| `source/arena02/firmware/BrainRing/src/runtime/ManagedCheckpoint.h` | 137 |
| `source/arena02/firmware/BrainRing/src/runtime/ManagedCheckpointLegacy.h` | 110 |
| `source/arena02/firmware/BrainRing/src/runtime/ManagedDeployment.h` | 3 |
| `source/arena02/firmware/BrainRing/src/runtime/LightingProjection.h` | 45 |
| `source/arena02/firmware/BrainRing/src/runtime/LedOutput.cpp` | 38 |
| `source/arena02/firmware/BrainRing/src/runtime/ArtNetRuntime.cpp` | 130 |
| `source/arena02/firmware/BrainRing/src/runtime/ArtNetModel.h` | 91 |
| `source/arena02/firmware/BrainRing/src/runtime/ArtNetRgb.h` | 47 |
| `source/arena02/firmware/BrainRing/src/runtime/ArtNetDiscovery.h` | 21 |
| `source/arena02/firmware/BrainRing/src/runtime/AudioRuntime.cpp` | 130 |
| `source/arena02/firmware/BrainRing/src/runtime/SoundAudio.h` | 436 |
| `source/arena02/firmware/BrainRing/src/runtime/SoundProtocol.h` | 60 |
| `source/arena02/firmware/BrainRing/src/runtime/SoundCueRouting.h` | 59 |
| `source/arena02/firmware/BrainRing/src/runtime/ToneMelody.h` | 56 |
| `source/arena02/firmware/BrainRing/src/runtime/LocalOtaWire.h` | 51 |
| `source/arena02/firmware/BrainRing/src/runtime/ButtonOtaEvidence.h` | 16 |
| `source/arena02/firmware/BrainRing/src/runtime/StripLayout.h` | 30 |
| `source/arena02/firmware/BrainRing/src/runtime/MiniState.h` | 46 |
| `source/arena02/firmware/BrainRing/src/runtime/MiniEffects.h` | 218 |
| `source/arena02/firmware/BrainRing/src/runtime/LampState.h` | 70 |
| `source/arena02/firmware/BrainRing/src/runtime/EffectProfile.h` | 9 |
| `source/arena02/firmware/BrainRing/src/runtime/FalseStartCue.h` | 9 |
| `source/arena02/firmware/BrainRing/src/adapters/WledLighting.cpp` | 52 |
| `source/arena02/firmware/BrainRing/src/ports/Lighting.h` | 18 |
