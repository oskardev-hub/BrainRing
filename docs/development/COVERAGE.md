# Реестр покрытия проверками

## OTA 2160066 · 18.12.2026

Проверки GitHub Actions 50295103379 прошли, включая 120 проверок прошивки, радио, веб-интерфейса и общих компонентов. На сервере прошли 49 проверок пульта выпусков. Полученные по HTTPS манифест и пакет OTA совпали с подписанными файлами. Установка на физические устройства не проверена.

## 615 · 18.12.2026

Синтаксис JavaScript проверен через node --check. Для проверки на оборудовании нужны лампа с обновлёнными веб-ресурсами и Android 13+ с чистыми разрешениями. Проверить повторный вход, отказ в уведомлениях, краткую потерю ответа и полное отключение сети.


## 610 · 18.12.2026

Android прошёл 64 программы JVM и 252 проверки Robolectric. Проверены подпись и совпадение SHA-256 APK с каталогом обновлений. На реальном телефоне показ уведомления ещё не проверен.

UpdateReminderTest локально проверяет разные версии, повторное открытие, оба канала, истечение суток и старый таймер. В SoftwareUpdateUiTest добавлены нажатие «Пізніше» и смена каталога при открытом окне. Проверка с физической лампой и публикацией в рабочем каталоге не проводилась.

## 609 · 18.12.2026

Тест MiniBlePairing609Test воспроизводит ожидание сопряжения, переход в фон при проверке доступа, поздний ответ после закрытия, статус 147 и повторный поиск. В network_runtime_test проверена отсрочка подключения к роутеру до подписки BLE. Аппаратные прогоны Android 17 и ESP32-S3 пока не проведены.

## 605: проверяемые области

Производственные изменения сверены на 523fcfa147c6f521683386f6eccbe7d1e064f578; более поздние изменения покрытия касаются только тестов и Markdown. Проверено независимое изменение явной команды показа, повтор/пауза/устаревшая сцена, исходный HEVC и валидная совместимая копия, оба 40-вопросных профиля, слепые торги и разные итоги, смешанная версия пульта/лампы, Android scope и крупный шрифт на лабораторных API. В локальном комплекте QA/CHANGED-FILES.md доступен точный перечень изменённых путей, а QA/AGREEMENT.md отделяет завершённые циклы, стендовые репетиции и ограничения.

Robolectric — не физический телефон, Android emulator или шрифт/клавиатура конкретного устройства. Никакого прошивания, изменения GitHub, подписи production или OTA. Описание безопасного чтения файлов: LOCAL-605-RU.md.

## Покрытие локального 604

Оценивалось объединённое дерево 5ffdf4db4d03dade52fe56428ce8efa78d7011e7; документация в выдаваемой версии добавлена отдельно. Для локального 604 есть покомпонентное ревью изменений и независимый сквозной прогон, а не новый построчный аудит всего неизменившегося кода 603. В локальном комплекте QA/FILES-SINCE-603.md содержит воспроизводимый точный перечень изменений, QA/AGREEMENT.md — пройденные проверки и ограничения, LOCAL-604-RU.md — практический маршрут.

Разделяем автоматические проверки игрового движка, Chromium, Android Robolectric и эмуляцию источника радио/питания/записи. Физические телефон, лампа, кнопки, экран и подпись не проверялись. Для факта готовности к мероприятию нужен отдельный полный прогон на рабочем железе.

## 17.12.2026 · Локальная приёмка 603 (не релиз)

- Android: 85 классов в выборке Robolectric с фильтром API 23, 26, 32, 35 — 701/701. Отдельно четыре класса с фильтром 36, 37 — 46/46. Классы выполняются на заявленных ими API, это не 85 × 6 прогонов. Проверены перенос сохранений 602 с 4, 8 и 32 командами, резервная копия, счёт, пауза и отмена.
- Модель перезапуска лампы: по 143 кадра на случай, тесты Android 15 и 17. На одном потоке технической паузы 602 число изменений прозрачности у четырёх команд сократилось со 146 до 0, счёт остался 600/300/400/400. При ошибке чтения с новой прошивкой промежуточных ложных итогов было 2, стало 0.
- Общий запуск: 137 проверок в шести группах, включая Chromium, C++, JVM и радиомодели. Первый запуск 137/137, повтор 136/137: браузерный тест аукциона читал состояние сценария до его загрузки. Исправлено условие ожидания, итоговые ставки и счёт проверяются по-прежнему. После исправления — 137/137 без повторов; отдельно аукцион прошёл трижды с задержкой 650 мс и трижды без неё. В обоих профилях оригинальной игры по 40 вопросов до победителей, 28 исходных медиа совпали по SHA-256. Сверены USB APP/FULL и шесть маркеров совместимости лампы с 602.
- Не проверены установка поверх приложения на телефоне, физические ESP, BLE, синхронные нажатия на настоящих кнопках, проектор, звук в зале или OTA на оборудовании. [Сценарии и ограничения](LOCAL-603-RU.md).

## 16.12.2026 · Публикация 602

[Сборка №104](https://github.com/oskardev-hub/BrainRing/actions/runs/49875442208) и [публикация №8](https://github.com/oskardev-hub/BrainRing/actions/runs/49878244748) завершились успешно. Сверены имя пакета, версия, сертификат, содержимое APK и суммы загруженных файлов. Локально проверка отклонила APK с тестовой подписью и неподписанный APK. Обновление на телефоне и работа на физическом комплекте пока не подтверждены.

## 16.12.2026 · Кандидат 602

- Нативные тесты и проверки веб-ресурсов, радио и общих модулей — 112 успешных, включая аукцион, таймеры, раннее чтение после HELLO и отказы выделения характеристик. После изменения веб-файлов ресурсы сгенерированы повторно и проверены.
- Android — 60 программ JVM. Robolectric 4.14.1 на API 23, 26, 32, 35 — 262 проверки. Два теста BleFrameworkContractTest на API 37 запущены отдельно с Robolectric 4.18.1 и android-all 17-robolectric-16653203. Библиотеки проекта не заменялись. Ещё два сценария с виртуальной лампой и кнопками проверили очередь, счёт и меню.
- Chromium — проверены потеря ответа на оценку, смена игры во время подтверждения, восстановление файла видео и пропуск во время загрузки. При первом увеличении длины игры вкладка завершилась на вопросе 68. Точная причина не установлена. После освобождения памяти прошли 190 вопросов и отдельный полный прогон на 200 вопросов. Счёт 39/38/33/38 совпал на лампе, обоих пультах и экране зала. Успешно прошли все 17 браузерных сценариев.
- Остаются физическая проверка Pixel 8, нагрузка на Wi-Fi и BLE реальной лампы, долговременный прогон, звук проектора и установка поверх официальной версии. См. [план проверки](BrainRing-602.md).

## 16.12.2026 · Архив существующей игры

Проверен оригинальный архив Bible Arena: 40 вопросов остались после преобразования и JSONL-цикла, все 28 файлов подтверждены SHA-256 и попадают в выборку для экспорта (до правки 22). Это проверка данных, а не проигрывания ролика на проекторе. В сценарий Chromium добавлена отмена импорта без медиа до записи игры на лампу; сохранение без файлов требует явного подтверждения. Проверки BLE-связи, включения звука, поведения разных браузеров и миграции на стенде остаются отдельными.

## 16.12.2026 · Публикация 599

Сборка 599 прошла 104 проверки кода, 15 сценариев браузера, 60 программ JVM и 102 метода Robolectric. Дерево исходников тега совпало с деревом проверенной сборки 28b24aa0aa. Физические проверки остаются открытыми.

### 599 · Повторная проверка 598

Пройдены 15 браузерных проверок, повторная проверка radio и shared прошла после восстановления условий сборки симулятора.

- web_quick_e2e проверяет конфликт правила на двух пультах и сохранность пользовательского сценария.
- factory_reset_test проверяет оба режима перехода между вопросами. slot_profile_test проверяет CRC и номер каждого из 128 слотов.
- На стенде остаются заполнение LittleFS и NVS, обрыв питания, перепривязка, приём квитанции после сворачивания Android и повторное соединение Pixel 8. Проверка формата файла не измеряет свободное место на плате.

### 598 · Заводской сброс

- factory_reset_test.cpp проверяет маркер, точный формат команды, список очищаемых данных, прерывание на каждом этапе и повторную загрузку. FirmwareAckCheck проверяет устаревшие подтверждения и отказ занятой лампы.
- На стенде проверить отказ во время игры, отмену, отключение питания при очистке, пустую историю после двух загрузок, отзыв BLE и веб-доступа, новый PIN через USB и сохранение версии. На устройстве не проверено.

Обновляется каждым тредом при изменении модуля или добавлении проверки. Дерево: `source/588-2160063/arena02` (историческое имя пути).
Статус проверки на железе отмечается отдельно: программный тест не заменяет испытание.

Последнее обновление: 16.12.2026, аудит (`docs/development/AUDIT-2026-12-15.md`), CI и сборка (направление A).
Запуск всех проверок: `python3 scripts/check.py all` (см. `scripts/README.md`); известные отказы — `scripts/known-failing.txt`.

## 16.12.2026 · [Android 597 и лампа](AUDIT-597.md)

Добавлены проверки каталога OTA, диагностических сессий, переноса старых ID и переключения сезонных сцен. На оборудовании не испытывалось.

## 16.12.2026 · Android 596, свет, звук и темы

EffectEditorTest проверяет семь доступных ID, стандартные события и ручную замену старого эффекта. Other480Test открывает настройки событий перед действиями с файлами. web_quick_e2e.cjs прошёл локально в Chromium. Остаются аппаратные проверки света, звука и отображения на проекторе.

## Память лампы · 16.12.2026

Проверка scenario_package_store_test подтверждает одно чтение для метаданных сценария, очистку неудачной записи и сохранность прежней версии. Проверки scenario_service_checkpoint_test и scenario_show_test проходят локально. Фактический расход кучи, свободное место LittleFS и восстановление после отключения питания требуют устройства.

## Сводка по компонентам

| Компонент | Автотесты в дереве 588 | Последний прогон | Симулятор/e2e | Железо |
| --- | --- | --- | --- | --- |
| Лампа: ядро игры (`firmware/BrainRing/src`) | 78 C++ + 16 Python (+`legacy_original_test`: перенос игры 588; `lateConfirmationOnReplacedGame`) | 15.12 (единый движок): 77/77 C++, 15/15 Python; 16.12: загрузчик веб-пакета Android 588 удалён вместе с `web_asset_pack_test`; сборка CI 16.12: flash 1 658 989 Б (93,8 %), карта flash в логе CI | `tools/lamp-sim` собирается, скриншоты сняты | Не проверялось |
| Веб: пульт, зал, редактор (`web/arena`); переход со старого `/arena/og` (`web/og`) | Chromium в `tools/lamp-sim`: `web_quick_e2e`, `web_bible_e2e`, `web_editor_e2e`, `web_team_video_e2e`, `web_login_e2e` (настоящий вход BrowserAccess), `web_long_run` (долгая игра, задержки, сбой flash), быстрая игра и Bible Arena в обоих режимах входа, старый пульт оператора | 15.12 вечер (PR 18): `check.py browser` 15 из 15 | Есть, скриншоты нового пульта и зала | Не проверялось |
| Кнопки и радио (`WirelessButtons`, `WirelessCommon`) | 17 C++ + 8 Python, `WirelessCommon/tests/run_all.py` | 15.12: 25/25 проходят | Модель «настоящая кнопка `main.cpp` + настоящий приёмник лампы»: потери, задержки, перезапуск лампы, перенос на новую лампу | Не проверялось; сборка PlatformIO в облаке недоступна |
| Android 595 | JVM и Robolectric, стандартный набор SDK 35 | 16.12 локально 60/60 JVM, 102/102 UI, без исключений | BLE с имитацией Android, ресурсы APK 593 | Требуется проверка на устройстве |
| CI (`.github/workflows/ci.yml`) | Дерево из `source/CURRENT` (588): `scripts/check.py` все группы, APK, PlatformIO лампа и кнопка | 15.12: см. PR #7 | — | — |

## Модули прошивки лампы

Число — сколько тестов или файлов симулятора упоминают модуль по имени (грубая мера: 0 значит «точно не покрыт напрямую»).

| Модуль | Строк | Тестов, упоминающих модуль |
| --- | ---: | ---: |
| `adapters/ArenaHttp.h` | 38 | 0 |
| `adapters/ArenaHttps.cpp` | 286 | 0 |
| `adapters/ArenaHttps.h` | 7 | 0 |
| `adapters/ArenaPublicPage.h` | 85 | 0 |
| `adapters/ArenaTlsIdentity.cpp` | 132 | 0 |
| `adapters/ArenaTlsIdentity.h` | 15 | 0 |
| `adapters/Esp32Platform.cpp` | 198 | 0 |
| `adapters/ScenarioHttp.cpp` | 97 | 0 |
| `adapters/ScenarioHttp.h` | 6 | 0 |
| `adapters/WebAssetPack.cpp` | 187 | 1 |
| `adapters/WebAssetPack.h` | 23 | 1 |
| `adapters/WledLighting.cpp` | 52 | 0 |
| `app/Application.h` | 34 | 0 |
| `arena/ScenarioCheckpoint.h` | 119 | 2 |
| `arena/ScenarioEngine.h` | 869 | 2 |
| `arena/ScenarioHostGesture.h` | 64 | 1 |
| `arena/ScenarioJournal.h` | 127 | 0 |
| `arena/ScenarioPackage.h` | 344 | 1 |
| `arena/ScenarioProjection.h` | 312 | 2 |
| `arena/ScenarioService.h` | 328 | 4 |
| `arena/ScenarioStore.h` | 107 | 1 |
| `main.cpp` | 12 | 0 |
| `ports/AudioHttp.h` | 7 | 0 |
| `ports/BackendHooks.h` | 13 | 0 |
| `ports/Lighting.h` | 18 | 0 |
| `ports/Platform.h` | 2 | 0 |
| `runtime/AdvBeacon.h` | 21 | 1 |
| `runtime/ArenaTournament.h` | 1005 | 4 |
| `runtime/ArtNetDiscovery.h` | 21 | 2 |
| `runtime/ArtNetModel.h` | 91 | 3 |
| `runtime/ArtNetRgb.h` | 47 | 3 |
| `runtime/ArtNetRuntime.cpp` | 130 | 1 |
| `runtime/AudioRuntime.cpp` | 130 | 1 |
| `runtime/BleOutbox.h` | 37 | 5 |
| `runtime/BlePeer.h` | 30 | 4 |
| `runtime/BlePressureRecovery.h` | 19 | 0 |
| `runtime/BleServer.cpp` | 565 | 1 |
| `runtime/BleSessionLease.h` | 11 | 0 |
| `runtime/BleStartup.cpp` | 28 | 0 |
| `runtime/BleTransport.cpp` | 63 | 0 |
| `runtime/BrowserAccess.h` | 262 | 1 |
| `runtime/ButtonBank.h` | 65 | 2 |
| `runtime/ButtonOtaEvidence.h` | 16 | 1 |
| `runtime/CheckpointAbi.h` | 2 | 0 |
| `runtime/ClassicOperator.h` | 83 | 2 |
| `runtime/ClassicProgress.h` | 195 | 2 |
| `runtime/CommandIngress.h` | 47 | 4 |
| `runtime/ControllerCore.h` | 595 | 24 |
| `runtime/ControllerProtocol.h` | 339 | 0 |
| `runtime/DesktopWifi.cpp` | 316 | 1 |
| `runtime/DurableClassicReceipt.h` | 47 | 1 |
| `runtime/EffectProfile.h` | 9 | 0 |
| `runtime/FalseStartCue.h` | 9 | 1 |
| `runtime/FeedbackCadence.h` | 29 | 1 |
| `runtime/HostGesture.h` | 143 | 9 |
| `runtime/InputTimeline.h` | 75 | 3 |
| `runtime/LampAccessPoint.h` | 68 | 1 |
| `runtime/LampPin.h` | 88 | 1 |
| `runtime/LampState.h` | 70 | 0 |
| `runtime/LedOutput.cpp` | 38 | 1 |
| `runtime/LightingProjection.h` | 45 | 1 |
| `runtime/LocalOtaWire.h` | 51 | 0 |
| `runtime/ManagedCheckpoint.h` | 137 | 0 |
| `runtime/ManagedCheckpointLegacy.h` | 110 | 0 |
| `runtime/ManagedDeployment.h` | 3 | 0 |
| `runtime/ManagedOta.cpp` | 898 | 0 |
| `runtime/MiniEffects.h` | 218 | 4 |
| `runtime/MiniState.h` | 46 | 0 |
| `runtime/ModeGate.h` | 39 | 1 |
| `runtime/NativeHardware.h` | 23 | 0 |
| `runtime/NetworkControl.cpp` | 304 | 1 |
| `runtime/OperatorApi.h` | 787 | 8 |
| `runtime/OperatorWeb.cpp` | 265 | 0 |
| `runtime/OperatorWeb.h` | 47 | 0 |
| `runtime/OriginalRuntime.cpp` | 54 | 0 (заглушка: 410, удаление старого сохранения) |
| `runtime/OriginalRuntime.h` | 13 | 1 |
| `runtime/PublicProjection.h` | 55 | 1 |
| `runtime/RadioCoordinator.h` | 37 | 3 |
| `runtime/RoundInputGuard.h` | 16 | 1 |
| `runtime/RuntimeContext.h` | 168 | 2 |
| `runtime/RuntimeEventDelivery.h` | 5 | 0 |
| `runtime/RuntimeEvents.cpp` | 47 | 0 |
| `runtime/RuntimeLoop.cpp` | 462 | 2 |
| `runtime/RuntimeResources.cpp` | 31 | 0 |
| `runtime/RuntimeSetup.cpp` | 200 | 1 |
| `runtime/RuntimeState.cpp` | 68 | 1 |
| `runtime/ScenarioRuntime.cpp` | 160 | 0 |
| `runtime/ScenarioRuntime.h` | 30 | 1 |
| `runtime/ScopedBle.h` | 34 | 2 |
| `runtime/ScoreJournal.h` | 128 | 0 |
| `runtime/SessionMode.h` | 9 | 2 |
| `runtime/SessionNvs.h` | 71 | 2 |
| `runtime/SessionProgress.h` | 138 | 4 |
| `runtime/SettingsFiles.h` | 23 | 0 |
| `runtime/SettingsJournal.h` | 43 | 1 |
| `runtime/SettingsNvs.h` | 62 | 0 |
| `runtime/SettingsRecord.h` | 94 | 3 |
| `runtime/SettingsReplicas.h` | 29 | 2 |
| `runtime/SettingsRuntime.cpp` | 330 | 2 |
| `runtime/SettingsStorage.h` | 24 | 1 |
| `runtime/SettingsWork.h` | 34 | 4 |
| `runtime/SoundAudio.h` | 436 | 1 |
| `runtime/SoundCueRouting.h` | 59 | 1 |
| `runtime/SoundProtocol.h` | 60 | 1 |
| `runtime/StartupGate.h` | 12 | 2 |
| `runtime/StripLayout.h` | 30 | 3 |
| `runtime/SuitePage.h` | 10 | 0 |
| `runtime/SuiteUpdate.cpp` | 83 | 0 |
| `runtime/TaskMemory.h` | 47 | 2 |
| `runtime/TeamRuntime.cpp` | 43 | 1 |
| `runtime/TeamStore.cpp` | 27 | 0 |
| `runtime/ToneMelody.h` | 56 | 1 |
| `runtime/WebPublic.cpp` | 17 | 1 |
| `runtime/WebPublic.h` | 27 | 2 |
| `runtime/WifiConfig.h` | 25 | 2 |
| `runtime/WifiReason.h` | 42 | 2 |
| `runtime/WiredPull.h` | 15 | 1 |
| `runtime/WirelessOptionsTransaction.h` | 71 | 1 (`wireless_options_runtime_test.py`) |
| `runtime/WirelessRuntime.cpp` | 534 | 5 (`WirelessCommon/tests`: приёмник, полный радиоканал, стресс, перенос кнопки, настройки) |
