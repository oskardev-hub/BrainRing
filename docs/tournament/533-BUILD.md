# BrainRing 533 / 2160050: сборки и доказательства

Дата: 10 декабря 2026. База GitHub main — `d75d2a2b2789486d589faf2b10bf6e8ef5bc42b1`.
Проверялись текущие исходники; более ранние результаты 532 не подставляются вместо этой проверки.
Инструкция и границы применения — [533-TOURNAMENT.md](533-TOURNAMENT.md).

## Точные артефакты

| Файл | Байты | SHA-256 |
| --- | ---: | --- |
| `BrainRing-Lamp-2160050-APP.bin` | 1766192 | `b67cb83305b0c1ddfc3dd6d2ba8b10b2f64735c7d657e7aaaec5513fe882e856` |
| `BrainRing-Button4LED-2160050-APP.bin` | 788816 | `35497baac73f96163a1003b595de98ccc452acaf15e799e8aa1db3bd82438851` |
| `BrainRing-Android-533-UNSIGNED.apk` | 566633 | `4b2ed55c0e82d0f8ffa24ec3b1e118d1d3e7112838bb5f7f5947adc91fef1be4` |
| `BibleArenaLocal-Windows-1.0.3.zip` | 2809365 | `ea90c62fd604ed25768548be5be613d8f8396687224f858a9ce846326734101c` |
| `BibleArenaLocal-Mac-1.0.3.zip` | 5394927 | `4c7e3c422961301acc81d2d31afbaaeedf18c63854ad4a9376ac6b830f245b2e` |
| `OTA-selector-0xE000.bin` | 8192 | `f94c5d786a7a8fab06ac5d10e33bf37711a6697636dc037559ea19cc410a17f0` |

Android package `com.quizbuzzer.kolyademo.brainring`, versionName0.4.0, versionCode533.
APK **не подписан и не устанавливается**. Требуемый прежний сертификат SHA-256:
`85b8d0700bac8d823403d4060d61a70f754279c4e423d0db92af60f988d498df`.
Новый ключ не создавался. Production OTA-пакет и каталог для2160050 не выпускались.

## Firmware и память

| Показатель | Лампа | Кнопка4LED |
| --- | ---: | ---: |
| Linker Flash | 1765721 / 1769472 | 788369 / 1310720 |
| Raw APP | 1766192 | 788816 |
| Свободно в APP-слоте | **3280** | **521904** |
| Статическая RAM | 119268 / 327680 | 49796 / 327680 |
| app0 offset / size | 0x10000 / 0x1B0000 | 0x10000 / 0x140000 |
| app1 offset | 0x1C0000 | 0x150000 |

Оба image header: ESP32-S3, DIO,80MHz,4MiB. esptool4.5.1 проверил checksum и image validation hash обоих финальных BIN.
Partition table лампы SHA256 `295240ef93436f57e4520a00a89b2b844e28f17adccd346fbcd200ad767467a4`,
кнопки `148b959cbff1c38aa8e1d5c0ba9d612c54997b945e56a63f41223eef650653a1` — совпадают с532.
В составе безопасного APP-комплекта нет FULL-образа, заполняющего NVS.

Лампа собрана с LTO при compile и link, pinned minifier уменьшает статические web-ресурсы.
HTTP/TLS читают одну общую копию ArenaAssets.cpp. Отключён только WebSocket глобального старого
WLED-сервера, который приложение не запускает; действующий BrainRing HTTP/TLS и игровые возможности
сохранены. Arduino SDK/linker, разделы и аппаратный профиль не заменялись. Запас Flash мал и не
предполагает свободного места для следующих функций.

По реальному финальному Xtensa ELF: frame scenarioWeb1488байт (было2512), commandRequest688,
Package::load1664. Рабочая строка экспорта1024байта перенесена в TaskMemory; stack задачи не
увеличивался. Это размеры отдельных frames, а не измеренный hardware high-water mark.
Большие пакет/проекция/Game размещаются в PSRAM. Native Game10960байт, checkpoint17199байт.

## Программная проверка

| Набор | Итог и что проверялось |
| --- | --- |
| Host | **80/80 PASS**: реальный Core/Arena, вход команд, фальстарты/Retry, очередь, таймеры, roster, свет/звук, хранение и новые сценарии |
| Web | **9/9 PASS**: обе canonical gzip parity, JS-контракты, JSONL upload, keyboard/media/stage, desktop протоколы |
| Браузер | **11/11 PASS** в настоящем Chromium: fixed турнир36+4, Classic, два ведущих, черновики, сеть, localhost helper и полный generic editor→game→history |
| Радио | **3/3 PASS** верхнего gate: full production sender/receiver, durable options и native Android bridge |
| Подписанные OTA | **26 PASS** stage/button + **60 PASS** actual ManagedOta/checkpoint; настоящая ECDSA/SHA, подменённые flash/NVS/HTTP, UBSan |
| Миграции | **18/18 PASS**, frozen530 и исторические импорты, int32/Arena, повреждённые и несовместимые записи |
| Scenario engine | **6 групп UBSan PASS**, все семь типов, распределение очков, cards, undo/reset/replay и human verdict |
| Scenario storage | **6 групп UBSan PASS**, CAS/device/tab fencing, body duplicate, crash cuts, full source integrity, history lifetime/pagination/export |
| Scenario host | **4 группы UBSan PASS**, точный answer expiry, stale intent, debounce/next guard и rollover |
| Public projection | UBSan PASS, allowlist, отсутствие ранних ответов/ставок, max32teams/300questions в32KiB |
| Android JVM | **61/61 PASS** на final production Java |
| Android UI | **639/639 PASS**, все79 классов, явные runtime SDK23/26/32/35 |
| Android modern | **18/18 PASS**, отдельный Robolectric4.18.1, SDK36/37; из них10 наSDK37 |
| Android build | official compile API37, Java, resources, D8, zipalign PASS; exact final assets и manifest проверены |
| Desktop | Go tests PASS, Windows amd64 + macOS amd64/arm64 cross-build1.0.3 PASS |
| Согласованность | source release counters532→533/2160049→2160050, diff whitespace и exact web export PASS |

Вложенные сценарии не складываются с верхними gate как независимые тесты.
Первый browser sweep поймал реальный focus/polling дефект; после исправления весь набор повторён
на финальных minified bytes и дал11/11. Старые Android layout fixtures обходили настоящий запрос
options и были исправлены на production flow; окончательные639/639 относятся к повторному полному
прогону после этой правки. Production guard не ослаблялся ради тестов.

Для длинного матча проверены9600 начислений (32×300): журнал201616байт,300 пакетных writes,
резерв двух checkpoint, обрезанные записи и повреждение подтверждённого префикса. Экспорт каждой
JSONL-строки парсится и сохраняет корректное владение строками. Нативная связка использует два
настоящих sender-процесса, receiver/Core и20 радио-кадров; физические RF задержки не моделируются.

## Сборочная воспроизводимость

- PlatformIO6.1.18, espressif32@6.9.0; Arduino-ESP323.20017.241212, Xtensa8.4.0, esptool4.5.1.
- `npm ci --ignore-scripts` использует существующий package-lock; npm-зависимости/версии не обновлялись.
  Одинаковые minified bytes обслуживают lamp HTTP/TLS, Android и browser fixtures.
- Canonical Arena AssetsDigest `20a7d495e84b8044`. Android artifact/source/resource/native manifests
  фиксируют exact Java, packaged assets и fixture inputs.
- Android compile API37 отличается от runtime SDK. Полный UI набор использует Robolectric4.16.1,
  отдельный SDK36/37 —4.18.1. Отсутствующий SDK/fixture не выдаётся за PASS.
- Go1.24.7, Chrome for Testing Headless Shell160.0.8195.19 из ранее проверенного локального toolchain.
- BRGAME03 ABI `65728fd8114ff198de568a6075f09f27`: изменения только методов Core/Arena и admission.
  Точный source hash сопоставлен с прежним layout; новый BRS2 сериализуется отдельно.

## Источники и ограничения выпуска

Владелец явно разрешил сохранить изменения и оформить полный выпуск в прежнем приватном
GitHub `oskardev-hub/BrainRing`. Исходники 533 восстановлены из локального коммита
`0d1897b69fb7e75f0ebb6b7b894559ab4010a1e7`; точные финальные артефакты сохранились и повторно
сверены по SHA-256. Изменения переносятся поверх указанного удалённого parent с сохранением
остальных файлов и истории main. Приватность репозитория не меняется.

Отдельно сохраняется прежний запрет автоматической проверки на поиск приватных signing-параметров.
APK остаётся unsigned. Приёмка на реальных GPIO/RF/питании/телефоне/провайдере/проекторе и конечных ОС
не выполнена. Исходный медиа-архив и четыре ARENA-карты Миши остаются недостающими данными;
шаблон не объявляется их восстановленной копией.
