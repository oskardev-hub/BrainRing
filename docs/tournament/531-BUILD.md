# BrainRing 531 / 2160048: результаты сборки

Дата: 10 декабря 2026. Исходная основа — точный 530 `d9d01c75f7ceb5a64ffcfc534861e48c538f694d`; недостающие компоненты кнопки/desktop/release tooling восстановлены из официального 529 `04bb834c624ca2ae7cc23c1b17f74e2900560d82`. Новые исправления входят в commit текущего документа. Бинарные файлы поставляются отдельно от GitHub source tree.

## Версии и канал

| Компонент | Значение |
| --- | --- |
| Android | `com.quizbuzzer.kolyademo.brainring`,0.4.0, versionCode531 |
| Лампа и кнопка | releaseSequence2160048 |
| Канал лампы | `BrainRing_Arena_0.4.0_ACCESS_USB_2160048` |
| Maintenance checkpoint | `BRGAME03`, Core7504байта + Arena1176байт + desktop payload |
| Checkpoint ABI | `65728fd8114ff198de568a6075f09f27` |
| Состояние APK | **UNSIGNED, не устанавливается**; production signer ещё не применён |
| Требуемый сертификат APK | `85b8d0700bac8d823403d4060d61a70f754279c4e423d0db92af60f988d498df` |
| Firmware OTA | Подписанный OTA-пакет и разрешение выпуска не создавались |

## Финальные файлы

SHA-256 относится к полному файлу. APP записывается по `0x10000` вместе со штатным selector по `0xE000`; FULL записывается с `0x0` и затрагивает NVS. Процедура и ограничения — в [531-TOURNAMENT.md](531-TOURNAMENT.md).

| Файл | Размер, байт | SHA-256 |
| --- | ---: | --- |
| `BrainRing_Lamp_2160048_APP.bin` | 1721904 | `fc423486baebfd339ed16874a1e7d43669e26841e849deb73bed2f60629a1b86` |
| `BrainRing_Lamp_2160048_FULL.bin` | 1787440 | `6a6518503deb37bbdad9f99b7773833506e3e655d93bd83d07d3f01728f440b9` |
| `BrainRing_Button4LED_2160048_APP.bin` | 788432 | `5e8eae10ca4e8c974de51cbd8340f27e3b4d3968f7b6daf3f129f52a9e4d495f` |
| `BrainRing_Button4LED_2160048_FULL.bin` | 853968 | `f4d1f494f30ce0134576bd967b6b72a96b6739f81f23e0f62f858a4871585f55` |
| `OTA-selector-0xE000.bin` | 8192 | `f94c5d786a7a8fab06ac5d10e33bf37711a6697636dc037559ea19cc410a17f0` |
| `BrainRing_Android_0.4.0_531_UNSIGNED-NOT-INSTALLABLE.apk` | 526985 | `daeedd3704ff02bc1820ae0c3fa71778a124fbfabf6a972bb1a782fe9e86379d` |

## Firmware: фактические ограничения

| Показатель | Лампа | Кнопка4LED |
| --- | ---: | ---: |
| Статическая RAM | 119668/327680 (36,5%) | 49796/327680 (15,2%) |
| Linker Flash | 1721433/1769472 (97,3%) | 787993/1310720 (60,1%) |
| Размер raw APP | 1721904 | 788432 |
| Свободно в APP-слоте после raw BIN | 47568 | 522288 |
| Размер APP-слота | `0x1B0000` | `0x140000` |
| Адрес app1 | `0x1C0000` | `0x150000` |

Оба образа: ESP32-S3, chipID9, DIO80MHz, flash 4 МБ. Лампа использует профиль `dio_qspi`/PSRAM. `esptool` 4.5.1 проверил image checksums/digests; FULL собран из точных bootloader, partition table и APP соответствующей сборки. Сегменты FULL дополнительно сопоставлены побайтово с исходными файлами. Все пять поддерживаемых legacy ABI marker и текущий marker найдены в готовом lamp BIN.

Статическая RAM не измеряет свободную динамическую память при Wi-Fi/BLE/OTA. Свободные47568байт Flash — небольшой запас: каждую следующую сборку необходимо снова проверять по фактическому raw BIN и таблице разделов.

Xtensa `-fstack-usage`: `SettingsRecord::decode`192байта после переноса временного Core в heap; `ManagedCheckpointLegacy::import`320байт после placement reconstruction вместо прежних7568байт. Крупнейшие оставшиеся собственные recovery frames: `restoreArenaProgress`3440, `Arena::migrateLegacy`2320, `restoreClassicProgress`2608байт; они выполняются на boot/loop task с 16 384 байтами. Shared OTA/settings worker имеет 12 288 байт; его непосредственные frames `fetchLocalOnce`2224, `fastNodeOnce`1248, `SessionProgress::decode`1232байта. Это статические размеры отдельных функций, не измеренный общий high-water mark: внутренние SDK calls и реальная нагрузка проверяются на устройстве.

## Выполненные проверки

| Проверка | Результат |
| --- | --- |
| Portable gate | 79/79 PASS |
| Android JVM models | 59 PASS |
| Android UI, Robolectric SDK35 | 58 PASS |
| Настоящий Chromium: keyboard, media, confirmation scope, poll race | 4/4 PASS |
| `tests/run_native.py`, повтор после окончательного ABI/stack fix | 84 PASS; actual OTA/runtime, real test ECDSA/SHA, UBSan |
| Frozen530/historical maintenance migration, int32 и raw Arena timers | 18 PASS; UBSan |
| Actual sender/receiver radio runtime fixture | 4 PASS |
| Финальные PlatformIO lamp + button | PASS |
| Финальная Java/D8/resources/zipalign APK | PASS; APK без подписи |
| Desktop UDP command retry/stale response | PASS |
| Desktop Go tests и cross-build Windows/macOS | PASS; Go 1.24.7, 184,6 с; проверка запуска на физических ОС ещё не проведена |

RF/SDK/flash/NVS части native проверок моделируются. Они не подтверждают физическую радиодальность, батареи,128 реальных кнопок, тепловой режим, запас heap или устойчивость питания. Browser tests используют настоящий Chromium и производственные страницы с lamp simulator. UI tests не заменяют запуск на телефоне.

## Инструменты

PlatformIO platform `espressif32@6.9.0`; Arduino ESP32 framework `3.20017.241212+sha.dcc1105b`; Xtensa8.4.0+2021r2patch5; esptool4.5.1. Использованы pinned библиотеки из project definitions. Android: JDK 21, API 37, D8/R8 и существующие Android build-tools. Desktop source требует Go 1.24.7+; для сборки использован официальный Linux ARM64 Go 1.24.7, архив SHA-256 `fd2bccce882e29369f56c86487663bb78ba7ea9e02188a5b0269303a0c3d33ab`, сверенный с метаданными `go.dev/dl`. Desktop ZIP и их контрольные суммы записываются в manifest отдельного комплекта; это cross-build, без проверки запуска на физических Windows/macOS.

Selector — неизменённый `tools/partitions/boot_app0.bin` указанного Arduino framework. Его размер8192байта, `ota_seq=1`, CRC32`0x4743989a`; используется штатным PlatformIO upload recipe по адресу `0xE000`. Назначение `otadata` описано в [ESP-IDF 4.4.7 OTA documentation](https://docs.espressif.com/projects/esp-idf/en/v4.4.7/esp32s3/api-reference/system/ota.html).

Подпись опубликованного529 APK проверена отдельно: файл совпал с GitHub asset SHA-256 `e425b7225ee48a7a8508247295f3000deb3a8a8c96fc7bbe56a30162f65f8178`, `apksigner verify` подтвердил сертификат текущей Android-линии. Это подтверждает требуемую идентичность, но не предоставляет доступ к production signing key531.
