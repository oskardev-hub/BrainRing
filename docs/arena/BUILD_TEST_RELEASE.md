# Сборка, тесты, артефакты, открытые проблемы

## 1. Команды и фактические результаты (7 декабря 2026, версия 0.4.0)

| Что | Команда (из корня репозитория) | Результат |
|---|---|---|
| Все проверки Arena на хосте | `./check-arena.sh` | PASS |
| — веб‑ресурсы встроены и актуальны | `python3 source/arena02/firmware/BrainRing/tools/arena_web_build.py --check` | 14 файлов, 60 215 байт gzip |
| — движок | `tests/arena_engine_test.cpp` (ASan+UBSan) | 128 проверок, 0 ошибок |
| — сервис/API/авторизация/хранение | `tests/arena_service_test.cpp` (ASan+UBSan) | 97 / 0 |
| — формат: C++ = Python = JS | `tests/arena_format_test.py` | 87 / 0 |
| — браузерный E2E (Playwright, Chromium) против dev‑сервера с реальным роутером/движком | `tests/arena_e2e.js` | 14 / 0 |
| — пульт как в Android (файлы из APK + мост `BRNative`, путь Bluetooth) | `tests/arena_native_e2e.js` | 14 / 0 |
| — классика не сломана | `classic_recovery_runtime_test.py`, `web_public_runtime_test.py` | PASS |
| Прошивка лампы | `cd source/arena02/firmware/BrainRing && pio run -e brainring_s3` (espressif32@6.9.0, Arduino 2.0.17) | SUCCESS; RAM 72,5 % (237 452 из 327 680 Б), Flash 86,3 % (1 527 709 из 1 769 472 Б раздела app) |
| Android APK | `ANDROID_SDK_ROOT=… BR_COMPILE_API=…/platforms/android-37.0/android.jar BR_SIGNING_KEYSTORE=… BR_SIGNING_ALIAS=… source/arena02/android/build-arena-apk.sh` | SUCCESS, `0.4.0 (517)`, метка `RELEASE_KEY` (отпечаток 854feeb5…0b57 проверен apksigner) |
| Android, модели на JVM | `BR_TEST_DEPS=<dir: android-all-15-robolectric-12650502.jar, json.jar> source/arena02/android/run-jvm-model-tests.sh` | 47 программ PASS (в т.ч. `ArenaTunnelTest` 30, новый `KnowledgeBaseTest` 171) |
| Android UI (Robolectric 4.14.1, SDK 23/32/35) | `BR_TEST_DEPS=… BR_RUNTIME_DIR=<android-all-instrumented-*-i7.jar> BR_COMPILE_API=…android-37.0… python3 source/arena02/android/run-ui-checks.py` | штатный набор: 208 тестов, 205 PASS; 3 FAIL — `AuditLayoutTest.invalidHexOfflineAndBusySaveKeepDraft` (SDK 23/32/35): тест не готовит строку статуса кнопки, и `WirelessScreen` выходит до проверки HEX; файл `WirelessScreen.java` в этой поставке не менялся. `HelpPreviewTest` (новый) PASS; `ArenaObserverTest` требует внешний стенд `/root/work/brainring-virtual-lab-…` — не запускался |

Зависимости Robolectric в репозиторий не входят: `org.robolectric:robolectric:4.14.1`,
`junit:junit:4.13.2` (Maven Central + `https://maven.google.com` для androidx),
рантаймы `org.robolectric:android-all-instrumented:<sdk>-i7`.

База 0.3.0: RAM 72,6 %, Flash 90,0 %. Экономия флеша в 0.4.0 — отключение
2D‑эффектов и 1D‑системы частиц WLED (лампа — кольцо): −64 КБ.

CI: `.github/workflows/arena-checks.yml` — только тесты, ничего не публикует.
Внимание: существующий `publish-build.yml` публикует содержимое `artifacts/`
как «Latest» при пуше в main — dev‑сборки туда класть нельзя (эта поставка
лежит в `deliverables/`, вне `artifacts/`).

## 2. Артефакты этой поставки (`deliverables/BrainRing_Arena_0.4.0_dev/`)

| Файл | Роль | SHA‑256 |
|---|---|---|
| `BrainRing_Lamp_Arena_0.4.0-dev_USB_ONLY_APP_0x10000.bin` | лампа ESP32‑S3, приложение, прошивать по `0x10000` через USB; `BrainRing_Arena_0.4.0_DEV_USB_2160037`, не подписан | `4895513a04910956eb7a9a61236a7e304c56aa6dad2de371f8866363f0484bbd` |
| `BrainRing_Lamp_Arena_0.4.0-dev_USB_ONLY_FULL_0x0_ERASES_SETTINGS.bin` | полный образ с `0x0` (bootloader, разделы, otadata, app) — только чистая плата, стирает NVS | `319058ecebfbb6d22ad4a5101b443f13cb6c7a2865da6c8a4021a6bde65e8053` |
| `BrainRing_Android_0.4.0_517_RELEASE_KEY.apk` | `com.quizbuzzer.kolyademo.arena.bletest`, versionCode 517; сертификат производственный `854feeb5…0b57` | `5c42021134bd5ce94a739f95cded057831c959f491a42a6b8cd7ace89bb376db` |
| Кнопки | без изменений — действующий релиз 2160037 | — |

Прошивка USB: `esptool.py --chip esp32s3 write_flash 0x10000 <APP.bin>`
(данные LittleFS и NVS сохраняются; таблица разделов прежняя
`tools/BRAINRING_4MB.csv`).

Номер 2160037 в имени dev‑сборки — по прецеденту V2‑MIGRATION.md: только USB,
без подписи; подписанный OTA‑релиз должен получить **новый** номер.

## 3. Как выпустить настоящий релиз (нужны ключи и железо)

1. Пройти аппаратный план (раздел 5).
2. Выбрать новый release sequence (> 2160037), прописать в
   `platformio_override.ini` (`WLED_RELEASE_NAME`, `BRAINRING_ARENA_FW`).
3. Подписать образ лампы существующим ECDSA‑ключом OTA (процедура и
   зашифрованный архив ключей — `secrets/README.md`, ключи в чат не
   передавать) и собрать манифест прежним конвейером.
4. APK: `build-arena-apk.sh` с производственным keystore
   (метка станет `RELEASE_KEY`, сертификат `854feeb5…0b57`).
5. Положить артефакты + `SHA256SUMS.txt` + README в `artifacts/` — это
   запустит `publish-build.yml`.

## 4. Открытые проблемы и следующий шаг для каждой

| Проблема | Почему | Следующий шаг |
|---|---|---|
| Ничего не проверено на железе | нет доступа к лампе/кнопкам/телефону | выполнить раздел 5 на стенде |
| Нет HTTPS → нет автораскладки окон по мониторам на ПК | RAM без PSRAM (см. ARCHITECTURE) | плата с PSRAM или помощник на ПК (`localhost` — secure context); с телефона второй экран уже работает через `Presentation` |
| Прошивка лампы не подписана (APK подписан производственным ключом) | ключа подписи прошивки нет в среде | подписать прошивку у владельца под новым номером релиза |
| Пульт в APK и веб на лампе обновляются раздельно | APK несёт свою копию веб‑файлов | выпускать APK и прошивку вместе; API v2 обратно совместим |
| Новых профилей эффектов под события Arena (карта, аукцион, каскад) нет | эффекты идут от классических фаз | добавить события в `ControllerCore` и профили |
| Медиа не синхронизируются между устройствами | лампа не хранит медиа | экспорт/импорт медиа‑пакета в пульте |
| Нет блокировки старта, если кнопки команд сценария не на связи | готовность только показывается | сопоставить роли кнопок с `teams` сценария |
| Уведомление о запросе доступа в фоне | зависит от живого BLE‑сеанса и разрешения Android 13+ | проверить на устройстве (Doze, экономия заряда) |
| `AuditLayoutTest.invalidHexOfflineAndBusySaveKeepDraft` FAIL | существовал до этой поставки (тест/`WirelessScreen`) | согласовать тест с текущей логикой сохранения кнопки |
| Задержки радио/справедливость нажатий не измерены | нужен стенд | логический анализатор, см. раздел 5 |

## 5. Аппаратный план проверки (не выполнен)

1. Прошить APP‑образ на лампу с существующими настройками → Wi‑Fi, кнопки,
   классическая игра работают как раньше.
2. Классическая игра только кнопками (без телефона и Wi‑Fi): захват,
   «Вірно/Невірно», переходы, перезапуск питания.
3. Android 0.4.0 (517): подключение, «Arena · сценарії, табло, ПК», адрес;
   «Відкрити пульт Arena» — канал Wi‑Fi, затем выключить роутер → пульт
   переходит на Bluetooth; второй экран по USB‑C → HDMI; справка «?».
4. ПК: `http://brainring.local/arena` → запрос; телефон выключен → BOOT 3 с;
   затем запрос с телефоном → окно подтверждения, код совпадает.
5. Импорт `docs/arena/examples/arena-template.json`, игра всех типов вопросов
   с реальными кнопками; две вкладки + телефон одновременно.
6. Обесточить лампу: во время захвата, во время ответа, сразу после «Вірно».
   Ожидание: техпауза, счёт не удвоен, таймер стоит.
7. Отключить роутер на 1 мин во время игры → лампа продолжает, пульт
   переподключается без сброса.
8. 3 часа игры с 2 браузерами и зрительским окном: свободная куча
   (`Налаштування` пульта), задержка нажатие → публичный экран.
9. Почти одновременные нажатия двух кнопок (механический толкатель) — 200
   повторов, распределение побед; дребезг, удержание до сигнала.
10. APK поверх установленного (после подписи производственным ключом):
    данные приложения сохраняются.
