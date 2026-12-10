# BrainRing 532 / 2160049: сборки и проверка

Дата: 10 декабря 2026. База — опубликованный `main` 531: `45035ce20245b92f7f70aaeaa4bcc2fe3fbaf044`. Этот документ и новые исправления входят в один последующий commit. Бинарные файлы поставляются отдельно от дерева исходников; их SHA-256 ниже относятся к точным собранным байтам.

## Идентичность

| Компонент | Значение |
| --- | --- |
| Android | `com.quizbuzzer.kolyademo.brainring`, versionName `0.4.0`, versionCode **532** |
| Лампа и кнопка | releaseSequence **2160049** |
| Канал лампы | `BrainRing_Arena_0.4.0_ACCESS_USB_2160049` |
| ПК | BibleArenaLocal **1.0.2**, Windows amd64, macOS amd64/arm64 |
| Maintenance checkpoint | BRGAME03, прежняя двоичная структура Core/Arena |
| ABI | `65728fd8114ff198de568a6075f09f27` |
| APK подпись | **UNSIGNED-NOT-INSTALLABLE**; требуется production-подпись существующей Android-линии |
| Требуемый сертификат | SHA-256 `85b8d0700bac8d823403d4060d61a70f754279c4e423d0db92af60f988d498df` |
| Production OTA | Пакет, разрешение и каталог обновлений не выпускались |

Метод Arena::sync теперь обновляет будущий pressSeconds во время Reading. Поля Core/Arena и сериализация не изменены. Только точный проверенный hash этого исходника сопоставлен с прежним ABI; остальные изменения исходника по-прежнему дают новый marker. Повтор всех 18 frozen/historical migration сценариев прошёл.

## Firmware: файлы и разметка

APP требует совместимой существующей partition table. Обычное обновление пишет selector по `0xE000` и APP по `0x10000`, сохраняя NVS и файловую систему. FULL пишет с `0x0`, включает заполнение NVS и **не сохраняет сопряжение/настройки**. Полная процедура — [532-TOURNAMENT.md](532-TOURNAMENT.md).

| Файл | Размер, байт | SHA-256 |
| --- | ---: | --- |
| `BrainRing_Button4LED_2160049_APP.bin` | 788704 | `e256e5444b90c6a242a242249eb82e31d45e44f6a259a6805abd61f0477c2b90` |
| `BrainRing_Button4LED_2160049_BOOTLOADER.bin` | 14032 | `9bf9aab34441621d794360ca427cbddc3d62f38a7950f8790696bb3d7986769f` |
| `BrainRing_Button4LED_2160049_FULL.bin` | 854240 | `58e00015ea88fe04e63d55919041151632c7d7c52cec21a81bc113da9b939790` |
| `BrainRing_Button4LED_2160049_PARTITIONS.bin` | 3072 | `148b959cbff1c38aa8e1d5c0ba9d612c54997b945e56a63f41223eef650653a1` |
| `BrainRing_Lamp_2160049_APP.bin` | 1728320 | `6cda4f018a9089faa7fca392808948010823212e76a8af8b95152c0980dc4404` |
| `BrainRing_Lamp_2160049_BOOTLOADER.bin` | 14032 | `9bf9aab34441621d794360ca427cbddc3d62f38a7950f8790696bb3d7986769f` |
| `BrainRing_Lamp_2160049_FULL.bin` | 1793856 | `658e119d977062debccdf350352675ce2a8c2cd68ef52fce947bf3ebbdbb42e9` |
| `BrainRing_Lamp_2160049_PARTITIONS.bin` | 3072 | `295240ef93436f57e4520a00a89b2b844e28f17adccd346fbcd200ad767467a4` |
| `OTA-selector-0xE000.bin` | 8192 | `f94c5d786a7a8fab06ac5d10e33bf37711a6697636dc037559ea19cc410a17f0` |

| Показатель | Лампа | Кнопка 4LED |
| --- | ---: | ---: |
| Статическая RAM / 327680 | 119844 (36,6%) | 49796 (15,2%) |
| Linker Flash | 1727849 / 1769472 (97,6%) | 788257 / 1310720 (60,1%) |
| Raw APP | 1728320 | 788704 |
| Свободно в app slot после raw BIN | **41152** | 522016 |
| app0 / размер | `0x10000` / `0x1B0000` | `0x10000` / `0x140000` |
| app1 | `0x1C0000` | `0x150000` |

Оба образа — ESP32-S3, DIO, 80 MHz, 4 МБ. Проверены esptool checksum/image digest, бинарные partition tables, byte-for-byte сегменты FULL и selector: 8192 байта, sequence1, штатный CRC, выбор app0. Лампа использует прежний профиль dio_qspi/PSRAM. Успех сборки не измеряет динамический heap или устойчивость питания. Запас Flash лампы небольшой, но точный APP помещается в штатный слот без переразметки.

Финальная лампа собрана после окончательного web freeze. SHA-256 `OperatorPages.cpp`: `e70f713a8a0ba25e575bfca126606e8bb8302c831b310b5b60cd52cc71970f54`. Канонический HTML, gzip embedding и экспорт Android сверяются отдельно.

Статические Xtensa stack frames: processWirelessRequest1088 байт, initializeWireless1104, flushOptionsTransaction96, SettingsRecord::decode192, SessionProgress::decode1232, storeSession608. Это отдельные frames, а не измеренный суммарный high-water mark. Предыдущие ограничения boot/recovery/SDK вызовов сохраняются и проверяются на оборудовании.

## Android и ПК

| Файл | Размер, байт | SHA-256 |
| --- | ---: | --- |
| `BrainRing_Android_0.4.0_532_UNSIGNED-NOT-INSTALLABLE.apk` | 558333 | `c3e4cbacdedd2284c8782c141695a60ef57019358f73019afee34201dbe0baa0` |

APK прошёл компиляцию Java, D8, упаковку ресурсов и zipalign. Package/version проверены по собранному manifest; assets побайтово совпадают с текущим каноническим экспортом. Файл **ещё не подписан и не устанавливается**. Проверка совместимой подписи — необходимый отдельный шаг, а не свойство успешной компиляции.

| Файл | Размер, байт | SHA-256 |
| --- | ---: | --- |
| `BibleArenaLocal-Windows-1.0.2.zip` | 2809352 | `6c498545d2774b7db03cdc446520575f756b5fa1ea031f2980e733a1909bc6ae` |
| `BibleArenaLocal-Mac-1.0.2.zip` | 5395099 | `c7375d876f373d2ab2a79f78ec3e81762fd16be9a752ca6b94f1d0e185cb1194` |

Go tests текущего `desktop/local` прошли; обе платформы собраны из той же версии 1.0.2. ZIP macOS содержит обе архитектуры и исполняемый launcher. В браузерном stage-тесте работал нативный Linux build этого же помощника. Запуск на физических Windows/macOS — отдельная приёмка.

## Проверки текущих исходников

| Набор | Результат и границы |
| --- | --- |
| Переносимый tournament gate | **84/84 PASS**; Core/Arena, storage, BLE/HTTP ingress, WLED/audio/Art-Net, web parity, радио, signed OTA и миграции |
| Настоящий браузер | **9/9 PASS**; полный турнир, Classic, media, два пульта, конфликты/черновики, потеря сети и localhost helper |
| Миграции checkpoint, входят в portable gate | **18 PASS**, frozen530 и исторические структуры, int32, Arena timers, corrupt/incompatible hold, UBSan |
| Радиопараметры, входят в portable gate | **178 byte-cut случаев**, durable journal, отказы реплик/clear, reboot/retry, rebind/MAC isolation, HOST stage style |
| Реальный sender/receiver код, входит в portable gate | **4 PASS**: setup/loop, loss/retry/channel reconnect/maintenance, RMT stall, RX overflow, critical battery, диагностика |
| Связка Android/native, входит в portable gate | PASS с UBSan: два production button процесса, receiver/Core, 20 настоящих кадров, повтор DOWN/вердикта и отсутствие двойных баллов |
| Android | **60/60 JVM PASS**, **632/632 UI PASS**: 78 классов / 622 вызова на API23/26/32/35/36 и отдельные 10 на API37 без пересечения; обе native-интеграции входят в общий набор |
| Firmware builds | Lamp + Button4LED PASS; итоговые образы проверены по размерам/разметке/digest |
| Desktop | Go tests + Windows/macOS cross-build PASS |
| Release counters / generated parity | 531→532, 2160048→2160049 PASS; canonical embedded web PASS |

Результаты вложенных наборов не складываются с 84 как дополнительные независимые проверки. Точный список программ, логи, UI manifests и source-file hashes включены в комплект. Самые ранние диагностические прогоны с устаревшими fixture/API и промежуточными страницами не объявляются финальной проверкой.

## Инструменты и происхождение

- PlatformIO 6.1.18, espressif32@6.9.0; Arduino ESP32 `3.20017.241212+sha.dcc1105b`, Xtensa8.4.0+2021r2-patch5, esptool4.5.1. Pinned библиотеки проекта сохранены.
- Android: OpenJDK21, настоящий Android API37 для компиляции, штатные aapt2/D8/zipalign. Runtime UI SDK учитывается отдельно от compile SDK. Robolectric4.16.1 используется для API23/26/32/35/36; отдельный Robolectric4.18.1 для API37. Итог не складывает повторные targeted/modern36 прогоны. Все 134 production Java hashes совпали между финальными UI manifest и APK; исходники тестов также совпали с manifest прогонов.
- Go1.24.7 Linux amd64 из официального архива: SHA-256 `da18191ddb7db8a9339816f3e2b54bdded8047cdc2a5d67059478f8d1595c43f`, сверено с upstream metadata.
- Chrome for Testing Headless Shell160.0.8195.19 из официального manifest/storage, архив SHA-256 `0809928b7d89fff5fbb0f135afd93b950be8d4260631eda83f9ab7bda23e5e2b`. Использован реальный установленный browser через BR_CHROMIUM.

Все финальные532 сборки выполнены локально. Автоматическая проверка разрешений отклонила перенос приватного source delta на отдельное устройство zoom-vnic; этот transfer не выполнен и не обходился. Вместо него использованы локальные toolchains.

Отдельно остаётся блокировка доступа к приватным signing-параметрам production APK. Опубликованный APK529 и его сертификат проверены как открытые reference fixtures, но это не предоставляет ключ подписи532. Новый ключ или package identity не создавались. До штатного подписания файл532 не устанавливается и не обновляет установленный529.

## Физическая приёмка

Не выполнены прошивка реальных устройств, радиоарбитраж/дальность, батареи/GPIO, устойчивость NVS при физическом отключении питания, provider телефона, проектор/звук и запуск desktop на конечных ОС. Native tests используют настоящий игровой/протокольный код с подменённой периферией и storage; Robolectric не является физическим телефоном. Подробный короткий сценарий репетиции приведён в [532-TOURNAMENT.md](532-TOURNAMENT.md).
